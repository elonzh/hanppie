package cn.elonzh.hanppie.ui.robot.scene

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.app.ConsoleController
import cn.elonzh.hanppie.ui.app.ConsoleState
import cn.elonzh.hanppie.ui.app.PlatformBackHandler
import cn.elonzh.hanppie.ui.design.HanppieDesignTokens
import cn.elonzh.hanppie.ui.design.HanppieTheme
import cn.elonzh.hanppie.ui.design.WorkbenchGlyph
import cn.elonzh.hanppie.ui.design.WorkbenchIconButton
import cn.elonzh.hanppie.ui.i18n.UiText
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.i18n.uiText
import cn.elonzh.hanppie.ui.robot.device.DevicePage
import cn.elonzh.hanppie.ui.robot.remote.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import kotlin.time.Clock

private const val FIRST_FRAME_TIMEOUT_MILLIS = 8_000L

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
    var travelDone by remember { mutableStateOf(false) }
    var entryIssue by remember { mutableStateOf<UiText?>(null) }
    var entryAttempt by remember { mutableStateOf(0) }
    val travel = remember { Animatable(0f) }
    val reveal = remember { Animatable(0f) }
    val hud = remember { Animatable(0f) }
    val media = remember(state.connectedAddress) { RemoteMediaController() }
    var warming by remember { mutableStateOf(false) }
    val foreground by model.foregroundState.collectAsState()
    val windowActive by model.windowActive.collectAsState()
    val activeWindow = foreground && windowActive
    val ready by media.state.collectAsState()
    var now by remember { mutableLongStateOf(Clock.System.now().toEpochMilliseconds()) }
    var freshnessTick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(state.connected) {
        if (!state.connected) return@LaunchedEffect
        while (true) {
            now = Clock.System.now().toEpochMilliseconds()
            delay(100)
        }
    }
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
    LaunchedEffect(state.connected, streamEnabled) {
        if (!state.connected || !streamEnabled) return@LaunchedEffect
        while (true) {
            // Force periodic re-evaluation of monotonic video freshness so a silent stream stall
            // revokes driving input promptly even when no other UI state changes (R2-UI-1).
            freshnessTick += 1L
            delay(100)
        }
    }
    val connectionRevision = model.currentConnectionRevision
    val liveFresh = ready.videoReady && freshnessTick >= 0L &&
        model.videoFrames.isFresh(state.connectedAddress, connectionRevision)
    val currentReady by rememberUpdatedState(liveFresh)
    val exit: () -> Unit = {
        interactive = false
        entryIssue = null
        travelDone = false
        model.haltRemote()
        requested = false
    }
    PlatformBackHandler(active, exit)
    DisposableEffect(model) {
        onDispose { if (active) { model.leaveRemote(); model.stopMedia(); onCockpitChanged(false) } }
    }
    LaunchedEffect(requested, state.connected, state.scriptRunPhase.mayBeExecuting, entryAttempt) {
        if (requested && state.connected && !state.scriptRunPhase.mayBeExecuting) {
            active = true
            entryIssue = null
            onCockpitChanged(true)
            var frameArrived = false
            coroutineScope {
                launch {
                    if (travel.value < 1f) travel.animateTo(1f, tween(1_350))
                    travelDone = true
                }
                launch {
                    if (travel.value < 1f) delay(1_000)
                    // A warmed still may drive the visual crossfade, but never bypasses waiting for
                    // a live frame or the bounded timeout/retry recovery overlay (R2-UI-2).
                    val stillCrossfade = if (model.videoFrames.image(state.connectedAddress, model.currentConnectionRevision) != null && reveal.value < 1f) {
                        launch { reveal.animateTo(1f, tween(600)) }
                    } else null
                    val outcome = coroutineScope {
                        val resolved = CompletableDeferred<Int>()
                        val waiter = launch {
                            val result = snapshotFlow {
                                val rev = model.currentConnectionRevision
                                val tick = freshnessTick
                                val hasFreshLive = ready.videoReady && (
                                    (tick >= 0L && model.videoFrames.isFresh(state.connectedAddress, rev)) ||
                                        !model.videoFrames.hasAnyFrame(state.connectedAddress, rev)
                                    )
                                when {
                                    ready.videoFailed -> -1
                                    hasFreshLive -> 1
                                    else -> 0
                                }
                            }.first { it != 0 }
                            resolved.complete(result)
                        }
                        val timer = launch {
                            delay(FIRST_FRAME_TIMEOUT_MILLIS)
                            resolved.complete(0)
                        }
                        resolved.await().also {
                            waiter.cancel()
                            timer.cancel()
                        }
                    }
                    stillCrossfade?.join()
                    if (outcome == 1) {
                        frameArrived = true
                        if (reveal.value < 1f) reveal.animateTo(1f, tween(600))
                    } else {
                        entryIssue = if (outcome == -1) {
                            ready.notice ?: uiText(Res.string.media_video_failed)
                        } else {
                            uiText(Res.string.cockpit_video_timeout)
                        }
                    }
                }
            }
            if (frameArrived) {
                hud.animateTo(1f, tween(400))
                interactive = true
            }
        } else if (active) {
            requested = false
            interactive = false
            entryIssue = null
            travelDone = false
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
        LaunchedEffect(activeWindow, requested, landscapeReady) {
            if (activeWindow && requested && landscapeReady && !model.remoteEnabled.value && !state.scriptRunPhase.mayBeExecuting) {
                model.enableRemote()
            }
        }
        CompositionLocalProvider(
            LocalSceneEntryProgress provides travel.value,
            LocalRobotSceneRenderingEnabled provides (reveal.value < 1f),
        ) {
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
                    inputEnabled = interactive && activeWindow && currentReady, manageSession = false,
                    onAlbum = onAlbum, onHealth = onHealth,
                    navigationEnabled = interactive && activeWindow)
            }
        }
        if (travel.value < 1f) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = (1f - travel.value * 3f).coerceIn(0f, 1f) }) {
                DevicePage(model, state, compact, Modifier.fillMaxSize(),
                    { if (!active && state.connected && !state.scriptRunPhase.mayBeExecuting) requested = true },
                    onConnectionDetails, showScene = false, preparing = requested && !interactive,
                    onNavigate = onNavigate, onHealth = onHealth, onGuide = onGuide)
            }
        }
        if (active && (!interactive || !activeWindow)) {
            Box(Modifier.fillMaxSize().testTag("scene-entry-transition").pointerInput(Unit) {
                awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
            })
        }
        if (active && !interactive && activeWindow && (travelDone || entryIssue != null)) {
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp)) {
                WorkbenchIconButton(
                    label = tr(Res.string.back_to_console),
                    glyph = WorkbenchGlyph.BACK,
                    onClick = exit,
                    tag = "cockpit-entry-exit",
                    modifier = Modifier.align(Alignment.TopStart),
                )
                Card(
                    modifier = Modifier.align(Alignment.Center).widthIn(max = 360.dp).testTag("cockpit-entry-recovery"),
                    colors = CardDefaults.defaultColors(
                        color = HanppieDesignTokens.RemoteHudSurface.copy(alpha = 0.88f),
                    ),
                    insideMargin = PaddingValues(20.dp),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val issue = entryIssue
                        if (issue == null) {
                            CircularProgressIndicator(Modifier.size(28.dp))
                            Text(
                                tr(Res.string.cockpit_waiting_video),
                                color = HanppieDesignTokens.RemoteHudContent,
                                style = HanppieTheme.typography.body,
                                textAlign = TextAlign.Center,
                            )
                        } else {
                            Text(
                                issue.resolve(),
                                modifier = Modifier.testTag("cockpit-entry-error"),
                                color = HanppieDesignTokens.RemoteHudContent,
                                style = HanppieTheme.typography.body,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center,
                            )
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(
                                    onClick = exit,
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                ) {
                                    Text(tr(Res.string.back_to_console))
                                }
                                Button(
                                    onClick = {
                                        entryIssue = null
                                        media.retryVideo()
                                        entryAttempt += 1
                                    },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("cockpit-entry-retry"),
                                    colors = ButtonDefaults.buttonColorsPrimary(),
                                ) {
                                    Text(tr(Res.string.album_retry))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
