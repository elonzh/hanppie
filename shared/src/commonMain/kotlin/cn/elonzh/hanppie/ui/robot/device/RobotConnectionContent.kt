package cn.elonzh.hanppie.ui.robot.device

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.robot.network.RobotLinkMode
import cn.elonzh.hanppie.robot.network.RobotWifiProfile
import cn.elonzh.hanppie.robot.network.WifiConfirmedField
import cn.elonzh.hanppie.ui.app.ConsoleController
import cn.elonzh.hanppie.ui.design.*
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.robot.network.WifiDraft
import cn.elonzh.hanppie.ui.robot.network.WifiPhase
import cn.elonzh.hanppie.ui.robot.network.WifiRecovery
import cn.elonzh.hanppie.ui.robot.network.apDraft
import cn.elonzh.hanppie.ui.settings.SettingsDivider
import cn.elonzh.hanppie.ui.settings.SettingsGroup
import cn.elonzh.hanppie.ui.settings.SettingsNotice
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

private enum class WifiAction { SAVE, REBOOT, END }
private data class WifiConfirmation(val action: WifiAction, val connection: Long, val draft: WifiDraft?)

/** Standard connection & Wi-Fi details embedded inside Robot Status (without channel/interference tooling). */
@Composable
internal fun RobotConnectionContent(
    model: ConsoleController,
    onOpenWifiSettings: (() -> Unit)? = null,
) {
    val controller = model.robotWifi
    val state by controller.state.collectAsState()
    val console by model.state.collectAsState()
    val album by model.robotAlbum.state.collectAsState()
    val camera by model.robotCamera.state.collectAsState()
    val chat by model.chat.state.collectAsState()
    val talk by model.pushToTalk.state.collectAsState()
    val canChange = !console.busy && !console.scriptRunPhase.mayBeExecuting && !album.nativeBusy &&
        !camera.storageBusy && camera.storage?.recording != true && !chat.running && !talk.active
    var confirmation by remember { mutableStateOf<WifiConfirmation?>(null) }
    var showPassword by remember(state.connection) { mutableStateOf(false) }

    LaunchedEffect(state.connection, state.connected) {
        if (state.connected && !state.busy && state.profile == null && state.error == null) {
            controller.refresh()
        }
    }
    LaunchedEffect(state.connection, state.connected, state.busy, state.draft, canChange) {
        confirmation?.let { before ->
            if (before.connection != state.connection || state.busy ||
                (before.action != WifiAction.END && (!state.connected || !canChange)) ||
                (before.action == WifiAction.SAVE && before.draft != state.draft)
            ) {
                confirmation = null
            }
        }
    }

    val action = confirmation?.action
    WorkbenchDialog(
        show = confirmation != null,
        onDismissRequest = { confirmation = null },
        title = tr(
            when (action) {
                WifiAction.SAVE -> Res.string.wifi_apply_question
                WifiAction.REBOOT -> Res.string.wifi_restart_question
                else -> Res.string.wifi_end_question
            },
        ),
        summary = tr(
            when (action) {
                WifiAction.SAVE -> Res.string.wifi_apply_summary
                WifiAction.REBOOT -> Res.string.wifi_restart_summary
                else -> Res.string.wifi_end_summary
            },
        ),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ confirmation = null }, Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text(tr(Res.string.cancel))
            }
            Button(
                onClick = {
                    confirmation = null
                    when (action) {
                        WifiAction.SAVE -> controller.apply()
                        WifiAction.REBOOT -> controller.reboot()
                        else -> controller.cancel()
                    }
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("wifi-confirm"),
                colors = if (action == WifiAction.END) ButtonDefaults.buttonColors() else ButtonDefaults.buttonColorsPrimary(),
            ) {
                Text(
                    tr(
                        when (action) {
                            WifiAction.SAVE -> Res.string.wifi_apply
                            WifiAction.REBOOT -> Res.string.wifi_restart_only
                            else -> Res.string.wifi_finish
                        },
                    ),
                )
            }
        }
    }

    val colors = MiuixTheme.colorScheme
    val inRecovery = state.phase in setOf(WifiPhase.NETWORK_REQUIRED, WifiPhase.RECONNECTING)
    if (!console.connected && !inRecovery) return

    SettingsGroup(tr(Res.string.robot_wifi)) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp).testTag("robot-wifi-section"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header row with compact refresh control.
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val profile = state.profile
                    if (profile != null) {
                        val modeText = tr(
                            when (profile.linkMode) {
                                RobotLinkMode.ACCESS_POINT -> Res.string.direct_mode
                                RobotLinkMode.STATION -> Res.string.router_mode
                                RobotLinkMode.SDR -> Res.string.sdr_title
                                RobotLinkMode.NONE -> Res.string.wifi_no_active_link
                                null -> Res.string.unknown
                            },
                        )
                        Text(
                            tr(Res.string.wifi_mode, modeText),
                            Modifier.testTag("wifi-mode"),
                            style = HanppieTheme.typography.cardTitle,
                            color = colors.onSurface,
                        )
                    } else if (state.busy) {
                        Text(
                            tr(Res.string.wifi_reading),
                            style = HanppieTheme.typography.cardTitle,
                            color = colors.onSurface,
                        )
                    } else {
                        Text(
                            tr(Res.string.robot_wifi),
                            style = HanppieTheme.typography.cardTitle,
                            color = colors.onSurface,
                        )
                    }
                    val summaryParts = listOfNotNull(
                        state.profile?.ssid?.let { tr(Res.string.wifi_current_name, it) },
                        console.connectedAddress,
                    )
                    if (summaryParts.isNotEmpty()) {
                        Text(
                            summaryParts.joinToString(" · "),
                            style = HanppieTheme.typography.bodySecondary,
                            color = colors.onSurfaceVariantSummary,
                        )
                    }
                }
                if (state.connected && !inRecovery) {
                    Box(Modifier.size(HanppieTheme.sizes.touchTarget), contentAlignment = Alignment.Center) {
                        if (state.busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.testTag("wifi-progress"),
                                size = 18.dp,
                                strokeWidth = 2.dp,
                            )
                        } else {
                            WorkbenchIconButton(
                                label = tr(Res.string.wifi_query),
                                glyph = WorkbenchGlyph.REFRESH,
                                onClick = controller::refresh,
                                quiet = true,
                                tag = "wifi-query",
                            )
                        }
                    }
                }
            }

            state.error?.let { error ->
                SettingsNotice(error.resolve(), Modifier.testTag("wifi-error"), error = true)
            }

            if (state.busy && state.phase in setOf(WifiPhase.READING, WifiPhase.RECONNECTING)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        tr(if (state.phase == WifiPhase.READING) Res.string.wifi_reading else Res.string.wifi_reconnecting),
                        Modifier.weight(1f).testTag("wifi-progress"),
                        style = HanppieTheme.typography.bodySecondary,
                        color = colors.onSurfaceVariantSummary,
                    )
                    Button(controller::stopWaiting, Modifier.heightIn(min = 48.dp).testTag("wifi-stop-waiting")) {
                        Text(tr(Res.string.wifi_stop_waiting))
                    }
                }
            } else if (state.busy) {
                Text(
                    tr(if (state.phase == WifiPhase.SAVING) Res.string.wifi_saving else Res.string.wifi_rebooting),
                    Modifier.testTag("wifi-progress"),
                    style = HanppieTheme.typography.bodySecondary,
                    color = colors.onSurfaceVariantSummary,
                )
            }

            if (state.confirmed.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (WifiConfirmedField.SSID in state.confirmed) {
                        Text(tr(Res.string.wifi_ssid_ack), Modifier.testTag("wifi-ssid-ack"), style = HanppieTheme.typography.bodySecondary)
                    }
                    if (WifiConfirmedField.PASSWORD in state.confirmed) {
                        Text(tr(Res.string.wifi_password_ack), Modifier.testTag("wifi-password-ack"), style = HanppieTheme.typography.bodySecondary)
                    }
                }
            }

            if (inRecovery) {
                SettingsDivider(horizontalPadding = 0.dp)
                Text(tr(Res.string.wifi_network_required), style = HanppieTheme.typography.cardTitle, color = colors.onSurface)
                if (state.restartAcknowledged) {
                    Text(tr(Res.string.wifi_reboot_ack), Modifier.testTag("wifi-reboot-ack"), style = HanppieTheme.typography.bodySecondary)
                }
                Text(
                    tr(if (state.recovery?.configurationRequested == true) Res.string.wifi_partial_summary else Res.string.wifi_reconnect_summary),
                    style = HanppieTheme.typography.bodySecondary,
                    color = colors.onSurfaceVariantSummary,
                )
                state.recovery?.let { RecoveryProfiles(it) }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onOpenWifiSettings != null) {
                        Button(onOpenWifiSettings, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("wifi-open-system"), enabled = !state.busy) {
                            Text(tr(Res.string.open_wifi_settings))
                        }
                    }
                    Button(
                        controller::reconnect,
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("wifi-reconnect"),
                        enabled = !state.busy && !console.busy,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                    ) {
                        Text(tr(Res.string.wifi_reconnect))
                    }
                    Button(
                        { confirmation = WifiConfirmation(WifiAction.END, state.connection, null) },
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("wifi-end"),
                        enabled = !state.busy,
                    ) {
                        Text(tr(Res.string.wifi_finish))
                    }
                }
            } else if (state.phase == WifiPhase.VERIFIED) {
                SettingsNotice(tr(Res.string.wifi_verified), Modifier.testTag("wifi-verified"))
            } else if (state.connected) {
                if (state.phase == WifiPhase.READY) {
                    SettingsNotice(tr(Res.string.wifi_ready), Modifier.testTag("wifi-ready"))
                    Button(
                        { state.draft?.let { controller.edit(it.ssid, it.password) } },
                        Modifier.heightIn(min = 48.dp).testTag("wifi-edit"),
                    ) {
                        Text(tr(Res.string.wifi_edit_again))
                    }
                }

                if (state.phase == WifiPhase.EDITING && state.profile?.accessPoint == true) {
                    if (!canChange) SettingsNotice(tr(Res.string.wifi_task_active))
                    state.draft?.let { draft ->
                        SettingsDivider(horizontalPadding = 0.dp)
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            TextField(
                                draft.ssid,
                                { controller.edit(it, controller.state.value.draft?.password.orEmpty()) },
                                Modifier.fillMaxWidth().testTag("wifi-ssid"),
                                label = tr(Res.string.wifi_name),
                                singleLine = true,
                            )
                            Text(tr(Res.string.wifi_name_rules), style = HanppieTheme.typography.caption, color = colors.onSurfaceVariantSummary)
                            PasswordTextField(
                                draft.password,
                                { controller.edit(controller.state.value.draft?.ssid.orEmpty(), it) },
                                label = tr(Res.string.wifi_password),
                                modifier = Modifier.fillMaxWidth().testTag("wifi-password"),
                                masked = !showPassword,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            )
                            Text(tr(Res.string.wifi_password_rules), style = HanppieTheme.typography.caption, color = colors.onSurfaceVariantSummary)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    { showPassword = !showPassword },
                                    Modifier.weight(1f).heightIn(min = 48.dp).testTag("wifi-password-visibility"),
                                ) {
                                    Text(tr(if (showPassword) Res.string.wifi_hide_password else Res.string.wifi_show_password))
                                }
                                Button(
                                    { confirmation = WifiConfirmation(WifiAction.SAVE, state.connection, draft) },
                                    Modifier.weight(1f).heightIn(min = 48.dp).testTag("wifi-apply"),
                                    enabled = draft.valid && canChange,
                                    colors = ButtonDefaults.buttonColorsPrimary(),
                                ) {
                                    Text(tr(Res.string.wifi_apply))
                                }
                            }
                        }
                    }
                }

                val showRestart = state.profile?.hasWifiConfiguration == true &&
                    (state.phase == WifiPhase.READY ||
                        (state.phase == WifiPhase.EDITING && state.recovery == null &&
                            (state.draft == null || state.draft == state.profile?.apDraft())))
                if (showRestart) {
                    Button(
                        { confirmation = WifiConfirmation(WifiAction.REBOOT, state.connection, state.draft) },
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("wifi-reboot"),
                        enabled = canChange,
                    ) {
                        Text(tr(if (state.phase == WifiPhase.READY) Res.string.wifi_restart else Res.string.wifi_restart_only))
                    }
                }
            }
        }
    }
}

@Composable
private fun RecoveryProfiles(recovery: WifiRecovery) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wide = maxWidth >= 560.dp * LocalDensity.current.fontScale
        if (wide && recovery.previous != recovery.expected) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CredentialSummary(recovery.previous, tr(Res.string.wifi_previous), Modifier.weight(1f))
                CredentialSummary(recovery.expected, tr(Res.string.wifi_expected), Modifier.weight(1f))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (recovery.previous != recovery.expected) CredentialSummary(recovery.previous, tr(Res.string.wifi_previous))
                CredentialSummary(recovery.expected, tr(Res.string.wifi_expected))
            }
        }
    }
}

@Composable
private fun CredentialSummary(profile: RobotWifiProfile, title: String, modifier: Modifier = Modifier) {
    var show by remember(profile) { mutableStateOf(false) }
    Card(
        modifier.fillMaxWidth().clip(HanppieTheme.shapes.control),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = HanppieTheme.typography.caption, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            profile.ssid?.let { Text(it, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
            profile.password?.let { password ->
                Text(if (show) password else "••••••••", fontSize = 14.sp)
                Button({ show = !show }, Modifier.heightIn(min = 48.dp)) {
                    Text(tr(if (show) Res.string.wifi_hide_password else Res.string.wifi_show_password))
                }
            }
        }
    }
}
