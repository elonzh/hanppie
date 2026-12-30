package cn.elonzh.hanppie.ui.settings

import ai.koog.prompt.llm.LLModel
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import cn.elonzh.hanppie.ui.design.PasswordTextField
import cn.elonzh.hanppie.ui.design.readPlainText
import cn.elonzh.hanppie.ui.design.adjustableValue
import cn.elonzh.hanppie.resources.Res
import cn.elonzh.hanppie.resources.virtual_model
import cn.elonzh.hanppie.resources.paste
import cn.elonzh.hanppie.resources.camera_storage
import cn.elonzh.hanppie.resources.maintenance_service_group
import cn.elonzh.hanppie.resources.maintenance_storage_summary
import cn.elonzh.hanppie.resources.robot_camera_settings
import cn.elonzh.hanppie.resources.robot_audio_settings
import cn.elonzh.hanppie.resources.settings_camera_summary
import cn.elonzh.hanppie.resources.settings_audio_summary
import cn.elonzh.hanppie.resources.action_backward
import cn.elonzh.hanppie.resources.action_fire
import cn.elonzh.hanppie.resources.action_forward
import cn.elonzh.hanppie.resources.action_gear_1
import cn.elonzh.hanppie.resources.action_gear_2
import cn.elonzh.hanppie.resources.action_gear_3
import cn.elonzh.hanppie.resources.action_gear_4
import cn.elonzh.hanppie.resources.action_gear_5
import cn.elonzh.hanppie.resources.action_gimbal_down
import cn.elonzh.hanppie.resources.action_gimbal_left
import cn.elonzh.hanppie.resources.action_gimbal_right
import cn.elonzh.hanppie.resources.action_gimbal_up
import cn.elonzh.hanppie.resources.action_photo
import cn.elonzh.hanppie.resources.action_push_to_talk
import cn.elonzh.hanppie.resources.action_recording
import cn.elonzh.hanppie.resources.action_robot_microphone
import cn.elonzh.hanppie.resources.action_rotate_clockwise
import cn.elonzh.hanppie.resources.action_rotate_counterclockwise
import cn.elonzh.hanppie.resources.action_stop
import cn.elonzh.hanppie.resources.action_strafe_left
import cn.elonzh.hanppie.resources.action_strafe_right
import cn.elonzh.hanppie.resources.action_switch_ammo
import cn.elonzh.hanppie.resources.api_endpoint
import cn.elonzh.hanppie.resources.api_key
import cn.elonzh.hanppie.resources.cancel
import cn.elonzh.hanppie.resources.cancel_current_run
import cn.elonzh.hanppie.resources.choose_model
import cn.elonzh.hanppie.resources.color_apply
import cn.elonzh.hanppie.resources.color_brightness
import cn.elonzh.hanppie.resources.color_hue
import cn.elonzh.hanppie.resources.color_saturation
import cn.elonzh.hanppie.resources.control_shortcuts
import cn.elonzh.hanppie.resources.conversation_shortcuts
import cn.elonzh.hanppie.resources.conversations
import cn.elonzh.hanppie.resources.custom_model_id
import cn.elonzh.hanppie.resources.degrees_per_second
import cn.elonzh.hanppie.resources.degrees_per_second_value
import cn.elonzh.hanppie.resources.filter_models
import cn.elonzh.hanppie.resources.focus_message_input
import cn.elonzh.hanppie.resources.gimbal_sensitivity
import cn.elonzh.hanppie.resources.insert_line_break
import cn.elonzh.hanppie.resources.joystick_dead_zone
import cn.elonzh.hanppie.resources.language
import cn.elonzh.hanppie.resources.output_budget_label
import cn.elonzh.hanppie.resources.invalid_output_budget
import cn.elonzh.hanppie.resources.loading_model_catalog
import cn.elonzh.hanppie.resources.meters_per_second
import cn.elonzh.hanppie.resources.model_capability_image
import cn.elonzh.hanppie.resources.model_capability_structured
import cn.elonzh.hanppie.resources.model_capability_thinking
import cn.elonzh.hanppie.resources.model_capability_tool_choice
import cn.elonzh.hanppie.resources.model_capability_tools
import cn.elonzh.hanppie.resources.model_context_value
import cn.elonzh.hanppie.resources.model_output_value
import cn.elonzh.hanppie.resources.model_provider
import cn.elonzh.hanppie.resources.motion_parameters
import cn.elonzh.hanppie.resources.new_chat
import cn.elonzh.hanppie.resources.no_matching_models
import cn.elonzh.hanppie.resources.press_a_key
import cn.elonzh.hanppie.resources.remote_led_active
import cn.elonzh.hanppie.resources.remote_led_colors_summary
import cn.elonzh.hanppie.resources.remote_led_recording
import cn.elonzh.hanppie.resources.remote_led_standby
import cn.elonzh.hanppie.resources.remote_led_talking
import cn.elonzh.hanppie.resources.send
import cn.elonzh.hanppie.resources.settings
import cn.elonzh.hanppie.resources.speaker_volume
import cn.elonzh.hanppie.resources.speaker_volume_summary
import cn.elonzh.hanppie.resources.system_default
import cn.elonzh.hanppie.resources.test_model_configuration
import cn.elonzh.hanppie.resources.testing_model_configuration
import cn.elonzh.hanppie.resources.thinking_depth
import cn.elonzh.hanppie.resources.capture_storage
import cn.elonzh.hanppie.resources.capture_storage_local
import cn.elonzh.hanppie.resources.capture_storage_robot_sd
import cn.elonzh.hanppie.resources.video_resolution
import cn.elonzh.hanppie.robot.media.VideoResolution
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import cn.elonzh.hanppie.resources.restore_defaults
import cn.elonzh.hanppie.resources.restore_defaults_summary
import cn.elonzh.hanppie.ui.design.HanppieTheme
import cn.elonzh.hanppie.ui.design.WorkbenchIcon
import cn.elonzh.hanppie.ui.app.ConsoleController
import cn.elonzh.hanppie.ui.design.WorkbenchDialog
import cn.elonzh.hanppie.ui.design.WorkbenchGlyph
import cn.elonzh.hanppie.ui.design.WorkbenchIconButton
import cn.elonzh.hanppie.ui.i18n.Localization
import cn.elonzh.hanppie.ui.i18n.tr
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.HsvHueSlider
import top.yukonga.miuix.kmp.basic.HsvSaturationSlider
import top.yukonga.miuix.kmp.basic.HsvValueSlider
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.color.api.toHsv
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun GeneralSettingsContent(
    model: ConsoleController? = null,
    onRestoreDefaults: (() -> Unit)? = null,
    restoreDefaultsEnabled: Boolean = true,
) {
    Card(
        Modifier.fillMaxWidth().clip(HanppieTheme.shapes.card),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.fillMaxWidth()) {
            SettingsDropdown(tr(Res.string.language), "language", Localization.choice,
                listOf("system" to tr(Res.string.system_default)) + cn.elonzh.hanppie.ui.i18n.AppLanguage.entries.map { it.preference to it.nativeName }) { id ->
                Localization.select(id)
            }
            SettingsDivider()
            AppearanceSetting()
        }
    }
    if (model != null) {
        cn.elonzh.hanppie.ui.robot.device.RobotPowerPolicySection(model)
    }
    DataDirectorySetting()
    if (onRestoreDefaults != null) {
        val colors = MiuixTheme.colorScheme
        Card(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).clip(HanppieTheme.shapes.card),
            colors = CardDefaults.defaultColors(color = colors.surfaceContainer),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .testTag("restore-default-settings")
                    .clickable(enabled = restoreDefaultsEnabled, role = Role.Button, onClick = onRestoreDefaults)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val tint = colors.error.copy(alpha = if (restoreDefaultsEnabled) 1f else 0.38f)
                WorkbenchIcon(WorkbenchGlyph.REFRESH, tint, Modifier.size(20.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        tr(Res.string.restore_defaults),
                        style = HanppieTheme.typography.cardTitle,
                        color = tint,
                    )
                    Text(
                        tr(Res.string.restore_defaults_summary),
                        style = HanppieTheme.typography.caption,
                        color = colors.onSurfaceVariantSummary.copy(alpha = if (restoreDefaultsEnabled) 1f else 0.38f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun ModelSettingsContent(model: ConsoleController) {
    if (!model.chat.usesProvider) {
        Text(tr(Res.string.virtual_model), Modifier.fillMaxWidth().padding(16.dp))
        return
    }
    val config by model.modelSettings.collectAsState()
    val modelCatalog by model.modelCatalogState.collectAsState()
    val modelTest by model.modelTestState.collectAsState()
    val chat by model.chat.state.collectAsState()
    val settingsBusy by model.settingsBusy.collectAsState()
    val editable = !chat.running && !settingsBusy
    var pendingTextSave by remember { mutableStateOf(false) }
    LaunchedEffect(config.endpoint, config.apiKey, config.model, config.maxOutputTokens, pendingTextSave) {
        if (!pendingTextSave) return@LaunchedEffect
        delay(300)
        pendingTextSave = false
        model.saveSettings(silent = true)
    }
    DisposableEffect(model) {
        onDispose {
            if (pendingTextSave) {
                pendingTextSave = false
                model.saveSettings(silent = true)
            }
        }
    }

    Card(
        Modifier.fillMaxWidth().clip(HanppieTheme.shapes.card),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.fillMaxWidth()) {
            SettingsDropdown(tr(Res.string.model_provider), "model-provider", config.provider.name,
                ModelCatalog.providers.map { it.name to it.displayName }, enabled = editable) { id ->
                val provider = ModelProviderPreset.valueOf(id)
                if (provider == config.provider) return@SettingsDropdown
                model.settingsMessage.value = null
                pendingTextSave = false
                model.modelSettings.value = if (provider == ModelProviderPreset.CUSTOM) {
                    config.copy(provider = provider, apiKey = "")
                } else ModelCatalog.defaults(provider)
                model.saveSettings(silent = true)
            }
            SettingsDivider()
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TextField(
                    config.endpoint,
                    {
                        model.settingsMessage.value = null
                        model.modelSettings.value = config.withEndpoint(it)
                        pendingTextSave = true
                    },
                    label = tr(Res.string.api_endpoint),
                    modifier = Modifier.fillMaxWidth().testTag("model-endpoint"),
                    enabled = editable,
                    singleLine = true,
                )
                val clipboard = LocalClipboard.current
                val pasteScope = rememberCoroutineScope()
                // Use Ascii + autoCorrectEnabled=false so Android OEM ROMs (MIUI/HyperOS etc.) do not
                // force a clipboard-blocking Secure Keyboard, while PasswordTextField keeps dot masking.
                PasswordTextField(
                    config.apiKey,
                    {
                        model.settingsMessage.value = null
                        model.modelSettings.value = config.copy(apiKey = it)
                        pendingTextSave = true
                    },
                    label = tr(Res.string.api_key),
                    modifier = Modifier.fillMaxWidth().testTag("model-api-key"),
                    enabled = editable,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Ascii,
                        autoCorrectEnabled = false,
                    ),
                    trailingIcon = {
                        WorkbenchIconButton(
                            label = tr(Res.string.paste),
                            glyph = WorkbenchGlyph.PASTE,
                            enabled = editable,
                            quiet = true,
                            tag = "model-api-key-paste",
                            onClick = {
                                pasteScope.launch {
                                    val pasted = clipboard.getClipEntry()?.readPlainText()
                                        ?.replace(Regex("[\\r\\n\\s]+"), "")
                                        ?.takeIf { it.isNotEmpty() } ?: return@launch
                                    model.settingsMessage.value = null
                                    pendingTextSave = false
                                    model.modelSettings.value = model.modelSettings.value.copy(apiKey = pasted)
                                    model.saveSettings(silent = true)
                                }
                            },
                        )
                    },
                )
            }
        }
    }

    val discoveredModels = modelCatalog.models.takeIf { modelCatalog.matches(config) }.orEmpty()
    val availableModels = (
        ModelCatalog.models[config.provider].orEmpty().map { it.id } +
            discoveredModels + config.model
    ).filter(String::isNotBlank).distinct()
    var modelPickerOpen by remember { mutableStateOf(false) }
    var modelFilter by remember { mutableStateOf("") }

    Card(
        Modifier.fillMaxWidth().clip(HanppieTheme.shapes.card),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.fillMaxWidth()) {
            BasicComponent(
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("model-picker"),
                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                enabled = editable,
                role = Role.Button,
                onClick = { model.settingsMessage.value = null; model.loadModelCatalog(); modelPickerOpen = true },
                endActions = {
                    Text(
                        config.model.ifBlank { "—" },
                        Modifier.widthIn(max = 200.dp),
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    WorkbenchIcon(
                        WorkbenchGlyph.CHEVRON_RIGHT,
                        MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        Modifier.padding(start = 12.dp).size(18.dp),
                    )
                },
            ) {
                Text(tr(Res.string.choose_model), fontSize = 15.sp)
            }
            SettingsDivider()
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                TextField(
                    config.model,
                    {
                        model.settingsMessage.value = null
                        model.modelSettings.value = config.copy(model = it)
                        pendingTextSave = true
                    },
                    label = tr(Res.string.custom_model_id),
                    modifier = Modifier.fillMaxWidth().testTag("model-id"),
                    enabled = editable,
                    singleLine = true,
                )
                if (modelCatalog.matches(config)) {
                    val catalogMessage = if (modelCatalog.loading) {
                        tr(Res.string.loading_model_catalog)
                    } else {
                        modelCatalog.message?.resolve()
                    }
                    catalogMessage?.let {
                        Text(
                            it,
                            Modifier.fillMaxWidth().heightIn(max = 96.dp).verticalScroll(rememberScrollState())
                                .testTag("model-catalog-message"),
                            fontSize = 12.sp,
                            color = if (modelCatalog.failed) MiuixTheme.colorScheme.error
                            else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
                ModelSummary(ModelCatalog.knownModel(config.provider, config.model))
            }
        }
    }

    WorkbenchDialog(
        show = modelPickerOpen,
        onDismissRequest = { modelPickerOpen = false },
        title = tr(Res.string.choose_model),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TextField(modelFilter, { modelFilter = it }, label = tr(Res.string.filter_models),
                modifier = Modifier.fillMaxWidth().testTag("model-filter"),
                singleLine = true)
            val matching = availableModels.filter {
                modelFilter.isBlank() || it.contains(modelFilter.trim(), ignoreCase = true)
            }
            if (matching.isEmpty()) {
                Text(tr(Res.string.no_matching_models), fontSize = 12.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            } else {
                Column(Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState()).selectableGroup()) {
                    matching.forEach { id ->
                        ModelOption(id, selected = id == config.model) {
                            model.settingsMessage.value = null
                            pendingTextSave = false
                            model.modelSettings.value = config.copy(model = id)
                            model.saveSettings(silent = true)
                            modelPickerOpen = false
                        }
                    }
                }
            }
        }
    }

    var invalidBudget by remember(config.provider, config.model) { mutableStateOf(false) }
    Card(
        Modifier.fillMaxWidth().clip(HanppieTheme.shapes.card),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.fillMaxWidth()) {
            SettingsDropdown(tr(Res.string.thinking_depth), "thinking-depth", config.thinkingDepth.name,
                ThinkingDepth.entries.map { depth -> depth.name to tr(depth.label) }, enabled = editable) { id ->
                model.settingsMessage.value = null
                pendingTextSave = false
                model.modelSettings.value = config.copy(thinkingDepth = ThinkingDepth.valueOf(id))
                model.saveSettings(silent = true)
            }
            SettingsDivider()
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextField(
                    config.maxOutputTokens?.toString().orEmpty(),
                    { value ->
                        val budget = value.toIntOrNull()
                        invalidBudget = value.isNotEmpty() && (budget == null || budget <= 0)
                        if (!invalidBudget) {
                            model.settingsMessage.value = null
                            model.modelSettings.value = config.copy(maxOutputTokens = budget)
                            pendingTextSave = true
                        }
                    },
                    label = tr(Res.string.output_budget_label),
                    modifier = Modifier.fillMaxWidth().testTag("model-output-budget"),
                    enabled = editable,
                    singleLine = true,
                )
                if (invalidBudget) Text(tr(Res.string.invalid_output_budget), fontSize = 12.sp, color = MiuixTheme.colorScheme.error)
            }
        }
    }

    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(
            onClick = {
                if (pendingTextSave) {
                    pendingTextSave = false
                    model.saveSettings(silent = true)
                }
                model.testModelSettings()
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("model-test"),
            enabled = !modelTest.running && editable && config.apiKey.isNotBlank(),
            colors = ButtonDefaults.buttonColorsPrimary(),
        ) {
            Text(if (modelTest.running) tr(Res.string.testing_model_configuration) else tr(Res.string.test_model_configuration))
        }
        modelTest.message?.takeIf { modelTest.matches(config) }?.let { message ->
            val failed = modelTest.success == false
            val bg = if (failed) MiuixTheme.colorScheme.errorContainer else MiuixTheme.colorScheme.secondaryContainer
            val fg = if (failed) MiuixTheme.colorScheme.onErrorContainer else MiuixTheme.colorScheme.onSecondaryContainer
            Box(
                Modifier.fillMaxWidth()
                    .background(bg, RoundedCornerShape(cn.elonzh.hanppie.ui.design.HanppieDesignTokens.ControlRadius))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(
                    (if (failed) "✗ " else "✓ ") + message.resolve(),
                    Modifier.fillMaxWidth().heightIn(max = 96.dp).verticalScroll(rememberScrollState())
                        .testTag("model-test-message"),
                    fontSize = 13.sp,
                    color = fg,
                )
            }
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun MediaSettingsContent(
    model: ConsoleController,
    onStorage: () -> Unit,
    onCamera: () -> Unit,
    onAudio: () -> Unit,
) {
    val media by model.mediaSettings.collectAsState()
    val chat by model.chat.state.collectAsState()
    val settingsBusy by model.settingsBusy.collectAsState()
    val enabled = !chat.running && !settingsBusy
    var pendingVolumeSave by remember { mutableStateOf(false) }
    LaunchedEffect(media.speakerVolume, pendingVolumeSave) {
        if (!pendingVolumeSave) return@LaunchedEffect
        delay(250)
        pendingVolumeSave = false
        model.saveSettings(silent = true)
    }
    DisposableEffect(model) {
        onDispose {
            if (pendingVolumeSave) {
                pendingVolumeSave = false
                model.saveSettings(silent = true)
            }
        }
    }
    val changeVolume: (Float) -> Unit = { value ->
        model.settingsMessage.value = null
        model.mediaSettings.value = media.copy(speakerVolume = value.roundToInt().coerceIn(0, 100))
        pendingVolumeSave = true
    }

    Card(
        Modifier.fillMaxWidth().clip(HanppieTheme.shapes.card),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.fillMaxWidth()) {
            SettingsDropdown(
                label = tr(Res.string.video_resolution),
                tag = "video-resolution",
                selected = media.videoResolution.name,
                values = VideoResolution.entries.map { it.name to it.label },
                enabled = enabled,
            ) { id ->
                model.settingsMessage.value = null
                model.mediaSettings.value = media.copy(videoResolution = VideoResolution.valueOf(id))
                model.saveSettings(silent = true)
            }
            SettingsDivider()
            SettingsDropdown(
                label = tr(Res.string.capture_storage),
                tag = "capture-storage",
                selected = media.captureStorage.name,
                values = listOf(
                    CaptureStorage.LOCAL.name to tr(Res.string.capture_storage_local),
                    CaptureStorage.ROBOT_SD.name to tr(Res.string.capture_storage_robot_sd),
                ),
                enabled = enabled,
            ) { id ->
                model.settingsMessage.value = null
                model.mediaSettings.value = media.copy(captureStorage = CaptureStorage.valueOf(id))
                model.saveSettings(silent = true)
            }
            SettingsDivider()
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).testTag("speaker-volume-card"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(tr(Res.string.speaker_volume), fontSize = 15.sp)
                        Text(tr(Res.string.speaker_volume_summary), fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                    Text("${media.speakerVolume}%", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                Slider(
                    value = media.speakerVolume.toFloat(),
                    onValueChange = changeVolume,
                    valueRange = 0f..100f,
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("speaker-volume-slider")
                        .adjustableValue(tr(Res.string.speaker_volume), media.speakerVolume.toFloat(), 0f..100f,
                            "${media.speakerVolume}%", enabled, steps = 99, onChange = changeVolume),
                )
            }
        }
    }
    SettingsGroup(tr(Res.string.maintenance_service_group)) {
        SettingsNavigationRow(tr(Res.string.camera_storage), tr(Res.string.maintenance_storage_summary), "settings-media-storage", onClick = onStorage)
        SettingsDivider()
        SettingsNavigationRow(tr(Res.string.robot_camera_settings), tr(Res.string.settings_camera_summary), "settings-camera-open", onClick = onCamera)
        SettingsDivider()
        SettingsNavigationRow(tr(Res.string.robot_audio_settings), tr(Res.string.settings_audio_summary), "settings-audio-open", onClick = onAudio)
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun LightsSettingsContent(model: ConsoleController) {
    val control by model.controlSettings.collectAsState()
    fun updateLeds(next: RemoteLedSettings) {
        model.settingsMessage.value = null
        model.controlSettings.value = control.copy(remoteLeds = next)
        model.saveSettings(silent = true)
    }
    Text(tr(Res.string.remote_led_colors_summary), style = HanppieTheme.typography.bodySecondary,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    Card(
        Modifier.fillMaxWidth().clip(HanppieTheme.shapes.card),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.fillMaxWidth()) {
            RemoteLedColorPicker(tr(Res.string.remote_led_standby), "remote-led-standby", control.remoteLeds.standby,
                Modifier.fillMaxWidth()) { color -> updateLeds(control.remoteLeds.copy(standby = color)) }
            SettingsDivider()
            RemoteLedColorPicker(tr(Res.string.remote_led_active), "remote-led-active", control.remoteLeds.active,
                Modifier.fillMaxWidth()) { color -> updateLeds(control.remoteLeds.copy(active = color)) }
            SettingsDivider()
            RemoteLedColorPicker(tr(Res.string.remote_led_recording), "remote-led-recording", control.remoteLeds.recording,
                Modifier.fillMaxWidth()) { color -> updateLeds(control.remoteLeds.copy(recording = color)) }
            SettingsDivider()
            RemoteLedColorPicker(tr(Res.string.remote_led_talking), "remote-led-talking", control.remoteLeds.talking,
                Modifier.fillMaxWidth()) { color -> updateLeds(control.remoteLeds.copy(talking = color)) }
        }
    }
    ExternalLightingContent(model)
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun ShortcutsSettingsContent(model: ConsoleController, capturing: ControlAction?, onCapture: (ControlAction?) -> Unit) {
    val control by model.controlSettings.collectAsState()
    val chatShortcuts = listOf(
        Res.string.send to "Enter",
        Res.string.insert_line_break to "Shift+Enter",
        Res.string.new_chat to "⌘/Ctrl+N",
        Res.string.conversations to "⌘/Ctrl+B",
        Res.string.focus_message_input to "⌘/Ctrl+L",
        Res.string.settings to "⌘/Ctrl+,",
        Res.string.cancel_current_run to "Esc",
    )
    SettingsGroup(tr(Res.string.conversation_shortcuts)) {
        chatShortcuts.forEachIndexed { idx, (labelRes, binding) ->
            if (idx > 0) SettingsDivider()
            ShortcutInfoRow(tr(labelRes), binding, Modifier.fillMaxWidth())
        }
    }
    SettingsGroup(tr(Res.string.control_shortcuts)) {
        ControlAction.entries.forEachIndexed { idx, action ->
            if (idx > 0) SettingsDivider()
            ShortcutRow(actionLabel(action), control.shortcuts[action].label, capturing == action,
                Modifier.fillMaxWidth()) {
                onCapture(if (capturing == action) null else action)
            }
        }
    }
}

@Composable
internal fun RemoteLedColorPicker(label: String, tag: String, value: RobotLedColor, modifier: Modifier,
                                  onValid: (RobotLedColor) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(
        modifier = modifier
            .heightIn(min = 56.dp)
            .testTag(tag)
            .semantics { stateDescription = value.hex }
            .clickable(role = Role.Button) { open = true }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(rgbColor(value.hex)),
        )
        Text(label, Modifier.weight(1f), fontSize = 15.sp)
        Text(value.hex.uppercase(), style = HanppieTheme.typography.codeCompact, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        WorkbenchIcon(WorkbenchGlyph.CHEVRON_RIGHT, MiuixTheme.colorScheme.onSurfaceVariantSummary, Modifier.size(18.dp))
    }
    if (open) {
        val initial = remember { rgbColor(value.hex).toHsv() }
        var hue by remember { mutableFloatStateOf(initial.h) }
        var saturation by remember { mutableFloatStateOf(initial.s / 100f) }
        var brightness by remember { mutableFloatStateOf(initial.v / 100f) }
        val selected = Color.hsv(hue, saturation, brightness)
        WorkbenchDialog(show = true, onDismissRequest = { open = false }, title = label) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.fillMaxWidth().height(48.dp).background(selected, RoundedCornerShape(12.dp)))
                Column(Modifier.heightIn(min = 48.dp).testTag("led-hue").adjustableValue(tr(Res.string.color_hue), hue, 0f..360f,
                    "${hue.roundToInt()}°", onChange = { hue = it }).padding(4.dp)) {
                    Text(tr(Res.string.color_hue), fontSize = 13.sp)
                    HsvHueSlider(hue, { hue = it * 360f })
                }
                Column(Modifier.heightIn(min = 48.dp).testTag("led-saturation").adjustableValue(tr(Res.string.color_saturation), saturation * 100f, 0f..100f,
                    "${(saturation * 100f).roundToInt()}%", onChange = { saturation = it / 100f }).padding(4.dp)) {
                    Text(tr(Res.string.color_saturation), fontSize = 13.sp)
                    HsvSaturationSlider(hue, saturation, { saturation = it })
                }
                Column(Modifier.heightIn(min = 48.dp).testTag("led-brightness").adjustableValue(tr(Res.string.color_brightness), brightness * 100f, 0f..100f,
                    "${(brightness * 100f).roundToInt()}%", onChange = { brightness = it / 100f }).padding(4.dp)) {
                    Text(tr(Res.string.color_brightness), fontSize = 13.sp)
                    HsvValueSlider(hue, saturation, brightness, { brightness = it })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ open = false }, Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Text(tr(Res.string.cancel))
                    }
                    Button({
                        onValid(RobotLedColor((selected.red * 255).roundToInt(),
                            (selected.green * 255).roundToInt(), (selected.blue * 255).roundToInt()))
                        open = false
                    }, Modifier.weight(1f).heightIn(min = 48.dp).testTag("led-color-apply"),
                        colors = ButtonDefaults.buttonColorsPrimary()) {
                        Text(tr(Res.string.color_apply))
                    }
                }
            }
        }
    }
}

private fun rgbColor(hex: String): Color = Color(0xff000000L or hex.removePrefix("#").toLong(16))

@Composable
internal fun CompactNumberField(value: Double, label: String, modifier: Modifier, onValid: (Double) -> Unit) {
    var draft by remember(value) { mutableStateOf(value.toString().removeSuffix(".0")) }
    TextField(draft, { text ->
        draft = text
        text.toDoubleOrNull()?.takeIf { it.isFinite() }?.let(onValid)
    }, label = label, modifier = modifier, singleLine = true)
}

@Composable
private fun ShortcutRow(label: String, binding: String, capturing: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), fontSize = 14.sp)
        Button(onClick, modifier = Modifier.heightIn(min = 48.dp),
            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
            colors = if (capturing) ButtonDefaults.buttonColorsPrimary() else ButtonDefaults.buttonColors()) {
            Text(if (capturing) tr(Res.string.press_a_key) else binding, fontSize = 12.sp)
        }
    }
}

@Composable
private fun ShortcutInfoRow(label: String, binding: String, modifier: Modifier) {
    Row(modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), fontSize = 14.sp)
        Box(
            Modifier.background(MiuixTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Text(binding, style = HanppieTheme.typography.codeCompact, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

private fun actionLabel(action: ControlAction): String = tr(when (action) {
    ControlAction.Forward -> Res.string.action_forward
    ControlAction.Backward -> Res.string.action_backward
    ControlAction.StrafeLeft -> Res.string.action_strafe_left
    ControlAction.StrafeRight -> Res.string.action_strafe_right
    ControlAction.RotateCounterclockwise -> Res.string.action_rotate_counterclockwise
    ControlAction.RotateClockwise -> Res.string.action_rotate_clockwise
    ControlAction.GimbalUp -> Res.string.action_gimbal_up
    ControlAction.GimbalDown -> Res.string.action_gimbal_down
    ControlAction.GimbalLeft -> Res.string.action_gimbal_left
    ControlAction.GimbalRight -> Res.string.action_gimbal_right
    ControlAction.Gear1 -> Res.string.action_gear_1
    ControlAction.Gear2 -> Res.string.action_gear_2
    ControlAction.Gear3 -> Res.string.action_gear_3
    ControlAction.Gear4 -> Res.string.action_gear_4
    ControlAction.Gear5 -> Res.string.action_gear_5
    ControlAction.Fire -> Res.string.action_fire
    ControlAction.SwitchAmmo -> Res.string.action_switch_ammo
    ControlAction.Photo -> Res.string.action_photo
    ControlAction.Recording -> Res.string.action_recording
    ControlAction.PushToTalk -> Res.string.action_push_to_talk
    ControlAction.RobotMicrophone -> Res.string.action_robot_microphone
    ControlAction.Stop -> Res.string.action_stop
})

/** One selectable model id, marked when it is the configured one. */
@Composable
private fun ModelOption(id: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("model-option-$id")
            .background(if (selected) MiuixTheme.colorScheme.primary.copy(alpha = .12f) else Color.Transparent,
                RoundedCornerShape(12.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(id, Modifier.weight(1f), fontSize = 14.sp, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        if (selected) Text("✓", Modifier.clearAndSetSemantics {}, fontSize = 14.sp, color = MiuixTheme.colorScheme.primary)
    }
}

/** Known model facts: plain-language limits and meaningful capabilities. */
@Composable
private fun ModelSummary(model: LLModel?) {
    val facts = listOfNotNull(
        model?.contextLength?.let { length -> tr(Res.string.model_context_value, formatTokenCount(length)) },
        model?.maxOutputTokens?.let { tokens -> tr(Res.string.model_output_value, formatTokenCount(tokens)) },
    )
    val labels = model?.capabilities.orEmpty().mapNotNull { capability -> capabilityLabel(capability.id) }.distinct()
    if (facts.isEmpty() && labels.isEmpty()) return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (facts.isNotEmpty()) {
            Text(facts.joinToString(" · "), fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        if (labels.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                labels.forEach { label ->
                    Box(Modifier.background(MiuixTheme.colorScheme.secondaryContainer, RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 4.dp)) {
                        Text(label, fontSize = 11.sp, color = MiuixTheme.colorScheme.onSecondaryContainer)
                    }
                }
            }
        }
    }
}

/** Only capabilities a user can act on get a chip; transport details such as `temperature` do not. */
private fun capabilityLabel(id: String): String? = when {
    id.contains("thinking") -> tr(Res.string.model_capability_thinking)
    id.contains("vision") -> tr(Res.string.model_capability_image)
    id.contains("tool.choice") || id.contains("tool_choice") -> tr(Res.string.model_capability_tool_choice)
    id.contains("tools") -> tr(Res.string.model_capability_tools)
    id.contains("schema") -> tr(Res.string.model_capability_structured)
    else -> null
}

/** 1_000_000 -> "1M": short enough for a one-line summary. */
private fun formatTokenCount(value: Long): String = when {
    value >= 1_000_000L && value % 1_000_000L == 0L -> "${value / 1_000_000L}M"
    value >= 1_000L && value % 1_000L == 0L -> "${value / 1_000L}K"
    else -> value.toString()
}
