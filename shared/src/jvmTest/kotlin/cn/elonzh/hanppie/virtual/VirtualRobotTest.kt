package cn.elonzh.hanppie.virtual

import cn.elonzh.hanppie.robot.lab.ScriptRunPhase
import cn.elonzh.hanppie.robot.media.album.RobotMediaPart
import cn.elonzh.hanppie.robot.session.RobotRequestException
import cn.elonzh.hanppie.robot.session.RobotTarget
import cn.elonzh.hanppie.ui.app.testConsoleModel
import cn.elonzh.hanppie.ui.chat.ChatRole
import cn.elonzh.hanppie.ui.robot.album.MediaContent
import cn.elonzh.hanppie.ui.robot.album.mediaContent
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.io.Buffer
import kotlinx.io.readByteArray
import kotlin.test.*

class VirtualRobotTest {
    private fun VirtualRobotRuntime.open() = open(RobotTarget("192.0.2.1", "12345678"), {}, {}, { _, _ -> })

    @Test fun discoveryTelemetryOfflineToolAndScriptStopUseRealControllers() = runBlocking {
        val runtime = VirtualRobotRuntime(DesktopStudio(), VirtualScenario.LOW_BATTERY)
        val model = testConsoleModel(robotRuntime = runtime, chatExecutor = VirtualStatusExecutor())
        try {
            withTimeout(12_000) {
                model.discover()
                val state = model.state.first { it.connected && !it.busy && it.gimbal != null }
                assertEquals(8, state.battery)
                model.chat.state.first { it.ready }
                assertTrue(model.chat.send("电量", model.modelSettings.value))
                val reply = model.chat.state.first { it.ready && it.lines.isNotEmpty() }
                assertTrue(reply.lines.any { it.toolResult?.tool == "robot_status" })
                assertTrue(reply.lines.any { it.role == ChatRole.ASSISTANT && "8%" in it.text })
                model.runScript("def start():\n    raise Exception()\n", "test")
                model.state.first { it.scriptRunPhase == ScriptRunPhase.RUNNING && !it.busy }
                model.stop()
                model.state.first { it.scriptRunPhase == ScriptRunPhase.IDLE && !it.busy }
                model.disconnect()
                model.state.first { !it.connected && !it.busy }
                assertNull(model.state.value.battery)
            }
        } finally {
            model.close()
        }
    }

    @Test fun recordingCanBeDownloadedAndRecognizedByTheAlbum(): Unit = runBlocking {
        withTimeout(10_000) {
            VirtualRobotRuntime(DesktopStudio()).open().use { session ->
                session.connect()
                session.camera.setRecording(true)
                assertTrue(session.camera.state.value.storage!!.recording)
                session.camera.setRecording(false)
                assertFalse(session.camera.state.value.storage!!.recording)
                val clip = session.album.list().first()
                val bytes = Buffer()
                session.album.download(clip, RobotMediaPart.THUMBNAIL, bytes)
                assertEquals(MediaContent.JPEG, mediaContent(bytes.readByteArray()))
                session.album.download(clip, RobotMediaPart.ORIGINAL, bytes)
                assertEquals(clip.size, bytes.size)
                assertEquals(MediaContent.VIDEO, mediaContent(bytes.readByteArray()))
            }
        }
    }

    @Test fun viewIsCameraRelativeAndBounded() {
        val start = StudioView(pan = 90.0)
        val input = StudioInput(forward = 1.0)
        var moved = MotionState(start)
        repeat(50) { moved = moved.advance(input, MotionProfile()) }
        assertEquals(1.0, moved.view.x, 1e-6)
        assertEquals(start.y, moved.view.y, 1e-6)
        repeat(500) { moved = moved.advance(input, MotionProfile()) }
        assertEquals(5.4, moved.view.x)
        assertEquals(moved.view, moved.advance(StudioInput(), MotionProfile()).view)
    }

    @Test fun cardAndSettingsSurviveReconnectButDoNotReachAnotherRuntime(): Unit = runBlocking {
        val runtime = VirtualRobotRuntime(DesktopStudio(), VirtualScenario.FULL_CARD)
        assertFailsWith<IllegalArgumentException> { VirtualScenario.parse("invalid") }
        assertFailsWith<RobotRequestException> { runtime.open(RobotTarget("192.168.2.1", "12345678"), {}, {}, { _, _ -> }) }
        runtime.open().use { session ->
            session.connect()
            assertTrue(session.camera.state.value.storage!!.full)
            assertFailsWith<IllegalStateException> { session.camera.takePhoto() }
            session.camera.formatStorage()
            assertTrue(session.album.list().isEmpty())
            session.camera.takePhoto()
            session.display.setHeadlights(51) {}
            session.files.createDirectory("/", "test")
        }
        runtime.open().use { session ->
            session.connect()
            assertEquals(51, session.display.readHeadlights().left)
            assertTrue(session.files.list("/").any { it.name == "test" })
            val photo = session.album.list().single()
            val bytes = Buffer()
            session.album.download(photo, RobotMediaPart.ORIGINAL, bytes)
            assertEquals(photo.size, bytes.size)
            assertEquals(MediaContent.JPEG, mediaContent(bytes.readByteArray()))
        }
        VirtualRobotRuntime(DesktopStudio()).open().use { session ->
            assertNotEquals(51, session.display.readHeadlights().left)
            assertFalse(session.files.list("/").any { it.name == "test" })
        }
    }
}
