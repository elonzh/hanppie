package cn.elonzh.hanppie.ui.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import cn.elonzh.hanppie.agent.runtime.AgentExecutionCancelledEvent
import cn.elonzh.hanppie.agent.runtime.MessageEvent
import cn.elonzh.hanppie.agent.runtime.SessionEvent
import cn.elonzh.hanppie.agent.runtime.SessionHistory
import cn.elonzh.hanppie.agent.runtime.TestSessionHistory
import cn.elonzh.hanppie.robot.lab.ScriptRunPhase
import cn.elonzh.hanppie.robot.protocol.DiscoveredRobot
import cn.elonzh.hanppie.robot.protocol.DussFrame
import cn.elonzh.hanppie.robot.session.RobotRuntime
import cn.elonzh.hanppie.robot.session.RobotSession
import cn.elonzh.hanppie.robot.session.RobotTarget
import cn.elonzh.hanppie.robot.session.RouterPairing
import cn.elonzh.hanppie.ui.i18n.Localization
import cn.elonzh.hanppie.ui.robot.album.MediaThumbnail
import cn.elonzh.hanppie.ui.robot.audio.DecodedLabAudio
import cn.elonzh.hanppie.ui.robot.audio.LabAudioImporter
import cn.elonzh.hanppie.ui.scripts.ScriptAudioLibrary
import cn.elonzh.hanppie.ui.scripts.StoredScript
import cn.elonzh.hanppie.ui.settings.ModelProviderPreset
import cn.elonzh.hanppie.ui.settings.ModelSettings
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.cacheDir
import io.github.vinceglb.filekit.path
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.io.Buffer
import kotlinx.io.RawSource
import kotlinx.io.buffered

class ConsoleArchitectureRegressionTest {
    private class ScriptedRuntime(
        private val sessions: ArrayDeque<RobotSessionFixture>,
    ) : RobotRuntime {
        val lostCallbacks = mutableListOf<(RobotSession, String) -> Unit>()
        val frameCallbacks = mutableListOf<(DussFrame) -> Unit>()

        override suspend fun discover(timeoutMillis: Long): List<DiscoveredRobot> = emptyList()
        override suspend fun waitForRouterPairing(appId: String): RouterPairing = error("unused")
        override suspend fun acknowledgeRouterPairing(pairing: RouterPairing, appId: String) = Unit

        override fun open(
            target: RobotTarget,
            onFrame: (DussFrame) -> Unit,
            onLog: (String) -> Unit,
            onLost: (RobotSession, String) -> Unit,
        ): RobotSession {
            frameCallbacks += onFrame
            lostCallbacks += onLost
            return sessions.removeFirst()
        }
    }

    @Test
    fun sameRobotReconnectPreservesUnknownScriptRunWhileDifferentRobotResets() = runBlocking {
        Localization.initialize("en", "en")
        val first = RobotSessionFixture()
        val second = RobotSessionFixture()
        val third = RobotSessionFixture()
        val runtime = ScriptedRuntime(ArrayDeque(listOf(first, second, third)))
        val model = testConsoleModel(robotRuntime = runtime)
        try {
            model.connect("192.168.2.1", "12345678")
            withTimeout(5_000) { while (!model.state.value.connected || model.state.value.busy) delay(10) }

            model.runScript("def start():\n    pass\n", "Guard")
            withTimeout(5_000) { while (model.state.value.scriptRunPhase != ScriptRunPhase.STARTING || model.state.value.busy) delay(10) }
            val runId = assertNotNull(model.state.value.scriptRunId)

            model.disconnect()
            withTimeout(5_000) { while (model.state.value.connected || model.state.value.busy) delay(10) }
            assertEquals(ScriptRunPhase.UNKNOWN, model.state.value.scriptRunPhase)

            // Reconnecting to the same robot must keep UNKNOWN until explicitly resolved.
            model.connect("192.168.2.1", "12345678")
            withTimeout(5_000) { while (!model.state.value.connected || model.state.value.busy) delay(10) }
            assertEquals(ScriptRunPhase.UNKNOWN, model.state.value.scriptRunPhase)
            assertEquals(runId, model.state.value.scriptRunId)
            assertTrue(model.state.value.canStop)
            assertFalse(model.state.value.canRun("pass"))

            // Connecting to a different robot must not carry over the first robot's unknown state.
            model.disconnect()
            withTimeout(5_000) { while (model.state.value.connected || model.state.value.busy) delay(10) }
            model.connect("192.168.2.2", "87654321")
            withTimeout(5_000) { while (!model.state.value.connected || model.state.value.busy) delay(10) }
            assertEquals(ScriptRunPhase.IDLE, model.state.value.scriptRunPhase)
            assertTrue(model.state.value.canRun("pass"))
        } finally {
            model.close()
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun pauseConnectionPreservesLocalAlbumThumbnailWorker() = runDesktopComposeUiTest {
        Localization.initialize("en", "en")
        val dir = Files.createTempDirectory("hanppie-album-pause").toFile()
        val runtime = ScriptedRuntime(ArrayDeque(listOf(RobotSessionFixture())))
        val model = testConsoleModel(robotRuntime = runtime, albumDirectory = { PlatformFile(dir) })
        try {
            model.connect("192.168.2.1", "12345678")
            waitUntil(timeoutMillis = 5_000) { model.state.value.connected && !model.state.value.busy }

            runBlocking { model.pauseConnection() }
            model.setForeground(true)

            val jpeg = File(dir, "capture-1700000000000-abcd1234.jpg")
            val image = BufferedImage(32, 24, BufferedImage.TYPE_INT_RGB)
            ImageIO.write(image, "jpg", jpeg)

            model.robotAlbum.loadLocal()
            waitUntil(timeoutMillis = 5_000) { model.robotAlbum.state.value.local.isNotEmpty() }
            val media = model.robotAlbum.state.value.local.single()
            model.robotAlbum.showLocalPreviews(listOf(media.file.path))
            waitUntil(timeoutMillis = 5_000) {
                model.robotAlbum.state.value.localThumbnails[media.file.path] is MediaThumbnail.Ready
            }
        } finally {
            model.close()
            dir.deleteRecursively()
        }
    }

    @Test
    fun staleSessionLostAndFrameCallbacksDoNotAffectReplacementSession() = runBlocking {
        Localization.initialize("en", "en")
        val first = RobotSessionFixture()
        val second = RobotSessionFixture()
        val runtime = ScriptedRuntime(ArrayDeque(listOf(first, second)))
        val model = testConsoleModel(robotRuntime = runtime)
        try {
            model.connect("192.168.2.1", "12345678")
            withTimeout(5_000) { while (!model.state.value.connected || model.state.value.busy) delay(10) }
            val staleLost = runtime.lostCallbacks[0]
            val staleFrame = runtime.frameCallbacks[0]

            model.disconnect()
            withTimeout(5_000) { while (model.state.value.connected || model.state.value.busy) delay(10) }

            model.connect("192.168.2.2", "12345678")
            withTimeout(5_000) { while (!model.state.value.connected || model.state.value.busy) delay(10) }
            model.enableRemote()
            withTimeout(5_000) { while (!model.remoteEnabled.value || model.state.value.busy) delay(10) }
            val packetsBefore = model.state.value.packets

            // Stale callbacks from the retired session must be ignored completely.
            staleLost(first, "stale timeout")
            staleFrame(DussFrame(0, 9, 2, 1, 0, 0x48, 8, byteArrayOf(1, 2, 3), true))
            delay(150)

            assertTrue(model.state.value.connected)
            assertEquals("192.168.2.2", model.state.value.connectedAddress)
            assertTrue(model.remoteEnabled.value)
            assertEquals(packetsBefore, model.state.value.packets)
        } finally {
            model.close()
        }
    }

    @Test
    fun desktopModelOverridesClearInheritedApiKeyWhenTargetOriginChanges() {
        val existing = ModelSettings(
            provider = ModelProviderPreset.OPENAI,
            endpoint = "https://api.openai.com/v1",
            model = "gpt-5",
            apiKey = "test-placeholder-credential",
        )
        val providerChanged = desktopModelOverrides(existing) { key ->
            when (key) {
                "HANPPIE_LLM_PROVIDER" -> "DEEPSEEK"
                else -> null
            }
        }
        assertEquals(ModelProviderPreset.DEEPSEEK, providerChanged.provider)
        assertEquals("", providerChanged.apiKey)

        val endpointChanged = desktopModelOverrides(existing) { key ->
            when (key) {
                "HANPPIE_LLM_ENDPOINT" -> "https://other-gateway.example/v1"
                else -> null
            }
        }
        assertEquals("", endpointChanged.apiKey)

        val sameOrigin = desktopModelOverrides(existing) { key ->
            when (key) {
                "HANPPIE_LLM_MODEL" -> "gpt-5-mini"
                else -> null
            }
        }
        assertEquals("test-placeholder-credential", sameOrigin.apiKey)

        // R3-ARCH P1-3 / R3-AGENT P1-4: HANPPIE_LLM_API_KEY without matching HANPPIE_LLM_ENDPOINT
        // must NOT re-bind onto a user-saved custom host that differs from the provider default origin.
        val customHostSaved = ModelSettings(
            provider = ModelProviderPreset.OPENAI,
            endpoint = "https://other-gateway.example/v1",
            model = "gpt-5",
            apiKey = "",
        )
        val envOnlyKey = desktopModelOverrides(customHostSaved) { key ->
            when (key) {
                "HANPPIE_LLM_API_KEY" -> "env-openai-key"
                else -> null
            }
        }
        assertEquals("", envOnlyKey.apiKey, "Env API key must not silently attach to a different saved endpoint origin")
    }

    @Test
    fun windowInactivationStopsDriveInputsWithoutDisconnecting() = runBlocking {
        Localization.initialize("en", "en")
        val fixture = RobotSessionFixture()
        val runtime = ScriptedRuntime(ArrayDeque(listOf(fixture)))
        val model = testConsoleModel(robotRuntime = runtime)
        try {
            model.connect("192.168.2.1", "12345678")
            withTimeout(5_000) { while (!model.state.value.connected || model.state.value.busy) delay(10) }
            model.enableRemote()
            withTimeout(5_000) { while (!model.remoteEnabled.value || model.state.value.busy) delay(10) }

            model.drive(0.4, 0.0, 0.0, 0.0, 0.0)
            assertEquals(0.4, model.remoteInput.value[0])

            model.setWindowActive(false)
            assertTrue(model.state.value.connected)
            assertTrue(model.remoteInput.value.all { it == 0.0 })
            model.drive(0.5, 0.0, 0.0, 0.0, 0.0)
            assertTrue(model.remoteInput.value.all { it == 0.0 })

            model.setWindowActive(true)
            assertTrue(model.remoteInput.value.all { it == 0.0 })
        } finally {
            model.close()
        }
    }

    @Test
    fun highFrequencyTelemetryDoesNotBlockOperationAcquisition() = runBlocking {
        Localization.initialize("en", "en")
        val fixture = RobotSessionFixture()
        val runtime = ScriptedRuntime(ArrayDeque(listOf(fixture)))
        val model = testConsoleModel(robotRuntime = runtime)
        try {
            model.connect("192.168.2.1", "12345678")
            withTimeout(5_000) { while (!model.state.value.connected || model.state.value.busy) delay(10) }

            val spammer = launch(Dispatchers.Default) {
                repeat(400) { seq ->
                    model.receive(DussFrame(0, 9, 2, seq, 0, 0x48, 8, byteArrayOf(0), true))
                }
            }
            model.enableRemote()
            withTimeout(5_000) { while (!model.remoteEnabled.value || model.state.value.busy) delay(10) }
            spammer.join()
            assertTrue(model.remoteEnabled.value)
        } finally {
            model.close()
        }
    }

    @Test
    fun scriptAudioStreamingImportEnforcesSizeLimitWithoutReadingPastLimit() = runBlocking {
        Localization.initialize("en", "en")
        val script = StoredScript("s1", "Audio", "pass", 1L, 1L)
        val repo = MemoryScriptRepository(initial = listOf(script))
        val importer = object : LabAudioImporter {
            override suspend fun decode(name: String, bytes: ByteArray): DecodedLabAudio =
                DecodedLabAudio(1000L, ByteArray(10))
            override fun close() = Unit
        }
        val library = ScriptAudioLibrary(repo, importer)
        library.open(script.id)

        // Known size > 50 MiB must fail before opening the stream.
        var opened = false
        assertFailsWith<Exception> {
            library.import("huge.wav", knownSize = 51L * 1024 * 1024) {
                opened = true
                Buffer()
            }
        }
        assertFalse(opened)

        // Unknown size stream exceeding 50 MiB must stop reading immediately past the limit.
        val readBytes = AtomicInteger(0)
        val infiniteZeroSource = object : RawSource {
            override fun readAtMostTo(sink: Buffer, byteCount: Long): Long {
                val n = minOf(byteCount, 64L * 1024L).toInt()
                sink.write(ByteArray(n))
                readBytes.addAndGet(n)
                return n.toLong()
            }
            override fun close() = Unit
        }
        assertFailsWith<Exception> {
            library.import("unknown.wav", knownSize = null) { infiniteZeroSource.buffered() }
        }
        assertTrue(readBytes.get() <= 51 * 1024 * 1024)
    }

    @Test
    fun emergencyStopSendsRobotStopWithoutWaitingForBlockedChatPersistence() = runBlocking {
        Localization.initialize("en", "en")
        val releaseChatAppend = CompletableDeferred<Unit>()
        val backing = TestSessionHistory()
        val blockingHistory = object : SessionHistory by backing {
            override suspend fun append(sessionId: String, event: SessionEvent): SessionEvent {
                if (event is AgentExecutionCancelledEvent ||
                    (event is MessageEvent && event.message is ai.koog.prompt.message.Message.System)
                ) {
                    releaseChatAppend.await()
                }
                return backing.append(sessionId, event)
            }
        }
        val httpGate = CompletableDeferred<Unit>()
        val client = HttpClient(MockEngine {
            httpGate.await()
            respond("""{"choices":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        })
        val fixture = RobotSessionFixture()
        val runtime = ScriptedRuntime(ArrayDeque(listOf(fixture)))
        val model = testConsoleModel(
            robotRuntime = runtime,
            sessionHistory = blockingHistory,
            createAgentHttpClient = { client },
        )
        try {
            model.connect("192.168.2.1", "12345678")
            withTimeout(5_000) { while (!model.state.value.connected || model.state.value.busy) delay(10) }
            model.state.value = model.state.value.copy(
                scriptRunId = "run-1",
                scriptRunPhase = ScriptRunPhase.RUNNING,
            )

            withTimeout(5_000) { while (!model.chat.state.value.ready) delay(10) }
            model.chat.send(
                "hi",
                ModelSettings(
                    provider = ModelProviderPreset.OPENAI,
                    endpoint = "https://example.invalid/v1",
                    model = "gpt-5",
                    apiKey = "test-key",
                ),
            )
            withTimeout(5_000) { while (!model.chat.state.value.running) delay(10) }

            model.stop()
            withTimeout(3_000) { while (fixture.labStopCount.get() == 0) delay(10) }
            assertEquals(1, fixture.labStopCount.get())
            withTimeout(3_000) { while (model.state.value.scriptRunPhase != ScriptRunPhase.STOP_UNCONFIRMED) delay(10) }
        } finally {
            releaseChatAppend.complete(Unit)
            httpGate.complete(Unit)
            model.close()
        }
    }

    @Test
    fun visitingSecondRobotPreservesFirstRobotPendingRunAndStopRequiresRealDispatch() = runBlocking {
        Localization.initialize("en", "en")
        val robotA1 = RobotSessionFixture()
        val robotB = RobotSessionFixture()
        var allowStopRun = false
        val stopRunArgs = mutableListOf<Pair<String, String>>()
        val robotA2 = object : RobotSession by RobotSessionFixture() {
            override val lab = object : cn.elonzh.hanppie.robot.session.RobotLabSession {
                override fun invalidateMode() = Unit
                override suspend fun upload(source: String, title: String, audio: List<cn.elonzh.hanppie.robot.lab.LabAudioClip>) =
                    cn.elonzh.hanppie.robot.lab.LabUpload("h", "0123456789abcdef0123456789abcdef", "0123456789abcdef", 0L)
                override suspend fun start(): String = "0123456789abcdef0123456789abcdef"
                override suspend fun start(expectedStopFence: Long): String = start()
                override suspend fun stop() = Unit
                override suspend fun stopRun(runId: String, sign: String): Boolean {
                    stopRunArgs += runId to sign
                    return allowStopRun
                }
                override suspend fun complete(runId: String): Boolean = true
            }
        }
        val sessions = ArrayDeque<RobotSession>(listOf(robotA1, robotB, robotA2))
        val runtime = object : RobotRuntime {
            override suspend fun discover(timeoutMillis: Long) = emptyList<DiscoveredRobot>()
            override suspend fun waitForRouterPairing(appId: String): RouterPairing = error("unused")
            override suspend fun acknowledgeRouterPairing(pairing: RouterPairing, appId: String) = Unit
            override fun open(
                target: RobotTarget,
                onFrame: (DussFrame) -> Unit,
                onLog: (String) -> Unit,
                onLost: (RobotSession, String) -> Unit,
            ): RobotSession = sessions.removeFirst()
        }
        val model = testConsoleModel(robotRuntime = runtime)
        try {
            // Connect A, start script, disconnect -> A has pending run.
            model.connect("192.168.2.1", "12345678")
            withTimeout(5_000) { while (!model.state.value.connected || model.state.value.busy) delay(10) }
            model.runScript("def start():\n    pass\n", "Guard")
            withTimeout(5_000) { while (model.state.value.scriptRunPhase != ScriptRunPhase.STARTING || model.state.value.busy) delay(10) }
            val runId = assertNotNull(model.state.value.scriptRunId)

            model.disconnect()
            withTimeout(5_000) { while (model.state.value.connected || model.state.value.busy) delay(10) }

            // Visit B (idle) and disconnect -> must NOT wipe A's pending run (R2-ARCH-2).
            model.connect("192.168.2.2", "87654321")
            withTimeout(5_000) { while (!model.state.value.connected || model.state.value.busy) delay(10) }
            assertEquals(ScriptRunPhase.IDLE, model.state.value.scriptRunPhase)
            model.disconnect()
            withTimeout(5_000) { while (model.state.value.connected || model.state.value.busy) delay(10) }

            // Return to A -> STILL UNKNOWN with run blocked.
            model.connect("192.168.2.1", "12345678")
            withTimeout(5_000) { while (!model.state.value.connected || model.state.value.busy) delay(10) }
            assertEquals(ScriptRunPhase.UNKNOWN, model.state.value.scriptRunPhase)
            assertEquals(runId, model.state.value.scriptRunId)
            assertFalse(model.state.value.canRun("pass"))
            assertTrue(model.state.value.canStop)

            // If stopRun cannot dispatch a real stop frame, stay UNKNOWN and keep run blocked (R2-ARCH-1).
            model.stop()
            withTimeout(5_000) { while (stopRunArgs.isEmpty() || model.state.value.busy) delay(10) }
            assertEquals(runId to "0123456789abcdef", stopRunArgs.single())
            assertEquals(ScriptRunPhase.UNKNOWN, model.state.value.scriptRunPhase)
            assertFalse(model.state.value.canRun("pass"))
            assertTrue(model.state.value.canStop)

            // Once stopRun genuinely dispatches, transition to STOP_UNCONFIRMED.
            allowStopRun = true
            model.stop()
            withTimeout(5_000) { while (model.state.value.scriptRunPhase != ScriptRunPhase.STOP_UNCONFIRMED || model.state.value.busy) delay(10) }
            assertEquals(2, stopRunArgs.size)
            assertTrue(model.state.value.canRun("pass"))
        } finally {
            model.close()
        }
    }

    @Test
    fun stopDuringStartingFencesQueuedStartDispatch() = runBlocking {
        Localization.initialize("en", "en")
        val uploadedGate = CompletableDeferred<Unit>()
        val proceedToStart = CompletableDeferred<Unit>()
        val startInvocations = AtomicInteger(0)
        val stopFence = AtomicInteger(0)
        val base = RobotSessionFixture()
        val gatedSession = object : RobotSession by base {
            override val lab = object : cn.elonzh.hanppie.robot.session.RobotLabSession {
                override fun invalidateMode() = Unit
                override suspend fun upload(source: String, title: String, audio: List<cn.elonzh.hanppie.robot.lab.LabAudioClip>): cn.elonzh.hanppie.robot.lab.LabUpload {
                    val fence = stopFence.get().toLong()
                    uploadedGate.complete(Unit)
                    return cn.elonzh.hanppie.robot.lab.LabUpload("h", "0123456789abcdef0123456789abcdef", "0123456789abcdef", fence)
                }
                override suspend fun start(): String = start(stopFence.get().toLong())
                override suspend fun start(expectedStopFence: Long): String {
                    proceedToStart.await()
                    check(stopFence.get().toLong() == expectedStopFence) { "fenced" }
                    startInvocations.incrementAndGet()
                    return "0123456789abcdef0123456789abcdef"
                }
                override suspend fun stop() {
                    stopFence.incrementAndGet()
                    base.labStopCount.incrementAndGet()
                }
                override suspend fun stopRun(runId: String, sign: String): Boolean {
                    stop()
                    return true
                }
                override suspend fun complete(runId: String): Boolean = true
            }
        }
        val runtime = object : RobotRuntime {
            override suspend fun discover(timeoutMillis: Long) = emptyList<DiscoveredRobot>()
            override suspend fun waitForRouterPairing(appId: String): RouterPairing = error("unused")
            override suspend fun acknowledgeRouterPairing(pairing: RouterPairing, appId: String) = Unit
            override fun open(
                target: RobotTarget,
                onFrame: (DussFrame) -> Unit,
                onLog: (String) -> Unit,
                onLost: (RobotSession, String) -> Unit,
            ): RobotSession = gatedSession
        }
        val model = testConsoleModel(robotRuntime = runtime)
        try {
            model.connect("192.168.2.1", "12345678")
            withTimeout(5_000) { while (!model.state.value.connected || model.state.value.busy) delay(10) }

            model.runScript("def start():\n    pass\n", "Fenced")
            withTimeout(5_000) { uploadedGate.await() }
            withTimeout(5_000) { while (model.state.value.scriptRunPhase != ScriptRunPhase.STARTING) delay(10) }

            model.stop()
            proceedToStart.complete(Unit)
            withTimeout(5_000) { while (model.state.value.scriptRunPhase != ScriptRunPhase.STOP_UNCONFIRMED || model.state.value.busy) delay(10) }
            assertEquals(0, startInvocations.get(), "Stop during STARTING must irreversibly fence start dispatch (R2-ARCH-9)")
        } finally {
            proceedToStart.complete(Unit)
            model.close()
        }
    }

    @Test
    fun manualEndpointOriginChangeClearsBoundApiKeyWhileSameOriginPreservesIt() {
        val original = ModelSettings(
            provider = ModelProviderPreset.OPENAI,
            endpoint = "https://api.openai.com/v1",
            model = "gpt-5",
            apiKey = "secret-openai-key",
        )
        assertEquals("secret-openai-key", original.withEndpoint("https://api.openai.com/v2").apiKey)
        assertEquals("", original.withEndpoint("https://evil.example/v1").apiKey)
        assertEquals("", original.withEndpoint("https://api.openai.com:8443/v1").apiKey)
        assertEquals("", original.withEndpoint("http://api.openai.com/v1").apiKey)
    }

    @Test
    fun stagedUploadResumesAfterBackgroundDisconnectOnlyForSameRobot(): Unit = runBlocking {
        FileKit.init("hanppie-test")
        Localization.initialize("en", "en")
        val uploaded = mutableListOf<Pair<String, String>>()
        fun sessionWithUploadRecorder(name: String): RobotSession {
            val base = RobotSessionFixture()
            return object : RobotSession by base {
                override val files = object : cn.elonzh.hanppie.robot.files.RobotFileService by base.files {
                    override suspend fun upload(directory: String, preferredName: String, source: kotlinx.io.Source): cn.elonzh.hanppie.robot.files.RobotFileEntry {
                        uploaded += name to preferredName
                        return cn.elonzh.hanppie.robot.files.RobotFileEntry("$directory/$preferredName", preferredName, cn.elonzh.hanppie.robot.files.RobotFileKind.FILE, 4)
                    }
                }
            }
        }
        val sessions = ArrayDeque<RobotSession>(
            listOf(
                sessionWithUploadRecorder("A1"),
                sessionWithUploadRecorder("B-same-ip-unverified"),
                sessionWithUploadRecorder("A2"),
                sessionWithUploadRecorder("IP1"),
            ),
        )
        val knownRobot = DiscoveredRobot(ip = "192.168.2.1", mac = "AA:BB:CC:DD:EE:FF", appId = "12345678", pairing = false)
        val runtime = object : RobotRuntime {
            override suspend fun discover(timeoutMillis: Long) = listOf(knownRobot)
            override suspend fun waitForRouterPairing(appId: String): RouterPairing = error("unused")
            override suspend fun acknowledgeRouterPairing(pairing: RouterPairing, appId: String) = Unit
            override fun open(
                target: RobotTarget,
                onFrame: (DussFrame) -> Unit,
                onLog: (String) -> Unit,
                onLost: (RobotSession, String) -> Unit,
            ): RobotSession = sessions.removeFirst()
        }
        val model = testConsoleModel(robotRuntime = runtime)
        val tempDir = Files.createTempDirectory("hanppie-upload-vm-")
        val storage = WorkbenchStorage(
            settings = MemorySettingsStore(),
            scripts = MemoryScriptRepository(),
            skills = CompletableDeferred(cn.elonzh.hanppie.agent.skills.SkillLibrary(emptyList()) { _, _ -> "" }),
            agentRuntime = cn.elonzh.hanppie.agent.runtime.openAgentRuntimeStorage(tempDir.resolve("runtime.db"), tempDir.resolve("events")),
            scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Default),
        )
        val vm = WorkbenchViewModel(model, storage, "en")
        val tempSource = Files.createTempFile("hanppie-upload-", ".txt").toFile().apply { writeText("hello") }
        try {
            // 1. Verified MAC identity: discover() auto-connects with freshly observed MAC.
            model.discover()
            withTimeout(5_000) { while (!model.state.value.connected || model.state.value.busy) delay(10) }
            assertEquals("mac:AA:BB:CC:DD:EE:FF", model.currentVerifiedRobotMac)

            // Simulate Android ON_STOP happening while the file picker is open.
            vm.uploadRobotFileWithPicker("/") {
                model.pauseConnection()
                model.setForeground(true)
                PlatformFile(tempSource)
            }
            assertTrue(uploaded.isEmpty(), "Upload should be staged while disconnected")

            // 1a. Manual reconnect to the SAME IP/AppID WITHOUT fresh discovery must NOT auto-upload (R4-ARCH P1)!
            model.connect("192.168.2.1", "12345678")
            withTimeout(5_000) { while (!model.state.value.connected || model.state.value.busy) delay(10) }
            assertEquals(null, model.currentVerifiedRobotMac)
            delay(150)
            assertTrue(uploaded.isEmpty(), "Same-IP reconnect without fresh MAC verification must NOT receive staged upload")

            // 1b. Re-stage on freshly verified MAC robot, then reconnect via discovery -> resumes automatically.
            model.disconnect()
            withTimeout(5_000) { while (model.state.value.connected || model.state.value.busy) delay(10) }
            model.discover()
            withTimeout(5_000) { while (!model.state.value.connected || model.state.value.busy) delay(10) }
            vm.uploadRobotFileWithPicker("/") {
                model.pauseConnection()
                model.setForeground(true)
                PlatformFile(tempSource)
            }
            model.discover()
            withTimeout(5_000) { while (uploaded.isEmpty()) delay(20) }
            assertEquals(listOf("IP1" to tempSource.name), uploaded)

            // 2. Unverified IP-only identity (no fresh MAC): must NOT auto-stage across disconnect (R3-ARCH P1-4).
            model.disconnect()
            withTimeout(5_000) { while (model.state.value.connected || model.state.value.busy) delay(10) }
            sessions.addLast(sessionWithUploadRecorder("IP-ONLY"))
            model.connect("192.168.2.9", "12345678")
            withTimeout(5_000) { while (!model.state.value.connected || model.state.value.busy) delay(10) }
            assertEquals(null, model.currentVerifiedRobotMac)
            assertFailsWith<IllegalStateException> {
                vm.uploadRobotFileWithPicker("/") {
                    model.pauseConnection()
                    model.setForeground(true)
                    PlatformFile(tempSource)
                }
            }
        } finally {
            tempSource.delete()
            vm.shutdown()
            tempDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun downloadCleansTemporaryCacheOnFtpErrorSaverCancelAndCopyFailure() = runBlocking {
        FileKit.init("hanppie-test")
        Localization.initialize("en", "en")
        var failFtp = true
        val base = RobotSessionFixture()
        val session = object : RobotSession by base {
            override val files = object : cn.elonzh.hanppie.robot.files.RobotFileService by base.files {
                override suspend fun download(path: String, destination: kotlinx.io.Sink) {
                    destination.write("partial-bytes".encodeToByteArray())
                    destination.flush()
                    if (failFtp) error("ftp interrupted")
                }
            }
        }
        val runtime = object : RobotRuntime {
            override suspend fun discover(timeoutMillis: Long) = emptyList<DiscoveredRobot>()
            override suspend fun waitForRouterPairing(appId: String): RouterPairing = error("unused")
            override suspend fun acknowledgeRouterPairing(pairing: RouterPairing, appId: String) = Unit
            override fun open(
                target: RobotTarget,
                onFrame: (DussFrame) -> Unit,
                onLog: (String) -> Unit,
                onLost: (RobotSession, String) -> Unit,
            ): RobotSession = session
        }
        val model = testConsoleModel(robotRuntime = runtime)
        val tempDir = Files.createTempDirectory("hanppie-download-vm-")
        val storage = WorkbenchStorage(
            settings = MemorySettingsStore(),
            scripts = MemoryScriptRepository(),
            skills = CompletableDeferred(cn.elonzh.hanppie.agent.skills.SkillLibrary(emptyList()) { _, _ -> "" }),
            agentRuntime = cn.elonzh.hanppie.agent.runtime.openAgentRuntimeStorage(tempDir.resolve("runtime.db"), tempDir.resolve("events")),
            scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Default),
        )
        val vm = WorkbenchViewModel(model, storage, "en")
        val cacheDir = File(FileKit.cacheDir.path, "robot-files")
        val entry = cn.elonzh.hanppie.robot.files.RobotFileEntry("/demo.bin", "demo.bin", cn.elonzh.hanppie.robot.files.RobotFileKind.FILE, 13)
        try {
            model.connect("192.168.2.1", "12345678")
            withTimeout(5_000) { while (!model.state.value.connected || model.state.value.busy) delay(10) }

            val beforeFiles = cacheDir.listFiles()?.map { it.name }?.toSet().orEmpty()
            // 1. Mid-transfer FTP failure: temp file deleted, no "downloaded" message.
            vm.downloadRobotFileWithSaver(entry) { _, _ -> error("saver must not open on FTP failure") }
            assertNotNull(model.robotFiles.state.value.error)
            assertEquals(null, model.robotFiles.state.value.message)
            assertEquals(beforeFiles, cacheDir.listFiles()?.map { it.name }?.toSet().orEmpty())

            // 2. FTP succeeds, user cancels saver: temp file deleted, no "downloaded" message.
            failFtp = false
            vm.downloadRobotFileWithSaver(entry) { _, _ -> null }
            assertEquals(null, model.robotFiles.state.value.message)
            assertFalse(model.robotFiles.state.value.busy)
            assertEquals(beforeFiles, cacheDir.listFiles()?.map { it.name }?.toSet().orEmpty())

            // 3. Destination copy fails (parent is a regular file, cannot create destination): temp file deleted, error reported, no "downloaded" message.
            val blockingFile = Files.createTempFile("hanppie-bad-parent-", ".dat").toFile()
            val impossibleDest = File(blockingFile, "cannot-create.bin")
            try {
                assertFailsWith<Exception> {
                    vm.downloadRobotFileWithSaver(entry) { _, _ -> PlatformFile(impossibleDest) }
                }
                assertNotNull(model.robotFiles.state.value.error)
                assertEquals(null, model.robotFiles.state.value.message)
                assertEquals(beforeFiles, cacheDir.listFiles()?.map { it.name }?.toSet().orEmpty())
            } finally {
                blockingFile.delete()
            }
        } finally {
            vm.shutdown()
            tempDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun reconnectedFailedScriptMarkerRestoresUnknownInsteadOfStrandingCompleting(): Unit = runBlocking {
        Localization.initialize("en", "en")
        val robotA1 = RobotSessionFixture()
        val completeCalls = AtomicInteger(0)
        val robotA2 = object : RobotSession by RobotSessionFixture() {
            override val lab = object : cn.elonzh.hanppie.robot.session.RobotLabSession {
                override fun invalidateMode() = Unit
                override suspend fun upload(source: String, title: String, audio: List<cn.elonzh.hanppie.robot.lab.LabAudioClip>) =
                    cn.elonzh.hanppie.robot.lab.LabUpload("h", "0123456789abcdef0123456789abcdef", "0123456789abcdef", 0L)
                override suspend fun start(): String = "0123456789abcdef0123456789abcdef"
                override suspend fun start(expectedStopFence: Long): String = start()
                override suspend fun stop() = Unit
                override suspend fun stopRun(runId: String, sign: String): Boolean = true
                override suspend fun complete(runId: String): Boolean {
                    completeCalls.incrementAndGet()
                    return false
                }
            }
        }
        val sessions = ArrayDeque<RobotSession>(listOf(robotA1, robotA2))
        val runtime = object : RobotRuntime {
            override suspend fun discover(timeoutMillis: Long) = emptyList<DiscoveredRobot>()
            override suspend fun waitForRouterPairing(appId: String): RouterPairing = error("unused")
            override suspend fun acknowledgeRouterPairing(pairing: RouterPairing, appId: String) = Unit
            override fun open(
                target: RobotTarget,
                onFrame: (DussFrame) -> Unit,
                onLog: (String) -> Unit,
                onLost: (RobotSession, String) -> Unit,
            ): RobotSession = sessions.removeFirst()
        }
        val model = testConsoleModel(robotRuntime = runtime)
        try {
            model.connect("192.168.2.1", "12345678")
            withTimeout(5_000) { while (!model.state.value.connected || model.state.value.busy) delay(10) }
            model.runScript("def start():\n    pass\n", "Guard")
            withTimeout(5_000) { while (model.state.value.scriptRunPhase != ScriptRunPhase.STARTING || model.state.value.busy) delay(10) }
            val runId = assertNotNull(model.state.value.scriptRunId)

            model.disconnect()
            withTimeout(5_000) { while (model.state.value.connected || model.state.value.busy) delay(10) }

            model.connect("192.168.2.1", "12345678")
            withTimeout(5_000) { while (!model.state.value.connected || model.state.value.busy) delay(10) }
            assertEquals(ScriptRunPhase.UNKNOWN, model.state.value.scriptRunPhase)

            // Deliver matching FAILED (status=5) script status marker on reconnected session where lab.complete returns false (R3-ARCH P1-5).
            val failedPayload = ByteArray(1 + 32 + 1)
            failedPayload[0] = 5 // FAILED (LabScriptStatus)
            runId.encodeToByteArray().copyInto(failedPayload, 1)
            model.receive(DussFrame(0, 0x19, 2, 7, 0, 0x3f, 0xa5, failedPayload, true))
            withTimeout(2_000) { while (completeCalls.get() == 0) delay(10) }
            delay(100)
            assertEquals(1, completeCalls.get(), "finishReportedRun must invoke lab.complete(runId)")
            assertEquals(ScriptRunPhase.UNKNOWN, model.state.value.scriptRunPhase)
            assertTrue(model.state.value.canStop, "Stop action must remain available when cleanup could not complete")
        } finally {
            model.close()
        }
    }

    @Test
    fun continuousFiringStopsAutomaticallyWhenVideoBecomesStale(): Unit = runBlocking {
        Localization.initialize("en", "en")
        val irCount = AtomicInteger(0)
        val base = RobotSessionFixture()
        val session = object : RobotSession by base {
            override fun fireInfrared() {
                irCount.incrementAndGet()
            }
        }
        val runtime = object : RobotRuntime {
            override suspend fun discover(timeoutMillis: Long) = emptyList<DiscoveredRobot>()
            override suspend fun waitForRouterPairing(appId: String): RouterPairing = error("unused")
            override suspend fun acknowledgeRouterPairing(pairing: RouterPairing, appId: String) = Unit
            override fun open(
                target: RobotTarget,
                onFrame: (DussFrame) -> Unit,
                onLog: (String) -> Unit,
                onLost: (RobotSession, String) -> Unit,
            ): RobotSession = session
        }
        val model = testConsoleModel(robotRuntime = runtime)
        try {
            model.connect("192.168.2.1", "12345678")
            withTimeout(5_000) { while (!model.state.value.connected || model.state.value.busy) delay(10) }
            model.enableRemote()
            withTimeout(5_000) { while (!model.remoteEnabled.value || model.state.value.busy) delay(10) }

            // Without a live video frame, startFiring must not start at all (R3-UI P1-3 / R3-ARCH P1-2).
            model.startFiring()
            assertFalse(model.firing.value)
            assertEquals(0, irCount.get())

            // With a live frame, startFiring fires; expiring the video frame stops the IO loop without UI intervention.
            model.videoFrames.recordLiveFrame("192.168.2.1", connectionRevision = model.currentConnectionRevision)
            model.startFiring()
            withTimeout(2_000) { while (irCount.get() < 1) delay(10) }
            model.videoFrames.clearFreshness()
            withTimeout(2_000) { while (model.firing.value) delay(20) }
            val settled = irCount.get()
            delay(300)
            assertEquals(settled, irCount.get(), "Firing IO loop must stay halted once video freshness expires")
        } finally {
            model.close()
        }
    }

    @Test
    fun enterBackgroundHaltsRemoteControlWithoutDisconnectingSession(): Unit = runBlocking {
        Localization.initialize("en", "en")
        val openCount = AtomicInteger(0)
        val pausedResources = AtomicInteger(0)
        val haltCount = AtomicInteger(0)
        val baseSession = RobotSessionFixture()
        val session = object : RobotSession by baseSession {
            override fun halt() {
                haltCount.incrementAndGet()
                baseSession.halt()
            }
        }
        val runtime = object : RobotRuntime {
            override suspend fun discover(timeoutMillis: Long) = listOf(DiscoveredRobot("192.168.2.1", "AA:BB:CC:DD:EE:FF", "12345678", pairing = false))
            override suspend fun waitForRouterPairing(appId: String): RouterPairing = error("unused")
            override suspend fun acknowledgeRouterPairing(pairing: RouterPairing, appId: String) = Unit
            override fun open(
                target: RobotTarget,
                onFrame: (DussFrame) -> Unit,
                onLog: (String) -> Unit,
                onLost: (RobotSession, String) -> Unit,
            ): RobotSession {
                openCount.incrementAndGet()
                return session
            }
        }
        val model = testConsoleModel(robotRuntime = runtime)
        val tempDir = Files.createTempDirectory("hanppie-bg-keepalive-")
        val storage = WorkbenchStorage(
            settings = MemorySettingsStore(),
            scripts = MemoryScriptRepository(),
            skills = CompletableDeferred(cn.elonzh.hanppie.agent.skills.SkillLibrary(emptyList()) { _, _ -> "" }),
            agentRuntime = cn.elonzh.hanppie.agent.runtime.openAgentRuntimeStorage(tempDir.resolve("runtime.db"), tempDir.resolve("events")),
            scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Default),
        )
        val vm = WorkbenchViewModel(model, storage, "en", pausePlatformResources = { pausedResources.incrementAndGet() })
        try {
            model.discover()
            withTimeout(5_000) { while (!model.state.value.connected || model.state.value.busy) delay(10) }
            model.enableRemote()
            withTimeout(5_000) { while (!model.remoteEnabled.value || model.state.value.busy) delay(10) }
            val revisionBefore = model.currentConnectionRevision

            vm.enterBackground()
            assertEquals(1, pausedResources.get())
            assertFalse(model.isForeground)
            assertFalse(model.windowActive.value)
            assertFalse(model.remoteEnabled.value)
            assertTrue(haltCount.get() > 0)
            assertTrue(model.state.value.connected, "Backgrounding must keep the active UDP session alive")
            assertFalse(baseSession.closed)

            vm.enterForeground()
            delay(150)
            assertTrue(model.isForeground)
            assertTrue(model.state.value.connected)
            assertEquals(revisionBefore, model.currentConnectionRevision)
            assertEquals(1, openCount.get(), "Returning to foreground while still connected must not reconnect")

            // Explicit user disconnect shortly after returning must never be overridden by thaw recovery.
            model.disconnect()
            withTimeout(5_000) { while (model.state.value.connected || model.state.value.busy) delay(10) }
            delay(250)
            assertFalse(model.state.value.connected)
            assertEquals(1, openCount.get())
        } finally {
            vm.shutdown()
            tempDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun enterForegroundRecoversLinkLossDuringOrImmediatelyAfterBackground(): Unit = runBlocking {
        Localization.initialize("en", "en")
        val openCount = AtomicInteger(0)
        var currentSession: RobotSessionFixture? = null
        var currentOnLost: ((RobotSession, String) -> Unit)? = null
        val runtime = object : RobotRuntime {
            override suspend fun discover(timeoutMillis: Long) = listOf(DiscoveredRobot("192.168.2.1", "AA:BB:CC:DD:EE:FF", "12345678", pairing = false))
            override suspend fun waitForRouterPairing(appId: String): RouterPairing = error("unused")
            override suspend fun acknowledgeRouterPairing(pairing: RouterPairing, appId: String) = Unit
            override fun open(
                target: RobotTarget,
                onFrame: (DussFrame) -> Unit,
                onLog: (String) -> Unit,
                onLost: (RobotSession, String) -> Unit,
            ): RobotSession {
                openCount.incrementAndGet()
                return RobotSessionFixture().also {
                    currentSession = it
                    currentOnLost = onLost
                }
            }
        }
        val model = testConsoleModel(robotRuntime = runtime)
        val tempDir = Files.createTempDirectory("hanppie-bg-recover-")
        val storage = WorkbenchStorage(
            settings = MemorySettingsStore(),
            scripts = MemoryScriptRepository(),
            skills = CompletableDeferred(cn.elonzh.hanppie.agent.skills.SkillLibrary(emptyList()) { _, _ -> "" }),
            agentRuntime = cn.elonzh.hanppie.agent.runtime.openAgentRuntimeStorage(tempDir.resolve("runtime.db"), tempDir.resolve("events")),
            scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Default),
        )
        val vm = WorkbenchViewModel(model, storage, "en")
        try {
            model.discover()
            withTimeout(5_000) { while (!model.state.value.connected || model.state.value.busy) delay(10) }
            assertEquals(1, openCount.get())

            // 1. Link times out while in background -> recovers once on foreground return.
            vm.enterBackground()
            currentOnLost!!.invoke(currentSession!!, "连接超时，已断开")
            withTimeout(5_000) { while (model.state.value.connected) delay(10) }
            vm.enterForeground()
            withTimeout(5_000) { while (!model.state.value.connected || model.state.value.busy) delay(10) }
            assertEquals(2, openCount.get())

            // 2. Link timeout arrives milliseconds after foreground thaw -> recovers once without stranding UI.
            vm.enterBackground()
            vm.enterForeground()
            delay(50)
            currentOnLost.invoke(currentSession, "连接超时，已断开")
            withTimeout(5_000) { while (openCount.get() < 3 || !model.state.value.connected || model.state.value.busy) delay(10) }
            assertEquals(3, openCount.get())

            // 3. Explicit disconnect before backgrounding never auto-reconnects on foreground return.
            model.disconnect()
            withTimeout(5_000) { while (model.state.value.connected || model.state.value.busy) delay(10) }
            vm.enterBackground()
            vm.enterForeground()
            delay(200)
            assertFalse(model.state.value.connected)
            assertEquals(3, openCount.get())
        } finally {
            vm.shutdown()
            tempDir.toFile().deleteRecursively()
        }
    }
}
