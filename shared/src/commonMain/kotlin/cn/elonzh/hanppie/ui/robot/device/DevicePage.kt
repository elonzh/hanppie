package cn.elonzh.hanppie.ui.robot.device

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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
import cn.elonzh.hanppie.ui.robot.scene.RobotScene
import cn.elonzh.hanppie.ui.robot.scene.RobotSceneState
import kotlinx.coroutines.delay
import kotlin.time.Clock
import top.yukonga.miuix.kmp.basic.Text

/** Home-only visual vocabulary; other workbench pages retain their component theme. */
@Composable
internal fun DevicePage(model: ConsoleController, state: ConsoleState, compact: Boolean, modifier: Modifier,
    onRemote: () -> Unit, onConnectionDetails: () -> Unit = {},
    showScene: Boolean = true, preparing: Boolean = false,
    onNavigate: (Int) -> Unit = {}, onHealth: (() -> Unit)? = null, onGuide: (() -> Unit)? = null) {
    val display by model.displaySettings.collectAsState()
    val preferences by model.connectionPreferences.collectAsState()
    val connectionMode = preferences.robots.firstOrNull { it.ip == state.connectedAddress }?.mode ?: cn.elonzh.hanppie.ui.settings.ConnectionMode.UNKNOWN
    var now by remember { mutableLongStateOf(Clock.System.now().toEpochMilliseconds()) }
    LaunchedEffect(state.connected) {
        while (state.connected) { now = Clock.System.now().toEpochMilliseconds(); delay(250) }
    }
    val sceneColors = HanppieTheme.colors
    val firmware by model.robotFirmware.state.collectAsState()
    val calibration by model.robotCalibration.state.collectAsState()
    val addressing by model.robotAddressing.state.collectAsState()
    BoxWithConstraints(modifier.fillMaxSize().testTag("device-page")) {
        val narrow = maxWidth < 520.dp
        val dense = compact || maxHeight < 480.dp
        val inset = if (dense || narrow) HanppieTheme.spacing.lg else 28.dp
        if (showScene) RobotScene(RobotSceneState.from(state, now), Modifier.matchParentSize(), quality = display.sceneQuality)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(
            sceneColors.sceneScrimTop, Color.Transparent, Color.Transparent, sceneColors.sceneScrimBottom))))
        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(
                    start = inset,
                    end = (inset - 6.dp).coerceAtLeast(8.dp),
                    top = if (dense) 6.dp else 16.dp,
                    bottom = if (dense) 6.dp else 16.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (narrow) 6.dp else 10.dp),
        ) {
            if (narrow) {
                Text(
                    state.productName,
                    Modifier.weight(1f),
                    style = HanppieTheme.typography.subPageTitleCompact.copy(fontSize = 17.sp),
                    color = sceneColors.sceneContent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("HANPPIE", style = HanppieTheme.typography.overline, color = sceneColors.sceneMuted.copy(alpha = 0.72f))
                    Text(
                        state.productName,
                        style = if (dense) HanppieTheme.typography.subPageTitleCompact else HanppieTheme.typography.pageTitleCompact,
                        fontWeight = FontWeight.Medium,
                        color = sceneColors.sceneContent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (narrow) 0.dp else 2.dp)) {
                if (state.connected && onHealth != null) RobotHealthAlertButton(model, onHealth)
                ConnectionStatusChip(state, sceneColors.sceneContent, sceneStyle = true, connectionMode = connectionMode, onClick = onConnectionDetails)
                if (onGuide != null && !preparing) HomeGlassAction(
                    label = tr(Res.string.guide_title),
                    symbol = WorkbenchGlyph.GUIDE,
                    modifier = Modifier.testTag("home-user-guide"),
                    iconOnly = narrow,
                    onClick = onGuide,
                )
                HomeGlassAction(
                    label = tr(Res.string.settings),
                    symbol = WorkbenchGlyph.SETTINGS,
                    modifier = Modifier.testTag("navigate-4"),
                    iconOnly = true,
                    onClick = { onNavigate(4) },
                )
            }
        }
        Column(Modifier.align(Alignment.BottomCenter)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(horizontal = inset, vertical = if (dense) 12.dp else 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (narrow) 10.dp else 6.dp)) {
            val actionLabel = when {
                state.connected -> tr(Res.string.fullscreen_cockpit)
                state.connecting -> tr(Res.string.connecting)
                else -> tr(Res.string.automatic_connection)
            }
            val actionSymbol = if (state.connected) WorkbenchGlyph.CROSSHAIR else WorkbenchGlyph.CONNECT
            val actionTag = if (state.connected) "enter-remote" else "auto-connect"
            val remoteBlocked = state.scriptRunPhase.mayBeExecuting ||
                firmware.blocksControl || calibration.blocksControl || addressing.blocksControl
            val actionEnabled = !preparing && !state.connecting && !state.busy && (!state.connected || !remoteBlocked)
            val actionClick = if (state.connected) onRemote else model::discover
            if (narrow) {
                HomeAction(actionLabel, actionSymbol, actionTag, actionEnabled, actionClick)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    HomeLink(tr(Res.string.script), WorkbenchGlyph.CODE, Modifier.testTag("navigate-1")) { onNavigate(1) }
                    HomeLink(tr(Res.string.chat), WorkbenchGlyph.CHAT, Modifier.testTag("navigate-3")) { onNavigate(3) }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (dense) 8.dp else 20.dp)) {
                    HomeLink(tr(Res.string.script), WorkbenchGlyph.CODE, Modifier.testTag("navigate-1")) { onNavigate(1) }
                    HomeAction(actionLabel, actionSymbol, actionTag, actionEnabled, actionClick)
                    HomeLink(tr(Res.string.chat), WorkbenchGlyph.CHAT, Modifier.testTag("navigate-3")) { onNavigate(3) }
                }
            }
        }
    }
}

@Composable
private fun HomeGlassAction(
    label: String,
    symbol: WorkbenchGlyph,
    modifier: Modifier = Modifier,
    iconOnly: Boolean = false,
    onClick: () -> Unit,
) {
    val sceneColors = HanppieTheme.colors
    Box(
        modifier.widthIn(min = HanppieTheme.sizes.touchTarget)
            .height(HanppieTheme.sizes.touchTarget)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .padding(horizontal = if (iconOnly) 0.dp else 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.height(HanppieTheme.sizes.scenePillHeight)
                .then(if (iconOnly) Modifier.width(HanppieTheme.sizes.scenePillHeight) else Modifier)
                .clip(HanppieTheme.shapes.pill)
                .background(sceneColors.sceneGlass)
                .border(1.dp, sceneColors.sceneGlassBorder, HanppieTheme.shapes.pill)
                .padding(horizontal = if (iconOnly) 0.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            WorkbenchIcon(symbol, sceneColors.sceneContent, Modifier.size(17.dp))
            if (!iconOnly) Text(label, style = HanppieTheme.typography.caption, fontWeight = FontWeight.Medium, color = sceneColors.sceneContent, maxLines = 1)
        }
    }
}

@Composable
private fun HomeLink(label: String, symbol: WorkbenchGlyph, modifier: Modifier = Modifier, iconOnly: Boolean = false, onClick: () -> Unit) {
    val sceneColors = HanppieTheme.colors
    Row(
        modifier.widthIn(min = HanppieTheme.sizes.touchTarget)
            .height(HanppieTheme.sizes.touchTarget)
            .clip(HanppieTheme.shapes.control)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        WorkbenchIcon(symbol, sceneColors.sceneMuted, Modifier.size(17.dp))
        if (!iconOnly) Text(label, style = HanppieTheme.typography.caption, fontWeight = FontWeight.Medium, color = sceneColors.sceneContent, maxLines = 1)
    }
}

@Composable
private fun HomeAction(label: String, symbol: WorkbenchGlyph, tag: String, enabled: Boolean, onClick: () -> Unit) {
    val sceneColors = HanppieTheme.colors
    Row(
        Modifier.widthIn(min = 184.dp)
            .heightIn(min = HanppieTheme.sizes.touchTarget)
            .testTag(tag)
            .clip(HanppieTheme.shapes.pill)
            .background(sceneColors.sceneAccent.copy(alpha = if (enabled) .96f else .55f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
    ) {
        WorkbenchIcon(symbol, sceneColors.sceneOnAccent, Modifier.size(18.dp))
        Text(label, style = HanppieTheme.typography.body, fontWeight = FontWeight.Medium, color = sceneColors.sceneOnAccent)
    }
}
