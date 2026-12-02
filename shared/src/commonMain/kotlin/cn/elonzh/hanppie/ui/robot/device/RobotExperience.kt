package cn.elonzh.hanppie.ui.robot.device

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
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

private const val FIRST_FRAME_TIMEOUT_MILLIS = 8_000L
private const val ENTRY_REVEAL_MILLIS = 220
private const val EXIT_REVEAL_MILLIS = 200
private const val ENTRY_HUD_MILLIS = 180
private const val EXIT_HUD_MILLIS = 140
private const val WAITING_OVERLAY_DELAY_MILLIS = 250L

/** Coordinates the home screen, bounded video prewarm, and crisp fullscreen cockpit transitions. */
@Composable
internal fun RobotExperience(
    model: ConsoleController,
    state: ConsoleState,
    compact: Boolean,
    modifier: Modifier,
    onCockpitChanged: (Boolean) -> Unit,
    onPushToTalkStart: (() -> Unit)? = null,
    onPushToTalkStop: (() -> Unit)? = null,
    video: @Composable (RemoteMediaController) -> Unit = { RobotVideo(model, it, Modifier.fillMaxSize()) },
    onAlbum: (() -> Unit)? = null,
    onHealth: (() -> Unit)? = null,
) {
    var requested by remember { mutableStateOf(false) }
    var active by remember { mutableStateOf(false) }
    var interactive by remember { mutableStateOf(false) }
    var showWaitingOverlay by remember { mutableStateOf(false) }
    var entryIssue by remember { mutableStateOf<UiText?>(null) }
    var entryAttempt by remember { mutableIntStateOf(0) }
    val reveal = remember { Animatable(0f) }
    val hud = remember { Animatable(0f) }
    val media = remember(state.connectedAddress) { RemoteMediaController() }
    var warming by remember { mutableStateOf(false) }
    val foreground by model.foregroundState.collectAsState()
    val windowActive by model.windowActive.collectAsState()
    val activeWindow = foreground && windowActive
    val ready by media.state.collectAsState()
    var freshnessTick by remember { mutableLongStateOf(0L) }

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
            // Periodically re-evaluate monotonic freshness so silent stream stalls revoke driving input.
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
        showWaitingOverlay = false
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
            showWaitingOverlay = entryAttempt > 0
            onCockpitChanged(true)
            var frameArrived = false
            coroutineScope {
                val waitingDelay = if (!showWaitingOverlay) {
                    launch {
                        delay(WAITING_OVERLAY_DELAY_MILLIS)
                        showWaitingOverlay = true
                    }
                } else null
                val stillCrossfade = if (model.videoFrames.image(state.connectedAddress, model.currentConnectionRevision) != null && reveal.value < 1f) {
                    launch { reveal.animateTo(1f, tween(ENTRY_REVEAL_MILLIS, easing = FastOutSlowInEasing)) }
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
                waitingDelay?.cancel()
                stillCrossfade?.join()
                if (outcome == 1) {
                    frameArrived = true
                    if (reveal.value < 1f) reveal.animateTo(1f, tween(ENTRY_REVEAL_MILLIS, easing = FastOutSlowInEasing))
                } else {
                    showWaitingOverlay = true
                    entryIssue = if (outcome == -1) {
                        ready.notice ?: uiText(Res.string.media_video_failed)
                    } else {
                        uiText(Res.string.cockpit_video_timeout)
                    }
                }
            }
            if (frameArrived) {
                hud.animateTo(1f, tween(ENTRY_HUD_MILLIS, easing = FastOutSlowInEasing))
                interactive = true
            }
        } else if (active) {
            requested = false
            interactive = false
            entryIssue = null
            showWaitingOverlay = false
            model.haltRemote()
            coroutineScope {
                launch { hud.animateTo(0f, tween(EXIT_HUD_MILLIS)) }
                launch {
                    reveal.animateTo(0f, tween(EXIT_REVEAL_MILLIS, easing = FastOutSlowInEasing))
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
        if (reveal.value < 1f) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = (1f - reveal.value).coerceIn(0f, 1f) }) {
                DevicePage(
                    model = model,
                    state = state,
                    compact = compact,
                    modifier = Modifier.fillMaxSize(),
                    onRemote = { if (!active && state.connected && !state.scriptRunPhase.mayBeExecuting) requested = true },
                    preparing = requested && !interactive,
                )
            }
        }
        if (mediaStarted) key(media) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = reveal.value
                        val scale = 0.985f + 0.015f * reveal.value
                        scaleX = scale
                        scaleY = scale
                    }
                    .background(Color.Black),
            ) {
                CompositionLocalProvider(LocalVideoPreview provides !active, LocalVideoStreamEnabled provides streamEnabled) {
                    video(media)
                }
            }
        }
        if (active) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = hud.value }) {
                RemotePage(
                    model = model,
                    onBack = exit,
                    onPushToTalkStart = onPushToTalkStart,
                    onPushToTalkStop = onPushToTalkStop,
                    mediaControls = media,
                    videoContent = {},
                    inputEnabled = interactive && activeWindow && currentReady,
                    manageSession = false,
                    onAlbum = onAlbum,
                    onHealth = onHealth,
                    navigationEnabled = interactive && activeWindow,
                )
            }
        }
        if (active && (!interactive || !activeWindow)) {
            Box(Modifier.fillMaxSize().testTag("cockpit-entry-transition").pointerInput(Unit) {
                awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
            })
        }
        if (active && !interactive && activeWindow) {
            val showCard = showWaitingOverlay || entryIssue != null
            Box(
                Modifier
                    .fillMaxSize()
                    .background(if (showCard) Color.Black.copy(alpha = 0.72f) else Color.Transparent)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(16.dp),
            ) {
                WorkbenchIconButton(
                    label = tr(Res.string.back_to_console),
                    glyph = WorkbenchGlyph.BACK,
                    onClick = exit,
                    tag = "cockpit-entry-exit",
                    modifier = Modifier.align(Alignment.TopStart),
                )
                if (showCard) Card(
                    modifier = Modifier.align(Alignment.Center).widthIn(max = 360.dp).testTag("cockpit-entry-recovery"),
                    colors = CardDefaults.defaultColors(
                        color = HanppieDesignTokens.RemoteHudSurface.copy(alpha = 0.92f),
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
