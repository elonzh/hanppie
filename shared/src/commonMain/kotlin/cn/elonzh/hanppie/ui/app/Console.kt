package cn.elonzh.hanppie.ui.app

import cn.elonzh.hanppie.ui.robot.telemetry.signalQualityLabel
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import androidx.savedstate.serialization.SavedStateConfiguration
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.robot.lab.ScriptRunPhase
import cn.elonzh.hanppie.ui.chat.ChatPage
import cn.elonzh.hanppie.ui.chat.ChatSessionIndexPage
import cn.elonzh.hanppie.ui.design.HanppieBrandAssets
import cn.elonzh.hanppie.ui.design.HanppieDesignTokens
import cn.elonzh.hanppie.ui.design.HanppieTheme
import cn.elonzh.hanppie.ui.design.LocalSystemBarDarkOverride
import cn.elonzh.hanppie.ui.design.WorkbenchDialog
import cn.elonzh.hanppie.ui.design.WorkbenchGlyph
import cn.elonzh.hanppie.ui.design.WorkbenchIconButton
import cn.elonzh.hanppie.ui.design.WorkbenchTopBar
import cn.elonzh.hanppie.ui.design.icon
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.robot.device.ConnectionDetail
import cn.elonzh.hanppie.ui.robot.device.ConnectionGuideMode
import cn.elonzh.hanppie.ui.robot.device.ConnectionGuidePage
import cn.elonzh.hanppie.ui.guide.GuideDestination
import cn.elonzh.hanppie.ui.guide.UsageGuidePage
import cn.elonzh.hanppie.ui.robot.device.ConnectionStatusChip
import cn.elonzh.hanppie.ui.robot.device.RobotExperience
import cn.elonzh.hanppie.ui.robot.device.RobotHealthAlertButton
import cn.elonzh.hanppie.ui.robot.diagnostics.DebugPage
import cn.elonzh.hanppie.ui.robot.diagnostics.RobotFilesDebugTab
import cn.elonzh.hanppie.ui.scripts.EditorDocument
import cn.elonzh.hanppie.ui.scripts.ScriptPage
import cn.elonzh.hanppie.ui.scripts.scriptRunColor
import cn.elonzh.hanppie.ui.settings.SettingsPage
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.sample
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import kotlinx.serialization.modules.subclass
import org.jetbrains.compose.resources.painterResource
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val Ink: Color @Composable get() = MiuixTheme.colorScheme.onSurface
private val CanvasColor: Color @Composable get() = MiuixTheme.colorScheme.background
private val workbenchNavigationConfiguration = SavedStateConfiguration {
    serializersModule = SerializersModule {
        polymorphic(NavKey::class) {
            subclass(RobotRoute.serializer())
            subclass(ScriptRoute.serializer())
            subclass(DebugRoute.serializer())
            subclass(ChatRoute.serializer())
            subclass(ChatConversationRoute.serializer())
            subclass(SettingsRoute.serializer())
            subclass(UsageGuideRoute.serializer())
            subclass(RobotAlbumRoute.serializer())
            subclass(RobotWifiRoute.serializer())
            subclass(RobotAddressingRoute.serializer())
            subclass(ReticleCalibrationRoute.serializer())
            subclass(RobotCalibrationRoute.serializer())
            subclass(RobotFirmwareRoute.serializer())
            subclass(RobotArmRoute.serializer())
            subclass(RobotExtensionRoute.serializer())
            subclass(ConnectionGuideRoute.serializer())
            subclass(DirectConnectionGuideRoute.serializer())
            subclass(RouterConnectionGuideRoute.serializer())
        }
    }
}

@Composable
@OptIn(FlowPreview::class, ExperimentalLayoutApi::class)
internal fun Console(
    model: ConsoleController,
    document: MutableState<EditorDocument>,
    onCockpitChanged: (Boolean) -> Unit = {},
    onImport: () -> Unit = {},
    onExport: () -> Unit = {},
    onImportAudio: () -> Unit = {},
    hostError: cn.elonzh.hanppie.ui.i18n.UiText? = null,
    onHostError: (cn.elonzh.hanppie.ui.i18n.UiText?) -> Unit = {},
    onPushToTalkStart: (() -> Unit)? = null,
    onPushToTalkStop: (() -> Unit)? = null,
    onRobotFileUpload: ((String) -> Unit)? = null,
    onRobotFileDownload: ((cn.elonzh.hanppie.robot.files.RobotFileEntry) -> Unit)? = null,
    onRobotFileOpen: ((cn.elonzh.hanppie.robot.files.RobotFileEntry) -> Unit)? = null,
    onRobotMediaOpen: ((cn.elonzh.hanppie.ui.robot.album.LocalRobotMedia) -> Unit)? = null,
    onRobotMediaExport: ((cn.elonzh.hanppie.ui.robot.album.LocalRobotMedia) -> Unit)? = null,
    onOpenWifiSettings: (() -> Unit)? = null,
    onImportRobotFirmware: (() -> Unit)? = null,
) {
    val renderState = remember(model) { model.state.sample(100) }
    val state by renderState.collectAsState(initial = model.state.value)
    val connectionPreferences by model.connectionPreferences.collectAsState()
    val backStack = rememberNavBackStack(workbenchNavigationConfiguration, RobotRoute)
    val currentRoute = backStack.last() as WorkbenchRoute
    val currentHostError by rememberUpdatedState(hostError)
    val currentOnHostError by rememberUpdatedState(onHostError)
    var cockpitActive by remember { mutableStateOf(false) }
    val armUi by model.robotArm.state.collectAsState()
    val armRemote by model.remoteEnabled.collectAsState()
    val armForeground by model.foregroundState.collectAsState()
    val armChat by model.chat.state.collectAsState()
    val armAddressing by model.robotAddressing.state.collectAsState()
    val armCalibration by model.robotCalibration.state.collectAsState()
    val armFirmware by model.robotFirmware.state.collectAsState()
    LaunchedEffect(currentRoute, armRemote, armForeground, armUi.connection, armUi.changing, state.connected,
        state.busy, state.scriptRunPhase, armChat.running, armAddressing.blocksControl, armCalibration.blocksControl, armFirmware.blocksControl) {
        model.robotArm.setActive((currentRoute == RobotArmRoute || currentRoute == RobotRoute && armRemote) &&
            armForeground && state.connected && (!state.busy || armUi.changing) && !state.scriptRunPhase.mayBeExecuting &&
            !armChat.running && !armAddressing.blocksControl && !armCalibration.blocksControl && !armFirmware.blocksControl)
    }
    val extensionUi by model.robotExtensions.state.collectAsState()
    LaunchedEffect(currentRoute, armRemote, armForeground, extensionUi.connection, extensionUi.changing, state.connected,
        state.busy, state.scriptRunPhase, armChat.running, armAddressing.blocksControl, armCalibration.blocksControl, armFirmware.blocksControl) {
        model.robotExtensions.setActive(currentRoute == RobotExtensionRoute && !armRemote && armForeground && state.connected &&
            (!state.busy || extensionUi.changing) && !state.scriptRunPhase.mayBeExecuting && !armChat.running &&
            !armAddressing.blocksControl && !armCalibration.blocksControl && !armFirmware.blocksControl)
    }
    DisposableEffect(model) { onDispose { model.robotArm.setActive(false); model.robotExtensions.setActive(false) } }
    val focus = LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    fun openAlbum() {
        focus.clearFocus(); keyboard?.hide(); currentOnHostError(null)
        if (backStack.lastOrNull() != RobotAlbumRoute) backStack.add(RobotAlbumRoute)
    }
    fun openWifi() {
        focus.clearFocus(); keyboard?.hide()
        if (backStack.lastOrNull() != RobotWifiRoute) backStack.add(RobotWifiRoute)
    }
    var showRobotMaintenance by rememberSaveable { mutableStateOf(false) }
    var showModelSettings by rememberSaveable { mutableStateOf(false) }
    var addressingExitRequested by remember { mutableStateOf(false) }
    fun requestAddressingExit(): Boolean {
        if (backStack.lastOrNull() != RobotAddressingRoute) return false
        val addressing = model.robotAddressing.state.value
        if (!addressing.task.blocksControl && !addressing.busy) return false
        model.robotAddressing.holdWheel(null)
        addressingExitRequested = true
        return true
    }
    var calibrationExitRequested by remember { mutableStateOf(false) }
    fun requestCalibrationExit(): Boolean {
        if (backStack.lastOrNull() != RobotCalibrationRoute) return false
        val calibration = model.robotCalibration.state.value
        if (!calibration.task.blocksControl && !calibration.busy) return false
        model.robotCalibration.stopAutomaticContinuation()
        calibrationExitRequested = true
        return true
    }
    var firmwareExitRequested by remember { mutableStateOf(false) }
    fun requestFirmwareExit(): Boolean {
        if (backStack.lastOrNull() != RobotFirmwareRoute) return false
        val firmware = model.robotFirmware.state.value
        if (!firmware.blocksControl) return false
        firmwareExitRequested = true
        return true
    }
    var armExitRequested by remember { mutableStateOf(false) }
    fun requestArmExit(): Boolean {
        if (backStack.lastOrNull() != RobotArmRoute || !model.robotArm.state.value.changing) return false
        armExitRequested = true
        return true
    }
    fun openExtensions() {
        model.haltRemote(); focus.clearFocus(); keyboard?.hide()
        if (backStack.lastOrNull() != RobotExtensionRoute) backStack.add(RobotExtensionRoute)
    }
    fun openArm() {
        model.haltRemote(); focus.clearFocus(); keyboard?.hide()
        if (backStack.lastOrNull() != RobotArmRoute) backStack.add(RobotArmRoute)
    }
    fun openFirmware() {
        model.haltRemote(); focus.clearFocus(); keyboard?.hide()
        if (backStack.lastOrNull() != RobotFirmwareRoute) backStack.add(RobotFirmwareRoute)
    }
    fun openCalibration() {
        model.haltRemote(); focus.clearFocus(); keyboard?.hide()
        if (backStack.lastOrNull() != RobotCalibrationRoute) backStack.add(RobotCalibrationRoute)
    }
    fun openAddressing() {
        model.haltRemote(); focus.clearFocus(); keyboard?.hide()
        if (backStack.lastOrNull() != RobotAddressingRoute) backStack.add(RobotAddressingRoute)
    }
    fun openReticleCalibration() {
        model.haltRemote(); focus.clearFocus(); keyboard?.hide()
        if (backStack.lastOrNull() != ReticleCalibrationRoute) backStack.add(ReticleCalibrationRoute)
    }
    fun navigate(index: Int) {
        if (requestAddressingExit() || requestCalibrationExit() || requestFirmwareExit() || requestArmExit()) return
        showRobotMaintenance = false
        showModelSettings = false
        focus.clearFocus()
        keyboard?.hide()
        while (backStack.size > 1) backStack.removeLastOrNull()
        backStack[0] = workbenchRoute(index)
    }
    fun openHealth() {
        model.haltRemote()
        navigate(4); showRobotMaintenance = true
    }
    fun openModelSettings() {
        navigate(4); showModelSettings = true
    }
    var chatScriptUnavailable by remember { mutableStateOf(false) }
    var pendingChatScript by remember { mutableStateOf<String?>(null) }
    fun openChatScript(scriptId: String) {
        val script = model.scriptLibrary.state.value.scripts.firstOrNull { it.id == scriptId }
        if (script == null) {
            chatScriptUnavailable = true
        } else {
            chatScriptUnavailable = false
            document.value = EditorDocument.from(script)
            focus.clearFocus()
            keyboard?.hide()
            if (backStack.lastOrNull() != ScriptRoute) backStack.add(ScriptRoute)
        }
    }
    WorkbenchDialog(show = pendingChatScript != null, onDismissRequest = { pendingChatScript = null },
        title = tr(Res.string.replace_unsaved_script), summary = tr(Res.string.your_changes_have_not_been_saved)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ pendingChatScript = null }, Modifier.weight(1f).heightIn(min = 48.dp)) { Text(tr(Res.string.back)) }
            Button({
                pendingChatScript?.let(::openChatScript)
                pendingChatScript = null
            }, Modifier.weight(1f).heightIn(min = 48.dp)) { Text(tr(Res.string.discard_changes)) }
        }
    }
    var connectionDetails by remember { mutableStateOf(false) }
    var manual by rememberSaveable { mutableStateOf(false) }
    var manualAttempted by rememberSaveable { mutableStateOf(false) }
    var ip by rememberSaveable { mutableStateOf("") }
    var appId by rememberSaveable { mutableStateOf("") }
    var diagnosticTab by rememberSaveable { mutableStateOf(0) }
    fun openConnectionGuide() {
        navigate(0)
        backStack.add(ConnectionGuideRoute)
    }
    LaunchedEffect(connectionPreferences.appId) {
        if (appId.isBlank()) appId = connectionPreferences.appId
    }
    fun goBack() {
        if (requestAddressingExit() || requestCalibrationExit() || requestFirmwareExit() || requestArmExit()) return
        if (backStack.lastOrNull() == RobotWifiRoute && model.robotWifi.state.value.busy) return
        if (backStack.size > 1) backStack.removeLastOrNull()
        else if (backStack.lastOrNull() != RobotRoute) backStack[0] = RobotRoute
    }
    fun openGuide() {
        focus.clearFocus(); keyboard?.hide()
        if (backStack.lastOrNull() !is UsageGuideRoute) backStack.add(UsageGuideRoute())
    }
    fun openDiagnostics() {
        focus.clearFocus(); keyboard?.hide()
        if (backStack.lastOrNull() != DebugRoute) backStack.add(DebugRoute)
    }
    val chatHistoryOpen = rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.connected, state.busy, currentRoute) {
        if (state.connected && manual) {
            manual = false
            manualAttempted = false
        }
        // Only leave connection guides once the whole pairing/connection workflow has settled
        // (including final router-pairing acknowledgement) so failure stays visible with Retry (R2-UI-3).
        if (state.connected && !state.busy &&
            currentRoute in listOf(ConnectionGuideRoute, DirectConnectionGuideRoute, RouterConnectionGuideRoute)) {
            navigate(0)
        }
    }


    WorkbenchDialog(show = connectionDetails, onDismissRequest = { connectionDetails = false }, title = tr(Res.string.connection_details)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).testTag("connection-details-body"),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Image(painterResource(HanppieBrandAssets.avatar), null, Modifier.size(64.dp))
                Column(Modifier.weight(1f)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(state.productName, Modifier.weight(1f), fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                        WorkbenchIconButton(tr(Res.string.debug), WorkbenchGlyph.ACTIVITY,
                            onClick = { connectionDetails = false; openDiagnostics() }, quiet = true, tag = "connection-diagnostics")
                    }
                    Text(if (state.connected) tr(Res.string.connected) else state.status, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 13.sp)
                }
            }
            Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(16.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ConnectionDetail(tr(Res.string.robot_ipv4), state.connectedAddress ?: "—")
                    ConnectionDetail(tr(Res.string.battery), state.battery?.let { "$it%" } ?: "—")
                    ConnectionDetail(tr(Res.string.signal), signalQualityLabel(state.signalQuality))
                    ConnectionDetail(tr(Res.string.script), state.scriptStatus)
                }
            }
            if (state.connected) {
                Button({ model.disconnect(); connectionDetails = false }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !state.busy) { Text(tr(Res.string.disconnect_close_session)) }
            } else {
                Button({ connectionDetails = false; model.discover() }, Modifier.fillMaxWidth().heightIn(min = 48.dp), colors = ButtonDefaults.buttonColorsPrimary(), enabled = !state.busy) { Text(tr(Res.string.automatic_connection)) }
                Button({ connectionDetails = false; openConnectionGuide() }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("connection-guide")) { Text(tr(Res.string.connection_settings)) }
            }
        }
    }

    WorkbenchDialog(show = manual, onDismissRequest = { manual = false; manualAttempted = false }, title = tr(Res.string.manual_connection)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).testTag("manual-connection-body"),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextField(ip, { ip = it }, modifier = Modifier.testTag("manual-ip"), label = tr(Res.string.robot_ipv4), singleLine = true)
            TextField(appId, { appId = it }, modifier = Modifier.testTag("manual-app-id"), label = tr(Res.string.appid_8_hex_characters), singleLine = true)
            if (manualAttempted) state.error?.let { error ->
                Text(error.resolve(), color = MiuixTheme.colorScheme.error, fontSize = 13.sp)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button({ manual = false; manualAttempted = false }, Modifier.weight(1f).heightIn(min = 48.dp).testTag("manual-connect-cancel")) { Text(tr(Res.string.cancel)) }
                Spacer(Modifier.width(8.dp))
                Button({ manualAttempted = true; model.connect(ip, appId) }, Modifier.weight(1f).heightIn(min = 48.dp).testTag("manual-connect-submit"), enabled = !state.busy && !state.connected,
                    colors = ButtonDefaults.buttonColorsPrimary()) { Text(tr(Res.string.connect)) }
            }
        }
    }
    val systemBarDarkOverride = LocalSystemBarDarkOverride.current
    val darkSceneBars = (currentRoute == RobotRoute && cockpitActive) || currentRoute == ReticleCalibrationRoute
    DisposableEffect(systemBarDarkOverride, darkSceneBars) {
        systemBarDarkOverride?.value = if (darkSceneBars) true else null
        onDispose { systemBarDarkOverride?.value = null }
    }
    NavDisplay(
        backStack = backStack,
        modifier = Modifier.fillMaxSize(),
        onBack = ::goBack,
        transitionSpec = {
            if (backStack.size > 1) {
                (slideInHorizontally(animationSpec = tween(220)) { it / 5 } + fadeIn(tween(220))) togetherWith
                    fadeOut(tween(160))
            } else {
                fadeIn(tween(150)) togetherWith fadeOut(tween(120))
            }
        },
        popTransitionSpec = {
            (slideInHorizontally(animationSpec = tween(220)) { -it / 6 } + fadeIn(tween(180))) togetherWith
                (slideOutHorizontally(animationSpec = tween(220)) { it } + fadeOut(tween(200)))
        },
        predictivePopTransitionSpec = {
            (slideInHorizontally(animationSpec = tween(220)) { -it / 6 } + fadeIn(tween(180))) togetherWith
                (slideOutHorizontally(animationSpec = tween(220)) { it } + fadeOut(tween(200)))
        },
        entryProvider = { key ->
            NavEntry(key) {
                val route = key as WorkbenchRoute
                    val routeTab = route.topLevelIndex
                    BoxWithConstraints(Modifier.fillMaxSize().background(CanvasColor)) {
                        val density = LocalDensity.current
                        val imeBottom = with(density) { WindowInsets.ime.getBottom(density).toDp() }
                        val availableHeight = (maxHeight - imeBottom).coerceAtLeast(0.dp)
                        val compact = maxWidth < HanppieDesignTokens.CompactBreakpoint
                        val useNavigationRail = !compact || maxWidth > maxHeight
                        val shortWindow = availableHeight < 480.dp
                        val compactHeader = compact || shortWindow
                        val inCockpit = route == RobotRoute && cockpitActive
                        val showNavigation = !inCockpit &&
                            route != ChatConversationRoute &&
                            route != ReticleCalibrationRoute &&
                            route != RobotAddressingRoute &&
                            route != RobotCalibrationRoute &&
                            route != RobotFirmwareRoute &&
                            route != RobotArmRoute &&
                            route != RobotExtensionRoute &&
                            route !is UsageGuideRoute
                        val isFullBleed = inCockpit || route == ReticleCalibrationRoute
                        val workspacePage = route == ScriptRoute || route == ChatRoute || route == ChatConversationRoute || route == ReticleCalibrationRoute || route == RobotAlbumRoute || route == RobotWifiRoute || route == RobotAddressingRoute || route == RobotCalibrationRoute || route == RobotFirmwareRoute || route == RobotArmRoute || route == RobotExtensionRoute || route is UsageGuideRoute
                        val compressedHeight = availableHeight < 240.dp
                        val compressedChat = (route == ChatRoute || route == ChatConversationRoute) && compressedHeight
                        LaunchedEffect(route, useNavigationRail) {
                            if (route == ChatConversationRoute && useNavigationRail && backStack.lastOrNull() == ChatConversationRoute) {
                                backStack.removeLastOrNull()
                            }
                        }
                        val isConnectionGuide = route == ConnectionGuideRoute ||
                            route == DirectConnectionGuideRoute || route == RouterConnectionGuideRoute
                        val railWidth = if (shortWindow) 68.dp else 80.dp
                        val horizontalPadding = if (isFullBleed) 0.dp else if (compactHeader) HanppieDesignTokens.PagePaddingCompact
                        else HanppieDesignTokens.PagePaddingExpanded
                        val chatExpanded = (maxWidth - (if (showNavigation && useNavigationRail) railWidth else 0.dp) - horizontalPadding * 2) >= 840.dp
                        val connectionMode = connectionPreferences.robots.firstOrNull { it.ip == state.connectedAddress }?.mode
                            ?: cn.elonzh.hanppie.ui.settings.ConnectionMode.UNKNOWN
                        Row(Modifier.fillMaxSize()) {
                            if (showNavigation && useNavigationRail) NavigationRail(color = HanppieTheme.colors.navContainer,
                                defaultWindowInsetsPadding = true,
                                minWidth = railWidth,
                                header = if (shortWindow) null else {
                                    { Image(painterResource(HanppieBrandAssets.avatar), null,
                                        Modifier.padding(vertical = 12.dp).size(34.dp)) }
                                }) {
                                workbenchDestinations.forEach { destination ->
                                    val index = destination.route.topLevelIndex
                                    val isSelected = routeTab == index
                                    WorkbenchNavRailItem(
                                        selected = isSelected,
                                        label = tr(destination.navLabel),
                                        accessibleLabel = tr(destination.title),
                                        glyph = destination.glyph,
                                        compact = shortWindow,
                                        tag = "navigate-$index",
                                        onClick = { navigate(index) },
                                    )
                                }
                            }
                            val bodyInsetsModifier = when {
                                isFullBleed -> Modifier
                                showNavigation && useNavigationRail -> Modifier.windowInsetsPadding(
                                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.End + WindowInsetsSides.Bottom)
                                )
                                showNavigation -> Modifier.windowInsetsPadding(WindowInsets.ime.only(WindowInsetsSides.Bottom))
                                else -> Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                            }
                            Column(Modifier.weight(1f).fillMaxHeight().then(bodyInsetsModifier), horizontalAlignment = Alignment.CenterHorizontally) {
                                if (!cockpitActive) currentHostError?.let {
                                    Box(if (isFullBleed) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)) else Modifier) {
                                        HostFeedback(it) { currentOnHostError(null) }
                                    }
                                }
                                val hostBannerActive = !cockpitActive && currentHostError != null
                                Column(Modifier.weight(1f)
                                    .then(if (isFullBleed && hostBannerActive) Modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)) else Modifier)
                                    .then(if (showNavigation && !useNavigationRail) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)) else Modifier)
                                    .then(if (workspacePage || isFullBleed) Modifier else Modifier.widthIn(max = HanppieDesignTokens.PageMaxWidth))
                                    .fillMaxWidth()
                                    .padding(horizontal = horizontalPadding)
                                    .padding(bottom = if (isFullBleed) 0.dp else if (workspacePage && compressedHeight) 4.dp else if (workspacePage && shortWindow) 8.dp else if (workspacePage && compactHeader) 12.dp else if (workspacePage) 20.dp else 0.dp)) {
                                    if (route == DebugRoute) {
                                        WorkbenchTopBar(
                                            title = tr(Res.string.debug),
                                            compact = compactHeader,
                                            dense = shortWindow,
                                            onBack = ::goBack.takeIf { backStack.size > 1 },
                                            backLabel = tr(Res.string.back),
                                            backTag = "debug-back",
                                            actions = {
                                                ConnectionStatusChip(state, connectionMode = connectionMode) { connectionDetails = true }
                                                if (!state.connected) {
                                                    WorkbenchIconButton(
                                                        tr(Res.string.manual_connection),
                                                        WorkbenchGlyph.CONNECT,
                                                        { manualAttempted = false; manual = true },
                                                        quiet = true,
                                                        tag = "manual-connect",
                                                    )
                                                }
                                                if (diagnosticTab != RobotFilesDebugTab) {
                                                    WorkbenchIconButton(
                                                        tr(Res.string.clear),
                                                        WorkbenchGlyph.DELETE,
                                                        model::clearLogs,
                                                        quiet = true,
                                                    )
                                                }
                                            },
                                        )
                                    } else if (route == RobotRoute && !inCockpit) {
                                        WorkbenchTopBar(
                                            title = tr(Res.string.my_robot),
                                            compact = compactHeader,
                                            dense = shortWindow,
                                            actions = {
                                                if (state.connected) RobotHealthAlertButton(model, ::openHealth)
                                                ConnectionStatusChip(state, connectionMode = connectionMode) { connectionDetails = true }
                                                WorkbenchIconButton(
                                                    label = tr(Res.string.guide_title),
                                                    glyph = WorkbenchGlyph.GUIDE,
                                                    onClick = ::openGuide,
                                                    quiet = true,
                                                    tag = "home-user-guide",
                                                )
                                            },
                                        )
                                    } else if (route == ChatConversationRoute) {
                                        val activeSessionTitle = armChat.sessions.firstOrNull { it.id == armChat.sessionId }?.title
                                            ?.takeIf { it.isNotBlank() } ?: tr(Res.string.chat)
                                        WorkbenchTopBar(
                                            title = activeSessionTitle,
                                            compact = compactHeader,
                                            dense = compressedChat,
                                            onBack = ::goBack,
                                            backLabel = tr(Res.string.back),
                                            backTag = "chat-back",
                                            actions = {
                                                WorkbenchIconButton(
                                                    label = tr(Res.string.new_chat),
                                                    glyph = WorkbenchGlyph.ADD,
                                                    onClick = { focus.clearFocus(); keyboard?.hide(); model.chat.newSession() },
                                                    enabled = armChat.canBrowseSessions,
                                                    quiet = true,
                                                    tag = "chat-new-session",
                                                )
                                                ConnectionStatusChip(state, connectionMode = connectionMode) { connectionDetails = true }
                                            },
                                        )
                                    } else if (routeTab != 1 && route != RobotRoute && route != SettingsRoute && route != ReticleCalibrationRoute && route != RobotAlbumRoute && route != RobotWifiRoute && route != RobotAddressingRoute && route != RobotCalibrationRoute && route != RobotFirmwareRoute && route != RobotArmRoute && route != RobotExtensionRoute && route !is UsageGuideRoute && !isConnectionGuide) {
                                        WorkbenchTopBar(
                                            title = if (routeTab == 0) tr(Res.string.my_robot) else tr(workbenchDestinations.first { it.route.topLevelIndex == routeTab }.title),
                                            compact = compactHeader,
                                            dense = compressedChat,
                                            actions = {
                                                if (route == ChatRoute && !useNavigationRail) {
                                                    WorkbenchIconButton(
                                                        label = tr(Res.string.new_chat),
                                                        glyph = WorkbenchGlyph.ADD,
                                                        onClick = {
                                                            focus.clearFocus(); keyboard?.hide()
                                                            model.chat.newSession()
                                                            if (backStack.lastOrNull() != ChatConversationRoute) backStack.add(ChatConversationRoute)
                                                        },
                                                        enabled = armChat.canBrowseSessions,
                                                        quiet = true,
                                                        tag = "new-conversation",
                                                    )
                                                } else if (route == ChatRoute && !chatExpanded) {
                                                    WorkbenchIconButton(
                                                        label = tr(Res.string.conversations),
                                                        glyph = WorkbenchGlyph.CHAT,
                                                        onClick = { focus.clearFocus(); keyboard?.hide(); chatHistoryOpen.value = true },
                                                        enabled = armChat.canBrowseSessions,
                                                        quiet = true,
                                                    )
                                                }
                                                ConnectionStatusChip(state, connectionMode = connectionMode) { connectionDetails = true }
                                            },
                                        )
                                    }
                                    if ((route == ChatRoute || route == ChatConversationRoute) && chatScriptUnavailable) {
                                        Text(tr(Res.string.chat_script_unavailable), Modifier.padding(vertical = 8.dp),
                                            color = MiuixTheme.colorScheme.error, style = HanppieTheme.typography.bodySecondary)
                                    }
                                    when (route) {
                                        ChatRoute -> if (!useNavigationRail) {
                                            ChatSessionIndexPage(
                                                model = model,
                                                onOpenSession = { id ->
                                                    focus.clearFocus(); keyboard?.hide()
                                                    model.chat.openSession(id)
                                                    if (backStack.lastOrNull() != ChatConversationRoute) backStack.add(ChatConversationRoute)
                                                },
                                                onNewSession = {
                                                    focus.clearFocus(); keyboard?.hide()
                                                    model.chat.newSession()
                                                    if (backStack.lastOrNull() != ChatConversationRoute) backStack.add(ChatConversationRoute)
                                                },
                                                modifier = Modifier.weight(1f),
                                            )
                                        } else {
                                            ChatPage(model, Modifier.weight(1f),
                                                onOpenScript = { scriptId ->
                                                    if (document.value.busy) return@ChatPage
                                                    if (document.value.dirty) pendingChatScript = scriptId else openChatScript(scriptId)
                                                }, onSettings = ::openModelSettings, historyOpenState = chatHistoryOpen)
                                        }
                                        ChatConversationRoute -> ChatPage(model, Modifier.weight(1f),
                                            onOpenScript = { scriptId ->
                                                if (document.value.busy) return@ChatPage
                                                if (document.value.dirty) pendingChatScript = scriptId else openChatScript(scriptId)
                                            }, onSettings = ::openModelSettings, historyOpenState = chatHistoryOpen)
                                        SettingsRoute -> SettingsPage(model, Modifier.weight(1f), onAlbum = ::openAlbum, onWifi = ::openWifi,
                                            showRobotMaintenance = showRobotMaintenance, showModelSettings = showModelSettings,
                                            onAddressing = ::openAddressing, onCalibration = ::openCalibration, onFirmware = ::openFirmware, onArm = ::openArm, onExtensions = ::openExtensions, onGuide = ::openGuide, onDiagnostics = ::openDiagnostics,
                                            onCalibrateReticle = ::openReticleCalibration,
                                            connectionState = state, onConnectionDetails = { connectionDetails = true }, compactHeader = compactHeader)
                                        ReticleCalibrationRoute -> cn.elonzh.hanppie.ui.robot.display.ReticleCalibrationPage(model, Modifier.weight(1f), ::goBack)
                                        is UsageGuideRoute -> UsageGuidePage(route.topic, route.step, Modifier.weight(1f),
                                            onBack = ::goBack,
                                            onSelect = { topic ->
                                                if (topic == null) {
                                                    if (backStack.size > 1 && backStack[backStack.lastIndex - 1] == UsageGuideRoute()) {
                                                        backStack.removeLastOrNull()
                                                    } else {
                                                        backStack[backStack.lastIndex] = UsageGuideRoute()
                                                    }
                                                } else {
                                                    backStack.add(UsageGuideRoute(topic))
                                                }
                                            },
                                            onStep = { step -> backStack[backStack.lastIndex] = route.copy(step = step) },
                                            onOpen = { target -> when (target) {
                                                GuideDestination.CONNECTION -> backStack.add(ConnectionGuideRoute)
                                                GuideDestination.ROBOT -> navigate(0)
                                                GuideDestination.ALBUM -> openAlbum()
                                                GuideDestination.SCRIPTS -> navigate(1)
                                                GuideDestination.HEALTH -> openHealth()
                                                GuideDestination.ADDRESSING -> openAddressing()
                                                GuideDestination.CALIBRATION -> openCalibration()
                                                GuideDestination.FIRMWARE -> openFirmware()
                                                GuideDestination.ARM -> openArm()
                                            } })
                                        RobotExtensionRoute -> cn.elonzh.hanppie.ui.robot.extensions.RobotExtensionPage(model, Modifier.weight(1f), ::goBack, ::openAddressing)
                                        RobotArmRoute -> cn.elonzh.hanppie.ui.robot.arm.RobotArmPage(model, Modifier.weight(1f),
                                            ::goBack, ::openAddressing, ::openCalibration, armExitRequested, { armExitRequested = false }, {
                                                armExitRequested = false
                                                if (backStack.lastOrNull() == RobotArmRoute) backStack.removeLastOrNull()
                                            })
                                        RobotFirmwareRoute -> cn.elonzh.hanppie.ui.robot.maintenance.RobotFirmwarePage(model, Modifier.weight(1f),
                                            ::goBack, onImportRobotFirmware, firmwareExitRequested, { firmwareExitRequested = false }, {
                                                firmwareExitRequested = false
                                                if (backStack.lastOrNull() == RobotFirmwareRoute) backStack.removeLastOrNull()
                                            })
                                        RobotCalibrationRoute -> cn.elonzh.hanppie.ui.robot.maintenance.RobotCalibrationPage(model, Modifier.weight(1f),
                                            ::goBack, calibrationExitRequested, { calibrationExitRequested = false }, {
                                                calibrationExitRequested = false
                                                if (backStack.lastOrNull() == RobotCalibrationRoute) backStack.removeLastOrNull()
                                            })
                                        RobotAddressingRoute -> cn.elonzh.hanppie.ui.robot.maintenance.RobotAddressingPage(model, Modifier.weight(1f),
                                            ::goBack, addressingExitRequested, { addressingExitRequested = false }, {
                                                addressingExitRequested = false
                                                if (backStack.lastOrNull() == RobotAddressingRoute) backStack.removeLastOrNull()
                                            })
                                        RobotWifiRoute -> cn.elonzh.hanppie.ui.robot.network.RobotWifiPage(model, Modifier.weight(1f),
                                            ::goBack, onOpenWifiSettings)
                                        RobotAlbumRoute -> cn.elonzh.hanppie.ui.robot.album.RobotAlbumPage(model, Modifier.weight(1f),
                                            ::goBack, onRobotMediaOpen, onRobotMediaExport, showBack = backStack.size > 1)
                                        RobotRoute -> RobotExperience(
                                            model, state, compact, Modifier.weight(1f),
                                            { active -> cockpitActive = active; onCockpitChanged(active) },
                                            onPushToTalkStart, onPushToTalkStop, onAlbum = ::openAlbum, onHealth = ::openHealth)
                                        ScriptRoute -> ScriptPage(model, document, compact, onImport, onExport,
                                            currentOnHostError, onConnectionDetails = { connectionDetails = true },
                                            onImportAudio = onImportAudio,
                                            onBackToOrigin = if (backStack.size > 1 && backStack[backStack.lastIndex - 1] in listOf(ChatRoute, ChatConversationRoute))
                                                ::goBack else null)
                                        DebugRoute -> DebugPage(model, state, diagnosticTab, { diagnosticTab = it }, compact,
                                            Modifier.weight(1f), onRobotFileUpload, onRobotFileDownload, onRobotFileOpen)
                                        ConnectionGuideRoute -> ConnectionGuidePage(
                                            mode = null,
                                            compact = compact,
                                            modifier = Modifier.weight(1f),
                                            onBack = ::goBack,
                                            onSelectMode = { mode ->
                                                backStack.add(if (mode == ConnectionGuideMode.DIRECT) DirectConnectionGuideRoute else RouterConnectionGuideRoute)
                                            },
                                            onOpenWifiSettings = onOpenWifiSettings,
                                            onDiscover = { navigate(0); model.discover() },
                                            routerSsid = connectionPreferences.routerSsid,
                                            routerPassword = connectionPreferences.routerPassword,
                                            appId = connectionPreferences.appId,
                                            onPairRouter = model::pairRouter,
                                            onCancelPair = model::cancelConnection,
                                            busy = state.busy,
                                            pairError = state.error,
                                        )
                                        DirectConnectionGuideRoute, RouterConnectionGuideRoute -> ConnectionGuidePage(
                                            mode = if (route == DirectConnectionGuideRoute) ConnectionGuideMode.DIRECT else ConnectionGuideMode.ROUTER,
                                            compact = compact,
                                            modifier = Modifier.weight(1f),
                                            onBack = ::goBack,
                                            onSelectMode = {},
                                            onOpenWifiSettings = onOpenWifiSettings,
                                            onDiscover = { navigate(0); model.discover() },
                                            routerSsid = connectionPreferences.routerSsid,
                                            routerPassword = connectionPreferences.routerPassword,
                                            appId = connectionPreferences.appId,
                                            onPairRouter = model::pairRouter,
                                            onCancelPair = model::cancelConnection,
                                            busy = state.busy,
                                            pairError = state.error,
                                        )
                                    }
                                }
                                if (routeTab != 1 && !inCockpit) ScriptRunBanner(state, compact = shortWindow, onOpen = { navigate(1) }, onStop = model::stop)
                                if (showNavigation && !useNavigationRail && imeBottom == 0.dp) Box(
                                    Modifier.fillMaxWidth()
                                        .background(HanppieTheme.colors.navContainer)
                                        .windowInsetsPadding(WindowInsets.navigationBars.exclude(WindowInsets.ime).only(WindowInsetsSides.Bottom))
                                        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
                                ) {
                                    NavigationBar(
                                        Modifier.testTag("bottom-navigation"),
                                        mode = NavigationBarDisplayMode.IconAndText,
                                        color = HanppieTheme.colors.navContainer,
                                        defaultWindowInsetsPadding = false,
                                    ) {
                                        workbenchDestinations.forEach { destination ->
                                            val index = destination.route.topLevelIndex
                                            WorkbenchNavBarItem(
                                                selected = routeTab == index,
                                                label = tr(destination.navLabel),
                                                accessibleLabel = tr(destination.title),
                                                glyph = destination.glyph,
                                                tag = "navigate-$index",
                                                onClick = { navigate(index) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
            }
        },
    )
}

@Composable
private fun RowScope.WorkbenchNavBarItem(
    selected: Boolean,
    label: String,
    accessibleLabel: String,
    glyph: WorkbenchGlyph,
    tag: String,
    onClick: () -> Unit,
) {
    val semantic = HanppieTheme.colors
    val ink = if (selected) semantic.navActiveContent else semantic.navInactiveContent
    Column(
        modifier = Modifier.weight(1f)
            .height(60.dp)
            .testTag(tag)
            .selectable(selected = selected, onClick = onClick, role = Role.Tab)
            .semantics {
                contentDescription = accessibleLabel
                this.selected = selected
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.width(48.dp)
                .height(28.dp)
                .clip(HanppieTheme.shapes.navIndicator)
                .background(if (selected) semantic.navActiveIndicator else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(glyph.icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = ink)
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = HanppieTheme.typography.label,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun WorkbenchNavRailItem(
    selected: Boolean,
    label: String,
    accessibleLabel: String,
    glyph: WorkbenchGlyph,
    compact: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    val semantic = HanppieTheme.colors
    val ink = if (selected) semantic.navActiveContent else semantic.navInactiveContent
    Column(
        modifier = Modifier.fillMaxWidth()
            .height(if (compact) 50.dp else 58.dp)
            .padding(vertical = if (compact) 0.dp else 2.dp)
            .testTag(tag)
            .selectable(selected = selected, onClick = onClick, role = Role.Tab)
            .semantics {
                contentDescription = accessibleLabel
                this.selected = selected
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.width(if (compact) 44.dp else 48.dp)
                .height(if (compact) 26.dp else 30.dp)
                .clip(HanppieTheme.shapes.navIndicator)
                .background(if (selected) semantic.navActiveIndicator else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(glyph.icon, contentDescription = null, modifier = Modifier.size(if (compact) 19.dp else 21.dp), tint = ink)
        }
        Spacer(Modifier.height(if (compact) 2.dp else 3.dp))
        Text(
            text = label,
            style = if (compact) HanppieTheme.typography.labelCompact else HanppieTheme.typography.label,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ScriptRunBanner(state: ConsoleState, compact: Boolean = false, onOpen: () -> Unit, onStop: () -> Unit) {
    var now by remember { mutableStateOf(kotlin.time.Clock.System.now().toEpochMilliseconds()) }
    var dismissedKey by rememberSaveable { mutableStateOf<String?>(null) }
    val active = state.scriptRunPhase.active
    // A delivered stop command with no onboard confirmation stays visible until confirmed idle or dismissed.
    val unconfirmedStop = state.scriptRunPhase == ScriptRunPhase.STOP_UNCONFIRMED
    val recentTerminal = (state.scriptRunPhase == ScriptRunPhase.COMPLETED || state.scriptRunPhase == ScriptRunPhase.FAILED) &&
        state.scriptFinishedAtEpochMillis?.let { now - it < 8_000 } == true
    val bannerKey = "${state.scriptRunId}:${state.scriptRunPhase}:${state.scriptFinishedAtEpochMillis}"
    LaunchedEffect(active, state.scriptFinishedAtEpochMillis) {
        while (active || state.scriptFinishedAtEpochMillis?.let { now - it < 8_000 } == true) {
            delay(1_000)
            now = kotlin.time.Clock.System.now().toEpochMilliseconds()
        }
    }
    if (!active && !recentTerminal && !unconfirmedStop) return
    if (!state.canStop && dismissedKey == bannerKey) return
    val elapsed = state.scriptStartedAtEpochMillis?.let { ((now - it).coerceAtLeast(0) / 1_000) }
    val elapsedText = elapsed?.let { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" }
    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = if (compact) 4.dp else 6.dp),
        colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainerHigh),
        insideMargin = PaddingValues(0.dp)) {
        Column {
            if (state.scriptRunPhase.progressing) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
            Row(Modifier.fillMaxWidth().padding(end = if (compact) 4.dp else 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f)
                        .testTag("script-run-banner")
                        .clickable(role = Role.Button, onClick = onOpen)
                        .padding(
                            start = if (compact) 12.dp else 14.dp,
                            end = 8.dp,
                            top = if (compact) 6.dp else 10.dp,
                            bottom = if (compact) 6.dp else 10.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(8.dp).background(scriptRunColor(state.scriptRunPhase), RoundedCornerShape(50)))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(state.scriptTitle ?: tr(Res.string.script), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        val lastMessage = state.scriptMessages.lastOrNull()?.takeIf { it != state.scriptStatus }
                        val summaryParts = if (compact) {
                            listOfNotNull(state.scriptStatus, elapsedText, lastMessage)
                        } else listOfNotNull(state.scriptStatus, elapsedText)
                        Text(summaryParts.joinToString(" · "), fontSize = 11.sp,
                            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        if (!compact) lastMessage?.let {
                            Text(it, fontSize = 11.sp, maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        }
                    }
                }
                if (state.canStop) {
                    WorkbenchIconButton(
                        label = tr(Res.string.stop_script),
                        glyph = WorkbenchGlyph.STOP,
                        onClick = onStop,
                        danger = true,
                        tag = "script-banner-stop",
                    )
                } else {
                    WorkbenchIconButton(
                        label = tr(Res.string.close),
                        glyph = WorkbenchGlyph.CLOSE,
                        onClick = { dismissedKey = bannerKey },
                        quiet = true,
                        tag = "script-banner-dismiss",
                    )
                }
            }
        }
    }
}
