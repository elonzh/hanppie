package cn.elonzh.hanppie.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.app.ConsoleController
import cn.elonzh.hanppie.ui.i18n.tr
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun DisplaySettingsContent(model: ConsoleController, onCalibrate: () -> Unit) {
    val display by model.displaySettings.collectAsState()
    val settingsBusy by model.settingsBusy.collectAsState()
    val connection by model.state.collectAsState()
    fun change(value: DisplaySettings) {
        model.settingsMessage.value = null
        model.displaySettings.value = value
        model.saveSettings(silent = true)
    }
    SettingsGroup(tr(Res.string.settings_group_video)) {
        SettingsDropdown(tr(Res.string.display_framing), "display-framing", display.fillVideo.toString(),
            listOf("false" to tr(Res.string.display_fit), "true" to tr(Res.string.display_fill)), !settingsBusy) {
            change(display.copy(fillVideo = it.toBoolean()))
        }
    }
    SettingsGroup(tr(Res.string.settings_group_hud)) {
        SettingsDropdown(tr(Res.string.display_reticle), "display-reticle", display.reticle.name,
            ReticleStyle.entries.map { it.name to tr(if (it == ReticleStyle.CROSS) Res.string.display_cross else Res.string.display_round) }, !settingsBusy) {
            change(display.copy(reticle = ReticleStyle.valueOf(it)))
        }
        SettingsDivider()
        SettingsSwitchRow(tr(Res.string.display_angle), "display-angle", display.showGimbalAngle, !settingsBusy) {
            change(display.copy(showGimbalAngle = it))
        }
        SettingsDivider()
        SettingsSwitchRow(tr(Res.string.display_arm_position), "display-arm-position", display.showArmPosition, !settingsBusy) {
            change(display.copy(showArmPosition = it))
        }
    }
    SettingsGroup(tr(Res.string.display_device)) {
        if (!connection.connected) Text(tr(Res.string.display_connect), Modifier.padding(16.dp), fontSize = 14.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        else SettingsNavigationRow(tr(Res.string.display_calibrate), tr(Res.string.settings_calibration_summary), "display-calibrate", onClick = onCalibrate)
    }
}
