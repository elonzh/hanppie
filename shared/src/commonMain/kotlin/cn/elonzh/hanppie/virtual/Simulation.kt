package cn.elonzh.hanppie.virtual

import cn.elonzh.hanppie.robot.remote.RemoteControl
import cn.elonzh.hanppie.robot.session.RobotLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlin.math.hypot
import kotlin.time.TimeSource

internal const val STEP_MS = 20
internal const val STEP_SECONDS = STEP_MS / 1000.0
private const val MAX_STEPS = 300_000 / STEP_MS
private const val DISCONNECT_STEPS = 10_000 / STEP_MS
private val origin = TimeSource.Monotonic.markNow()

@Serializable
internal data class Conditions(
    val battery: Int = 86, val full: Boolean = false, val videoLost: Boolean = false,
    val delayed: Boolean = false, val led: Int? = null, val zoom: Int = 100,
) {
    init { require(battery in 0..100 && zoom in 100..400 && (led == null || led in 0..0xffffff)) }
}

@Serializable
internal data class SimulationFrame(
    val input: StudioInput?, val profile: MotionProfile, val conditions: Conditions,
)

@Serializable
internal data class InputChange(val step: Int, val frame: SimulationFrame)

/** Sparse input log. No packets, files, scripts, credentials or executable actions. */
@Serializable
internal data class DriveRecording(
    val initial: MotionState, val changes: List<InputChange>, val steps: Int, val disconnect: Boolean,
    val scenario: VirtualScenario, val finalConditions: Conditions,
) {
    init {
        require(steps in 1..MAX_STEPS && changes.size in 1..steps && changes.first().step == 0)
        require(changes.last().step < steps && changes.zipWithNext().all { (a, b) -> a.step < b.step })
    }
}

internal enum class RunMode { LIVE, RECORDING, REPLAY }

internal data class SimulationState(
    val scenario: VirtualScenario,
    val conditions: Conditions = Conditions(
        battery = if (scenario == VirtualScenario.LOW_BATTERY) 8 else 86,
        full = scenario == VirtualScenario.FULL_CARD,
    ),
    val disconnectIn: Int? = if (scenario == VirtualScenario.DISCONNECT) DISCONNECT_STEPS else null,
    val connected: Boolean = false,
    val motion: MotionState = MotionState(),
    val input: StudioInput? = null,
    val trail: List<StudioView> = listOf(motion.view),
    val tick: Long = 0,
    val paused: Boolean = false,
    val speed: Double = 1.0,
    val mode: RunMode = RunMode.LIVE,
    val cursor: Int = 0,
)

/** One clock per device. Only the current connection may advance it or renew a manual input. */
internal class Simulation(
    scenario: VirtualScenario = VirtualScenario.SHOWCASE,
    private val now: () -> Long = { origin.elapsedNow().inWholeNanoseconds },
) {
    private val lock = RobotLock()
    private val current = MutableStateFlow(SimulationState(scenario))
    val state = current.asStateFlow()
    private var s: SimulationState
        get() = current.value
        set(value) { current.value = value }
    private val lastRecording = MutableStateFlow<DriveRecording?>(null)
    val recording = lastRecording.asStateFlow()
    private var owner: Any? = null
    private var drive: StudioInput? = null
    private val delayed = ArrayDeque<StudioInput>()
    private var deadline = 0L
    private var previous = 0L
    private var remainder = 0L
    private var initial = MotionState()
    private val changes = mutableListOf<InputChange>()
    private var segment = 0
    private var profile = MotionProfile()
    private var lost = false
    private var generation = 0L

    fun restore(tape: DriveRecording) = lock.withLock {
        if (lastRecording.value == null) lastRecording.value = tape
    }

    fun place(x: Double, y: Double) = lock.withLock {
        if (s.mode != RunMode.LIVE || !s.paused) return@withLock
        val position = s.motion.view.copy(x = x.coerceIn(-5.4, 5.4), y = y.coerceIn(-5.4, 5.4))
        s = s.copy(motion = MotionState(position), trail = listOf(position))
    }

    fun attach(session: Any) = lock.withLock {
        check(owner == null)
        owner = session
        previous = now()
        remainder = 0
        lost = false
        s = s.copy(connected = true)
    }

    fun detach(session: Any) = lock.withLock {
        if (owner === session) {
            finish(false)
            generation++
            owner = null
            s = s.copy(connected = false)
        }
    }

    fun command(session: Any, input: StudioInput?) = lock.withLock {
        if (owner !== session || s.mode == RunMode.REPLAY || lost) return@withLock
        if (input == null) brake()
        else if (!s.paused) {
            drive = input
            deadline = now() + RemoteControl.INPUT_TIMEOUT_NS
        }
    }

    private fun brake() {
        drive = null
        delayed.clear()
        s = s.copy(input = null, motion = MotionState(s.motion.view))
    }

    fun reset(scenario: VirtualScenario = s.scenario) = lock.withLock {
        finish(false)
        remainder = 0
        previous = now()
        generation++
        s = SimulationState(scenario, connected = s.connected)
    }

    // Slow camera operations must not finish in a different scene or replay.
    fun beginDeviceEdit() = lock.withLock {
        if (s.mode == RunMode.REPLAY || lost || !s.connected) unavailable()
        generation
    }

    fun edit(expected: Long? = null, change: (Conditions) -> Conditions) = lock.withLock {
        if (expected != null && (expected != generation || lost || s.mode == RunMode.REPLAY)) unavailable()
        if (s.mode == RunMode.REPLAY) return@withLock
        val conditions = change(s.conditions)
        val view = s.motion.view.copy(zoom = conditions.zoom)
        s = s.copy(conditions = conditions, motion = s.motion.copy(view = view))
    }

    fun setSpeed(value: Double) = lock.withLock {
        require(value == 0.5 || value == 1.0 || value == 2.0)
        previous = now()
        s = s.copy(speed = value)
    }

    fun pause() = lock.withLock {
        previous = now()
        remainder = 0
        drive = null
        delayed.clear()
        s = s.copy(paused = !s.paused, input = null)
    }

    fun step() = lock.withLock {
        if (s.connected && s.paused && !lost) advance(null)
    }

    fun disconnect() = lock.withLock {
        if (s.connected) finish(true)
    }

    fun record() = lock.withLock {
        if (!s.connected || s.mode != RunMode.LIVE || lost) return@withLock
        initial = s.motion
        changes.clear()
        previous = now()
        remainder = 0
        s = s.copy(mode = RunMode.RECORDING, cursor = 0, paused = false)
    }

    fun replay() = lock.withLock {
        val tape = lastRecording.value ?: return@withLock
        if (!s.connected || s.mode != RunMode.LIVE || lost) return@withLock
        drive = null
        delayed.clear()
        generation++
        segment = 0
        previous = now()
        remainder = 0
        s = s.copy(mode = RunMode.REPLAY, scenario = tape.scenario, motion = tape.initial, tick = 0, cursor = 0, paused = false,
            trail = listOf(tape.initial.view), input = null, disconnectIn = if (tape.disconnect) tape.steps else null,
            conditions = tape.changes.first().frame.conditions)
    }

    fun stop() = lock.withLock { finish(false) }

    private fun finish(drop: Boolean) {
        if (s.mode == RunMode.RECORDING && s.cursor > 0) {
            lastRecording.value = DriveRecording(initial, changes.toList(), s.cursor, drop, s.scenario, s.conditions)
        }
        changes.clear()
        lost = lost || drop
        brake()
        s = s.copy(mode = RunMode.LIVE, cursor = 0,
            disconnectIn = if (drop || s.mode == RunMode.REPLAY) null else s.disconnectIn)
    }

    /** Returns true until the lost session detaches. Network and UI housekeeping remain on wall time. */
    fun pulse(session: Any, tuning: MotionProfile): Boolean = lock.withLock {
        if (owner !== session) return@withLock false
        profile = tuning
        val time = now()
        val elapsed = (time - previous).coerceIn(0, 100_000_000)
        previous = time
        if (time >= deadline && drive != null) brake()
        if (!s.paused) remainder += (elapsed * s.speed).toLong()
        while (remainder >= STEP_MS * 1_000_000L && !lost && !s.paused) {
            remainder -= STEP_MS * 1_000_000L
            val command = drive
            if (command != null && s.conditions.delayed) {
                delayed.addLast(command)
                advance(if (delayed.size > 200 / STEP_MS) delayed.removeFirst() else null)
            } else {
                delayed.clear()
                advance(command)
            }
        }
        lost
    }

    private fun advance(manual: StudioInput?) {
        val mode = s.mode
        val cursor = if (mode == RunMode.LIVE) 0 else s.cursor + 1
        val tape = if (mode == RunMode.REPLAY) checkNotNull(lastRecording.value) else null
        val frame = if (tape != null) {
            if (tape.changes.getOrNull(segment + 1)?.step == s.cursor) segment++
            tape.changes[segment].frame
        } else SimulationFrame(manual, profile, s.conditions)
        if (mode == RunMode.RECORDING && changes.lastOrNull()?.frame != frame) changes.add(InputChange(s.cursor, frame))
        val motion = frame.input?.let { s.motion.advance(it, frame.profile) } ?: MotionState(s.motion.view)
        val conditions = if (tape != null && cursor == tape.steps) tape.finalConditions else frame.conditions
        val view = motion.view.copy(zoom = conditions.zoom)
        val last = s.trail.last()
        val trail = if (hypot(last.x - view.x, last.y - view.y) >= .05) s.trail.takeLast(399) + view else s.trail
        val countdown = s.disconnectIn?.minus(1)
        s = s.copy(motion = motion.copy(view = view), tick = s.tick + 1, conditions = conditions,
            cursor = cursor, input = frame.input, trail = trail, disconnectIn = countdown)
        when {
            countdown == 0 -> finish(true)
            tape != null && cursor == tape.steps -> {
                finish(false)
                s = s.copy(paused = true)
                remainder = 0
            }
            cursor == MAX_STEPS -> finish(false)
        }
    }
}
