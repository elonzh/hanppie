package cn.elonzh.hanppie.ui.robot.remote.input

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.design.HanppieDesignTokens
import cn.elonzh.hanppie.ui.design.WorkbenchGlyph
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.robot.remote.CockpitMenuRow
import cn.elonzh.hanppie.ui.robot.remote.HudNoticePill
import top.yukonga.miuix.kmp.basic.Text

/** Low-frequency gyroscope toggle placed inside the cockpit tools menu. */
@Composable
internal fun AimInputMenuRow(
    input: GimbalAimInput,
    state: AimInputState,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onToggle: () -> Unit,
) {
    if (!input.gyroAvailable) return
    val label = tr(if (state.active) Res.string.aim_gyro_stop else Res.string.aim_gyro_start)
    CockpitMenuRow(
        label = label,
        enabled = enabled,
        tag = "aim-gyro-toggle",
        glyph = WorkbenchGlyph.GYROSCOPE,
        selected = state.active,
        modifier = modifier.semantics { selected = state.active },
        action = onToggle,
    )
}

/** Gyroscope fault notices for the fixed top-center HUD notification slot (no transient preparing noise). */
@Composable
internal fun AimInputNotice(input: GimbalAimInput, state: AimInputState) {
    if (!input.gyroAvailable) return
    val problem = state.problem ?: return
    val label = when (problem) {
        AimInputProblem.SENSOR_UNAVAILABLE -> Res.string.aim_sensor_failed
        AimInputProblem.SENSOR_STALE -> Res.string.aim_sensor_stale
        AimInputProblem.ORIENTATION_CHANGED -> Res.string.aim_orientation_changed
    }
    HudNoticePill(danger = true) {
        Text(
            tr(label),
            Modifier.heightIn(max = 72.dp).verticalScroll(rememberScrollState())
                .padding(vertical = 4.dp).testTag("aim-input-status")
                .semantics { liveRegion = LiveRegionMode.Polite },
            fontSize = 12.sp,
            color = HanppieDesignTokens.RemoteHudContent,
        )
    }
}
