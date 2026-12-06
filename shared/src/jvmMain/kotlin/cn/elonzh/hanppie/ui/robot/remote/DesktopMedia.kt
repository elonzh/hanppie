package cn.elonzh.hanppie.ui.robot.remote

import cn.elonzh.hanppie.ui.media.desktopFfmpegExecutable
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.robot.media.H264FrameAssembler
import cn.elonzh.hanppie.robot.media.VideoResolution
import cn.elonzh.hanppie.robot.media.countAnnexBSlices
import cn.elonzh.hanppie.ui.i18n.tr
import java.io.EOFException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.sound.sampled.*
import kotlin.concurrent.thread

/** Independent bounded decoder pipes; only owned FFmpeg children are terminated. */
internal class DesktopMedia(
    sound: Boolean,
    private val onVideo: (ByteArray) -> Unit,
    private val onStatus: (String) -> Unit,
    private val pcmSink: ((ByteArray, Int) -> Unit)? = null,
    private val playAudio: Boolean = pcmSink == null,
    executable: String = desktopFfmpegExecutable(),
    videoEnabled: Boolean = true,
    private val resolution: VideoResolution = VideoResolution.R720P,
) : AutoCloseable {
    private val active = AtomicBoolean(true)
    private val threads = java.util.concurrent.CopyOnWriteArrayList<Thread>()
    private val videoQueue = ArrayBlockingQueue<ByteArray>(512)
    private val audioQueue = ArrayBlockingQueue<ByteArray>(64)
    private val processes = java.util.concurrent.CopyOnWriteArrayList<Process>()
    private val health = DecodedFrameHealth()
    private val videoDiscontinuity = AtomicBoolean(false)
    @Volatile private var line: SourceDataLine? = null
    val running: Boolean get() = active.get() && processes.all { it.isAlive }
    fun video(bytes: ByteArray) { if (active.get() && !videoQueue.offer(bytes)) fail(tr(Res.string.video_queue_overflow_restart_video)) }
    fun noteDiscontinuity() { videoDiscontinuity.set(true); health.markDiscontinuity() }
    fun audio(bytes: ByteArray) { if (active.get() && !audioQueue.offer(bytes)) fail(tr(Res.string.audio_queue_overflow_restart_listening)) }

    init {
        try {
            if (videoEnabled) {
                val scale = "scale=${resolution.width}:${resolution.height}"
                val frameSize = resolution.width * resolution.height * 4
                val frameHealth = ArrayBlockingQueue<Boolean>(256)
                val video = launch(executable, listOf("-probesize","32","-analyzeduration","0","-flags","low_delay","-fflags","+discardcorrupt","-err_detect","explode",
                    "-threads","1","-f","h264","-i","pipe:0","-an","-vf","$scale,showinfo","-fps_mode","passthrough",
                    "-pix_fmt","bgra","-enc_time_base","filter","-f","rawvideo","pipe:1"), diagnostics = { message ->
                    health.accept(message)?.let {
                        if (!frameHealth.offer(it)) fail("Video frame metadata overflow")
                    }
                })
                videoWriter(video, videoQueue)
                threads += thread(name = "hanppie-video-output", isDaemon = true) {
                    try {
                        var count = 0
                        while (active.get()) {
                            val frame = ByteArray(frameSize)
                            var offset = 0
                            while (offset < frame.size) {
                                val n = video.inputStream.read(frame, offset, frame.size-offset)
                                if (n < 0) throw EOFException(tr(Res.string.video_decoder_exited))
                                offset += n
                            }
                            val usable = frameHealth.poll(2, TimeUnit.SECONDS)
                                ?: throw IllegalStateException("Video frame metadata missing")
                            if (!usable) continue // Retain the last good image until a clean intra frame.
                            onVideo(frame)
                            if (++count == 1) onStatus("")
                        }
                    } catch (e: Exception) { if (active.get()) fail(e.message ?: tr(Res.string.video_decoding_failed)) }
                }
            }
            if (sound) {
                val audio = launch(executable, listOf("-probesize","32","-analyzeduration","0","-f","ogg","-i","pipe:0",
                    "-vn","-ar","48000","-ac","1","-f","s16le","pipe:1"))
                val ogg = OpusOgg()
                audio.outputStream.write(ogg.headers()); audio.outputStream.flush()
                writer(audio, audioQueue, ogg::packet)
                threads += thread(name = "hanppie-audio-output", isDaemon = true) {
                    try {
                        if (playAudio) {
                            val format = AudioFormat(48000f,16,1,true,false)
                            val output = AudioSystem.getSourceDataLine(format)
                            line = output; output.open(format, 9600); output.start()
                        }
                        val bytes = ByteArray(3840)
                        while (active.get()) {
                            val n = audio.inputStream.readNBytes(bytes, 0, bytes.size)
                            if (n == 0 || n % 2 != 0) throw EOFException(tr(Res.string.audio_decoder_exited))
                            pcmSink?.invoke(bytes,n)
                            if (playAudio) line?.write(bytes,0,n)

                        }
                    } catch (e: Exception) { if (active.get()) fail(e.message ?: tr(Res.string.audio_playback_failed)) }
                }
            }
        } catch (e: Exception) { close(); throw IllegalStateException(tr(Res.string.cannot_start_media_component,e.message),e) }
    }
    private fun launch(executable: String, args: List<String>, diagnostics: ((String) -> Unit)? = null): Process {
        val process = ProcessBuilder(listOf(executable,"-hide_banner","-loglevel", if (diagnostics == null) "error" else "info", "-nostdin") + args).start()
        processes += process
        threads += thread(name = "hanppie-codec-errors", isDaemon = true) {
            // Drain stderr so a malformed stream cannot block the child. No device media is logged.
            runCatching { process.errorStream.bufferedReader().useLines { lines -> lines.forEach { diagnostics?.invoke(it) } } }
        }
        return process
    }
    private fun videoWriter(process: Process, queue: ArrayBlockingQueue<ByteArray>) {
        threads += thread(name = "hanppie-codec-input", isDaemon = true) {
            val assembler = H264FrameAssembler()
            try {
                while (active.get()) {
                    if (videoDiscontinuity.getAndSet(false)) assembler.reset()
                    val bytes = queue.poll(100, TimeUnit.MILLISECONDS) ?: continue
                    if (videoDiscontinuity.getAndSet(false)) assembler.reset()
                    for (frame in assembler.accept(bytes)) {
                        if (frame.keyFrame && !frame.refreshComplete) {
                            health.noteGdrWaveStart(countAnnexBSlices(frame.bytes).coerceAtLeast(2))
                        }
                        val payload = if (frame.configChanged || frame.keyFrame) frame.withParameterSets() else frame.bytes
                        process.outputStream.write(payload)
                        process.outputStream.flush()
                    }
                }
            } catch (e: Exception) { if (active.get()) fail(e.message ?: tr(Res.string.media_transport_failed)) }
        }
    }
    private fun writer(process: Process, queue: ArrayBlockingQueue<ByteArray>, transform: (ByteArray) -> ByteArray = { it }) {
        threads += thread(name = "hanppie-codec-input", isDaemon = true) {
            try {
                while (active.get()) {
                    val bytes = queue.poll(100,TimeUnit.MILLISECONDS) ?: continue
                    process.outputStream.write(transform(bytes)); process.outputStream.flush()
                }
            } catch (e: Exception) { if (active.get()) fail(e.message ?: tr(Res.string.media_transport_failed)) }
        }
    }
    private fun fail(message: String) {
        if (active.getAndSet(false)) {
            onStatus(tr(Res.string.media_error_value,message))
            processes.forEach { it.destroyForcibly() }
            line?.stop(); line?.close()
        }
    }
    override fun close() {
        active.set(false)
        processes.forEach { it.destroyForcibly() }
        line?.stop(); line?.close(); line = null
        threads.forEach { if (it !== Thread.currentThread()) it.join(1000) }
        processes.forEach { it.waitFor(1,TimeUnit.SECONDS) }
        videoQueue.clear(); audioQueue.clear()
    }
}

internal fun saveDesktopPhoto(frame: ByteArray, resolution: VideoResolution = VideoResolution.R720P, output: Path): String {
    require(frame.size == resolution.width * resolution.height * 4)
    val image = org.jetbrains.skia.Image.makeRaster(
        org.jetbrains.skia.ImageInfo(resolution.width, resolution.height, org.jetbrains.skia.ColorType.BGRA_8888,
            org.jetbrains.skia.ColorAlphaType.OPAQUE), frame, resolution.width * 4)
    val encoded = checkNotNull(image.encodeToData(org.jetbrains.skia.EncodedImageFormat.JPEG, 95))
    val temporary = output.resolveSibling("${output.fileName}.part")
    try {
        output.parent?.let { Files.createDirectories(it) }
        Files.write(temporary, encoded.bytes)
        Files.move(temporary, output, StandardCopyOption.REPLACE_EXISTING)
    } finally {
        runCatching { Files.deleteIfExists(temporary) }
        encoded.close()
        image.close()
    }
    return output.toString()
}

/** Records already decoded frames, so recording can start at any displayed frame. */
internal class DesktopVideoRecorder(
    private val executable: String = desktopFfmpegExecutable(),
    private val output: Path,
    private val withAudio: Boolean = false,
    private val resolution: VideoResolution = VideoResolution.R720P,
) {
    private val temporary = output.resolveSibling("${output.fileName}.part")
    private val videoTemporary = output.resolveSibling("${output.fileName}.video.part")
    private val audioTemporary = output.resolveSibling("${output.fileName}.audio.pcm")
    private val closing = AtomicBoolean(false)
    private val writeLock = java.util.concurrent.locks.ReentrantLock()
    private val audioLock = java.util.concurrent.locks.ReentrantLock()
    private val errors = StringBuilder()
    private val audioOutput = try {
        output.parent?.let { Files.createDirectories(it) }
        if (withAudio) Files.newOutputStream(audioTemporary) else null
    } catch (error: Exception) {
        cleanupTemporaryFiles()
        throw error
    }
    private val process = try {
        ProcessBuilder(executable, "-hide_banner", "-loglevel", "error", "-nostdin", "-y",
            "-f", "rawvideo", "-pix_fmt", "bgra", "-s", "${resolution.width}x${resolution.height}", "-r", "30", "-i", "pipe:0", "-an",
            "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p", "-movflags", "+faststart",
            "-f", "mp4", videoTemporary.toString()).start()
    } catch (error: Exception) {
        runCatching { audioOutput?.close() }
        cleanupTemporaryFiles()
        throw error
    }
    private val errorThread = thread(name = "hanppie-recorder-errors", isDaemon = true) {
        process.errorStream.bufferedReader().useLines { lines ->
            lines.forEach { line -> synchronized(errors) { if (errors.length < 4096) errors.appendLine(line) } }
        }
    }
    private var frames = 0
    private var audioBytes = 0L

    fun frame(bytes: ByteArray) {
        if (closing.get()) return
        require(bytes.size == resolution.width * resolution.height * 4)
        writeLock.lock()
        try {
            if (closing.get()) return
            process.outputStream.write(bytes)
            frames++
        } finally {
            writeLock.unlock()
        }
    }

    fun audio(bytes: ByteArray, size: Int = bytes.size) {
        if (closing.get() || !withAudio) return
        require(size in 0..bytes.size && size % 2 == 0)
        audioLock.lock()
        try {
            if (closing.get()) return
            audioOutput?.write(bytes, 0, size)
            audioBytes += size
        } finally {
            audioLock.unlock()
        }
    }

    fun finish(): String {
        check(closing.compareAndSet(false, true)) { "Recording already finished" }
        var timedOutWaitingWriter = false
        if (writeLock.tryLock(15, TimeUnit.SECONDS)) {
            try {
                runCatching { process.outputStream.close() }
            } finally {
                writeLock.unlock()
            }
        } else {
            timedOutWaitingWriter = true
            process.destroyForcibly()
            runCatching { process.outputStream.close() }
        }
        audioLock.lock()
        try {
            audioOutput?.close()
        } finally {
            audioLock.unlock()
        }
        if (timedOutWaitingWriter || !process.waitFor(15, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            check(process.waitFor(2, TimeUnit.SECONDS)) { "FFmpeg recorder did not stop" }
            cleanupTemporaryFiles()
            error("FFmpeg recorder did not stop")
        }
        errorThread.join(1000)
        val detail = synchronized(errors) { errors.toString().trim() }
        if (frames == 0 || process.exitValue() != 0) {
            cleanupTemporaryFiles()
            error(detail.ifBlank { "FFmpeg did not produce a recording" })
        }
        try {
            if (withAudio) {
                check(audioBytes > 0) { tr(Res.string.no_robot_audio_recorded) }
                muxAudio()
            } else {
                Files.move(videoTemporary, temporary, StandardCopyOption.REPLACE_EXISTING)
            }
            Files.move(temporary, output, StandardCopyOption.REPLACE_EXISTING)
            return output.toString()
        } catch (error: Exception) {
            Files.deleteIfExists(output)
            throw error
        } finally {
            cleanupTemporaryFiles()
        }
    }

    fun discard() {
        if (!closing.compareAndSet(false, true)) return
        process.destroyForcibly()
        runCatching { process.outputStream.close() }
        if (audioLock.tryLock(2, TimeUnit.SECONDS)) {
            try {
                runCatching { audioOutput?.close() }
            } finally {
                audioLock.unlock()
            }
        } else {
            runCatching { audioOutput?.close() }
        }
        process.waitFor(2, TimeUnit.SECONDS)
        cleanupTemporaryFiles()
    }

    private fun muxAudio() {
        val mux = ProcessBuilder(executable, "-hide_banner", "-loglevel", "error", "-nostdin", "-y",
            "-i", videoTemporary.toString(), "-f", "s16le", "-ar", "48000", "-ac", "1", "-i", audioTemporary.toString(),
            "-map", "0:v:0", "-map", "1:a:0", "-c:v", "copy", "-c:a", "aac", "-af", "apad", "-shortest", "-movflags", "+faststart",
            "-f", "mp4", temporary.toString()).start()
        val muxErrors = StringBuilder()
        val muxErrorThread = thread(name = "hanppie-recorder-mux-errors", isDaemon = true) {
            mux.errorStream.bufferedReader().useLines { lines ->
                lines.forEach { line -> if (muxErrors.length < 4096) muxErrors.appendLine(line) }
            }
        }
        if (!mux.waitFor(15, TimeUnit.SECONDS)) {
            mux.destroyForcibly()
            check(mux.waitFor(2, TimeUnit.SECONDS)) { "FFmpeg audio muxer did not stop" }
        }
        muxErrorThread.join(1000)
        check(mux.exitValue() == 0) { muxErrors.toString().trim().ifBlank { "FFmpeg did not mux robot audio" } }
    }

    private fun cleanupTemporaryFiles() {
        Files.deleteIfExists(temporary)
        Files.deleteIfExists(videoTemporary)
        Files.deleteIfExists(audioTemporary)
    }
}

/** FFmpeg showinfo describes each output frame; decode errors invalidate dependent P/B frames. */
internal class DecodedFrameHealth {
    private var referencesDamaged = true
    private var frameError = false
    private var gdrFramesRemaining = 0
    @Synchronized fun markDiscontinuity() {
        referencesDamaged = true
        gdrFramesRemaining = 0
    }
    @Synchronized fun noteGdrWaveStart(waveFrames: Int) {
        referencesDamaged = true
        gdrFramesRemaining = waveFrames.coerceAtLeast(1)
    }
    @Synchronized fun accept(line: String): Boolean? {
        val message = line.lowercase()
        val decoderMessage = "[h264 @" in message || "[dec:h264 @" in message
        if (decoderMessage && ("error" in message || "corrupt" in message || "concealing" in message ||
            "invalid" in message || "missing picture" in message || "reference picture missing" in message)) {
            referencesDamaged = true
            gdrFramesRemaining = 0
            frameError = true
        }
        if ("showinfo" !in line || "iskey:" !in line || " n:" !in line) return null
        if (gdrFramesRemaining > 0) {
            if (!frameError) {
                gdrFramesRemaining--
                if (gdrFramesRemaining == 0) referencesDamaged = false
            }
        } else if (("iskey:1" in line || "type:I" in line) && !frameError) {
            referencesDamaged = false
        }
        val usable = !referencesDamaged && !frameError
        frameError = false
        return usable
    }
}
