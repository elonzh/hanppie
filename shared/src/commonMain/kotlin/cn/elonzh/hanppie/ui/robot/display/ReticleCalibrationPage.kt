package cn.elonzh.hanppie.ui.robot.display

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.robot.display.*
import cn.elonzh.hanppie.ui.app.ConsoleController
import cn.elonzh.hanppie.ui.app.PlatformBackHandler
import cn.elonzh.hanppie.ui.design.HanppieDesignTokens
import cn.elonzh.hanppie.ui.design.HanppieTheme
import cn.elonzh.hanppie.ui.design.WorkbenchGlyph
import cn.elonzh.hanppie.ui.design.WorkbenchIcon
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.robot.remote.*
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Calibration owns the preview and a draft, never driving, shooting, or a safety-mode override. */
@Composable
internal fun ReticleCalibrationPage(model: ConsoleController, modifier: Modifier = Modifier, onBack: () -> Unit) {
    val ui by model.robotDisplay.state.collectAsState()
    val connection by model.state.collectAsState()
    val display by model.displaySettings.collectAsState()
    val media by model.mediaSettings.collectAsState()
    val zoom by model.cameraZoom.state.collectAsState()
    val foreground by model.foregroundState.collectAsState()
    val controls = remember { RemoteMediaController() }
    val focus = remember { FocusRequester() }
    LaunchedEffect(model) { model.robotDisplay.refreshSight(); focus.requestFocus() }
    LaunchedEffect(ui.busy, ui.sight == null) { if (!ui.busy) focus.requestFocus() }
    val frame = model.videoFrames.image(connection.connectedAddress)
    var draft by remember(ui.connection, ui.sight) { mutableStateOf(ui.sight?.zoomOut) }
    val point = draft
    val zoomValue = zoom.hundredths?.takeIf { it == 100 || it == 400 }
    var fresh by remember(connection.connectedAddress) { mutableStateOf(false) }
    LaunchedEffect(connection.connectedAddress) {
        while (true) {
            fresh = model.videoFrames.isFresh(connection.connectedAddress)
            delay(100)
        }
    }
    val adjustment = point?.let { SightAdjustment(it, zoomValue ?: 100) }
    val enabled = foreground && connection.connected && !ui.busy && !zoom.busy
    fun live(): Boolean = model.videoFrames.isFresh(connection.connectedAddress) && model.cameraZoom.state.value.hundredths == zoomValue
    fun move(x: Int, y: Int) {
        if (enabled && fresh && zoomValue != null && adjustment?.adjustable == true && live()) draft = adjustment.move(x, y)
    }
    val leave = { model.robotDisplay.cancelRead(); onBack() }
    PlatformBackHandler(true, leave)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(model, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event in listOf(Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP)) model.cameraZoom.cancelTransition()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); model.robotDisplay.cancelRead(); model.cameraZoom.cancelTransition() }
    }
    LaunchedEffect(connection.connected) { if (!connection.connected) leave() }
    LaunchedEffect(foreground, connection.connected, fresh, zoom.busy) {
        if (zoom.busy && (!foreground || !connection.connected || !fresh)) model.cameraZoom.cancelTransition()
    }

    BoxWithConstraints(
        modifier.fillMaxSize().background(Color.Black).clipToBounds().testTag("display-calibration-page")
            .focusRequester(focus).onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) false else when (event.key) {
                    Key.Escape -> { leave(); true }
                    Key.W, Key.DirectionUp -> { move(0, 1); true }
                    Key.S, Key.DirectionDown -> { move(0, -1); true }
                    Key.A, Key.DirectionLeft -> { move(-1, 0); true }
                    Key.D, Key.DirectionRight -> { move(1, 0); true }
                    else -> false
                }
            }.focusable(),
    ) {
        CompositionLocalProvider(
            LocalVideoPreview provides true,
            LocalVideoStreamEnabled provides foreground,
        ) { RobotVideo(model, controls, Modifier.fillMaxSize()) }

        val density = LocalDensity.current
        val compactHeight = maxHeight < HanppieDesignTokens.CompactHeightBreakpoint
        val viewport = VideoViewport.forImage(
            with(density) { maxWidth.toPx() },
            with(density) { maxHeight.toPx() },
            frame?.width ?: media.videoResolution.width,
            frame?.height ?: media.videoResolution.height,
            display.fillVideo,
        )
        val offset = viewport.sightOffset(point, zoomValue ?: 100)

        // Subtle origin marker when reticle is shifted from optical center so offset direction is legible.
        if (offset.x != 0f || offset.y != 0f) {
            Canvas(Modifier.align(Alignment.Center).size(18.dp)) {
                val c = center
                val arm = 6.dp.toPx()
                val stroke = 1.dp.toPx()
                val guide = Color.White.copy(alpha = 0.32f)
                drawLine(guide, Offset(c.x - arm, c.y), Offset(c.x + arm, c.y), stroke)
                drawLine(guide, Offset(c.x, c.y - arm), Offset(c.x, c.y + arm), stroke)
            }
        }

        StaticReticle(
            display.reticle,
            Modifier.align(Alignment.Center)
                .offset { IntOffset(offset.x.toInt(), offset.y.toInt()) }
                .testTag("display-calibration-reticle"),
        )

        val edgeHorizontal = if (compactHeight) 10.dp else 16.dp
        val edgeTop = if (compactHeight) 6.dp else 12.dp
        val edgeBottom = if (compactHeight) 8.dp else 16.dp
        val isError = ui.error != null || zoom.error != null || adjustment?.adjustable == false
        val isConfirmed = ui.confirmed == DisplayTarget.SIGHT && point != null && ui.sight == SightCalibration(point, point) && !isError
        val message = ui.error?.resolve() ?: zoom.error?.resolve() ?: when {
            ui.busy -> tr(if (ui.writing) Res.string.display_writing else Res.string.display_reading)
            !fresh || zoomValue == null -> tr(Res.string.display_sight_video_wait)
            adjustment?.adjustable == false -> tr(Res.string.display_sight_range)
            ui.sight?.let { it.zoomIn != it.zoomOut } == true -> tr(Res.string.display_sight_pairs_differ)
            isConfirmed -> tr(Res.string.display_confirmed)
            else -> tr(Res.string.display_sight_help)
        }

        // Top floating cockpit HUD bar + concise status pill.
        Column(
            Modifier.align(Alignment.TopCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(horizontal = edgeHorizontal, vertical = edgeTop)
                .testTag("display-calibration-header"),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HudIconButton(tr(Res.string.display_sight_exit), WorkbenchGlyph.BACK, action = leave)
                    Box(
                        Modifier.height(HanppieDesignTokens.RemoteHudVisualHeight)
                            .clip(HanppieTheme.shapes.pill)
                            .background(HanppieDesignTokens.RemoteHudSurface.copy(alpha = HanppieDesignTokens.RemoteHudAlpha))
                            .border(1.dp, HanppieDesignTokens.RemoteHudBorder, HanppieTheme.shapes.pill)
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            tr(Res.string.display_calibrate),
                            color = HanppieDesignTokens.RemoteHudContent,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (ui.busy && !ui.writing) {
                        CalibrationHudPillButton(
                            label = tr(Res.string.cancel),
                            enabled = true,
                            onClick = model.robotDisplay::cancelRead,
                        )
                    }
                    if (!ui.busy) {
                        CalibrationHudPillButton(
                            label = tr(Res.string.display_sight_read),
                            enabled = enabled,
                            tag = "display-sight-read",
                            onClick = model.robotDisplay::refreshSight,
                        )
                    }
                    if (point != null) {
                        CalibrationHudPillButton(
                            label = tr(Res.string.display_sight_zero),
                            enabled = enabled,
                            tag = "display-sight-zero",
                            onClick = { draft = SightPoint() },
                        )
                        val canApply = enabled && fresh && zoomValue != null &&
                            adjustment?.adjustable == true && ui.sight != SightCalibration(point, point)
                        CalibrationHudPillButton(
                            label = tr(Res.string.display_sight_apply),
                            enabled = canApply,
                            primary = true,
                            tag = "display-sight-apply",
                            onClick = { if (live()) model.robotDisplay.setSight(SightCalibration(point, point)) },
                        )
                    }
                }
            }

            // Compact centered status pill — never stretches into a tall opaque banner.
            val statusBorder = when {
                isError -> HanppieDesignTokens.RemoteHudDanger.copy(alpha = 0.55f)
                isConfirmed -> HanppieTheme.colors.success.copy(alpha = 0.55f)
                else -> HanppieDesignTokens.RemoteHudBorder
            }
            val statusInk = when {
                isError -> HanppieDesignTokens.RemoteHudDanger
                isConfirmed -> HanppieTheme.colors.success
                else -> HanppieDesignTokens.RemoteHudContent
            }
            Box(
                Modifier.widthIn(max = 520.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(HanppieDesignTokens.RemoteHudSurface.copy(alpha = 0.78f))
                    .border(1.dp, statusBorder, RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                Text(
                    message,
                    Modifier.testTag("display-calibration-status"),
                    color = statusInk,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Bottom floating cockpit controls: Zoom segmented toggle + offset badge on left, ergonomic cross D-pad on right.
        val dpadSize = if (compactHeight) 128.dp else 144.dp
        val stepEnabled = enabled && adjustment?.adjustable == true && zoomValue != null && fresh
        Row(
            Modifier.align(Alignment.BottomCenter)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(horizontal = edgeHorizontal, vertical = edgeBottom)
                .testTag("display-calibration-adjustments"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            // Left: Zoom segmented control + coordinate telemetry pill
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.Start,
            ) {
                if (adjustment != null) {
                    Box(
                        Modifier.height(32.dp)
                            .clip(HanppieTheme.shapes.pill)
                            .background(HanppieDesignTokens.RemoteHudSurface.copy(alpha = HanppieDesignTokens.RemoteHudAlpha))
                            .border(1.dp, HanppieDesignTokens.RemoteHudBorder, HanppieTheme.shapes.pill)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            tr(Res.string.display_sight_offset, adjustment.xSteps, adjustment.ySteps),
                            style = MiuixTheme.textStyles.footnote1.copy(
                                fontSize = 12.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            color = HanppieDesignTokens.RemoteHudContent,
                            maxLines = 1,
                        )
                    }
                }
                CalibrationZoomToggle(
                    zoomValue = zoomValue,
                    enabled = enabled,
                    onSelectZoom = { target -> model.cameraZoom.setZoom(target, smooth = true) },
                )
            }

            // Right: Ergonomic cross D-pad
            if (adjustment != null) {
                CalibrationDPad(
                    size = dpadSize,
                    enabled = stepEnabled,
                    onStep = ::move,
                )
            }
        }
    }
}

@Composable
private fun CalibrationHudPillButton(
    label: String,
    enabled: Boolean,
    primary: Boolean = false,
    tag: String? = null,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val bg = when {
        primary && enabled -> colors.primary
        primary -> colors.primary.copy(alpha = 0.28f)
        enabled -> HanppieDesignTokens.RemoteHudSurface.copy(alpha = HanppieDesignTokens.RemoteHudAlpha)
        else -> HanppieDesignTokens.RemoteHudSurface.copy(alpha = 0.36f)
    }
    val fg = when {
        primary && enabled -> colors.onPrimary
        primary -> HanppieDesignTokens.RemoteHudContent.copy(alpha = 0.45f)
        enabled -> HanppieDesignTokens.RemoteHudContent
        else -> HanppieDesignTokens.RemoteHudMuted.copy(alpha = 0.45f)
    }
    Box(
        Modifier.heightIn(min = HanppieDesignTokens.TouchTarget)
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { if (!enabled) disabled() },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.height(HanppieDesignTokens.RemoteHudVisualHeight)
                .clip(HanppieTheme.shapes.pill)
                .background(bg)
                .then(
                    if (primary) Modifier
                    else Modifier.border(1.dp, HanppieDesignTokens.RemoteHudBorder, HanppieTheme.shapes.pill),
                )
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label,
                color = fg,
                fontSize = 13.sp,
                fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun CalibrationZoomToggle(
    zoomValue: Int?,
    enabled: Boolean,
    onSelectZoom: (Int) -> Unit,
) {
    val options = listOf(100 to tr(Res.string.display_sight_normal), 400 to tr(Res.string.display_sight_zoom))
    val colors = MiuixTheme.colorScheme
    Box(
        Modifier.heightIn(min = HanppieDesignTokens.TouchTarget)
            .testTag("display-calibration-zoom-selector")
            .clickable(enabled = enabled, role = Role.Button) {
                val next = if (zoomValue == 400) 100 else 400
                onSelectZoom(next)
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            Modifier.height(HanppieDesignTokens.RemoteHudVisualHeight)
                .clip(HanppieTheme.shapes.pill)
                .background(HanppieDesignTokens.RemoteHudSurface.copy(alpha = HanppieDesignTokens.RemoteHudAlpha))
                .border(1.dp, HanppieDesignTokens.RemoteHudBorder, HanppieTheme.shapes.pill)
                .padding(3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            options.forEach { (value, label) ->
                val active = zoomValue == value
                Box(
                    Modifier.fillMaxHeight()
                        .testTag("display-calibration-zoom-$value")
                        .clip(HanppieTheme.shapes.pill)
                        .background(if (active) colors.primary else Color.Transparent)
                        .clickable(enabled = enabled, role = Role.RadioButton) { onSelectZoom(value) }
                        .semantics {
                            this.selected = active
                            if (!enabled) disabled()
                        }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        color = when {
                            active && enabled -> colors.onPrimary
                            active -> colors.onPrimary.copy(alpha = 0.6f)
                            enabled -> HanppieDesignTokens.RemoteHudContent
                            else -> HanppieDesignTokens.RemoteHudMuted.copy(alpha = 0.45f)
                        },
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun CalibrationDPad(
    size: androidx.compose.ui.unit.Dp,
    enabled: Boolean,
    onStep: (Int, Int) -> Unit,
) {
    Box(
        Modifier.size(size)
            .clip(CircleShape)
            .background(HanppieDesignTokens.RemoteHudSurface.copy(alpha = 0.52f))
            .border(1.dp, HanppieDesignTokens.RemoteHudBorder, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        // Subtle center reticle dot inside the D-pad ring
        Box(
            Modifier.size(8.dp)
                .clip(CircleShape)
                .background(HanppieDesignTokens.RemoteHudContent.copy(alpha = 0.35f)),
        )
        DPadDirectionButton(
            label = tr(Res.string.display_sight_up),
            glyph = WorkbenchGlyph.ARROW_UP,
            enabled = enabled,
            tag = "display-sight-step-0-1",
            modifier = Modifier.align(Alignment.TopCenter),
            onClick = { onStep(0, 1) },
        )
        DPadDirectionButton(
            label = tr(Res.string.display_sight_down),
            glyph = WorkbenchGlyph.ARROW_DOWN,
            enabled = enabled,
            tag = "display-sight-step-0--1",
            modifier = Modifier.align(Alignment.BottomCenter),
            onClick = { onStep(0, -1) },
        )
        DPadDirectionButton(
            label = tr(Res.string.display_sight_left),
            glyph = WorkbenchGlyph.ARROW_LEFT,
            enabled = enabled,
            tag = "display-sight-step--1-0",
            modifier = Modifier.align(Alignment.CenterStart),
            onClick = { onStep(-1, 0) },
        )
        DPadDirectionButton(
            label = tr(Res.string.display_sight_right),
            glyph = WorkbenchGlyph.ARROW_RIGHT,
            enabled = enabled,
            tag = "display-sight-step-1-0",
            modifier = Modifier.align(Alignment.CenterEnd),
            onClick = { onStep(1, 0) },
        )
    }
}

@Composable
private fun DPadDirectionButton(
    label: String,
    glyph: WorkbenchGlyph,
    enabled: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .size(HanppieDesignTokens.TouchTarget)
            .testTag(tag)
            .clip(CircleShape)
            .then(if (enabled) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .semantics {
                contentDescription = label
                role = Role.Button
                if (!enabled) disabled()
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(36.dp)
                .clip(CircleShape)
                .background(
                    HanppieDesignTokens.RemoteHudSurface.copy(alpha = if (enabled) 0.84f else 0.38f),
                )
                .border(1.dp, HanppieDesignTokens.RemoteHudBorder, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            WorkbenchIcon(
                glyph,
                HanppieDesignTokens.RemoteHudContent.copy(alpha = if (enabled) 1f else 0.35f),
                Modifier.size(18.dp),
            )
        }
    }
}
