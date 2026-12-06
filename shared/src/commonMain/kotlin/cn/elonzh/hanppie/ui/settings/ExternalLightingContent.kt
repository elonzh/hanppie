package cn.elonzh.hanppie.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.app.ConsoleController
import cn.elonzh.hanppie.ui.design.*
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.robot.display.*
import kotlinx.coroutines.flow.first
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

@Composable
internal fun ExternalLightingContent(model: ConsoleController) {
    val connection by model.state.collectAsState()
    val ui by model.robotDisplay.state.collectAsState()
    val colors = MiuixTheme.colorScheme

    LaunchedEffect(ui.connection, connection.connected) {
        if (connection.connected) {
            snapshotFlow { model.robotDisplay.state.value.busy }.first { !it }
            if (model.robotDisplay.state.value.headlights == null && !model.robotDisplay.state.value.headlightsUnavailable) {
                model.robotDisplay.refreshHeadlights()
            }
        }
    }
    DisposableEffect(model) { onDispose { model.robotDisplay.cancelRead() } }

    SettingsGroup(tr(Res.string.display_external_lights)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when {
                !connection.connected -> Text(
                    tr(Res.string.display_connect),
                    style = HanppieTheme.typography.bodySecondary,
                    color = colors.onSurfaceVariantSummary,
                )
                ui.headlightsUnavailable -> SettingsNotice(
                    tr(Res.string.display_lights_unavailable),
                    Modifier.testTag("display-lights-unavailable"),
                )
                else -> {
                    ui.error?.let { SettingsNotice(it.resolve(), Modifier.testTag("display-device-error"), error = true) }
                    if (ui.target == DisplayTarget.HEADLIGHTS) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
                            Text(
                                tr(if (ui.writing) Res.string.display_writing else Res.string.display_reading),
                                Modifier.weight(1f).testTag("display-device-busy"),
                                style = HanppieTheme.typography.bodySecondary,
                                color = colors.onSurfaceVariantSummary,
                            )
                            if (!ui.writing) {
                                Button(model.robotDisplay::cancelRead, Modifier.heightIn(min = 48.dp).testTag("display-cancel-read")) {
                                    Text(tr(Res.string.cancel))
                                }
                            }
                        }
                    } else {
                        ui.headlights?.let { reading ->
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    tr(Res.string.display_lights_current, reading.left, reading.right),
                                    Modifier.weight(1f).testTag("display-lights-current"),
                                    style = HanppieTheme.typography.cardTitle,
                                    color = colors.onSurface,
                                )
                                WorkbenchIconButton(
                                    label = tr(Res.string.display_lights_read),
                                    glyph = WorkbenchGlyph.REFRESH,
                                    onClick = model.robotDisplay::refreshHeadlights,
                                    enabled = !ui.busy,
                                    quiet = true,
                                    tag = "display-lights-read",
                                )
                            }
                            if (reading.left in 0..100 && reading.right in 0..100) {
                                var draft by remember(reading, ui.connection) { mutableIntStateOf(reading.left) }
                                val changeBrightness: (Float) -> Unit = { draft = it.roundToInt() }
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        tr(Res.string.display_lights_scope),
                                        Modifier.weight(1f).padding(end = 12.dp),
                                        style = HanppieTheme.typography.caption,
                                        color = colors.onSurfaceVariantSummary,
                                    )
                                    Text("$draft%", style = HanppieTheme.typography.body, fontWeight = FontWeight.SemiBold)
                                }
                                Slider(
                                    draft.toFloat(),
                                    changeBrightness,
                                    valueRange = 0f..100f,
                                    enabled = !ui.busy,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("display-lights-slider")
                                        .adjustableValue(
                                            tr(Res.string.display_headlights),
                                            draft.toFloat(),
                                            0f..100f,
                                            "$draft%",
                                            !ui.busy,
                                            steps = 99,
                                            onChange = changeBrightness,
                                        ),
                                )
                                Button(
                                    { model.robotDisplay.setHeadlights(draft) },
                                    Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("display-lights-apply"),
                                    enabled = !ui.busy && (draft != reading.left || draft != reading.right),
                                    colors = ButtonDefaults.buttonColorsPrimary(),
                                ) {
                                    Text(tr(Res.string.display_lights_apply), fontWeight = FontWeight.SemiBold)
                                }
                            } else {
                                Text(tr(Res.string.display_lights_range), style = HanppieTheme.typography.bodySecondary)
                            }
                        } ?: Button(
                            model.robotDisplay::refreshHeadlights,
                            Modifier.heightIn(min = 48.dp).testTag("display-lights-read"),
                            enabled = !ui.busy,
                        ) {
                            Text(tr(Res.string.display_lights_read))
                        }
                    }
                }
            }
        }
    }
}
