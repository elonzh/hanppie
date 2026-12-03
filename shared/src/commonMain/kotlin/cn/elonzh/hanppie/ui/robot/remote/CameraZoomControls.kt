package cn.elonzh.hanppie.ui.robot.remote

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.design.HanppieDesignTokens
import cn.elonzh.hanppie.ui.i18n.tr
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text

internal fun zoomMultiplier(hundredths: Int): String = if (hundredths % 100 == 0) "${hundredths / 100}×"
    else "${hundredths / 100}.${(hundredths % 100).toString().padStart(2, '0').trimEnd('0')}×"

@Composable
internal fun CameraZoomButton(state: CameraZoomState, enabled: Boolean, onOpen: () -> Unit) {
    val label = state.hundredths?.let(::zoomMultiplier) ?: "—×"
    val description = when {
        state.busy -> tr(Res.string.camera_zoom_changing)
        state.error != null -> tr(Res.string.camera_zoom_error_title)
        state.hundredths == null -> tr(Res.string.camera_zoom_waiting)
        else -> tr(Res.string.camera_zoom_value, state.hundredths / 100f)
    }
    HudTextButton(label, enabled, "camera-zoom", description,
        Modifier.width(61.dp).background(HanppieDesignTokens.RemoteHudSurface.copy(alpha = .82f), RoundedCornerShape(24.dp)), onOpen)
}

@Composable
internal fun CameraZoomPanel(state: CameraZoomState, enabled: Boolean, contentMaxHeight: Dp, modifier: Modifier = Modifier,
    onClose: () -> Unit, onZoom: (Int) -> Unit) {
    var draft by remember(state.connection) { mutableStateOf<Int?>(null) }
    val target = draft ?: state.targetHundredths
    val current = state.hundredths
    val adjusting = enabled && !state.busy && current != null
    LaunchedEffect(adjusting) { if (!adjusting) draft = null }
    fun submit(hundredths: Int) {
        draft = null
        onZoom(hundredths)
    }
    CockpitPanel(tr(Res.string.camera_zoom_title), modifier.testTag("camera-zoom-panel"), onClose = onClose) {
        Column(Modifier.heightIn(max = contentMaxHeight).verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth().heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(current?.let { tr(Res.string.camera_zoom_value, it / 100f) } ?: tr(Res.string.camera_zoom_waiting),
                    Modifier.weight(1f).testTag("camera-zoom-current"), fontSize = 13.sp)
                if (target != null && (state.busy || draft != null)) Text(tr(Res.string.camera_zoom_target, zoomMultiplier(target)),
                    Modifier.testTag("camera-zoom-target"), fontSize = 13.sp)
            }
            Slider((target ?: current ?: 100).toFloat(), { draft = it.roundToInt() },
                enabled = adjusting, valueRange = 100f..400f, modifier = Modifier.fillMaxWidth().testTag("camera-zoom-slider"),
                onValueChangeFinished = { if (adjusting) draft?.let(::submit) })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HudTextButton(tr(Res.string.camera_zoom_reset), enabled && !state.busy, "camera-zoom-reset",
                    tr(Res.string.camera_zoom_to_normal)) { submit(100) }
                HudTextButton("2×", adjusting, "camera-zoom-two", modifier = Modifier.width(48.dp)) { submit(200) }
                HudTextButton("4×", adjusting, "camera-zoom-four", tr(Res.string.camera_zoom_to_four), Modifier.width(48.dp)) { submit(400) }
            }
            state.error?.let { error ->
                Text(error.resolve(), Modifier.testTag("camera-zoom-error").semantics { liveRegion = LiveRegionMode.Polite },
                    fontSize = 13.sp)
                state.targetHundredths?.let { failedTarget ->
                    HudTextButton(tr(Res.string.album_retry), enabled && !state.busy && (failedTarget == 100 || current != null),
                        "camera-zoom-retry") { submit(failedTarget) }
                }
            }
        }
    }
}
