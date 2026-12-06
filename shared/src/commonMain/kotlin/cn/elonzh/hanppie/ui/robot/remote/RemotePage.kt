package cn.elonzh.hanppie.ui.robot.remote

import cn.elonzh.hanppie.robot.challenge.*


import cn.elonzh.hanppie.ui.robot.telemetry.signalQualityLabel
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import cn.elonzh.hanppie.resources.official_ammo_infrared
import cn.elonzh.hanppie.resources.official_ammo_gel
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.elonzh.hanppie.resources.Res
import cn.elonzh.hanppie.resources.back_to_console
import cn.elonzh.hanppie.resources.chassis
import cn.elonzh.hanppie.resources.control_hint_actions_value
import cn.elonzh.hanppie.resources.control_hint_motion_value
import cn.elonzh.hanppie.resources.fire_infrared
import cn.elonzh.hanppie.resources.fire_one_gel_bead
import cn.elonzh.hanppie.resources.gel
import cn.elonzh.hanppie.resources.gimbal
import cn.elonzh.hanppie.resources.ir
import cn.elonzh.hanppie.resources.microphone_preparing
import cn.elonzh.hanppie.resources.not_connected
import cn.elonzh.hanppie.resources.rotate_for_remote
import cn.elonzh.hanppie.resources.sending_talk
import cn.elonzh.hanppie.resources.signal_strength_unknown
import cn.elonzh.hanppie.resources.signal_strength_value
import cn.elonzh.hanppie.resources.stop_script
import cn.elonzh.hanppie.resources.switch_ammo
import cn.elonzh.hanppie.resources.talking
import cn.elonzh.hanppie.resources.value_joystick
import cn.elonzh.hanppie.ui.app.ConsoleController
import cn.elonzh.hanppie.ui.robot.remote.input.*
import kotlin.time.TimeSource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import cn.elonzh.hanppie.ui.robot.device.BatteryIcon
import cn.elonzh.hanppie.resources.recenter_gimbal
import cn.elonzh.hanppie.ui.design.HanppieDesignTokens
import cn.elonzh.hanppie.ui.design.WorkbenchGlyph
import cn.elonzh.hanppie.ui.design.WorkbenchIcon
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.i18n.UiText
import cn.elonzh.hanppie.ui.i18n.uiText
import cn.elonzh.hanppie.ui.robot.camera.CameraRequest
import cn.elonzh.hanppie.ui.robot.camera.CaptureAction
import cn.elonzh.hanppie.ui.robot.camera.cameraStorageStatusText
import cn.elonzh.hanppie.ui.settings.CaptureStorage
import cn.elonzh.hanppie.ui.settings.ControlAction
import cn.elonzh.hanppie.ui.settings.ControlShortcuts
import cn.elonzh.hanppie.ui.settings.edgeAction
import cn.elonzh.hanppie.ui.settings.isHeld
import cn.elonzh.hanppie.ui.settings.supports
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import cn.elonzh.hanppie.resources.arm_control_label
import cn.elonzh.hanppie.resources.camera_capture_recording_badge
import cn.elonzh.hanppie.resources.camera_capture_uncertain
import cn.elonzh.hanppie.resources.camera_zoom_changing
import cn.elonzh.hanppie.resources.camera_zoom_reset
import cn.elonzh.hanppie.resources.close
import cn.elonzh.hanppie.resources.cockpit_tools
import cn.elonzh.hanppie.resources.cockpit_tools_needs_one_x
import cn.elonzh.hanppie.resources.cockpit_waiting_video
import cn.elonzh.hanppie.resources.challenge_not_ready
import cn.elonzh.hanppie.resources.media_local_recording_badge
import cn.elonzh.hanppie.resources.media_sd_photo_saved
import cn.elonzh.hanppie.resources.media_sd_recording_started
import cn.elonzh.hanppie.resources.media_sd_recording_stopped
import cn.elonzh.hanppie.resources.robot_album
import cn.elonzh.hanppie.resources.stop_recording
import cn.elonzh.hanppie.resources.tracking_retry
import cn.elonzh.hanppie.resources.tracking_start_follow
import cn.elonzh.hanppie.resources.tracking_stop
import cn.elonzh.hanppie.ui.app.PlatformBackHandler
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable internal expect fun RemoteOrientation(onBack: (() -> Unit)?)

@Composable internal expect fun RobotVideo(model: ConsoleController, controls: RemoteMediaController, modifier: Modifier)

private enum class CockpitOverlay { ZOOM, TOOLS }

@Composable
internal fun RemotePage(
    model: ConsoleController,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    onPushToTalkStart: (() -> Unit)? = null,
    onPushToTalkStop: (() -> Unit)? = null,
    mediaControls: RemoteMediaController = remember { RemoteMediaController() },
    videoContent: (@Composable () -> Unit)? = null,
    inputEnabled: Boolean = true,
    navigationEnabled: Boolean = inputEnabled,
    manageSession: Boolean = true,
    onAlbum: (() -> Unit)? = null,
    onHealth: (() -> Unit)? = null,
    challengeSoundFactory: () -> ChallengeSoundPlayer = ::createChallengeSoundPlayer,
) {
    RemoteOrientation(onBack)
    var keyboardHints by remember { mutableStateOf(false) }
    val visionOcclusions = remember { mutableStateMapOf<String, Rect>() }
    var surfaceOrigin by remember { mutableStateOf(Offset.Zero) }
    fun reserveVisionSpace(id: String) = Modifier.onGloballyPositioned { visionOcclusions[id] = it.boundsInRoot() }
    val colors = MiuixTheme.colorScheme
    val connected by model.state.collectAsState()
    val remoteEnabled by model.remoteEnabled.collectAsState()
    val tracking by model.tracking.collectAsState()
    val vision by model.vision.collectAsState()
    val challenge by model.challenge.collectAsState()
    val gunCooling by model.gunCooling.collectAsState()
    var challengeChoosing by remember { mutableStateOf(false) }
    var challengeSoundEnabled by remember { mutableStateOf(true) }
    val display by model.displaySettings.collectAsState()
    val displayDevice by model.robotDisplay.state.collectAsState()
    val zoom by model.cameraZoom.state.collectAsState()
    val arm by model.robotArm.state.collectAsState()
    var armMode by remember(arm.connection) { mutableStateOf(false) }
    val hasArmControls = arm.task.armOnline || arm.task.clawOnline
    val mediaSettings by model.mediaSettings.collectAsState()
    val videoResolution = mediaSettings.videoResolution
    val captureStorage = mediaSettings.captureStorage
    val cameraState by model.robotCamera.state.collectAsState()
    val onboardRecording = cameraState.storage?.recording == true
    var sdNotice by remember(connected.connectedAddress, cameraState.connection) { mutableStateOf<UiText?>(null) }
    var sdNoticeDanger by remember(connected.connectedAddress, cameraState.connection) { mutableStateOf(false) }
    var sdAllowForceStop by remember(connected.connectedAddress, cameraState.connection) { mutableStateOf(false) }
    var seenCapture by remember(cameraState.connection) { mutableStateOf(cameraState.capture) }
    LaunchedEffect(cameraState.connection, cameraState.capture) {
        val next = cameraState.capture
        if (next == seenCapture) return@LaunchedEffect
        seenCapture = next
        when (next) {
            is CameraRequest.Value -> {
                sdNoticeDanger = false
                sdAllowForceStop = false
                sdNotice = uiText(when (next.value) {
                    CaptureAction.PHOTO -> Res.string.media_sd_photo_saved
                    CaptureAction.START_RECORDING -> Res.string.media_sd_recording_started
                    CaptureAction.STOP_RECORDING -> Res.string.media_sd_recording_stopped
                })
            }
            is CameraRequest.Failed -> {
                sdNotice = next.message
                sdNoticeDanger = true
                sdAllowForceStop = cameraState.storage == null || cameraState.storage?.recording == true ||
                    next.message.resource == Res.string.camera_capture_uncertain
            }
            CameraRequest.Idle, CameraRequest.Loading -> Unit
        }
    }
    LaunchedEffect(onboardRecording, cameraState.lastCaptureAction) {
        if (onboardRecording && cameraState.lastCaptureAction != CaptureAction.STOP_RECORDING) {
            sdAllowForceStop = false
            if (sdNoticeDanger) sdNotice = null
        } else if (!onboardRecording && cameraState.lastCaptureAction == CaptureAction.STOP_RECORDING) {
            sdAllowForceStop = false
            if (sdNoticeDanger) sdNotice = null
        }
    }
    LaunchedEffect(sdNotice) {
        if (sdNotice != null) {
            delay(3_000)
            sdNotice = null
        }
    }
    fun triggerPhoto() {
        val currentConnected = model.state.value.connected
        val currentStorage = model.mediaSettings.value.captureStorage
        val currentCamera = model.robotCamera.state.value
        val currentZoomBusy = model.cameraZoom.state.value.busy
        if (currentStorage == CaptureStorage.ROBOT_SD) {
            mediaControls.notice(null)
            if (currentZoomBusy) {
                sdNotice = uiText(Res.string.camera_zoom_changing); sdNoticeDanger = false; sdAllowForceStop = false
                return
            }
            val storage = currentCamera.storage.takeIf { currentConnected }
            if (storage?.canCapture == true) {
                sdNotice = null; sdAllowForceStop = false
                model.robotCamera.capture(CaptureAction.PHOTO)
            } else {
                sdNotice = uiText(cameraStorageStatusText(currentConnected, storage))
                sdNoticeDanger = storage != null
                sdAllowForceStop = false
            }
        } else {
            sdNotice = null; sdAllowForceStop = false
            mediaControls.takePhoto()
        }
    }
    fun triggerRecord() {
        val currentConnected = model.state.value.connected
        val currentStorage = model.mediaSettings.value.captureStorage
        val currentCamera = model.robotCamera.state.value
        val currentZoomBusy = model.cameraZoom.state.value.busy
        val currentOnboardRecording = currentCamera.storage?.recording == true
        if (currentOnboardRecording || sdAllowForceStop) {
            mediaControls.notice(null)
            sdNotice = null; sdAllowForceStop = false
            model.robotCamera.capture(CaptureAction.STOP_RECORDING)
        } else if (currentStorage == CaptureStorage.ROBOT_SD) {
            mediaControls.notice(null)
            if (currentZoomBusy) {
                sdNotice = uiText(Res.string.camera_zoom_changing); sdNoticeDanger = false; sdAllowForceStop = false
                return
            }
            val storage = currentCamera.storage.takeIf { currentConnected }
            if (storage?.canCapture == true) {
                sdNotice = null; sdAllowForceStop = false
                model.robotCamera.capture(CaptureAction.START_RECORDING)
            } else {
                sdNotice = uiText(cameraStorageStatusText(currentConnected, storage))
                sdNoticeDanger = storage != null
                sdAllowForceStop = false
            }
        } else {
            sdNotice = null; sdAllowForceStop = false
            mediaControls.toggleRecording()
        }
    }
    var overlay by remember(connected.connectedAddress, model.currentConnectionRevision) { mutableStateOf<CockpitOverlay?>(null) }
    var toolError by remember(connected.connectedAddress) { mutableStateOf<UiText?>(null) }
    val controlsPaused = challengeChoosing
    val manualActionsEnabled = !tracking.blocksManualControl && !vision.blocksManualControl && !challenge.blocksControl && !controlsPaused && !armMode
    fun closeOverlay() { overlay = null; toolError = null }
    LaunchedEffect(connected.connected) { if (!connected.connected) closeOverlay() }
    PlatformBackHandler(overlay != null || challengeChoosing) {
        if (challengeChoosing) challengeChoosing = false else closeOverlay()
    }
    var videoFresh by remember { mutableStateOf(false) }
    val foreground by model.foregroundState.collectAsState()
    val windowActive by model.windowActive.collectAsState()
    val activeWindow = foreground && windowActive
    val enabled = remoteEnabled && inputEnabled && activeWindow
    val preferredGelSelected by model.gelSelected.collectAsState()
    val gelSelected = challenge.firing?.let { it == ChallengeFiring.GEL } ?: preferredGelSelected
    val gear by model.driveGear.collectAsState()
    val control by model.controlSettings.collectAsState()
    val gyroFactory = LocalAimGyroscope.current
    val gyroSource = remember(gyroFactory) { gyroFactory() }
    val aimClock = remember { TimeSource.Monotonic.markNow() }
    val aimInput = remember(model, gyroSource) { GimbalAimInput(gyroSource,
        nowMillis = { aimClock.elapsedNow().inWholeMilliseconds }, controlRevision = { model.remoteInputRevision }) }
    val aimState by aimInput.state.collectAsState()
    val inputLifecycle = LocalLifecycleOwner.current.lifecycle
    val inputLifecycleState by inputLifecycle.currentStateAsState()
    val talk by model.pushToTalk.state.collectAsState()
    var talkPresses by remember { mutableStateOf(emptySet<String>()) }
    fun talkPress(source: String, pressed: Boolean) {
        val previous = talkPresses
        talkPresses = if (pressed) previous + source else previous - source
        if (previous.isEmpty() && talkPresses.isNotEmpty()) (onPushToTalkStart ?: model::beginPushToTalk)()
        else if (previous.isNotEmpty() && talkPresses.isEmpty()) (onPushToTalkStop ?: model::endPushToTalk)()
    }
    fun cancelTalk(source: String) {
        val previous = talkPresses
        talkPresses = previous - source
        if (previous.isNotEmpty() && talkPresses.isEmpty()) model.pushToTalk.cancel()
    }
    fun releaseTalk() { talkPresses = emptySet(); (onPushToTalkStop ?: model::endPushToTalk)() }
    val mediaState by mediaControls.state.collectAsState()
    var localRecordingSeconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(mediaState.recording) {
        localRecordingSeconds = 0
        if (!mediaState.recording) return@LaunchedEffect
        val startedAt = TimeSource.Monotonic.markNow()
        while (true) {
            delay(250)
            localRecordingSeconds = startedAt.elapsedNow().inWholeSeconds.toInt()
        }
    }
    var left by remember { mutableStateOf(Offset.Zero) }
    var right by remember { mutableStateOf(Offset.Zero) }
    var pageFocused by remember { mutableStateOf(false) }
    var keys by remember { mutableStateOf(setOf<Key>()) }
    var physicalKeys by remember { mutableStateOf(setOf<Key>()) }
    var suppressedKeys by remember { mutableStateOf(setOf<Key>()) }
    var firePointerHeld by remember { mutableStateOf(false) }
    val pressureMode = LocalPressureTouchAvailable.current() && control.pressureFire
    val pressureAllowed = pressureMode && overlay == null && enabled && pageFocused && videoFresh && manualActionsEnabled &&
        !gunCooling.ownsCooling && !connected.busy && inputLifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    val pressureInput = remember(model, pressureAllowed, control.pressureFireSensitivity) { PressureFireInput(control.pressureFireSensitivity) }
    val currentPressureAllowed by rememberUpdatedState(pressureAllowed)
    val focus = remember { FocusRequester() }
    val currentArmMode by rememberUpdatedState(armMode)
    val currentLeft by rememberUpdatedState(left)
    val currentRight by rememberUpdatedState(right)
    val currentKeys by rememberUpdatedState(keys)
    val currentGear by rememberUpdatedState(gear)
    val currentControl by rememberUpdatedState(control)
    val currentMotionBlocked by rememberUpdatedState(challenge.blocksControl || controlsPaused)
    val ledState = remoteLedState(enabled, mediaState.recording || onboardRecording, talk.active)
    LaunchedEffect(connected.connected, ledState, control.remoteLeds) {
        if (connected.connected) model.setRemoteLed(control.remoteLeds.color(ledState))
    }
    DisposableEffect(model) { onDispose {
        model.cameraZoom.cancelTransition()
        aimInput.stop()
        model.robotArm.stopControl()
        model.stopFiring()
        releaseTalk()
        model.setRemoteLed(null)
        if (manageSession) { model.leaveRemote(); model.stopMedia() }
    } }
    DisposableEffect(aimInput) { onDispose { aimInput.close() } }
    DisposableEffect(pressureInput) { onDispose { pressureInput.retire() } }
    LaunchedEffect(enabled, activeWindow, armMode, challenge.blocksControl, controlsPaused) {
        if (!enabled || !activeWindow || armMode || challenge.blocksControl || controlsPaused) {
            suppressedKeys = suppressedKeys + physicalKeys
            model.pushToTalk.cancel()
            releaseTalk()
        }
    }
    DisposableEffect(aimInput, inputLifecycle, pressureInput, pressureMode) {
        val observer = LifecycleEventObserver { _, event ->
            if (event in listOf(Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP)) model.cameraZoom.cancelTransition()
            if (event in listOf(Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP) && (pressureMode || aimInput.state.value.active || model.challenge.value.ownsRound)) {
                aimInput.stop()
                suppressedKeys = suppressedKeys + physicalKeys
                keys = emptySet(); left = Offset.Zero; right = Offset.Zero; firePointerHeld = false; pressureInput.retire()
                model.clearRemoteInputs()
            }
        }
        inputLifecycle.addObserver(observer)
        onDispose { inputLifecycle.removeObserver(observer) }
    }
    var appliedSensitivities by remember { mutableStateOf(control.inputSensitivities) }
    LaunchedEffect(control.inputSensitivities) {
        if (appliedSensitivities == control.inputSensitivities) return@LaunchedEffect
        appliedSensitivities = control.inputSensitivities
        suppressedKeys = suppressedKeys + physicalKeys
        keys = emptySet(); left = Offset.Zero; right = Offset.Zero; firePointerHeld = false; pressureInput.retire()
        model.clearRemoteInputs()
    }
    LaunchedEffect(control.aimInput) { aimInput.stop(); right = Offset.Zero; model.stopFiring() }
    LaunchedEffect(hasArmControls) {
        if (!hasArmControls && armMode) { armMode = false; model.clearRemoteInputs(); keys = emptySet(); left = Offset.Zero; right = Offset.Zero }
    }
    LaunchedEffect(enabled, connected.connectedAddress) {
        while (enabled) {
            videoFresh = model.videoFrames.isFresh(connected.connectedAddress, model.currentConnectionRevision)
            delay(100)
        }
        videoFresh = false
    }
    LaunchedEffect(tracking.active, enabled) {
        while (tracking.active) {
            if (!enabled || !model.videoFrames.isFresh(connected.connectedAddress, model.currentConnectionRevision)) {
                model.stopObjectTracking()
                break
            }
            delay(100)
        }
    }
    LaunchedEffect(vision.ownsPipeline, enabled) {
        while (vision.ownsPipeline) {
            if (!enabled || !model.videoFrames.isFresh(connected.connectedAddress, model.currentConnectionRevision)) {
                model.stopVision()
                break
            }
            delay(100)
        }
    }
    LaunchedEffect(vision.phase, vision.mode) {
        if (vision.mode == cn.elonzh.hanppie.robot.vision.VisionMode.ROBOT_AIM &&
            vision.phase != cn.elonzh.hanppie.robot.vision.VisionPhase.OFF) {
            keys = emptySet(); left = Offset.Zero; right = Offset.Zero; firePointerHeld = false; pressureInput.retire()
            model.stopFiring()
        }
    }
    LaunchedEffect(challenge.blocksControl, challengeChoosing) {
        if (challenge.blocksControl || challengeChoosing) {
            aimInput.stop()
            suppressedKeys = suppressedKeys + physicalKeys
            keys = emptySet(); left = Offset.Zero; right = Offset.Zero; firePointerHeld = false; pressureInput.retire(); keyboardHints = false
            model.stopFiring(); model.drive(0.0, 0.0, 0.0, 0.0, 0.0)
        }
    }
    LaunchedEffect(gunCooling.ownsCooling) {
        if (gunCooling.ownsCooling) {
            aimInput.stop()
            suppressedKeys = suppressedKeys + physicalKeys
            keys = emptySet(); left = Offset.Zero; right = Offset.Zero; firePointerHeld = false; pressureInput.retire()
            model.stopFiring(); model.drive(0.0, 0.0, 0.0, 0.0, 0.0)
        }
    }
    LaunchedEffect(challenge.ownsRound, enabled) {
        while (model.challenge.value.ownsRound) {
            if (!enabled || !model.videoFrames.isFresh(connected.connectedAddress, model.currentConnectionRevision)) { model.stopChallenge(); break }
            delay(100)
        }
    }
    LaunchedEffect(enabled) { if (!enabled) challengeChoosing = false }
    LaunchedEffect(enabled, videoFresh, zoom.busy) {
        if (zoom.busy && (!enabled || !videoFresh)) model.cameraZoom.cancelTransition()
    }
    LaunchedEffect(enabled, challengeChoosing, challenge.phase) {
        if (enabled && !challengeChoosing && challenge.phase != ChallengePhase.RESULT) {
            androidx.compose.runtime.withFrameNanos { }
            focus.requestFocus()
        }
    }
    var wasEnabled by remember { mutableStateOf(false) }
    LaunchedEffect(enabled) {
        if (enabled) {
            wasEnabled = true
            focus.requestFocus()
        } else {
            // Suppress all currently held keys and cancel gimbal centering BEFORE zeroing so stale video
            // revokes mechanical velocity immediately and never replays held keys on recovery (R3-UI P1-1, P1-2).
            suppressedKeys = suppressedKeys + physicalKeys
            keys = emptySet(); left = Offset.Zero; right = Offset.Zero; firePointerHeld = false
            pressureInput.retire(); model.robotArm.stopControl(); model.stopFiring()
            if (wasEnabled || remoteEnabled) model.clearRemoteInputs()
        }
    }
    LaunchedEffect(enabled) {
        while (enabled) {
            if (currentMotionBlocked) { model.drive(0.0, 0.0, 0.0, 0.0, 0.0); delay(50); continue }
            if (currentArmMode) { model.drive(0.0, 0.0, 0.0, 0.0, 0.0); delay(50); continue }
            val shortcuts = currentControl.shortcuts
            val shiftHeld = Key.ShiftLeft in currentKeys || Key.ShiftRight in currentKeys
            fun axis(positive: ControlAction, negative: ControlAction) =
                (if (shortcuts.isHeld(positive, currentKeys, shiftHeld)) 1 else 0) -
                    (if (shortcuts.isHeld(negative, currentKeys, shiftHeld)) 1 else 0)
            val sensitivity = currentControl.inputSensitivities
            val translation = DriveSpeed.translation(
                sensitivity.combine(cn.elonzh.hanppie.ui.settings.InputAxis.FORWARD, -currentLeft.y.toDouble(), axis(ControlAction.Forward, ControlAction.Backward).toDouble()),
                sensitivity.combine(cn.elonzh.hanppie.ui.settings.InputAxis.LATERAL, currentLeft.x.toDouble(), axis(ControlAction.StrafeRight, ControlAction.StrafeLeft).toDouble()),
                currentGear, currentControl)
            val rotation = axis(ControlAction.RotateClockwise, ControlAction.RotateCounterclockwise) *
                DriveSpeed.rotation(currentGear, currentControl)
            val aim = aimInput.frame(currentControl.aimInput, currentControl.gimbalSpeed)
            val limit = currentControl.gimbalSpeed.toDouble()
            model.drive(translation.first, translation.second, rotation,
                (sensitivity.combine(cn.elonzh.hanppie.ui.settings.InputAxis.PITCH, -currentRight.y.toDouble(), axis(ControlAction.GimbalUp, ControlAction.GimbalDown).toDouble()) * limit + aim.pitch).coerceIn(-limit, limit),
                (sensitivity.combine(cn.elonzh.hanppie.ui.settings.InputAxis.YAW, currentRight.x.toDouble(), axis(ControlAction.GimbalRight, ControlAction.GimbalLeft).toDouble()) * limit + aim.yaw).coerceIn(-limit, limit))
            delay(50)
        }
    }
    val currentShiftHeld = Key.ShiftLeft in currentKeys || Key.ShiftRight in currentKeys
    val fireKeyHeld = currentControl.shortcuts.isHeld(ControlAction.Fire, currentKeys, currentShiftHeld)
    val canFire = enabled && manualActionsEnabled && !gunCooling.ownsCooling && !connected.busy
    val shouldFire = canFire &&
        (fireKeyHeld || firePointerHeld || (pressureAllowed && pressureInput.isHeld(model.remoteInputRevision)))
    LaunchedEffect(shouldFire) {
        if (shouldFire) model.startFiring() else model.stopFiring()
    }
    BoxWithConstraints(modifier.fillMaxSize().testTag("remote-surface").background(if (videoContent == null) colors.background else Color.Transparent)
        .pointerInput(pressureInput) {
            try {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (currentPressureAllowed && pageFocused && inputLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                            model.isForeground && model.videoFrames.isFresh(model.state.value.connectedAddress, model.currentConnectionRevision))
                            pressureInput.update(event.changes.mapNotNull(::pressureContact), model.remoteInputRevision)
                        else pressureInput.retire()
                    }
                }
            } finally { pressureInput.retire() }
        }.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Final)
                if (event.changes.any { it.changedToUpIgnoreConsumed() && !it.isConsumed }) {
                    keyboardHints = false
                    focus.requestFocus()
                }
            }
        }
    }.focusRequester(focus).onFocusChanged {
        pageFocused = it.hasFocus
        if (!it.hasFocus) {
            aimInput.stop()
            suppressedKeys = suppressedKeys + physicalKeys
            keys = emptySet(); left = Offset.Zero; right = Offset.Zero; firePointerHeld = false; pressureInput.retire()
            model.robotArm.stopControl()
            model.stopFiring()
            model.pushToTalk.cancel()
            releaseTalk()
            if (wasEnabled || remoteEnabled) model.clearRemoteInputs()
        }
    }.onPreviewKeyEvent {
        val freshDown = it.type == KeyEventType.KeyDown && it.key !in physicalKeys
        val awaitingRelease = it.key in suppressedKeys
        if (it.type == KeyEventType.KeyUp) { physicalKeys = physicalKeys - it.key; suppressedKeys = suppressedKeys - it.key }
        else if (it.type == KeyEventType.KeyDown) physicalKeys = physicalKeys + it.key
        if (awaitingRelease) return@onPreviewKeyEvent true
        if (it.key == Key.Escape && (overlay != null || challengeChoosing)) {
            if (it.type == KeyEventType.KeyDown) {
                suppressedKeys = suppressedKeys + it.key
                if (challengeChoosing) challengeChoosing = false else closeOverlay()
                focus.requestFocus()
            }
            return@onPreviewKeyEvent true
        }
        val frameExpired = model.videoFrames.hasAnyFrame(connected.connectedAddress, model.currentConnectionRevision) &&
            !model.videoFrames.isFresh(connected.connectedAddress, model.currentConnectionRevision)
        if (!inputEnabled || !activeWindow || !enabled || frameExpired) {
            if (it.type == KeyEventType.KeyDown && control.shortcuts.supports(it.key) && it.key != Key.Escape) {
                suppressedKeys = suppressedKeys + it.key
            }
            return@onPreviewKeyEvent false
        }
        if (it.key == Key.Escape && aimState.active) {
            if (it.type == KeyEventType.KeyDown) {
                aimInput.stop(); suppressedKeys = suppressedKeys + physicalKeys
                keys = emptySet(); left = Offset.Zero; right = Offset.Zero; firePointerHeld = false; pressureInput.retire()
                model.clearRemoteInputs(); focus.requestFocus()
            }
            return@onPreviewKeyEvent true
        }
        if (armMode) {
            if (it.key == Key.Escape) {
                if (it.type == KeyEventType.KeyDown) {
                    suppressedKeys = suppressedKeys + physicalKeys
                    model.clearRemoteInputs(); armMode = false; keys = emptySet(); focus.requestFocus()
                }
                return@onPreviewKeyEvent true
            }
            return@onPreviewKeyEvent false
        }
        val supported = control.shortcuts.supports(it.key)
        if (((challenge.blocksControl || controlsPaused) && supported && it.key != Key.Escape) ||
            (gunCooling.ownsCooling && control.shortcuts[ControlAction.Fire].key.matches(it.key))) {
            if (it.type == KeyEventType.KeyDown) suppressedKeys = suppressedKeys + it.key
            return@onPreviewKeyEvent true
        }
        if (supported && enabled && it.type == KeyEventType.KeyDown) {
            keyboardHints = true
            left = Offset.Zero; right = Offset.Zero; firePointerHeld = false; pressureInput.retire()
        }
        if (supported) {
            if (it.type == KeyEventType.KeyUp) {
                if (control.shortcuts[ControlAction.PushToTalk].key.matches(it.key))
                    talkPress("keyboard", false)
                keys = keys - it.key
            }
            else if (it.type == KeyEventType.KeyDown) {
                if (it.key !in keys) when (control.shortcuts.edgeAction(it.key,
                        it.isShiftPressed || Key.ShiftLeft in keys || Key.ShiftRight in keys)) {
                    ControlAction.Fire -> Unit
                    ControlAction.SwitchAmmo -> model.switchAmmo()
                    ControlAction.Photo -> if (enabled) triggerPhoto()
                    ControlAction.Recording -> if (enabled) triggerRecord()
                    ControlAction.PushToTalk -> if (enabled && freshDown) talkPress("keyboard", true)
                    ControlAction.RobotMicrophone -> if (enabled) mediaControls.toggleRobotMicrophone()
                    ControlAction.Gear1 -> model.selectGear(1)
                    ControlAction.Gear2 -> model.selectGear(2)
                    ControlAction.Gear3 -> model.selectGear(3)
                    ControlAction.Gear4 -> model.selectGear(4)
                    ControlAction.Gear5 -> model.selectGear(5)
                    ControlAction.Stop -> if (onBack != null) onBack() else model.haltRemote()
                    else -> Unit
                }
                if (it.key == Key.Escape && control.shortcuts.edgeAction(it.key, it.isShiftPressed) != ControlAction.Stop)
                    if (onBack != null) onBack() else model.haltRemote()
                keys = keys + it.key
            }
        }
        supported
    }.focusable().onGloballyPositioned { surfaceOrigin = it.positionInRoot() }) {
        val landscapeReady = maxWidth >= maxHeight
        LaunchedEffect(enabled, activeWindow, connected.connectedAddress, connected.busy, landscapeReady,
            manualActionsEnabled, vision.ownsGimbal, pageFocused) {
            if (!enabled || !activeWindow || connected.busy || !landscapeReady || !manualActionsEnabled || vision.ownsGimbal || !pageFocused)
                aimInput.stop()
        }
        LaunchedEffect(landscapeReady) { if (!landscapeReady) { firePointerHeld = false; pressureInput.retire(); model.stopFiring(); model.haltRemote() } }
        LaunchedEffect(landscapeReady, activeWindow, connected.connected) {
            keys = emptySet(); left = Offset.Zero; right = Offset.Zero; firePointerHeld = false; pressureInput.retire(); model.stopFiring()
            if (landscapeReady && activeWindow) focus.requestFocus()
        }
        LaunchedEffect(landscapeReady, activeWindow, pageFocused, connected.connected, inputEnabled) {
            if (manageSession && inputEnabled && landscapeReady && activeWindow && pageFocused && connected.connected) {
                snapshotFlow { connected.busy }.first { !it }
                if (!model.remoteEnabled.value) model.enableRemote()
            }
        }
        if (videoContent == null) RobotVideo(model, mediaControls, Modifier.fillMaxSize()) else videoContent()
        if (tracking.active && videoFresh) ObjectTrackingTargets(tracking, videoResolution.width, videoResolution.height,
            enabled && !controlsPaused,
            { x, y -> model.selectTrackingTarget(x, y); focus.requestFocus() },
            { model.confirmObjectTracking(); focus.requestFocus() },
            { model.stopObjectTracking(); focus.requestFocus() }, display.fillVideo)
        if (vision.phase == cn.elonzh.hanppie.robot.vision.VisionPhase.ACTIVE && videoFresh)
            VisionTargets(vision, videoResolution.width, videoResolution.height, visionOcclusions.filterKeys {
                it !in listOf("left", "right", "ammo") || !keyboardHints && !armMode
            }.values.map { it.translate(-surfaceOrigin) }, fillVideo = display.fillVideo)
        if (!tracking.blocksManualControl && !armMode) {
            val density = androidx.compose.ui.platform.LocalDensity.current
            val viewport = VideoViewport.forImage(with(density) { maxWidth.toPx() }, with(density) { maxHeight.toPx() },
                videoResolution.width, videoResolution.height, display.fillVideo)
            val offset = viewport.sightOffset(if (challenge.ownsRound) challenge.sight else displayDevice.sight?.zoomOut, zoom.hundredths ?: 100)
            RemoteCrosshair(model, Modifier.align(Alignment.Center).offset {
                androidx.compose.ui.unit.IntOffset(offset.x.toInt(), offset.y.toInt())
            })
        }
        ChallengeFeedback(challenge, vision, videoResolution.width, videoResolution.height,
            display.fillVideo, enabled && videoFresh, challengeSoundEnabled, challengeSoundFactory)
        BoxWithConstraints(Modifier.fillMaxSize().displayCutoutPadding()) hud@{
        val hudWidth = maxWidth
        val hudHeight = maxHeight
        val compactHeight = hudHeight < HanppieDesignTokens.CompactHeightBreakpoint
        val edgeTop = if (compactHeight) 6.dp else HanppieDesignTokens.RemoteEdgePadding
        val edgeHorizontal = if (compactHeight) 10.dp else HanppieDesignTokens.RemoteEdgePadding
        val edgeBottom = if (compactHeight) 20.dp else 32.dp
        val topControlSpacing = if (compactHeight) 2.dp else 6.dp
        val taskTop = edgeTop + HanppieDesignTokens.TouchTarget + 6.dp
        val toolbarEnabled = connected.connected && activeWindow && navigationEnabled
        val canZoom = manualActionsEnabled && !vision.ownsPipeline && !challenge.ownsRound && enabled && videoFresh && !connected.busy
        val toolsNeedReset = zoom.requiresOneX
        val canStartTool = enabled && videoFresh && !connected.busy && !zoom.busy && !toolsNeedReset
        val toolsActive = vision.phase !in listOf(cn.elonzh.hanppie.robot.vision.VisionPhase.OFF,
            cn.elonzh.hanppie.robot.vision.VisionPhase.CLOSED) || tracking.phase != cn.elonzh.hanppie.robot.tracking.TrackingPhase.OFF
        val canOpenTools = toolbarEnabled && !armMode && !challenge.ownsRound && !challengeChoosing
        fun openOverlay(next: CockpitOverlay) {
            if (overlay == next) { closeOverlay(); return }
            toolError = null
            overlay = next
        }
        LaunchedEffect(mediaState.noticeId, mediaState.notice) {
            if (mediaState.notice != null) { delay(3_000); mediaControls.notice(null) }
        }
        LaunchedEffect(toolError) {
            if (toolError != null && overlay != CockpitOverlay.TOOLS) { delay(3_500); toolError = null }
        }
        RemoteTopBar(
            modifier = Modifier.align(Alignment.TopCenter).padding(horizontal = edgeHorizontal).padding(top = edgeTop)
                .fillMaxWidth().testTag("remote-toolbar").then(reserveVisionSpace("toolbar")),
            availableWidth = (hudWidth - edgeHorizontal * 2).coerceAtLeast(0.dp),
            gap = topControlSpacing,
            left = {
                Row(horizontalArrangement = Arrangement.spacedBy(topControlSpacing), verticalAlignment = Alignment.CenterVertically) {
                    onBack?.let { back -> HudIconButton(tr(Res.string.back_to_console), WorkbenchGlyph.BACK,
                        enabled = navigationEnabled && activeWindow, action = back) }
                    if (connected.canStop) HudIconButton(tr(Res.string.stop_script), WorkbenchGlyph.STOP, enabled = inputEnabled && activeWindow, action = model::stop)
                    if (!armMode && overlay != CockpitOverlay.TOOLS) {
                        if (tracking.phase == cn.elonzh.hanppie.robot.tracking.TrackingPhase.TARGET_READY) {
                            HudIconButton(tr(Res.string.tracking_start_follow), WorkbenchGlyph.PLAY,
                                enabled = canStartTool || tracking.active, selected = true,
                                modifier = Modifier.testTag("tracking-confirm")) {
                                model.confirmObjectTracking(); focus.requestFocus()
                            }
                        }
                        if (tracking.blocksManualControl) {
                            HudIconButton(tr(Res.string.tracking_stop), WorkbenchGlyph.RECORD_STOP,
                                enabled = tracking.phase != cn.elonzh.hanppie.robot.tracking.TrackingPhase.STOPPING,
                                modifier = Modifier.testTag("tracking-stop")) {
                                model.stopObjectTracking(); focus.requestFocus()
                            }
                        } else if (tracking.phase == cn.elonzh.hanppie.robot.tracking.TrackingPhase.ERROR) {
                            HudIconButton(tr(Res.string.tracking_retry), WorkbenchGlyph.REFRESH,
                                enabled = canStartTool,
                                modifier = Modifier.testTag("tracking-start")) {
                                aimInput.stop()
                                keys = emptySet(); left = Offset.Zero; right = Offset.Zero; firePointerHeld = false; pressureInput.retire()
                                toolError = model.startObjectTracking()
                                focus.requestFocus()
                            }
                            HudIconButton(tr(Res.string.close), WorkbenchGlyph.CLOSE,
                                enabled = true,
                                modifier = Modifier.testTag("tracking-dismiss")) {
                                model.stopObjectTracking(); focus.requestFocus()
                            }
                        }
                    }
                    if (toolbarEnabled && onHealth != null) cn.elonzh.hanppie.ui.robot.device.RobotHealthAlertButton(
                        model, onHealth, pillHeight = HanppieDesignTokens.RemoteHudVisualHeight)
                    if (hasArmControls) HudIconButton(tr(Res.string.arm_control_label), WorkbenchGlyph.ROBOT_ARM, selected = armMode,
                        modifier = Modifier.testTag("remote-arm-toggle").semantics { selected = armMode },
                        enabled = enabled && !tracking.blocksManualControl && !vision.ownsPipeline && !challenge.ownsRound && !controlsPaused && !connected.busy) {
                        aimInput.stop()
                        keys = emptySet(); left = Offset.Zero; right = Offset.Zero; firePointerHeld = false; pressureInput.retire(); keyboardHints = false
                        suppressedKeys = suppressedKeys + physicalKeys
                        model.clearRemoteInputs(); closeOverlay(); armMode = !armMode; focus.requestFocus()
                    }
                }
            },
            center = {
                val visualHeight = HanppieDesignTokens.RemoteHudVisualHeight
                val lowBattery = connected.connected && connected.battery?.let { it <= 20 } == true
                val batteryInk = if (lowBattery) HanppieDesignTokens.RemoteHudDanger else HanppieDesignTokens.RemoteHudContent
                val hudDensity = LocalDensity.current
                val hudTextMeasurer = androidx.compose.ui.text.rememberTextMeasurer()
                val batteryStyle = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.sp, fontFeatureSettings = "tnum")
                val fixedBatteryWidth = remember(batteryStyle, hudDensity) {
                    val maxPx = hudTextMeasurer.measure("100%", style = batteryStyle, maxLines = 1).size.width
                    with(hudDensity) { maxPx.toDp() } + 2.dp
                }
                Row(
                    Modifier.heightIn(min = HanppieDesignTokens.TouchTarget)
                        .drawBehind {
                            val h = visualHeight.toPx()
                            val vInset = ((size.height - h) / 2f).coerceAtLeast(0f)
                            val corner = CornerRadius(h / 2f)
                            val pillSize = Size(size.width, h)
                            drawRoundRect(
                                HanppieDesignTokens.RemoteHudSurface.copy(alpha = HanppieDesignTokens.RemoteHudAlpha),
                                topLeft = Offset(0f, vInset),
                                size = pillSize,
                                cornerRadius = corner,
                            )
                            drawRoundRect(
                                HanppieDesignTokens.RemoteHudBorder,
                                topLeft = Offset(0f, vInset),
                                size = pillSize,
                                cornerRadius = corner,
                                style = Stroke(1.dp.toPx()),
                            )
                        }
                        .padding(horizontal = 14.dp)
                        .testTag("remote-telemetry"),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        BatteryIcon(connected.battery, batteryInk, Modifier.size(19.dp))
                        Text(
                            if (connected.connected) "${connected.battery ?: "—"}%" else "—",
                            modifier = Modifier.width(fixedBatteryWidth),
                            maxLines = 1,
                            softWrap = false,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            color = batteryInk,
                            style = batteryStyle,
                        )
                    }
                    Box(Modifier.width(1.dp).height(12.dp).background(Color.White.copy(alpha = 0.16f)))
                    SignalIndicator(connected.signalQuality)
                    Box(Modifier.width(1.dp).height(12.dp).background(Color.White.copy(alpha = 0.16f)))
                    val canRecenter = enabled && manualActionsEnabled && !vision.ownsGimbal && connected.gimbal != null
                    if (display.showGimbalAngle) HeadingIndicator(connected.gimbal?.yawDegrees, Modifier.sizeIn(minHeight = 48.dp)
                        .testTag("recenter-gimbal").clickable(enabled = canRecenter, role = Role.Button, onClickLabel = tr(Res.string.recenter_gimbal)) {
                            model.recenterGimbal(); focus.requestFocus()
                        })
                    else HudIconButton(tr(Res.string.recenter_gimbal), WorkbenchGlyph.RECENTER_GIMBAL, enabled = canRecenter) {
                        model.recenterGimbal(); focus.requestFocus()
                    }
                }
            },
            right = {
                Row(horizontalArrangement = Arrangement.spacedBy(topControlSpacing), verticalAlignment = Alignment.CenterVertically) {
                    RemoteMediaHud(
                        controls = mediaControls,
                        enabled = toolbarEnabled && !challenge.ownsRound && !challengeChoosing,
                        storage = captureStorage,
                        camera = cameraState,
                        localRecordingSeconds = localRecordingSeconds,
                        forceStopOnboard = sdAllowForceStop,
                        onPhoto = { triggerPhoto() },
                        onRecord = { triggerRecord() },
                        spacing = topControlSpacing,
                    )
                    CameraZoomButton(zoom, toolbarEnabled && !armMode && !challenge.ownsRound && !challengeChoosing,
                        selected = overlay == CockpitOverlay.ZOOM) { openOverlay(CockpitOverlay.ZOOM) }
                    HudIconButton(tr(Res.string.cockpit_tools), WorkbenchGlyph.MORE, enabled = canOpenTools,
                        selected = overlay == CockpitOverlay.TOOLS || aimState.active || toolsActive, modifier = Modifier.testTag("cockpit-tools")) { openOverlay(CockpitOverlay.TOOLS) }
                }
            },
        )
        if (!landscapeReady) {
            Text(tr(Res.string.rotate_for_remote), Modifier.align(Alignment.Center).padding(24.dp),
                color = colors.onSurface, style = MiuixTheme.textStyles.subtitle)
            return@hud
        }
        val panelModifier = Modifier.align(Alignment.TopEnd).padding(top = taskTop, end = edgeHorizontal)
        val panelHeight = (hudHeight - taskTop - 76.dp).coerceAtLeast(80.dp)

        val stickSize = if (compactHeight) {
            (hudHeight * 0.27f).coerceIn(HanppieDesignTokens.RemoteStickCompactMin, HanppieDesignTokens.RemoteStickCompactMax)
        } else HanppieDesignTokens.RemoteStick
        val touchInset = if (compactHeight) (hudWidth * 0.08f).coerceIn(44.dp, 80.dp) else (hudWidth * 0.08f).coerceIn(48.dp, 96.dp)
        val touchGap = if (compactHeight) 4.dp else 8.dp
        if (armMode) cn.elonzh.hanppie.ui.robot.arm.RobotArmControls(model.robotArm,
            enabled && !connected.busy && !controlsPaused, videoFresh,
            Modifier.align(Alignment.BottomCenter).padding(start = edgeHorizontal, end = edgeHorizontal, bottom = edgeBottom), showPosition = display.showArmPosition)
        if (!keyboardHints && !armMode) {
            Column(Modifier.align(Alignment.BottomStart).padding(start = touchInset, bottom = edgeBottom).testTag("remote-touch-left").then(reserveVisionSpace("left")),
                verticalArrangement = Arrangement.spacedBy(touchGap)) {
                GearSelector(gear, enabled && !challenge.blocksControl && !controlsPaused) { value ->
                    model.selectGear(value); focus.requestFocus()
                }
                key(control.inputSensitivities) {
                    Stick(tr(Res.string.chassis), enabled && !challenge.blocksControl && !controlsPaused,
                        { keyboardHints = false; focus.requestFocus() }, control.joystickDeadZone, stickSize) { left = it }
                }
            }
            Column(Modifier.align(Alignment.BottomEnd).padding(end = touchInset, bottom = edgeBottom).testTag("remote-touch-right").then(reserveVisionSpace("right")),
                horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(touchGap)) {
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.testTag("remote-ammo").then(reserveVisionSpace("ammo"))) {
                        HudIconButton(tr(Res.string.switch_ammo),
                            WorkbenchGlyph.PACKETS,
                            artwork = if (gelSelected) Res.drawable.official_ammo_gel else Res.drawable.official_ammo_infrared,
                            enabled = enabled && !challenge.ownsRound && !controlsPaused, stateLabel = if (gelSelected) tr(Res.string.gel) else tr(Res.string.ir)) {
                            model.switchAmmo(); focus.requestFocus()
                        }
                    }
                    if (!pressureMode) HudIconButton(if (gelSelected) tr(Res.string.fire_one_gel_bead) else tr(Res.string.fire_infrared),
                        WorkbenchGlyph.CROSSHAIR, enabled = canFire, selected = firePointerHeld,
                        onPressChange = { held ->
                            firePointerHeld = held
                            if (held) {
                                keyboardHints = false
                                focus.requestFocus()
                                if (canFire) model.startFiring()
                            } else if (!fireKeyHeld && !(pressureAllowed && pressureInput.isHeld(model.remoteInputRevision))) {
                                model.stopFiring()
                            }
                        },
                        onAccessibilityClick = {
                            model.fireSelected()
                            focus.requestFocus()
                        })
                    if (pressureMode) Spacer(Modifier.size(48.dp))

                }
                key(control.inputSensitivities) {
                    Stick(tr(Res.string.gimbal), enabled && !challenge.blocksControl && !controlsPaused,
                        { aimInput.stop(); keyboardHints = false; focus.requestFocus() }, control.joystickDeadZone, stickSize) { right = it }
                }
            }
        }
        if (keyboardHints && !armMode && !challenge.ownsRound) {
            Text(keyboardHint(control.shortcuts), Modifier.align(Alignment.BottomCenter).padding(bottom = if (compactHeight) 8.dp else 18.dp)
                .widthIn(max = 380.dp).background(HanppieDesignTokens.RemoteHudSurface.copy(alpha = .72f),
                    androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 6.dp)
                .testTag("keyboard-hints"), color = HanppieDesignTokens.RemoteHudMuted, fontSize = 10.sp, maxLines = 2)
        }
        // Secondary bottom control stays strictly fixed in geometry; gyroscope moved into Tools menu, notices at top-center.
        if (!armMode) Row(
            Modifier.align(if (keyboardHints) Alignment.BottomCenter else Alignment.BottomEnd)
                .padding(
                    end = if (keyboardHints) 0.dp else touchInset + stickSize + 12.dp,
                    bottom = if (keyboardHints) (if (compactHeight) 56.dp else 76.dp) else edgeBottom,
                )
                .then(reserveVisionSpace("aim-input")),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PushToTalkButton(
                model.pushToTalk,
                talk,
                enabled && !challenge.blocksControl && !controlsPaused,
                onPress = { pressed ->
                    if (pressed) { keyboardHints = false; focus.requestFocus() }
                    talkPress("pointer", pressed)
                },
                onCancel = { cancelTalk("pointer") },
                onToggle = {
                    focus.requestFocus()
                    if (talk.recording) releaseTalk()
                    else { talkPresses = emptySet(); talkPress("accessibility", true) }
                },
            )
        }
        val gyroEnabled = enabled && manualActionsEnabled && !gunCooling.ownsCooling && !vision.ownsGimbal && !connected.busy && inputLifecycleState.isAtLeast(Lifecycle.State.RESUMED)
        val toolControls = @Composable { inMenu: Boolean ->
            VisionModeControls(vision, tracking, canStartTool, Modifier.then(reserveVisionSpace("vision")),
                onStart = { mode, color ->
                    aimInput.stop()
                    keys = emptySet(); left = Offset.Zero; right = Offset.Zero; firePointerHeld = false; pressureInput.retire()
                    val issue = model.startVision(mode, color)
                    overlay = null
                    toolError = issue
                    focus.requestFocus()
                }, onStop = { model.stopVision(); focus.requestFocus() },
                onStartTracking = {
                    aimInput.stop()
                    keys = emptySet(); left = Offset.Zero; right = Offset.Zero; firePointerHeld = false; pressureInput.retire()
                    val issue = model.startObjectTracking()
                    overlay = null
                    toolError = issue
                    focus.requestFocus()
                }, onConfirmTracking = { model.confirmObjectTracking(); focus.requestFocus() },
                onStopTracking = { model.stopObjectTracking(); focus.requestFocus() }, inMenu = inMenu,
                onChallenge = {
                    closeOverlay(); aimInput.stop(); model.clearRemoteInputs()
                    challengeChoosing = true
                },
                additionalMenuItems = {
                    AimInputMenuRow(aimInput, aimState, gyroEnabled) inputStart@{
                        if (!inputLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@inputStart
                        model.clearRemoteInputs(); keys = emptySet(); left = Offset.Zero; right = Offset.Zero; firePointerHeld = false; pressureInput.retire()
                        suppressedKeys = suppressedKeys + physicalKeys
                        val turningOn = !aimState.active
                        closeOverlay()
                        // Transfer focus before acquisition: the button-to-cockpit transition retires old input.
                        focus.requestFocus()
                        if (turningOn) aimInput.startGyroscope() else aimInput.stop()
                    }
                    if (onAlbum != null) {
                        CockpitMenuRow(
                            label = tr(Res.string.robot_album),
                            enabled = toolbarEnabled,
                            tag = "tools-album-open",
                            glyph = WorkbenchGlyph.MEDIA_LIBRARY,
                            trailing = WorkbenchGlyph.CHEVRON_RIGHT,
                        ) {
                            closeOverlay()
                            onAlbum()
                        }
                    }
                })
        }
        // Fixed top-center HUD notification slot: keeps every status, alert, and active task banner off the thumb zones.
        Column(
            Modifier.align(Alignment.TopCenter)
                .padding(top = taskTop, start = edgeHorizontal, end = edgeHorizontal)
                .widthIn(max = (hudWidth - edgeHorizontal * 2).coerceAtMost(460.dp))
                .testTag("remote-hud-notices")
                .then(reserveVisionSpace("hud-notices")),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (challenge.ownsRound && challenge.phase != ChallengePhase.RESULT) {
                ChallengeHud(challenge, Modifier.then(reserveVisionSpace("challenge")), model::stopChallenge)
            } else if (!armMode && overlay != CockpitOverlay.TOOLS) {
                if (vision.phase !in listOf(cn.elonzh.hanppie.robot.vision.VisionPhase.OFF, cn.elonzh.hanppie.robot.vision.VisionPhase.CLOSED)) {
                    toolControls(false)
                } else if (tracking.phase != cn.elonzh.hanppie.robot.tracking.TrackingPhase.OFF) {
                    ObjectTrackingStatusPill(tracking, Modifier.then(reserveVisionSpace("tracking")))
                }
            }
            if (!armMode) {
                GunCoolingControls(gunCooling, enabled && manualActionsEnabled && !connected.busy) {
                    model.coolGun(); focus.requestFocus()
                }
                PushToTalkNotice(model.pushToTalk, talk)
                AimInputNotice(aimInput, aimState)
            }
            if (overlay != CockpitOverlay.TOOLS) {
                toolError?.let { error ->
                    HudNoticePill(danger = true) {
                        Text(error.resolve(), Modifier.padding(vertical = 4.dp).testTag("cockpit-tool-error")
                            .semantics { liveRegion = LiveRegionMode.Polite },
                            color = HanppieDesignTokens.RemoteHudContent, fontSize = 12.sp)
                    }
                }
            }
            if (onboardRecording) {
                HudNoticePill(Modifier.testTag("sd-recording-badge"), danger = true) {
                    Text(
                        tr(Res.string.camera_capture_recording_badge, cameraState.storage?.recordingSeconds ?: 0),
                        Modifier.padding(vertical = 4.dp),
                        color = HanppieDesignTokens.RemoteHudDanger,
                        fontSize = 12.sp,
                    )
                }
            } else if (mediaState.recording) {
                HudNoticePill(Modifier.testTag("local-recording-badge"), danger = true) {
                    Text(
                        tr(Res.string.media_local_recording_badge, localRecordingSeconds),
                        Modifier.padding(vertical = 4.dp),
                        color = HanppieDesignTokens.RemoteHudDanger,
                        fontSize = 12.sp,
                    )
                }
            }
            sdNotice?.resolve()?.let { notice ->
                HudNoticePill(Modifier.testTag("sd-capture-notice"), danger = sdNoticeDanger) {
                    Text(notice, Modifier.padding(vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        color = HanppieDesignTokens.RemoteHudContent, fontSize = 12.sp)
                }
            }
            mediaState.notice?.resolve()?.let { notice ->
                HudNoticePill(Modifier.testTag("workbench-toast"), danger = mediaState.noticeDanger) {
                    Text(notice, Modifier.padding(vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        color = HanppieDesignTokens.RemoteHudContent, fontSize = 12.sp)
                }
            }
        }
        val toolsWidth = if (LocalDensity.current.fontScale > 1.15f) 244.dp else 208.dp
        if (overlay != null) {
            // Tapping any blank area below the top bar dismisses the open cockpit popover.
            Box(
                Modifier.fillMaxSize().padding(top = taskTop).testTag("cockpit-overlay-scrim")
                    .pointerInput(overlay) { detectTapGestures { closeOverlay() } },
            )
        }
        when (overlay) {
            CockpitOverlay.ZOOM -> CameraZoomPanel(zoom, canZoom, panelHeight, panelModifier) { model.cameraZoom.setZoom(it) }
            CockpitOverlay.TOOLS -> CockpitPanel(
                title = null,
                modifier = panelModifier.testTag("cockpit-tools-panel"),
                minWidth = 188.dp,
                maxWidth = toolsWidth,
                onClose = null,
            ) {
                Column(Modifier.heightIn(max = panelHeight).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    toolError?.let { Text(it.resolve(), Modifier.testTag("cockpit-tool-error"), fontSize = 12.sp,
                        color = HanppieDesignTokens.RemoteHudDanger) }
                    if (!canStartTool && !toolsActive) Text(tr(when {
                        !videoFresh -> Res.string.cockpit_waiting_video
                        zoom.busy -> Res.string.camera_zoom_changing
                        toolsNeedReset -> Res.string.cockpit_tools_needs_one_x
                        else -> Res.string.challenge_not_ready
                    }), fontSize = 12.sp, color = HanppieDesignTokens.RemoteHudMuted)
                    if (toolsNeedReset) CockpitPillButton(tr(Res.string.camera_zoom_reset), canZoom && !zoom.busy,
                        "tools-zoom-reset", modifier = Modifier.fillMaxWidth()) {
                        model.cameraZoom.setZoom(100)
                    }
                    toolControls(true)
                }
            }
            null -> Unit
        }
        ChallengePanels(challengeChoosing, challenge, canStartTool, challengeSoundEnabled, { challengeSoundEnabled = it },
            panelHeight, panelModifier, { challengeChoosing = false }, model::startChallenge, model::stopChallenge,
            { model.dismissChallenge(); focus.requestFocus() })
        }

    }
}

/** Keeps telemetry centered whenever space permits, yielding smoothly on narrow widths without overlap. */
@Composable
private fun RemoteTopBar(
    modifier: Modifier,
    availableWidth: Dp,
    gap: Dp,
    left: @Composable () -> Unit,
    center: @Composable () -> Unit,
    right: @Composable () -> Unit,
) {
    Box(modifier.horizontalScroll(rememberScrollState())) {
        Layout(
            content = {
                Box { left() }
                Box { center() }
                Box { right() }
            },
        ) { measurables, constraints ->
            val minWidthPx = availableWidth.roundToPx().coerceAtLeast(constraints.minWidth)
            val gapPx = gap.roundToPx()
            val childConstraints = constraints.copy(minWidth = 0, minHeight = 0, maxWidth = androidx.compose.ui.unit.Constraints.Infinity)
            val leftPlaceable = measurables[0].measure(childConstraints)
            val centerPlaceable = measurables[1].measure(childConstraints)
            val rightPlaceable = measurables[2].measure(childConstraints)
            val leftGap = if (leftPlaceable.width > 0) gapPx else 0
            val rightGap = if (rightPlaceable.width > 0) gapPx else 0
            val requiredWidth = leftPlaceable.width + leftGap + centerPlaceable.width + rightGap + rightPlaceable.width
            val totalWidth = maxOf(minWidthPx, requiredWidth)
            val totalHeight = maxOf(leftPlaceable.height, centerPlaceable.height, rightPlaceable.height)
            val minCenterX = leftPlaceable.width + leftGap
            val maxCenterX = totalWidth - rightPlaceable.width - rightGap - centerPlaceable.width
            val idealCenterX = (totalWidth - centerPlaceable.width) / 2
            val centerX = if (minCenterX <= maxCenterX) idealCenterX.coerceIn(minCenterX, maxCenterX) else minCenterX
            val rightX = maxOf(centerX + centerPlaceable.width + rightGap, totalWidth - rightPlaceable.width)
            layout(totalWidth, totalHeight) {
                leftPlaceable.placeRelative(0, (totalHeight - leftPlaceable.height) / 2)
                centerPlaceable.placeRelative(centerX, (totalHeight - centerPlaceable.height) / 2)
                rightPlaceable.placeRelative(rightX, (totalHeight - rightPlaceable.height) / 2)
            }
        }
    }
}

private fun keyboardHint(shortcuts: ControlShortcuts): String = listOf(tr(
    Res.string.control_hint_motion_value,
    shortcuts[ControlAction.Forward].label,
    shortcuts[ControlAction.StrafeLeft].label,
    shortcuts[ControlAction.Backward].label,
    shortcuts[ControlAction.StrafeRight].label,
    shortcuts[ControlAction.RotateCounterclockwise].label,
    shortcuts[ControlAction.RotateClockwise].label,
    shortcuts[ControlAction.Gear1].label,
    shortcuts[ControlAction.Gear5].label,
), tr(
    Res.string.control_hint_actions_value,
    shortcuts[ControlAction.GimbalUp].label,
    shortcuts[ControlAction.Fire].label,
    shortcuts[ControlAction.SwitchAmmo].label,
    shortcuts[ControlAction.Photo].label,
    shortcuts[ControlAction.Recording].label,
    shortcuts[ControlAction.PushToTalk].label,
    shortcuts[ControlAction.RobotMicrophone].label,
)).joinToString(" · ")

@Composable
private fun SignalIndicator(quality: Int?) {
    val label = signalQualityLabel(quality)
    val description = tr(Res.string.signal_strength_value, label)
    val level = when {
        quality == null || quality !in 0..255 -> 0
        quality < 20 -> 1
        quality < 40 -> 2
        quality < 70 -> 3
        else -> 4
    }
    val activeColor = if (level == 1) HanppieDesignTokens.RemoteHudDanger else HanppieDesignTokens.RemoteHudContent
    val inactiveColor = HanppieDesignTokens.RemoteHudContent.copy(alpha = 0.24f)
    Box(
        Modifier.size(18.dp).testTag("remote-signal").semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(15.dp, 12.dp)) {
            val bars = 4
            val gap = 2.dp.toPx()
            val barWidth = (size.width - gap * (bars - 1)) / bars
            val corner = CornerRadius(barWidth / 2f, barWidth / 2f)
            val fractions = floatArrayOf(0.36f, 0.56f, 0.78f, 1.0f)
            for (i in 0 until bars) {
                val barHeight = size.height * fractions[i]
                val x = i * (barWidth + gap)
                val y = size.height - barHeight
                drawRoundRect(
                    color = if (i < level) activeColor else inactiveColor,
                    topLeft = Offset(x, y),
                    size = Size(barWidth, barHeight),
                    cornerRadius = corner,
                )
            }
        }
    }
}

@Composable private fun Stick(label: String, enabled: Boolean, claimFocus: () -> Unit,
    deadZone: Double, stickSize: Dp, update: (Offset) -> Unit) {
    var position by remember(enabled) { mutableStateOf(Offset.Zero) }
    val callback by rememberUpdatedState(update)
    Canvas(Modifier.size(stickSize).semantics { contentDescription = tr(Res.string.value_joystick, label); if (!enabled) disabled() }
        .pointerInput(enabled) {
            if (enabled) awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed=false)
                down.consume(); claimFocus()
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                        pointer.consume()
                        if (!pointer.pressed) break
                        val p = (pointer.position-Offset(size.width/2f,size.height/2f))/(size.width*.36f)
                        val length = p.getDistance()
                        position = when { length < deadZone.toFloat() -> Offset.Zero; length > 1 -> p/length; else -> p }
                        callback(position)
                    }
                } finally { position=Offset.Zero; callback(Offset.Zero) }
            }
        }) {
        val radius = size.minDimension / 2
        drawCircle(Brush.radialGradient(listOf(Color(0xff34414d).copy(alpha = .48f),
            HanppieDesignTokens.RemoteHudSurface.copy(alpha = .58f)), radius = radius))
        drawCircle(Color.White.copy(alpha = .32f), radius - 1.dp.toPx(), style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
        drawCircle(Color.White.copy(alpha = .10f), radius * .76f, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
        for (direction in listOf(Offset(0f, -1f), Offset(1f, 0f), Offset(0f, 1f), Offset(-1f, 0f))) {
            drawCircle(HanppieDesignTokens.RemoteHudMuted, 1.5.dp.toPx(), center + direction * radius * .85f)
        }
        val thumbCenter = center + position * (size.width * .30f)
        val thumbRadius = size.width * .17f
        drawCircle(Color.Black.copy(alpha = .22f), thumbRadius + 2.dp.toPx(), thumbCenter + Offset(0f, 2.dp.toPx()))
        drawCircle(Brush.linearGradient(listOf(Color(0xff829eac), Color(0xff496776)),
            start = thumbCenter - Offset(0f, thumbRadius), end = thumbCenter + Offset(0f, thumbRadius)), thumbRadius, thumbCenter)
        drawCircle(Color(0xffb8cbd4).copy(alpha = if (enabled) .8f else .45f), thumbRadius, thumbCenter,
            style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
    }
}

@Composable internal fun HudIconButton(label: String, symbol: WorkbenchGlyph, enabled: Boolean = true,
    selected: Boolean = false, stateLabel: String? = null, artwork: DrawableResource? = null, modifier: Modifier = Modifier,
    onPressChange: ((Boolean) -> Unit)? = null, onPressCancel: (() -> Unit)? = null, onAccessibilityClick: (() -> Unit)? = null, action: () -> Unit = {}) {
    val colors = MiuixTheme.colorScheme
    val danger = cn.elonzh.hanppie.ui.design.HanppieTheme.colors.hudDanger
    val surface = when {
        symbol == WorkbenchGlyph.RECORD_STOP -> danger
        selected -> colors.primary
        else -> HanppieDesignTokens.RemoteHudSurface
    }
    val ink = when {
        symbol == WorkbenchGlyph.RECORD_STOP -> HanppieDesignTokens.RemoteHudContent
        symbol == WorkbenchGlyph.RECORD || symbol == WorkbenchGlyph.STOP -> danger
        selected -> colors.onPrimary
        else -> HanppieDesignTokens.RemoteHudContent
    }
    val currentOnPressChange by rememberUpdatedState(onPressChange)
    val currentOnPressCancel by rememberUpdatedState(onPressCancel)
    val consumePress = onAccessibilityClick != null
    val holdModifier = if (onPressChange != null) {
        Modifier.pointerInput(enabled, consumePress) {
            if (enabled) awaitEachGesture {
                val pass = if (consumePress) PointerEventPass.Initial else PointerEventPass.Main
                val down = awaitFirstDown(requireUnconsumed = false, pass = pass)
                if (consumePress) down.consume()
                currentOnPressChange?.invoke(true)
                var releasedNormally = false
                try {
                    while (true) {
                        val event = awaitPointerEvent(pass)
                        val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (consumePress) pointer.consume()
                        if (!pointer.pressed) {
                            releasedNormally = true
                            break
                        }
                    }
                } finally {
                    if (releasedNormally) currentOnPressChange?.invoke(false)
                    else (currentOnPressCancel ?: { currentOnPressChange?.invoke(false) })()
                }
            }
        }
    } else Modifier
    IconButton(onClick = onAccessibilityClick ?: action, enabled = enabled, cornerRadius = 24.dp,
        modifier = modifier.size(HanppieDesignTokens.TouchTarget)
            .then(holdModifier)
            .drawBehind {
                val radius = HanppieDesignTokens.RemoteHudVisualHeight.toPx() / 2f
                if (artwork == null) {
                    drawCircle(surface.copy(alpha = if (selected) 0.85f else HanppieDesignTokens.RemoteHudAlpha), radius)
                    drawCircle(HanppieDesignTokens.RemoteHudBorder, radius, style = Stroke(1.dp.toPx()))
                }
            }
            .semantics {
                role = Role.Button
                contentDescription = label; stateLabel?.let { stateDescription = it }; if (!enabled) disabled()
            }, backgroundColor = Color.Transparent) {
        if (artwork != null) Image(painterResource(artwork), null, Modifier.size(40.dp))
        else WorkbenchIcon(symbol, ink, Modifier.size(20.dp))
    }
}
