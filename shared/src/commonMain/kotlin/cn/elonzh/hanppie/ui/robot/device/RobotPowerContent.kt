package cn.elonzh.hanppie.ui.robot.device

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.robot.product.*
import cn.elonzh.hanppie.ui.app.ConsoleController
import cn.elonzh.hanppie.ui.design.*
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.settings.SettingsDivider
import cn.elonzh.hanppie.ui.settings.SettingsDropdown
import cn.elonzh.hanppie.ui.settings.SettingsGroup
import cn.elonzh.hanppie.ui.settings.SettingsNotice
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun powerActionName(action: RobotPowerAction): String = tr(
    when (action) {
        RobotPowerAction.ENTER_STANDBY -> Res.string.robot_power_standby
        RobotPowerAction.EXIT_STANDBY -> Res.string.robot_power_wake
        RobotPowerAction.REBOOT -> Res.string.robot_power_reboot
        RobotPowerAction.SHUTDOWN -> Res.string.robot_power_shutdown
    },
)

/** Everyday power-saving (auto-standby) preference shown in General Settings. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RobotPowerPolicySection(model: ConsoleController) {
    val controller = model.robotPower
    val state by controller.state.collectAsState()
    val console by model.state.collectAsState()
    val canChange = rememberPowerCanChange(model, state)
    val colors = MiuixTheme.colorScheme
    var pendingPolicy by remember(state.connection, state.policy) { mutableStateOf<LowPowerPolicy?>(null) }

    LaunchedEffect(controller, state.connection, console.connected) {
        if (console.connected && state.connected && !state.busy && state.policy == null) controller.refresh()
    }
    LaunchedEffect(canChange, state.connected) {
        if (!canChange || !state.connected) pendingPolicy = null
    }

    WorkbenchDialog(
        show = canChange && pendingPolicy != null,
        onDismissRequest = { pendingPolicy = null },
        title = tr(Res.string.robot_power_confirm_title),
        summary = tr(Res.string.robot_power_policy_summary),
    ) {
        pendingPolicy?.let {
            Text(tr(if (it.enabled) Res.string.robot_power_enable_delay else Res.string.robot_power_disable, it.delaySeconds), fontSize = 16.sp)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ pendingPolicy = null }, Modifier.weight(1f).heightIn(min = 48.dp).testTag("power-confirm-cancel")) {
                Text(tr(Res.string.cancel))
            }
            Button(
                onClick = {
                    val policy = pendingPolicy
                    pendingPolicy = null
                    policy?.let(controller::apply)
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("power-confirm"),
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                Text(tr(Res.string.robot_power_confirm))
            }
        }
    }

    val presetDelays = listOf(30, 60, 180, 300)
    SettingsGroup(
        title = tr(Res.string.robot_power_saving_title),
        headerAction = if (console.connected && state.connected) {
            {
                Box(Modifier.size(HanppieTheme.sizes.touchTarget), contentAlignment = Alignment.Center) {
                    if (state.busy) {
                        CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
                    } else {
                        WorkbenchIconButton(
                            label = tr(Res.string.refresh),
                            glyph = WorkbenchGlyph.REFRESH,
                            onClick = controller::refresh,
                            quiet = true,
                            tag = "power-query",
                        )
                    }
                }
            }
        } else null,
    ) {
        Column(Modifier.fillMaxWidth().testTag("robot-power-saving")) {
            if (!console.connected || !state.connected) {
                Text(
                    tr(Res.string.robot_power_saving_connect),
                    Modifier.padding(16.dp).testTag("power-saving-disconnected"),
                    style = HanppieTheme.typography.bodySecondary,
                    color = colors.onSurfaceVariantSummary,
                )
            } else if (state.busy && state.phase == PowerPhase.READING) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        tr(Res.string.robot_info_reading),
                        Modifier.weight(1f).testTag("power-policy"),
                        style = HanppieTheme.typography.bodySecondary,
                        color = colors.onSurfaceVariantSummary,
                    )
                    Button(controller::cancelRead, Modifier.heightIn(min = 48.dp).testTag("power-cancel-read")) {
                        Text(tr(Res.string.cancel))
                    }
                }
            } else {
                val policy = state.policy
                if (policy != null) {
                    val selectedKey = when {
                        !policy.enabled -> "off"
                        policy.delaySeconds in presetDelays -> policy.delaySeconds.toString()
                        else -> tr(Res.string.robot_power_policy_on, policy.delaySeconds)
                    }
                    val options = listOf("off" to tr(Res.string.robot_power_disable)) +
                        presetDelays.map { seconds -> seconds.toString() to tr(Res.string.robot_power_enable_delay, seconds) }
                    SettingsDropdown(
                        label = tr(Res.string.robot_power_saving_title),
                        tag = "power-policy",
                        selected = selectedKey,
                        values = options,
                        enabled = canChange,
                    ) { choice ->
                        val next = if (choice == "off") policy.copy(enabled = false)
                        else LowPowerPolicy(true, choice.toInt())
                        if (next != policy) pendingPolicy = next
                    }
                } else {
                    Text(
                        if (state.busy) tr(Res.string.robot_info_reading) else tr(Res.string.robot_power_waiting),
                        Modifier.padding(horizontal = 16.dp, vertical = 14.dp).testTag("power-policy"),
                        style = HanppieTheme.typography.bodySecondary,
                        color = colors.onSurfaceVariantSummary,
                    )
                }

                val hasFooter = state.error != null || state.verified || !canChange || policy != null
                if (hasFooter) {
                    Column(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (policy != null) {
                            Text(
                                tr(Res.string.robot_power_policy_scope),
                                style = HanppieTheme.typography.caption,
                                color = colors.onSurfaceVariantSummary,
                            )
                        }
                        if (state.verified) {
                            Text(
                                tr(Res.string.robot_power_verified),
                                Modifier.testTag("power-verified"),
                                style = HanppieTheme.typography.caption,
                                color = HanppieTheme.colors.accentText,
                            )
                        }
                        state.error?.let { SettingsNotice(it.resolve(), Modifier.testTag("power-error"), error = true) }
                        if (!canChange) {
                            Text(
                                tr(Res.string.robot_power_task_active),
                                style = HanppieTheme.typography.caption,
                                color = colors.onSurfaceVariantSummary,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Robot power state & control actions (Standby / Wake / Reboot / Shutdown) embedded inside Robot Status. */
@Composable
internal fun RobotPowerActionsSection(model: ConsoleController) {
    val controller = model.robotPower
    val state by controller.state.collectAsState()
    val console by model.state.collectAsState()
    val canChange = rememberPowerCanChange(model, state)
    val colors = MiuixTheme.colorScheme
    var pendingAction by remember(state.connection) { mutableStateOf<RobotPowerAction?>(null) }

    LaunchedEffect(canChange, state.connected) {
        if (!canChange || !state.connected) pendingAction = null
    }

    if ((!console.connected || !state.connected) && state.result == null) return

    WorkbenchDialog(
        show = canChange && pendingAction != null,
        onDismissRequest = { pendingAction = null },
        title = tr(Res.string.robot_power_confirm_title),
        summary = tr(
            when (pendingAction) {
                RobotPowerAction.EXIT_STANDBY -> Res.string.robot_power_wake_summary
                else -> Res.string.robot_power_action_summary
            },
        ),
    ) {
        pendingAction?.let { Text(powerActionName(it), fontSize = 16.sp, fontWeight = FontWeight.Medium) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ pendingAction = null }, Modifier.weight(1f).heightIn(min = 48.dp).testTag("power-confirm-cancel")) {
                Text(tr(Res.string.cancel))
            }
            Button(
                onClick = {
                    val action = pendingAction
                    pendingAction = null
                    action?.let(controller::perform)
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("power-confirm"),
                colors = if (pendingAction == RobotPowerAction.SHUTDOWN) {
                    ButtonDefaults.buttonColors(color = colors.errorContainer, contentColor = colors.onErrorContainer)
                } else {
                    ButtonDefaults.buttonColorsPrimary()
                },
            ) {
                Text(tr(Res.string.robot_power_confirm))
            }
        }
    }

    Column(Modifier.fillMaxWidth().testTag("robot-power"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        state.result?.takeIf { state.phase != PowerPhase.ACTION }?.let { result ->
            val resultIntoView = remember { BringIntoViewRequester() }
            LaunchedEffect(result) {
                withFrameNanos { }
                resultIntoView.bringIntoView()
            }
            Card(
                Modifier.fillMaxWidth().clip(HanppieTheme.shapes.card).bringIntoViewRequester(resultIntoView),
                colors = CardDefaults.defaultColors(color = colors.surfaceContainer),
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(powerActionName(result.action), style = HanppieTheme.typography.cardTitle, color = colors.onSurface)
                    Text(
                        tr(
                            if (result.outcome == PowerOutcome.UNCONFIRMED) Res.string.robot_power_action_uncertain
                            else if (result.action == RobotPowerAction.EXIT_STANDBY) Res.string.robot_power_wake_ack
                            else Res.string.robot_power_action_ack,
                        ),
                        Modifier.testTag("power-result"),
                        style = HanppieTheme.typography.bodySecondary,
                        color = colors.onSurfaceVariantSummary,
                    )
                }
            }
        }

        if (console.connected && state.connected) {
            SettingsGroup(tr(Res.string.maintenance_power_actions)) {
                state.report?.let { report ->
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            tr(
                                if (report.lowPower) Res.string.robot_power_report_standby
                                else Res.string.robot_power_report_awake,
                                report.reportAgeSeconds,
                            ),
                            Modifier.testTag("power-status"),
                            style = HanppieTheme.typography.bodySecondary,
                            color = colors.onSurfaceVariantSummary,
                        )
                    }
                    SettingsDivider()
                }
                if (state.busy && state.phase == PowerPhase.ACTION) {
                    Row(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
                        Text(tr(Res.string.robot_power_sending), style = HanppieTheme.typography.bodySecondary)
                    }
                } else {
                    RobotPowerAction.entries.forEachIndexed { idx, action ->
                        if (idx > 0) SettingsDivider()
                        val isDanger = action == RobotPowerAction.SHUTDOWN
                        Row(
                            Modifier.fillMaxWidth()
                                .heightIn(min = 58.dp)
                                .testTag("power-action-${action.name}")
                                .clickable(enabled = canChange, role = Role.Button) { pendingAction = action }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    powerActionName(action),
                                    style = HanppieTheme.typography.cardTitle,
                                    color = (if (isDanger) colors.error else colors.onSurface)
                                        .copy(alpha = if (canChange) 1f else 0.38f),
                                )
                                Text(
                                    tr(
                                        when (action) {
                                            RobotPowerAction.ENTER_STANDBY -> Res.string.power_standby_hint
                                            RobotPowerAction.EXIT_STANDBY -> Res.string.power_wake_hint
                                            RobotPowerAction.REBOOT -> Res.string.power_reboot_hint
                                            RobotPowerAction.SHUTDOWN -> Res.string.power_shutdown_hint
                                        },
                                    ),
                                    style = HanppieTheme.typography.caption,
                                    color = colors.onSurfaceVariantSummary.copy(alpha = if (canChange) 1f else 0.38f),
                                )
                            }
                            WorkbenchIcon(
                                WorkbenchGlyph.CHEVRON_RIGHT,
                                colors.onSurfaceVariantSummary.copy(alpha = if (canChange) 1f else 0.38f),
                                Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberPowerCanChange(model: ConsoleController, state: RobotPowerState): Boolean {
    val console by model.state.collectAsState()
    val camera by model.robotCamera.state.collectAsState()
    val album by model.robotAlbum.state.collectAsState()
    val chat by model.chat.state.collectAsState()
    val talk by model.pushToTalk.state.collectAsState()
    val wifi by model.robotWifi.state.collectAsState()
    val sdr by model.robotSdr.state.collectAsState()
    return !console.busy && !state.busy && state.connected && !console.scriptRunPhase.mayBeExecuting &&
        !camera.storageBusy && camera.storage?.recording != true && !album.nativeBusy && !chat.running && !talk.active &&
        wifi.recovery == null && sdr.recovery == null
}
