package cn.elonzh.hanppie.virtual

import cn.elonzh.hanppie.robot.media.CameraPhotoSize
import cn.elonzh.hanppie.robot.media.VideoResolution
import cn.elonzh.hanppie.robot.remote.ChassisParameter
import cn.elonzh.hanppie.robot.session.RobotTarget
import cn.elonzh.hanppie.ui.app.testConsoleModel
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import java.nio.file.Files
import kotlin.test.*

class SimulationTest {
    private class Clock(recording: DriveRecording? = null) {
        private var time = 0L
        val sim = Simulation { time }.also {
            recording?.let(it::restore)
            it.attach(this)
        }
        val state get() = sim.state.value
        fun tick(ms: Int = STEP_MS, profile: MotionProfile = MotionProfile()): Boolean {
            time += ms * 1_000_000L
            return sim.pulse(this, profile)
        }
    }

    @Test fun cameraAndChassisUseTheSameFollowAndLimitsAsRemoteControl() {
        val atRight = MotionState(StudioView(pan = 90.0))
        val result = atRight.advance(StudioInput(forward = 2.0, pan = 30.0, tilt = 200.0), MotionProfile())
        assertEquals(1.2, result.view.heading, 1e-9)
        assertEquals(.02, result.view.x, 1e-9)
        assertEquals(90.6, result.view.pan, 1e-9)
        assertEquals(2.4, result.view.tilt, 1e-9)
        assertEquals(atRight, atRight.advance(StudioInput(), MotionProfile()))
        assertEquals(0.0, atRight.advance(StudioInput(pan = -30.0), MotionProfile()).view.heading)
        assertFailsWith<IllegalArgumentException> { StudioInput(forward = Double.NaN) }
    }

    @Test fun motionConfigurationAffectsOutputAndBrakeBypassesRateLimit() = runBlocking {
        val device = VirtualSettings()
        val clock = Clock()
        val input = StudioInput(forward = 1.0)
        device.motion.setSpeedLevel(1) {}
        val low = MotionState().advance(input, device.profile)
        device.motion.setSpeedLevel(3) {}
        assertTrue(MotionState().advance(input, device.profile).forward > low.forward)
        device.motion.setSpeedLevel(4) {}
        device.motion.setParameter(ChassisParameter.FORWARD_ACCELERATION, 2f) {}
        device.motion.setParameter(ChassisParameter.FORWARD_SPEED, .1f) {}
        clock.sim.command(clock, input)
        clock.tick(profile = device.profile)
        assertEquals(.04, clock.state.motion.forward, 1e-7)
        clock.tick(80, device.profile)
        assertEquals(.1, clock.state.motion.forward, 1e-7)
        clock.sim.command(clock, StudioInput())
        clock.tick(profile = device.profile)
        assertEquals(.08, clock.state.motion.forward, 1e-7)
        clock.sim.command(clock, null)
        assertEquals(0.0, clock.state.motion.forward)
    }

    @Test fun pauseStepDelayLeaseAndReconnectNeverRestoreHeldInput() {
        val c = Clock()
        c.sim.edit { it.copy(delayed = true) }
        c.sim.command(c, StudioInput(forward = 1.0))
        repeat(10) { c.tick() }
        assertEquals(StudioView(), c.state.motion.view)
        c.tick()
        assertEquals(-3.63, c.state.motion.view.y, 1e-7)
        c.tick(30)
        assertEquals(0.0, c.state.motion.forward)
        c.sim.pause()
        val freeze = c.state.tick
        c.tick(100)
        assertEquals(freeze, c.state.tick)
        c.sim.place(1.0, 1.0)
        c.sim.step()
        assertEquals(freeze + 1, c.state.tick)
        c.sim.pause()
        c.sim.setSpeed(.5)
        c.tick(40)
        assertEquals(freeze + 2, c.state.tick)
        c.sim.reset(VirtualScenario.DISCONNECT)
        repeat(99) { assertFalse(c.tick(100)) }
        assertTrue(c.tick(100))
        c.sim.detach(c)
        val next = Any()
        c.sim.attach(next)
        c.sim.command(c, StudioInput(forward = 1.0))
        c.sim.detach(c)
        repeat(101) { c.tick(100); assertFalse(c.sim.pulse(next, MotionProfile())) }
        assertTrue(c.state.connected)
        assertEquals(StudioView(), c.state.motion.view)
    }

    @Test fun replayAfterRestartRecomputesEveryPoseAtDifferentRates() {
        val c = Clock()
        c.sim.pause()
        c.sim.place(1.0, -2.0)
        c.sim.record()
        val route = List(125) { i ->
            if (i == 17) c.sim.edit { it.copy(zoom = 220, videoLost = true, delayed = true) }
            if (i == 64) c.sim.edit { it.copy(battery = 8, videoLost = false, full = true) }
            c.sim.command(c, StudioInput(forward = .7, right = .25, pan = if (i < 80) 60.0 else 0.0))
            c.tick(profile = MotionProfile(if (i < 23) .55 else 1.4))
            c.state.motion.view
        }
        c.sim.edit { it.copy(led = 0x336699) }
        c.sim.stop()
        val tape = assertNotNull(c.sim.recording.value)
        assertTrue(tape.changes.size < 12)
        val dir = Files.createTempDirectory("hanppie-sim").toFile()
        try {
            val store = DriveArchive(dir)
            assertNull(store.load())
            store.save(tape)
            val fresh = Clock(assertNotNull(DriveArchive(dir).load()))
            fresh.sim.replay()
            fresh.sim.pause()
            route.forEach { pose ->
                fresh.sim.command(fresh, StudioInput(forward = -1.0))
                fresh.sim.step()
                assertEquals(pose, fresh.state.motion.view)
            }
            assertEquals(c.state.conditions, fresh.state.conditions)
            assertTrue(fresh.state.paused)
            fresh.sim.setSpeed(2.0)
            fresh.sim.replay()
            repeat(13) { fresh.tick(100) }
            assertEquals(route.last(), fresh.state.motion.view)
            assertEquals(c.state.trail, fresh.state.trail)
            assertEquals(125L, fresh.state.tick)
            assertEquals(RunMode.LIVE, fresh.state.mode)
            assertFailsWith<IllegalArgumentException> { tape.copy(steps = 0) }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun liveFaultsReachConsoleAndDisconnectOnTheSameReplayStep() = runBlocking {
        val runtime = VirtualRobotRuntime(DesktopStudio())
        val model = testConsoleModel(robotRuntime = runtime)
        val sim = runtime.simulation
        try {
            withTimeout(12_000) {
                model.discover()
                model.state.first { it.connected && !it.busy && it.battery == 86 }
                sim.record()
                sim.edit { it.copy(battery = 8) }
                model.state.first { it.battery == 8 }
                sim.disconnect()
                model.state.first { !it.connected && !it.busy }
                val tape = assertNotNull(sim.recording.value)
                assertTrue(tape.disconnect)
                sim.reset()
                model.discover()
                model.state.first { it.connected && !it.busy && it.battery == 86 }
                sim.replay()
                model.state.first { !it.connected && !it.busy }
                assertEquals(tape.steps.toLong(), sim.state.value.tick)
            }
        } finally {
            model.close()
        }
    }

    @Test fun streamingCanRecoverWithoutLosingTheSessionOrTheCard(): Unit = runBlocking {
        val streams = Channel<Unit>(Channel.UNLIMITED)
        val interruptions = Channel<Unit>(Channel.UNLIMITED)
        val studio = object : VirtualStudio {
            override suspend fun jpeg(view: StudioView, size: CameraPhotoSize) = byteArrayOf(1)
            override suspend fun record(view: () -> StudioView, stop: Deferred<Unit>) = error("unexpected")
            override suspend fun stream(resolution: VideoResolution, view: () -> StudioView, emit: (ByteArray) -> Unit) {
                streams.send(Unit)
                awaitCancellation()
            }
        }
        val runtime = VirtualRobotRuntime(studio)
        val sim = runtime.simulation
        withTimeout(6_000) {
            runtime.open(RobotTarget("192.0.2.1", "12345678"), {}, {}, { _, _ -> }).use { session ->
                session.onVideoDiscontinuity = { interruptions.trySend(Unit) }
                session.connect()
                session.media(true, false, VideoResolution.R720P)
                streams.receive()
                session.setLed(10, 100, 200, true)
                assertEquals(0x0a64c8, sim.state.value.conditions.led)
                session.camera.takePhoto()
                val entries = session.album.list()
                sim.edit { it.copy(full = true, videoLost = true) }
                interruptions.receive()
                session.camera.state.first { it.storage?.full == true }
                assertFailsWith<IllegalStateException> { session.camera.takePhoto() }
                sim.edit { it.copy(full = false, videoLost = false) }
                streams.receive()
                session.camera.state.first { it.storage?.canCapture == true }
                assertEquals(entries, session.album.list())
                assertTrue(session.connected)
                val zoom = async(start = CoroutineStart.UNDISPATCHED) {
                    assertFailsWith<UnsupportedOperationException> { session.camera.setZoom(300, true) }
                }
                sim.reset()
                zoom.await()
                assertEquals(100, sim.state.value.motion.view.zoom)
                sim.record()
                sim.pause()
                sim.step()
                sim.stop()
                sim.replay()
                sim.pause()
                assertFailsWith<UnsupportedOperationException> { session.setLed(1, 2, 3, true) }
                assertFailsWith<UnsupportedOperationException> { session.camera.setZoom(200, false) }
                assertFailsWith<UnsupportedOperationException> { session.camera.formatStorage() }
                assertEquals(entries, session.album.list())
                assertTrue(session.connected)
            }
        }
    }
}
