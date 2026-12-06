package cn.elonzh.hanppie.ui.design

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.robot.lab.ScriptRunPhase
import cn.elonzh.hanppie.robot.protocol.DiscoveredRobot
import cn.elonzh.hanppie.robot.protocol.DussFrame
import cn.elonzh.hanppie.robot.session.RobotRuntime
import cn.elonzh.hanppie.robot.session.RobotSession
import cn.elonzh.hanppie.robot.session.RobotTarget
import cn.elonzh.hanppie.robot.session.RouterPairing
import cn.elonzh.hanppie.ui.app.Console
import cn.elonzh.hanppie.ui.app.ConsoleController
import cn.elonzh.hanppie.ui.app.RobotSessionFixture
import cn.elonzh.hanppie.ui.app.testConsoleModel
import cn.elonzh.hanppie.ui.i18n.Localization
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.i18n.uiText
import cn.elonzh.hanppie.ui.robot.album.RobotAlbumPage
import cn.elonzh.hanppie.ui.robot.device.ConnectionGuideMode
import cn.elonzh.hanppie.ui.robot.device.ConnectionGuidePage
import cn.elonzh.hanppie.ui.robot.device.RobotExperience
import cn.elonzh.hanppie.ui.robot.remote.RemoteMediaController
import cn.elonzh.hanppie.ui.robot.remote.VideoFrameCache
import cn.elonzh.hanppie.ui.scripts.EditorDocument
import cn.elonzh.hanppie.ui.scripts.ScriptPage
import androidx.compose.ui.input.key.Key
import io.github.vinceglb.filekit.PlatformFile
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.*
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import kotlin.time.TimeSource
import kotlinx.coroutines.CompletableDeferred

@OptIn(ExperimentalTestApi::class)
class UiReviewRegressionTest {
    @Test
    fun videoFrameCacheSeparatesSnapshotFromLiveFreshnessAndExpiresSnapshots() {
        val cache = VideoFrameCache()
        val image = ImageBitmap(4, 4)
        val oldMark = TimeSource.Monotonic.markNow() - 60.seconds
        cache.publishSnapshot("192.168.2.1", image)
        assertNotNull(cache.image("192.168.2.1"))
        assertFalse(cache.isFresh("192.168.2.1"), "Snapshot-only publish must not satisfy live control freshness")

        cache.recordLiveFrame("192.168.2.1")
        assertTrue(cache.isFresh("192.168.2.1"))

        cache.publishSnapshot("192.168.2.1", image, receivedAt = oldMark)
        assertNull(cache.image("192.168.2.1", maxAge = 30.seconds), "Expired snapshot must not be returned")

        cache.clearFreshness()
        assertFalse(cache.isFresh("192.168.2.1"))
    }

    @Test
    fun cockpitEntryExposesRecoveryOnVideoTimeoutAndBlocksWhileScriptRuns() = runDesktopComposeUiTest(width = 900, height = 550) {
        mainClock.autoAdvance = false
        Localization.initialize("en", "en")
        val model = testConsoleModel()
        model.state.value = model.state.value.copy(
            connected = true,
            connectedAddress = "192.0.2.1",
            scriptRunPhase = ScriptRunPhase.RUNNING,
        )
        val controller = object : ConsoleController by model {
            override fun enableRemote() { model.remoteEnabled.value = true }
        }
        var cockpit = false
        var mediaRef: RemoteMediaController? = null
        try {
            setContent {
                val state by model.state.collectAsState()
                TestWorkbenchTheme {
                    RobotExperience(controller, state, false, Modifier.fillMaxSize(), { cockpit = it }, video = { mediaRef = it })
                }
            }
            waitForIdle()
            onNodeWithTag("enter-remote").assertIsNotEnabled()

            runOnUiThread { model.state.value = model.state.value.copy(scriptRunPhase = ScriptRunPhase.IDLE) }
            mainClock.advanceTimeBy(100)
            waitForIdle()
            onNodeWithTag("enter-remote").assertIsEnabled().performClick()
            // Advance past camera travel + first-frame timeout.
            mainClock.advanceTimeBy(10_000)
            waitForIdle()
            assertTrue(cockpit)
            onNodeWithTag("cockpit-entry-error").assertIsDisplayed()
            onNodeWithTag("cockpit-entry-retry").assertIsDisplayed().performClick()
            mainClock.advanceTimeBy(200)
            assertEquals(1L, mediaRef?.requests?.value?.retryVideo)

            onNodeWithTag("cockpit-entry-exit").assertIsDisplayed().performClick()
            mainClock.advanceTimeBy(2_000)
            waitForIdle()
            assertFalse(cockpit)
        } finally {
            model.close()
        }
    }

    @Test
    fun routerPairingFreezesInputsDuringWaitAndDisplaysFailureWithRetry() = runDesktopComposeUiTest(width = 500, height = 820) {
        Localization.initialize("en", "en")
        var busy by mutableStateOf(false)
        var pairError by mutableStateOf<cn.elonzh.hanppie.ui.i18n.UiText?>(null)
        var cancelled = 0
        var lastSubmitted: Pair<String, String>? = null
        setContent {
            TestWorkbenchTheme {
                ConnectionGuidePage(
                    mode = ConnectionGuideMode.ROUTER,
                    compact = true,
                    onBack = {},
                    onSelectMode = {},
                    onOpenWifiSettings = null,
                    onDiscover = {},
                    routerSsid = "HomeWifi",
                    routerPassword = "password123",
                    appId = "1234abcd",
                    onPairRouter = { ssid, pass ->
                        lastSubmitted = ssid to pass
                        busy = true
                        pairError = null
                    },
                    onCancelPair = {
                        cancelled += 1
                        busy = false
                    },
                    busy = busy,
                    pairError = pairError,
                )
            }
        }
        onNodeWithTag("pair-router").performScrollTo().performClick()
        assertEquals("HomeWifi" to "password123", lastSubmitted)
        onNodeWithTag("router-ssid").assertIsNotEnabled()
        onNodeWithTag("router-password").assertIsNotEnabled()
        onNodeWithTag("pair-router-waiting").performScrollTo().assertIsDisplayed()
        onNodeWithTag("pair-router-cancel").performScrollTo().performClick()
        assertEquals(1, cancelled)

        // Simulate a failed attempt and confirm failure text + retry action appear while keeping draft editable.
        onNodeWithTag("pair-router").performScrollTo().performClick()
        runOnIdle {
            busy = false
            pairError = uiText(Res.string.connection_failed)
        }
        onNodeWithTag("pair-router-error").performScrollTo().assertIsDisplayed()
        onNodeWithTag("router-ssid").assertIsEnabled()
        onNodeWithTag("pair-router").performScrollTo().assertIsEnabled()
    }

    @Test
    fun finishedScriptConsoleWithMessagesCanBeCollapsedInCompactPortrait() = runDesktopComposeUiTest(width = 390, height = 780) {
        Localization.initialize("en", "en")
        val model = testConsoleModel()
        model.state.value = model.state.value.copy(
            connected = true,
            scriptRunId = "run-42",
            scriptRunPhase = ScriptRunPhase.COMPLETED,
            scriptMessages = listOf("line 1", "line 2"),
        )
        val doc = mutableStateOf(EditorDocument(scriptId = "s1", title = "Demo", source = "print('hi')"))
        try {
            setContent {
                TestWorkbenchTheme {
                    ScriptPage(model, doc, compact = true, onImport = {}, onExport = {}, onHostError = {})
                }
            }
            // Non-empty document opens the editor directly with the compact console strip.
            waitForIdle()
            onNodeWithTag("script-run-log").assertIsDisplayed()
            val collapse = onNodeWithTag("script-console-collapse")
            collapse.assertHeightIsAtLeast(48.dp)
            collapse.assertWidthIsAtLeast(48.dp)
            collapse.performClick()
            waitForIdle()
            onNodeWithTag("script-run-log").assertDoesNotExist()
        } finally {
            model.close()
        }
    }

    @Test
    fun runningScriptAutoCollapsesCodeEditorAndAllowsReExpandingInPortrait() = runDesktopComposeUiTest(width = 390, height = 780) {
        Localization.initialize("zh", "zh")
        val model = testConsoleModel()
        model.state.value = model.state.value.copy(
            connected = true,
            scriptTitle = "周五狂欢舞",
            scriptMessages = listOf("Beck Martin: Ready!", "启动自带干冰烟雾机: 噗——", ">>> Techno Beat Drop! <<<"),
        )
        val doc = mutableStateOf(EditorDocument(
            scriptId = "friday",
            title = "周五狂欢舞",
            source = "def start():\n    log_ctrl.print_msg('Ready!')\n    time.sleep(1)\n",
        ))
        fun savePng(name: String) {
            val bitmap = onRoot().captureToImage()
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.readPixels(pixels)
            val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
            image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
            val file = File("build/reports/ui/$name.png")
            file.parentFile.mkdirs()
            ImageIO.write(image, "png", file)
        }
        try {
            setContent {
                TestWorkbenchTheme {
                    ScriptPage(model, doc, compact = true, onImport = {}, onExport = {}, onHostError = {})
                }
            }
            waitForIdle()
            onNodeWithTag("script-editor").assertIsDisplayed()
            onNodeWithTag("script-run").performClick()
            waitForIdle()
            // Running collapses the code body and expands the log panel into the freed space.
            onNodeWithTag("script-editor").assertDoesNotExist()
            onNodeWithTag("script-code-toggle").assertIsDisplayed()
            onNodeWithTag("script-run-log").assertIsDisplayed()
            val collapsedConsoleHeight = onNodeWithTag("script-console").fetchSemanticsNode().boundsInRoot.height
            assertTrue(collapsedConsoleHeight > 450f, "Expected expanded log console > 450px, got $collapsedConsoleHeight")
            savePng("script-run-code-collapsed-portrait")

            // Tapping the collapsed code bar expands the code editor again while keeping logs visible.
            onNodeWithTag("script-code-toggle").performClick()
            waitForIdle()
            onNodeWithTag("script-editor").assertIsDisplayed()
            onNodeWithTag("script-run-log").assertIsDisplayed()
            val normalConsoleHeight = onNodeWithTag("script-console").fetchSemanticsNode().boundsInRoot.height
            assertTrue(collapsedConsoleHeight > normalConsoleHeight * 2f,
                "Collapsed-code log ($collapsedConsoleHeight) should be >2x taller than split log ($normalConsoleHeight)")
            savePng("script-run-code-expanded-portrait")

            // User can collapse the code editor again manually, and collapsing the console restores the editor.
            onNodeWithTag("script-code-toggle").performClick()
            waitForIdle()
            onNodeWithTag("script-editor").assertDoesNotExist()
            onNodeWithTag("script-console-collapse").performClick()
            waitForIdle()
            onNodeWithTag("script-editor").assertIsDisplayed()
            onNodeWithTag("script-run-log").assertDoesNotExist()
        } finally {
            model.close()
            Localization.initialize("zh", null)
        }
    }

    @Test
    fun runningScriptAutoCollapsesCodeEditorAndExpandsLogInDesktop() = runDesktopComposeUiTest(width = 1280, height = 720) {
        Localization.initialize("zh", "zh")
        val model = testConsoleModel()
        model.state.value = model.state.value.copy(
            connected = true,
            scriptTitle = "周五狂欢舞",
            scriptMessages = listOf("Beck Martin: Ready!", ">>> Techno Beat Drop! <<<"),
        )
        val doc = mutableStateOf(EditorDocument(
            scriptId = "friday",
            title = "周五狂欢舞",
            source = "def start():\n    log_ctrl.print_msg('Ready!')\n",
        ))
        try {
            setContent {
                TestWorkbenchTheme {
                    ScriptPage(model, doc, compact = false, onImport = {}, onExport = {}, onHostError = {})
                }
            }
            waitForIdle()
            onNodeWithTag("script-editor").assertIsDisplayed()
            val sideConsoleWidth = onNodeWithTag("script-console").fetchSemanticsNode().boundsInRoot.width
            onNodeWithTag("script-run").performClick()
            waitForIdle()
            onNodeWithTag("script-editor").assertDoesNotExist()
            val expandedConsoleWidth = onNodeWithTag("script-console").fetchSemanticsNode().boundsInRoot.width
            assertTrue(expandedConsoleWidth > sideConsoleWidth * 1.8f,
                "Desktop expanded log ($expandedConsoleWidth) should be much wider than side pane ($sideConsoleWidth)")
            val bitmap = onRoot().captureToImage()
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.readPixels(pixels)
            val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
            image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
            val file = File("build/reports/ui/script-run-code-collapsed-desktop.png")
            file.parentFile.mkdirs()
            ImageIO.write(image, "png", file)
            onNodeWithTag("script-code-toggle").performClick()
            waitForIdle()
            onNodeWithTag("script-editor").assertIsDisplayed()
        } finally {
            model.close()
            Localization.initialize("zh", null)
        }
    }

    @Test
    fun narrowAlbumTopBarBackReturnsFromDetailToListBeforeLeavingPage() = runDesktopComposeUiTest(width = 390, height = 800) {
        Localization.initialize("en", "en")
        val dir = Files.createTempDirectory("hanppie-album-back").toFile()
        val jpeg = File(dir, "capture-1700000000000-abcdef12.jpg")
        ImageIO.write(BufferedImage(32, 24, BufferedImage.TYPE_INT_RGB), "jpg", jpeg)
        val model = testConsoleModel(albumDirectory = { PlatformFile(dir) })
        var pageBackCalls = 0
        try {
            setContent {
                TestWorkbenchTheme {
                    RobotAlbumPage(model, Modifier.fillMaxSize(), onBack = { pageBackCalls++ }, showBack = true)
                }
            }
            waitUntil(timeoutMillis = 5_000) { model.robotAlbum.state.value.local.isNotEmpty() }
            val item = model.robotAlbum.state.value.local.single()
            onNodeWithTag("album-local-${item.file.hashCode()}").performClick()
            onNodeWithTag("album-detail").assertIsDisplayed()

            // First back from detail must return to list without exiting album route.
            onNodeWithTag("album-back").performClick()
            assertEquals(0, pageBackCalls)
            onNodeWithTag("album-list").assertIsDisplayed()

            // Second back from list exits album route.
            onNodeWithTag("album-back").performClick()
            assertEquals(1, pageBackCalls)
        } finally {
            model.close()
            dir.deleteRecursively()
        }
    }

    @Test
    fun localAlbumLoadFailureShowsPersistentInlineErrorInsteadOfEmptyState() = runDesktopComposeUiTest(width = 420, height = 780) {
        Localization.initialize("en", "en")
        val model = testConsoleModel(albumDirectory = { error("synthetic storage failure") })
        try {
            setContent {
                TestWorkbenchTheme {
                    RobotAlbumPage(model, Modifier.fillMaxSize(), onBack = {}, showBack = true)
                }
            }
            waitUntil(timeoutMillis = 5_000) { model.robotAlbum.state.value.localLoadFailed }
            onNodeWithTag("album-local-error").assertIsDisplayed()
            onNodeWithTag("album-local-retry").assertIsDisplayed()
            onNodeWithText(tr(Res.string.album_local_empty)).assertDoesNotExist()
        } finally {
            model.close()
        }
    }

    @Test
    fun staleMonotonicFrameAndSilentStreamStallRevokeDrivingInput() = runDesktopComposeUiTest(width = 900, height = 550) {
        mainClock.autoAdvance = false
        Localization.initialize("en", "en")
        val timeSource = TestTimeSource()
        val model = testConsoleModel()
        model.state.value = model.state.value.copy(
            connected = true,
            connectedAddress = "192.0.2.1",
            scriptRunPhase = ScriptRunPhase.IDLE,
        )
        val controller = object : ConsoleController by model {
            override fun enableRemote() { model.remoteEnabled.value = true }
        }
        var mediaRef: RemoteMediaController? = null
        try {
            setContent {
                val state by model.state.collectAsState()
                TestWorkbenchTheme {
                    RobotExperience(controller, state, false, Modifier.fillMaxSize(), {}, video = { mediaRef = it })
                }
            }
            waitForIdle()
            onNodeWithTag("enter-remote").performClick()
            mainClock.advanceTimeBy(1_600)
            waitForIdle()

            // Deliver a frame that was already stale at decode time -> even though videoReady(true)
            // just stamped wall-clock videoFrameAtEpochMillis, driving input MUST remain rejected (R2-UI-1 / R2-ARCH-4).
            val staleMark = timeSource.markNow()
            timeSource += 2.seconds
            runOnUiThread {
                model.videoFrames.publish("192.0.2.1", ImageBitmap(4, 4), receivedAt = staleMark)
                mediaRef!!.videoReady(true)
            }
            mainClock.advanceTimeBy(1_200)
            waitForIdle()
            onNodeWithTag("remote-surface").performKeyInput { keyDown(Key.W) }
            mainClock.advanceTimeBy(150)
            assertTrue(model.remoteInput.value.all { it == 0.0 }, "Stale decoded frame must never unlock driving input")
            onNodeWithTag("remote-surface").performKeyInput { keyUp(Key.W) }

            // Now deliver a genuinely fresh frame -> wait past the 600ms reveal + 400ms HUD animation so driving unlocks, then let stream stall -> revokes automatically.
            runOnUiThread {
                model.videoFrames.publish("192.0.2.1", ImageBitmap(4, 4), receivedAt = timeSource.markNow())
            }
            mainClock.advanceTimeBy(1_200)
            waitForIdle()
            onNodeWithTag("remote-surface").performKeyInput { keyDown(Key.W) }
            mainClock.advanceTimeBy(150)
            assertTrue(model.remoteInput.value[0] > 0.0, "Fresh live frame must allow driving input")

            // Advance monotonic clock past 750ms without delivering new frames, and let freshnessTick run.
            timeSource += 1.seconds
            mainClock.advanceTimeBy(300)
            waitForIdle()
            assertTrue(model.remoteInput.value.all { it == 0.0 }, "Silent stream stall must revoke driving input automatically")
            onNodeWithTag("remote-surface").performKeyInput { keyUp(Key.W) }

            // R3-UI P1-2: Press a driving key WHILE video is stale, then let video recover while STILL held -> must NOT auto-start driving!
            onNodeWithTag("remote-surface").performKeyInput { keyDown(Key.W) }
            mainClock.advanceTimeBy(100)
            runOnUiThread {
                model.videoFrames.publish("192.0.2.1", ImageBitmap(4, 4), receivedAt = timeSource.markNow())
            }
            mainClock.advanceTimeBy(300)
            waitForIdle()
            assertTrue(model.remoteInput.value.all { it == 0.0 }, "Key pressed while video was stale must stay suppressed on recovery")
            onNodeWithTag("remote-surface").performKeyInput { keyUp(Key.W) }

            // R3-UI P1-1: Start gimbal centering while live, then expire video -> gimbal velocity must drop to 0 (never overridden by centering).
            model.state.value = model.state.value.copy(
                gimbal = cn.elonzh.hanppie.robot.telemetry.GimbalTelemetry(0.0, 0.0, 20.0, 15.0, 0),
                gimbalReceivedAtMillis = kotlin.time.Clock.System.now().toEpochMilliseconds(),
            )
            runOnUiThread { model.recenterGimbal() }
            mainClock.advanceTimeBy(120)
            timeSource += 1.seconds
            mainClock.advanceTimeBy(300)
            waitForIdle()
            assertTrue(model.remoteInput.value.all { it == 0.0 }, "Stale video must cancel gimbal centering before zeroing")
        } finally {
            model.close()
        }
    }

    @Test
    fun cockpitStillTimesOutAndRecoversWhenLiveVideoArrivesLater() = runDesktopComposeUiTest(width = 900, height = 550) {
        mainClock.autoAdvance = false
        Localization.initialize("en", "en")
        val timeSource = TestTimeSource()
        val model = testConsoleModel()
        model.state.value = model.state.value.copy(
            connected = true,
            connectedAddress = "192.0.2.1",
            scriptRunPhase = ScriptRunPhase.IDLE,
        )
        val controller = object : ConsoleController by model {
            override fun enableRemote() { model.remoteEnabled.value = true }
        }
        var mediaRef: RemoteMediaController? = null
        try {
            setContent {
                val state by model.state.collectAsState()
                TestWorkbenchTheme {
                    RobotExperience(controller, state, false, Modifier.fillMaxSize(), {}, video = { media -> mediaRef = media })
                }
            }
            waitForIdle()
            // Simulate desktop prewarm emitting videoReady(true) + a still frame, then stalling > 750ms before entering (R3-UI P2 / R2-UI-2).
            runOnUiThread {
                model.videoFrames.publish("192.0.2.1", ImageBitmap(4, 4), receivedAt = timeSource.markNow())
                mediaRef?.videoReady(true)
            }
            timeSource += 2.seconds
            onNodeWithTag("enter-remote").performClick()
            mainClock.advanceTimeBy(10_500)
            waitForIdle()
            onNodeWithTag("cockpit-entry-error").assertIsDisplayed()
            onNodeWithTag("cockpit-entry-retry").assertIsDisplayed()
            onNodeWithTag("cockpit-entry-exit").assertIsDisplayed()

            runOnUiThread {
                model.videoFrames.recordLiveFrame("192.0.2.1", timeSource.markNow() - 1.seconds)
            }
            mainClock.advanceTimeBy(600)
            onNodeWithTag("cockpit-entry-error").assertIsDisplayed()

            runOnUiThread { model.videoFrames.recordLiveFrame("192.0.2.1", timeSource.markNow()) }
            mainClock.advanceTimeBy(600)
            onNodeWithTag("cockpit-entry-error").assertDoesNotExist()
            onNodeWithTag("remote-audio-toggle").assertIsEnabled()
        } finally {
            model.close()
        }
    }

    @Test
    fun routerPairingFailureDuringFinalAckKeepsGuideOpenWithInlineError() = runDesktopComposeUiTest(width = 500, height = 820) {
        Localization.initialize("en", "en")
        val ackGate = CompletableDeferred<Unit>()
        val runtime = object : RobotRuntime {
            override suspend fun discover(timeoutMillis: Long) = emptyList<DiscoveredRobot>()
            override suspend fun waitForRouterPairing(appId: String): RouterPairing =
                RouterPairing(DiscoveredRobot("192.168.2.50", "AA:BB:CC:DD:EE:FF", appId, pairing = true), sourcePort = 40928)
            override suspend fun acknowledgeRouterPairing(pairing: RouterPairing, appId: String) {
                ackGate.await()
                error("router ack timeout")
            }
            override fun open(
                target: RobotTarget,
                onFrame: (DussFrame) -> Unit,
                onLog: (String) -> Unit,
                onLost: (RobotSession, String) -> Unit,
            ): RobotSession = RobotSessionFixture()
        }
        val model = testConsoleModel(robotRuntime = runtime)
        try {
            setContent {
                TestWorkbenchTheme {
                    Console(model, mutableStateOf(EditorDocument()))
                }
            }
            onNodeWithTag("connection-status").performClick()
            onNodeWithTag("connection-guide").performClick()
            onNodeWithTag("router-mode").performScrollTo().performClick()
            onNodeWithTag("router-ssid").performTextInput("HomeWifi")
            onNodeWithTag("router-password").performTextInput("password123")
            onNodeWithTag("pair-router").performScrollTo().performClick()

            // Wait until connectTarget succeeds while acknowledgeRouterPairing is still suspended.
            waitUntil(timeoutMillis = 5_000) { model.state.value.connected && model.state.value.busy }
            // Guide page MUST stay open while pairing is still busy!
            onNodeWithTag("pair-router-waiting").performScrollTo().assertIsDisplayed()

            // Now fail final acknowledgement -> Console must stay on guide page and display inline error + Retry.
            ackGate.complete(Unit)
            waitUntil(timeoutMillis = 5_000) {
                !model.state.value.busy && !model.state.value.connected && model.state.value.error != null
            }
            // Console samples model.state every 100ms; wait for the sampled UI emission.
            waitUntil(timeoutMillis = 5_000) {
                onAllNodesWithTag("pair-router-error").fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithTag("pair-router-error").performScrollTo().assertIsDisplayed()
            onNodeWithTag("pair-router").performScrollTo().assertIsEnabled()
        } finally {
            ackGate.complete(Unit)
            model.close()
        }
    }

    @Test
    fun homeGuideIconSitsLeftOfConnectionStatusAndModeIconStaysConsistentAcrossPages() = runDesktopComposeUiTest(width = 1040, height = 700) {
        Localization.initialize("zh", "zh")
        val model = testConsoleModel()
        val directPrefs = cn.elonzh.hanppie.ui.settings.ConnectionPreferences(
            appId = "12345678",
            robots = listOf(
                cn.elonzh.hanppie.ui.settings.RememberedRobot(
                    ip = "192.168.2.1",
                    appId = "12345678",
                    mode = cn.elonzh.hanppie.ui.settings.ConnectionMode.DIRECT,
                ),
            ),
        )
        try {
            setContent { TestWorkbenchTheme { Console(model, mutableStateOf(EditorDocument())) } }
            waitForIdle()
            runOnIdle {
                model.connectionPreferences.value = directPrefs
                model.state.value = model.state.value.copy(
                    connected = true,
                    connectedAddress = "192.168.2.1",
                    battery = 82,
                )
            }
            waitUntil(timeoutMillis = 3_000) {
                onAllNodesWithTag("connection-mode-icon", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
            val guideBounds = onNodeWithTag("home-user-guide").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val statusBounds = onNodeWithTag("connection-status").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue(
                guideBounds.right <= statusBounds.left + 1f,
                "Home guide icon ($guideBounds) must sit to the left of connection status ($statusBounds)",
            )
            onNodeWithTag("connection-mode-icon", useUnmergedTree = true).assertIsDisplayed()

            // Verify consistent connection mode icon on Script, Chat, Media Library, Settings, and Diagnostics.
            for (nav in listOf("navigate-1", "navigate-3", "navigate-5", "navigate-4")) {
                onNodeWithTag(nav).performClick()
                waitForIdle()
                onNodeWithTag("connection-status").assertIsDisplayed()
                onNodeWithTag("connection-mode-icon", useUnmergedTree = true).assertIsDisplayed()
            }

            onNodeWithTag("settings-category-about").performScrollTo().performClick()
            onNodeWithTag("about-diagnostics").assertIsDisplayed().performClick()
            waitForIdle()
            onNodeWithTag("connection-status").assertIsDisplayed()
            onNodeWithTag("connection-mode-icon", useUnmergedTree = true).assertIsDisplayed()
        } finally {
            model.close()
            Localization.initialize("zh", null)
        }
    }
}
