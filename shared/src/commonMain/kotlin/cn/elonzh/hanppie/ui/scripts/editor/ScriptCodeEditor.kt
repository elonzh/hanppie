package cn.elonzh.hanppie.ui.scripts.editor

import cn.elonzh.hanppie.ui.code.rememberPythonHighlight
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.design.HanppieTheme
import cn.elonzh.hanppie.ui.design.WorkbenchDialog
import cn.elonzh.hanppie.ui.design.WorkbenchGlyph
import cn.elonzh.hanppie.ui.design.WorkbenchIcon
import cn.elonzh.hanppie.ui.i18n.tr
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun ScriptCodeEditor(
    field: MutableState<TextFieldValue>,
    enabled: Boolean,
    onChange: (TextFieldValue) -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    history: CodeHistory = remember { CodeHistory(field.value) },
    showCursorPosition: Boolean = true,
    compact: Boolean = false,
    defaultWrap: Boolean = compact,
) {
    val value = field.value
    val textState = remember { TextFieldState(value.text, value.selection) }
    val currentEnabled by rememberUpdatedState(enabled)
    val focus = remember { FocusRequester() }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var wrapLines by rememberSaveable(defaultWrap) { mutableStateOf(defaultWrap) }
    var textLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    // Audio insertion and other external edits join the same history as keyboard input.
    LaunchedEffect(value) { history.record(value) }
    fun update(next: TextFieldValue) {
        if (!currentEnabled) return
        history.record(field.value)
        history.record(next)
        onChange(next)
    }
    LaunchedEffect(value.text, value.selection) {
        if (textState.text.toString() != value.text || textState.selection != value.selection) {
            textState.edit {
                if (asCharSequence().toString() != value.text) replace(0, length, value.text)
                selection = TextRange(
                    value.selection.start.coerceIn(0, length),
                    value.selection.end.coerceIn(0, length),
                )
            }
        }
    }
    LaunchedEffect(textState) {
        snapshotFlow { textState.text.toString() to textState.selection }.collect { (text, selection) ->
            val previous = field.value
            if (text == previous.text && selection == previous.selection) return@collect
            if (!currentEnabled) return@collect
            val candidate = TextFieldValue(text, selection)
            val next = if (text != previous.text) autoIndent(previous, candidate) else candidate
            if (next.text != text || next.selection != selection) {
                textState.edit {
                    if (asCharSequence().toString() != next.text) replace(0, length, next.text)
                    this.selection = TextRange(
                        next.selection.start.coerceIn(0, length),
                        next.selection.end.coerceIn(0, length),
                    )
                }
            }
            update(next)
        }
    }
    fun undo() { if (enabled) { history.record(field.value); onChange(history.undo()); focus.requestFocus() } }
    fun redo() { if (enabled) { history.record(field.value); onChange(history.redo()); focus.requestFocus() } }
    fun find(backwards: Boolean = false) {
        val current = field.value
        findCode(current.text, query, if (backwards) current.selection.min else current.selection.max, backwards)
            ?.let { update(current.copy(selection = it, composition = null)) }
    }
    val colors = MiuixTheme.colorScheme
    val semantic = HanppieTheme.colors
    val typography = HanppieTheme.typography
    val highlight = rememberPythonHighlight(value.selection.end)
    val style = (if (compact) typography.codeCompact else typography.code).copy(color = colors.onSurface)
    Column(modifier) {
        WorkbenchDialog(
            show = searchOpen,
            onDismissRequest = { searchOpen = false; focus.requestFocus() },
            title = tr(Res.string.editor_find),
        ) {
            Column(Modifier.fillMaxWidth().testTag("editor-search"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TextField(query, { query = it }, label = tr(Res.string.editor_find), singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("editor-query"))
                TextField(replacement, { replacement = it }, label = tr(Res.string.editor_replace), singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("editor-replacement"))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button({ find(true) }, enabled = enabled && query.isNotEmpty()) { Text(tr(Res.string.editor_previous)) }
                    Button({ find() }, enabled = enabled && query.isNotEmpty()) { Text(tr(Res.string.editor_next)) }
                    Button({
                        val current = field.value
                        if (query.isNotEmpty() && current.text.substring(current.selection.min, current.selection.max) == query) {
                            val start = current.selection.min
                            update(TextFieldValue(current.text.replaceRange(start, current.selection.max, replacement),
                                androidx.compose.ui.text.TextRange(start + replacement.length)))
                        } else find()
                    }, enabled = enabled && query.isNotEmpty(), modifier = Modifier.testTag("editor-replace")) {
                        Text(tr(Res.string.editor_replace))
                    }
                    Button({ searchOpen = false; focus.requestFocus() }) { Text(tr(Res.string.close)) }
                }
                if (query.isNotEmpty() && !value.text.contains(query)) {
                    Text(tr(Res.string.editor_no_matches), color = colors.onSurfaceVariantSummary)
                } else if (query.isNotEmpty() && value.text.substring(value.selection.min, value.selection.max) == query) {
                    val position = value.selection.min
                    val lineStart = value.text.lastIndexOf('\n', position - 1) + 1
                    val lineEnd = value.text.indexOf('\n', position).let { if (it < 0) value.text.length else it }
                    Text(tr(Res.string.editor_position, value.text.take(position).count { it == '\n' } + 1,
                        position - lineStart + 1), color = colors.onSurfaceVariantSummary, style = typography.caption)
                    Text(value.text.substring(lineStart, lineEnd), fontFamily = FontFamily.Monospace,
                        style = typography.bodySecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val viewport = maxWidth
            val viewportHeight = maxHeight
            val vertical = rememberScrollState()
            val horizontal = rememberScrollState()
            val lines = remember(value.text) { value.text.count { it == '\n' } + 1 }
            val digits = lines.toString().length.coerceAtLeast(2)
            val gutterWidth = (digits * 7.5f * LocalDensity.current.fontScale + 14f).dp
            val lineNumbersText = remember(value.text, textLayout, wrapLines) {
                buildLineNumberText(value.text, textLayout, wrapLines)
            }
            val codePadVertical = if (compact) 6.dp else 10.dp
            val codePadHorizontal = if (compact) 8.dp else 12.dp
            Box(Modifier.width(gutterWidth).fillMaxHeight().background(semantic.codeGutterSurface))
            Box(Modifier.padding(start = gutterWidth).width(1.dp).fillMaxHeight().background(semantic.codeDivider))
            Row(
                Modifier.fillMaxSize()
                    .verticalScroll(vertical)
                    .testTag("script-editor-viewport"),
            ) {
                Text(
                    lineNumbersText,
                    Modifier.width(gutterWidth)
                        .padding(top = codePadVertical, bottom = codePadVertical, start = 4.dp, end = 6.dp)
                        .testTag("editor-line-numbers"),
                    style = style.copy(color = colors.onSurfaceVariantSummary, textAlign = TextAlign.End),
                )
                Spacer(Modifier.width(1.dp))
                val editorSizeModifier = if (wrapLines) {
                    Modifier.weight(1f)
                } else {
                    Modifier.widthIn(min = (viewport - gutterWidth - 1.dp).coerceAtLeast(48.dp))
                        .horizontalScroll(horizontal)
                }
                BasicTextField(
                    state = textState,
                    enabled = enabled,
                    textStyle = style,
                    cursorBrush = SolidColor(colors.primary),
                    outputTransformation = highlight,
                    onTextLayout = { getResult -> textLayout = getResult() },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                    modifier = editorSizeModifier
                        .heightIn(min = viewportHeight)
                        .padding(horizontal = codePadHorizontal, vertical = codePadVertical)
                        .testTag("script-editor")
                        .focusRequester(focus)
                        .onPreviewKeyEvent { event ->
                            if (!enabled || event.type != KeyEventType.KeyDown) false else {
                                val command = event.isCtrlPressed || event.isMetaPressed
                                when {
                                    command && event.key == Key.Z -> { if (event.isShiftPressed) redo() else undo(); true }
                                    command && event.key == Key.Y -> { redo(); true }
                                    command && event.key == Key.F -> { searchOpen = true; true }
                                    command && event.key == Key.S -> { onSave(); true }
                                    event.key == Key.Tab && !command && !event.isAltPressed -> {
                                        update(indentCode(field.value, event.isShiftPressed)); true
                                    }
                                    event.key == Key.Escape && searchOpen -> { searchOpen = false; true }
                                    else -> false
                                }
                            }
                        },
                )
            }
        }
        if (showCursorPosition) {
            val cursor = value.selection.end
            val line = value.text.take(cursor).count { it == '\n' } + 1
            val column = cursor - value.text.lastIndexOf('\n', cursor - 1)
            Box(Modifier.fillMaxWidth().height(1.dp).background(semantic.codeDivider))
            Row(
                Modifier.fillMaxWidth()
                    .background(semantic.codeGutterSurface)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    tr(Res.string.editor_position, line, column),
                    color = colors.onSurfaceVariantSummary,
                    style = typography.codeMeta,
                )
                Row(
                    Modifier.clip(HanppieTheme.shapes.pill)
                        .background(if (wrapLines) colors.primaryVariant else colors.surfaceContainerHigh)
                        .clickable(role = Role.Button) { wrapLines = !wrapLines }
                        .semantics { selected = wrapLines }
                        .testTag("editor-wrap-toggle")
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val wrapInk = if (wrapLines) colors.onPrimaryVariant else colors.onSurfaceVariantSummary
                    WorkbenchIcon(WorkbenchGlyph.WRAP_TEXT, wrapInk, Modifier.size(13.dp))
                    Text(
                        tr(Res.string.editor_wrap_lines),
                        style = typography.label,
                        fontWeight = if (wrapLines) FontWeight.SemiBold else FontWeight.Normal,
                        color = wrapInk,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private fun buildLineNumberText(text: String, layout: TextLayoutResult?, wrapLines: Boolean): String {
    val logicalLineCount = text.count { it == '\n' } + 1
    if (!wrapLines || layout == null || layout.layoutInput.text.length != text.length) {
        return (1..logicalLineCount).joinToString("\n")
    }
    val starts = IntArray(logicalLineCount)
    var lineIndex = 0
    starts[lineIndex++] = 0
    for (i in text.indices) {
        if (text[i] == '\n' && lineIndex < logicalLineCount) {
            starts[lineIndex++] = i + 1
        }
    }
    val visualLines = layout.lineCount.coerceAtLeast(logicalLineCount)
    val labels = Array(visualLines) { "" }
    for (i in 0 until logicalLineCount) {
        val offset = starts[i].coerceIn(0, text.length)
        val visualLine = layout.getLineForOffset(offset).coerceIn(0, visualLines - 1)
        if (labels[visualLine].isEmpty()) {
            labels[visualLine] = (i + 1).toString()
        }
    }
    return labels.joinToString("\n")
}
