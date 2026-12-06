package cn.elonzh.hanppie.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.robot.media.AntiFlicker
import cn.elonzh.hanppie.robot.media.CameraDate
import cn.elonzh.hanppie.ui.design.HanppieTheme
import cn.elonzh.hanppie.ui.design.WorkbenchGlyph
import cn.elonzh.hanppie.ui.design.WorkbenchIconButton
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.robot.camera.CameraRequest
import cn.elonzh.hanppie.ui.robot.camera.RobotCameraController
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun CameraSettingsContent(controller: RobotCameraController, connected: Boolean, enabled: Boolean) {
    val state by controller.state.collectAsState()
    LaunchedEffect(controller, state.connection, connected) { if (connected) controller.refresh() }
    val loading = state.date == CameraRequest.Loading || state.antiFlicker == CameraRequest.Loading
    SettingsGroup(
        title = tr(Res.string.robot_camera_settings),
        headerAction = if (connected) {
            {
                Box(Modifier.size(HanppieTheme.sizes.touchTarget), contentAlignment = Alignment.Center) {
                    if (loading) {
                        CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
                    } else {
                        WorkbenchIconButton(
                            label = tr(Res.string.refresh),
                            glyph = WorkbenchGlyph.REFRESH,
                            onClick = controller::refresh,
                            enabled = enabled,
                            quiet = true,
                            tag = "camera-settings-refresh",
                        )
                    }
                }
            }
        } else null,
    ) {
        Column(Modifier.fillMaxWidth().testTag("camera-settings")) {
            if (!connected) {
                Text(
                    tr(Res.string.camera_settings_connect_first),
                    Modifier.padding(16.dp),
                    fontSize = 14.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            } else {
                when (val setting = state.antiFlicker) {
                    is CameraRequest.Value -> SettingsDropdown(
                        label = tr(Res.string.camera_anti_flicker),
                        tag = "camera-anti-flicker",
                        selected = when (val mode = AntiFlicker.fromWire(setting.value)) {
                            AntiFlicker.AUTO -> tr(Res.string.camera_anti_flicker_auto)
                            null -> tr(Res.string.unknown)
                            else -> mode.name
                        },
                        values = listOf(
                            AntiFlicker.HZ_50.name to tr(Res.string.camera_anti_flicker_50),
                            AntiFlicker.HZ_60.name to tr(Res.string.camera_anti_flicker_60),
                        ),
                        enabled = enabled,
                    ) { controller.setAntiFlicker(AntiFlicker.valueOf(it)) }
                    is CameraRequest.Failed -> Box(Modifier.padding(16.dp)) {
                        SettingsNotice(setting.message.resolve(), Modifier.testTag("camera-anti-error"), error = true)
                    }
                    else -> Text(
                        tr(Res.string.camera_anti_flicker_reading),
                        Modifier.padding(horizontal = 16.dp, vertical = 14.dp).testTag("camera-anti-busy"),
                        fontSize = 14.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                SettingsDivider()
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    when (val setting = state.date) {
                        is CameraRequest.Value -> Text(
                            tr(Res.string.camera_date_value, setting.value?.display() ?: tr(Res.string.camera_date_unset)),
                            Modifier.testTag("camera-date-value"),
                            fontSize = 14.sp,
                        )
                        is CameraRequest.Failed -> SettingsNotice(setting.message.resolve(), Modifier.testTag("camera-date-error"), error = true)
                        else -> Text(
                            tr(Res.string.camera_date_reading),
                            Modifier.testTag("camera-date-busy"),
                            fontSize = 14.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    Text(
                        tr(when (state.timeSynced) {
                            true -> Res.string.camera_time_synced
                            false -> Res.string.camera_time_unsynced
                            null -> Res.string.camera_time_unknown
                        }),
                        Modifier.testTag("camera-time-status"),
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    Button(
                        onClick = controller::syncClock,
                        enabled = enabled && state.date != CameraRequest.Loading,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("camera-sync-clock"),
                    ) {
                        Text(tr(Res.string.camera_sync_clock))
                    }
                }
            }
        }
    }
}

private fun CameraDate.display(): String =
    "${year.toString().padStart(4, '0')}-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')} " +
        "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}:${second.toString().padStart(2, '0')}"
