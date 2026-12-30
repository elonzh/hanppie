package cn.elonzh.hanppie.ui.chat

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.agent.runtime.AgentSession
import cn.elonzh.hanppie.agent.tools.DeleteLabScriptTool
import cn.elonzh.hanppie.agent.tools.ExecuteLabPythonTool
import cn.elonzh.hanppie.ui.app.ConsoleController
import cn.elonzh.hanppie.ui.design.DesktopListScrollbar
import cn.elonzh.hanppie.ui.design.HanppieBrandAssets
import cn.elonzh.hanppie.ui.design.WorkbenchDialog
import cn.elonzh.hanppie.ui.design.WorkbenchGlyph
import cn.elonzh.hanppie.ui.design.WorkbenchIcon
import cn.elonzh.hanppie.ui.design.WorkbenchIconButton
import cn.elonzh.hanppie.ui.i18n.DateTimeStyle
import cn.elonzh.hanppie.ui.i18n.formatLocalDateTime
import cn.elonzh.hanppie.ui.i18n.tr
import kotlinx.serialization.json.*
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowListPopup

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun ChatPage(
    model: ConsoleController,
    modifier: Modifier = Modifier,
    onOpenScript: (String) -> Unit = {},
    onSettings: () -> Unit = {},
    historyOpenState: MutableState<Boolean>? = null,
) {
    val state by model.chat.state.collectAsState()
    val config by model.modelSettings.collectAsState()
    val needsApiKey = model.chat.usesProvider && config.apiKey.isBlank()
    val composerState = remember(state.sessionId) { TextFieldState(state.draft) }
    LaunchedEffect(state.sessionId, state.draft) {
        // Collection can lag a local edit; never replace it with an older collected draft.
        val draft = model.chat.state.value.draft
        if (composerState.text.toString() != draft) {
            composerState.setTextAndPlaceCursorAtEnd(draft)
        }
    }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val composerFocus = remember { FocusRequester() }
    val surfaceFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { surfaceFocus.requestFocus() }
    val internalHistoryOpen = rememberSaveable { mutableStateOf(false) }
    val historyState = historyOpenState ?: internalHistoryOpen
    var sidebarVisible by rememberSaveable { mutableStateOf(true) }
    var historyOpen by historyState
    var renameTarget by remember { mutableStateOf<AgentSession?>(null) }
    var renameTitle by rememberSaveable { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<AgentSession?>(null) }
    var apiKeyRequiredPrompt by remember { mutableStateOf(false) }
    fun sendDraft(): Boolean {
        val current = model.chat.state.value
        val message = current.draft
        if (current.canSend && message.isNotBlank() && message.length <= MAX_CHAT_INPUT_LENGTH) {
            if (needsApiKey) {
                focus.clearFocus()
                keyboard?.hide()
                apiKeyRequiredPrompt = true
                return true
            } else {
                return model.chat.send(message, config, current.sessionId, current.draftGeneration)
            }
        }
        return false
    }
    fun primaryAction(): Boolean {
        if (model.chat.state.value.viewingActiveRun) {
            model.chat.cancel()
            return true
        }
        return sendDraft()
    }
    val list = key(state.sessionId) { rememberLazyListState() }
    val scrollbarInteraction = remember { MutableInteractionSource() }
    val draggingScrollbar by scrollbarInteraction.collectIsDraggedAsState()
    var followLatest by rememberSaveable(state.sessionId) { mutableStateOf(true) }
    var forceLatest by rememberSaveable(state.sessionId) { mutableStateOf(true) }
    var previousUserMessageRevision by rememberSaveable(state.sessionId) {
        mutableLongStateOf(state.userMessageRevision)
    }
    val userScroll = remember(list) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) {
                    followLatest = false
                    forceLatest = false
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && consumed.y < 0f && !list.canScrollForward) {
                    followLatest = true
                }
                return Offset.Zero
            }
        }
    }
    var wasDraggingScrollbar by remember { mutableStateOf(false) }
    LaunchedEffect(draggingScrollbar) {
        if (draggingScrollbar) {
            followLatest = false
            forceLatest = false
        } else if (wasDraggingScrollbar) {
            followLatest = !list.canScrollForward
        }
        wasDraggingScrollbar = draggingScrollbar
    }
    LaunchedEffect(state.sessionId, state.userMessageRevision) {
        if (state.userMessageRevision > previousUserMessageRevision) {
            followLatest = true
            forceLatest = true
        }
        previousUserMessageRevision = state.userMessageRevision
    }
    // A prepended page can displace the loading button, which itself is not a reading anchor.
    var olderAnchor by remember(list) { mutableStateOf<Pair<String, Int>?>(null) }
    LaunchedEffect(list, state.windowSize) {
        val anchor = olderAnchor ?: return@LaunchedEffect
        val row = state.lines.indexOfFirst { it.id == anchor.first }
        if (row >= 0) list.scrollToItem(row + if (state.hasOlderMessages) 1 else 0, -anchor.second)
        olderAnchor = null
    }
    val streamKey = state.sessionId to state.streamSequence
    val messageId = state.streamMessageId ?: streamKey.toString()
    val reasoningId = "$messageId/reasoning"
    val answerId = "$messageId/text"
    val liveReasoning = state.viewingActiveRun && state.streamingReasoning.isNotBlank() && state.lines.none { it.id == reasoningId }
    val liveAnswer = state.viewingActiveRun && state.streaming.isNotBlank() && state.lines.none { it.id == answerId }
    val transcript = if (liveReasoning || liveAnswer) buildList {
        addAll(state.lines)
        if (liveReasoning) add(ChatLine(ChatRole.REASONING, state.streamingReasoning, id = reasoningId, runId = state.activeRunId))
        if (liveAnswer) add(ChatLine(ChatRole.ASSISTANT, state.streaming, id = answerId, runId = state.activeRunId))
    } else state.lines
    var observedContent by remember(list) { mutableStateOf(false) }
    // Only new conversation content can request following. Layout changes (including tool
    // expansion and lazy item measurement) must never move the reader to the bottom.
    LaunchedEffect(list, state.lines, state.streaming, liveReasoning, state.viewingActiveRun, state.approval, state.continuationRunId, forceLatest) {
        val returningToSavedPosition = !observedContent && !forceLatest
        observedContent = true
        if (!returningToSavedPosition && (followLatest || forceLatest) && !draggingScrollbar) {
            var stableFrames = 0
            var previousLayout = list.layoutInfo
            // Markdown can gain height on the next layout after its lazy item is composed.
            // Finish this content update only after the bottom has settled, then stop observing
            // geometry so later expansion or recycling cannot restart following.
            while (stableFrames < 2) {
                withFrameNanos { }
                if ((!followLatest && !forceLatest) || draggingScrollbar || list.isScrollInProgress) break
                val layout = list.layoutInfo
                if (layout === previousLayout && !list.canScrollForward) stableFrames++ else stableFrames = 0
                previousLayout = layout
                if (list.canScrollForward) list.scrollToItem((layout.totalItemsCount - 1).coerceAtLeast(0))
            }
            forceLatest = false
        }
    }

    WorkbenchDialog(
        show = apiKeyRequiredPrompt,
        onDismissRequest = { apiKeyRequiredPrompt = false },
        title = tr(Res.string.chat_api_key_required_title),
        summary = tr(Res.string.chat_api_key_required_summary),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ apiKeyRequiredPrompt = false }, Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text(tr(Res.string.cancel))
            }
            Button(
                onClick = {
                    apiKeyRequiredPrompt = false
                    onSettings()
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("chat-configure-model"),
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                Text(tr(Res.string.chat_open_model_settings))
            }
        }
    }
    renameTarget?.let { conversation ->
        WorkbenchDialog(show = true, onDismissRequest = { renameTarget = null }, title = tr(Res.string.rename_conversation)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TextField(renameTitle, { renameTitle = it.take(80) }, label = tr(Res.string.conversation_title), singleLine = true)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ renameTarget = null }, Modifier.weight(1f).heightIn(min = 48.dp)) { Text(tr(Res.string.cancel)) }
                    Button({ model.chat.renameSession(conversation.id, renameTitle); renameTarget = null },
                        Modifier.weight(1f).heightIn(min = 48.dp), enabled = renameTitle.isNotBlank(),
                        colors = ButtonDefaults.buttonColorsPrimary()) { Text(tr(Res.string.save)) }
                }
            }
        }
    }
    deleteTarget?.let { conversation ->
        WorkbenchDialog(
            show = true,
            onDismissRequest = { deleteTarget = null },
            title = tr(Res.string.delete_conversation),
            summary = tr(Res.string.delete_conversation_warning, conversation.title),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ deleteTarget = null }, Modifier.weight(1f).heightIn(min = 48.dp)) { Text(tr(Res.string.cancel)) }
                Button(
                    onClick = { model.chat.deleteSession(conversation.id); deleteTarget = null },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("chat-delete-confirm"),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) { Text(tr(Res.string.delete)) }
            }
        }
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val expanded = maxWidth >= 840.dp
        LaunchedEffect(expanded) { if (expanded) historyOpen = false }
        val shortWindow = maxHeight < 220.dp
        val localHistoryControl = historyOpenState == null
        val inlineHistoryButton = localHistoryControl && !expanded && maxHeight < cn.elonzh.hanppie.ui.design.HanppieDesignTokens.CompactHeightBreakpoint
        val compactHistoryListHeightLimit = (maxHeight - 220.dp).coerceIn(120.dp, 420.dp)
        val switchConversation: (String) -> Unit = { id ->
            model.chat.openSession(id)
        }
        val startNewConversation: () -> Unit = {
            model.chat.newSession()
        }
        if (historyOpen && !expanded) {
            WorkbenchDialog(show = true, onDismissRequest = { historyOpen = false }, title = tr(Res.string.conversations)) {
                ConversationList(state.sessions, state.sessionId,
                    activeRunSessionId = state.activeRunSessionId,
                    onOpen = { switchConversation(it); historyOpen = false },
                    onNew = { startNewConversation(); historyOpen = false },
                    onRename = { item -> renameTitle = item.title; renameTarget = item },
                    onDelete = { item -> deleteTarget = item },
                    enabled = state.canBrowseSessions,
                    listHeightLimit = compactHistoryListHeightLimit,
                    fillAvailableHeight = false,
                    modifier = Modifier.fillMaxWidth())
            }
        }
        Row(Modifier.fillMaxSize().testTag("chat-surface").focusRequester(surfaceFocus).onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            if (event.key == Key.Escape && state.viewingActiveRun) {
                model.chat.cancel()
                return@onPreviewKeyEvent true
            }
            if (!event.isCtrlPressed && !event.isMetaPressed) return@onPreviewKeyEvent false
            when (event.key) {
                Key.N -> { if (state.canBrowseSessions) startNewConversation(); true }
                Key.B -> {
                    if (expanded) sidebarVisible = !sidebarVisible else historyOpen = !historyOpen
                    true
                }
                Key.L -> { composerFocus.requestFocus(); true }
                Key.Comma -> { onSettings(); true }
                else -> false
            }
        }.focusable(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        if (expanded && sidebarVisible) ConversationList(state.sessions, state.sessionId,
            activeRunSessionId = state.activeRunSessionId,
            onOpen = switchConversation,
            onNew = startNewConversation,
            onRename = { item -> renameTitle = item.title; renameTarget = item },
            onDelete = { item -> deleteTarget = item },
            enabled = state.canBrowseSessions,
            fillAvailableHeight = true,
            modifier = Modifier.width(280.dp).fillMaxHeight())
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(if (inlineHistoryButton) 6.dp else 10.dp)) {
        if ((localHistoryControl && !expanded && !inlineHistoryButton) || (expanded && !sidebarVisible)) Row(Modifier.fillMaxWidth()) {
            ComposerIcon(tr(Res.string.conversations), WorkbenchGlyph.CHAT,
                enabled = state.canBrowseSessions) { if (expanded) sidebarVisible = true else historyOpen = true }
        }
        val backgroundRunId = state.activeRunSessionId?.takeIf { state.running && !state.viewingActiveRun }
        if (backgroundRunId != null) {
            Row(
                Modifier.fillMaxWidth()
                    .background(MiuixTheme.colorScheme.surfaceContainer, RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .testTag("chat-active-run-banner"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    tr(if (state.approval != null) Res.string.chat_active_approval_elsewhere else Res.string.chat_active_run_elsewhere),
                    Modifier.weight(1f),
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Button(
                    onClick = { model.chat.openSession(backgroundRunId) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("chat-active-run-jump"),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text(tr(Res.string.chat_return_to_active_run))
                }
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val emptyStateHeight = maxHeight
            val compactEmptyState = emptyStateHeight < 280.dp
            LazyColumn(Modifier.fillMaxSize().nestedScroll(userScroll).padding(end = 12.dp).testTag("chat-messages"), state = list,
                verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
                if (state.hasOlderMessages) item(key = "chat-load-older") {
                    Button(onClick = {
                        followLatest = false
                        forceLatest = false
                        val visible = list.layoutInfo.visibleItemsInfo.firstOrNull { item -> state.lines.any { it.id == item.key } }
                        olderAnchor = visible?.let { it.key.toString() to it.offset }
                        if (!model.chat.loadOlderMessages()) olderAnchor = null
                    }, modifier = Modifier.heightIn(min = 48.dp).testTag("chat-load-older"),
                        enabled = state.canBrowseSessions) { Text(tr(Res.string.chat_load_earlier)) }
                }
                if (state.lines.isEmpty() && !state.viewingActiveRun && emptyStateHeight >= 96.dp) item {
                    Column(Modifier.fillMaxWidth().padding(
                        top = if (compactEmptyState) 8.dp else 48.dp,
                        bottom = if (compactEmptyState) 8.dp else 32.dp,
                    ), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(if (compactEmptyState) 8.dp else 20.dp)) {
                        if (emptyStateHeight >= 160.dp) {
                            androidx.compose.foundation.Image(org.jetbrains.compose.resources.painterResource(HanppieBrandAssets.avatar),
                                null, Modifier.size(if (compactEmptyState) 64.dp else 112.dp))
                        }
                        Text(tr(Res.string.what_would_you_like_to_do),
                            fontSize = if (compactEmptyState) 20.sp else 24.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                items(transcript, key = { it.id }) { line ->
                    val isLive = (line.id == reasoningId && liveReasoning) || (line.id == answerId && liveAnswer)
                    ChatMessage(line, onOpenScript, streamKey.takeIf { isLive })
                }
                if (state.viewingActiveRun && state.streaming.isBlank() && (state.streamingReasoning.isBlank() || state.approval != null)) item {
                    Text(tr(if (state.approval != null) Res.string.awaiting_approval else Res.string.agent_is_thinking),
                        Modifier.padding(12.dp), color = MiuixTheme.colorScheme.onTertiaryContainer)
                }
                if (state.viewingActiveRun) state.approval?.let { approval -> item {
                    Column(Modifier.fillMaxWidth().background(MiuixTheme.colorScheme.surfaceContainer, RoundedCornerShape(18.dp)).padding(16.dp)) {
                        val approvalTitle = when (approval.toolCall.tool) {
                            ExecuteLabPythonTool.NAME -> Res.string.run_this_script
                            DeleteLabScriptTool.NAME -> Res.string.delete_this_script
                            else -> Res.string.approve_tool_operation
                        }
                        val approvalAction = when (approval.toolCall.tool) {
                            ExecuteLabPythonTool.NAME -> Res.string.approve_and_run
                            DeleteLabScriptTool.NAME -> Res.string.approve_and_delete
                            else -> Res.string.approve
                        }
                        Text(tr(approvalTitle), fontWeight = FontWeight.SemiBold)
                        when (approval.toolCall.tool) {
                            ExecuteLabPythonTool.NAME -> ReadOnlyPythonSource(
                                approval.preview,
                                Modifier.fillMaxWidth().padding(vertical = 12.dp), info = approval.scriptInfo,
                            )
                            else -> SelectionContainer {
                                Text(
                                    approval.preview,
                                    Modifier.padding(vertical = 12.dp),
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                        FlowRow(
                            Modifier.fillMaxWidth().testTag("chat-approval-actions"),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button({ model.chat.approve(approval.id, false) }, Modifier.testTag("chat-approval-reject")) { Text(tr(Res.string.reject)) }
                            Button({ model.chat.approve(approval.id, true) }, Modifier.testTag("chat-approval-confirm"), colors = ButtonDefaults.buttonColorsPrimary()) {
                                Text(tr(approvalAction))
                            }
                        }
                    }
                } }
                state.continuationRunId?.takeIf { state.ready }?.let { runId -> item(key = "chat-continue") {
                    Button(onClick = {
                        if (needsApiKey) onSettings() else model.chat.continueReply(config, runId)
                    }, modifier = Modifier.heightIn(min = 48.dp).testTag("chat-continue")) {
                        Text(tr(if (needsApiKey) Res.string.chat_configure_to_continue else Res.string.chat_continue_reply))
                    }
                } }
                item(key = "chat-bottom-anchor") {
                    Spacer(Modifier.height(1.dp).testTag("chat-bottom-anchor"))
                }
            }
            DesktopListScrollbar(list, Modifier.align(Alignment.CenterEnd).fillMaxHeight().testTag("chat-scrollbar"), scrollbarInteraction)
        }
        state.error?.let { error ->
            val source = state.errorSessionId?.takeIf { it != state.sessionId }
            val sourceTitle = state.sessions.firstOrNull { it.id == source }?.title
            val message = if (source == null) error.resolve() else
                tr(Res.string.chat_error_in_conversation, sourceTitle ?: tr(Res.string.conversations), error.resolve())
            Row(Modifier.fillMaxWidth().testTag("chat-feedback"), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectionContainer(Modifier.weight(1f)) {
                    Text(message, Modifier.heightIn(max = 80.dp).verticalScroll(rememberScrollState())
                        .testTag("chat-error"), color = MiuixTheme.colorScheme.error, fontSize = 12.sp)
                }
                if (source != null) ComposerIcon(tr(Res.string.chat_open_error_conversation), WorkbenchGlyph.CHAT,
                    enabled = state.canBrowseSessions, modifier = Modifier.testTag("chat-error-jump")) {
                    model.chat.openSession(source)
                }
                Button(model.chat::dismissError, Modifier.heightIn(min = 48.dp).testTag("chat-error-close")) {
                    Text(tr(Res.string.close))
                }
            }
        }
        val composerText = composerState.text.toString()
        val overLimit = composerText.length > MAX_CHAT_INPUT_LENGTH
        if (overLimit) Text(tr(Res.string.message_too_long), Modifier.testTag("chat-input-limit"),
            color = MiuixTheme.colorScheme.error, fontSize = 12.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            if (inlineHistoryButton) ComposerIcon(tr(Res.string.conversations), WorkbenchGlyph.CHAT,
                enabled = state.canBrowseSessions) { focus.clearFocus(); keyboard?.hide(); historyOpen = true }
            ChatComposer(
                state = composerState,
                onTextChanged = model.chat::updateDraft,
                placeholder = tr(if (model.chat.usesProvider) Res.string.message else Res.string.virtual_ask),
                maxLines = if (shortWindow) 1 else 4,
                overLimit = overLimit,
                focusRequester = composerFocus,
                actionLabel = if (state.viewingActiveRun) tr(Res.string.cancel) else tr(Res.string.send),
                actionGlyph = if (state.viewingActiveRun) WorkbenchGlyph.STOP else WorkbenchGlyph.SEND,
                actionEnabled = state.viewingActiveRun || (state.canSend && composerText.isNotBlank() && !overLimit),
                onEnterSubmit = {
                    if (model.chat.state.value.viewingActiveRun || overLimit) true else sendDraft()
                },
                onPrimaryAction = { primaryAction() },
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(4.dp))
        }
        }
    }
}

/** Narrow portrait entry page showing conversations above the bottom navigation bar; selecting one enters full-screen chat. */
@Composable
internal fun ChatSessionIndexPage(
    model: ConsoleController,
    onOpenSession: (String) -> Unit,
    onNewSession: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by model.chat.state.collectAsState()
    var renameTarget by remember { mutableStateOf<AgentSession?>(null) }
    var renameTitle by rememberSaveable { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<AgentSession?>(null) }

    renameTarget?.let { conversation ->
        WorkbenchDialog(show = true, onDismissRequest = { renameTarget = null }, title = tr(Res.string.rename_conversation)) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TextField(renameTitle, { renameTitle = it.take(80) }, label = tr(Res.string.conversation_title), singleLine = true)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ renameTarget = null }, Modifier.weight(1f).heightIn(min = 48.dp)) { Text(tr(Res.string.cancel)) }
                    Button({ model.chat.renameSession(conversation.id, renameTitle); renameTarget = null },
                        Modifier.weight(1f).heightIn(min = 48.dp), enabled = renameTitle.isNotBlank(),
                        colors = ButtonDefaults.buttonColorsPrimary()) { Text(tr(Res.string.save)) }
                }
            }
        }
    }
    deleteTarget?.let { conversation ->
        WorkbenchDialog(
            show = true,
            onDismissRequest = { deleteTarget = null },
            title = tr(Res.string.delete_conversation),
            summary = tr(Res.string.delete_conversation_warning, conversation.title),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ deleteTarget = null }, Modifier.weight(1f).heightIn(min = 48.dp)) { Text(tr(Res.string.cancel)) }
                Button(
                    onClick = { model.chat.deleteSession(conversation.id); deleteTarget = null },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("chat-delete-confirm"),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) { Text(tr(Res.string.delete)) }
            }
        }
    }

    val colors = MiuixTheme.colorScheme
    Column(modifier.fillMaxSize().testTag("chat-session-index")) {
        if (state.sessions.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                androidx.compose.foundation.Image(
                    org.jetbrains.compose.resources.painterResource(HanppieBrandAssets.avatar),
                    null,
                    Modifier.size(88.dp),
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    tr(Res.string.what_would_you_like_to_do),
                    style = cn.elonzh.hanppie.ui.design.HanppieTheme.typography.subPageTitleCompact,
                    color = colors.onSurface,
                )
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = onNewSession,
                    enabled = state.canBrowseSessions,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("chat-index-start"),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text(tr(Res.string.new_chat))
                }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().testTag("conversation-list"),
                contentPadding = PaddingValues(top = 4.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.sessions, key = { it.id }) { item ->
                    val isActiveRun = item.id == state.activeRunSessionId && state.running
                    val isCurrent = item.id == state.sessionId
                    Card(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)),
                        colors = CardDefaults.defaultColors(color = colors.surfaceContainer),
                    ) {
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable(enabled = state.canBrowseSessions, role = Role.Button) {
                                    onOpenSession(item.id)
                                }
                                .semantics { this.selected = isCurrent }
                                .heightIn(min = 60.dp)
                                .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    item.title,
                                    style = cn.elonzh.hanppie.ui.design.HanppieTheme.typography.cardTitle,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val createdText = formatLocalDateTime(item.createdAtEpochMillis, DateTimeStyle.SHORT)
                                Text(
                                    if (isActiveRun) {
                                        "$createdText · ${tr(if (state.approval != null) Res.string.awaiting_approval else Res.string.agent_is_thinking)}"
                                    } else createdText,
                                    style = cn.elonzh.hanppie.ui.design.HanppieTheme.typography.caption,
                                    color = if (isActiveRun) colors.primary else colors.onSurfaceVariantSummary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            ConversationActions(
                                onRename = { renameTitle = item.title; renameTarget = item },
                                onDelete = { deleteTarget = item },
                                enabled = state.canBrowseSessions,
                                canDelete = item.id != state.activeRunSessionId,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatComposer(
    state: TextFieldState,
    onTextChanged: (String) -> Unit,
    placeholder: String,
    maxLines: Int,
    overLimit: Boolean,
    focusRequester: FocusRequester,
    actionLabel: String,
    actionGlyph: WorkbenchGlyph,
    actionEnabled: Boolean,
    onEnterSubmit: () -> Boolean,
    onPrimaryAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val currentOnTextChanged by rememberUpdatedState(onTextChanged)
    var focused by remember { mutableStateOf(false) }
    val borderColor = when {
        overLimit -> colors.error
        focused -> colors.primary.copy(alpha = 0.65f)
        else -> colors.outline.copy(alpha = 0.30f)
    }
    val shape = RoundedCornerShape(26.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(colors.surfaceContainer)
            .border(1.dp, borderColor, shape)
            .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val textStyle = cn.elonzh.hanppie.ui.design.HanppieTheme.typography.body.copy(
            fontSize = 15.sp,
            lineHeight = 22.sp,
            color = colors.onSurface,
        )
        BasicTextField(
            state = state,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .focusRequester(focusRequester)
                .onFocusChanged { focused = it.isFocused }
                .testTag("chat-input")
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.Enter &&
                        !event.isShiftPressed && state.composition == null
                    ) {
                        onEnterSubmit()
                    } else false
                },
            textStyle = textStyle,
            lineLimits = if (maxLines <= 1) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(1, maxLines),
            inputTransformation = InputTransformation {
                currentOnTextChanged(asCharSequence().toString())
            },
            cursorBrush = SolidColor(colors.primary),
            decorator = { innerTextField ->
                Box(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (state.text.isEmpty()) {
                        Text(
                            placeholder,
                            style = textStyle,
                            color = colors.onSurfaceVariantSummary.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    innerTextField()
                }
            },
        )
        val buttonBg = if (actionEnabled) colors.primary else colors.surfaceContainerHighest
        val buttonInk = if (actionEnabled) colors.onPrimary else colors.onSurfaceVariantSummary.copy(alpha = 0.45f)
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .then(if (actionEnabled) Modifier.clickable(role = Role.Button, onClick = onPrimaryAction) else Modifier)
                .semantics {
                    contentDescription = actionLabel
                    role = Role.Button
                    if (!actionEnabled) disabled()
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(buttonBg),
                contentAlignment = Alignment.Center,
            ) {
                WorkbenchIcon(actionGlyph, buttonInk, Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun ConversationList(
    sessions: List<AgentSession>,
    selectedId: String?,
    activeRunSessionId: String?,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    onRename: (AgentSession) -> Unit,
    onDelete: (AgentSession) -> Unit,
    enabled: Boolean,
    fillAvailableHeight: Boolean,
    listHeightLimit: Dp? = null,
    modifier: Modifier = Modifier,
) {
    Column(modifier.testTag("conversation-list")
        .background(MiuixTheme.colorScheme.surfaceContainer, RoundedCornerShape(18.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr(Res.string.conversations), Modifier.weight(1f).padding(start = 8.dp),
                fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            WorkbenchIconButton(
                label = tr(Res.string.new_chat),
                glyph = WorkbenchGlyph.ADD,
                onClick = onNew,
                enabled = enabled,
                primary = true,
                tag = "new-conversation",
            )
        }
        val listModifier = if (fillAvailableHeight) {
            Modifier.fillMaxWidth().weight(1f)
        } else {
            Modifier.fillMaxWidth().heightIn(max = requireNotNull(listHeightLimit))
        }
        LazyColumn(listModifier,
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(sessions, key = { it.id }) { item ->
                ConversationRow(item, selected = item.id == selectedId,
                    canDelete = item.id != activeRunSessionId,
                    onClick = { if (enabled) onOpen(item.id) },
                    onRename = { onRename(item) }, onDelete = { onDelete(item) }, enabled = enabled)
            }
        }
    }
}

@Composable
private fun ConversationRow(
    item: AgentSession,
    selected: Boolean,
    canDelete: Boolean,
    onClick: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    enabled: Boolean,
) {
    Row(Modifier.fillMaxWidth().background(
        if (selected) MiuixTheme.colorScheme.primary.copy(alpha = .14f) else Color.Transparent,
        RoundedCornerShape(14.dp)).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { this.selected = selected }
        .padding(start = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.title, maxLines = 1,
                overflow = TextOverflow.Ellipsis, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(
                formatLocalDateTime(item.createdAtEpochMillis, DateTimeStyle.SHORT),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = cn.elonzh.hanppie.ui.design.HanppieTheme.typography.caption,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        ConversationActions(onRename, onDelete, enabled, canDelete)
    }
}

@Composable
private fun ConversationActions(onRename: () -> Unit, onDelete: () -> Unit, enabled: Boolean, canDelete: Boolean) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, enabled = enabled, cornerRadius = 14.dp,
            modifier = Modifier.size(48.dp).semantics {
                contentDescription = tr(Res.string.conversation_actions)
                role = Role.Button
                if (!enabled) disabled()
            }, backgroundColor = Color.Transparent) {
            WorkbenchIcon(WorkbenchGlyph.MORE, MiuixTheme.colorScheme.onSurfaceVariantSummary, Modifier.size(20.dp))
        }
        WindowListPopup(expanded, onDismissRequest = { expanded = false }) {
            ListPopupColumn {
                val count = if (canDelete) 2 else 1
                DropdownImpl(DropdownItem(tr(Res.string.rename)), count, false, 0,
                    onSelectedIndexChange = { expanded = false; onRename() })
                if (canDelete) {
                    DropdownImpl(DropdownItem(tr(Res.string.delete)), count, false, 1,
                        onSelectedIndexChange = { expanded = false; onDelete() })
                }
            }
        }
    }
}

@Composable
private fun ChatMessage(line: ChatLine, onOpenScript: (String) -> Unit, liveStreamKey: Any?) {
    when (line.role) {
        ChatRole.USER -> Row(Modifier.fillMaxWidth().padding(start = 48.dp),
            horizontalArrangement = Arrangement.End) {
            Box(Modifier.widthIn(max = 600.dp).wrapContentWidth(Alignment.End).testTag("user-message")
                .background(MiuixTheme.colorScheme.secondaryContainer, RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp)) {
                ChatMarkdown(line.text)
            }
        }
        ChatRole.REASONING -> ChatReasoning(line.text, line.id, streaming = liveStreamKey != null)
        ChatRole.ASSISTANT -> ChatMarkdown(line.text, Modifier.fillMaxWidth().padding(horizontal = 4.dp), liveStreamKey)
        ChatRole.SCRIPT -> ReadOnlyPythonSource(
            line.text,
            Modifier.fillMaxWidth().padding(horizontal = 4.dp), info = line.scriptInfo,
        )
        ChatRole.TOOL -> ToolMessage(line, onOpenScript)
        ChatRole.SYSTEM -> SelectionContainer {
            Text(line.uiText?.resolve() ?: line.text, Modifier.fillMaxWidth().padding(horizontal = 4.dp), fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

@Composable
private fun ComposerIcon(label: String, icon: WorkbenchGlyph, enabled: Boolean, modifier: Modifier = Modifier,
                         primary: Boolean = false, onClick: () -> Unit) {
    val background = if (primary) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.surfaceContainerHigh
    val ink = if (primary) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurfaceVariantSummary
    IconButton(onClick = onClick, enabled = enabled, cornerRadius = 14.dp,
        modifier = modifier.size(48.dp).semantics { contentDescription = label; role = Role.Button; if (!enabled) disabled() },
        backgroundColor = background.copy(alpha = if (enabled) 1f else .35f)) {
        WorkbenchIcon(icon, ink)
    }
}
