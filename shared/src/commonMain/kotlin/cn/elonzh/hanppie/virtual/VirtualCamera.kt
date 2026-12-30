package cn.elonzh.hanppie.virtual

import cn.elonzh.hanppie.robot.media.*
import cn.elonzh.hanppie.robot.media.album.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.Sink
import kotlin.time.TimeSource

/** Platform codec boundary. Only the encoded Annex B stream is exposed to the live player. */
internal interface VirtualStudio {
    suspend fun stream(resolution: VideoResolution, view: () -> StudioView, emit: (ByteArray) -> Unit)
    suspend fun jpeg(view: StudioView, size: CameraPhotoSize): ByteArray
    suspend fun record(view: () -> StudioView, stop: Deferred<Unit>): ByteArray
}


internal class VirtualCard(val studio: VirtualStudio, private val simulation: Simulation) : RobotAlbumService {
    private data class Item(val entry: RobotMediaEntry, val content: ByteArray, val preview: ByteArray = content)
    private val mutex = Mutex()
    private var seed = true
    private val items = mutableListOf<Item>()
    private var index = 0L
    private val capacity = 128L * 1024 * 1024
    private var used = 0L
    val storage = MutableStateFlow(status())
    override val busy = MutableStateFlow(false)

    private fun status(): CameraStorageStatus {
        val remaining = if (simulation.state.value.conditions.full) 0 else ((capacity - used).coerceAtLeast(0) shr 20).toInt()
        return CameraStorageStatus(true, if (remaining == 0) 8 else 0, (capacity shr 20).toInt(),
            remaining, remaining * 4, remaining, false, false, 0)
    }

    suspend fun refresh() = mutex.withLock { storage.value = status() }

    private fun append(data: ByteArray, date: CameraDate, poster: ByteArray?) {
        items.add(0, Item(RobotMediaEntry(++index, data.size.toLong(), if (poster == null) 0 else 3, date), data, poster ?: data))
        used += data.size
        storage.value = status()
    }

    suspend fun save(data: ByteArray, date: CameraDate, poster: ByteArray? = null) = mutex.withLock {
        check(!simulation.state.value.conditions.full && used + data.size <= capacity)
        append(data, date, poster)
    }

    suspend fun format(generation: Long) = mutex.withLock {
        simulation.edit(generation) { it.copy(full = false) }
        seed = false
        items.clear()
        used = 0
        storage.value = status()
    }

    override suspend fun list(): List<RobotMediaEntry> = mutex.withLock {
        if (seed) {
            val presets = listOf(StudioView(-2.5, 1.0, 60.0), StudioView(1.0, 2.0, 200.0),
                StudioView(-1.0, -1.0, -30.0), StudioView(zoom = 145))
            val photos = presets.map { studio.jpeg(it, CameraPhotoSize.R720P) }
            photos.forEachIndexed { i, data ->
                val entry = RobotMediaEntry(++index, data.size.toLong(), 0, CameraDate(2025, 5, 1, 9, 30 + i, 0))
                items.add(Item(entry, data))
                used += data.size
            }
            storage.value = status()
            seed = false
        }
        items.map { it.entry }
    }

    override suspend fun download(entry: RobotMediaEntry, part: RobotMediaPart, destination: Sink,
        onProgress: (Long, Long) -> Unit) {
        val item = mutex.withLock { items.first { it.entry == entry } }
        val bytes = if (part == RobotMediaPart.THUMBNAIL) item.preview else item.content
        busy.value = true
        try {
            for (offset in bytes.indices step 65536) {
                delay(12)
                val end = minOf(offset + 65536, bytes.size)
                destination.write(bytes, offset, end)
                onProgress(end.toLong(), bytes.size.toLong())
            }
        } finally {
            busy.value = false
        }
    }
}

internal class VirtualCamera(
    private val card: VirtualCard,
    private val scope: CoroutineScope,
    private val simulation: Simulation,
) : RobotCameraService {
    private fun view() = simulation.state.value.motion.view
    private val access = Mutex()
    private var flicker = AntiFlicker.AUTO
    private var stop = CompletableDeferred<Unit>()
    private var clip: Deferred<Unit>? = null
    override val state = MutableStateFlow(CameraState(view().zoom, timeSynced = true, storage = card.storage.value,
        workMode = 0, imaging = CameraImagingStatus(0, CameraPhotoSize.R720P.code, 1, 0)))

    init {
        scope.launch {
            simulation.state.map { it.conditions.full }.distinctUntilChanged().collect { card.refresh() }
        }
        scope.launch {
            simulation.state.map { it.conditions.zoom }.distinctUntilChanged().collect { zoom ->
                state.update { if (it.zoomHundredths == zoom) it else it.copy(zoomHundredths = zoom, revision = it.revision + 1) }
            }
        }
        scope.launch {
            card.storage.collect { storage ->
                state.update { if (it.storage?.recording == true || it.storage?.shooting == true) it else it.copy(storage = storage) }
            }
        }
    }

    private fun report(storage: CameraStorageStatus = card.storage.value) =
        state.update { it.copy(storage = storage, revision = it.revision + 1) }

    override suspend fun setZoom(hundredths: Int, smooth: Boolean) {
        require(hundredths in 100..400)
        val generation = simulation.beginDeviceEdit()
        val start = view().zoom
        val steps = if (smooth) 9 else 1
        for (step in 1..steps) {
            delay(30)
            val zoom = start + (hundredths - start) * step / steps
            scope.coroutineContext.ensureActive()
            simulation.edit(generation) { it.copy(zoom = zoom) }
        }
    }
    override suspend fun getAntiFlicker() = flicker.wireValue
    override suspend fun setAntiFlicker(mode: AntiFlicker): Int {
        flicker = mode
        return getAntiFlicker()
    }
    override suspend fun getDate() = CameraDate.localNow()
    override suspend fun syncClock() = CameraDate.localNow()
    override suspend fun setPhotoSize(size: CameraPhotoSize) {
        state.update { it.copy(imaging = it.imaging?.copy(photoSize = size.code), revision = it.revision + 1) }
    }
    override suspend fun setTransmissionRate(rate: VideoTransmissionRate) = unavailable()
    override suspend fun switchCamera(index: Int) = unavailable()
    override suspend fun requestKeyFrame() = Unit
    override suspend fun formatStorage() = access.withLock {
        val generation = simulation.beginDeviceEdit()
        check(state.value.storage?.canFormat == true)
        report(card.storage.value.copy(stateCode = 5))
        try {
            delay(500)
            scope.coroutineContext.ensureActive()
            card.format(generation)
        } finally {
            report()
        }
    }
    override suspend fun takePhoto() = access.withLock {
        check(state.value.storage?.canCapture == true)
        report(card.storage.value.copy(shooting = true))
        try {
            val date = CameraDate.localNow()
            val frame = card.studio.jpeg(view(), checkNotNull(state.value.imaging?.photo))
            card.save(frame, date)
        } finally {
            report()
        }
    }
    override suspend fun setRecording(active: Boolean) = access.withLock {
        if (!active) {
            stop.complete(Unit)
            clip?.await()
            clip = null
            return@withLock
        }
        check(state.value.storage?.canCapture == true)
        val finish = CompletableDeferred<Unit>()
        stop = finish
        val date = CameraDate.localNow()
        val poster = card.studio.jpeg(view(), CameraPhotoSize.R720P)
        val start = TimeSource.Monotonic.markNow()
        report(card.storage.value.copy(recording = true))
        clip = scope.async {
            val timer = launch {
                val limit = minOf(45, card.storage.value.remainingRecordingSeconds ?: 0)
                while (start.elapsedNow().inWholeSeconds < limit) {
                    report(card.storage.value.copy(recording = true, recordingSeconds = start.elapsedNow().inWholeSeconds.toInt()))
                    delay(500)
                }
                finish.complete(Unit)
            }
            try {
                val bytes = card.studio.record(::view, finish)
                card.save(bytes, date, poster)
            } finally {
                timer.cancelAndJoin()
                report()
            }
        }
    }
}
