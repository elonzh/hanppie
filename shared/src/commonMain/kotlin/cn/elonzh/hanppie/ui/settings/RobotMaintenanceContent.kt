package cn.elonzh.hanppie.ui.settings

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.app.ConsoleController
import cn.elonzh.hanppie.ui.i18n.tr

/** Clean task index for robot status, hardware maintenance, and add-on accessories. */
@Composable
internal fun RobotMaintenanceContent(
    model: ConsoleController,
    select: (SettingsDetail) -> Unit,
    onAddressing: (() -> Unit)? = null,
    onCalibration: (() -> Unit)? = null,
    onFirmware: (() -> Unit)? = null,
    onArm: (() -> Unit)? = null,
    onExtensions: (() -> Unit)? = null,
) {
    val console by model.state.collectAsState()
    val health by model.robotHealth.state.collectAsState()
    if (!console.connected) SettingsNotice(tr(Res.string.maintenance_connect), Modifier.testTag("maintenance-connect"))

    SettingsGroup(tr(Res.string.maintenance_status_group)) {
        val alerts = health.issues.count { it.severity >= 2 }
        SettingsNavigationRow(
            tr(Res.string.health_title),
            tr(if (console.connected && alerts > 0) Res.string.health_alerts else Res.string.maintenance_health_summary, alerts),
            "settings-maintenance-health",
        ) { select(SettingsDetail.HEALTH) }
    }

    if (onAddressing != null || onCalibration != null || onFirmware != null) {
        SettingsGroup(tr(Res.string.maintenance_service_group)) {
            val addressing by model.robotAddressing.state.collectAsState()
            val calibration by model.robotCalibration.state.collectAsState()
            val firmware by model.robotFirmware.state.collectAsState()
            var added = false
            onAddressing?.let {
                SettingsNavigationRow(
                    tr(if (addressing.blocksControl) Res.string.addressing_continue else Res.string.addressing_title),
                    tr(Res.string.maintenance_addressing_summary),
                    "settings-addressing-open",
                    onClick = it,
                )
                added = true
            }
            onCalibration?.let {
                if (added) SettingsDivider()
                SettingsNavigationRow(
                    tr(if (calibration.blocksControl) Res.string.calibration_continue else Res.string.calibration_title),
                    tr(Res.string.maintenance_calibration_summary),
                    "settings-calibration-open",
                    onClick = it,
                )
                added = true
            }
            onFirmware?.let {
                if (added) SettingsDivider()
                SettingsNavigationRow(
                    tr(if (firmware.blocksControl) Res.string.firmware_continue else Res.string.firmware_title),
                    tr(Res.string.maintenance_firmware_summary),
                    "settings-firmware-open",
                    onClick = it,
                )
            }
        }
    }

    if (onArm != null || onExtensions != null) {
        SettingsGroup(tr(Res.string.maintenance_accessories_group)) {
            var added = false
            onArm?.let {
                SettingsNavigationRow(
                    tr(Res.string.arm_title),
                    tr(Res.string.maintenance_arm_summary),
                    "settings-arm-open",
                    onClick = it,
                )
                added = true
            }
            onExtensions?.let {
                if (added) SettingsDivider()
                SettingsNavigationRow(
                    tr(Res.string.extensions_title),
                    tr(Res.string.maintenance_extensions_summary),
                    "settings-extensions-open",
                    onClick = it,
                )
            }
        }
    }
}
