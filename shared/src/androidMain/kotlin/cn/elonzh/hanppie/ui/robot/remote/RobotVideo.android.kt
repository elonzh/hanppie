package cn.elonzh.hanppie.ui.robot.remote

import android.graphics.Bitmap
import android.media.*
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import cn.elonzh.hanppie.ui.i18n.uiText
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.robot.media.H264FrameAssembler
import cn.elonzh.hanppie.robot.media.VideoResolution
import cn.elonzh.hanppie.ui.app.ConsoleController
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.robot.album.MediaContent
import io.github.vinceglb.filekit.path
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
    private val onRecordingSaved: () -> Unit = {},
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
    @Synchronized fun startRecording(destination: File) {
        check(recorder.get() == null) { tr(Res.string.recording_already_running) }
        val next = AndroidVideoRecorder(destination, audio, resolution)
        recorder.set(next)
    }
    @Synchronized fun stopRecording(): String? = recorder.getAndSet(null)?.finish()
    private var cleanRenderStamp = Long.MAX_VALUE
    private fun drainVideoOutput(decoder: MediaCodec, info: MediaCodec.BufferInfo) {
        var output = decoder.dequeueOutputBuffer(info, 0)
        while (output >= 0) {
            val ready = info.size > 0 &&
                info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 &&
                info.presentationTimeUs >= cleanRenderStamp &&
                surface.isValid
            val frameAt = if (ready) TimeSource.Monotonic.markNow() else null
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
                    cleanRenderStamp = Long.MAX_VALUE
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
                        cleanRenderStamp = Long.MAX_VALUE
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
                        if (frame.refreshComplete && cleanRenderStamp == Long.MAX_VALUE) {
                            cleanRenderStamp = stamp
                        }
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
        recorder.getAndSet(null)?.let {
            runCatching { it.finish() }
                .onSuccess { onRecordingSaved() }
                .onFailure { error ->
                    onRecordingError(tr(Res.string.recording_failed_value, error.message ?: error.javaClass.simpleName))
                }
        }
    }
}

private class AndroidVideoOutput(private val destination: File) {
    private val temporary: File
    val muxer: MediaMuxer
    val displayPath: String = destination.absolutePath

    init {
        val parent = destination.parentFile
        check(parent == null || parent.mkdirs() || parent.isDirectory)
        temporary = File(parent, "${destination.name}.part")
        try {
            muxer = MediaMuxer(temporary.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        } catch (error: Throwable) {
            runCatching { temporary.delete() }
            throw error
        }
    }

    fun complete(success: Boolean) {
        if (success) {
            if (destination.exists()) destination.delete()
            if (!temporary.renameTo(destination)) {
                try {
                    temporary.copyTo(destination, overwrite = true)
                    temporary.delete()
                } catch (error: Throwable) {
                    runCatching { destination.delete() }
                    runCatching { temporary.delete() }
                    throw error
                }
            }
        } else {
            runCatching { temporary.delete() }
            runCatching { destination.delete() }
        }
    }
}

private class AndroidVideoRecorder(
    destination: File,
    private val withAudio: Boolean,
    private val resolution: VideoResolution = VideoResolution.R720P,
) {
    private data class Sample(val bytes: ByteArray, val timestamp: Long, val flags: Int)

    private val output = AndroidVideoOutput(destination)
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
    private var waitingStartedAtMicros = -1L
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
        val fullIntra = sample.isFullIntraFrame()
        val keyFrame = fullIntra || sample.isIntraFrame()
        if (videoTrack < 0) {
            if (waitingStartedAtMicros < 0L) waitingStartedAtMicros = timestamp
            val allowGdrFallback = timestamp - waitingStartedAtMicros >= 600_000L
            val canStart = fullIntra || (allowGdrFallback && keyFrame)
            if (!canStart || sps == null || pps == null) return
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

private fun saveAndroidPhoto(bitmap: Bitmap, destination: File): String {
    val parent = destination.parentFile
    check(parent == null || parent.mkdirs() || parent.isDirectory)
    val temporary = File(parent, "${destination.name}.part")
    try {
        temporary.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
        if (destination.exists()) destination.delete()
        if (!temporary.renameTo(destination)) {
            temporary.copyTo(destination, overwrite = true)
            temporary.delete()
        }
        return destination.absolutePath
    } catch (error: Throwable) {
        runCatching { destination.delete() }
        throw error
    } finally {
        runCatching { temporary.delete() }
    }
}

@Composable internal actual fun RobotVideo(model: ConsoleController, controls: RemoteMediaController, modifier: Modifier) {
    val preview = LocalVideoPreview.current
    val streamEnabled = LocalVideoStreamEnabled.current
    val mediaState by controls.state.collectAsState()
    val uiScope = rememberCoroutineScope()
    var surface by remember { mutableStateOf<Surface?>(null) }
    var surfaceView by remember { mutableStateOf<SurfaceView?>(null) }
    var decoder by remember { mutableStateOf<RobotDecoder?>(null) }
    var playing by remember { mutableStateOf(true) }
    var sound by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var retryEpoch by remember { mutableStateOf(0L) }
    val state by model.state.collectAsState()
    val foreground by model.foregroundState.collectAsState()
    val connectionRevision = model.currentConnectionRevision
    val cachedFrame = model.videoFrames.image(state.connectedAddress, connectionRevision)
    val display by model.displaySettings.collectAsState()
    val mediaSettings by model.mediaSettings.collectAsState()
    val resolution = mediaSettings.videoResolution
    fun takePhoto() {
        if (controls.state.value.saving) return
        val view = surfaceView
        if (view == null || view.width <= 0 || view.height <= 0 || !state.connected || !playing) {
            controls.notice(uiText(Res.string.media_photo_failed), danger = true)
            return
        }
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        controls.saving(true)
        val requested = runCatching {
            PixelCopy.request(view, bitmap, { result ->
                if (result != PixelCopy.SUCCESS) {
                    bitmap.recycle()
                    controls.saving(false)
                    controls.notice(uiText(Res.string.media_photo_failed), danger = true)
                } else uiScope.launch {
                    val saved = withContext(Dispatchers.IO) {
                        runCatching {
                            saveAndroidPhoto(bitmap, File(model.robotAlbum.captureDestination(MediaContent.JPEG).path))
                        }
                    }
                    bitmap.recycle()
                    controls.saving(false)
                    saved.fold(
                        {
                            model.robotAlbum.loadLocal()
                            controls.notice(uiText(Res.string.media_photo_saved))
                        },
                        { controls.notice(uiText(Res.string.media_photo_failed), danger = true) },
                    )
                }
            }, Handler(Looper.getMainLooper()))
        }
        if (requested.isFailure) {
            bitmap.recycle()
            controls.saving(false)
            controls.notice(uiText(Res.string.media_photo_failed), danger = true)
        }
    }
    fun toggleRecording() {
        val activeDecoder = decoder
        if (!recording && (activeDecoder == null || !state.connected || !playing || !controls.state.value.videoReady)) {
            controls.notice(uiText(Res.string.media_record_failed), danger = true)
            return
        }
        if (activeDecoder == null) return
        if (!recording) try {
            val destination = File(model.robotAlbum.captureDestination(MediaContent.VIDEO).path)
            activeDecoder.startRecording(destination)
            recording = true
            controls.recording(true)
            controls.notice(uiText(Res.string.media_local_recording_started))
            runCatching { model.robotCamera.requestKeyFrame() }
        } catch (error: Exception) {
            android.util.Log.w("HanppieVideo", "Local recording start failed: ${error.javaClass.simpleName}: ${error.message}")
            controls.recording(false)
            controls.notice(uiText(Res.string.media_record_failed), danger = true)
        } else {
            recording = false
            controls.recording(false)
            controls.saving(true)
            uiScope.launch {
                val saved = withContext(Dispatchers.IO) { runCatching { activeDecoder.stopRecording() } }
                controls.saving(false)
                saved.fold(
                    { path ->
                        if (path != null) {
                            model.robotAlbum.loadLocal()
                            controls.notice(uiText(Res.string.media_video_saved))
                        } else {
                            controls.notice(uiText(Res.string.media_record_failed), danger = true)
                        }
                    },
                    { error ->
                        android.util.Log.w("HanppieVideo", "Local recording stop failed: ${error.javaClass.simpleName}: ${error.message}")
                        controls.notice(uiText(Res.string.media_record_failed), danger = true)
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
    SideEffect { controls.syncPlayback(playing = playing, sound = sound) }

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
    DisposableEffect(surface, playing, streamEnabled, foreground, sound, state.connected, state.connectedAddress, connectionRevision, resolution, retryEpoch) {
        controls.videoReady(false)
        if (!playing || !streamEnabled || !foreground || !state.connected) {
            model.videoFrames.clearFreshness()
        }
        if (!playing) { controls.discardPreview() }
        val decoderActive = AtomicBoolean(true)
        val connectedAddress = state.connectedAddress
        val connectedRevision = connectionRevision
        val activeDecoder = if (surface != null && playing && streamEnabled && foreground && state.connected) RobotDecoder(surface!!, sound,
            report = { message, isAudio ->
                if (message.isNotBlank() && decoderActive.get()) uiScope.launch {
                    if (!decoderActive.get()) return@launch
                    if (isAudio) controls.notice(uiText(Res.string.media_audio_failed), danger = true)
                    else { playing = false; controls.videoFailed(uiText(Res.string.media_video_failed)) }
                }
            },
            onRecordingStopped = { if (decoderActive.get()) uiScope.launch { recording = false; controls.recording(false) } },
            onRecordingError = { if (decoderActive.get()) uiScope.launch { controls.notice(uiText(Res.string.media_record_failed), danger = true) } },
            onRecordingSaved = { model.robotAlbum.loadLocal() },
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
