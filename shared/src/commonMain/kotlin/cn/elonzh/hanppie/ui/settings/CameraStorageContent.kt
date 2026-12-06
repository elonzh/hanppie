package cn.elonzh.hanppie.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.app.ConsoleController
import cn.elonzh.hanppie.ui.design.*
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.i18n.uiText
import cn.elonzh.hanppie.ui.robot.camera.CameraRequest
import cn.elonzh.hanppie.ui.robot.camera.cameraStorageStatusText
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun CameraStorageContent(model: ConsoleController) {
    val console by model.state.collectAsState()
    val state by model.robotCamera.state.collectAsState()
    val album by model.robotAlbum.state.collectAsState()
    val storage = state.storage.takeIf { console.connected }
    val canFormat = storage?.canFormat == true && !state.storageBusy && !album.nativeBusy
    val colors = MiuixTheme.colorScheme
    var confirmConnection by remember { mutableStateOf<Long?>(null) }
    var awaitingFormat by remember(state.connection) { mutableStateOf(false) }

    LaunchedEffect(state.formatRequest, awaitingFormat) {
        if (awaitingFormat) when (state.formatRequest) {
            is CameraRequest.Value -> {
                model.settingsMessage.value = uiText(Res.string.camera_storage_format_accepted)
                awaitingFormat = false
            }
            is CameraRequest.Failed -> awaitingFormat = false
            else -> Unit
        }
    }
    LaunchedEffect(state.connection, canFormat) {
        if (!canFormat || confirmConnection != state.connection) confirmConnection = null
    }

    WorkbenchDialog(
        show = confirmConnection == state.connection && canFormat,
        onDismissRequest = { confirmConnection = null },
        title = tr(Res.string.camera_storage_format_question),
        summary = tr(Res.string.camera_storage_format_summary),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                { confirmConnection = null },
                Modifier.weight(1f).heightIn(min = 48.dp).testTag("camera-storage-format-cancel"),
            ) { Text(tr(Res.string.cancel)) }
            Button(
                onClick = {
                    confirmConnection = null
                    awaitingFormat = true
                    model.robotCamera.formatStorage()
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("camera-storage-format-confirm"),
                colors = ButtonDefaults.buttonColors(
                    color = colors.errorContainer,
                    contentColor = colors.onErrorContainer,
                ),
            ) {
                Text(tr(Res.string.camera_storage_format))
            }
        }
    }

    Column(Modifier.fillMaxWidth().testTag("camera-storage"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Storage status & capacity overview card.
        val isError = storage?.inserted == true && storage.hasError
        val isReady = storage?.inserted == true && !storage.hasError
        Card(
            Modifier.fillMaxWidth().clip(HanppieTheme.shapes.card),
            colors = CardDefaults.defaultColors(color = colors.surfaceContainer),
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier.size(40.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    isError -> colors.errorContainer
                                    isReady -> colors.primaryVariant
                                    else -> colors.surfaceContainerHigh
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        WorkbenchIcon(
                            WorkbenchGlyph.FOLDER,
                            when {
                                isError -> colors.onErrorContainer
                                isReady -> colors.onPrimaryVariant
                                else -> colors.onSurfaceVariantSummary
                            },
                            Modifier.size(20.dp),
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            tr(cameraStorageStatusText(console.connected, storage)),
                            Modifier.testTag("camera-storage-status"),
                            style = HanppieTheme.typography.sectionTitle,
                            color = if (isError) colors.error else colors.onSurface,
                        )
                        if (storage?.inserted == true) {
                            Text(
                                tr(
                                    Res.string.camera_storage_space,
                                    storage.remainingSpaceMb?.toString() ?: "—",
                                    storage.totalSpaceMb?.toString() ?: "—",
                                ),
                                Modifier.testTag("camera-storage-space"),
                                style = HanppieTheme.typography.bodySecondary,
                                color = colors.onSurfaceVariantSummary,
                            )
                        }
                    }
                }

                if (storage?.inserted == true) {
                    val total = storage.totalSpaceMb
                    val remaining = storage.remainingSpaceMb
                    if (total != null && total > 0 && remaining != null) {
                        val usedFraction = ((total - remaining).toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = usedFraction,
                            modifier = Modifier.fillMaxWidth().height(6.dp),
                        )
                    }

                    val metrics = buildList {
                        add(tr(Res.string.camera_storage_photos_label) to (storage.availablePhotos?.toString() ?: "—"))
                        add(
                            tr(Res.string.camera_storage_recording_left_label) to
                                (storage.remainingRecordingSeconds?.let { formatStorageDuration(it) } ?: "—"),
                        )
                        if (storage.recording) {
                            add(
                                tr(Res.string.camera_storage_recording_now_label) to
                                    formatStorageDuration(storage.recordingSeconds),
                            )
                        }
                    }
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val columns = if (maxWidth >= 360.dp * LocalDensity.current.fontScale) 2 else 1
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            metrics.chunked(columns).forEach { rowItems ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    rowItems.forEach { (label, value) ->
                                        Column(
                                            Modifier.weight(1f)
                                                .clip(HanppieTheme.shapes.control)
                                                .background(colors.surfaceContainerHigh)
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            Text(label, style = HanppieTheme.typography.caption, color = colors.onSurfaceVariantSummary)
                                            Text(value, style = HanppieTheme.typography.cardTitle, color = colors.onSurface)
                                        }
                                    }
                                    repeat(columns - rowItems.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Destructive format card (only when connected).
        if (console.connected) {
            Card(
                Modifier.fillMaxWidth().clip(HanppieTheme.shapes.card),
                colors = CardDefaults.defaultColors(color = colors.surfaceContainer),
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (album.nativeBusy) {
                        SettingsNotice(tr(Res.string.album_transfer_active))
                    }
                    Button(
                        onClick = { confirmConnection = state.connection },
                        enabled = canFormat,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("camera-storage-format"),
                        colors = ButtonDefaults.buttonColors(
                            color = colors.errorContainer,
                            contentColor = colors.onErrorContainer,
                        ),
                    ) {
                        WorkbenchIcon(
                            WorkbenchGlyph.DELETE,
                            colors.onErrorContainer.copy(alpha = if (canFormat) 1f else 0.4f),
                            Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(tr(Res.string.camera_storage_format), fontWeight = FontWeight.Medium)
                    }
                    when (val request = state.formatRequest) {
                        CameraRequest.Loading -> Text(
                            tr(Res.string.camera_storage_format_sending),
                            Modifier.testTag("camera-storage-format-result"),
                            style = HanppieTheme.typography.bodySecondary,
                            color = colors.onSurfaceVariantSummary,
                        )
                        is CameraRequest.Value -> Unit
                        is CameraRequest.Failed -> SettingsNotice(
                            request.message.resolve(),
                            Modifier.testTag("camera-storage-format-result"),
                            error = true,
                        )
                        CameraRequest.Idle -> Unit
                    }
                }
            }
        }
    }
}

private fun formatStorageDuration(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    val h = safe / 3600
    val m = (safe % 3600) / 60
    val s = safe % 60
    return if (h > 0) "${h}h ${m}m" else if (m > 0) "${m}m ${s}s" else "${s}s"
}
