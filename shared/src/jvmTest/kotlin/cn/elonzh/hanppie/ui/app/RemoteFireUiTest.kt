package cn.elonzh.hanppie.ui.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import cn.elonzh.hanppie.robot.lab.ScriptRunPhase
import cn.elonzh.hanppie.robot.protocol.DiscoveredRobot
import cn.elonzh.hanppie.robot.protocol.DussFrame
import cn.elonzh.hanppie.robot.session.RobotRuntime
import cn.elonzh.hanppie.robot.session.RobotSession
import cn.elonzh.hanppie.robot.session.RobotTarget
import cn.elonzh.hanppie.robot.session.RouterPairing
import cn.elonzh.hanppie.ui.design.WorkbenchGlyph
import cn.elonzh.hanppie.ui.design.WorkbenchTheme
import cn.elonzh.hanppie.ui.i18n.Localization
import cn.elonzh.hanppie.ui.robot.remote.RemotePage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RemoteFireUiTest {
    @get:Rule val rule = createComposeRule()

    private class FakeRobotRuntime(val fakeSession: RobotSessionFixture) : RobotRuntime {
        override suspend fun discover(timeoutMillis: Long): List<DiscoveredRobot> = emptyList()
        override suspend fun waitForRouterPairing(appId: String): RouterPairing = error("unused")
        override suspend fun acknowledgeRouterPairing(pairing: RouterPairing, appId: String) {}
        override fun open(
            target: RobotTarget,
            onFrame: (DussFrame) -> Unit,
            onLog: (String) -> Unit,
            onLost: (RobotSession, String) -> Unit,
        ): RobotSession = fakeSession
    }

    @Test
    fun missingOnboardStartReportBecomesUnknownInsteadOfWaitingForever() = runBlocking {
        val session = RobotSessionFixture()
        val model = testConsoleModel(
            robotRuntime = FakeRobotRuntime(session),
            scriptStartConfirmationTimeoutMillis = 25,
        )
        try {
            model.connect("127.0.0.1", "12345678")
            withTimeout(5_000) {
                while (!model.state.value.connected || model.state.value.busy) delay(10)
            }

            model.runScript("def start():\n    pass\n", "No report")
            withTimeout(2_000) {
                while (model.state.value.scriptRunPhase != ScriptRunPhase.UNKNOWN) delay(10)
            }

            assertEquals(
                "未收到机内 STARTED 回报，运行状态未知；请检查或停止脚本后再重试",
                model.state.value.scriptStatus,
            )
            assertTrue(model.state.value.canStop)
            assertTrue(model.state.value.scriptMessages.any {
                it.contains("启动确认超时")
            })
        } finally {
            model.close()
        }
    }

    @Test
    fun failedResourceConfirmationExposesStopAndRequiresItBeforeRetry() = runBlocking {
        val session = RobotSessionFixture().apply { labStartError = IllegalStateException("机内程序摘要不匹配，请停止后重新上传") }
        val model = testConsoleModel(robotRuntime = FakeRobotRuntime(session))
        val source = "def start():\n    pass\n"
        try {
            model.connect("127.0.0.1", "12345678")
            withTimeout(5_000) { while (!model.state.value.connected || model.state.value.busy) delay(10) }
            model.runScript(source, "resource mismatch")
            withTimeout(5_000) { while (model.state.value.scriptRunPhase != ScriptRunPhase.UNKNOWN || model.state.value.busy) delay(10) }
            assertTrue(model.state.value.canStop)
            assertFalse(model.state.value.canRun(source))
            assertEquals(1, session.labStartCount.get())
            assertTrue(model.state.value.logs.any { it.contains("机内程序摘要不匹配") })
            model.stop()
            withTimeout(5_000) { while (model.state.value.scriptRunPhase != ScriptRunPhase.STOP_UNCONFIRMED || model.state.value.busy) delay(10) }
            assertEquals(1, session.labStopCount.get())
            assertTrue(model.state.value.canRun(source))
            session.labStartError = null
            model.runScript(source, "replacement")
            withTimeout(5_000) { while (session.labStartCount.get() != 2 || model.state.value.busy) delay(10) }
            assertEquals(ScriptRunPhase.STARTING, model.state.value.scriptRunPhase)
        } finally {
            model.close()
        }
    }

    @Test
    fun stopCommandKeepsTheRobotRunStateUnconfirmed() = runBlocking {
        val session = RobotSessionFixture()
        val model = testConsoleModel(robotRuntime = FakeRobotRuntime(session))
        try {
            model.connect("127.0.0.1", "12345678")
            withTimeout(5_000) {
                while (!model.state.value.connected || model.state.value.busy) delay(10)
            }
            model.state.value = model.state.value.copy(
                scriptRunPhase = ScriptRunPhase.RUNNING,
                scriptFinishedAtEpochMillis = 123,
            )

            model.stop()
            withTimeout(5_000) {
                while (model.state.value.busy || session.labStopCount.get() == 0) delay(10)
            }

            assertEquals(1, session.labStopCount.get())
            assertEquals(ScriptRunPhase.STOP_UNCONFIRMED, model.state.value.scriptRunPhase)
            assertEquals("已发送停止请求", model.state.value.scriptStatus)
            assertNull(model.state.value.scriptFinishedAtEpochMillis)
            assertTrue(model.state.value.canRun("def start():\n    pass\n"), "A delivered stop command must not block the next run")
            assertFalse(model.state.value.canStop)
        } finally {
            model.close()
        }
    }

    @Test
    fun infraredHoldFiresRepeatedlyAndStops() = runBlocking {
        val session = RobotSessionFixture()
        val runtime = FakeRobotRuntime(session)
        val model = testConsoleModel(robotRuntime = runtime)
        try {
            model.connect("127.0.0.1", "12345678")
            withTimeout(5_000) {
                while (!model.state.value.connected || model.state.value.busy) delay(10)
            }
            model.enableRemote()
            withTimeout(5_000) {
                while (!model.remoteEnabled.value || model.state.value.busy) delay(10)
            }
            model.videoFrames.recordLiveFrame(model.state.value.connectedAddress)

            model.startFiring()
            delay(450)
            model.stopFiring()
            val shots = session.infraredCount.get()
            assertTrue(shots >= 2, "Expected multiple infrared shots while held, got $shots")

            val captured = session.infraredCount.get()
            delay(300)
            assertEquals(captured, session.infraredCount.get(), "Firing must stop after stopFiring")
        } finally {
            model.close()
        }
    }

    @Test
    fun gelHoldFiresSequentiallyWithoutBlockingDrive() = runBlocking {
        val session = RobotSessionFixture()
        val runtime = FakeRobotRuntime(session)
        val model = testConsoleModel(robotRuntime = runtime)
        try {
            model.connect("127.0.0.1", "12345678")
            withTimeout(5_000) {
                while (!model.state.value.connected || model.state.value.busy) delay(10)
            }
            model.enableRemote()
            withTimeout(5_000) {
                while (!model.remoteEnabled.value || model.state.value.busy) delay(10)
            }
            model.switchAmmo() // switch to gel
            assertTrue(model.gelSelected.value)
            model.videoFrames.recordLiveFrame(model.state.value.connectedAddress)

            model.startFiring()
            delay(120)
            // Drive should not be blocked while firing gel!
            model.drive(1.0, 0.0, 0.0, 0.0, 0.0)
            assertEquals(1.0, model.remoteInput.value[0])
            assertTrue(session.driveCount.get() > 0, "Drive must execute while firing gel")
            assertFalse(model.state.value.busy, "Gel firing must not set state.busy to true")

            delay(100)
            model.stopFiring()
            val beads = session.gelCount.get()
            assertTrue(beads >= 2, "Expected multiple gel beads while held, got $beads")

            delay(150)
            val finalBeads = session.gelCount.get()
            delay(200)
            assertEquals(finalBeads, session.gelCount.get(), "Gel firing must stop after stopFiring")
        } finally {
            model.close()
        }
    }

    @Test
    fun remotePageSpaceKeyHoldAndRelease() {
        Localization.initialize("zh", null)
        val session = RobotSessionFixture()
        val runtime = FakeRobotRuntime(session)
        val model = testConsoleModel(robotRuntime = runtime)
        try {
            rule.setContent {
                WorkbenchTheme {
                    Box(Modifier.requiredSize(1040.dp, 760.dp)) {
                        RemotePage(model, videoContent = {})
                    }
                }
            }
            model.connect("127.0.0.1", "12345678")
            rule.waitUntil(5_000) { model.state.value.connected && !model.state.value.busy }
            model.enableRemote()
            rule.waitUntil(5_000) { model.remoteEnabled.value && !model.state.value.busy }
            model.videoFrames.recordLiveFrame(model.state.value.connectedAddress)
            rule.onNodeWithTag("remote-surface").requestFocus()
            rule.waitForIdle()

            // Press and hold Space key
            rule.onNodeWithTag("remote-surface").performKeyInput { keyDown(Key.Spacebar) }
            rule.waitUntil(5_000) {
                model.videoFrames.recordLiveFrame(model.state.value.connectedAddress)
                session.infraredCount.get() >= 2
            }

            // Release Space key
            rule.onNodeWithTag("remote-surface").performKeyInput { keyUp(Key.Spacebar) }
            rule.waitForIdle()
            val countAfterRelease = session.infraredCount.get()
            Thread.sleep(300)
            rule.waitForIdle()
            assertEquals(countAfterRelease, session.infraredCount.get(), "Firing must stop after Space is released")
        } finally {
            model.close()
        }
    }

    @Test
    fun remotePageFireButtonClickFiresSingleShot() {
        Localization.initialize("zh", null)
        val session = RobotSessionFixture()
        val runtime = FakeRobotRuntime(session)
        val model = testConsoleModel(robotRuntime = runtime)
        try {
            rule.setContent {
                WorkbenchTheme {
                    Box(Modifier.requiredSize(1040.dp, 760.dp)) {
                        RemotePage(model, videoContent = {})
                    }
                }
            }
            model.connect("127.0.0.1", "12345678")
            rule.waitUntil(5_000) { model.state.value.connected && !model.state.value.busy }
            model.enableRemote()
            rule.waitUntil(5_000) { model.remoteEnabled.value && !model.state.value.busy }
            model.videoFrames.recordLiveFrame(model.state.value.connectedAddress)
            rule.onNodeWithTag("remote-surface").requestFocus()
            rule.waitForIdle()

            val fireButton = rule.onNodeWithContentDescription("红外开火")
            fireButton.assertIsDisplayed()

            val crosshair = rule.onNodeWithTag("remote-crosshair")
            crosshair.assertIsDisplayed()

            assertEquals(0, session.infraredCount.get())
            fireButton.performClick()
            rule.waitUntil(5_000) { session.infraredCount.get() == 1 }
            assertEquals(1, session.infraredCount.get())
        } finally {
            model.close()
        }
    }

    @Test
    fun remotePageGelFireButtonTapFiresSingleBead() {
        Localization.initialize("zh", null)
        val session = RobotSessionFixture()
        val runtime = FakeRobotRuntime(session)
        val model = testConsoleModel(robotRuntime = runtime)
        try {
            rule.setContent {
                WorkbenchTheme {
                    Box(Modifier.requiredSize(1040.dp, 760.dp)) {
                        RemotePage(model, videoContent = {})
                    }
                }
            }
            model.connect("127.0.0.1", "12345678")
            rule.waitUntil(5_000) { model.state.value.connected && !model.state.value.busy }
            model.enableRemote()
            rule.waitUntil(5_000) { model.remoteEnabled.value && !model.state.value.busy }
            model.switchAmmo()
            model.videoFrames.recordLiveFrame(model.state.value.connectedAddress)
            rule.onNodeWithTag("remote-surface").requestFocus()
            rule.waitForIdle()

            val fireButton = rule.onNodeWithContentDescription("水弹单发")
            fireButton.assertIsDisplayed()

            // Press and release after the first shot starts (realistic tap): must fire once, never twice.
            fireButton.performTouchInput { down(center) }
            rule.waitUntil(5_000) { session.gelCount.get() == 1 }
            fireButton.performTouchInput { up() }
            rule.waitForIdle()
            Thread.sleep(200)
            rule.waitForIdle()
            assertEquals(1, session.gelCount.get(), "A single gel fire button tap must not trigger a second shot on release")

            // Quick click must also fire exactly one bead.
            fireButton.performClick()
            rule.waitUntil(5_000) { session.gelCount.get() == 2 }
            Thread.sleep(200)
            rule.waitForIdle()
            assertEquals(2, session.gelCount.get(), "A quick gel fire click must fire exactly once")

            // Accessibility click must still fire a single bead without pointer input.
            fireButton.performSemanticsAction(SemanticsActions.OnClick)
            rule.waitUntil(5_000) { session.gelCount.get() == 3 }
            Thread.sleep(200)
            rule.waitForIdle()
            assertEquals(3, session.gelCount.get(), "An accessibility click must fire exactly once")
        } finally {
            model.close()
        }
    }

    @Test
    fun singleFireEmitsCorrespondingFireEvents() = runBlocking {
        val session = RobotSessionFixture()
        val runtime = FakeRobotRuntime(session)
        val model = testConsoleModel(robotRuntime = runtime)
        try {
            model.connect("127.0.0.1", "12345678")
            withTimeout(5_000) {
                while (!model.state.value.connected || model.state.value.busy) delay(10)
            }
            model.enableRemote()
            withTimeout(5_000) {
                while (!model.remoteEnabled.value || model.state.value.busy) delay(10)
            }

            val events = mutableListOf<AmmoType>()
            val job = launch {
                model.fireEvents.collect { events.add(it) }
            }
            delay(50)
            model.videoFrames.recordLiveFrame(model.state.value.connectedAddress)

            model.fire()
            withTimeout(2_000) {
                while (events.isEmpty()) delay(10)
            }
            assertEquals(listOf(AmmoType.INFRARED), events)

            model.switchAmmo()
            assertTrue(model.gelSelected.value)
            model.fireGel()
            withTimeout(2_000) {
                while (events.size < 2) delay(10)
            }
            assertEquals(listOf(AmmoType.INFRARED, AmmoType.GEL), events)

            job.cancel()
        } finally {
            model.close()
        }
    }

    @Test
    fun startFiringEmitsEventsAndUpdatesFiringState() = runBlocking {
        val session = RobotSessionFixture()
        val runtime = FakeRobotRuntime(session)
        val model = testConsoleModel(robotRuntime = runtime)
        try {
            model.connect("127.0.0.1", "12345678")
            withTimeout(5_000) {
                while (!model.state.value.connected || model.state.value.busy) delay(10)
            }
            model.enableRemote()
            withTimeout(5_000) {
                while (!model.remoteEnabled.value || model.state.value.busy) delay(10)
            }

            assertFalse(model.firing.value)
            val events = mutableListOf<AmmoType>()
            val job = launch {
                model.fireEvents.collect { events.add(it) }
            }
            delay(50)
            model.videoFrames.recordLiveFrame(model.state.value.connectedAddress)

            model.startFiring()
            withTimeout(2_000) {
                while (!model.firing.value || events.isEmpty()) delay(10)
            }
            assertTrue(model.firing.value)
            assertTrue(events.all { it == AmmoType.INFRARED })

            model.stopFiring()
            withTimeout(2_000) {
                while (model.firing.value) delay(10)
            }
            assertFalse(model.firing.value)

            job.cancel()
        } finally {
            model.close()
        }
    }

    @Test
    fun hudIconButtonPressChangeTriggersOnDownAndUp() {
        val history = mutableListOf<Boolean>()
        val enabled = mutableStateOf(true)
        var clicks = 0
        rule.setContent {
            WorkbenchTheme {
                cn.elonzh.hanppie.ui.robot.remote.HudIconButton(
                    label = "Test Fire",
                    symbol = WorkbenchGlyph.CROSSHAIR,
                    enabled = enabled.value,
                    onPressChange = { history.add(it) },
                    action = { clicks++ },
                )
            }
        }
        val button = rule.onNodeWithContentDescription("Test Fire")
        button.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).assertHasClickAction()
        button.performTouchInput {
            down(center)
            up()
        }
        rule.waitForIdle()
        assertEquals(listOf(true, false), history, "onPressChange must record press down and release")
        assertEquals(1, clicks)
        button.performTouchInput { down(center) }
        rule.runOnIdle { enabled.value = false }
        button.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).assertIsNotEnabled()
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
        assertEquals(listOf(true, false, true, false), history, "Disabling must release the old hold")
        button.performTouchInput { up() }
        assertEquals(1, clicks)
        rule.runOnIdle { enabled.value = true }
        rule.waitForIdle()
        assertEquals(listOf(true, false, true, false), history, "Enabling must not resume input")
        button.assertHasClickAction().performTouchInput { down(center); up() }
        assertEquals(listOf(true, false, true, false, true, false), history)
        assertEquals(2, clicks)
    }

    @Test
    fun scriptFailureRecordsErrorDetailsInRunLogAndConsoleLog() = runBlocking {
        var frameHandler: ((DussFrame) -> Unit)? = null
        val session = RobotSessionFixture()
        val runtime = object : RobotRuntime {
            override suspend fun discover(timeoutMillis: Long): List<DiscoveredRobot> = emptyList()
            override suspend fun waitForRouterPairing(appId: String): RouterPairing = error("unused")
            override suspend fun acknowledgeRouterPairing(pairing: RouterPairing, appId: String) {}
            override fun open(
                target: RobotTarget,
                onFrame: (DussFrame) -> Unit,
                onLog: (String) -> Unit,
                onLost: (RobotSession, String) -> Unit,
            ): RobotSession {
                frameHandler = onFrame
                return session
            }
        }
        val model = testConsoleModel(robotRuntime = runtime)
        try {
            model.connect("127.0.0.1", "12345678")
            withTimeout(5_000) {
                while (!model.state.value.connected || model.state.value.busy) delay(10)
            }
            model.runScript("def start():\n    pass\n", "Fail test")
            withTimeout(2_000) {
                while (model.state.value.scriptRunId == null) delay(10)
            }
            val runId = model.state.value.scriptRunId!!

            val errorMsg = "AttributeError: 'RobotTools' object has no attribute 'time'"
            val tbBytes = errorMsg.encodeToByteArray()
            val prefix = ByteArray(29) { 0 }
            val lenBytes = byteArrayOf((tbBytes.size and 0xFF).toByte(), ((tbBytes.size ushr 8) and 0xFF).toByte())
            val payload = byteArrayOf(5) + runId.encodeToByteArray() + prefix + lenBytes + tbBytes
            val frame = DussFrame(20, 9, 2, 1, 0, 0x3f, 0xa5, payload, true)
            frameHandler?.invoke(frame)

            withTimeout(5_000) {
                while (model.state.value.scriptRunPhase != ScriptRunPhase.FAILED) delay(10)
            }

            assertEquals(ScriptRunPhase.FAILED, model.state.value.scriptRunPhase)
            assertEquals("运行失败", model.state.value.scriptStatus)
            assertTrue(model.state.value.scriptMessages.contains(errorMsg), "Script messages must contain error message: ${model.state.value.scriptMessages}")
            assertTrue(model.state.value.logs.any { it.contains("运行失败") }, "Console logs must contain failure message: ${model.state.value.logs}")
        } finally {
            model.close()
        }
    }
}
