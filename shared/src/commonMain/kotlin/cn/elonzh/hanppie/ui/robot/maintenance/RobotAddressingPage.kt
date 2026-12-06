package cn.elonzh.hanppie.ui.robot.maintenance

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.robot.maintenance.*
import cn.elonzh.hanppie.ui.app.ConsoleController
import cn.elonzh.hanppie.ui.design.*
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.settings.SettingsDivider
import cn.elonzh.hanppie.ui.settings.SettingsGroup
import cn.elonzh.hanppie.ui.settings.SettingsNotice
import org.jetbrains.compose.resources.StringResource
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

private enum class AddressingAction { START, ASSIGN, SKIP, END, EXIT, RECOVER }
private data class AddressingPrompt(val action: AddressingAction, val connection: Long, val kind: ModuleAddressingKind?,
    val id: Int? = null, val candidate: Int? = null, val armorStep: Int = 0)

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun RobotAddressingPage(model: ConsoleController, modifier: Modifier = Modifier, onBack: () -> Unit,
    exitRequested: Boolean = false, onExitCancelled: () -> Unit = {}, onExitComplete: () -> Unit = onBack) {
    val controller = model.robotAddressing
    val ui by controller.state.collectAsState()
    val console by model.state.collectAsState()
    val health by model.robotHealth.state.collectAsState()
    val camera by model.robotCamera.state.collectAsState()
    val album by model.robotAlbum.state.collectAsState()
    val chat by model.chat.state.collectAsState()
    val talk by model.pushToTalk.state.collectAsState()
    val wifi by model.robotWifi.state.collectAsState()
    val sdr by model.robotSdr.state.collectAsState()
    val task = ui.task
    val canChange = ui.connected && console.connected && !console.busy && !console.scriptRunPhase.mayBeExecuting &&
        !camera.storageBusy && camera.storage?.recording != true && !album.nativeBusy && !chat.running && !talk.active &&
        wifi.recovery == null && sdr.recovery == null
    var selected by remember(ui.connection) { mutableStateOf<ModuleAddressingKind?>(null) }
    var chooseAgain by remember(ui.connection) { mutableStateOf(false) }
    var prompt by remember { mutableStateOf<AddressingPrompt?>(null) }
    fun dismissPrompt() { if (prompt?.action == AddressingAction.EXIT) onExitCancelled(); prompt = null }
    fun request(action: AddressingAction, id: Int? = null) {
        controller.holdWheel(null, ui.connection)
        prompt = AddressingPrompt(action, ui.connection, if (action == AddressingAction.START) selected else task.kind,
            id, task.candidateId, task.armorSteps)
    }
    DisposableEffect(controller, ui.connection) {
        val connection = ui.connection
        onDispose { controller.pageLeft(connection) }
    }
    LaunchedEffect(exitRequested) {
        if (exitRequested && !ui.ending) {
            if (task.kind == ModuleAddressingKind.SENSOR_ADAPTER) {
                onExitCancelled(); controller.end(ui.connection, onExitComplete)
            } else request(AddressingAction.EXIT)
        }
    }
    LaunchedEffect(ui.connection, ui.connected, ui.busy, canChange, task.phase, task.candidateId, task.selectableIds, task.armorSteps) {
        prompt?.let { p ->
            val requiresIdle = p.action !in setOf(AddressingAction.END, AddressingAction.EXIT)
            if (p.connection != ui.connection || !ui.connected || requiresIdle && (ui.busy || !canChange) ||
                p.action == AddressingAction.ASSIGN && (p.candidate != task.candidateId || p.id !in task.selectableIds || task.phase != AddressingPhase.DISCOVERING) ||
                p.action == AddressingAction.SKIP && (p.armorStep != task.armorSteps || task.phase != AddressingPhase.ADDRESSING)) dismissPrompt()
        }
    }
    val pending = prompt
    WorkbenchDialog(show = pending != null, onDismissRequest = ::dismissPrompt,
        title = tr(when (pending?.action) {
            AddressingAction.START -> Res.string.addressing_start_question
            AddressingAction.ASSIGN -> Res.string.addressing_assign_question
            AddressingAction.SKIP -> Res.string.addressing_skip_question
            AddressingAction.RECOVER -> Res.string.addressing_recover_question
            else -> Res.string.addressing_end_question
        }), summary = when (pending?.action) {
            AddressingAction.START -> pending.kind?.let { tr(addressingStartSummary(it)) }
            AddressingAction.ASSIGN -> tr(Res.string.addressing_assign_summary)
            AddressingAction.SKIP -> tr(Res.string.addressing_skip_summary)
            AddressingAction.RECOVER -> tr(when (ui.recovery?.kind) {
                ModuleAddressingKind.SENSOR_ADAPTER -> Res.string.addressing_adapter_end_summary
                ModuleAddressingKind.WHEELS -> Res.string.addressing_recover_summary
                else -> Res.string.addressing_recover_accessory
            })
            else -> tr(if (pending?.kind == ModuleAddressingKind.SENSOR_ADAPTER) Res.string.addressing_adapter_end_summary else Res.string.addressing_end_summary)
        }) {
        if (pending?.action == AddressingAction.ASSIGN) Text(tr(Res.string.addressing_write_id, pending.id ?: 0), fontSize = 15.sp, fontWeight = FontWeight.Medium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(::dismissPrompt, Modifier.weight(1f).heightIn(min = 48.dp).testTag("addressing-confirm-cancel")) { Text(tr(Res.string.cancel)) }
            Button({
                val p = prompt ?: return@Button
                prompt = null
                if (p.action == AddressingAction.EXIT) onExitCancelled()
                val current = controller.state.value
                if (current.connection != p.connection || !current.connected) return@Button
                if (p.action == AddressingAction.ASSIGN && (p.candidate != current.task.candidateId || p.id !in current.task.selectableIds)) return@Button
                if (p.action == AddressingAction.SKIP && p.armorStep != current.task.armorSteps) return@Button
                when (p.action) {
                    AddressingAction.START -> { selected = null; chooseAgain = false; p.kind?.let { controller.begin(it, p.connection) } }
                    AddressingAction.ASSIGN -> p.id?.let { controller.assign(it, p.connection, p.candidate) }
                    AddressingAction.SKIP -> controller.skipArmor(p.connection, p.armorStep)
                    AddressingAction.RECOVER -> if (controller.state.value.task.blocksControl) controller.end(p.connection) else controller.recover(p.connection)
                    AddressingAction.END -> controller.end(p.connection)
                    AddressingAction.EXIT -> controller.end(p.connection, onExitComplete)
                }
            }, Modifier.weight(1f).heightIn(min = 48.dp).testTag("addressing-confirm"), colors = ButtonDefaults.buttonColorsPrimary()) {
                Text(tr(if (pending?.action == AddressingAction.START && pending.kind == ModuleAddressingKind.WHEELS)
                    Res.string.addressing_wheels_ready else Res.string.robot_power_confirm))
            }
        }
    }
    val colors = MiuixTheme.colorScheme
    Column(modifier.fillMaxSize().background(colors.background).testTag("robot-addressing-page")) {
        WorkbenchTopBar(
            title = tr(Res.string.addressing_title),
            modifier = Modifier.padding(horizontal = 12.dp).testTag("addressing-header"),
            compact = true,
            onBack = onBack,
            backLabel = tr(Res.string.back),
            backEnabled = !ui.ending,
            backTag = "addressing-back",
        )
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).testTag("addressing-body"),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.widthIn(max = HanppieDesignTokens.SettingsFormMaxWidth).fillMaxWidth()
                    .padding(HanppieDesignTokens.PagePaddingCompact),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (!task.blocksControl && ui.recovery == null) {
                    task.problem?.let { SettingsNotice(tr(addressingProblemText(it)), Modifier.testTag("addressing-problem"), error = true) }
                }
                ui.error?.let { SettingsNotice(it.resolve(), Modifier.testTag("addressing-error"), error = true) }
                if (ui.busy) {
                    Card(Modifier.fillMaxWidth().clip(HanppieTheme.shapes.card), colors = CardDefaults.defaultColors(color = colors.surfaceContainer)) {
                        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(20.dp))
                            Text(tr(if (ui.ending) Res.string.addressing_ending else Res.string.addressing_working),
                                Modifier.testTag("addressing-working"), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
                val recovery = ui.recovery
                if (recovery != null) {
                    Card(Modifier.fillMaxWidth().clip(HanppieTheme.shapes.card), colors = CardDefaults.defaultColors(color = colors.surfaceContainer)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(40.dp).background(colors.errorContainer, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                                    WorkbenchIcon(WorkbenchGlyph.INFO, colors.onErrorContainer, Modifier.size(20.dp))
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(tr(Res.string.addressing_interrupted), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                                    Text(tr(Res.string.addressing_origin, addressingKindName(recovery.kind), recovery.target.ip),
                                        fontSize = 13.sp, color = colors.onSurfaceVariantSummary)
                                }
                            }
                            Text(tr(Res.string.addressing_no_replay), fontSize = 14.sp, color = colors.onSurfaceVariantSummary)
                            if (!ui.connected) {
                                Button(model::reconnectAddressing, Modifier.heightIn(min = 48.dp).testTag("addressing-reconnect"),
                                    enabled = !console.busy && !ui.busy, colors = ButtonDefaults.buttonColorsPrimary()) {
                                    Text(tr(Res.string.addressing_reconnect))
                                }
                            } else if (ui.canRecover) {
                                Button({ request(AddressingAction.RECOVER) }, Modifier.heightIn(min = 48.dp).testTag("addressing-recover"),
                                    enabled = canChange && !ui.busy, colors = ButtonDefaults.buttonColorsPrimary()) {
                                    Text(tr(Res.string.addressing_recover))
                                }
                            } else {
                                SettingsNotice(tr(Res.string.addressing_wrong_robot), error = true)
                                Button(model::disconnect, Modifier.heightIn(min = 48.dp), enabled = !console.busy && !ui.busy) {
                                    Text(tr(Res.string.disconnect_close_session))
                                }
                            }
                        }
                    }
                } else if (!ui.connected || !console.connected) {
                    Card(Modifier.fillMaxWidth().clip(HanppieTheme.shapes.card), colors = CardDefaults.defaultColors(color = colors.surfaceContainer)) {
                        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(Modifier.size(44.dp).background(colors.secondaryContainer, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                                WorkbenchIcon(WorkbenchGlyph.CONNECT, colors.onSecondaryContainer, Modifier.size(22.dp))
                            }
                            Text(tr(Res.string.addressing_connect_first), fontSize = 15.sp, color = colors.onSurfaceVariantSummary)
                            Button(model::discover, Modifier.heightIn(min = 48.dp), enabled = !console.busy, colors = ButtonDefaults.buttonColorsPrimary()) {
                                Text(tr(Res.string.automatic_connection))
                            }
                        }
                    }
                } else if (task.blocksControl) {
                    task.kind?.let { kind ->
                        Card(Modifier.fillMaxWidth().clip(HanppieTheme.shapes.card), colors = CardDefaults.defaultColors(color = colors.surfaceContainer)) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(38.dp).background(colors.primaryVariant, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                                        WorkbenchIcon(WorkbenchGlyph.SETTINGS, colors.onPrimaryVariant, Modifier.size(19.dp))
                                    }
                                    Text(addressingKindName(kind), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                                }
                                task.problem?.let { SettingsNotice(tr(addressingProblemText(it)), Modifier.testTag("addressing-problem"), error = true) }
                                if (task.phase !in setOf(AddressingPhase.STARTING, AddressingPhase.ENDING, AddressingPhase.UNCERTAIN)) {
                                    when (kind) {
                                        ModuleAddressingKind.WHEELS -> WheelAddressingContent(controller, ui, canChange)
                                        ModuleAddressingKind.ARMOR -> ArmorAddressingContent(task, canChange && !ui.busy) { request(AddressingAction.SKIP) }
                                        ModuleAddressingKind.SERVO, ModuleAddressingKind.TOF ->
                                            AccessoryAddressingContent(controller, ui, canChange) { id -> request(AddressingAction.ASSIGN, id) }
                                        ModuleAddressingKind.SENSOR_ADAPTER -> AdapterAddressingContent(controller, ui, canChange)
                                    }
                                }
                            }
                        }
                    }
                } else if (ui.busy) {
                    SettingsNotice(tr(Res.string.addressing_keep_connected))
                } else if (selected != null) {
                    val kind = checkNotNull(selected)
                    Card(Modifier.fillMaxWidth().clip(HanppieTheme.shapes.card), colors = CardDefaults.defaultColors(color = colors.surfaceContainer)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(40.dp).background(colors.secondaryContainer, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                                    WorkbenchIcon(WorkbenchGlyph.SETTINGS, colors.onSecondaryContainer, Modifier.size(20.dp))
                                }
                                Text(addressingKindName(kind), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Text(tr(addressingPreparation(kind)), Modifier.testTag("addressing-preparation"),
                                fontSize = 14.sp, color = colors.onSurfaceVariantSummary)
                            val needsInventory = kind in setOf(ModuleAddressingKind.SERVO, ModuleAddressingKind.TOF, ModuleAddressingKind.SENSOR_ADAPTER)
                            if (needsInventory && health.modules == null) SettingsNotice(tr(Res.string.addressing_wait_inventory))
                            if (!canChange) SettingsNotice(tr(Res.string.addressing_task_active))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button({
                                    if (kind == ModuleAddressingKind.SENSOR_ADAPTER) { selected = null; chooseAgain = false; controller.begin(kind, ui.connection) }
                                    else request(AddressingAction.START)
                                }, Modifier.heightIn(min = 48.dp).testTag("addressing-start"),
                                    enabled = canChange && (!needsInventory || health.modules != null), colors = ButtonDefaults.buttonColorsPrimary()) {
                                    Text(tr(if (kind == ModuleAddressingKind.SENSOR_ADAPTER) Res.string.addressing_start_guide else Res.string.addressing_start))
                                }
                                Button({ selected = null; chooseAgain = true }, Modifier.heightIn(min = 48.dp).testTag("addressing-choose-another")) {
                                    Text(tr(Res.string.addressing_choose_another))
                                }
                            }
                        }
                    }
                } else if (task.phase == AddressingPhase.FINISHED && !chooseAgain) {
                    Card(Modifier.fillMaxWidth().clip(HanppieTheme.shapes.card), colors = CardDefaults.defaultColors(color = colors.surfaceContainer)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                val acked = task.kind == ModuleAddressingKind.SENSOR_ADAPTER || task.nativeEndAcknowledged
                                Box(
                                    Modifier.size(40.dp).background(if (acked) colors.primaryVariant else colors.secondaryContainer, RoundedCornerShape(12.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    WorkbenchIcon(if (acked) WorkbenchGlyph.ACTIVITY else WorkbenchGlyph.INFO,
                                        if (acked) colors.onPrimaryVariant else colors.onSecondaryContainer, Modifier.size(20.dp))
                                }
                                Text(tr(if (task.kind == ModuleAddressingKind.SENSOR_ADAPTER) Res.string.addressing_guide_ended
                                    else if (task.nativeEndAcknowledged) Res.string.addressing_end_ack else Res.string.addressing_result_unconfirmed),
                                    Modifier.testTag("addressing-result"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            }
                            if (task.verifiedWheels.isNotEmpty()) Text(tr(Res.string.addressing_wheels_checked, task.verifiedWheels.size), fontSize = 14.sp)
                            if (task.verifiedIds.isNotEmpty()) Text(tr(Res.string.addressing_checked_ids, task.verifiedIds.sorted().joinToString(", ")), fontSize = 14.sp)
                            if (task.kind == ModuleAddressingKind.ARMOR) Text(tr(Res.string.addressing_armor_report, task.armorSteps, task.skippedArmorSteps.size), fontSize = 14.sp)
                            Text(tr(Res.string.addressing_result_check), fontSize = 14.sp, color = colors.onSurfaceVariantSummary)
                            Button({ chooseAgain = true }, Modifier.heightIn(min = 48.dp).testTag("addressing-choose-another")) {
                                Text(tr(Res.string.addressing_choose_another))
                            }
                        }
                    }
                } else {
                    SettingsGroup(tr(Res.string.addressing_choose)) {
                        ModuleAddressingKind.entries.forEachIndexed { index, kind ->
                            if (index > 0) SettingsDivider()
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                    .testTag("addressing-kind-" + kind.name.lowercase())
                                    .clickable(role = Role.Button) { selected = kind }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(addressingKindName(kind), Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                WorkbenchIcon(WorkbenchGlyph.CHEVRON_RIGHT, colors.onSurfaceVariantSummary, Modifier.size(18.dp))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
        }
        if (ui.recovery == null && (task.blocksControl || ui.busy)) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                Button({
                    if (task.kind == ModuleAddressingKind.SENSOR_ADAPTER) controller.end(ui.connection) else request(AddressingAction.END)
                }, Modifier.widthIn(max = HanppieDesignTokens.SettingsFormMaxWidth).fillMaxWidth().heightIn(min = 48.dp).testTag("addressing-end"),
                    enabled = ui.connected && !ui.ending) {
                    Text(tr(if (task.kind == ModuleAddressingKind.SENSOR_ADAPTER) Res.string.addressing_end_guide else Res.string.addressing_end))
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.WheelAddressingContent(controller: RobotAddressingController, ui: AddressingUiState, canChange: Boolean) {
    val task = ui.task
    val colors = MiuixTheme.colorScheme
    if (task.phase == AddressingPhase.ADDRESSING) {
        Text(tr(Res.string.addressing_wheel_turn), fontSize = 14.sp)
        Text(tr(Res.string.addressing_wheel_order), fontSize = 14.sp, color = colors.onSurfaceVariantSummary)
        Column(Modifier.fillMaxWidth().background(colors.background, RoundedCornerShape(12.dp)).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(task.wheelPercent?.let { tr(Res.string.addressing_percent, it) } ?: tr(Res.string.addressing_wait_progress),
                Modifier.testTag("addressing-wheel-progress"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            task.wheelPercent?.let { percent ->
                LinearProgressIndicator(progress = (percent / 100f).coerceIn(0f, 1f), modifier = Modifier.fillMaxWidth())
            }
        }
        if (task.wheelReportedComplete) Button({ controller.prepareVerification(ui.connection) },
            Modifier.heightIn(min = 48.dp).testTag("addressing-verify"), enabled = canChange && !ui.busy,
            colors = ButtonDefaults.buttonColorsPrimary()) { Text(tr(Res.string.addressing_verify_wheels)) }
    } else if (task.phase == AddressingPhase.VERIFYING) {
        Text(tr(Res.string.addressing_wheel_hold_help), fontSize = 14.sp, color = colors.onSurfaceVariantSummary)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            AddressingWheel.entries.forEach { wheel ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WheelHoldButton(controller, ui.connection, wheel, canChange && !ui.busy && task.wheelTestReady &&
                        (task.wheelHeld == null || task.wheelHeld == wheel), task.wheelHeld == wheel, Modifier.weight(1f))
                    Button({ controller.confirmWheel(wheel, ui.connection) }, Modifier.weight(1f).heightIn(min = 48.dp)
                        .testTag("addressing-wheel-confirm-" + wheel.name.lowercase()),
                        enabled = !ui.busy && task.wheelHeld == null && wheel in task.testedWheels && wheel !in task.verifiedWheels) {
                        Text(tr(if (wheel in task.verifiedWheels) Res.string.addressing_checked else Res.string.addressing_wheel_matches))
                    }
                }
            }
        }
        Text(tr(Res.string.addressing_wheels_checked, task.verifiedWheels.size), Modifier.testTag("addressing-wheels-checked"),
            fontSize = 14.sp, color = colors.onSurfaceVariantSummary)
        if (task.wheelHeld != null && !task.wheelDriving) Text(tr(Res.string.addressing_wheel_release), fontSize = 13.sp, color = colors.onSurfaceVariantSummary)
    }
}

@Composable
private fun WheelHoldButton(controller: RobotAddressingController, connection: Long, wheel: AddressingWheel,
    enabled: Boolean, pressed: Boolean, modifier: Modifier = Modifier) {
    val colors = MiuixTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    var focused by remember { mutableStateOf(false) }
    var keyHeld by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val label = tr(Res.string.addressing_hold_wheel, addressingWheelName(wheel))
    DisposableEffect(controller, connection) { onDispose { controller.holdWheel(null, connection) } }
    LaunchedEffect(enabled) { if (!enabled && keyHeld) { keyHeld = false; controller.holdWheel(null, connection) } }
    Box(modifier.heightIn(min = 48.dp).testTag("addressing-wheel-hold-" + wheel.name.lowercase())
        .background(if (pressed) colors.primary else if (hovered) colors.surfaceVariant else colors.background, RoundedCornerShape(14.dp))
        .border(if (focused) 2.dp else 1.dp, if (focused) colors.primary else colors.dividerLine, RoundedCornerShape(14.dp))
        .semantics {
            role = Role.Button; contentDescription = label
            if (!enabled) disabled()
            else onClick { controller.pulseWheel(wheel, connection); true }
        }.focusRequester(focus).onFocusChanged {
            focused = it.isFocused
            if (!it.isFocused && keyHeld) { keyHeld = false; controller.holdWheel(null, connection) }
        }.onKeyEvent {
            if (!enabled || it.key !in setOf(Key.Spacebar, Key.Enter)) false
            else if (it.type == KeyEventType.KeyDown) {
                if (!keyHeld) { keyHeld = true; controller.holdWheel(wheel, connection) }; true
            } else if (it.type == KeyEventType.KeyUp) { keyHeld = false; controller.holdWheel(null, connection); true } else false
        }.focusable(enabled, interactions).hoverable(interactions, enabled)
        .pointerInput(enabled, connection) {
            if (enabled) awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false); down.consume(); focus.requestFocus()
                controller.holdWheel(wheel, connection)
                try { waitForUpOrCancellation() } finally { controller.holdWheel(null, connection) }
            }
        }.padding(horizontal = 12.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium,
            color = if (pressed) colors.onPrimary else if (enabled) colors.onSurface else colors.onSurfaceVariantSummary)
    }
}

@Composable
private fun ColumnScope.ArmorAddressingContent(task: RobotAddressingState, enabled: Boolean, onSkip: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(colors.background, RoundedCornerShape(12.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr(Res.string.addressing_armor_report, task.armorSteps, task.skippedArmorSteps.size),
            Modifier.testTag("addressing-armor-progress"), fontSize = 14.sp, fontWeight = FontWeight.Medium)
        LinearProgressIndicator(progress = (task.armorSteps / 4f).coerceIn(0f, 1f), modifier = Modifier.fillMaxWidth())
    }
    if (task.armorSteps < 4) {
        val next = tr(listOf(Res.string.addressing_armor_back, Res.string.addressing_armor_front, Res.string.addressing_armor_left, Res.string.addressing_armor_right)[task.armorSteps])
        Text(tr(Res.string.addressing_armor_next, next), Modifier.testTag("addressing-armor-next"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text(tr(Res.string.addressing_armor_help), fontSize = 14.sp, color = colors.onSurfaceVariantSummary)
        Button(onSkip, Modifier.heightIn(min = 48.dp).testTag("addressing-armor-skip"), enabled = enabled) { Text(tr(Res.string.addressing_skip_armor, next)) }
    } else Text(tr(Res.string.addressing_armor_check), fontSize = 14.sp, color = colors.onSurfaceVariantSummary)
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun ColumnScope.AccessoryAddressingContent(controller: RobotAddressingController, ui: AddressingUiState,
    canChange: Boolean, onAssign: (Int) -> Unit) {
    val task = ui.task
    val colors = MiuixTheme.colorScheme
    var selected by remember(ui.connection, task.candidateId, task.phase) { mutableStateOf<Int?>(null) }
    if (task.inventoryKnown) Text(tr(Res.string.addressing_inventory_age, task.inventoryAgeSeconds), fontSize = 13.sp, color = colors.onSurfaceVariantSummary)
    if (task.phase == AddressingPhase.DISCOVERING) {
        Text(tr(if (task.waitingForQuiet) Res.string.addressing_wait_quiet else if (task.candidateId == null)
            Res.string.addressing_connect_one else Res.string.addressing_one_module), fontSize = 14.sp)
        task.candidateId?.let {
            Box(Modifier.background(colors.primaryVariant, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(tr(Res.string.addressing_candidate, it), Modifier.testTag("addressing-candidate"),
                    fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.onPrimaryVariant)
            }
        }
        if (task.reservedIds.isNotEmpty()) Text(tr(Res.string.addressing_arm_reserved, task.reservedIds.sorted().joinToString(", ")),
            fontSize = 13.sp, color = colors.onSurfaceVariantSummary)
        if (task.assignedIds.isNotEmpty()) Text(tr(Res.string.addressing_pending_ids, task.assignedIds.sorted().joinToString(", ")),
            fontSize = 13.sp, color = colors.onSurfaceVariantSummary)
        if (task.candidateId != null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                (1..if (task.kind == ModuleAddressingKind.SERVO) 3 else 4).forEach { id ->
                    Button({ selected = id }, Modifier.heightIn(min = 48.dp).testTag("addressing-id-" + id),
                        enabled = canChange && !ui.busy && id in task.selectableIds,
                        colors = if (selected == id) ButtonDefaults.buttonColorsPrimary() else ButtonDefaults.buttonColors()) { Text(id.toString()) }
                }
            }
            val id = selected
            Button({ id?.let(onAssign) }, Modifier.heightIn(min = 48.dp).testTag("addressing-assign"),
                enabled = canChange && !ui.busy && id != null && id in task.selectableIds, colors = ButtonDefaults.buttonColorsPrimary()) {
                Text(if (id == null) tr(Res.string.addressing_select_id) else tr(Res.string.addressing_write_id, id))
            }
        }
        Button({ controller.prepareVerification(ui.connection) }, Modifier.heightIn(min = 48.dp).testTag("addressing-verify"),
            enabled = canChange && !ui.busy) { Text(tr(Res.string.addressing_verify_modules)) }
    } else if (task.phase == AddressingPhase.VERIFYING) {
        if (!task.inventoryKnown) Text(tr(Res.string.addressing_wait_verification_report), fontSize = 14.sp, color = colors.onSurfaceVariantSummary)
        else if (task.onlineIds.isEmpty()) Text(tr(Res.string.addressing_no_modules), fontSize = 14.sp, color = colors.onSurfaceVariantSummary)
        else {
            Text(tr(Res.string.addressing_identify_help), fontSize = 14.sp, color = colors.onSurfaceVariantSummary)
            task.onlineIds.sorted().forEachIndexed { index, id ->
                if (index > 0) SettingsDivider(horizontalPadding = 0.dp)
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr(Res.string.addressing_module_id, id), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ controller.identify(id, ui.connection) }, Modifier.heightIn(min = 48.dp).testTag("addressing-identify-" + id),
                            enabled = canChange && !ui.busy && task.identifyingId == null) { Text(tr(Res.string.addressing_identify)) }
                        Button({ controller.confirmModule(id, ui.connection) }, Modifier.heightIn(min = 48.dp).testTag("addressing-module-confirm-" + id),
                            enabled = !ui.busy && id in task.identifiedIds && task.identifyingId == null && id !in task.verifiedIds) {
                            Text(tr(if (id in task.verifiedIds) Res.string.addressing_checked else Res.string.addressing_module_matches))
                        }
                    }
                }
            }
        }
        task.identifyingId?.let { Text(tr(Res.string.addressing_identifying, it), Modifier.testTag("addressing-identifying"),
            fontSize = 14.sp, color = colors.primary) }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun ColumnScope.AdapterAddressingContent(controller: RobotAddressingController, ui: AddressingUiState, canChange: Boolean) {
    val task = ui.task
    val colors = MiuixTheme.colorScheme
    var selected by remember(ui.connection) { mutableStateOf(1) }
    Text(tr(Res.string.addressing_adapter_steps), fontSize = 14.sp, color = colors.onSurfaceVariantSummary)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        (1..6).forEach { id ->
            Button({ selected = id }, Modifier.heightIn(min = 48.dp).testTag("addressing-adapter-id-" + id),
                colors = if (selected == id) ButtonDefaults.buttonColorsPrimary() else ButtonDefaults.buttonColors()) { Text(id.toString()) }
        }
    }
    Column(Modifier.fillMaxWidth().background(colors.background, RoundedCornerShape(12.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(tr(Res.string.addressing_adapter_pattern, selected), fontSize = 14.sp, fontWeight = FontWeight.Medium)
        val lit = when (selected) { 5 -> setOf(1, 4); 6 -> setOf(2, 4); else -> setOf(selected) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            (1..4).forEach { id ->
                val label = tr(if (id in lit) Res.string.addressing_led_on else Res.string.addressing_led_off, id)
                Box(Modifier.size(48.dp).testTag("addressing-adapter-led-" + id).semantics { contentDescription = label }
                    .background(if (id in lit) colors.primary else colors.surfaceContainer, RoundedCornerShape(12.dp))
                    .border(1.dp, if (id in lit) colors.primary else colors.dividerLine, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center) {
                    Text(id.toString(), color = if (id in lit) colors.onPrimary else colors.onSurfaceVariantSummary,
                        fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
    Text(tr(Res.string.addressing_online_ids, task.onlineIds.sorted().joinToString(", ").ifEmpty { "—" }), fontSize = 14.sp)
    Text(tr(Res.string.addressing_inventory_age, task.inventoryAgeSeconds), fontSize = 13.sp, color = colors.onSurfaceVariantSummary)
    if (selected !in task.onlineIds) Text(tr(Res.string.addressing_adapter_wait, selected), fontSize = 14.sp, color = colors.onSurfaceVariantSummary)
    Button({ controller.confirmModule(selected, ui.connection) }, Modifier.heightIn(min = 48.dp).testTag("addressing-adapter-confirm"),
        enabled = canChange && !ui.busy && selected in task.onlineIds && selected !in task.verifiedIds,
        colors = ButtonDefaults.buttonColorsPrimary()) {
        Text(tr(if (selected in task.verifiedIds) Res.string.addressing_checked else Res.string.addressing_adapter_matches))
    }
}

@Composable internal fun addressingKindName(kind: ModuleAddressingKind): String = tr(when (kind) {
    ModuleAddressingKind.WHEELS -> Res.string.addressing_wheels
    ModuleAddressingKind.ARMOR -> Res.string.addressing_armor
    ModuleAddressingKind.SERVO -> Res.string.addressing_servo
    ModuleAddressingKind.TOF -> Res.string.addressing_tof
    ModuleAddressingKind.SENSOR_ADAPTER -> Res.string.addressing_adapter
})
@Composable private fun addressingWheelName(wheel: AddressingWheel): String = tr(when (wheel) {
    AddressingWheel.FRONT_RIGHT -> Res.string.addressing_front_right
    AddressingWheel.FRONT_LEFT -> Res.string.addressing_front_left
    AddressingWheel.REAR_LEFT -> Res.string.addressing_rear_left
    AddressingWheel.REAR_RIGHT -> Res.string.addressing_rear_right
})
private fun addressingPreparation(kind: ModuleAddressingKind): StringResource = when (kind) {
    ModuleAddressingKind.WHEELS -> Res.string.addressing_prepare_wheels
    ModuleAddressingKind.ARMOR -> Res.string.addressing_prepare_armor
    ModuleAddressingKind.SERVO -> Res.string.addressing_prepare_servo
    ModuleAddressingKind.TOF -> Res.string.addressing_prepare_tof
    ModuleAddressingKind.SENSOR_ADAPTER -> Res.string.addressing_prepare_adapter
}
private fun addressingProblemText(problem: AddressingProblem): StringResource = when (problem) {
    AddressingProblem.RESULT_UNKNOWN -> Res.string.addressing_unknown
    AddressingProblem.MULTIPLE_MODULES -> Res.string.addressing_multiple
    AddressingProblem.ARM_CHANGED -> Res.string.addressing_arm_changed
    AddressingProblem.ARM_RESERVATIONS -> Res.string.addressing_arm_unknown
    AddressingProblem.WHEEL_REPORT -> Res.string.addressing_wheel_report_error
    AddressingProblem.SKIP_RACED -> Res.string.addressing_skip_raced
}
private fun addressingStartSummary(kind: ModuleAddressingKind): StringResource = when (kind) {
    ModuleAddressingKind.WHEELS -> Res.string.addressing_start_wheels
    ModuleAddressingKind.ARMOR -> Res.string.addressing_start_armor
    ModuleAddressingKind.SERVO, ModuleAddressingKind.TOF -> Res.string.addressing_start_accessory
    ModuleAddressingKind.SENSOR_ADAPTER -> Res.string.addressing_prepare_adapter
}
