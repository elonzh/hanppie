package cn.elonzh.hanppie.virtual

import cn.elonzh.hanppie.robot.media.CameraPhotoSize
import cn.elonzh.hanppie.robot.media.VideoResolution
import cn.elonzh.hanppie.ui.media.desktopFfmpegExecutable
import kotlinx.coroutines.*
import org.jetbrains.skia.*
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.time.TimeSource

/** Native JPEG loading, still encoding and one cancellable FFmpeg process per video output. */
internal class DesktopStudio : VirtualStudio {
    private val room by lazy {
        StudioRenderer { name ->
            val file = checkNotNull(javaClass.getResource("/virtual/$name.jpg"))
            val image = ImageIO.read(file)
            StudioRenderer.Texture(image.width, image.height,
                image.getRGB(0, 0, image.width, image.height, null, 0, image.width))
        }
    }

    override suspend fun jpeg(view: StudioView, size: CameraPhotoSize) = withContext(Dispatchers.Default) {
        val bytes = ByteArray(size.width * size.height * 4)
        room.render(view, size.width, size.height, bytes)
        val info = ImageInfo(size.width, size.height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
        Image.makeRaster(info, bytes, size.width * 4).use { image ->
            checkNotNull(image.encodeToData(EncodedImageFormat.JPEG, 90)).use { it.bytes }
        }
    }

    override suspend fun stream(resolution: VideoResolution, view: () -> StudioView, emit: (ByteArray) -> Unit) {
        encode(resolution, view, null, emit)
    }

    override suspend fun record(view: () -> StudioView, stop: Deferred<Unit>): ByteArray {
        val clip = ByteArrayOutputStream()
        encode(VideoResolution.R720P, view, stop) { clip.write(it) }
        return clip.toByteArray()
    }

    private suspend fun encode(resolution: VideoResolution, view: () -> StudioView, stop: Deferred<Unit>?, emit: (ByteArray) -> Unit) =
        withContext(Dispatchers.IO) {
            // The album accepts mp42. FFmpeg otherwise selects iso5 for default_base_moof.
            val format = if (stop == null) listOf("-f", "h264") else
                listOf("-movflags", "frag_keyframe+empty_moov", "-brand", "mp42", "-f", "mp4")
            val args = listOf(desktopFfmpegExecutable(), "-hide_banner", "-loglevel", "error", "-nostdin",
                "-f", "rawvideo", "-pixel_format", "bgra", "-video_size", "${resolution.width}x${resolution.height}", "-framerate", "30",
                "-i", "pipe:0", "-an", "-c:v", "libx264", "-preset", "ultrafast", "-tune", "zerolatency",
                "-g", "15", "-pix_fmt", "yuv420p", "-crf", "18", "-maxrate", "6000k", "-bufsize", "3000k")
            val process = ProcessBuilder(args + format + "pipe:1").redirectError(ProcessBuilder.Redirect.INHERIT).start()
            val reader = launch {
                val buffer = ByteArray(65536)
                process.inputStream.use { input ->
                    while (isActive) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        emit(buffer.copyOf(n))
                    }
                }
            }
            try {
                val pixels = ByteArray(resolution.width * resolution.height * 4)
                var previous: StudioView? = null
                val start = TimeSource.Monotonic.markNow()
                var frame = 0L
                process.outputStream.use { output ->
                    do {
                        ensureActive()
                        val pose = view()
                        if (previous != pose) room.render(pose, resolution.width, resolution.height, pixels)
                        previous = pose
                        output.write(pixels)
                        val elapsed = start.elapsedNow().inWholeMilliseconds
                        frame = maxOf(frame + 1, elapsed * 30 / 1000)
                        delay(frame * 1000 / 30 - elapsed)
                    } while (stop?.isCompleted != true)
                }
                withTimeout(5_000) { reader.join() }
                check(process.waitFor(2, java.util.concurrent.TimeUnit.SECONDS) && process.exitValue() == 0)
            } finally {
                process.destroyForcibly()
            }
        }
}
