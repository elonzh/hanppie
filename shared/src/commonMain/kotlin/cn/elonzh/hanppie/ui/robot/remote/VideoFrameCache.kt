package cn.elonzh.hanppie.ui.robot.remote

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Shared video transition cache and live-frame freshness tracker.
 *
 * Transition snapshots are bounded in age and used strictly for brief visual continuity;
 * control-input admission checks live decoded frame timestamps on a monotonic clock.
 */
internal class VideoFrameCache {
    private data class Snapshot(
        val address: String?,
        val connectionRevision: Long,
        val image: ImageBitmap,
        val receivedAt: TimeMark = TimeSource.Monotonic.markNow(),
    )

    private data class LiveMark(
        val address: String?,
        val connectionRevision: Long,
        val receivedAt: TimeMark,
    )

    private var activeRevision: Long = 0L
    private var latestSnapshot by mutableStateOf<Snapshot?>(null)
    private var latestLive by mutableStateOf<LiveMark?>(null)

    fun image(
        address: String?,
        connectionRevision: Long = activeRevision,
        maxAge: Duration = DEFAULT_SNAPSHOT_MAX_AGE,
    ): ImageBitmap? = latestSnapshot?.takeIf {
        it.address == address && it.connectionRevision == connectionRevision && it.receivedAt.elapsedNow() <= maxAge
    }?.image

    fun isFresh(
        address: String?,
        connectionRevision: Long = activeRevision,
        maxAge: Duration = DEFAULT_LIVE_FRESHNESS,
    ): Boolean = latestLive?.let {
        it.address == address && it.connectionRevision == connectionRevision && it.receivedAt.elapsedNow() < maxAge
    } == true

    /** True if this session has ever published a snapshot or live mark for [address]. */
    fun hasAnyFrame(address: String?, connectionRevision: Long = activeRevision): Boolean =
        (latestSnapshot?.let { it.address == address && it.connectionRevision == connectionRevision } == true) ||
            (latestLive?.let { it.address == address && it.connectionRevision == connectionRevision } == true)

    /** Records that a freshly decoded live frame arrived at [receivedAt] (monotonic clock). */
    fun recordLiveFrame(
        address: String?,
        receivedAt: TimeMark = TimeSource.Monotonic.markNow(),
        connectionRevision: Long = activeRevision,
    ) {
        if (connectionRevision != activeRevision) return
        latestLive = LiveMark(address, connectionRevision, receivedAt)
    }

    /** Stores a transition still AND records live freshness (used when decoding frames to ImageBitmap). */
    fun publish(
        address: String?,
        image: ImageBitmap,
        receivedAt: TimeMark = TimeSource.Monotonic.markNow(),
        connectionRevision: Long = activeRevision,
    ) {
        if (connectionRevision != activeRevision) return
        latestSnapshot = Snapshot(address, connectionRevision, image, receivedAt)
        latestLive = LiveMark(address, connectionRevision, receivedAt)
    }

    /** Stores a transition still only (e.g. captured on surface teardown) without refreshing live freshness. */
    fun publishSnapshot(
        address: String?,
        image: ImageBitmap,
        receivedAt: TimeMark = TimeSource.Monotonic.markNow(),
        connectionRevision: Long = activeRevision,
    ) {
        if (connectionRevision != activeRevision) return
        latestSnapshot = Snapshot(address, connectionRevision, image, receivedAt)
    }

    /** Advances the session generation and clears prior session stills and live marks (R2-ARCH-4, R2-UI-2). */
    fun resetSession(connectionRevision: Long) {
        activeRevision = connectionRevision
        latestLive = null
        latestSnapshot = null
    }

    fun clearFreshness() {
        latestLive = null
    }

    fun clearAll() {
        latestLive = null
        latestSnapshot = null
    }

    companion object {
        val DEFAULT_LIVE_FRESHNESS: Duration = 750.milliseconds
        val DEFAULT_SNAPSHOT_MAX_AGE: Duration = 30.seconds
    }
}
