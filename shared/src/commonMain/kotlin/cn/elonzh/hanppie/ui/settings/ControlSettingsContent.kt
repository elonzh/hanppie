package cn.elonzh.hanppie.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.robot.remote.ChassisParameter
import cn.elonzh.hanppie.ui.app.ConsoleController
import cn.elonzh.hanppie.ui.design.HanppieTheme
import cn.elonzh.hanppie.ui.design.WorkbenchGlyph
import cn.elonzh.hanppie.ui.design.WorkbenchIconButton
import cn.elonzh.hanppie.ui.design.WorkbenchSegmentedTabs
import cn.elonzh.hanppie.ui.design.adjustableValue
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.robot.remote.MotionSettingsPhase
import cn.elonzh.hanppie.ui.robot.remote.RobotMotionController
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

@Composable
internal fun ControlSettingsContent(model: ConsoleController, onMotion: () -> Unit) {
    val control by model.controlSettings.collectAsState()
    val busy by model.settingsBusy.collectAsState()
    var keyboard by remember { mutableStateOf(false) }
    var pendingSave by remember { mutableStateOf(false) }
    LaunchedEffect(control, pendingSave) {
        if (!pendingSave) return@LaunchedEffect
        delay(250)
        pendingSave = false
        model.saveSettings(silent = true)
    }
    DisposableEffect(model) {
        onDispose {
            if (pendingSave) {
                pendingSave = false
                model.saveSettings(silent = true)
            }
        }
    }
    fun updateImmediate(next: ControlSettings) {
        model.settingsMessage.value = null
        pendingSave = false
        model.controlSettings.value = next
        model.saveSettings(silent = true)
    }
    fun updateDebounced(next: ControlSettings) {
        model.settingsMessage.value = null
        model.controlSettings.value = next
        pendingSave = true
    }
    val profile = if (keyboard) control.inputSensitivities.keyboard else control.inputSensitivities.screen
    fun change(value: InputSensitivity, immediate: Boolean = false) {
        val next = control.copy(inputSensitivities = if (keyboard)
            control.inputSensitivities.copy(keyboard = value) else control.inputSensitivities.copy(screen = value))
        if (immediate) updateImmediate(next) else updateDebounced(next)
    }
    SettingsGroup(tr(Res.string.settings_group_input)) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
            WorkbenchSegmentedTabs(
                tabs = listOf(tr(Res.string.input_screen), tr(Res.string.input_keyboard)),
                selectedIndex = if (keyboard) 1 else 0,
                onSelect = { if (!busy) keyboard = it == 1 },
                modifier = Modifier.testTag("input-profile-tabs"),
                tabTags = listOf("input-profile-false", "input-profile-true"),
            )
        }
        SettingsDivider()
        SettingsDropdown(tr(Res.string.input_response), "input-response", profile.preset.name,
            SensitivityPreset.entries.map { it.name to tr(if (it == SensitivityPreset.STANDARD) Res.string.input_standard else Res.string.input_custom) },
            !busy) { change(profile.copy(preset = SensitivityPreset.valueOf(it)), immediate = true) }
        Text(tr(Res.string.input_response_scope), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        if (profile.preset == SensitivityPreset.CUSTOM) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InputAxis.entries.forEach { axis ->
                    val changeAxis: (Float) -> Unit = { value -> change(profile.copy(custom = profile.custom.with(axis, value.roundToInt())), immediate = false) }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(inputAxisLabel(axis), Modifier.weight(1f), fontSize = 14.sp)
                        Text(profile.custom[axis].toString(), fontSize = 14.sp)
                    }
                    Slider(profile.custom[axis].toFloat(), changeAxis,
                        valueRange = 0f..100f, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("input-axis-${axis.name}")
                            .adjustableValue(inputAxisLabel(axis), profile.custom[axis].toFloat(), 0f..100f,
                                profile.custom[axis].toString(), !busy, steps = 99,
                                onChange = changeAxis))
                }
                Button({ change(profile.copy(custom = AxisSensitivity()), immediate = true) }, Modifier.heightIn(min = 48.dp).testTag("input-custom-default"), !busy) {
                    Text(tr(Res.string.input_custom_default))
                }
            }
        }
        AimInputPreferences(control.aimInput, !busy,
            onSensitivity = { value -> updateDebounced(control.copy(aimInput = value)) },
            onDirection = { value -> updateImmediate(control.copy(aimInput = value)) },
        )
        if (cn.elonzh.hanppie.ui.robot.remote.input.LocalPressureTouchAvailable.current()) {
            SettingsDivider()
            SettingsSwitchRow(tr(Res.string.pressure_fire), "pressure-fire", control.pressureFire, !busy) {
                updateImmediate(control.copy(pressureFire = it))
            }
            if (control.pressureFire) {
                SettingsDivider()
                SettingsDropdown(tr(Res.string.pressure_fire_sensitivity), "pressure-fire-sensitivity",
                    control.pressureFireSensitivity.toString(), (1..4).map { it.toString() to it.toString() }, !busy) {
                    updateImmediate(control.copy(pressureFireSensitivity = it.toInt()))
                }
            }
            Text(tr(Res.string.pressure_fire_help), Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("pressure-fire-help"), fontSize = 13.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
    SettingsGroup(tr(Res.string.settings_group_limits)) {
        SettingsDropdown(tr(Res.string.gimbal_sensitivity), "gimbal-sensitivity", control.gimbalSpeed.toString(),
            listOf(15, 30, 45, 60, 90, 120).map { it.toString() to tr(Res.string.degrees_per_second_value, it) }, !busy) { value ->
            updateImmediate(control.copy(gimbalSpeed = value.toInt()))
        }
        SettingsDivider()
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            control.translationSpeeds.indices.forEach { index ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr(Res.string.gear_value, index + 1), Modifier.widthIn(min = 38.dp), style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    CompactNumberField(control.translationSpeeds[index], tr(Res.string.meters_per_second), Modifier.weight(1f)) { value ->
                        val next = control.translationSpeeds.toMutableList().also { it[index] = value }
                        runCatching { control.copy(translationSpeeds = next) }.onSuccess { updateDebounced(it) }
                    }
                    CompactNumberField(control.rotationSpeeds[index], tr(Res.string.degrees_per_second), Modifier.weight(1f)) { value ->
                        val next = control.rotationSpeeds.toMutableList().also { it[index] = value }
                        runCatching { control.copy(rotationSpeeds = next) }.onSuccess { updateDebounced(it) }
                    }
                }
            }
            CompactNumberField(control.joystickDeadZone, tr(Res.string.joystick_dead_zone), Modifier.fillMaxWidth()) { value ->
                runCatching { control.copy(joystickDeadZone = value) }.onSuccess { updateDebounced(it) }
            }
        }
    }
    SettingsGroup(tr(Res.string.maintenance_service_group)) {
        SettingsNavigationRow(tr(Res.string.motion_device_title), tr(Res.string.motion_device_scope), "settings-motion-open", onClick = onMotion)
    }
}

@Composable
private fun AimInputPreferences(
    value: AimInputSettings,
    enabled: Boolean,
    onSensitivity: (AimInputSettings) -> Unit,
    onDirection: (AimInputSettings) -> Unit,
) {
    val factory = cn.elonzh.hanppie.ui.robot.remote.input.LocalAimGyroscope.current
    val gyro = remember(factory) { factory() }
    if (gyro.available) {
        SettingsDivider()
        Spacer(Modifier.height(8.dp))
        AimSensitivity(tr(Res.string.aim_gyro_sensitivity), "aim-gyro-sensitivity", value.gyroSensitivity, enabled) { onSensitivity(value.copy(gyroSensitivity = it)) }
        SettingsDivider()
        SettingsDropdown(tr(Res.string.aim_vertical_direction), "aim-gyro-direction", value.gyroInvertY.toString(),
            listOf("false" to tr(Res.string.aim_direction_normal), "true" to tr(Res.string.aim_direction_inverted)), enabled) {
            onDirection(value.copy(gyroInvertY = it.toBoolean()))
        }
        Text(tr(Res.string.aim_preferences_help), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}

@Composable
private fun AimSensitivity(label: String, tag: String, current: Int, enabled: Boolean, onChange: (Int) -> Unit) {
    val change: (Float) -> Unit = { onChange(it.roundToInt()) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 14.sp); Text(current.toString(), fontSize = 14.sp)
    }
    Slider(current.toFloat(), change, valueRange = 0f..100f, enabled = enabled,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(min = 48.dp).testTag(tag)
            .adjustableValue(label, current.toFloat(), 0f..100f, current.toString(), enabled, steps = 99,
                onChange = change))
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun RobotMotionSettingsContent(controller: RobotMotionController, connected: Boolean) {
    val state by controller.state.collectAsState()
    LaunchedEffect(controller, connected) { if (connected) controller.refresh() }
    DisposableEffect(controller) { onDispose { controller.cancelRead() } }
    Column(Modifier.fillMaxWidth().testTag("motion-settings"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                tr(Res.string.motion_device_scope),
                Modifier.weight(1f).testTag("motion-settings-title"),
                fontSize = 13.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            if (connected && !state.busy) {
                Box(Modifier.size(HanppieTheme.sizes.touchTarget), contentAlignment = Alignment.Center) {
                    WorkbenchIconButton(
                        label = tr(Res.string.refresh),
                        glyph = WorkbenchGlyph.REFRESH,
                        onClick = controller::refresh,
                        quiet = true,
                        tag = "motion-refresh",
                    )
                }
            }
        }
        state.error?.let { SettingsNotice(it.resolve(), Modifier.testTag("motion-settings-error"), error = true) }
        when {
            !connected -> SettingsNotice(tr(Res.string.motion_connect_first))
            state.busy -> Card(Modifier.fillMaxWidth(), colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer)) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(size = 20.dp, strokeWidth = 2.dp)
                    Text(tr(if (state.phase == MotionSettingsPhase.READING) Res.string.motion_reading else Res.string.motion_writing),
                        Modifier.weight(1f).testTag("motion-settings-busy"), fontSize = 14.sp)
                    if (state.phase == MotionSettingsPhase.READING) Button(controller::cancelRead,
                        Modifier.heightIn(min = 48.dp).testTag("motion-cancel-read")) { Text(tr(Res.string.cancel)) }
                }
            }
            else -> {
                val configuration = state.configuration
                if (configuration != null) {
                    SettingsGroup(tr(Res.string.motion_level)) {
                        var level by remember(configuration) { mutableStateOf(configuration.speedLevelRaw) }
                        SettingsDropdown(tr(Res.string.motion_level), "motion-level", level.toString(), (1..4).map { it.toString() to motionLevelLabel(it) }) { level = it.toInt() }
                        SettingsDivider()
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(tr(Res.string.motion_current, motionLevelLabel(configuration.speedLevelRaw)), fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            Button({ controller.setSpeedLevel(level) }, Modifier.heightIn(min = 48.dp).testTag("motion-write-level"),
                                level in 1..4 && level != configuration.speedLevelRaw,
                                colors = ButtonDefaults.buttonColorsPrimary()) { Text(tr(Res.string.motion_write_level)) }
                        }
                    }
                    SettingsGroup(tr(Res.string.motion_parameter)) {
                        var parameter by remember { mutableStateOf(ChassisParameter.FORWARD_SPEED) }
                        SettingsDropdown(tr(Res.string.motion_parameter), "motion-parameter", parameter.name,
                            ChassisParameter.entries.map { it.name to motionParameterLabel(it) }) { parameter = ChassisParameter.valueOf(it) }
                        configuration.parameters[parameter]?.let { reading ->
                            SettingsDivider()
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(tr(Res.string.motion_current, motionNumber(reading.value)), Modifier.testTag("motion-parameter-current"), fontSize = 14.sp)
                                Text(tr(Res.string.motion_range, motionNumber(reading.range.minimum), motionNumber(reading.range.maximum), motionNumber(reading.range.defaultValue)),
                                    Modifier.testTag("motion-parameter-range"), fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                if (configuration.speedLevelRaw == 4) {
                                    var draft by remember(configuration, parameter) { mutableStateOf(motionNumber(reading.value)) }
                                    val value = draft.toFloatOrNull()?.takeIf(reading.range::accepts)
                                    TextField(draft, { draft = it }, label = tr(Res.string.motion_value), singleLine = true,
                                        modifier = Modifier.fillMaxWidth().testTag("motion-parameter-value"))
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button({ draft = motionNumber(reading.range.defaultValue) }, Modifier.heightIn(min = 48.dp).testTag("motion-use-default")) {
                                            Text(tr(Res.string.motion_use_default))
                                        }
                                        Button({ value?.let { controller.setParameter(parameter, it) } }, Modifier.heightIn(min = 48.dp).testTag("motion-write-parameter"),
                                            value != null && value != reading.value,
                                            colors = ButtonDefaults.buttonColorsPrimary()) { Text(tr(Res.string.motion_write_parameter)) }
                                    }
                                } else Text(tr(Res.string.motion_custom_required), fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun inputAxisLabel(axis: InputAxis): String = tr(when (axis) {
    InputAxis.FORWARD -> Res.string.input_axis_forward; InputAxis.LATERAL -> Res.string.input_axis_lateral
    InputAxis.YAW -> Res.string.input_axis_yaw; InputAxis.PITCH -> Res.string.input_axis_pitch
})
private fun motionLevelLabel(level: Int): String = when (level) {
    1 -> tr(Res.string.motion_level_low); 2 -> tr(Res.string.motion_level_medium); 3 -> tr(Res.string.motion_level_high)
    4 -> tr(Res.string.motion_level_custom); else -> tr(Res.string.motion_level_unknown, level)
}
private fun motionParameterLabel(parameter: ChassisParameter): String = tr(when (parameter) {
    ChassisParameter.FORWARD_SPEED -> Res.string.motion_forward; ChassisParameter.BACKWARD_SPEED -> Res.string.motion_backward
    ChassisParameter.LATERAL_SPEED -> Res.string.motion_lateral; ChassisParameter.FORWARD_ACCELERATION -> Res.string.motion_acc_forward
    ChassisParameter.LATERAL_ACCELERATION -> Res.string.motion_acc_lateral; ChassisParameter.FORWARD_BRAKING -> Res.string.motion_brake_forward
    ChassisParameter.LATERAL_BRAKING -> Res.string.motion_brake_lateral
})
private fun motionNumber(value: Float): String = value.toString().removeSuffix(".0")
