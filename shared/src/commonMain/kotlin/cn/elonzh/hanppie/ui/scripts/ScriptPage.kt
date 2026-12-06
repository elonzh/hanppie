package cn.elonzh.hanppie.ui.scripts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.elonzh.hanppie.resources.Res
import cn.elonzh.hanppie.resources.back
import cn.elonzh.hanppie.resources.back_to_chat
import cn.elonzh.hanppie.resources.back_to_script_library
import cn.elonzh.hanppie.resources.cancel
import cn.elonzh.hanppie.resources.close
import cn.elonzh.hanppie.resources.delete
import cn.elonzh.hanppie.resources.delete_script
import cn.elonzh.hanppie.resources.delete_script_question
import cn.elonzh.hanppie.resources.delete_script_summary
import cn.elonzh.hanppie.resources.discard_changes
import cn.elonzh.hanppie.resources.export_py
import cn.elonzh.hanppie.resources.host_file_failed
import cn.elonzh.hanppie.resources.import_py
import cn.elonzh.hanppie.resources.more_actions
import cn.elonzh.hanppie.resources.my_scripts
import cn.elonzh.hanppie.resources.new_program
import cn.elonzh.hanppie.resources.new_script
import cn.elonzh.hanppie.resources.no_saved_scripts
import cn.elonzh.hanppie.resources.preset_scripts
import cn.elonzh.hanppie.resources.program_panel
import cn.elonzh.hanppie.resources.rename_script
import cn.elonzh.hanppie.resources.replace_unsaved_script
import cn.elonzh.hanppie.resources.run_script
import cn.elonzh.hanppie.resources.save
import cn.elonzh.hanppie.resources.save_to_library
import cn.elonzh.hanppie.resources.save_to_script_library
import cn.elonzh.hanppie.resources.script
import cn.elonzh.hanppie.resources.script_audio_delete_question
import cn.elonzh.hanppie.resources.script_audio_delete_summary
import cn.elonzh.hanppie.resources.script_audio_manage
import cn.elonzh.hanppie.resources.script_audio_rename
import cn.elonzh.hanppie.resources.script_code_collapse
import cn.elonzh.hanppie.resources.script_code_expand
import cn.elonzh.hanppie.resources.script_code_lines_value
import cn.elonzh.hanppie.resources.script_library_reload
import cn.elonzh.hanppie.resources.script_monitor
import cn.elonzh.hanppie.resources.script_name
import cn.elonzh.hanppie.resources.script_name_unavailable
import cn.elonzh.hanppie.resources.stop_script
import cn.elonzh.hanppie.resources.unsaved
import cn.elonzh.hanppie.resources.your_changes_have_not_been_saved
import cn.elonzh.hanppie.robot.lab.LabAudioClip
import cn.elonzh.hanppie.robot.lab.ScriptRunPhase
import cn.elonzh.hanppie.ui.app.ConsoleController
import cn.elonzh.hanppie.ui.app.ConsoleState
import cn.elonzh.hanppie.ui.app.PlatformBackHandler
import cn.elonzh.hanppie.ui.design.HanppieDesignTokens
import cn.elonzh.hanppie.ui.design.HanppieTheme
import cn.elonzh.hanppie.ui.design.WorkbenchActionRow
import cn.elonzh.hanppie.ui.design.WorkbenchDialog
import cn.elonzh.hanppie.ui.design.WorkbenchGlyph
import cn.elonzh.hanppie.ui.design.WorkbenchIcon
import cn.elonzh.hanppie.ui.design.WorkbenchIconButton
import cn.elonzh.hanppie.ui.design.WorkbenchSmallIconButton
import cn.elonzh.hanppie.ui.design.WorkbenchTopBar
import cn.elonzh.hanppie.ui.design.secondaryClick
import cn.elonzh.hanppie.ui.i18n.DateTimeStyle
import cn.elonzh.hanppie.ui.i18n.formatLocalDateTime
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.resources.host_file_failed_value
import cn.elonzh.hanppie.ui.robot.device.ConnectionStatusChip
import cn.elonzh.hanppie.ui.robot.device.LocalConnectionMode
import cn.elonzh.hanppie.ui.robot.device.modeFor
import cn.elonzh.hanppie.ui.scripts.editor.CodeHistory
import cn.elonzh.hanppie.ui.scripts.editor.ScriptCodeEditor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

private enum class NameOperation { SAVE, RENAME }

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun ScriptPage(
    model: ConsoleController,
    document: MutableState<EditorDocument>,
    compact: Boolean,
    onImport: () -> Unit,
    onExport: () -> Unit,
    onHostError: (cn.elonzh.hanppie.ui.i18n.UiText?) -> Unit,
    onConnectionDetails: () -> Unit = {},
    onImportAudio: () -> Unit = {},
    onBackToOrigin: (() -> Unit)? = null,
) {
    val robotState by model.state.collectAsState()
    val programUi by model.labUi.collectAsState()
    var programPanelOpen by remember(programUi.runId) { mutableStateOf(false) }
    val hasProgramUi = programUi.runId != null && programUi.widgets.values.any {
        it.key.type != cn.elonzh.hanppie.robot.lab.ui.LabWidgetType.STAGE && programUi.isVisible(it.key)
    }
    val libraryState by model.scriptLibrary.state.collectAsState()
    val audioState by model.scriptAudio.state.collectAsState()
    val audioPlaybackState by model.scriptAudio.playbackState.collectAsState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var editorOpen by rememberSaveable { mutableStateOf(document.value != EditorDocument()) }
    var codeCollapsed by rememberSaveable { mutableStateOf(false) }
    var pendingReplacement by remember { mutableStateOf<(() -> Unit)?>(null) }
    var nameOperation by remember { mutableStateOf<NameOperation?>(null) }
    var nameDraft by remember { mutableStateOf("") }
    var monitorOpen by rememberSaveable { mutableStateOf(false) }
    var moreOpen by rememberSaveable { mutableStateOf(false) }
    var scriptMenu by remember { mutableStateOf<StoredScript?>(null) }
    var pendingDeleteScript by remember { mutableStateOf<StoredScript?>(null) }
    var audioOpen by rememberSaveable { mutableStateOf(false) }
    var audioRename by remember { mutableStateOf<LabAudioClip?>(null) }
    var audioNameDraft by remember { mutableStateOf("") }
    var audioDelete by remember { mutableStateOf<LabAudioClip?>(null) }
    var quickRunScriptId by rememberSaveable { mutableStateOf<String?>(null) }
    var quickRunPreparing by remember { mutableStateOf(false) }
    var quickRunObservedActive by remember { mutableStateOf(false) }
    var editorGeneration by remember { mutableStateOf(0) }
    val editorField = remember {
        mutableStateOf(TextFieldValue(document.value.source, TextRange(document.value.source.length)))
    }

    val editorHistory = remember(editorGeneration, document.value.path) { CodeHistory(editorField.value) }

    LaunchedEffect(robotState.scriptRunPhase, robotState.busy, robotState.connected, quickRunPreparing) {
        if (robotState.scriptRunPhase.active || robotState.busy) {
            quickRunObservedActive = true
        } else if (!quickRunPreparing && (quickRunObservedActive || !robotState.connected)) {
            quickRunScriptId = null
            quickRunObservedActive = false
        }
    }
    LaunchedEffect(document.value) {
        if (!editorOpen && document.value != EditorDocument()) editorOpen = true
    }
    LaunchedEffect(document.value.scriptId, document.value.initialAudio, editorOpen) {
        model.scriptAudio.open(if (editorOpen) document.value.scriptId else null, document.value.initialAudio)
    }
    LaunchedEffect(document.value.source) {
        if (editorField.value.text != document.value.source) {
            editorField.value = TextFieldValue(document.value.source, TextRange(document.value.source.length))
            // A loaded/replaced document must never undo into the previous script.
            // Local edits (including audio insertion) update both values together.
            editorHistory.reset(editorField.value)
        }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { model.scriptAudio.stop() }
    }

    fun showEditor(next: EditorDocument) {
        editorGeneration++
        editorField.value = TextFieldValue(next.source, TextRange(next.source.length))
        document.value = next
        onHostError(null)
        codeCollapsed = false
        editorOpen = true
    }

    fun replaceDocument(action: () -> Unit) {
        if (editorOpen && document.value.dirty) pendingReplacement = action else action()
    }

    fun report(error: Throwable) {
        if (error is CancellationException) throw error
        // Library failures have a live, localized owner; file/audio persistence failures use generic localized copy.
        onHostError(if (model.scriptLibrary.state.value.error != null) null else cn.elonzh.hanppie.ui.i18n.uiText(
            Res.string.host_file_failed))
    }

    fun deleteScript(target: StoredScript) {
        scope.launch {
            try {
                model.scriptLibrary.delete(target.id)
                if (document.value.scriptId == target.id) {
                    document.value = EditorDocument()
                    editorOpen = false
                }
                onHostError(null)
            } catch (error: Exception) {
                report(error)
            }
        }
    }

    fun audioOperation(action: suspend () -> Unit) {
        scope.launch {
            try {
                action()
                onHostError(null)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // The audio library owns localized feedback; do not copy it into a stale file error.
                onHostError(null)
            }
        }
    }

    fun saveToLibrary(name: String? = null) {
        val snapshot = document.value
        document.value = snapshot.copy(busy = true)
        scope.launch {
            try {
                val saved = if (snapshot.scriptId == null) {
                    val created = model.scriptLibrary.create(checkNotNull(name), snapshot.source, snapshot.initialAudio)
                    if (snapshot.initialAudio.isNotEmpty()) {
                        model.scriptAudio.saveClipsFor(created.id, snapshot.initialAudio)
                    }
                    created
                } else {
                    model.scriptLibrary.update(snapshot.scriptId, snapshot.source)
                }
                document.value = snapshot.stored(saved)
                onHostError(null)
            } catch (error: Exception) {
                document.value = snapshot.copy(busy = false)
                report(error)
            }
        }
    }

    val navigateBack = { replaceDocument {
        if (onBackToOrigin != null) onBackToOrigin() else editorOpen = false
    } }
    PlatformBackHandler(
        enabled = (editorOpen || programPanelOpen) && pendingReplacement == null && nameOperation == null &&
            audioRename == null && audioDelete == null &&
            !monitorOpen && !audioOpen,
        onBack = { if (programPanelOpen) programPanelOpen = false else navigateBack() },
    )

    WorkbenchDialog(
        show = pendingReplacement != null,
        onDismissRequest = { pendingReplacement = null },
        title = tr(Res.string.replace_unsaved_script),
        summary = tr(Res.string.your_changes_have_not_been_saved),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ pendingReplacement = null }, Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text(tr(Res.string.back))
            }
            Button({
                val action = pendingReplacement
                pendingReplacement = null
                action?.invoke()
            }, Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text(tr(Res.string.discard_changes))
            }
        }
    }

    WorkbenchDialog(
        show = nameOperation != null,
        onDismissRequest = { nameOperation = null },
        title = tr(if (nameOperation == NameOperation.RENAME) Res.string.rename_script else Res.string.save_to_script_library),
    ) {
        val currentId = document.value.scriptId
        val nameAvailable = validScriptName(nameDraft) && libraryState.scripts.none {
            it.id != currentId && it.name.equals(nameDraft.trim(), ignoreCase = true)
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextField(
                value = nameDraft,
                onValueChange = { if (it.length <= 64) nameDraft = it },
                label = tr(Res.string.script_name),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("script-name"),
            )
            if (!nameAvailable && nameDraft.isNotBlank()) {
                Text(tr(Res.string.script_name_unavailable), color = MiuixTheme.colorScheme.error, fontSize = 12.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ nameOperation = null }, Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Text(tr(Res.string.cancel))
                }
                Button({
                    val operation = nameOperation
                    nameOperation = null
                    if (operation == NameOperation.SAVE) {
                        saveToLibrary(nameDraft.trim())
                    } else {
                        val snapshot = document.value
                        document.value = snapshot.copy(busy = true)
                        scope.launch {
                            try {
                                val renamed = model.scriptLibrary.rename(checkNotNull(snapshot.scriptId), nameDraft.trim())
                                document.value = snapshot.stored(renamed).copy(source = snapshot.source, savedSource = snapshot.savedSource)
                                onHostError(null)
                            } catch (error: Exception) {
                                document.value = snapshot.copy(busy = false)
                                report(error)
                            }
                        }
                    }
                }, Modifier.weight(1f).heightIn(min = 48.dp), enabled = nameAvailable && libraryState.initialized && !libraryState.loading && !libraryState.busy,
                    colors = ButtonDefaults.buttonColorsPrimary()) {
                    Text(tr(Res.string.save))
                }
            }
        }
    }

    WorkbenchDialog(
        show = audioRename != null,
        onDismissRequest = { audioRename = null },
        title = tr(Res.string.script_audio_rename),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextField(
                value = audioNameDraft,
                onValueChange = { if (it.length <= LabAudioClip.MAX_NAME_LENGTH) audioNameDraft = it },
                label = tr(Res.string.script_audio_rename),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("script-audio-name"),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ audioRename = null }, Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Text(tr(Res.string.cancel))
                }
                Button({
                    val target = audioRename ?: return@Button
                    audioRename = null
                    val name = audioNameDraft
                    audioOperation { model.scriptAudio.rename(target.id, name) }
                }, Modifier.weight(1f).heightIn(min = 48.dp), enabled = audioNameDraft.isNotBlank(),
                    colors = ButtonDefaults.buttonColorsPrimary()) {
                    Text(tr(Res.string.save))
                }
            }
        }
    }

    WorkbenchDialog(
        show = audioDelete != null,
        onDismissRequest = { audioDelete = null },
        title = tr(Res.string.script_audio_delete_question),
        summary = audioDelete?.let { tr(Res.string.script_audio_delete_summary, it.name) },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ audioDelete = null }, Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text(tr(Res.string.cancel))
            }
            Button({
                val target = audioDelete ?: return@Button
                audioDelete = null
                audioOperation { model.scriptAudio.delete(target.id) }
            }, Modifier.weight(1f).heightIn(min = 48.dp), colors = ButtonDefaults.buttonColorsPrimary()) {
                Text(tr(Res.string.delete))
            }
        }
    }

    WorkbenchDialog(
        show = scriptMenu != null,
        onDismissRequest = { scriptMenu = null },
        title = scriptMenu?.name ?: tr(Res.string.script),
        summary = scriptMenu?.let { formatUpdatedTime(it.createdAtEpochMillis) },
    ) {
        val target = scriptMenu
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (target != null) {
                WorkbenchActionRow(tr(Res.string.rename_script), WorkbenchGlyph.EDIT,
                    "script-rename-${target.id}") {
                    scriptMenu = null
                    showEditor(EditorDocument.from(target))
                    nameDraft = target.name
                    nameOperation = NameOperation.RENAME
                }
                WorkbenchActionRow(tr(Res.string.delete_script), WorkbenchGlyph.DELETE,
                    "script-delete-${target.id}", danger = true) {
                    scriptMenu = null
                    pendingDeleteScript = target
                }
            }
            Button({ scriptMenu = null }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(tr(Res.string.close))
            }
        }
    }

    WorkbenchDialog(
        show = moreOpen,
        onDismissRequest = { moreOpen = false },
        title = tr(Res.string.more_actions),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            WorkbenchActionRow(tr(Res.string.import_py), WorkbenchGlyph.IMPORT, "script-import") {
                moreOpen = false
                replaceDocument { onImport() }
            }
            WorkbenchActionRow(tr(Res.string.export_py), WorkbenchGlyph.EXPORT, "script-export") {
                moreOpen = false
                onExport()
            }
            document.value.scriptId?.let { id ->
                WorkbenchActionRow(tr(Res.string.delete_script), WorkbenchGlyph.DELETE, "script-delete",
                    danger = true) {
                    moreOpen = false
                    libraryState.scripts.firstOrNull { it.id == id }?.let { pendingDeleteScript = it }
                }
            }
            Button({ moreOpen = false }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(tr(Res.string.close))
            }
        }
    }

    WorkbenchDialog(
        show = pendingDeleteScript != null,
        onDismissRequest = { pendingDeleteScript = null },
        title = tr(Res.string.delete_script_question),
        summary = pendingDeleteScript?.let { tr(Res.string.delete_script_summary, it.name) },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ pendingDeleteScript = null }, Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text(tr(Res.string.cancel))
            }
            Button({
                val target = pendingDeleteScript ?: return@Button
                pendingDeleteScript = null
                deleteScript(target)
            }, Modifier.weight(1f).heightIn(min = 48.dp).testTag("script-delete-confirm"), colors = ButtonDefaults.buttonColorsPrimary()) {
                Text(tr(Res.string.delete))
            }
        }
    }

    WorkbenchDialog(
        show = monitorOpen,
        onDismissRequest = { monitorOpen = false },
        title = tr(Res.string.script_monitor),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ScriptMonitorPanel(model, robotState, modifier = Modifier.fillMaxWidth()
                .weight(1f, fill = false).verticalScroll(rememberScrollState()).testTag("script-monitor-body"))
            Button({ monitorOpen = false }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(tr(Res.string.close))
            }
        }
    }

    WorkbenchDialog(
        show = audioOpen,
        onDismissRequest = {
            audioOpen = false
            model.scriptAudio.stop()
        },
        title = tr(Res.string.script_audio_manage),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ScriptAudioPanel(
                audio = audioState,
                scriptId = document.value.scriptId,
                sourceLength = document.value.source.length,
                playbackState = audioPlaybackState,
                onPlay = model.scriptAudio::play,
                onPause = model.scriptAudio::pause,
                onResume = model.scriptAudio::resume,
                onMove = { from, to, expected -> scope.launch {
                    try { model.scriptAudio.move(from, to, expected) }
                    catch (error: CancellationException) { throw error }
                    catch (_: Exception) { /* The library owns reorder feedback; this is not a host file operation. */ }
                } },
                onImport = onImportAudio,
                onRename = { clip -> audioNameDraft = clip.name; audioRename = clip },
                onDelete = { audioDelete = it },
                modifier = Modifier.weight(1f, fill = false),
            )
            Button({
                audioOpen = false
                model.scriptAudio.stop()
            }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(tr(Res.string.close))
            }
        }
    }

    var consoleExpanded by rememberSaveable { mutableStateOf(false) }
    var previousConsoleActive by rememberSaveable { mutableStateOf(false) }
    var previousMessageCount by rememberSaveable { mutableStateOf(0) }
    var previousRunId by rememberSaveable { mutableStateOf<String?>(null) }
    val consoleAttention = robotState.scriptRunPhase.active ||
        robotState.scriptRunPhase == ScriptRunPhase.FAILED ||
        robotState.scriptRunPhase == ScriptRunPhase.STOP_UNCONFIRMED
    LaunchedEffect(robotState.scriptRunId, consoleAttention, robotState.scriptMessages.size) {
        val runChanged = robotState.scriptRunId != null && robotState.scriptRunId != previousRunId
        val enteredAttention = consoleAttention && !previousConsoleActive
        val firstOutputArrived = robotState.scriptMessages.isNotEmpty() && previousMessageCount == 0
        if (runChanged || enteredAttention || firstOutputArrived) {
            consoleExpanded = true
        }
        previousRunId = robotState.scriptRunId
        previousConsoleActive = consoleAttention
        previousMessageCount = robotState.scriptMessages.size
    }

    val editorDisabled = document.value.busy || libraryState.busy
    val libraryReady = libraryState.initialized && !libraryState.loading
    val audioReadyForDocument = audioState.scriptId == document.value.scriptId && !audioState.loading && audioState.error == null
    val canRunEditor = robotState.canRun(document.value.source) && audioReadyForDocument
    val onSaveAction = {
        if (libraryReady && !editorDisabled) {
            if (document.value.scriptId == null) {
                nameDraft = model.scriptLibrary.uniqueName(document.value.displayName ?: tr(Res.string.new_script))
                nameOperation = NameOperation.SAVE
            } else saveToLibrary()
        }
    }
    val onAudioAction = {
        audioOpen = true
        scope.launch { model.scriptAudio.open(if (editorOpen) document.value.scriptId else null, document.value.initialAudio) }
        Unit
    }
    val onRunAction = {
        if (canRunEditor) {
            focus.clearFocus()
            keyboard?.hide()
            consoleExpanded = true
            codeCollapsed = true
            quickRunScriptId = document.value.scriptId
            quickRunObservedActive = false
            model.runScript(
                document.value.source,
                document.value.displayName ?: "Hanppie Script",
                audioState.clips,
            )
        }
    }
    val onQuickRunSaved: (StoredScript) -> Unit = { script ->
        if (!quickRunPreparing && !libraryState.busy && robotState.canRun(script.source)) {
            quickRunPreparing = true
            quickRunScriptId = script.id
            quickRunObservedActive = false
            scope.launch {
                try {
                    val clips = model.scriptAudio.clipsFor(script.id)
                    if (model.state.value.canRun(script.source)) {
                        model.runScript(script.source, script.name, clips)
                    } else {
                        quickRunScriptId = null
                    }
                } catch (error: Exception) {
                    quickRunScriptId = null
                    report(error)
                } finally {
                    quickRunPreparing = false
                }
            }
        }
    }
    val onQuickRunPreset: (StoredScript) -> Unit = { preset ->
        if (!quickRunPreparing && robotState.canRun(preset.source)) {
            quickRunScriptId = preset.id
            quickRunObservedActive = false
            model.runScript(preset.source, preset.name, preset.audioClips)
        }
    }
    val activeLibraryScriptId = if (robotState.canStop || quickRunPreparing || (quickRunScriptId != null && robotState.busy)) {
        quickRunScriptId
            ?: robotState.scriptTitle?.let { title ->
                libraryState.scripts.firstOrNull { it.name == title }?.id
                    ?: libraryState.presets.firstOrNull { it.name == title }?.id
            }
    } else null
    val lineCount = remember(document.value.source) {
        document.value.source.count { it == '\n' } + 1
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val shortWindow = maxHeight < 240.dp
        val compactBar = compact || maxHeight < 480.dp
        val showSideMonitorPane = !compact && maxHeight >= HanppieDesignTokens.CompactHeightBreakpoint
        val monitorInline = showSideMonitorPane && maxHeight >= 572.dp
        val mergeActionsIntoTopBar = editorOpen && !compact && maxHeight < 480.dp
        val onMonitorAction: (() -> Unit)? = if (monitorInline) null else ({ monitorOpen = true })
        val topBarMonitoring = (editorOpen || robotState.scriptRunPhase.active) && (!shortWindow || !editorOpen)
        val topBarCodeCollapsed = editorOpen && codeCollapsed && topBarMonitoring
        val toggleCodeCollapsed: () -> Unit = {
            if (codeCollapsed) {
                codeCollapsed = false
            } else {
                focus.clearFocus()
                keyboard?.hide()
                consoleExpanded = true
                codeCollapsed = true
            }
        }
        Column(Modifier.fillMaxSize()) {
            if (!programPanelOpen && (!shortWindow || mergeActionsIntoTopBar || !editorOpen || hasProgramUi)) {
                val connectionPreferences by model.connectionPreferences.collectAsState()
                val scriptConnectionMode = connectionPreferences.modeFor(robotState.connectedAddress)
                    .takeIf { it != cn.elonzh.hanppie.ui.settings.ConnectionMode.UNKNOWN } ?: LocalConnectionMode.current
                ScriptTopBar(
                    title = if (editorOpen) document.value.displayName ?: tr(Res.string.new_script) else tr(Res.string.script),
                    dirty = editorOpen && document.value.dirty,
                    state = robotState,
                    connectionMode = scriptConnectionMode,
                    onRename = if (editorOpen && libraryReady && !libraryState.busy) document.value.scriptId?.let {
                        {
                            nameDraft = document.value.displayName.orEmpty()
                            nameOperation = NameOperation.RENAME
                        }
                    } else null,
                    onConnectionDetails = onConnectionDetails,
                    onBack = navigateBack.takeIf { editorOpen },
                    backLabel = tr(if (onBackToOrigin != null) Res.string.back_to_chat else Res.string.back_to_script_library),
                    shortWindow = shortWindow || mergeActionsIntoTopBar,
                    compactBar = compactBar,
                    showConnectionChip = !shortWindow,
                    onProgramPanel = if (hasProgramUi && !programPanelOpen) ({ programPanelOpen = true }) else null,
                    inlineEditorActions = when {
                        mergeActionsIntoTopBar -> {
                            {
                                ScriptEditorActionButtons(
                                    document = document.value,
                                    robotState = robotState,
                                    disabled = editorDisabled,
                                    libraryReady = libraryReady,
                                    onSave = onSaveAction,
                                    onAudio = onAudioAction,
                                    onMonitor = onMonitorAction,
                                    onMore = { moreOpen = true },
                                    onCollapseCode = toggleCodeCollapsed.takeIf { topBarMonitoring && !topBarCodeCollapsed },
                                    onRun = onRunAction,
                                    canRun = canRunEditor,
                                    onStop = model::stop,
                                )
                            }
                        }
                        !editorOpen && robotState.canStop && activeLibraryScriptId == null -> {
                            {
                                WorkbenchIconButton(
                                    label = tr(Res.string.stop_script),
                                    glyph = WorkbenchGlyph.STOP,
                                    onClick = model::stop,
                                    danger = true,
                                    tag = "script-library-stop",
                                )
                                Spacer(Modifier.width(4.dp))
                            }
                        }
                        else -> null
                    },
                )
            }
            libraryState.error?.let { error ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(error.resolve(), Modifier.weight(1f).heightIn(max = 112.dp)
                        .verticalScroll(rememberScrollState()).testTag("script-library-error"),
                        color = MiuixTheme.colorScheme.error, style = HanppieTheme.typography.bodySecondary)
                    Button({ scope.launch { model.scriptLibrary.load() } },
                        Modifier.widthIn(max = 220.dp).heightIn(min = 48.dp).testTag("script-library-reload"),
                        enabled = !libraryState.loading && !libraryState.busy) { Text(tr(Res.string.script_library_reload)) }
                }
            }
            if (libraryState.loading) LinearProgressIndicator(Modifier.fillMaxWidth().testTag("script-library-loading"))
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) panel@{
                val availableHeight = maxHeight
                val editorShort = shortWindow || availableHeight < 240.dp
                if (programPanelOpen && programUi.runId != null) {
                    LabUiPanel(model, programUi,
                        title = robotState.scriptTitle ?: document.value.displayName ?: tr(Res.string.program_panel),
                        visible = !monitorOpen, onBack = { programPanelOpen = false },
                        onMonitor = { monitorOpen = true }, onConnectionDetails = onConnectionDetails,
                        modifier = Modifier.fillMaxSize())
                    return@panel
                }
                // Short editing windows keep the code and run/stop controls visible; the inline console
                // returns when workspace height permits. The library keeps its console while a run is active.
                val monitoring = (editorOpen || robotState.scriptRunPhase.active) && (!editorShort || !editorOpen)
                val effectiveCodeCollapsed = editorOpen && codeCollapsed && monitoring
                val showExpandedConsole = !editorOpen || consoleExpanded || effectiveCodeCollapsed
                val editor: @Composable (Modifier) -> Unit = { editorModifier ->
                    ScriptEditor(
                        document = document,
                        field = editorField,
                        history = editorHistory,
                        robotState = robotState,
                        disabled = editorDisabled,
                        libraryReady = libraryReady,
                        onSave = onSaveAction,
                        canRun = canRunEditor,
                        onMore = { moreOpen = true },
                        onMonitor = onMonitorAction,
                        onAudio = onAudioAction,
                        shortWindow = editorShort,
                        compactCode = compact || maxHeight < 480.dp,
                        defaultWrap = compact,
                        showToolbar = !mergeActionsIntoTopBar,
                        collapsed = effectiveCodeCollapsed,
                        lineCount = lineCount,
                        onToggleCollapsed = toggleCodeCollapsed.takeIf { monitoring },
                        onBack = navigateBack.takeIf { shortWindow && !mergeActionsIntoTopBar },
                        backLabel = tr(if (onBackToOrigin != null) Res.string.back_to_chat else Res.string.back_to_script_library),
                        onRun = onRunAction,
                        onStop = model::stop,
                        modifier = editorModifier,
                    )
                }
                val library: @Composable (Modifier) -> Unit = { libraryModifier ->
                    ScriptLibraryView(
                        state = libraryState,
                        robotState = robotState,
                        runningScriptId = activeLibraryScriptId,
                        quickRunBusy = quickRunPreparing,
                        compact = compact,
                        onNew = { showEditor(EditorDocument(title = tr(Res.string.new_script))) },
                        onImport = onImport,
                        onOpen = { showEditor(EditorDocument.from(it)) },
                        onManage = { scriptMenu = it },
                        onQuickRunSaved = onQuickRunSaved,
                        onQuickRunPreset = onQuickRunPreset,
                        onStop = model::stop,
                        onPreset = {
                            showEditor(EditorDocument(source = it.source, title = it.name, initialAudio = it.audioClips))
                        },
                        modifier = libraryModifier,
                    )
                }
                val primary: @Composable (Modifier) -> Unit = { primaryModifier ->
                    if (editorOpen) editor(primaryModifier) else library(primaryModifier)
                }
                when {
                    showSideMonitorPane -> {
                        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            if (effectiveCodeCollapsed) {
                                Column(Modifier.weight(1f).fillMaxHeight(),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    editor(Modifier.fillMaxWidth())
                                    ScriptConsolePanel(robotState, Modifier.weight(1f).fillMaxWidth())
                                }
                                Column(Modifier.width(340.dp).fillMaxHeight()) {
                                    ScriptMonitorPanel(model, robotState, showVideo = monitorInline,
                                        modifier = Modifier.fillMaxWidth())
                                }
                            } else {
                                Box(Modifier.weight(1f).fillMaxHeight()) { primary(Modifier.fillMaxSize()) }
                                if (monitoring) {
                                    Column(Modifier.width(340.dp).fillMaxHeight(),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        ScriptMonitorPanel(model, robotState, showVideo = monitorInline,
                                            modifier = Modifier.fillMaxWidth())
                                        ScriptConsolePanel(robotState, Modifier.weight(1f).fillMaxWidth())
                                    }
                                }
                            }
                        }
                    }
                    !compact -> {
                        // Wide but short landscape (e.g. phone landscape): give code full width when idle;
                        // when collapsed on run, let the console take the full width below the expand bar.
                        if (effectiveCodeCollapsed) {
                            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                editor(Modifier.fillMaxWidth())
                                ScriptConsolePanel(
                                    state = robotState,
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    collapsed = false,
                                    onToggleExpand = { consoleExpanded = false; codeCollapsed = false },
                                )
                            }
                        } else if (monitoring && showExpandedConsole) {
                            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(Modifier.weight(1f).fillMaxHeight()) { primary(Modifier.fillMaxSize()) }
                                ScriptConsolePanel(
                                    state = robotState,
                                    modifier = Modifier.width(if (editorOpen) 260.dp else 280.dp).fillMaxHeight(),
                                    collapsed = false,
                                    onToggleExpand = if (editorOpen) ({ consoleExpanded = false }) else null,
                                )
                            }
                        } else {
                            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(Modifier.weight(1f).fillMaxWidth()) { primary(Modifier.fillMaxSize()) }
                                if (monitoring) {
                                    ScriptConsolePanel(
                                        state = robotState,
                                        collapsed = true,
                                        onToggleExpand = { consoleExpanded = true },
                                    )
                                }
                            }
                        }
                    }
                    else -> {
                        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (effectiveCodeCollapsed) {
                                editor(Modifier.fillMaxWidth())
                                ScriptConsolePanel(
                                    state = robotState,
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    collapsed = false,
                                    onToggleExpand = { consoleExpanded = false; codeCollapsed = false },
                                )
                            } else {
                                val consoleHeight = (availableHeight * 0.28f).coerceIn(116.dp, 176.dp)
                                Box(Modifier.weight(1f).fillMaxWidth()) { primary(Modifier.fillMaxSize()) }
                                if (monitoring) {
                                    if (editorOpen && !showExpandedConsole) {
                                        ScriptConsolePanel(
                                            state = robotState,
                                            collapsed = true,
                                            onToggleExpand = { consoleExpanded = true },
                                        )
                                    } else {
                                        ScriptConsolePanel(
                                            state = robotState,
                                            modifier = (if (editorOpen) Modifier.height(consoleHeight) else Modifier.weight(
                                                if (availableHeight < 460.dp) 1.1f else 0.85f
                                            )).fillMaxWidth(),
                                            collapsed = false,
                                            onToggleExpand = if (editorOpen) ({ consoleExpanded = false }) else null,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun ScriptLibraryView(
    state: ScriptLibraryState,
    robotState: ConsoleState,
    runningScriptId: String?,
    quickRunBusy: Boolean,
    compact: Boolean,
    onNew: () -> Unit,
    onImport: () -> Unit,
    onOpen: (StoredScript) -> Unit,
    onManage: (StoredScript) -> Unit,
    onQuickRunSaved: (StoredScript) -> Unit,
    onQuickRunPreset: (StoredScript) -> Unit,
    onStop: () -> Unit,
    onPreset: (StoredScript) -> Unit,
    modifier: Modifier = Modifier,
) {
    androidx.compose.foundation.lazy.LazyColumn(
        modifier.testTag("script-library"),
        contentPadding = PaddingValues(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            SectionHeader(
                title = tr(Res.string.my_scripts),
                actions = {
                    WorkbenchIconButton(
                        label = tr(Res.string.new_program),
                        glyph = WorkbenchGlyph.ADD,
                        onClick = onNew,
                        primary = true,
                        tag = "script-new",
                    )
                    Spacer(Modifier.width(6.dp))
                    WorkbenchIconButton(
                        label = tr(Res.string.import_py),
                        glyph = WorkbenchGlyph.IMPORT,
                        onClick = onImport,
                        tag = "script-import",
                    )
                },
            )
        }
        if (state.initialized && state.scripts.isEmpty()) {
            item {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer)) {
                    Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        WorkbenchIcon(WorkbenchGlyph.FILE_TEXT, MiuixTheme.colorScheme.onSurfaceVariantSummary, Modifier.size(32.dp))
                        Text(tr(Res.string.no_saved_scripts), color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 13.sp)
                    }
                }
            }
        } else {
            item {
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    state.scripts.forEach { script ->
                        StoredScriptCard(
                            script = script,
                            compact = compact,
                            busy = state.busy,
                            canRun = !state.busy && !quickRunBusy && robotState.canRun(script.source),
                            running = robotState.canStop && runningScriptId == script.id,
                            onOpen = onOpen,
                            onManage = onManage,
                            onRun = { onQuickRunSaved(script) },
                            onStop = onStop,
                        )
                    }
                }
            }
        }
        if (state.presets.isNotEmpty()) {
            item { SectionHeader(tr(Res.string.preset_scripts)) }
            item {
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    state.presets.forEach { preset ->
                        PresetScriptCard(
                            preset = preset,
                            compact = compact,
                            canRun = !quickRunBusy && robotState.canRun(preset.source),
                            running = robotState.canStop && runningScriptId == preset.id,
                            onOpen = onPreset,
                            onRun = { onQuickRunPreset(preset) },
                            onStop = onStop,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ScriptTopBar(
    title: String,
    dirty: Boolean,
    state: ConsoleState,
    connectionMode: cn.elonzh.hanppie.ui.settings.ConnectionMode,
    onRename: (() -> Unit)?,
    onConnectionDetails: () -> Unit,
    onBack: (() -> Unit)?,
    backLabel: String,
    shortWindow: Boolean,
    compactBar: Boolean,
    showConnectionChip: Boolean = true,
    onProgramPanel: (() -> Unit)?,
    inlineEditorActions: (@Composable RowScope.() -> Unit)? = null,
) {
    WorkbenchTopBar(
        title = title + if (dirty) tr(Res.string.unsaved) else "",
        compact = compactBar,
        dense = shortWindow,
        onBack = onBack,
        backLabel = backLabel,
        backTag = "script-back",
        titleTrailing = onRename?.let { rename ->
            {
                WorkbenchSmallIconButton(
                    label = tr(Res.string.rename_script),
                    glyph = WorkbenchGlyph.EDIT,
                    onClick = rename,
                    tag = "script-rename",
                )
            }
        },
        actions = {
            inlineEditorActions?.invoke(this)
            onProgramPanel?.let {
                Button(it, Modifier.heightIn(min = HanppieTheme.sizes.touchTarget).testTag("program-panel-open"),
                    insideMargin = PaddingValues(horizontal = 12.dp)) {
                    Text(tr(Res.string.program_panel), style = HanppieTheme.typography.body)
                }
                Spacer(Modifier.width(4.dp))
            }
            if (showConnectionChip) {
                ConnectionStatusChip(state, connectionMode = connectionMode, onClick = onConnectionDetails)
            }
        },
    )
}

@Composable
private fun SectionHeader(title: String, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        actions()
    }
}

@Composable
private fun StoredScriptCard(
    script: StoredScript,
    compact: Boolean,
    busy: Boolean,
    canRun: Boolean,
    running: Boolean,
    onOpen: (StoredScript) -> Unit,
    onManage: (StoredScript) -> Unit,
    onRun: () -> Unit,
    onStop: () -> Unit,
) {
    ProgramCardModifier(compact).let { modifier ->
        // Keep the open/manage target and trailing quick-run button as sibling interactive nodes
        // so accessibility services and pointer input never conflate the two actions.
        Card(modifier) {
            Row(
                Modifier.fillMaxWidth().padding(end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Column(
                    Modifier.weight(1f)
                        .testTag("script-card-${script.id}")
                        .combinedClickable(
                            enabled = !busy,
                            role = Role.Button,
                            onClick = { onOpen(script) },
                            onLongClickLabel = tr(Res.string.more_actions),
                            onLongClick = { onManage(script) },
                        )
                        .then(Modifier.secondaryClick { onManage(script) })
                        .padding(start = 16.dp, top = 14.dp, end = 8.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(script.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Text(formatUpdatedTime(script.createdAtEpochMillis), fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
                ScriptQuickRunButton(script.id, canRun, running, onRun, onStop)
            }
        }
    }
}

@Composable
private fun PresetScriptCard(
    preset: StoredScript,
    compact: Boolean,
    canRun: Boolean,
    running: Boolean,
    onOpen: (StoredScript) -> Unit,
    onRun: () -> Unit,
    onStop: () -> Unit,
) {
    val bundled = bundledPresetById[preset.id]
    val title = bundled?.let { tr(it.titleRes) } ?: preset.name
    val summary = bundled?.let { tr(it.summaryRes) } ?: preset.summary
    Card(ProgramCardModifier(compact)) {
        Row(
            Modifier.fillMaxWidth().padding(end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Column(
                Modifier.weight(1f)
                    .testTag("script-preset-${preset.id}")
                    .clickable(role = Role.Button) { onOpen(preset) }
                    .padding(start = 16.dp, top = 14.dp, end = 8.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(title, Modifier.fillMaxWidth(), fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                summary?.takeIf { it.isNotBlank() }?.let {
                    Text(it, fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
            }
            ScriptQuickRunButton(preset.id, canRun, running, onRun, onStop)
        }
    }
}

@Composable
private fun ScriptQuickRunButton(
    scriptId: String,
    canRun: Boolean,
    running: Boolean,
    onRun: () -> Unit,
    onStop: () -> Unit,
) {
    if (running) {
        WorkbenchIconButton(
            label = tr(Res.string.stop_script),
            glyph = WorkbenchGlyph.STOP,
            onClick = onStop,
            danger = true,
            tag = "script-quick-stop-$scriptId",
        )
    } else {
        WorkbenchIconButton(
            label = tr(Res.string.run_script),
            glyph = WorkbenchGlyph.PLAY,
            onClick = onRun,
            enabled = canRun,
            quiet = true,
            tag = "script-quick-run-$scriptId",
        )
    }
}

@Composable
private fun ProgramCardModifier(compact: Boolean): Modifier =
    if (compact) Modifier.fillMaxWidth().heightIn(min = 84.dp)
    else Modifier.width(300.dp).heightIn(min = 142.dp)

@Composable
private fun ScriptEditorActionButtons(
    document: EditorDocument,
    robotState: ConsoleState,
    disabled: Boolean,
    libraryReady: Boolean,
    onSave: () -> Unit,
    onAudio: () -> Unit,
    onMonitor: (() -> Unit)?,
    onMore: () -> Unit,
    onCollapseCode: (() -> Unit)? = null,
    onRun: () -> Unit,
    canRun: Boolean,
    onStop: () -> Unit,
) {
    val canSave = libraryReady && !disabled && (document.scriptId == null || document.dirty)
    WorkbenchIconButton(
        label = tr(Res.string.save_to_library),
        glyph = WorkbenchGlyph.SAVE,
        onClick = onSave,
        enabled = canSave,
        quiet = !canSave,
        tag = "script-save",
    )
    WorkbenchIconButton(
        label = tr(Res.string.script_audio_manage),
        glyph = WorkbenchGlyph.SPEAKER,
        onClick = onAudio,
        enabled = !disabled,
        quiet = true,
        tag = "script-audio-manage",
    )
    onMonitor?.let { monitor ->
        WorkbenchIconButton(
            label = tr(Res.string.script_monitor),
            glyph = WorkbenchGlyph.VIDEO,
            onClick = monitor,
            enabled = !disabled,
            quiet = true,
            tag = "script-monitor",
        )
    }
    WorkbenchIconButton(
        label = tr(Res.string.more_actions),
        glyph = WorkbenchGlyph.MORE,
        onClick = onMore,
        enabled = !disabled,
        quiet = true,
        tag = "script-more",
    )
    onCollapseCode?.let { collapse ->
        WorkbenchIconButton(
            label = tr(Res.string.script_code_collapse),
            glyph = WorkbenchGlyph.CHEVRON_UP,
            onClick = collapse,
            quiet = true,
            tag = "script-code-toggle",
        )
    }
    if (robotState.canStop) {
        WorkbenchIconButton(
            label = tr(Res.string.stop_script),
            glyph = WorkbenchGlyph.STOP,
            onClick = onStop,
            danger = true,
            tag = "script-run-stop",
        )
    } else {
        WorkbenchIconButton(
            label = tr(Res.string.run_script),
            glyph = WorkbenchGlyph.PLAY,
            onClick = onRun,
            enabled = canRun,
            primary = true,
            tag = "script-run",
        )
    }
}

@Composable
private fun ScriptEditor(
    document: MutableState<EditorDocument>,
    field: MutableState<TextFieldValue>,
    history: CodeHistory,
    robotState: ConsoleState,
    disabled: Boolean,
    libraryReady: Boolean,
    onSave: () -> Unit,
    canRun: Boolean,
    onMore: () -> Unit,
    onMonitor: (() -> Unit)?,
    onAudio: () -> Unit,
    onRun: () -> Unit,
    onStop: () -> Unit,
    shortWindow: Boolean,
    compactCode: Boolean,
    defaultWrap: Boolean,
    showToolbar: Boolean,
    collapsed: Boolean,
    lineCount: Int,
    onToggleCollapsed: (() -> Unit)?,
    onBack: (() -> Unit)?,
    backLabel: String,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val semantic = HanppieTheme.colors
    val canSave = libraryReady && !disabled && (document.value.scriptId == null || document.value.dirty)
    Column(
        modifier
            .then(if (collapsed) Modifier.fillMaxWidth() else Modifier.fillMaxSize())
            .clip(HanppieTheme.shapes.editor)
            .background(colors.surfaceContainer)
            .border(1.dp, colors.outline.copy(alpha = 0.22f), HanppieTheme.shapes.editor),
    ) {
        if (showToolbar) {
            Row(
                Modifier.fillMaxWidth()
                    .background(semantic.codeGutterSurface)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    onBack?.let { back ->
                        WorkbenchIconButton(backLabel, WorkbenchGlyph.BACK, back, quiet = true, tag = "script-back")
                    }
                    WorkbenchIconButton(
                        label = tr(Res.string.save_to_library),
                        glyph = WorkbenchGlyph.SAVE,
                        onClick = onSave,
                        enabled = canSave,
                        quiet = !canSave,
                        tag = "script-save",
                    )
                    WorkbenchIconButton(
                        label = tr(Res.string.script_audio_manage),
                        glyph = WorkbenchGlyph.SPEAKER,
                        onClick = onAudio,
                        enabled = !disabled,
                        quiet = true,
                        tag = "script-audio-manage",
                    )
                    onMonitor?.let { monitor ->
                        WorkbenchIconButton(
                            label = tr(Res.string.script_monitor),
                            glyph = WorkbenchGlyph.VIDEO,
                            onClick = monitor,
                            enabled = !disabled,
                            quiet = true,
                            tag = "script-monitor",
                        )
                    }
                    WorkbenchIconButton(
                        label = tr(Res.string.more_actions),
                        glyph = WorkbenchGlyph.MORE,
                        onClick = onMore,
                        enabled = !disabled,
                        quiet = true,
                        tag = "script-more",
                    )
                }
                if (!collapsed && onToggleCollapsed != null) {
                    WorkbenchIconButton(
                        label = tr(Res.string.script_code_collapse),
                        glyph = WorkbenchGlyph.CHEVRON_UP,
                        onClick = onToggleCollapsed,
                        quiet = true,
                        tag = "script-code-toggle",
                    )
                }
                if (robotState.canStop) {
                    WorkbenchIconButton(
                        label = tr(Res.string.stop_script),
                        glyph = WorkbenchGlyph.STOP,
                        onClick = onStop,
                        danger = true,
                        tag = "script-run-stop",
                    )
                } else {
                    WorkbenchIconButton(
                        label = tr(Res.string.run_script),
                        glyph = WorkbenchGlyph.PLAY,
                        onClick = onRun,
                        enabled = canRun,
                        primary = true,
                        tag = "script-run",
                    )
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(semantic.codeDivider))
        }
        if (collapsed) {
            val expandLabel = tr(Res.string.script_code_expand)
            Row(
                Modifier.fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .testTag("script-code-toggle")
                    .then(
                        if (onToggleCollapsed != null) {
                            Modifier.clickable(role = Role.Button, onClick = onToggleCollapsed)
                                .semantics { contentDescription = expandLabel }
                        } else Modifier
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WorkbenchIcon(WorkbenchGlyph.CODE, colors.onSurfaceVariantSummary, Modifier.size(16.dp))
                Text(
                    expandLabel,
                    style = HanppieTheme.typography.bodySecondary,
                    fontWeight = FontWeight.Medium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "·  ${tr(Res.string.script_code_lines_value, lineCount)}",
                    modifier = Modifier.weight(1f),
                    style = HanppieTheme.typography.caption,
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                WorkbenchIcon(WorkbenchGlyph.CHEVRON_DOWN, colors.onSurfaceVariantSummary, Modifier.size(16.dp))
            }
        } else {
            ScriptCodeEditor(
                history = history,
                showCursorPosition = !shortWindow,
                compact = compactCode,
                defaultWrap = defaultWrap,
                field = field,
                enabled = !disabled,
                onChange = { updated ->
                    field.value = updated
                    document.value = document.value.copy(source = updated.text)
                },
                onSave = onSave,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }
}

private fun formatUpdatedTime(epochMillis: Long): String {
    return formatLocalDateTime(epochMillis, DateTimeStyle.SCRIPT_UPDATED)
}
