package cn.elonzh.hanppie.ui.robot.remote

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.*
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.PixelCopy
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import cn.elonzh.hanppie.ui.i18n.uiText
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.robot.media.H264FrameAssembler
import cn.elonzh.hanppie.robot.media.VideoResolution
import cn.elonzh.hanppie.ui.app.ConsoleController
import cn.elonzh.hanppie.ui.design.HanppieDesignTokens
import cn.elonzh.hanppie.ui.design.WorkbenchGlyph
import cn.elonzh.hanppie.ui.i18n.tr
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.*

/** Codec work never runs on the UDP receiver or UI thread. Queues are bounded. */
internal class RobotDecoder(
    private val surface: Surface,
    private val audio: Boolean,
    private val report: (String, Boolean) -> Unit,
    private val onRecordingStopped: () -> Unit = {},
    private val onRecordingError: (String) -> Unit = {},
    private val resolution: VideoResolution = VideoResolution.R720P,
) : AutoCloseable {
    val videoFrameAt = MutableStateFlow<TimeMark?>(null)
    private val videoQueue = ArrayBlockingQueue<ByteArray>(512)
    private val audioQueue = ArrayBlockingQueue<ByteArray>(64)
    private val active = AtomicBoolean(true)
    private val discontinuity = AtomicBoolean(false)
    private val recorder = AtomicReference<AndroidVideoRecorder?>(null)
    fun video(bytes: ByteArray) { if (!videoQueue.offer(bytes)) resetStream() }
    fun resetStream() { videoQueue.clear(); discontinuity.set(true) }
    fun audio(bytes: ByteArray) { if (audio && !audioQueue.offer(bytes)) { audioQueue.poll(); audioQueue.offer(bytes) } }
    @Synchronized fun startRecording(context: Context) {
        check(recorder.get() == null) { tr(Res.string.recording_already_running) }
        val next = AndroidVideoRecorder(context, audio, resolution)
        recorder.set(next)
    }
    @Synchronized fun stopRecording(): String? = recorder.getAndSet(null)?.finish()
    private fun drainVideoOutput(decoder: MediaCodec, info: MediaCodec.BufferInfo) {
        var output = decoder.dequeueOutputBuffer(info, 0)
        while (output >= 0) {
            val frameAt = if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && surface.isValid) {
                TimeSource.Monotonic.markNow()
            } else null
            decoder.releaseOutputBuffer(output, frameAt != null)
            // Surface render callbacks can arrive late or be omitted by MediaCodec.
            if (frameAt != null) videoFrameAt.value = frameAt
            output = decoder.dequeueOutputBuffer(info, 0)
        }
    }
    private val videoThread = Thread({
        var codec: MediaCodec? = null
        try {
            val assembler = H264FrameAssembler()
            var stamp = 0L
            val info = MediaCodec.BufferInfo()
            while (active.get()) {
                if (discontinuity.getAndSet(false)) {
                    assembler.reset()
                    codec?.let { activeCodec ->
                        runCatching { activeCodec.flush() }.onFailure {
                            runCatching { activeCodec.stop() }
                            activeCodec.release()
                            codec = null
                        }
                    }
                }
                val chunk = videoQueue.poll(30, TimeUnit.MILLISECONDS)
                if (chunk == null) {
                    codec?.let { drainVideoOutput(it, info) }
                    continue
                }
                for (frame in assembler.accept(chunk)) {
                    val decoder = if (codec == null || frame.configChanged) {
                        codec?.let { previous ->
                            runCatching { previous.stop() }
                            previous.release()
                            codec = null
                        }
                        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, resolution.width, resolution.height)
                        format.setByteBuffer("csd-0", ByteBuffer.wrap(frame.sps))
                        format.setByteBuffer("csd-1", ByteBuffer.wrap(frame.pps))
                        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 2_000_000)
                        // Assign codec before configure/start so finally always releases on partial failure (R2-ARCH-13).
                        val created = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                        codec = created
                        created.configure(format, surface, null, 0)
                        created.start()
                        created
                    } else codec
                    recorder.get()?.let { activeRecorder ->
                        runCatching { activeRecorder.frame(frame.bytes, frame.sps, frame.pps, System.nanoTime() / 1_000) }.onFailure { error ->
                            if (recorder.compareAndSet(activeRecorder, null)) {
                                runCatching { activeRecorder.discard() }
                                onRecordingStopped()
                                // Recording errors must never tear down healthy live video playback (R2-ARCH-12).
                                onRecordingError(tr(Res.string.recording_failed_value,
                                    error.message ?: error.javaClass.simpleName))
                            }
                        }
                    }
                    var index = -1
                    for (attempt in 0 until 5) {
                        drainVideoOutput(decoder, info)
                        index = decoder.dequeueInputBuffer(10_000)
                        if (index >= 0 || !active.get() || discontinuity.get()) break
                    }
                    if (!active.get() || discontinuity.get()) break
                    if (index >= 0) {
                        val buffer = requireNotNull(decoder.getInputBuffer(index)); buffer.clear()
                        check(frame.bytes.size <= buffer.remaining()) { tr(Res.string.video_frame_exceeds_decoder_buffer) }
                        buffer.put(frame.bytes)
                        decoder.queueInputBuffer(index, 0, frame.bytes.size, stamp, 0)
                        stamp += 33333
                        drainVideoOutput(decoder, info)
                    } else {
                        discontinuity.set(true)
                        break
                    }
                }
            }
        } catch (e: Exception) { if (active.get()) report(tr(Res.string.video_error_value,e.message),false) }
        finally { runCatching { codec?.stop() }; codec?.release() }
    }, "hanppie-video").apply { start() }
    private val audioThread = if (audio) Thread({
        var codec: MediaCodec? = null; var track: AudioTrack? = null
        try {
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, 48000, 1)
            val head = "OpusHead".toByteArray() + byteArrayOf(1,1,0,0,0x80.toByte(),0xbb.toByte(),0,0,0,0,0)
            format.setByteBuffer("csd-0", ByteBuffer.wrap(head))
            format.setByteBuffer("csd-1", ByteBuffer.allocate(8).order(ByteOrder.nativeOrder()).putLong(0).apply { flip() })
            format.setByteBuffer("csd-2", ByteBuffer.allocate(8).order(ByteOrder.nativeOrder()).putLong(80000000).apply { flip() })
            val createdCodec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
            codec = createdCodec
            createdCodec.configure(format, null, null, 0)
            createdCodec.start()
            val createdTrack = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(AudioTrack.getMinBufferSize(48000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT) * 2).build()
            track = createdTrack
            createdTrack.play()
            val info = MediaCodec.BufferInfo(); var stamp = 0L
            while (active.get()) {
                val packet = audioQueue.poll(30, TimeUnit.MILLISECONDS) ?: continue
                val input = createdCodec.dequeueInputBuffer(10000)
                if (input >= 0) {
                    createdCodec.getInputBuffer(input)!!.apply { clear(); put(packet) }
                    createdCodec.queueInputBuffer(input, 0, packet.size, stamp, 0); stamp += 20000
                }
                var output = createdCodec.dequeueOutputBuffer(info, 10000)
                while (output >= 0) {
                    createdCodec.getOutputBuffer(output)?.let { buffer ->
                        buffer.position(info.offset); buffer.limit(info.offset + info.size)
                        val pcm = ByteArray(info.size)
                        buffer.get(pcm)
                        recorder.get()?.let { activeRecorder ->
                            runCatching { activeRecorder.audio(pcm, System.nanoTime() / 1_000) }.onFailure { error ->
                                if (recorder.compareAndSet(activeRecorder, null)) {
                                    runCatching { activeRecorder.discard() }
                                    onRecordingStopped()
                                    onRecordingError(tr(Res.string.recording_failed_value,
                                        error.message ?: error.javaClass.simpleName))
                                }
                            }
                        }
                        buffer.position(info.offset); buffer.limit(info.offset + info.size)
                        val written = createdTrack.write(buffer, info.size, AudioTrack.WRITE_BLOCKING)
                        check(written >= 0) { tr(Res.string.audio_playback_failed_value,written) }
                    }
                    createdCodec.releaseOutputBuffer(output, false)
                    output = createdCodec.dequeueOutputBuffer(info, 0)
                }
            }
        } catch (e: Exception) { if (active.get()) report(tr(Res.string.audio_error_value,e.message),true) }
        finally { runCatching { track?.stop() }; track?.release(); runCatching { codec?.stop() }; codec?.release() }
    }, "hanppie-audio").apply { start() } else null
    override fun close() {
        active.set(false); videoThread.join(1000); audioThread?.join(1000)
        recorder.getAndSet(null)?.let { runCatching { it.finish() }
            .onFailure { error -> onRecordingError(tr(Res.string.recording_failed_value,
                error.message ?: error.javaClass.simpleName)) } }
    }
}

private class AndroidVideoOutput(private val context: Context) {
    private val resolver = context.contentResolver
    private val name = androidMediaName("mp4")
    private val uri: Uri?
    private val file: File?
    private val descriptor: android.os.ParcelFileDescriptor?
    val muxer: MediaMuxer
    val displayPath: String

    init {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Hanppie")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val insertedUri = checkNotNull(resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values))
            var openedDescriptor: android.os.ParcelFileDescriptor? = null
            try {
                openedDescriptor = checkNotNull(resolver.openFileDescriptor(insertedUri, "rw"))
                val createdMuxer = MediaMuxer(openedDescriptor.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                uri = insertedUri
                file = null
                descriptor = openedDescriptor
                muxer = createdMuxer
                displayPath = "${Environment.DIRECTORY_MOVIES}/Hanppie/$name"
            } catch (error: Throwable) {
                runCatching { openedDescriptor?.close() }
                runCatching { resolver.delete(insertedUri, null, null) }
                throw error
            }
        } else {
            uri = null
            descriptor = null
            val directory = checkNotNull(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)).resolve("Hanppie")
            check(directory.mkdirs() || directory.isDirectory)
            val createdFile = directory.resolve(name)
            try {
                muxer = MediaMuxer(createdFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                file = createdFile
                displayPath = createdFile.absolutePath
            } catch (error: Throwable) {
                runCatching { createdFile.delete() }
                throw error
            }
        }
    }

    fun complete(success: Boolean) {
        val closeResult = runCatching { descriptor?.close() }
        try {
            if (uri != null) {
                if (success) resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                else resolver.delete(uri, null, null)
            } else if (!success) file?.delete()
        } finally { closeResult.getOrThrow() }
    }
}

private class AndroidVideoRecorder(
    context: Context,
    private val withAudio: Boolean,
    private val resolution: VideoResolution = VideoResolution.R720P,
) {
    private data class Sample(val bytes: ByteArray, val timestamp: Long, val flags: Int)

    private val output = AndroidVideoOutput(context.applicationContext)
    private val muxer = output.muxer
    private val audioEncoder: MediaCodec? = if (withAudio) {
        var createdEncoder: MediaCodec? = null
        try {
            createdEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, 48_000, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 96_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 8_192)
            }
            createdEncoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            createdEncoder.start()
            createdEncoder
        } catch (error: Throwable) {
            runCatching { createdEncoder?.stop() }
            runCatching { createdEncoder?.release() }
            runCatching { muxer.release() }
            runCatching { output.complete(false) }
            throw error
        }
    } else null
    private val pendingVideo = ArrayDeque<Sample>()
    private val pendingAudio = ArrayDeque<Sample>()
    private var videoTrack = -1
    private var audioTrack = -1
    private var started = false
    private var closed = false
    private var firstTimestamp = -1L
    private var lastVideoPts = -1L
    private var lastAudioPts = -1L
    private var videoSamples = 0
    private var audioSamples = 0
    private var audioInputs = 0
    private var lastAudioTimestamp = 0L

    @Synchronized fun frame(bytes: ByteArray, sps: ByteArray?, pps: ByteArray?, timestamp: Long) {
        if (closed) return
        val sample = bytes.withoutNalTypes(setOf(7, 8))
        if (sample.isEmpty()) return
        val keyFrame = sample.isIntraFrame()
        if (videoTrack < 0) {
            if (!keyFrame || sps == null || pps == null) return
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, resolution.width, resolution.height).apply {
                setByteBuffer("csd-0", ByteBuffer.wrap(sps))
                setByteBuffer("csd-1", ByteBuffer.wrap(pps))
                setInteger(MediaFormat.KEY_FRAME_RATE, 30)
            }
            videoTrack = muxer.addTrack(format)
            firstTimestamp = timestamp
            startMuxerIfReady()
        }
        val next = Sample(sample, timestamp, if (keyFrame) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
        if (started) write(videoTrack, next) else {
            check(pendingVideo.size < 300) { tr(Res.string.no_robot_audio_recorded) }
            pendingVideo.addLast(next)
        }
    }

    @Synchronized fun audio(bytes: ByteArray, timestamp: Long) {
        if (closed || !withAudio || bytes.isEmpty()) return
        require(bytes.size % 2 == 0)
        val encoder = checkNotNull(audioEncoder)
        var offset = 0
        var attempts = 0
        while (offset < bytes.size) {
            drainAudio(end = false)
            val index = encoder.dequeueInputBuffer(10_000)
            if (index < 0) {
                check(++attempts < 100) { tr(Res.string.audio_encoder_not_accepting_input) }
                continue
            }
            attempts = 0
            val buffer = checkNotNull(encoder.getInputBuffer(index)).apply { clear() }
            var size = minOf(buffer.remaining(), bytes.size - offset)
            size -= size % 2
            check(size > 0)
            buffer.put(bytes, offset, size)
            val sampleTimestamp = timestamp + (offset / 2L) * 1_000_000L / 48_000L
            encoder.queueInputBuffer(index, 0, size, sampleTimestamp, 0)
            offset += size
            audioInputs += size
            lastAudioTimestamp = sampleTimestamp + (size / 2L) * 1_000_000L / 48_000L
        }
        drainAudio(end = false)
    }

    @Synchronized fun finish(): String {
        check(!closed) { tr(Res.string.recording_already_finished) }
        closed = true
        var success = false
        try {
            if (withAudio) {
                check(audioInputs > 0) { tr(Res.string.no_robot_audio_recorded) }
                finishAudio()
            }
            check(started && videoSamples > 0) { tr(Res.string.no_key_frame_recorded) }
            check(!withAudio || audioSamples > 0) { tr(Res.string.no_robot_audio_recorded) }
            muxer.stop()
            success = true
            return output.displayPath
        } finally {
            runCatching { audioEncoder?.stop() }
            runCatching { audioEncoder?.release() }
            val releaseResult = runCatching { muxer.release() }
            output.complete(success)
            releaseResult.getOrThrow()
        }
    }

    @Synchronized fun discard() {
        if (closed) return
        closed = true
        runCatching { audioEncoder?.stop() }
        runCatching { audioEncoder?.release() }
        if (started) runCatching { muxer.stop() }
        runCatching { muxer.release() }
        runCatching { output.complete(false) }
    }

    private fun finishAudio() {
        val encoder = checkNotNull(audioEncoder)
        var attempts = 0
        while (true) {
            val index = encoder.dequeueInputBuffer(10_000)
            if (index >= 0) {
                encoder.queueInputBuffer(index, 0, 0, lastAudioTimestamp, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                break
            }
            check(++attempts < 100) { tr(Res.string.audio_encoder_did_not_stop) }
        }
        drainAudio(end = true)
    }

    private fun drainAudio(end: Boolean) {
        val encoder = checkNotNull(audioEncoder)
        val info = MediaCodec.BufferInfo()
        var emptyPolls = 0
        while (true) {
            val index = encoder.dequeueOutputBuffer(info, if (end) 10_000 else 0)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!end || ++emptyPolls >= 100) {
                        check(!end) { tr(Res.string.audio_encoder_did_not_stop) }
                        return
                    }
                }
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    check(audioTrack < 0)
                    audioTrack = muxer.addTrack(encoder.outputFormat)
                    startMuxerIfReady()
                }
                index >= 0 -> {
                    emptyPolls = 0
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        val buffer = checkNotNull(encoder.getOutputBuffer(index)).apply {
                            position(info.offset); limit(info.offset + info.size)
                        }
                        val encoded = ByteArray(info.size)
                        buffer.get(encoded)
                        val sample = Sample(encoded, info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv())
                        if (started) write(audioTrack, sample) else {
                            check(pendingAudio.size < 300) { tr(Res.string.no_key_frame_recorded) }
                            pendingAudio.addLast(sample)
                        }
                    }
                    val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    encoder.releaseOutputBuffer(index, false)
                    if (eos) return
                }
            }
        }
    }

    private fun startMuxerIfReady() {
        if (started || videoTrack < 0 || (withAudio && audioTrack < 0)) return
        muxer.start()
        started = true
        pendingVideo.forEach { write(videoTrack, it) }
        pendingVideo.clear()
        pendingAudio.filter { it.timestamp >= firstTimestamp }.forEach { write(audioTrack, it) }
        pendingAudio.clear()
    }

    private fun write(track: Int, sample: Sample) {
        if (sample.timestamp < firstTimestamp) return
        val rawPts = sample.timestamp - firstTimestamp
        val pts = if (track == videoTrack) {
            val next = if (lastVideoPts >= 0L && rawPts <= lastVideoPts) lastVideoPts + 1L else rawPts
            lastVideoPts = next
            next
        } else {
            val next = if (lastAudioPts >= 0L && rawPts <= lastAudioPts) lastAudioPts + 1L else rawPts
            lastAudioPts = next
            next
        }
        val info = MediaCodec.BufferInfo().apply {
            set(0, sample.bytes.size, pts, sample.flags)
        }
        muxer.writeSampleData(track, ByteBuffer.wrap(sample.bytes), info)
        if (track == videoTrack) videoSamples++ else audioSamples++
    }
}

private fun androidMediaName(extension: String): String {
    val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss-SSS", java.util.Locale.US).format(java.util.Date())
    return "Hanppie-$stamp.$extension"
}

private fun saveAndroidPhoto(context: Context, bitmap: Bitmap): String {
    val name = androidMediaName("jpg")
    if (Build.VERSION.SDK_INT >= 29) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Hanppie")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
        var success = false
        try {
            resolver.openOutputStream(uri, "w")!!.use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            success = true
            return "${Environment.DIRECTORY_PICTURES}/Hanppie/$name"
        } finally { if (!success) resolver.delete(uri, null, null) }
    }
    val directory = checkNotNull(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)).resolve("Hanppie")
    check(directory.mkdirs() || directory.isDirectory)
    val output = directory.resolve(name)
    output.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
    return output.absolutePath
}

@Composable internal actual fun RobotVideo(model: ConsoleController, controls: RemoteMediaController, modifier: Modifier) {
    val preview = LocalVideoPreview.current
    val streamEnabled = LocalVideoStreamEnabled.current
    val mediaState by controls.state.collectAsState()
    val context = LocalContext.current.applicationContext
    val uiScope = rememberCoroutineScope()
    var surface by remember { mutableStateOf<Surface?>(null) }
    var surfaceView by remember { mutableStateOf<SurfaceView?>(null) }
    var decoder by remember { mutableStateOf<RobotDecoder?>(null) }
    var playing by remember { mutableStateOf(true) }
    var sound by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var retryEpoch by remember { mutableStateOf(0L) }
    val state by model.state.collectAsState()
    val connectionRevision = model.currentConnectionRevision
    val cachedFrame = model.videoFrames.image(state.connectedAddress, connectionRevision)
    val display by model.displaySettings.collectAsState()
    val mediaSettings by model.mediaSettings.collectAsState()
    val resolution = mediaSettings.videoResolution
    fun takePhoto() {
        val view = surfaceView ?: return
        if (view.width <= 0 || view.height <= 0 || !state.connected || !playing) return
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        PixelCopy.request(view, bitmap, { result ->
            if (result != PixelCopy.SUCCESS) {
                bitmap.recycle()
                controls.notice(uiText(Res.string.media_photo_failed))
            } else uiScope.launch {
                val saved = withContext(Dispatchers.IO) { runCatching { saveAndroidPhoto(context, bitmap) } }
                bitmap.recycle()
                saved.fold(
                    { controls.notice(uiText(Res.string.media_photo_saved)) },
                    { controls.notice(uiText(Res.string.media_photo_failed)) },
                )
            }
        }, Handler(Looper.getMainLooper()))
    }
    fun toggleRecording() {
        val activeDecoder = decoder ?: return
        if (!state.connected || !playing) return
        if (!recording) try {
            activeDecoder.startRecording(context)
            recording = true
            controls.recording(true)
            runCatching { model.robotCamera.requestKeyFrame() }
        } catch (error: Exception) {
            android.util.Log.w("HanppieVideo", "Local recording start failed: ${error.javaClass.simpleName}: ${error.message}")
            controls.recording(false)
            controls.notice(uiText(Res.string.media_record_failed))
        } else {
            recording = false
            controls.recording(false)
            controls.state.value = controls.state.value.copy(saving = true)
            uiScope.launch {
                val saved = withContext(Dispatchers.IO) { runCatching { activeDecoder.stopRecording() } }
                controls.state.value = controls.state.value.copy(saving = false)
                saved.fold(
                    { path -> controls.notice(uiText(if (path != null) Res.string.media_video_saved else Res.string.media_record_failed)) },
                    { error ->
                        android.util.Log.w("HanppieVideo", "Local recording stop failed: ${error.javaClass.simpleName}: ${error.message}")
                        controls.notice(uiText(Res.string.media_record_failed))
                    },
                )
            }
        }
    }
    LaunchedEffect(preview) {
        if (preview) { if (recording) toggleRecording(); sound = false; playing = true }
    }
    LaunchedEffect(controls) {
        var previous = controls.requests.value
        controls.requests.collect { request ->
            if (request.video != previous.video) playing = !playing
            if (request.retryVideo != previous.retryVideo) { playing = true; retryEpoch += 1 }
            if (request.photo != previous.photo) takePhoto()
            if (request.recording != previous.recording) toggleRecording()
            if (request.robotMicrophone != previous.robotMicrophone && !recording) { sound = !sound; if (sound) playing = true }
            previous = request
        }
    }
    SideEffect { controls.state.value = controls.state.value.copy(playing = playing, sound = sound) }

    fun retainFrame() {
        val view = surfaceView ?: return
        if (view.width <= 0 || view.height <= 0 || !controls.state.value.videoReady) return
        val address = state.connectedAddress
        val revision = connectionRevision
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        runCatching {
            PixelCopy.request(view, bitmap, { result ->
                if (result == PixelCopy.SUCCESS) model.videoFrames.publishSnapshot(address, bitmap.asImageBitmap(), connectionRevision = revision) else bitmap.recycle()
            }, Handler(Looper.getMainLooper()))
        }.onFailure { bitmap.recycle() }
    }
    DisposableEffect(surface, playing, streamEnabled, sound, state.connected, state.connectedAddress, connectionRevision, resolution, retryEpoch) {
        controls.videoReady(false)
        if (!playing || !streamEnabled || !state.connected) {
            model.videoFrames.clearFreshness()
        }
        if (!playing) { controls.discardPreview() }
        val decoderActive = AtomicBoolean(true)
        val connectedAddress = state.connectedAddress
        val connectedRevision = connectionRevision
        val activeDecoder = if (surface != null && playing && streamEnabled && state.connected) RobotDecoder(surface!!, sound,
            report = { message, isAudio ->
                if (message.isNotBlank() && decoderActive.get()) uiScope.launch {
                    if (!decoderActive.get()) return@launch
                    if (isAudio) controls.notice(uiText(Res.string.media_audio_failed))
                    else { playing = false; controls.videoFailed(uiText(Res.string.media_video_failed)) }
                }
            },
            onRecordingStopped = { if (decoderActive.get()) uiScope.launch { recording = false; controls.recording(false) } },
            onRecordingError = { if (decoderActive.get()) uiScope.launch { controls.notice(uiText(Res.string.media_record_failed)) } },
            resolution = resolution) else null
        val frameObserver = activeDecoder?.let { source ->
            uiScope.launch {
                source.videoFrameAt.collect { frameAt ->
                    if (frameAt != null && decoderActive.get()) {
                        model.videoFrames.recordLiveFrame(connectedAddress, frameAt, connectedRevision)
                        controls.videoReady(true)
                    }
                }
            }
        }
        decoder = activeDecoder
        if (activeDecoder != null) {
            model.videoSink = activeDecoder::video
            model.videoDiscontinuitySink = activeDecoder::resetStream
            model.audioSink = activeDecoder::audio
            model.startMedia(sound)
        }
        onDispose {
            decoderActive.set(false)
            frameObserver?.cancel()
            retainFrame()
            controls.videoReady(false)
            model.videoFrames.clearFreshness()
            if (decoder === activeDecoder) decoder = null
            recording = false
            controls.recording(false)
            if (activeDecoder != null) {
                model.stopMedia()
                kotlin.concurrent.thread(name = "hanppie-android-video-close", isDaemon = true) {
                    activeDecoder.close()
                }
            }
        }
    }
    Box(modifier.background(Color.Black)) {
        VideoPicture(resolution.width, resolution.height, display.fillVideo) {
            AndroidView(factory = { viewContext -> SurfaceView(viewContext).apply {
                isClickable = false
                isFocusable = false
                isFocusableInTouchMode = false
                surfaceView = this
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) { surface = holder.surface }
                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
                    override fun surfaceDestroyed(holder: SurfaceHolder) { surface = null }
                })
            } }, modifier = Modifier.fillMaxSize())
            if (!mediaState.videoReady) cachedFrame?.let {
                Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
        }
    }
}
