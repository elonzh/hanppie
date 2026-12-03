package cn.elonzh.hanppie.ui.robot.remote

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.design.GraphiteOrangeDarkColors
import cn.elonzh.hanppie.ui.design.HanppieDesignTokens
import cn.elonzh.hanppie.ui.i18n.tr
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal fun zoomMultiplier(hundredths: Int): String = if (hundredths % 100 == 0) "${hundredths / 100}×"
    else "${hundredths / 100}.${(hundredths % 100).toString().padStart(2, '0').trimEnd('0')}×"

@Composable
internal fun CameraZoomButton(state: CameraZoomState, enabled: Boolean, selected: Boolean = false, onOpen: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val label = state.hundredths?.let(::zoomMultiplier) ?: "—×"
    val description = when {
        state.busy -> tr(Res.string.camera_zoom_changing)
        state.error != null -> tr(Res.string.camera_zoom_error_title)
        state.hundredths == null -> tr(Res.string.camera_zoom_waiting)
        else -> tr(Res.string.camera_zoom_value, state.hundredths / 100f)
    }
    val ink = when {
        selected -> colors.onPrimary
        enabled -> HanppieDesignTokens.RemoteHudContent
        else -> HanppieDesignTokens.RemoteHudMuted
    }
    Box(
        Modifier
            .size(HanppieDesignTokens.TouchTarget)
            .testTag("camera-zoom")
            .semantics {
                role = Role.Button
                contentDescription = description
                if (!enabled) disabled()
            }
            .clickable(enabled = enabled, role = Role.Button, onClick = onOpen)
            .drawBehind {
                val radius = HanppieDesignTokens.RemoteHudVisualHeight.toPx() / 2f
                val fill = if (selected) colors.primary.copy(alpha = 0.85f)
                    else HanppieDesignTokens.RemoteHudSurface.copy(alpha = HanppieDesignTokens.RemoteHudAlpha)
                drawCircle(fill, radius)
                drawCircle(HanppieDesignTokens.RemoteHudBorder, radius, style = Stroke(1.dp.toPx()))
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = ink,
            fontSize = if (label.length > 2) 10.5.sp else 12.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

/** Minimal headerless zoom popover: slider + 1× / 2× / 4× presets; tap outside to dismiss. */
@Composable
internal fun CameraZoomPanel(
    state: CameraZoomState,
    enabled: Boolean,
    contentMaxHeight: Dp,
    modifier: Modifier = Modifier,
    onZoom: (Int) -> Unit,
) {
    var draft by remember(state.connection) { mutableStateOf<Int?>(null) }
    val target = draft ?: state.targetHundredths
    val current = state.hundredths
    val adjusting = enabled && !state.busy && current != null
    LaunchedEffect(adjusting) { if (!adjusting) draft = null }
    fun submit(hundredths: Int) {
        draft = null
        onZoom(hundredths)
    }
    val shape = RoundedCornerShape(14.dp)
    val panelWidth = if (LocalDensity.current.fontScale > 1.15f) 216.dp else 188.dp
    MiuixTheme(colors = GraphiteOrangeDarkColors, textStyles = MiuixTheme.textStyles) {
        CompositionLocalProvider(LocalContentColor provides HanppieDesignTokens.RemoteHudContent) {
            Column(
                modifier
                    .width(panelWidth)
                    .clip(shape)
                    .background(HanppieDesignTokens.RemoteHudSurface.copy(alpha = HanppieDesignTokens.RemoteHudPanelAlpha), shape)
                    .border(1.dp, HanppieDesignTokens.RemoteHudPanelBorder, shape)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .heightIn(max = contentMaxHeight)
                    .verticalScroll(rememberScrollState())
                    .testTag("camera-zoom-panel"),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (target != null && (state.busy || draft != null)) {
                    Text(
                        zoomMultiplier(target),
                        Modifier.align(Alignment.CenterHorizontally).testTag("camera-zoom-target"),
                        fontSize = 12.sp,
                        color = HanppieDesignTokens.RemoteHudContent,
                        maxLines = 1,
                    )
                }
                Slider(
                    (target ?: current ?: 100).toFloat(),
                    { draft = it.roundToInt() },
                    enabled = adjusting,
                    valueRange = 100f..400f,
                    modifier = Modifier.fillMaxWidth().testTag("camera-zoom-slider"),
                    onValueChangeFinished = { if (adjusting) draft?.let(::submit) },
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CockpitPillButton(
                        label = "1×",
                        enabled = enabled && !state.busy,
                        tag = "camera-zoom-reset",
                        description = tr(Res.string.camera_zoom_to_normal),
                        selected = current == 100,
                        modifier = Modifier.weight(1f),
                    ) { submit(100) }
                    CockpitPillButton(
                        label = "2×",
                        enabled = adjusting,
                        tag = "camera-zoom-two",
                        selected = current == 200,
                        modifier = Modifier.weight(1f),
                    ) { submit(200) }
                    CockpitPillButton(
                        label = "4×",
                        enabled = adjusting,
                        tag = "camera-zoom-four",
                        description = tr(Res.string.camera_zoom_to_four),
                        selected = current == 400,
                        modifier = Modifier.weight(1f),
                    ) { submit(400) }
                }
                state.error?.let { error ->
                    Text(
                        error.resolve(),
                        Modifier.padding(top = 2.dp).testTag("camera-zoom-error")
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        fontSize = 12.sp,
                        color = HanppieDesignTokens.RemoteHudDanger,
                    )
                    state.targetHundredths?.let { failedTarget ->
                        CockpitPillButton(
                            tr(Res.string.album_retry),
                            enabled && !state.busy && (failedTarget == 100 || current != null),
                            "camera-zoom-retry",
                            modifier = Modifier.fillMaxWidth(),
                        ) { submit(failedTarget) }
                    }
                }
            }
        }
    }
}
