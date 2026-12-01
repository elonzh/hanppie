package cn.elonzh.hanppie.ui.robot.scene

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import cn.elonzh.hanppie.ui.app.ConsoleController
import cn.elonzh.hanppie.ui.app.ConsoleState
import cn.elonzh.hanppie.ui.app.PlatformBackHandler
import cn.elonzh.hanppie.ui.robot.device.DevicePage
import cn.elonzh.hanppie.ui.robot.remote.*
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.time.Clock

/** The scene and video surface persist across the round trip; idle preview decoding is bounded. */
@Composable
internal fun RobotExperience(
    model: ConsoleController, state: ConsoleState, compact: Boolean, modifier: Modifier,
    onConnectionDetails: () -> Unit,
    onNavigate: (Int) -> Unit, onCockpitChanged: (Boolean) -> Unit,
    onPushToTalkStart: (() -> Unit)? = null, onPushToTalkStop: (() -> Unit)? = null,
    video: @Composable (RemoteMediaController) -> Unit = { RobotVideo(model, it, Modifier.fillMaxSize()) },
    onAlbum: (() -> Unit)? = null,
    onHealth: (() -> Unit)? = null,
    onGuide: (() -> Unit)? = null,
) {
    val display by model.displaySettings.collectAsState()
    var requested by remember { mutableStateOf(false) }
    var active by remember { mutableStateOf(false) }
    var interactive by remember { mutableStateOf(false) }
    val travel = remember { Animatable(0f) }
    val reveal = remember { Animatable(0f) }
    val hud = remember { Animatable(0f) }
    val media = remember(state.connectedAddress) { RemoteMediaController() }
    var warming by remember { mutableStateOf(false) }
    val foreground by model.foregroundState.collectAsState()
    val ready by media.state.collectAsState()
    var now by remember { mutableLongStateOf(Clock.System.now().toEpochMilliseconds()) }
    LaunchedEffect(Unit) { while (true) { now = Clock.System.now().toEpochMilliseconds(); delay(100) } }
    val mediaStarted = state.connected && !state.scriptRunPhase.mayBeExecuting
    LaunchedEffect(state.connected, state.connectedAddress, state.scriptRunPhase.mayBeExecuting, foreground, active) {
        warming = false
        if (mediaStarted && foreground && !active) {
            warming = true
            delay(5_000)
            warming = false
        }
    }
    val streamEnabled = active || (foreground && warming)
    val currentReady by rememberUpdatedState(ready.videoReady && now - ready.videoFrameAtEpochMillis <= 500)
    val exit: () -> Unit = {
        interactive = false
        model.haltRemote()
        requested = false
    }
    PlatformBackHandler(active, exit)
    DisposableEffect(model) {
        onDispose { if (active) { model.leaveRemote(); model.stopMedia(); onCockpitChanged(false) } }
    }
    LaunchedEffect(requested, state.connected) {
        if (requested && state.connected) {
            active = true
            onCockpitChanged(true)
            coroutineScope {
                launch { travel.animateTo(1f, tween(1_350)) }
                launch {
                    delay(1_000)
                    // Keep the scene only on the first ever connection, when no camera image exists yet.
                    snapshotFlow { model.videoFrames.image(state.connectedAddress) != null || ready.videoFrameAtEpochMillis > 0 }.first { it }
                    reveal.animateTo(1f, tween(600))
                }
            }
            hud.animateTo(1f, tween(400))
            interactive = true
        } else if (active) {
            requested = false
            interactive = false
            model.haltRemote()
            coroutineScope {
                launch { hud.animateTo(0f, tween(220)) }
                launch { travel.animateTo(0f, tween(1_150)) }
                launch {
                    reveal.animateTo(0f, tween(600))
                    model.leaveRemote()
                }
            }
            warming = true
            active = false
            onCockpitChanged(false)
        }
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val landscapeReady = maxWidth >= maxHeight
        LaunchedEffect(foreground, requested, landscapeReady) {
            if (foreground && requested && landscapeReady && !model.remoteEnabled.value) model.enableRemote()
        }
        CompositionLocalProvider(LocalSceneEntryProgress provides travel.value) {
            RobotScene(RobotSceneState.from(state, now), Modifier.fillMaxSize(), horizontalFocus = 0f, quality = display.sceneQuality)
        }
        if (mediaStarted) key(media) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = reveal.value }.background(Color.Black)) {
                CompositionLocalProvider(LocalVideoPreview provides !active, LocalVideoStreamEnabled provides streamEnabled) { video(media) }
            }
        }
        if (active) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = hud.value }) {
                RemotePage(model, onBack = exit, onPushToTalkStart = onPushToTalkStart,
                    onPushToTalkStop = onPushToTalkStop, mediaControls = media, videoContent = {},
                    inputEnabled = interactive && foreground && currentReady, manageSession = false,
                    onAlbum = onAlbum, onHealth = onHealth,
                    navigationEnabled = interactive && foreground)
            }
        }
        if (travel.value < 1f) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = (1f - travel.value * 3f).coerceIn(0f, 1f) }) {
                DevicePage(model, state, compact, Modifier.fillMaxSize(),
                    { if (!active && state.connected) requested = true }, onConnectionDetails, showScene = false, preparing = requested && !interactive,
                    onNavigate = onNavigate, onHealth = onHealth, onGuide = onGuide)
            }
        }
        if (active && (!interactive || !foreground)) {
            Box(Modifier.fillMaxSize().testTag("scene-entry-transition").pointerInput(Unit) {
                awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
            })

        }
    }
}
