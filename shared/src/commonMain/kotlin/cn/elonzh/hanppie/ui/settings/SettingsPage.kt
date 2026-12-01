package cn.elonzh.hanppie.ui.settings

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import cn.elonzh.hanppie.ui.design.HanppieDesignTokens
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import cn.elonzh.hanppie.ui.design.WorkbenchToast
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.selected
import cn.elonzh.hanppie.ui.app.PlatformBackHandler
import cn.elonzh.hanppie.ui.design.WorkbenchIconButton
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.app.ConsoleController
import cn.elonzh.hanppie.ui.app.ConsoleState
import cn.elonzh.hanppie.ui.design.HanppieTheme
import cn.elonzh.hanppie.ui.design.WorkbenchDialog
import cn.elonzh.hanppie.ui.design.WorkbenchGlyph
import cn.elonzh.hanppie.ui.design.WorkbenchIcon
import cn.elonzh.hanppie.ui.design.WorkbenchTopBar
import cn.elonzh.hanppie.ui.i18n.Localization
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.robot.device.ConnectionStatusChip
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun SettingsPage(
    model: ConsoleController,
    modifier: Modifier = Modifier,
    onSpeechSettings: (() -> Unit)? = null,
    onAlbum: (() -> Unit)? = null,
    onWifi: (() -> Unit)? = null,
    showRobotMaintenance: Boolean = false,
    onAddressing: (() -> Unit)? = null,
    onCalibration: (() -> Unit)? = null,
    onFirmware: (() -> Unit)? = null,
    onArm: (() -> Unit)? = null,
    onExtensions: (() -> Unit)? = null,
    onGuide: (() -> Unit)? = null,
    onDiagnostics: (() -> Unit)? = null,
    connectionState: ConsoleState? = null,
    onConnectionDetails: (() -> Unit)? = null,
    compactHeader: Boolean = false,
) {
    val media by model.mediaSettings.collectAsState()
    val control by model.controlSettings.collectAsState()
    val chat by model.chat.state.collectAsState()
    val settingsBusy by model.settingsBusy.collectAsState()
    val settingsMessage by model.settingsMessage.collectAsState()
    val appearance = LocalAppearance.current
    var capturing by remember { mutableStateOf<ControlAction?>(null) }
    var selectedCategory by rememberSaveable(showRobotMaintenance) { mutableStateOf<SettingsCategory?>(if (showRobotMaintenance) SettingsCategory.ROBOT else null) }
    LaunchedEffect(showRobotMaintenance) { if (showRobotMaintenance) selectedCategory = SettingsCategory.ROBOT }
    var calibratingReticle by remember { mutableStateOf(false) }
    var detail by rememberSaveable(showRobotMaintenance) { mutableStateOf<SettingsDetail?>(null) }
    LaunchedEffect(showRobotMaintenance) {
        if (showRobotMaintenance) detail = SettingsDetail.HEALTH
    }
    var confirmDefaults by remember { mutableStateOf(false) }
    val shortcutFocus = remember { FocusRequester() }
    val buildInfo = remember { cn.elonzh.hanppie.ui.app.getPlatformBuildInfo() }
    if (calibratingReticle) {
        cn.elonzh.hanppie.ui.robot.display.ReticleCalibrationPage(model, modifier) { calibratingReticle = false }
        return
    }
    WorkbenchDialog(show = confirmDefaults, onDismissRequest = { confirmDefaults = false },
        title = tr(Res.string.restore_default_settings_question),
        summary = tr(Res.string.restore_default_settings_summary)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ confirmDefaults = false }, Modifier.weight(1f).heightIn(min = 48.dp),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 13.dp)) {
                Text(tr(Res.string.cancel))
            }
            Button({
                confirmDefaults = false
                model.voiceInput.cancel()
                Localization.select("system")
                appearance.update(AppearanceSettings())
                model.restoreDefaultSettings()
            }, Modifier.weight(1f).heightIn(min = 48.dp).testTag("restore-defaults-confirm"),
                insideMargin = PaddingValues(horizontal = 8.dp, vertical = 13.dp), colors = ButtonDefaults.buttonColorsPrimary()) {
                Text(tr(Res.string.restore_defaults))
            }
        }
    }
    BoxWithConstraints(modifier.fillMaxWidth().testTag("settings-page")
        .focusRequester(shortcutFocus).onPreviewKeyEvent { event ->
            val action = capturing ?: return@onPreviewKeyEvent false
            if (event.key == Key.Escape) { capturing = null; return@onPreviewKeyEvent true }
            val key = ControlKey.from(event.key) ?: return@onPreviewKeyEvent true
            if (key == ControlKey.Shift && event.type == KeyEventType.KeyDown) return@onPreviewKeyEvent true
            if (event.type != KeyEventType.KeyDown && !(key == ControlKey.Shift && event.type == KeyEventType.KeyUp))
                return@onPreviewKeyEvent true
            val next = KeyBinding(key, event.isShiftPressed && key != ControlKey.Shift)
            val previous = control.shortcuts[action]
            val conflict = ControlAction.entries.firstOrNull { it != action && control.shortcuts[it] == next }
            var shortcuts = control.shortcuts.bind(action, next)
            if (conflict != null) shortcuts = shortcuts.bind(conflict, previous)
            model.controlSettings.value = control.copy(shortcuts = shortcuts)
            model.settingsMessage.value = null
            capturing = null
            true
        }.focusable()) {
        // A 240 dp category list plus a 480 dp form and 16 dp gutter fit side by side.
        val categoryWidth = 240.dp * LocalDensity.current.fontScale
        val wide = maxWidth >= categoryWidth + 480.dp * LocalDensity.current.fontScale + 16.dp
        val activeCategory = selectedCategory ?: if (wide) SettingsCategory.GENERAL else null
        val shortWindow = maxHeight < 240.dp
        val compactHeight = maxHeight < HanppieDesignTokens.CompactHeightBreakpoint
        val backToCategories = { capturing = null; detail = null; selectedCategory = null }
        val backInSettings = { if (detail != null) detail = null else backToCategories() }
        PlatformBackHandler(enabled = (detail != null || !wide && selectedCategory != null) && !confirmDefaults && capturing == null,
            onBack = backInSettings)
        PlatformBackHandler(enabled = capturing != null, onBack = { capturing = null })

        val showSingleTopBar = when {
            !wide -> !shortWindow || activeCategory != null
            else -> connectionState != null || detail != null
        }
        val topBarTitle = when {
            detail != null -> tr(detail!!.title)
            !wide && activeCategory != null -> tr(activeCategory.title)
            else -> tr(Res.string.settings)
        }
        val topBarBack = if (detail != null || (!wide && activeCategory != null)) backInSettings else null
        val showSaveInTopBar = !wide && activeCategory?.canSave == true && detail == null

        Column(Modifier.fillMaxSize().padding(bottom = if (shortWindow) 4.dp else if (compactHeight) 8.dp else 16.dp)) {
            if (showSingleTopBar) {
                WorkbenchTopBar(
                    title = topBarTitle,
                    compact = compactHeader || !wide || compactHeight,
                    dense = shortWindow,
                    onBack = topBarBack,
                    backLabel = tr(Res.string.back),
                    backTag = "settings-back",
                    actions = {
                        if (showSaveInTopBar) {
                            SettingsSaveAction(
                                enabled = !settingsBusy && !chat.running,
                                onClick = model::saveSettings,
                            )
                        } else if (connectionState != null && onConnectionDetails != null && topBarBack == null) {
                            ConnectionStatusChip(connectionState, onClick = onConnectionDetails)
                        }
                    },
                )
            }
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (wide || activeCategory == null) {
                    val categoryGroups = listOf(
                        listOf(SettingsCategory.GENERAL, SettingsCategory.MODEL, SettingsCategory.DISPLAY, SettingsCategory.MEDIA),
                        listOf(SettingsCategory.ROBOT, SettingsCategory.CONTROL, SettingsCategory.LIGHTS, SettingsCategory.SHORTCUTS),
                        listOf(SettingsCategory.ABOUT),
                    )
                    Column(
                        (if (wide) Modifier.width(categoryWidth) else Modifier.fillMaxWidth())
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(if (compactHeight) 8.dp else 12.dp),
                    ) {
                        categoryGroups.forEach { group ->
                            Card(
                                modifier = Modifier.fillMaxWidth().clip(HanppieTheme.shapes.card),
                                colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
                            ) {
                                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                    group.forEachIndexed { idx, category ->
                                        val summary = when (category) {
                                            SettingsCategory.GENERAL -> "${tr(Res.string.language)} · ${appearance.settings.nightMode.label()}"
                                            SettingsCategory.MODEL -> tr(Res.string.settings_model_summary)
                                            SettingsCategory.DISPLAY -> tr(Res.string.display_settings_summary)
                                            SettingsCategory.MEDIA -> "${media.videoResolution.label} · ${media.speakerVolume}%"
                                            SettingsCategory.ROBOT -> tr(Res.string.robot_maintenance_summary)
                                            SettingsCategory.CONTROL -> tr(Res.string.control_settings_summary)
                                            SettingsCategory.LIGHTS -> tr(Res.string.settings_lights_summary)
                                            SettingsCategory.SHORTCUTS -> tr(Res.string.keyboard_shortcuts_summary)
                                            SettingsCategory.ABOUT -> "v${buildInfo.versionName} · ${tr(Res.string.about_summary)}"
                                        }
                                        if (idx > 0) {
                                            Box(
                                                Modifier.fillMaxWidth()
                                                    .padding(horizontal = 16.dp)
                                                    .height(1.dp)
                                                    .background(MiuixTheme.colorScheme.dividerLine.copy(alpha = 0.45f)),
                                            )
                                        }
                                        SettingsCategoryRow(category, summary, wide && activeCategory == category) {
                                            capturing = null
                                            detail = null
                                            model.settingsMessage.value = null
                                            selectedCategory = category
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (activeCategory != null) {
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(if (shortWindow) 8.dp else 12.dp)) {
                        if (wide && detail == null) {
                            Row(
                                Modifier.widthIn(max = HanppieDesignTokens.SettingsFormMaxWidth).fillMaxWidth()
                                    .heightIn(min = HanppieTheme.sizes.touchTarget),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    tr(activeCategory.title),
                                    Modifier.weight(1f),
                                    style = HanppieTheme.typography.subPageTitleExpanded,
                                )
                                if (activeCategory.canSave) {
                                    SettingsSaveAction(
                                        enabled = !settingsBusy && !chat.running,
                                        onClick = model::saveSettings,
                                    )
                                }
                            }
                        }
                        key(activeCategory, detail) {
                            Column(Modifier.weight(1f).widthIn(max = HanppieDesignTokens.SettingsFormMaxWidth).fillMaxWidth().testTag("settings-detail-${activeCategory.id}")
                                .verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (settingsMessage?.resource in listOf(Res.string.settings_load_failed, Res.string.settings_save_failed)) settingsMessage?.let { SettingsNotice(it.resolve(),
                                    error = it.resource == Res.string.settings_load_failed || it.resource == Res.string.settings_save_failed) }
                                if (detail != null) SettingsDetailContent(model, detail!!, onAlbum) else when (activeCategory) {
                                    SettingsCategory.GENERAL -> GeneralSettingsContent(
                                        model = model,
                                        onSpeechSettings = onSpeechSettings,
                                        onRestoreDefaults = { confirmDefaults = true },
                                        restoreDefaultsEnabled = !settingsBusy && !chat.running,
                                    )
                                    SettingsCategory.MODEL -> ModelSettingsContent(model)
                                    SettingsCategory.DISPLAY -> DisplaySettingsContent(model) { calibratingReticle = true }
                                    SettingsCategory.MEDIA -> MediaSettingsContent(model, { detail = SettingsDetail.CAMERA }, { detail = SettingsDetail.AUDIO })
                                    SettingsCategory.ROBOT -> RobotMaintenanceContent(model, { detail = it }, onWifi, onAddressing, onCalibration, onFirmware, onArm, onExtensions)
                                    SettingsCategory.CONTROL -> ControlSettingsContent(model) { detail = SettingsDetail.MOTION }
                                    SettingsCategory.LIGHTS -> LightsSettingsContent(model)
                                    SettingsCategory.SHORTCUTS -> ShortcutsSettingsContent(model, capturing) { capturing = it; shortcutFocus.requestFocus() }
                                    SettingsCategory.ABOUT -> AboutSettingsContent(buildInfo = buildInfo, onGuide = onGuide, onDiagnostics = onDiagnostics)
                                }
                            }
                        }
                    }
                }
            }
        }
        if (settingsMessage?.resource !in listOf(Res.string.settings_load_failed, Res.string.settings_save_failed))
            WorkbenchToast(settingsMessage?.resolve()) { model.settingsMessage.value = null }

    }
}

private enum class SettingsCategory(
    val id: String,
    val title: org.jetbrains.compose.resources.StringResource,
    val glyph: WorkbenchGlyph,
    val canSave: Boolean = false,
) {
    GENERAL("general", Res.string.general_settings, WorkbenchGlyph.SETTINGS),
    MODEL("model", Res.string.model_service, WorkbenchGlyph.CHAT, canSave = true),
    DISPLAY("display", Res.string.display_settings, WorkbenchGlyph.CROSSHAIR, canSave = true),
    MEDIA("media", Res.string.audio_video, WorkbenchGlyph.VIDEO, canSave = true),
    ROBOT("robot", Res.string.robot_maintenance, WorkbenchGlyph.ROBOT),
    CONTROL("control", Res.string.control, WorkbenchGlyph.CROSSHAIR, canSave = true),
    LIGHTS("lights", Res.string.remote_led_colors, WorkbenchGlyph.RECORD, canSave = true),
    SHORTCUTS("shortcuts", Res.string.keyboard_shortcuts, WorkbenchGlyph.CODE, canSave = true),
    ABOUT("about", Res.string.about, WorkbenchGlyph.INFO),
}

@Composable
private fun SettingsSaveAction(enabled: Boolean, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val background = if (enabled) colors.primary else colors.disabledPrimaryButton
    val content = if (enabled) colors.onPrimary else colors.disabledOnPrimaryButton
    Box(
        Modifier.heightIn(min = HanppieTheme.sizes.touchTarget)
            .testTag("settings-save")
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.height(HanppieTheme.sizes.toolbarVisual)
                .clip(HanppieTheme.shapes.pill)
                .background(background)
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                tr(Res.string.save_settings),
                style = HanppieTheme.typography.bodySecondary,
                fontWeight = FontWeight.Medium,
                color = content,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SettingsCategoryRow(category: SettingsCategory, summary: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().testTag("settings-category-${category.id}")
        .background(if (selected) MiuixTheme.colorScheme.secondaryContainer else Color.Transparent)
        .semantics { this.selected = selected }
        .clickable(role = Role.Button, onClick = onClick)
        .heightIn(min = 56.dp)
        .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WorkbenchIcon(category.glyph, MiuixTheme.colorScheme.onSurfaceVariantActions, Modifier.size(20.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(tr(category.title), style = HanppieTheme.typography.cardTitle, color = MiuixTheme.colorScheme.onSurface)
                Text(summary, style = HanppieTheme.typography.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    minLines = 2, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            Box(Modifier.size(18.dp)) {
                if (!selected) WorkbenchIcon(WorkbenchGlyph.CHEVRON_RIGHT, MiuixTheme.colorScheme.onSurfaceVariantSummary, Modifier.fillMaxSize())
            }
    }
}
