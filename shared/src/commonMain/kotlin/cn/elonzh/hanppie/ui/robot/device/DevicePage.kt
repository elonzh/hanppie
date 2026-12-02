package cn.elonzh.hanppie.ui.robot.device

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.app.ConsoleController
import cn.elonzh.hanppie.ui.app.ConsoleState
import cn.elonzh.hanppie.ui.design.HanppieTheme
import cn.elonzh.hanppie.ui.design.WorkbenchGlyph
import cn.elonzh.hanppie.ui.design.WorkbenchIcon
import cn.elonzh.hanppie.ui.i18n.tr
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.time.Clock

private enum class HomeActionPhase { DISCONNECTED, CONNECTING, CONNECTED }

/**
 * Distilled Companion Stage home screen unified with Graphite Orange / Miuix.
 * Connection status, mode, and battery live solely in the top status chip; the body focuses
 * entirely on the interactive companion stage and the single primary action.
 */
@Composable
internal fun DevicePage(
    model: ConsoleController,
    state: ConsoleState,
    compact: Boolean,
    modifier: Modifier,
    onRemote: () -> Unit,
    preparing: Boolean = false,
) {
    val foreground by model.foregroundState.collectAsState()
    val windowActive by model.windowActive.collectAsState()
    val firmware by model.robotFirmware.state.collectAsState()
    val calibration by model.robotCalibration.state.collectAsState()
    val addressing by model.robotAddressing.state.collectAsState()

    var now by remember { mutableLongStateOf(Clock.System.now().toEpochMilliseconds()) }
    LaunchedEffect(state.connected) {
        if (!state.connected) return@LaunchedEffect
        while (true) {
            now = Clock.System.now().toEpochMilliseconds()
            delay(250)
        }
    }
    val effectiveNow = maxOf(
        now,
        state.gimbalReceivedAtMillis ?: 0L,
        state.chassisReceivedAtMillis ?: 0L,
    )
    val pose = CompanionPoseState.from(state, effectiveNow)
    val maintenanceBlocked = firmware.blocksControl || calibration.blocksControl || addressing.blocksControl
    val scriptBlocked = state.scriptRunPhase.mayBeExecuting
    val remoteBlocked = scriptBlocked || maintenanceBlocked

    val actionPhase = when {
        state.connected -> HomeActionPhase.CONNECTED
        state.connecting -> HomeActionPhase.CONNECTING
        else -> HomeActionPhase.DISCONNECTED
    }

    BoxWithConstraints(modifier.fillMaxSize().testTag("device-page")) {
        val availableWidth = maxWidth
        val availableHeight = maxHeight
        val fontScale = LocalDensity.current.fontScale
        val shortWindow = availableHeight < 460.dp
        val wideHero = (availableWidth / fontScale) >= 560.dp || (availableWidth >= 500.dp && shortWindow)
        val stageSize = when {
            shortWindow -> 164.dp
            wideHero && availableWidth >= 820.dp -> 260.dp
            wideHero -> 216.dp
            else -> 220.dp
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(vertical = if (shortWindow) 12.dp else 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (wideHero) {
                Row(
                    modifier = Modifier
                        .widthIn(max = 860.dp)
                        .fillMaxWidth()
                        .padding(horizontal = if (shortWindow) 12.dp else 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (shortWindow) 28.dp else 52.dp, Alignment.CenterHorizontally),
                ) {
                    CompanionStage(
                        connected = state.connected,
                        connecting = state.connecting,
                        pose = pose,
                        foreground = foreground && windowActive,
                        stageSize = stageSize,
                    )
                    HeroIdentityAndAction(
                        model = model,
                        state = state,
                        actionPhase = actionPhase,
                        preparing = preparing,
                        scriptBlocked = scriptBlocked,
                        maintenanceBlocked = maintenanceBlocked,
                        remoteBlocked = remoteBlocked,
                        centered = false,
                        compact = shortWindow,
                        onRemote = onRemote,
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .widthIn(max = 420.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(28.dp),
                ) {
                    CompanionStage(
                        connected = state.connected,
                        connecting = state.connecting,
                        pose = pose,
                        foreground = foreground && windowActive,
                        stageSize = stageSize,
                    )
                    HeroIdentityAndAction(
                        model = model,
                        state = state,
                        actionPhase = actionPhase,
                        preparing = preparing,
                        scriptBlocked = scriptBlocked,
                        maintenanceBlocked = maintenanceBlocked,
                        remoteBlocked = remoteBlocked,
                        centered = true,
                        compact = compact,
                        onRemote = onRemote,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroIdentityAndAction(
    model: ConsoleController,
    state: ConsoleState,
    actionPhase: HomeActionPhase,
    preparing: Boolean,
    scriptBlocked: Boolean,
    maintenanceBlocked: Boolean,
    remoteBlocked: Boolean,
    centered: Boolean,
    compact: Boolean,
    onRemote: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val alignment = if (centered) Alignment.CenterHorizontally else Alignment.Start
    val textAlign = if (centered) TextAlign.Center else TextAlign.Start

    // Only show a supporting line when it adds actionable context not already in the top status chip.
    val isErrorSummary = actionPhase == HomeActionPhase.DISCONNECTED && state.error != null
    val summaryText: String? = when (actionPhase) {
        HomeActionPhase.CONNECTING -> tr(Res.string.searching)
        HomeActionPhase.DISCONNECTED -> state.error?.resolve() ?: tr(Res.string.home_stage_standby_hint)
        HomeActionPhase.CONNECTED -> when {
            scriptBlocked -> tr(Res.string.home_stage_control_blocked_script)
            maintenanceBlocked -> tr(Res.string.home_stage_control_blocked_maintenance)
            else -> null
        }
    }

    Column(
        modifier = modifier,
        horizontalAlignment = alignment,
        verticalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 16.dp),
    ) {
        Text(
            text = state.productName,
            style = if (compact) {
                HanppieTheme.typography.pageTitleCompact.copy(fontSize = 26.sp, lineHeight = 32.sp)
            } else {
                HanppieTheme.typography.pageTitleExpanded.copy(fontSize = 34.sp, lineHeight = 40.sp)
            },
            fontWeight = FontWeight.Bold,
            color = colors.onSurface,
            textAlign = textAlign,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )

        if (summaryText != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp, if (centered) Alignment.CenterHorizontally else Alignment.Start),
            ) {
                if (actionPhase == HomeActionPhase.CONNECTING && LocalHomeAmbientMotion.current) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                }
                Text(
                    text = summaryText,
                    style = HanppieTheme.typography.bodySecondary,
                    color = if (isErrorSummary) colors.error else colors.onSurfaceVariantSummary,
                    textAlign = textAlign,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.height(if (compact) 2.dp else 6.dp))

        val fontScale = LocalDensity.current.fontScale
        val actionWidthModifier = if (centered) Modifier.fillMaxWidth()
        else Modifier.widthIn(min = 220.dp, max = (300.dp * fontScale).coerceAtMost(420.dp))

        AnimatedContent(
            targetState = actionPhase,
            transitionSpec = {
                fadeIn(tween(180, easing = FastOutSlowInEasing)) togetherWith fadeOut(tween(130))
            },
            modifier = actionWidthModifier,
        ) { phase ->
            when (phase) {
                HomeActionPhase.CONNECTED -> {
                    val enabled = !preparing && !state.busy && !remoteBlocked
                    Button(
                        onClick = onRemote,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("enter-remote"),
                        enabled = enabled,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) {
                        WorkbenchIcon(
                            WorkbenchGlyph.CROSSHAIR,
                            if (enabled) colors.onPrimary else colors.disabledOnPrimaryButton,
                            Modifier.size(19.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = tr(Res.string.fullscreen_cockpit),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                HomeActionPhase.CONNECTING -> {
                    Button(
                        onClick = model::cancelConnection,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("cancel-connect"),
                    ) {
                        Text(tr(Res.string.cancel), fontWeight = FontWeight.Medium, maxLines = 1)
                    }
                }
                HomeActionPhase.DISCONNECTED -> {
                    val enabled = !state.busy
                    Button(
                        onClick = model::discover,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("auto-connect"),
                        enabled = enabled,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) {
                        WorkbenchIcon(
                            WorkbenchGlyph.CONNECT,
                            if (enabled) colors.onPrimary else colors.disabledOnPrimaryButton,
                            Modifier.size(19.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = tr(Res.string.automatic_connection),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
