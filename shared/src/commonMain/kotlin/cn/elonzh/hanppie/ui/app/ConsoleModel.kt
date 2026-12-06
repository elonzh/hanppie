@file:OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)

package cn.elonzh.hanppie.ui.app

import cn.elonzh.hanppie.robot.network.RobotWifiService
import cn.elonzh.hanppie.robot.network.RobotWifiProfile
import cn.elonzh.hanppie.ui.robot.network.RobotWifiController
import cn.elonzh.hanppie.ui.robot.network.WifiVerification
import cn.elonzh.hanppie.robot.network.WifiRadioTarget

import ai.koog.agents.core.tools.ToolRegistry
import cn.elonzh.hanppie.agent.provider.ModelConfigurationTester
import cn.elonzh.hanppie.agent.runtime.SessionHistory
import cn.elonzh.hanppie.agent.skills.SkillLibrary
import cn.elonzh.hanppie.agent.tools.DeleteLabScriptTool
import cn.elonzh.hanppie.agent.tools.ExecuteLabPythonTool
import cn.elonzh.hanppie.agent.tools.ListLabScriptsTool
import cn.elonzh.hanppie.agent.tools.ReadLabScriptTool
import cn.elonzh.hanppie.agent.tools.ReadSkillTool
import cn.elonzh.hanppie.agent.tools.RobotStatusTool
import cn.elonzh.hanppie.agent.tools.SaveLabScriptTool
import cn.elonzh.hanppie.agent.tools.StopLabTool
import cn.elonzh.hanppie.resources.script_stopped
import cn.elonzh.hanppie.resources.robot_power_task_active
import cn.elonzh.hanppie.resources.challenge_not_ready
import cn.elonzh.hanppie.resources.tracking_rejected
import cn.elonzh.hanppie.resources.vision_rejected
import cn.elonzh.hanppie.resources.arm_task_active
import cn.elonzh.hanppie.resources.arm_target_changed
import cn.elonzh.hanppie.resources.extensions_task_active
import cn.elonzh.hanppie.resources.extensions_target_changed
import cn.elonzh.hanppie.resources.robot_power_target_changed
import cn.elonzh.hanppie.resources.calibration_finish_first
import cn.elonzh.hanppie.resources.firmware_finish_first
import cn.elonzh.hanppie.resources.firmware_task_active
import cn.elonzh.hanppie.resources.firmware_target_changed
import cn.elonzh.hanppie.resources.calibration_task_active
import cn.elonzh.hanppie.resources.calibration_target_changed
import cn.elonzh.hanppie.resources.addressing_finish_first
import cn.elonzh.hanppie.resources.addressing_task_active
import cn.elonzh.hanppie.resources.addressing_target_changed
import cn.elonzh.hanppie.resources.Res
import cn.elonzh.hanppie.resources.specify_a_robot_ipv4_address
import cn.elonzh.hanppie.resources.appid_must_contain_8_hex_characters
import cn.elonzh.hanppie.resources.sdr_verification_failed
import cn.elonzh.hanppie.resources.wifi_verification_failed
import cn.elonzh.hanppie.resources.wifi_target_changed
import cn.elonzh.hanppie.resources.wifi_task_active
import cn.elonzh.hanppie.resources.another_operation_is_in_progress
import cn.elonzh.hanppie.resources.automatic_connection_succeeded_value
import cn.elonzh.hanppie.resources.automatically_finding_robot
import cn.elonzh.hanppie.resources.cancel_the_current_chat_before_changing_connections_or_using
import cn.elonzh.hanppie.resources.completed_marker_received_but_cleanup_failed
import cn.elonzh.hanppie.resources.connected_to_value
import cn.elonzh.hanppie.resources.connecting_to_value
import cn.elonzh.hanppie.resources.connection_cancelled
import cn.elonzh.hanppie.resources.connection_closed_robot_state_unknown
import cn.elonzh.hanppie.resources.connection_closed_scripts_on_the_robot_may_still_be
import cn.elonzh.hanppie.resources.connection_failed
import cn.elonzh.hanppie.resources.connection_lost_robot_execution_state_unknown
import cn.elonzh.hanppie.resources.no_script_running
import cn.elonzh.hanppie.resources.connection_preferences_load_failed_value
import cn.elonzh.hanppie.resources.connection_preferences_save_failed_value
import cn.elonzh.hanppie.resources.disconnect_the_current_session_first
import cn.elonzh.hanppie.resources.disconnected
import cn.elonzh.hanppie.resources.error_value
import cn.elonzh.hanppie.resources.finishing_completed_script
import cn.elonzh.hanppie.resources.found_value_robots_connected_robots_may_not_broadcast_enter
import cn.elonzh.hanppie.resources.gel_fire_command_sent_seq_value_physical_firing_unconfirmed
import cn.elonzh.hanppie.resources.heading_like_uncalibrated
import cn.elonzh.hanppie.resources.leaving_remote_control_value
import cn.elonzh.hanppie.resources.led_request_failed_value
import cn.elonzh.hanppie.resources.listening_for_robots_on_the_local_network
import cn.elonzh.hanppie.resources.media_request_failed_value
import cn.elonzh.hanppie.resources.media_request_queue_is_full
import cn.elonzh.hanppie.resources.media_stop_queue_is_full
import cn.elonzh.hanppie.resources.connection_interrupted_during_initialization
import cn.elonzh.hanppie.resources.no_robot_data_for_5_seconds_connection_lost
import cn.elonzh.hanppie.resources.no_robot_found_automatic_connection_failed
import cn.elonzh.hanppie.resources.robot_did_not_acknowledge_the_app_session_check_the
import cn.elonzh.hanppie.resources.router_pairing_timed_out
import cn.elonzh.hanppie.resources.push_to_talk_sent_packets_value
import cn.elonzh.hanppie.resources.remote_stopped_connection_unresponsive
import cn.elonzh.hanppie.resources.request_queue_is_closed
import cn.elonzh.hanppie.resources.robot_disconnected_or_app_not_in_foreground
import cn.elonzh.hanppie.resources.robot_is_not_connected
import cn.elonzh.hanppie.resources.router_pairing_completed
import cn.elonzh.hanppie.resources.script_completed
import cn.elonzh.hanppie.resources.script_failed
import cn.elonzh.hanppie.resources.script_running
import cn.elonzh.hanppie.resources.script_start_confirmation_timed_out
import cn.elonzh.hanppie.resources.script_start_state_unknown
import cn.elonzh.hanppie.resources.script_stop_state_unknown
import cn.elonzh.hanppie.resources.script_trace_completed
import cn.elonzh.hanppie.resources.script_trace_failed
import cn.elonzh.hanppie.resources.script_trace_start_sent
import cn.elonzh.hanppie.resources.script_trace_start_timeout
import cn.elonzh.hanppie.resources.script_trace_started
import cn.elonzh.hanppie.resources.script_trace_uploaded
import cn.elonzh.hanppie.resources.script_trace_uploading
import cn.elonzh.hanppie.resources.session_ended_robot_state_unknown
import cn.elonzh.hanppie.resources.stop_command_sent_robot_stop_is_unconfirmed
import cn.elonzh.hanppie.resources.stop_the_lab_script_first
import cn.elonzh.hanppie.resources.stop_the_script_with_unknown_state_first
import cn.elonzh.hanppie.resources.stopping_script
import cn.elonzh.hanppie.resources.upload_failed
import cn.elonzh.hanppie.resources.uploading
import cn.elonzh.hanppie.resources.waiting_for_robot_to_scan_qr
import cn.elonzh.hanppie.resources.waiting_for_script_start
import cn.elonzh.hanppie.resources.display_task_active
import cn.elonzh.hanppie.resources.display_target_changed
import cn.elonzh.hanppie.resources.motion_task_active
import cn.elonzh.hanppie.resources.motion_target_changed
import cn.elonzh.hanppie.robot.lab.LabAudioClip
import cn.elonzh.hanppie.robot.lab.ui.LabUiState
import cn.elonzh.hanppie.robot.lab.ui.LabUiValue
import cn.elonzh.hanppie.robot.lab.ui.LabWidgetKey
import cn.elonzh.hanppie.robot.lab.ScriptRunPhase
import cn.elonzh.hanppie.robot.media.VideoResolution
import cn.elonzh.hanppie.robot.product.RobotProduct
import cn.elonzh.hanppie.robot.product.RobotProductProtocol
import cn.elonzh.hanppie.robot.protocol.DiscoveredRobot
import cn.elonzh.hanppie.robot.protocol.DussFrame
import cn.elonzh.hanppie.robot.protocol.Protocol
import cn.elonzh.hanppie.robot.protocol.hex
import cn.elonzh.hanppie.robot.session.RobotLabSession
import cn.elonzh.hanppie.robot.session.RobotRuntime
import cn.elonzh.hanppie.robot.session.RobotSession
import cn.elonzh.hanppie.robot.tracking.TrackingState
import cn.elonzh.hanppie.robot.session.RobotTarget
import cn.elonzh.hanppie.robot.session.RobotTargetValidationException
import cn.elonzh.hanppie.robot.telemetry.Telemetry
import cn.elonzh.hanppie.ui.chat.ChatAgent
import cn.elonzh.hanppie.ui.i18n.DateTimeStyle
import cn.elonzh.hanppie.ui.i18n.UiText
import cn.elonzh.hanppie.ui.i18n.formatLocalDateTime
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.i18n.uiText
import cn.elonzh.hanppie.ui.robot.audio.LabAudioImporter
import cn.elonzh.hanppie.ui.robot.audio.LabAudioPlayer
import cn.elonzh.hanppie.ui.robot.audio.NoLabAudioImporter
import cn.elonzh.hanppie.ui.robot.audio.NoLabAudioPlayer
import cn.elonzh.hanppie.ui.robot.files.RobotFilesController
import cn.elonzh.hanppie.ui.robot.maintenance.RobotFirmwareController
import cn.elonzh.hanppie.ui.robot.remote.DriveSpeed
import cn.elonzh.hanppie.ui.robot.remote.NoSpeakerInput
import cn.elonzh.hanppie.ui.robot.remote.SpeakerInput
import cn.elonzh.hanppie.ui.scripts.ScriptAudioLibrary
import cn.elonzh.hanppie.ui.scripts.ScriptLibrary
import cn.elonzh.hanppie.ui.scripts.ScriptRepository
import cn.elonzh.hanppie.ui.settings.ConnectionMode
import cn.elonzh.hanppie.ui.settings.ConnectionPreferences
import cn.elonzh.hanppie.ui.settings.ModelSettings
import cn.elonzh.hanppie.ui.settings.RememberedRobot
import cn.elonzh.hanppie.ui.settings.RobotLedColor
import cn.elonzh.hanppie.ui.settings.SettingsController
import cn.elonzh.hanppie.ui.settings.SettingsStore
import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import io.github.vinceglb.filekit.filesDir
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicLong
import kotlin.concurrent.atomics.AtomicReference
import kotlin.time.Clock

private val consoleLogger = KotlinLogging.logger {}
private class ConsoleOperationFailure(val feedback: UiText) : IllegalStateException(feedback.resolve())

internal class ConsoleModel(
    private val speakerInput: SpeakerInput = NoSpeakerInput(),
    private val robotRuntime: RobotRuntime,
    private val settingsStore: SettingsStore,
    private val scriptRepository: ScriptRepository,
    private val audioImporter: LabAudioImporter = NoLabAudioImporter(),
    private val audioPlayer: LabAudioPlayer = NoLabAudioPlayer(),
    sessionHistory: SessionHistory,
    skills: suspend () -> SkillLibrary,
    createAgentHttpClient: () -> HttpClient,
    private val runtimeDefaults: () -> ModelSettings = ::ModelSettings,
    private val applyModelOverrides: (ModelSettings) -> ModelSettings = { it },
    private val prepareNetwork: () -> Unit = {},
    private val clock: Clock = Clock.System,
    private val autoConnectOnStart: Boolean = true,
    private val scriptStartConfirmationTimeoutMillis: Long = 10_000,
    private val capturedMedia: () -> List<cn.elonzh.hanppie.ui.robot.album.LocalRobotMedia> = { cn.elonzh.hanppie.ui.robot.album.additionalCapturedMedia() },
    private val albumDirectory: () -> io.github.vinceglb.filekit.PlatformFile = {
        io.github.vinceglb.filekit.PlatformFile(io.github.vinceglb.filekit.FileKit.filesDir, "robot-media")
    },
) : ConsoleController {
    override val isForeground: Boolean get() = acceptingWork.load()
    override val state = MutableStateFlow(ConsoleState())
    private val settings = SettingsController(
        store = settingsStore,
        runtimeDefaults = runtimeDefaults,
        applyEnvironmentOverrides = applyModelOverrides,
    )
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connectionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    override val modelSettings = settings.model
    private val modelTester = ModelConfigurationTester(scope = scope,
        createHttpClient = createAgentHttpClient, clock = clock)
    override val modelCatalogState = modelTester.catalogState
    override val modelTestState = modelTester.state
    override val mediaSettings = settings.media
    override val displaySettings get() = settings.display
    override val controlSettings = settings.control
    override val connectionPreferences = MutableStateFlow(ConnectionPreferences.fresh())
    override val settingsBusy = settings.busy
    override val settingsMessage = settings.message
    private val connectionPreferencesScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    override val scriptLibrary = ScriptLibrary(scriptRepository)
    override val scriptAudio = ScriptAudioLibrary(scriptRepository, audioImporter, audioPlayer)
    override val robotFiles: RobotFilesController = RobotFilesController(connectionScope, blockedReason = {
        if (robotFirmware.state.value.blocksControl || session.load()?.firmware?.state?.value?.blocksControl == true)
            uiText(Res.string.firmware_finish_first) else null
    }) { acceptingWork.load() && state.value.connected }
    override val robotAudio = cn.elonzh.hanppie.ui.robot.audio.RobotAudioController(connectionScope)
    override val cameraZoom = cn.elonzh.hanppie.ui.robot.remote.CameraZoomController(connectionScope)
    override val robotCamera = cn.elonzh.hanppie.ui.robot.camera.RobotCameraController(connectionScope)
    override val robotAlbum = cn.elonzh.hanppie.ui.robot.album.RobotAlbumController(scope, albumDirectory, capturedMedia)
    override val robotPower = cn.elonzh.hanppie.ui.robot.device.RobotPowerController(connectionScope, ::changePower,
        { source -> if (session.load()?.power === source) closeConnectionSyncOrLaunch(preserveNetworkRecovery = false) })
    override val robotInformation = cn.elonzh.hanppie.ui.robot.device.RobotInformationController(connectionScope)
    override val robotHealth = cn.elonzh.hanppie.ui.robot.device.RobotHealthController(connectionScope)
    override val robotArm: cn.elonzh.hanppie.ui.robot.arm.RobotArmController = cn.elonzh.hanppie.ui.robot.arm.RobotArmController(connectionScope,
        ::changeArm, ::canObserveArm, { source -> canObserveArm(source) && remoteEnabled.value && !state.value.busy &&
            !tracking.value.blocksManualControl && !vision.value.ownsPipeline && videoFrames.isFresh(state.value.connectedAddress, currentConnectionRevision) })
    override val robotExtensions = cn.elonzh.hanppie.ui.robot.extensions.RobotExtensionController(connectionScope, ::changeExtensions, ::canObserveExtensions)
    override val robotDisplay = cn.elonzh.hanppie.ui.robot.display.RobotDisplayController(connectionScope) { source, action ->
        check(robotWifi.state.value.recovery == null && robotSdr.state.value.recovery == null) { tr(Res.string.display_task_active) }
        changeDevice({ it.display === source }, Res.string.display_task_active, Res.string.display_target_changed, action)
    }
    override val robotMotion = cn.elonzh.hanppie.ui.robot.remote.RobotMotionController(connectionScope) { source, action ->
        check(robotWifi.state.value.recovery == null && robotSdr.state.value.recovery == null) { tr(Res.string.motion_task_active) }
        changeDevice({ it.motion === source }, Res.string.motion_task_active, Res.string.motion_target_changed, action)
    }
    override val robotFirmware: RobotFirmwareController = RobotFirmwareController(connectionScope, ::changeFirmware,
        { source -> if (session.load()?.firmware === source) {
            haltRemote()
            robotArm.refreshVisibility(); robotExtensions.refreshVisibility()
            if (robotFiles.state.value.busy) robotFiles.clear()
        } })
    override val robotCalibration = cn.elonzh.hanppie.ui.robot.maintenance.RobotCalibrationController(connectionScope, ::changeCalibration,
        { source -> isForeground && session.load()?.calibration === source && !state.value.busy && !chat.state.value.running })
    override val robotAddressing = cn.elonzh.hanppie.ui.robot.maintenance.RobotAddressingController(connectionScope, ::changeAddressing,
        { source -> isForeground && session.load()?.addressing === source && !state.value.busy && !chat.state.value.running })
    override val robotWifi = RobotWifiController(connectionScope,
        ::changeWifi, ::retireWifiSession, ::reconnectWifi)
    override val robotSdr = cn.elonzh.hanppie.ui.robot.network.RobotSdrController(connectionScope,
        { source, action ->
            check(robotWifi.state.value.recovery == null) { tr(Res.string.wifi_task_active) }
            changeNetwork({ it.sdr === source }, action)
        },
        { source -> if (session.load()?.sdr === source) closeConnectionSyncOrLaunch(preserveNetworkRecovery = true) },
        ::reconnectSdr)
    init {
        scope.launch(start = CoroutineStart.UNDISPATCHED) { scriptLibrary.load() }
        scope.launch {
            robotCamera.state.map { it.storage?.let { card -> !card.inserted || card.formatting || card.hasError } == true }
                .distinctUntilChanged().filter { it }.collect { robotAlbum.invalidateStorage() }
        }
    }
    private var lastSyncedSpeakerVolume: Int? = null
    override fun saveSettings(silent: Boolean) {
        settings.save(showToast = !silent)
        val volume = mediaSettings.value.speakerVolume
        if (!silent || lastSyncedSpeakerVolume != volume) {
            lastSyncedSpeakerVolume = volume
            robotAudio.invalidate()
            val current = session.load()
            if (current != null && current.connected) {
                scope.launch {
                    runCatching { current.setSpeakerVolume(volume) }
                }
            }
        }
    }
    override fun loadModelCatalog() = modelTester.loadCatalog(modelSettings.value)
    override fun testModelSettings() = modelTester.test(modelSettings.value)
    override fun restoreDefaultSettings() {
        settings.restoreDefaults()
        robotAudio.invalidate()
        val current = session.load()
        if (current != null && current.connected) {
            scope.launch {
                runCatching { current.setSpeakerVolume(mediaSettings.value.speakerVolume) }
            }
        }
    }
    private data class MediaRequest(
        val session: RobotSession,
        val start: Boolean,
        val audio: Boolean,
        val resolution: VideoResolution = VideoResolution.R720P,
    )
    private data class LedRequest(val session: RobotSession, val color: RobotLedColor?)
    private val mediaRequests = kotlinx.coroutines.channels.Channel<MediaRequest>(16)
    private val ledRequests = kotlinx.coroutines.channels.Channel<LedRequest>(kotlinx.coroutines.channels.Channel.CONFLATED)
    private val mediaScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    init {
        mediaScope.launch {
            for (request in mediaRequests) if (request.session === session.load() && request.session.connected &&
                (!request.start || robotPower.state.value.phase != cn.elonzh.hanppie.ui.robot.device.PowerPhase.ACTION && !robotAddressing.state.value.blocksControl && !robotCalibration.state.value.blocksControl && !robotFirmware.state.value.blocksControl)) {
                runCatching { request.session.media(request.start, request.audio, request.resolution) }
                    .onFailure { log(tr(Res.string.media_request_failed_value,it.message)) }
            }
        }
        mediaScope.launch {
            for (request in ledRequests) if (request.session === session.load() && request.session.connected) {
                runCatching {
                    val color = request.color
                    request.session.setLed(color?.red ?: 0, color?.green ?: 0, color?.blue ?: 0, color != null)
                }.onFailure { log(tr(Res.string.led_request_failed_value, it.message)) }
            }
        }
    }
    private data class RobotIdentity(
        val mac: String,
        val ip: String,
        val appId: String,
        val verifiedMac: Boolean = false,
    ) {
        fun matches(other: RobotIdentity): Boolean = when {
            mac.isNotBlank() && other.mac.isNotBlank() -> mac.equals(other.mac, ignoreCase = true)
            else -> ip == other.ip && appId.equals(other.appId, ignoreCase = true)
        }
        fun canonicalKey(): String = if (mac.isNotBlank()) "mac:${mac.uppercase()}" else "addr:$ip|${appId.lowercase()}"
    }
    private sealed interface SessionSlot {
        data object Empty : SessionSlot
        data class Connecting(
            val revision: Long,
            val identity: RobotIdentity,
            val session: RobotSession,
            val lost: AtomicBoolean = AtomicBoolean(false),
        ) : SessionSlot
        data class Active(
            val revision: Long,
            val identity: RobotIdentity,
            val session: RobotSession,
            val lost: AtomicBoolean = AtomicBoolean(false),
        ) : SessionSlot
    }
    private data class PendingScriptRun(
        val identity: RobotIdentity,
        val runId: String?,
        val sign: String?,
        val title: String?,
        val message: UiText,
        val messages: List<String>,
        val startedAtEpochMillis: Long?,
    )
    private class OperationToken
    private data class OperationSlot(val owner: OperationToken? = null, val connecting: Boolean = false)
    private val session = AtomicReference<RobotSession?>(null)
    private val sessionSlot = AtomicReference<SessionSlot>(SessionSlot.Empty)
    private val sessionLifecycleMutex = Mutex()
    private val pendingScriptRuns = AtomicReference<List<PendingScriptRun>>(emptyList())
    private val activeScriptSign = AtomicReference<String?>(null)
    private val activeScriptLaunchJob = AtomicReference<Job?>(null)
    private val operationSlot = AtomicReference(OperationSlot())
    private val stoppingScript = AtomicBoolean(false)
    private val lab = AtomicReference<RobotLabSession?>(null)
    private val connectionRevision = AtomicLong(0L)
    override val currentConnectionRevision: Long get() = connectionRevision.load()
    override val currentRobotIdentityKey: String? get() = currentRobotIdentity()?.canonicalKey() ?: state.value.connectedAddress
    override val currentVerifiedRobotMac: String? get() = currentRobotIdentity()?.takeIf { it.verifiedMac && it.mac.isNotBlank() }?.let { "mac:${it.mac.uppercase()}" }
    private val connectionPreferencesMutex = Mutex()
    private val connectionPreferencesLoaded = AtomicBoolean(false)
    override val foregroundState = MutableStateFlow(true)
    override val windowActive = MutableStateFlow(true)
    private val remoteRevision = AtomicLong(0L)
    override val remoteInputRevision: Long get() = remoteRevision.load()
    override val tracking = MutableStateFlow(TrackingState())
    private var trackingObserver: Job? = null
    override val vision = MutableStateFlow(cn.elonzh.hanppie.robot.vision.VisionState())
    private var visionObserver: Job? = null
    override val challenge = MutableStateFlow(cn.elonzh.hanppie.robot.challenge.ChallengeState())
    override val gunCooling = MutableStateFlow(cn.elonzh.hanppie.robot.remote.GunCoolingState())
    private var gunCoolingObserver: Job? = null
    override fun coolGun() {
        val current = session.load() ?: return
        if (!remoteEnabled.value || !isForeground || !windowActive.value || state.value.busy || chat.state.value.running ||
            !videoFrames.isFresh(state.value.connectedAddress, currentConnectionRevision)) return
        stopFiring()
        runCatching { current.coolGun() }.onFailure { log(it.message?.takeIf(String::isNotBlank) ?: it::class.simpleName.orEmpty()) }
    }
    private var challengeObserver: Job? = null
    override fun startChallenge(configuration: cn.elonzh.hanppie.robot.challenge.ChallengeConfiguration): UiText? {
        val current = session.load() ?: return uiText(cn.elonzh.hanppie.resources.Res.string.robot_is_not_connected)
        val round = current.challenge.value
        if (round.ownsRound && !(round.phase == cn.elonzh.hanppie.robot.challenge.ChallengePhase.RESULT && round.stopConfirmed))
            return uiText(Res.string.challenge_not_ready)
        if (!remoteEnabled.value || !isForeground || !windowActive.value || !acceptingWork.load() || state.value.busy || chat.state.value.running ||
            tracking.value.blocksManualControl || !videoFrames.isFresh(state.value.connectedAddress, currentConnectionRevision)) return uiText(cn.elonzh.hanppie.resources.Res.string.challenge_not_ready)
        clearRemoteInputs()
        return runCatching { current.startChallenge(configuration) }.fold(onSuccess = { null },
            onFailure = { error -> log(error.message?.takeIf(String::isNotBlank) ?: error::class.simpleName.orEmpty()); uiText(Res.string.challenge_not_ready) })
    }
    override fun stopChallenge() { stopFiring(); runCatching { session.load()?.stopChallenge() } }
    override fun dismissChallenge() { runCatching { session.load()?.dismissChallenge() } }
    override val labUi = MutableStateFlow(LabUiState())
    private var labUiObserver: Job? = null
    private var labUiVisibleRun: String? = null
    override fun setLabUiVisible(runId: String, visible: Boolean) {
        if (visible && labUi.value.runId != runId) return
        if (visible) labUiVisibleRun = runId else if (labUiVisibleRun == runId) labUiVisibleRun = null
        session.load()?.labUi?.setVisible(runId, visible && isForeground && windowActive.value &&
            state.value.scriptRunPhase == ScriptRunPhase.RUNNING && !state.value.busy && !chat.state.value.running)
    }
    override fun labUiInteract(runId: String, key: LabWidgetKey, token: Long, event: Int, value: LabUiValue?, final: Boolean) {
        if (labUi.value.runId != runId || !isForeground || !windowActive.value || state.value.busy || chat.state.value.running || state.value.scriptRunPhase != ScriptRunPhase.RUNNING) return
        runCatching { session.load()?.labUi?.interact(runId, key, token, event, value, final) }
            .onFailure { log(it.message.orEmpty()) }
    }
    override fun startVision(mode: cn.elonzh.hanppie.robot.vision.VisionMode, color: cn.elonzh.hanppie.robot.vision.VisionColor?): UiText? {
        val unavailable = uiText(cn.elonzh.hanppie.resources.Res.string.challenge_not_ready)
        val current = session.load() ?: return unavailable
        if (!remoteEnabled.value || !isForeground || !windowActive.value || !acceptingWork.load() || state.value.busy || chat.state.value.running ||
            tracking.value.blocksManualControl || !videoFrames.isFresh(state.value.connectedAddress, currentConnectionRevision)) return unavailable
        gimbalCentering.cancel(); stopFiring()
        return runCatching { current.startVision(mode, color) }.exceptionOrNull()?.let { error ->
            log(error.message?.takeIf(String::isNotBlank) ?: error::class.simpleName.orEmpty())
            uiText(cn.elonzh.hanppie.resources.Res.string.vision_rejected)
        }
    }
    override fun stopVision() { runCatching { session.load()?.stopVision() } }
    private fun trackingAction(action: (RobotSession) -> Unit): UiText? {
        val unavailable = uiText(cn.elonzh.hanppie.resources.Res.string.challenge_not_ready)
        val current = session.load() ?: return unavailable
        if (!remoteEnabled.value || !isForeground || !windowActive.value || state.value.busy || chat.state.value.running) return unavailable
        gimbalCentering.cancel(); stopFiring()
        return runCatching { action(current) }.exceptionOrNull()?.let { error ->
            runCatching { current.stopTracking() }
            log(error.message?.takeIf(String::isNotBlank) ?: error::class.simpleName.orEmpty())
            uiText(cn.elonzh.hanppie.resources.Res.string.tracking_rejected)
        }
    }
    override fun startObjectTracking(): UiText? =
        if (videoFrames.isFresh(state.value.connectedAddress, currentConnectionRevision)) trackingAction { it.startTracking() }
        else uiText(cn.elonzh.hanppie.resources.Res.string.challenge_not_ready)
    override fun selectTrackingTarget(x: Float, y: Float) { trackingAction { it.selectTrackingTarget(x, y) } }
    override fun confirmObjectTracking() {
        if (videoFrames.isFresh(state.value.connectedAddress, currentConnectionRevision)) trackingAction { it.confirmTracking() }
    }
    override fun stopObjectTracking() { runCatching { session.load()?.stopTracking() } }
    override val remoteEnabled = MutableStateFlow(false)
    override val remoteInput = MutableStateFlow(List(5) { 0.0 })
    override val cameraYaw = MutableStateFlow<Double?>(null)
    override val gelSelected = MutableStateFlow(false)
    private val firingInternal = AtomicBoolean(false)
    override val firing = MutableStateFlow(false)
    private val _fireEvents = MutableSharedFlow<AmmoType>(extraBufferCapacity = 16)
    override val fireEvents: SharedFlow<AmmoType> = _fireEvents.asSharedFlow()
    private var firingJob: Job? = null
    private val gelFireMutex = Mutex()
    override val driveGear = MutableStateFlow(3)
    override val pushToTalk = cn.elonzh.hanppie.ui.robot.remote.PushToTalkController(scope, speakerInput,
        onSent = { packets -> log(tr(Res.string.push_to_talk_sent_packets_value, packets)) },
        onError = { error -> log(error.message ?: error::class.simpleName.orEmpty()) })
    override fun shiftGear(delta: Int) { driveGear.update { (it + delta).coerceIn(1, DriveSpeed.gearCount) } }
    override fun selectGear(gear: Int) { driveGear.value = gear.coerceIn(1, DriveSpeed.gearCount) }
    override fun switchAmmo() { if (!challenge.value.ownsRound) gelSelected.value = !gelSelected.value }
    private val selectedGel: Boolean get() = challenge.value.firing?.let { it == cn.elonzh.hanppie.robot.challenge.ChallengeFiring.GEL } ?: gelSelected.value
    override fun fireSelected() { if (selectedGel) fireGel() else fire() }
    private val videoConsumer = AtomicReference<((ByteArray) -> Unit)?>(null)
    private val videoDiscontinuityConsumer = AtomicReference<(() -> Unit)?>(null)
    private val audioConsumer = AtomicReference<((ByteArray) -> Unit)?>(null)
    override val videoFrames = cn.elonzh.hanppie.ui.robot.remote.VideoFrameCache()
    override var videoSink: ((ByteArray) -> Unit)?
        get() = videoConsumer.load()
        set(value) = videoConsumer.store(value)
    override var videoDiscontinuitySink: (() -> Unit)?
        get() = videoDiscontinuityConsumer.load()
        set(value) = videoDiscontinuityConsumer.store(value)
    override var audioSink: ((ByteArray) -> Unit)?
        get() = audioConsumer.load()
        set(value) = audioConsumer.store(value)
    override fun enableRemote() {
        val target = session.load()
        val revision = remoteRevision.load()
        work {
            if (revision != remoteRevision.load() || !isForeground || session.load() !== target) return@work
            check(!robotFirmware.state.value.blocksControl) { tr(Res.string.firmware_finish_first) }
            check(!robotCalibration.state.value.blocksControl) { tr(Res.string.calibration_finish_first) }
            check(!robotAddressing.state.value.blocksControl) { tr(Res.string.addressing_finish_first) }
            check(!state.value.scriptRunPhase.mayBeExecuting) { tr(Res.string.stop_the_lab_script_first) }
            checkNotNull(target).enterRemote()
            if (revision != remoteRevision.load() || !isForeground || session.load() !== target) {
                target.halt()
            } else {
                lab.load()?.invalidateMode()
                remoteEnabled.value = true
                if (revision != remoteRevision.load() || !isForeground || session.load() !== target) {
                    remoteEnabled.value = false
                    target.halt()
                }
            }
        }
    }
    private val gimbalCentering = cn.elonzh.hanppie.ui.robot.remote.GimbalCentering()
    override fun recenterGimbal() {
        if (remoteEnabled.value && isForeground && windowActive.value && acceptingWork.load() && !chat.state.value.running && !state.value.busy && !tracking.value.blocksManualControl &&
            !challenge.value.blocksControl && !(vision.value.ownsPipeline && vision.value.mode == cn.elonzh.hanppie.robot.vision.VisionMode.ROBOT_AIM)) {
            gimbalCentering.start(clock.now().toEpochMilliseconds())
        }
    }
    override fun clearRemoteInputs() {
        robotArm.stopControl()
        session.load()?.arm?.stopIdentification()
        robotAddressing.holdWheel(null)
        gimbalCentering.cancel()
        remoteRevision.addAndFetch(1)
        stopFiring()
        cancelPushToTalk()
        runCatching { session.load()?.halt() }
        remoteInput.value = List(5) { 0.0 }
        cameraYaw.value = null
    }
    override fun haltRemote() {
        cameraZoom.cancelTransition()
        clearRemoteInputs()
        remoteEnabled.value = false
    }
    override fun leaveRemote() {
        haltRemote()
        val current = session.load()
        connectionScope.launch { runCatching { current?.exitRemote() }.onFailure { log(tr(Res.string.leaving_remote_control_value,it.message)) } }
    }
    override fun drive(x: Double, y: Double, z: Double, pitch: Double, yaw: Double) {
        if (remoteEnabled.value && acceptingWork.load() && windowActive.value && !chat.state.value.running && !state.value.busy) {
            val current = state.value
            val centered = gimbalCentering.velocity(clock.now().toEpochMilliseconds(), current.gimbal,
                current.gimbalReceivedAtMillis, listOf(x, y, z, pitch, yaw).any { it != 0.0 })
            val effectivePitch = centered?.first ?: pitch
            val effectiveYaw = centered?.second ?: yaw
            remoteInput.value = listOf(x,y,z,effectivePitch,effectiveYaw)
            cameraYaw.value = session.load()?.cameraYaw
            runCatching { session.load()?.drive(x, y, z, effectivePitch, effectiveYaw, cameraRelative = true) }.onFailure {
                haltRemote()
                val message = uiText(Res.string.remote_stopped_connection_unresponsive)
                log(message.resolve())
                state.update { current -> current.copy(error = message) }
            }
        }
    }
    override fun startFiring() {
        if (gunCooling.value.ownsCooling) return
        if (!remoteEnabled.value || !acceptingWork.load() || !windowActive.value || chat.state.value.running || state.value.busy ||
            tracking.value.blocksManualControl || vision.value.blocksManualControl || challenge.value.blocksControl ||
            !videoFrames.isFresh(state.value.connectedAddress, currentConnectionRevision)) return
        firingInternal.store(true)
        firing.value = true
        if (firingJob?.isActive == true) return
        val expectedInputRevision = remoteRevision.load()
        val expectedConnectionRevision = currentConnectionRevision
        firingJob = connectionScope.launch {
            var firstShot = true
            try {
                while ((firstShot || firingInternal.load()) &&
                    remoteRevision.load() == expectedInputRevision &&
                    currentConnectionRevision == expectedConnectionRevision &&
                    remoteEnabled.value && acceptingWork.load() && windowActive.value &&
                    !chat.state.value.running && !state.value.busy && !gunCooling.value.ownsCooling &&
                    !tracking.value.blocksManualControl && !vision.value.blocksManualControl && !challenge.value.blocksControl &&
                    videoFrames.isFresh(state.value.connectedAddress, expectedConnectionRevision)
                ) {
                    val initialShot = firstShot
                    firstShot = false
                    val s = session.load() ?: break
                    if (selectedGel) {
                        val seq = gelFireMutex.withLock {
                            if ((!initialShot && !firingInternal.load()) ||
                                remoteRevision.load() != expectedInputRevision ||
                                currentConnectionRevision != expectedConnectionRevision ||
                                !remoteEnabled.value || !acceptingWork.load() || !windowActive.value ||
                                chat.state.value.running || state.value.busy || gunCooling.value.ownsCooling ||
                                tracking.value.blocksManualControl || vision.value.blocksManualControl || challenge.value.blocksControl ||
                                !videoFrames.isFresh(state.value.connectedAddress, expectedConnectionRevision)
                            ) return@withLock null
                            runCatching { s.fireGelOnce { _fireEvents.tryEmit(AmmoType.GEL) } }.getOrNull()
                        }
                        if (seq != null) {
                            log(tr(Res.string.gel_fire_command_sent_seq_value_physical_firing_unconfirmed, seq))
                        } else {
                            break
                        }
                    } else {
                        val ok = runCatching { s.fireInfrared() }.isSuccess
                        if (ok) {
                            _fireEvents.tryEmit(AmmoType.INFRARED)
                        } else {
                            break
                        }
                        if (!firingInternal.load()) break
                        withTimeoutOrNull(200) { firing.first { !it } }
                    }
                }
            } finally {
                firingInternal.store(false)
                firing.value = false
            }
        }
    }
    override fun stopFiring() {
        firingInternal.store(false)
        firing.value = false
    }
    override fun fire() {
        if (gunCooling.value.ownsCooling) return
        if (remoteEnabled.value && acceptingWork.load() && windowActive.value && !chat.state.value.running && !state.value.busy &&
            !tracking.value.blocksManualControl && !vision.value.blocksManualControl && !challenge.value.blocksControl &&
            videoFrames.isFresh(state.value.connectedAddress, currentConnectionRevision)) {
            val s = session.load() ?: return
            val ok = runCatching { s.fireInfrared() }.onFailure {
                state.update { current ->
                    current.copy(error = it.message?.let { message -> uiText(Res.string.error_value, message) })
                }
            }.isSuccess
            if (ok) _fireEvents.tryEmit(AmmoType.INFRARED)
        }
    }
    override fun fireGel() {
        if (gunCooling.value.ownsCooling) return
        val expectedInputRevision = remoteRevision.load()
        val expectedConnectionRevision = currentConnectionRevision
        if (!remoteEnabled.value || !acceptingWork.load() || !windowActive.value || chat.state.value.running || state.value.busy ||
            tracking.value.blocksManualControl || vision.value.blocksManualControl || challenge.value.blocksControl ||
            !videoFrames.isFresh(state.value.connectedAddress, expectedConnectionRevision)) return
        connectionScope.launch {
            val s = session.load() ?: return@launch
            gelFireMutex.withLock {
                // Discard queued single-shot requests if inputs were cleared/revoked or video expired while waiting (R4-UI B).
                if (remoteRevision.load() != expectedInputRevision ||
                    currentConnectionRevision != expectedConnectionRevision ||
                    !remoteEnabled.value || !acceptingWork.load() || !windowActive.value ||
                    chat.state.value.running || state.value.busy || gunCooling.value.ownsCooling ||
                    tracking.value.blocksManualControl || vision.value.blocksManualControl || challenge.value.blocksControl ||
                    !videoFrames.isFresh(state.value.connectedAddress, expectedConnectionRevision)
                ) return@withLock
                runCatching {
                    val sequence = s.fireGelOnce { _fireEvents.tryEmit(AmmoType.GEL) }
                    log(tr(Res.string.gel_fire_command_sent_seq_value_physical_firing_unconfirmed, sequence))
                }.onFailure { error ->
                    val message = error.message ?: error::class.simpleName ?: "Unknown error"
                    log(tr(Res.string.error_value, message))
                    state.update { it.copy(error = uiText(Res.string.error_value, message)) }
                }
            }
        }
    }
    override fun beginPushToTalk() {
        if (acceptingWork.load() && windowActive.value && remoteEnabled.value) pushToTalk.start()
    }
    override fun endPushToTalk() {
        val current = session.load()
        pushToTalk.finish { encoded -> checkNotNull(current) { tr(Res.string.robot_is_not_connected) }.playSpeaker(encoded) }
    }
    private fun cancelPushToTalk() {
        pushToTalk.cancel()
    }
    override fun startMedia(audio: Boolean) {
        val current = session.load() ?: return
        if (robotPower.state.value.phase == cn.elonzh.hanppie.ui.robot.device.PowerPhase.ACTION || robotAddressing.state.value.blocksControl || robotCalibration.state.value.blocksControl || robotFirmware.state.value.blocksControl) return
        if (acceptingWork.load() && mediaRequests.trySend(MediaRequest(current, true, audio, mediaSettings.value.videoResolution)).isFailure) {
            log(tr(Res.string.media_request_queue_is_full))
        }
    }
    override fun stopMedia() {
        videoSink = null; videoDiscontinuitySink = null; audioSink = null
        session.load()?.let { if (mediaRequests.trySend(MediaRequest(it, false, false)).isFailure) log(tr(Res.string.media_stop_queue_is_full)) }
    }
    override fun setRemoteLed(color: RobotLedColor?) {
        val current = session.load() ?: return
        if (acceptingWork.load() && ledRequests.trySend(LedRequest(current, color)).isFailure)
            log(tr(Res.string.led_request_failed_value, tr(Res.string.request_queue_is_closed)))
    }

    private val acceptingWork = AtomicBoolean(true)
    private val agentTools = ToolRegistry {
        tool(RobotStatusTool {
            val snapshot = state.value
            RobotStatusTool.Result(
                connected = snapshot.connected,
                address = snapshot.connectedAddress,
                batteryPercent = snapshot.battery,
                signalQualityRaw = snapshot.signalQuality,
                script = RobotStatusTool.ScriptRun(
                    id = snapshot.scriptRunId,
                    title = snapshot.scriptTitle,
                    phase = snapshot.scriptRunPhase,
                    startedAtEpochMillis = snapshot.scriptStartedAtEpochMillis,
                    finishedAtEpochMillis = snapshot.scriptFinishedAtEpochMillis,
                    recentMessages = snapshot.scriptMessages.takeLast(12),
                ),
            )
        })
        tool(ReadSkillTool { name, path -> skills().read(name, path) })
        tool(ListLabScriptsTool {
            ListLabScriptsTool.Result(scriptLibrary.savedScripts().map { script ->
                ListLabScriptsTool.Script(
                    id = script.id,
                    name = script.name,
                    sourceLength = script.source.length,
                    updatedAtEpochMillis = script.updatedAtEpochMillis,
                )
            })
        })
        tool(ReadLabScriptTool { scriptId ->
            val script = scriptLibrary.read(scriptId)
                ?: return@ReadLabScriptTool ReadLabScriptTool.Result(scriptId, status = ReadLabScriptTool.Status.NOT_FOUND)
            ReadLabScriptTool.Result(
                id = script.id,
                name = script.name,
                source = script.source,
                createdAtEpochMillis = script.createdAtEpochMillis,
                updatedAtEpochMillis = script.updatedAtEpochMillis,
                status = ReadLabScriptTool.Status.FOUND,
            )
        })
        tool(SaveLabScriptTool { scriptId, name, source ->
            val script = scriptLibrary.save(scriptId, name, source)
            SaveLabScriptTool.Result(
                id = script.id,
                name = script.name,
                created = scriptId == null,
                sourceLength = script.source.length,
                updatedAtEpochMillis = script.updatedAtEpochMillis,
            )
        })
        tool(DeleteLabScriptTool({ id -> requireNotNull(scriptLibrary.read(id)) { "A saved script with ID '$id' does not exist" }.name }) { scriptId ->
            val script = scriptLibrary.delete(scriptId)
            DeleteLabScriptTool.Result(script.id, script.name, DeleteLabScriptTool.Status.DELETED)
        })
        tool(ExecuteLabPythonTool(scriptLibrary::executionSnapshot) { script -> agentOperation {
            check(!state.value.scriptRunPhase.mayBeExecuting) { tr(Res.string.stop_the_script_with_unknown_state_first) }
            haltRemote()
            session.load()?.exitRemote()
            val scriptRunId = startScript(script.source, script.name, script.audioClips)
            ExecuteLabPythonTool.Result(ExecuteLabPythonTool.Status.START_COMMAND_SENT, scriptRunId)
        } })
        tool(StopLabTool { agentOperation {
            stopScriptWithoutConfirmation()
            StopLabTool.Result(StopLabTool.Status.STOP_COMMAND_SENT)
        } })
    }
    override val chat = ChatAgent(
        toolRegistry = agentTools,
        createHttpClient = createAgentHttpClient,
        sessions = sessionHistory,
        skillsPrompt = { skills().prompt() },
    )

    private fun syncOperationStateToUi(clearError: Boolean = false) {
        state.update { current ->
            // Re-read operationSlot inside the CAS retry loop so an older release can never
            // clear busy/connecting belonging to a newer operation owner (R2-ARCH-10).
            val op = operationSlot.load()
            current.copy(
                busy = op.owner != null || stoppingScript.load(),
                connecting = op.connecting,
                error = if (clearError) null else current.error,
            )
        }
    }

    private fun tryAcquireOperation(connecting: Boolean = false, clearError: Boolean = false): OperationToken? {
        val token = OperationToken()
        while (true) {
            val current = operationSlot.load()
            if (current.owner != null) return null
            if (operationSlot.compareAndSet(current, OperationSlot(token, connecting))) {
                syncOperationStateToUi(clearError = clearError)
                return token
            }
        }
    }

    private fun releaseOperation(token: OperationToken) {
        while (true) {
            val current = operationSlot.load()
            if (current.owner !== token) return
            if (operationSlot.compareAndSet(current, OperationSlot())) {
                syncOperationStateToUi()
                return
            }
        }
    }

    private fun releaseOperationTokenOnly(token: OperationToken) {
        while (true) {
            val current = operationSlot.load()
            if (current.owner !== token) return
            if (operationSlot.compareAndSet(current, OperationSlot())) return
        }
    }

    private fun clearAllOperations() {
        operationSlot.store(OperationSlot())
        stoppingScript.store(false)
    }

    private fun detachControllers(preserveNetworkRecovery: Boolean = true) {
        robotFiles.clear()
        robotAudio.clear()
        cameraZoom.clear()
        robotCamera.clear()
        robotAlbum.clear()
        robotHealth.clear()
        robotInformation.clear()
        robotFirmware.detach()
        robotArm.detach()
        robotExtensions.detach()
        robotCalibration.detach()
        robotAddressing.detach()
        robotPower.detach()
        robotMotion.clear()
        robotDisplay.clear()
        robotWifi.detach(preserveNetworkRecovery)
        robotSdr.detach(preserveNetworkRecovery)
    }

    private fun resolveRobotIdentity(target: RobotTarget, robot: DiscoveredRobot?): RobotIdentity {
        val liveMac = robot?.mac?.takeIf { it.isNotBlank() }
        val rememberedMac = connectionPreferences.value.robots.firstOrNull {
            it.ip == target.ip && it.appId.equals(target.appId, ignoreCase = true)
        }?.mac.orEmpty()
        val mac = liveMac ?: rememberedMac
        return RobotIdentity(
            mac = mac.uppercase(),
            ip = target.ip,
            appId = target.appId,
            verifiedMac = liveMac != null,
        )
    }

    private fun currentRobotIdentity(): RobotIdentity? = when (val slot = sessionSlot.load()) {
        is SessionSlot.Active -> slot.identity
        is SessionSlot.Connecting -> slot.identity
        SessionSlot.Empty -> null
    }

    private fun findPendingScriptRun(identity: RobotIdentity): PendingScriptRun? =
        pendingScriptRuns.load().firstOrNull { it.identity.matches(identity) }

    private fun putPendingScriptRun(entry: PendingScriptRun) {
        while (true) {
            val current = pendingScriptRuns.load()
            val updated = (current.filterNot { it.identity.matches(entry.identity) } + entry).takeLast(16)
            if (pendingScriptRuns.compareAndSet(current, updated)) return
        }
    }

    private fun clearPendingScriptRun(identity: RobotIdentity?) {
        if (identity == null) return
        while (true) {
            val current = pendingScriptRuns.load()
            val updated = current.filterNot { it.identity.matches(identity) }
            if (updated.size == current.size || pendingScriptRuns.compareAndSet(current, updated)) return
        }
    }

    private fun rememberPendingScriptIfUncertain(identity: RobotIdentity?, snapshot: ConsoleState, fallbackMessage: UiText) {
        if (identity == null || !snapshot.scriptRunPhase.mayBeExecuting) return
        val message = if (snapshot.scriptRunPhase == ScriptRunPhase.UNKNOWN) snapshot.scriptMessage else fallbackMessage
        val preservedSign = activeScriptSign.load() ?: findPendingScriptRun(identity)?.sign
        putPendingScriptRun(
            PendingScriptRun(
                identity = identity,
                runId = snapshot.scriptRunId,
                sign = preservedSign,
                title = snapshot.scriptTitle,
                message = message,
                messages = snapshot.scriptMessages,
                startedAtEpochMillis = snapshot.scriptStartedAtEpochMillis,
            ),
        )
    }

    private suspend fun <T> agentOperation(block: suspend () -> T): T {
        check(acceptingWork.load() && state.value.connected) { tr(Res.string.robot_disconnected_or_app_not_in_foreground) }
        val token = tryAcquireOperation() ?: error(tr(Res.string.another_operation_is_in_progress))
        return try { block() } finally { releaseOperation(token) }
    }

    init {
        connectionPreferencesScope.launch {
            try {
                val loaded = settingsStore.loadConnection().normalized()
                connectionPreferences.value = loaded
                settingsStore.saveConnection(loaded)
            } catch (error: Exception) {
                log(tr(Res.string.connection_preferences_load_failed_value, error.message))
            }
            connectionPreferencesLoaded.store(true)
            if (autoConnectOnStart) discover()
        }
    }

    override fun setForeground(foreground: Boolean) {
        acceptingWork.store(foreground)
        foregroundState.value = foreground
        session.load()?.setMobileSensorsActive(foreground && windowActive.value)
        if (!foreground) { robotMotion.cancelRead(); robotDisplay.cancelRead() }
        if (!foreground) labUiVisibleRun?.let { session.load()?.labUi?.setVisible(it, false) }
        if (!foreground) { robotCalibration.stopAutomaticContinuation(); robotAddressing.holdWheel(null); haltRemote() }
        robotArm.refreshVisibility(); robotExtensions.refreshVisibility()
    }

    override fun setWindowActive(active: Boolean) {
        windowActive.value = active
        session.load()?.setMobileSensorsActive(isForeground && active)
        if (!active) {
            cameraZoom.cancelTransition()
            labUiVisibleRun?.let { session.load()?.labUi?.setVisible(it, false) }
            robotCalibration.stopAutomaticContinuation()
            robotAddressing.holdWheel(null)
            clearRemoteInputs()
        }
        robotArm.refreshVisibility(); robotExtensions.refreshVisibility()
    }

    override fun log(message: String) {
        val line = "${formatLocalDateTime(clock.now().toEpochMilliseconds(), DateTimeStyle.LOG_TIME)}  $message"
        state.update { it.copy(logs = (it.logs + line).takeLast(500)) }
    }

    private var connectingJob: Job? = null

    private fun work(allowDuringChat: Boolean = false, connecting: Boolean = false, block: suspend () -> Unit) {
        if (chat.state.value.running && !allowDuringChat) {
            state.update { it.copy(error = uiText(Res.string.cancel_the_current_chat_before_changing_connections_or_using)) }; return
        }
        if (!acceptingWork.load()) return
        val token = tryAcquireOperation(connecting = connecting, clearError = true) ?: return
        lateinit var launched: Job
        // Use LAZY start + invokeOnCompletion registered before start() so cancellation before
        // IO dispatch still releases the operation token and UI busy flag cleanly (R2-ARCH-10).
        launched = connectionScope.launch(start = CoroutineStart.LAZY) {
            try { block() }
            catch (error: CancellationException) { throw error }
            catch (error: Exception) {
                consoleLogger.error(error) { "Console operation failed connecting=$connecting" }
                val feedback = when (error) {
                    is ConsoleOperationFailure -> error.feedback
                    is RobotTargetValidationException -> uiText(when (error.field) {
                        RobotTargetValidationException.Field.IPV4 -> Res.string.specify_a_robot_ipv4_address
                        RobotTargetValidationException.Field.APP_ID -> Res.string.appid_must_contain_8_hex_characters
                    })
                    else -> sessionErrorFeedback(error.message ?: error.toString())
                }
                log(feedback.resolve())
                state.update { it.copy(error = feedback) }
            } finally {
                if (connecting && connectingJob === launched) connectingJob = null
                releaseOperation(token)
            }
        }
        if (connecting) connectingJob = launched
        launched.invokeOnCompletion {
            if (connecting && connectingJob === launched) connectingJob = null
            releaseOperation(token)
        }
        if (!launched.start()) {
            if (connecting && connectingJob === launched) connectingJob = null
            releaseOperation(token)
        }
    }

    override fun cancelConnection() {
        val current = connectingJob ?: return
        val newRevision = connectionRevision.addAndFetch(1)
        videoFrames.resetSession(newRevision)
        val pending = sessionSlot.load()
        if (pending is SessionSlot.Connecting) {
            pending.lost.store(true)
            if (sessionSlot.compareAndSet(pending, SessionSlot.Empty)) {
                pending.session.close()
            }
        }
        current.cancel()
        connectingJob = null
        state.update { it.copy(connecting = false, statusMessage = uiText(Res.string.connection_cancelled), error = null) }
    }

    override fun discover() {
        work(connecting = true) { autoConnect() }
    }

    override fun pairRouter(ssid: String, password: String) {
        work(connecting = true) {
            awaitConnectionPreferences()
            if (session.load() != null) throw ConsoleOperationFailure(uiText(Res.string.disconnect_the_current_session_first))
            val normalizedSsid = ssid
            val currentPreferences = connectionPreferences.value.normalized()
            val normalizedAppId = currentPreferences.appId
            // RouterProvisioning performs the byte-length and password validation before the UI reaches here.
            cn.elonzh.hanppie.robot.protocol.RouterProvisioning.encode(normalizedSsid, password, normalizedAppId)
            updateConnectionPreferences { it.copy(routerSsid = normalizedSsid, routerPassword = password) }
            val revision = connectionRevision.addAndFetch(1)
            prepareNetwork()
            state.update { it.copy(statusMessage = uiText(Res.string.waiting_for_robot_to_scan_qr), devices = emptyList()) }
            log(tr(Res.string.waiting_for_robot_to_scan_qr))
            val pairing = robotRuntime.waitForRouterPairing(normalizedAppId)
            val robot = pairing.robot
            state.update { it.copy(devices = listOf(robot)) }
            connectTarget(RobotTarget(robot.ip, normalizedAppId), revision, ConnectionMode.ROUTER, robot)
            try {
                robotRuntime.acknowledgeRouterPairing(pairing, normalizedAppId)
            } catch (error: Exception) {
                val toClose = withContext(NonCancellable) {
                    sessionLifecycleMutex.withLock {
                        val nextRev = connectionRevision.addAndFetch(1)
                        videoFrames.resetSession(nextRev)
                        val previous = sessionSlot.exchange(SessionSlot.Empty)
                        val slotSession = sessionOf(previous)
                        val activeSession = session.exchange(null)
                        lab.store(null)
                        detachControllers()
                        state.update {
                            it.copy(
                                connected = false,
                                connectedAddress = null,
                                connecting = false,
                                statusMessage = uiText(Res.string.connection_failed),
                            )
                        }
                        listOfNotNull(slotSession, activeSession?.takeIf { it !== slotSession })
                    }
                }
                toClose.forEach { it.close() }
                throw error
            }
            log(tr(Res.string.router_pairing_completed))
        }
    }

    override fun connect(ip: String, appId: String) {
        work(connecting = true) {
            awaitConnectionPreferences()
            if (session.load() != null) throw ConsoleOperationFailure(uiText(Res.string.disconnect_the_current_session_first))
            val target = RobotTarget(ip.trim(), appId.trim())
            val revision = connectionRevision.addAndFetch(1)
            prepareNetwork()
            // Manual IP/AppID connect has no fresh live discovery packet; never reuse stale devices
            // from an earlier failed discovery as a verified MAC identity (R5-ARCH P1).
            val remembered = connectionPreferences.value.robots.firstOrNull {
                it.ip == target.ip && it.appId.equals(target.appId, ignoreCase = true)
            }
            connectTarget(target, revision, remembered?.mode ?: ConnectionMode.UNKNOWN, robot = null)
        }
    }

    private data class ConnectionCandidate(
        val target: RobotTarget,
        val mode: ConnectionMode,
        val robot: DiscoveredRobot? = null,
    )

    private suspend fun autoConnect() {
        awaitConnectionPreferences()
        if (session.load() != null) throw ConsoleOperationFailure(uiText(Res.string.disconnect_the_current_session_first))
        val revision = connectionRevision.addAndFetch(1)
        prepareNetwork()
        state.update { it.copy(statusMessage = uiText(Res.string.automatically_finding_robot), devices = emptyList()) }
        log(tr(Res.string.listening_for_robots_on_the_local_network))
        val devices = robotRuntime.discover(timeoutMillis = 3_500)
        state.update { it.copy(devices = devices) }
        val preferences = connectionPreferences.value.normalized()
        val knownByMac = preferences.robots.filter { it.mac.isNotBlank() }.associateBy { it.mac.uppercase() }
        val recognized = devices.filter { device ->
            device.mac.uppercase() in knownByMac || preferences.robots.any { it.ip == device.ip }
        }
        val discoverableCandidates = when {
            recognized.isNotEmpty() -> recognized
            devices.size == 1 -> devices
            else -> emptyList()
        }
        val candidates = buildList {
            discoverableCandidates.sortedBy { device ->
                preferences.robots.indexOfFirst { saved -> saved.mac.equals(device.mac, ignoreCase = true) }
                    .let { if (it < 0) Int.MAX_VALUE else it }
            }.forEach { device ->
                val remembered = knownByMac[device.mac.uppercase()]
                    ?: preferences.robots.firstOrNull { it.ip == device.ip }
                add(ConnectionCandidate(
                    RobotTarget(device.ip, remembered?.appId ?: preferences.appId),
                    remembered?.mode ?: ConnectionMode.UNKNOWN,
                    device,
                ))
            }
            preferences.robots.firstOrNull()?.let { saved ->
                add(ConnectionCandidate(RobotTarget(saved.ip, saved.appId), saved.mode))
            }
            add(ConnectionCandidate(RobotTarget(Protocol.DEFAULT_ROBOT_IP, preferences.appId), ConnectionMode.DIRECT))
        }.distinctBy { it.target.ip }

        var lastFailure: Exception? = null
        for (candidate in candidates) {
            try {
                connectTarget(candidate.target, revision, candidate.mode, candidate.robot, automaticProbe = true)
                log(tr(Res.string.automatic_connection_succeeded_value, candidate.target.ip))
                return
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                lastFailure = error
            }
        }
        log(tr(Res.string.found_value_robots_connected_robots_may_not_broadcast_enter, devices.size))
        throw lastFailure ?: ConsoleOperationFailure(uiText(Res.string.no_robot_found_automatic_connection_failed))
    }

    private suspend fun connectTarget(
        target: RobotTarget,
        revision: Long,
        mode: ConnectionMode,
        robot: DiscoveredRobot? = null,
        automaticProbe: Boolean = false,
        expectedWifi: RobotWifiProfile? = null,
        expectedRadio: WifiRadioTarget? = null,
        expectedSdr: cn.elonzh.hanppie.robot.network.SdrChange? = null,
    ): WifiVerification? {
        robotPower.clear()
        val identity = resolveRobotIdentity(target, robot)
        val inheritedRun = findPendingScriptRun(identity)
        videoFrames.resetSession(revision)
        activeScriptSign.store(inheritedRun?.sign)
        state.update {
            ConsoleState(
                busy = true,
                connecting = true,
                statusMessage = uiText(Res.string.connecting_to_value, target.ip),
                logs = it.logs,
                devices = it.devices,
                scriptMessage = inheritedRun?.message ?: uiText(Res.string.no_script_running),
                scriptMessages = inheritedRun?.messages ?: emptyList(),
                scriptRunId = inheritedRun?.runId,
                scriptTitle = inheritedRun?.title,
                scriptRunPhase = if (inheritedRun != null) ScriptRunPhase.UNKNOWN else ScriptRunPhase.IDLE,
                scriptStartedAtEpochMillis = inheritedRun?.startedAtEpochMillis,
            )
        }
        val attemptTarget = if (automaticProbe) target.forAutomaticProbe() else target
        val lostFlag = AtomicBoolean(false)
        val candidate = newSession(attemptTarget, revision, lostFlag)
        val connecting = SessionSlot.Connecting(revision, identity, candidate, lostFlag)
        sessionSlot.store(connecting)
        try {
            candidate.connect()
            candidate.safetyStop()
            val verifiedWifi = expectedWifi?.let { expected ->
                val actual = candidate.wifi.read().also { actual ->
                    check(actual.modeCode == expected.modeCode && actual.ssid == expected.ssid &&
                        (expected.password == null || actual.password == expected.password)) { tr(Res.string.wifi_verification_failed) }
                }
                val radio = expectedRadio?.let { target -> candidate.wifi.readRadio().also {
                    check(target.matches(it)) { tr(Res.string.wifi_verification_failed) }
                } }
                WifiVerification(actual, radio)
            }
            val verifiedSdr = expectedSdr?.let { target -> checkNotNull(candidate.sdr.read()).also {
                check(target.matches(it)) { tr(Res.string.sdr_verification_failed) }
            } }
            runCatching { candidate.setSpeakerVolume(mediaSettings.value.speakerVolume) }
            currentCoroutineContext().ensureActive()
            val active = SessionSlot.Active(revision, identity, candidate, lostFlag)
            // Serialize slot publication, controller attachment, and connected UI state so
            // connectionLost can never interleave mid-commit or clobber a replacement session (R2-ARCH-3).
            sessionLifecycleMutex.withLock {
                check(
                    acceptingWork.load() &&
                        revision == connectionRevision.load() &&
                        !lostFlag.load() &&
                        candidate.connected &&
                        sessionSlot.compareAndSet(connecting, active),
                ) { tr(Res.string.connection_cancelled) }
                session.store(candidate)
                lab.store(candidate.lab)
                // Do NOT clear pendingScriptRuns for other robots: connecting to robot B must keep robot A's
                // unconfirmed run intact until robot A is explicitly recovered (R2-ARCH-2).
                val verifiedMac = identity.takeIf { it.verifiedMac && it.mac.isNotBlank() }?.let { "mac:${it.mac.uppercase()}" }
                robotFiles.attach(candidate.files, connectionRevision = revision, verifiedMac = verifiedMac)
                robotAudio.attach(candidate.audio)
                cameraZoom.attach(candidate.camera)
                robotCamera.attach(candidate.camera)
                robotAlbum.attach(candidate.album)
                robotHealth.attach(candidate.health)
                robotInformation.attach(candidate.information, candidate.health)
                robotArm.attach(candidate.arm, target)
                robotExtensions.attach(candidate.extensions)
                robotPower.attach(candidate.power, candidate.information.systemStatus)
                robotMotion.attach(candidate.motion)
                robotDisplay.attach(candidate.display)
                robotFirmware.attach(candidate.firmware, target)
                robotCalibration.attach(candidate.calibration, target)
                robotAddressing.attach(candidate.addressing, target)
                robotWifi.attach(candidate.wifi, target)
                robotSdr.attach(candidate.sdr, target, verifiedSdr)
                state.update { it.copy(connected = true, connectedAddress = target.ip, connecting = false,
                    statusMessage = uiText(Res.string.connected_to_value,target.ip), error = null,
                    robotProduct = candidate.product, devices = emptyList()) }
            }
            runCatching {
                updateConnectionPreferences { preferences ->
                    val previous = preferences.robots.firstOrNull {
                        it.ip == target.ip && it.appId.equals(target.appId, ignoreCase = true)
                    }
                    preferences.remember(
                        RememberedRobot(
                            ip = target.ip,
                            appId = target.appId,
                            mac = robot?.mac ?: previous?.mac.orEmpty(),
                            mode = if (mode == ConnectionMode.UNKNOWN) previous?.mode ?: mode else mode,
                        ),
                    )
                }
            }.onFailure { log(tr(Res.string.connection_preferences_save_failed_value, it.message)) }
            return verifiedWifi
        } catch (error: Exception) {
            withContext(NonCancellable) {
                sessionLifecycleMutex.withLock {
                    val slot = sessionSlot.load()
                    val ownsSlot = slotMatches(slot, candidate, revision)
                    if (ownsSlot) {
                        sessionSlot.compareAndSet(slot, SessionSlot.Empty)
                    }
                    if (ownsSlot || session.load() === candidate) {
                        clearLabUiBinding()
                        session.compareAndSet(candidate, null)
                        lab.compareAndSet(candidate.lab, null)
                        if (revision == connectionRevision.load()) {
                            videoFrames.resetSession(revision)
                            detachControllers()
                            state.update { it.lost(tr(Res.string.connection_failed)).copy(connecting = false, statusMessage = uiText(Res.string.connection_failed)) }
                        }
                    }
                }
                candidate.close()
            }
            throw error
        }
    }

    private suspend fun updateConnectionPreferences(
        transform: (ConnectionPreferences) -> ConnectionPreferences,
    ): ConnectionPreferences = connectionPreferencesMutex.withLock {
        val updated = transform(connectionPreferences.value).normalized()
        settingsStore.saveConnection(updated)
        connectionPreferences.value = updated
        updated
    }

    private suspend fun awaitConnectionPreferences() {
        withTimeout(5_000) {
            while (!connectionPreferencesLoaded.load()) delay(10)
        }
    }

    private fun isCurrentSlot(candidate: RobotSession, revision: Long, allowConnecting: Boolean): Boolean {
        if (revision != connectionRevision.load()) return false
        return when (val slot = sessionSlot.load()) {
            is SessionSlot.Active -> slot.session === candidate && slot.revision == revision && !slot.lost.load()
            is SessionSlot.Connecting -> allowConnecting && slot.session === candidate && slot.revision == revision && !slot.lost.load()
            SessionSlot.Empty -> false
        }
    }

    private fun newSession(target: RobotTarget, revision: Long, lostFlag: AtomicBoolean): RobotSession {
        detachControllers()
        lateinit var candidate: RobotSession
        candidate = robotRuntime.open(
            target = target,
            onFrame = { frame -> if (!lostFlag.load() && isCurrentSlot(candidate, revision, allowConnecting = true)) receive(frame) },
            onLog = { message -> if (!lostFlag.load() && isCurrentSlot(candidate, revision, allowConnecting = true)) log(message) },
            onLost = { lostSession, reason -> connectionLost(lostSession, revision, lostFlag, reason) },
        )
        candidate.setMobileSensorsActive(isForeground && windowActive.value)
        candidate.onVideo = { bytes ->
            if (!lostFlag.load() && isCurrentSlot(candidate, revision, allowConnecting = false)) {
                videoConsumer.load()?.invoke(bytes)
            }
        }
        candidate.onVideoDiscontinuity = {
            if (!lostFlag.load() && isCurrentSlot(candidate, revision, allowConnecting = false)) {
                videoDiscontinuityConsumer.load()?.invoke()
            }
        }
        candidate.onAudio = { bytes ->
            if (!lostFlag.load() && isCurrentSlot(candidate, revision, allowConnecting = false)) {
                audioConsumer.load()?.invoke(bytes)
            }
        }
        trackingObserver?.cancel()
        tracking.value = TrackingState()
        trackingObserver = connectionScope.launch {
            candidate.tracking.collect { value -> if (isCurrentSlot(candidate, revision, allowConnecting = false)) tracking.value = value }
        }
        visionObserver?.cancel()
        vision.value = cn.elonzh.hanppie.robot.vision.VisionState()
        visionObserver = connectionScope.launch {
            candidate.vision.collect { value -> if (isCurrentSlot(candidate, revision, allowConnecting = false)) vision.value = value }
        }
        challengeObserver?.cancel()
        gunCoolingObserver?.cancel()
        gunCooling.value = cn.elonzh.hanppie.robot.remote.GunCoolingState()
        gunCoolingObserver = connectionScope.launch {
            candidate.gunCooling.collect { value -> if (isCurrentSlot(candidate, revision, allowConnecting = false)) {
                gunCooling.value = value
                if (value.ownsCooling) stopFiring()
            } }
        }
        challenge.value = cn.elonzh.hanppie.robot.challenge.ChallengeState()
        challengeObserver = connectionScope.launch {
            candidate.challenge.collect { value -> if (isCurrentSlot(candidate, revision, allowConnecting = false)) {
                challenge.value = value
                if (value.blocksControl) { gimbalCentering.cancel(); stopFiring() }
            } }
        }
        clearLabUiBinding()
        labUiObserver = connectionScope.launch {
            candidate.labUi.state.collect { value -> if (isCurrentSlot(candidate, revision, allowConnecting = false)) {
                if (value.issue != null && (labUi.value.runId != value.runId || labUi.value.issue != value.issue))
                    log("程序面板更新失败：${value.issue}")
                labUi.value = value
            } }
        }
        return candidate
    }

    private fun clearLabUiBinding() {
        labUiVisibleRun?.let { session.load()?.labUi?.setVisible(it, false) }
        labUiObserver?.cancel(); labUiObserver = null
        labUi.value = LabUiState(); labUiVisibleRun = null
    }

    private fun sessionOf(slot: SessionSlot): RobotSession? = when (slot) {
        is SessionSlot.Active -> slot.session
        is SessionSlot.Connecting -> slot.session
        SessionSlot.Empty -> null
    }

    private fun identityOf(slot: SessionSlot): RobotIdentity? = when (slot) {
        is SessionSlot.Active -> slot.identity
        is SessionSlot.Connecting -> slot.identity
        SessionSlot.Empty -> null
    }

    private fun slotMatches(slot: SessionSlot, candidate: RobotSession, revision: Long): Boolean = when (slot) {
        is SessionSlot.Active -> slot.session === candidate && slot.revision == revision
        is SessionSlot.Connecting -> slot.session === candidate && slot.revision == revision
        SessionSlot.Empty -> false
    }

    private fun connectionLost(candidate: RobotSession, revision: Long, lostFlag: AtomicBoolean, reason: String) {
        if (!lostFlag.compareAndSet(false, true)) return
        // Serialize loss teardown under sessionLifecycleMutex so it can neither interleave with
        // connectTarget publication nor clobber a newer replacement session (R2-ARCH-3).
        scope.launch {
            val toClose = sessionLifecycleMutex.withLock {
                val slot = sessionSlot.load()
                if (!slotMatches(slot, candidate, revision)) return@withLock emptyList()
                val matchingIdentity = identityOf(slot)
                if (!sessionSlot.compareAndSet(slot, SessionSlot.Empty)) return@withLock emptyList()
                val nextRevision = connectionRevision.addAndFetch(1)
                videoFrames.resetSession(nextRevision)
                session.compareAndSet(candidate, null)
                lab.compareAndSet(candidate.lab, null)
                rememberPendingScriptIfUncertain(
                    matchingIdentity,
                    state.value,
                    uiText(Res.string.connection_lost_robot_execution_state_unknown),
                )
                activeScriptSign.store(null)
                gunCooling.value = cn.elonzh.hanppie.robot.remote.GunCoolingState()
                clearLabUiBinding()
                vision.value = cn.elonzh.hanppie.robot.vision.VisionState()
                challenge.value = cn.elonzh.hanppie.robot.challenge.ChallengeState()
                tracking.value = TrackingState()
                gimbalCentering.cancel()
                remoteEnabled.value = false
                stopFiring()
                remoteInput.value = List(5) { 0.0 }
                cameraYaw.value = null
                detachControllers()
                log(reason)
                state.update { current ->
                    val op = operationSlot.load()
                    current.lost(reason, sessionErrorFeedback(reason)).copy(
                        busy = op.owner != null || stoppingScript.load(),
                        connecting = op.connecting,
                    )
                }
                listOf(candidate)
            }
            toClose.forEach { it.close() }
        }
    }

    override fun disconnect() = work { closeConnection(preserveNetworkRecovery = false) }

    private fun teardownActiveSessionLocked(
        preserveNetworkRecovery: Boolean,
        scriptUnknownMessage: UiText,
    ): List<RobotSession> {
        val nextRevision = connectionRevision.addAndFetch(1)
        val previous = sessionSlot.exchange(SessionSlot.Empty)
        val identity = identityOf(previous)
        rememberPendingScriptIfUncertain(
            identity,
            state.value,
            scriptUnknownMessage,
        )
        activeScriptSign.store(null)
        clearLabUiBinding()
        haltRemote()
        videoFrames.resetSession(nextRevision)
        val slotSession = sessionOf(previous)
        val activeSession = session.exchange(null)
        lab.store(null)
        tracking.value = TrackingState()
        vision.value = cn.elonzh.hanppie.robot.vision.VisionState()
        challenge.value = cn.elonzh.hanppie.robot.challenge.ChallengeState()
        detachControllers(preserveNetworkRecovery)
        gunCooling.value = cn.elonzh.hanppie.robot.remote.GunCoolingState()
        state.update {
            val uncertain = it.scriptRunPhase.mayBeExecuting
            it.copy(
                connected = false, connectedAddress = null, connecting = false,
                statusMessage = uiText(Res.string.disconnected), error = null,
                scriptRunPhase = if (uncertain) ScriptRunPhase.UNKNOWN else it.scriptRunPhase,
                scriptMessage = if (uncertain) scriptUnknownMessage else it.scriptMessage,
                robotProduct = RobotProduct(), battery = null, signalQuality = null, values = emptyList(),
                gimbal = null, gimbalReceivedAtMillis = null, chassisAttitude = null, chassisReceivedAtMillis = null,
                wheels = null, wheelsReceivedAtMillis = null,
            )
        }
        return listOfNotNull(slotSession, activeSession?.takeIf { it !== slotSession })
    }

    private suspend fun closeConnection(preserveNetworkRecovery: Boolean) {
        val toClose = withContext(NonCancellable) {
            sessionLifecycleMutex.withLock {
                teardownActiveSessionLocked(
                    preserveNetworkRecovery = preserveNetworkRecovery,
                    scriptUnknownMessage = uiText(Res.string.session_ended_robot_state_unknown),
                )
            }
        }
        toClose.forEach { it.close() }
        log(tr(Res.string.connection_closed_scripts_on_the_robot_may_still_be))
    }

    private fun closeConnectionSyncOrLaunch(preserveNetworkRecovery: Boolean) {
        if (sessionLifecycleMutex.tryLock()) {
            val toClose = try {
                teardownActiveSessionLocked(
                    preserveNetworkRecovery = preserveNetworkRecovery,
                    scriptUnknownMessage = uiText(Res.string.session_ended_robot_state_unknown),
                )
            } finally {
                sessionLifecycleMutex.unlock()
            }
            toClose.forEach { it.close() }
            log(tr(Res.string.connection_closed_scripts_on_the_robot_may_still_be))
        } else {
            scope.launch { closeConnection(preserveNetworkRecovery) }
        }
    }

    private suspend fun changePower(source: cn.elonzh.hanppie.robot.product.RobotPowerService, action: suspend () -> Unit) {
        check(robotWifi.state.value.recovery == null && robotSdr.state.value.recovery == null) { tr(Res.string.robot_power_task_active) }
        changeDevice({ it.power === source }, Res.string.robot_power_task_active, Res.string.robot_power_target_changed, action)
    }
    private fun canObserveArm(source: cn.elonzh.hanppie.robot.extensions.arm.RobotArmService): Boolean {
        val current = session.load() ?: return false
        // Pending maintenance UI intents must not revoke an already admitted operation.
        return isForeground && acceptingWork.load() && current.connected && current.arm === source &&
            (!state.value.busy || robotArm.state.value.changing) && !chat.state.value.running && !state.value.scriptRunPhase.mayBeExecuting &&
            robotFirmware.state.value.recovery == null && !current.firmware.state.value.blocksControl &&
            robotCalibration.state.value.recovery == null && !current.calibration.state.value.blocksControl &&
            robotAddressing.state.value.recovery == null && !current.addressing.state.value.blocksControl
    }
    private fun canObserveExtensions(source: cn.elonzh.hanppie.robot.extensions.RobotExtensionService): Boolean {
        val current = session.load() ?: return false
        return isForeground && acceptingWork.load() && current.connected && current.extensions === source &&
            (!state.value.busy || robotExtensions.state.value.changing) && !remoteEnabled.value && !chat.state.value.running &&
            !state.value.scriptRunPhase.mayBeExecuting && robotFirmware.state.value.recovery == null && !current.firmware.state.value.blocksControl &&
            robotCalibration.state.value.recovery == null && !current.calibration.state.value.blocksControl &&
            robotAddressing.state.value.recovery == null && !current.addressing.state.value.blocksControl
    }
    private suspend fun changeExtensions(source: cn.elonzh.hanppie.robot.extensions.RobotExtensionService, action: suspend () -> Unit) {
        check(robotWifi.state.value.recovery == null) { tr(Res.string.extensions_task_active) }
        changeDevice({ it.extensions === source }, Res.string.extensions_task_active, Res.string.extensions_target_changed, action, MaintenanceOwner.EXTENSIONS)
    }
    private suspend fun changeArm(source: cn.elonzh.hanppie.robot.extensions.arm.RobotArmService, action: suspend () -> Unit) {
        check(robotWifi.state.value.recovery == null) { tr(Res.string.arm_task_active) }
        changeDevice({ it.arm === source }, Res.string.arm_task_active, Res.string.arm_target_changed, action, MaintenanceOwner.ARM)
    }

    private suspend fun changeAddressing(source: cn.elonzh.hanppie.robot.maintenance.RobotAddressingService, action: suspend () -> Unit) {
        check(robotWifi.state.value.recovery == null) { tr(Res.string.addressing_task_active) }
        changeDevice({ it.addressing === source }, Res.string.addressing_task_active, Res.string.addressing_target_changed,
            action, maintenanceOwner = MaintenanceOwner.ADDRESSING)
    }

    private suspend fun changeCalibration(source: cn.elonzh.hanppie.robot.maintenance.RobotCalibrationService, action: suspend () -> Unit) {
        check(robotWifi.state.value.recovery == null) { tr(Res.string.calibration_task_active) }
        changeDevice({ it.calibration === source }, Res.string.calibration_task_active, Res.string.calibration_target_changed,
            action, maintenanceOwner = MaintenanceOwner.CALIBRATION)
    }

    private suspend fun changeFirmware(source: cn.elonzh.hanppie.robot.maintenance.firmware.RobotFirmwareService, action: suspend () -> Unit) {
        check(robotWifi.state.value.recovery == null) { tr(Res.string.firmware_task_active) }
        changeDevice({ it.firmware === source }, Res.string.firmware_task_active, Res.string.firmware_target_changed,
            action, maintenanceOwner = MaintenanceOwner.FIRMWARE)
    }

    override fun reconnectFirmware() {
        val origin = robotFirmware.state.value.recovery?.target ?: return
        work(connecting = true) {
            awaitConnectionPreferences()
            if (session.load() != null) throw ConsoleOperationFailure(uiText(Res.string.disconnect_the_current_session_first))
            val revision = connectionRevision.addAndFetch(1)
            prepareNetwork(); connectTarget(origin, revision, ConnectionMode.UNKNOWN)
        }
    }

    override fun reconnectCalibration() {
        val origin = robotCalibration.state.value.recovery?.target ?: return
        work(connecting = true) {
            awaitConnectionPreferences()
            if (session.load() != null) throw ConsoleOperationFailure(uiText(Res.string.disconnect_the_current_session_first))
            val revision = connectionRevision.addAndFetch(1)
            prepareNetwork(); connectTarget(origin, revision, ConnectionMode.UNKNOWN)
        }
    }

    override fun reconnectAddressing() {
        val origin = robotAddressing.state.value.recovery?.target ?: return
        work(connecting = true) {
            awaitConnectionPreferences()
            if (session.load() != null) throw ConsoleOperationFailure(uiText(Res.string.disconnect_the_current_session_first))
            val revision = connectionRevision.addAndFetch(1)
            prepareNetwork()
            connectTarget(origin, revision, ConnectionMode.UNKNOWN)
        }
    }

    private suspend fun changeWifi(source: RobotWifiService, action: suspend () -> Unit) {
        changeNetwork({ it.wifi === source }, action)
    }

    private suspend fun changeNetwork(matches: (RobotSession) -> Boolean, action: suspend () -> Unit) =
        changeDevice(matches, Res.string.wifi_task_active, Res.string.wifi_target_changed, action)

    private enum class MaintenanceOwner { ADDRESSING, CALIBRATION, FIRMWARE, ARM, EXTENSIONS }

    private suspend fun changeDevice(matches: (RobotSession) -> Boolean,
        activeMessage: org.jetbrains.compose.resources.StringResource,
        changedMessage: org.jetbrains.compose.resources.StringResource, action: suspend () -> Unit, maintenanceOwner: MaintenanceOwner? = null) {
        val current = checkNotNull(session.load()) { tr(changedMessage) }
        val snapshot = state.value
        check((maintenanceOwner == MaintenanceOwner.ADDRESSING || !robotAddressing.state.value.blocksControl && !current.addressing.state.value.blocksControl) &&
            (maintenanceOwner == MaintenanceOwner.CALIBRATION || !robotCalibration.state.value.blocksControl && !current.calibration.state.value.blocksControl) &&
            (maintenanceOwner == MaintenanceOwner.FIRMWARE || !robotFirmware.state.value.blocksControl && !current.firmware.state.value.blocksControl) &&
            (maintenanceOwner != MaintenanceOwner.FIRMWARE || !robotFiles.state.value.busy) &&
            (maintenanceOwner == MaintenanceOwner.ARM || !robotArm.state.value.changing && !current.arm.state.value.busy) &&
            (maintenanceOwner == MaintenanceOwner.EXTENSIONS || !robotExtensions.state.value.changing && !current.extensions.state.value.busy) &&
            acceptingWork.load() && current.connected && matches(current) && robotSdr.state.value.recovery == null && !chat.state.value.running &&
            !snapshot.scriptRunPhase.mayBeExecuting && !robotAlbum.state.value.nativeBusy && !robotCamera.state.value.storageBusy &&
            robotCamera.state.value.storage?.recording != true && !pushToTalk.state.value.active) { tr(activeMessage) }
        val token = tryAcquireOperation() ?: error(tr(activeMessage))
        val revision = connectionRevision.load()
        try {
            if (maintenanceOwner != MaintenanceOwner.ARM) robotArm.pauseAndJoin()
            if (maintenanceOwner != MaintenanceOwner.EXTENSIONS) robotExtensions.pauseAndJoin()
            if (maintenanceOwner != MaintenanceOwner.FIRMWARE || !current.firmware.state.value.loaderMayBeActive) {
                haltRemote(); current.exitRemote(); current.safetyStop()
            }
            currentCoroutineContext().ensureActive()
            check(session.load() === current && current.connected) { tr(changedMessage) }
            action()
        } finally {
            // Always synchronize UI busy/connecting with operationSlot so link loss during a
            // maintenance/network op never leaves DevicePage buttons stuck busy (R3-ARCH P2-4).
            releaseOperation(token)
        }
    }

    private fun retireWifiSession(source: RobotWifiService) {
        if (session.load()?.wifi === source) closeConnectionSyncOrLaunch(preserveNetworkRecovery = true)
    }

    private suspend fun reconnectSdr(origin: RobotTarget, change: cn.elonzh.hanppie.robot.network.SdrChange) {
        reconnectNetwork { revision -> connectTarget(origin, revision, ConnectionMode.UNKNOWN, expectedSdr = change) }
    }

    private suspend fun <T> reconnectNetwork(action: suspend (Long) -> T): T {
        check(acceptingWork.load() && session.load() == null && !chat.state.value.running) { tr(Res.string.wifi_task_active) }
        val token = tryAcquireOperation(connecting = true, clearError = true) ?: error(tr(Res.string.wifi_task_active))
        val revision = connectionRevision.addAndFetch(1)
        try { awaitConnectionPreferences(); prepareNetwork(); return action(revision) }
        finally {
            releaseOperation(token)
        }
    }

    private suspend fun reconnectWifi(origin: RobotTarget, expected: RobotWifiProfile, radio: WifiRadioTarget?): WifiVerification {
        return reconnectNetwork { revision ->
            checkNotNull(connectTarget(origin, revision, when (expected.modeCode) {
                0 -> ConnectionMode.DIRECT; 2 -> ConnectionMode.ROUTER; else -> ConnectionMode.UNKNOWN
            }, expectedWifi = expected, expectedRadio = radio))
        }
    }

    override fun runScript(source: String, title: String, audio: List<LabAudioClip>) = work {
        haltRemote(); session.load()?.exitRemote()
        startScript(source, title, audio)
    }

    private suspend fun startScript(source: String, title: String, audio: List<LabAudioClip> = emptyList()): String {
        check(!robotFirmware.state.value.blocksControl) { tr(Res.string.firmware_finish_first) }
        check(!robotCalibration.state.value.blocksControl) { tr(Res.string.calibration_finish_first) }
        check(!robotAddressing.state.value.blocksControl) { tr(Res.string.addressing_finish_first) }
        check(!robotArm.state.value.changing && session.load()?.arm?.state?.value?.busy != true) { tr(Res.string.arm_task_active) }
        robotArm.pauseAndJoin()
        check(!robotExtensions.state.value.changing && session.load()?.extensions?.state?.value?.busy != true) { tr(Res.string.extensions_task_active) }
        robotExtensions.pauseAndJoin()
        val controller = checkNotNull(lab.load()) { tr(Res.string.robot_is_not_connected) }
        val launchJob = currentCoroutineContext()[Job]
        activeScriptLaunchJob.store(launchJob)
        try {
            clearPendingScriptRun(currentRobotIdentity())
            activeScriptSign.store(null)
            val startedAt = clock.now().toEpochMilliseconds()
            state.update { it.copy(scriptRunId = null, scriptTitle = title,
                scriptRunPhase = ScriptRunPhase.UPLOADING, scriptStartedAtEpochMillis = startedAt,
                scriptFinishedAtEpochMillis = null, scriptMessage = uiText(Res.string.uploading),
                scriptMessages = listOf(tr(Res.string.script_trace_uploading))) }
            val upload = try {
                controller.upload(source, title, audio)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                state.update { it.copy(scriptRunPhase = ScriptRunPhase.FAILED,
                    scriptFinishedAtEpochMillis = clock.now().toEpochMilliseconds(), scriptMessage = uiText(Res.string.upload_failed)) }
                throw error
            }
            activeScriptSign.store(upload.sign.takeIf { it.isNotBlank() })
            currentCoroutineContext().ensureActive()
            state.update { it.copy(scriptRunId = upload.runId, scriptRunPhase = ScriptRunPhase.STARTING,
                scriptMessage = uiText(Res.string.waiting_for_script_start),
                scriptMessages = (it.scriptMessages + tr(Res.string.script_trace_uploaded)).takeLast(200)
            )
            }
            try {
                // Pass upload.stopFence so an emergency stop during STARTING irreversibly fences
                // any queued start dispatch even if this coroutine was paused before calling start() (R2-ARCH-9).
                check(controller.start(upload.stopFence) == upload.runId) { "启动运行标识不匹配" }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (stoppingScript.load() ||
                    state.value.scriptRunPhase in setOf(ScriptRunPhase.STOPPING, ScriptRunPhase.STOP_UNCONFIRMED)
                ) {
                    throw CancellationException("Script launch aborted by stop", error)
                }
                state.update { it.copy(scriptRunPhase = ScriptRunPhase.UNKNOWN,
                    scriptMessage = uiText(Res.string.script_start_state_unknown)) }
                throw error
            }
            state.update { current -> if (current.scriptRunId == upload.runId &&
                current.scriptRunPhase == ScriptRunPhase.STARTING) current.copy(
                scriptMessages = (current.scriptMessages + tr(Res.string.script_trace_start_sent)).takeLast(
                    200
                ),
            ) else current }
            connectionScope.launch {
                delay(scriptStartConfirmationTimeoutMillis)
                state.update { current ->
                    if (current.scriptRunId == upload.runId && current.scriptRunPhase == ScriptRunPhase.STARTING) {
                        current.copy(
                            scriptRunPhase = ScriptRunPhase.UNKNOWN,
                            scriptMessage = uiText(Res.string.script_start_confirmation_timed_out),
                            scriptMessages = (current.scriptMessages + tr(Res.string.script_trace_start_timeout)).takeLast(
                                200
                            ),
                        )
                    } else {
                        current
                    }
                }
            }
            return upload.runId
        } finally {
            activeScriptLaunchJob.compareAndSet(launchJob, null)
        }
    }

    override fun stop() {
        if (!acceptingWork.load() || !state.value.connected) return
        // Cancel chat and any in-flight script launch job immediately so queued starts cannot
        // dispatch after stop(), while never blocking the emergency stop on chat I/O (R2-ARCH-9).
        chat.cancel()
        activeScriptLaunchJob.exchange(null)?.cancel()
        if (!stoppingScript.compareAndSet(false, true)) return
        syncOperationStateToUi(clearError = true)
        connectionScope.launch {
            try {
                stopScriptWithoutConfirmation()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                consoleLogger.error(error) { "Console stop operation failed" }
                val feedback = uiText(Res.string.error_value, error.message ?: error.toString())
                log(feedback.resolve())
                state.update { it.copy(error = feedback) }
            } finally {
                stoppingScript.store(false)
                syncOperationStateToUi()
            }
        }
    }

    private suspend fun stopScriptWithoutConfirmation() {
        val identity = currentRobotIdentity()
        val inheritedPending = identity?.let { findPendingScriptRun(it) }
        state.update { it.copy(scriptRunPhase = ScriptRunPhase.STOPPING, scriptMessage = uiText(Res.string.stopping_script)) }
        try {
            val controller = checkNotNull(lab.load()) { tr(Res.string.robot_is_not_connected) }
            if (inheritedPending != null) {
                // After reconnecting to the same robot, dispatch an actual Lab stop using the
                // saved program runId/sign; never release run permission if no stop frame was sent (R2-ARCH-1).
                val targetRunId = inheritedPending.runId.orEmpty()
                val targetSign = inheritedPending.sign.orEmpty()
                val dispatched = targetRunId.isNotBlank() && targetSign.isNotBlank() &&
                    controller.stopRun(targetRunId, targetSign)
                check(dispatched) { tr(Res.string.script_stop_state_unknown) }
            } else {
                controller.stop()
            }
            clearPendingScriptRun(identity)
            activeScriptSign.store(null)
            state.update { it.copy(
                scriptRunPhase = ScriptRunPhase.STOP_UNCONFIRMED,
                scriptMessage = uiText(Res.string.stop_command_sent_robot_stop_is_unconfirmed),
                scriptFinishedAtEpochMillis = null,
            ) }
        } catch (error: Exception) {
            state.update { it.copy(scriptRunPhase = ScriptRunPhase.UNKNOWN,
                scriptMessage = uiText(Res.string.script_stop_state_unknown)) }
            throw error
        }
    }

    internal fun receive(frame: DussFrame) {
        val payload = when {
            frame.set == 0 && frame.id == 0x32 -> "<redacted ${frame.payload.size} B>"
            frame.set == Protocol.CMDSET_RM && frame.id in listOf(0xba, 0xbb) -> "<program-ui ${frame.payload.size} B>"
            frame.set == Protocol.CMDSET_WIFI && frame.id in listOf(Protocol.CMD_WIFI_AP_GET_SSID, Protocol.CMD_WIFI_AP_SET_SSID,
                Protocol.CMD_WIFI_AP_SET_PASSWORD, Protocol.CMD_WIFI_AP_GET_PASSWORD, Protocol.CMD_WIFI_CONFIG_BY_QRCODE) -> "<redacted ${frame.payload.size} B>"
            frame.set == 0 && frame.id == 0x27 -> "media=${frame.payload.size} B header=${frame.payload.copyOfRange(0, minOf(10, frame.payload.size)).hex()}"
            else -> frame.payload.hex()
        }
        val line = "seq=${frame.sequence} ${frame.sender.toString(16)}→${frame.receiver.toString(16)} " +
            "${frame.set.toString(16)}:${frame.id.toString(16)} attr=${frame.attr.toString(16)} $payload"
        val motion = Telemetry.motion(frame)
        val chassisAttitude = Telemetry.chassisAttitude(frame)
        val wheels = Telemetry.wheels(frame)
        val gimbal = Telemetry.gimbal(frame)
        val signalQuality = Telemetry.wifiSignalQuality(frame)
        val values = motion?.let {
            listOf(tr(Res.string.heading_like_uncalibrated) to it.headingLike.toString()) +
                it.raw.mapIndexed { index, value -> "raw[$index] / offset ${26 + index * 4}" to value.toString() }
        }
        val message = Telemetry.labMessage(frame)
        val scriptStatus = Telemetry.labScriptStatus(frame)
        val labMessageFrame = frame.valid && frame.set == 0x3f && (frame.id == 0xa4 || frame.id == 0xa5)
        val snapshot = state.value
        val runId = snapshot.scriptRunId
        val isMatchingRun = runId != null && scriptStatus != null &&
            scriptStatus.guid.equals(runId, ignoreCase = true)
        val isRunningTransition = isMatchingRun && scriptStatus.isRunning &&
            snapshot.scriptRunPhase == ScriptRunPhase.STARTING
        val isFailedTransition = isMatchingRun && scriptStatus.isFailed &&
            snapshot.scriptRunPhase.mayBeExecuting
        val isCompletedTransition = runId != null && scriptStatus != null && scriptStatus.isIdle &&
            snapshot.scriptRunPhase == ScriptRunPhase.RUNNING
        val isStopConfirmedTransition = scriptStatus != null && scriptStatus.isIdle &&
            snapshot.scriptRunPhase == ScriptRunPhase.STOP_UNCONFIRMED

        val newMessages = buildList {
            if (message != null) add(message.text)
            if (isRunningTransition) {
                add(tr(Res.string.script_trace_started))
            }
            if (isFailedTransition) {
                add(tr(Res.string.script_trace_failed))
                scriptStatus.traceback?.lines()?.filter { it.isNotBlank() }?.let(::addAll)
            }
            if (isCompletedTransition) {
                add(tr(Res.string.script_trace_completed))
            }
            if (isStopConfirmedTransition) {
                add(tr(Res.string.script_stopped))
            }
        }

        val nowMillis = clock.now().toEpochMilliseconds()
        state.update { old -> old.copy(
            packets = old.packets + 1,
            labMessagePackets = old.labMessagePackets + if (labMessageFrame) 1 else 0,
            frames = (old.frames + line).takeLast(250),
            robotProduct = RobotProductProtocol.updated(old.robotProduct, frame) ?: old.robotProduct,
            battery = if (motion == null) old.battery else motion.batteryPercent,
            signalQuality = signalQuality ?: old.signalQuality,
            chassisAttitude = chassisAttitude ?: old.chassisAttitude,
            chassisReceivedAtMillis = if (chassisAttitude != null) nowMillis else old.chassisReceivedAtMillis,
            wheels = wheels ?: old.wheels,
            wheelsReceivedAtMillis = if (wheels != null) nowMillis else old.wheelsReceivedAtMillis,
            gimbal = gimbal ?: old.gimbal,
            gimbalReceivedAtMillis = if (gimbal != null) nowMillis else old.gimbalReceivedAtMillis,
            scriptMessages = if (newMessages.isEmpty()) old.scriptMessages else (old.scriptMessages + newMessages).takeLast(200),
            scriptRunId = if (isStopConfirmedTransition) null else old.scriptRunId,
            scriptRunPhase = when {
                isRunningTransition -> ScriptRunPhase.RUNNING
                isStopConfirmedTransition -> ScriptRunPhase.IDLE
                else -> old.scriptRunPhase
            },
            scriptMessage = when {
                isRunningTransition -> uiText(Res.string.script_running)
                isStopConfirmedTransition -> uiText(Res.string.script_stopped)
                else -> old.scriptMessage
            },
            scriptFinishedAtEpochMillis = if (isStopConfirmedTransition) nowMillis else old.scriptFinishedAtEpochMillis,
            values = values ?: old.values,
        ) }

        if (runId != null) {
            if (isFailedTransition) {
                finishReportedRun(runId, completed = false, errorText = scriptStatus.traceback ?: "")
            } else if (isCompletedTransition) {
                finishReportedRun(runId, completed = true)
            }
        }
    }

    private fun finishReportedRun(runId: String, completed: Boolean, errorText: String = "") {
        var claimed = false
        state.update { current ->
            if (current.scriptRunId != runId || current.scriptRunPhase == ScriptRunPhase.COMPLETING ||
                !current.scriptRunPhase.mayBeExecuting
            ) {
                claimed = false
                current
            } else {
                claimed = true
                current.copy(
                    scriptRunPhase = ScriptRunPhase.COMPLETING,
                    scriptMessage = uiText(Res.string.finishing_completed_script),
                )
            }
        }
        if (!claimed) return
        connectionScope.launch {
            try {
                val accepted = lab.load()?.complete(runId) == true
                if (!accepted) {
                    // When a reconnected session's LabController did not originate this run, never
                    // leave the UI stranded in COMPLETING with both Run and Stop disabled (R3-ARCH P1-5).
                    state.update { current ->
                        if (current.scriptRunId == runId && current.scriptRunPhase == ScriptRunPhase.COMPLETING) {
                            current.copy(
                                scriptRunPhase = ScriptRunPhase.UNKNOWN,
                                scriptMessage = uiText(Res.string.completed_marker_received_but_cleanup_failed),
                            )
                        } else {
                            current
                        }
                    }
                    return@launch
                }
                clearPendingScriptRun(currentRobotIdentity())
                activeScriptSign.store(null)
                val phase = if (completed) ScriptRunPhase.COMPLETED else ScriptRunPhase.FAILED
                val message =
                    if (completed) uiText(Res.string.script_completed) else uiText(Res.string.script_failed)
                if (!completed) {
                    log(tr(Res.string.script_failed))
                } else {
                    log(tr(Res.string.script_completed))
                }
                state.update { current -> if (current.scriptRunId == runId) current.copy(
                    scriptRunPhase = phase, scriptMessage = message,
                    scriptFinishedAtEpochMillis = clock.now().toEpochMilliseconds()) else current }
            } catch (error: Exception) {
                val message = error.message ?: error::class.simpleName ?: "Unknown error"
                log(tr(Res.string.error_value, message))
                state.update { current -> if (current.scriptRunId == runId) current.copy(
                    scriptRunPhase = ScriptRunPhase.UNKNOWN,
                    scriptMessage = uiText(Res.string.completed_marker_received_but_cleanup_failed)) else current }
            }
        }
    }

    override fun clearLogs() { state.update { it.copy(logs = emptyList(), frames = emptyList()) } }
    override suspend fun pauseConnection() {
        // Cancel chat non-blockingly and tear down robot sockets/actuators FIRST so background
        // pause never waits on chat persistence before releasing robot resources (R2-AGENT-9).
        chat.cancel()
        val toClose = withContext(NonCancellable) {
            sessionLifecycleMutex.withLock {
                val nextRevision = connectionRevision.addAndFetch(1)
                val previous = sessionSlot.exchange(SessionSlot.Empty)
                val identity = identityOf(previous)
                rememberPendingScriptIfUncertain(
                    identity,
                    state.value,
                    uiText(Res.string.connection_closed_robot_state_unknown),
                )
                activeScriptSign.store(null)
                clearLabUiBinding()
                haltRemote()
                videoFrames.resetSession(nextRevision)
                val slotSession = sessionOf(previous)
                val activeSession = session.exchange(null)
                lab.store(null)
                tracking.value = TrackingState()
                vision.value = cn.elonzh.hanppie.robot.vision.VisionState()
                challenge.value = cn.elonzh.hanppie.robot.challenge.ChallengeState()
                gunCooling.value = cn.elonzh.hanppie.robot.remote.GunCoolingState()
                listOfNotNull(slotSession, activeSession?.takeIf { it !== slotSession })
            }
        }
        toClose.forEach { it.close() }
        connectionScope.coroutineContext[Job]?.children?.toList()?.forEach { it.cancelAndJoin() }
        withContext(NonCancellable) {
            sessionLifecycleMutex.withLock {
                detachControllers(preserveNetworkRecovery = true)
                clearAllOperations()
                state.update {
                    val uncertain = it.scriptRunPhase.mayBeExecuting
                    it.copy(
                        connected = false, connectedAddress = null, connecting = false, busy = false,
                        statusMessage = uiText(Res.string.disconnected), battery = null, signalQuality = null,
                        values = emptyList(), gimbal = null, gimbalReceivedAtMillis = null,
                        chassisAttitude = null, chassisReceivedAtMillis = null, wheels = null, wheelsReceivedAtMillis = null,
                        scriptRunPhase = if (uncertain) ScriptRunPhase.UNKNOWN else it.scriptRunPhase,
                        scriptMessage = if (uncertain) uiText(Res.string.connection_closed_robot_state_unknown) else it.scriptMessage,
                    )
                }
            }
        }
        // Bound chat persistence join so a blocked chat write cannot stall foreground resume (R3-AGENT P2-9).
        withTimeoutOrNull(1_500) { chat.cancelAndJoin() }
    }
    override fun close() {
        acceptingWork.store(false)
        connectionRevision.addAndFetch(1)
        val previous = sessionSlot.exchange(SessionSlot.Empty)
        when (previous) {
            is SessionSlot.Active -> previous.lost.store(true)
            is SessionSlot.Connecting -> previous.lost.store(true)
            SessionSlot.Empty -> Unit
        }
        clearLabUiBinding()
        robotFiles.close(); robotAudio.clear(); cameraZoom.clear(); robotCamera.clear(); robotAlbum.clear(); robotHealth.clear(); robotInformation.clear()
        robotFirmware.clear(); robotArm.clear(); robotExtensions.clear(); robotCalibration.clear(); robotAddressing.clear(); robotPower.clear()
        robotMotion.clear(); robotDisplay.clear(); robotWifi.close(); robotSdr.close()
        pushToTalk.close(); audioImporter.close(); modelTester.close(); chat.close()
        val slotSession = when (previous) {
            is SessionSlot.Active -> previous.session
            is SessionSlot.Connecting -> previous.session
            SessionSlot.Empty -> null
        }
        val activeSession = session.exchange(null)
        slotSession?.close()
        if (activeSession != null && activeSession !== slotSession) activeSession.close()
        lab.store(null)
        tracking.value = TrackingState()
        vision.value = cn.elonzh.hanppie.robot.vision.VisionState()
        challenge.value = cn.elonzh.hanppie.robot.challenge.ChallengeState()
        gunCooling.value = cn.elonzh.hanppie.robot.remote.GunCoolingState()
        mediaRequests.close(); ledRequests.close(); mediaScope.cancel(); connectionPreferencesScope.cancel()
        settings.close(); connectionScope.cancel(); scope.cancel()
    }
}

private fun sessionErrorFeedback(message: String): UiText = when (message) {
    "机器人未响应，请检查连接或重试" -> uiText(Res.string.robot_did_not_acknowledge_the_app_session_check_the)
    "连接中断，请重试" -> uiText(Res.string.connection_interrupted_during_initialization)
    "连接超时，已断开" -> uiText(Res.string.no_robot_data_for_5_seconds_connection_lost)
    "扫码配网超时，请重试" -> uiText(Res.string.router_pairing_timed_out)
    else -> uiText(Res.string.error_value, message)
}
