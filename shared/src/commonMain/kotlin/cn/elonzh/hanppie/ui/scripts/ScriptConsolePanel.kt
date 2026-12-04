package cn.elonzh.hanppie.ui.scripts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.elonzh.hanppie.resources.Res
import cn.elonzh.hanppie.resources.run_log
import cn.elonzh.hanppie.resources.script_console_collapse
import cn.elonzh.hanppie.resources.script_console_expand
import cn.elonzh.hanppie.resources.waiting_for_script_output
import cn.elonzh.hanppie.robot.lab.ScriptRunPhase
import cn.elonzh.hanppie.ui.app.ConsoleState
import cn.elonzh.hanppie.ui.design.DesktopListScrollbar
import cn.elonzh.hanppie.ui.design.HanppieTheme
import cn.elonzh.hanppie.ui.design.WorkbenchGlyph
import cn.elonzh.hanppie.ui.design.WorkbenchIcon
import cn.elonzh.hanppie.ui.i18n.tr
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * The script console: run phase, elapsed time, and the onboard output of the current run.
 *
 * It is the same panel on every screen size; wide layouts place it beside the editor and phones put it
 * below (collapsible to a single status strip when idle so the code viewport stays spacious).
 */
@Composable
internal fun ScriptConsolePanel(
    state: ConsoleState,
    modifier: Modifier = Modifier,
    collapsed: Boolean = false,
    onToggleExpand: (() -> Unit)? = null,
) {
    val lines = state.scriptMessages
    if (collapsed) {
        val statusColor = scriptRunColor(state.scriptRunPhase)
        val expandLabel = tr(Res.string.script_console_expand)
        Card(
            modifier = modifier.fillMaxWidth()
                .heightIn(min = 44.dp)
                .testTag("script-console")
                .then(
                    if (onToggleExpand != null) Modifier.clickable(role = Role.Button, onClick = onToggleExpand)
                        .semantics { contentDescription = expandLabel }
                    else Modifier
                ),
            colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.size(8.dp).background(statusColor, HanppieTheme.shapes.pill))
                Text(
                    state.scriptStatus,
                    modifier = Modifier.testTag("script-run-status"),
                    style = HanppieTheme.typography.bodySecondary,
                    fontWeight = FontWeight.SemiBold,
                    color = statusColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "·  ${tr(Res.string.run_log)} (${lines.size})",
                    modifier = Modifier.weight(1f),
                    style = HanppieTheme.typography.caption,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (onToggleExpand != null) {
                    WorkbenchIcon(
                        WorkbenchGlyph.CHEVRON_UP,
                        MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        Modifier.size(16.dp),
                    )
                }
            }
        }
        return
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (lines.lastIndex).coerceAtLeast(0))
    var previousLineCount by remember { mutableStateOf(lines.size) }
    LaunchedEffect(lines.size) {
        if (lines.size > previousLineCount && lines.isNotEmpty()) {
            listState.animateScrollToItem(lines.lastIndex)
        }
        previousLineCount = lines.size
    }
    BoxWithConstraints(modifier) {
        // Short landscape windows keep compact spacing around the status and log.
        val tight = maxHeight < 220.dp
        Card(Modifier.fillMaxSize().testTag("script-console"),
            colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer)) {
            Column(Modifier.fillMaxSize().padding(if (tight) 10.dp else 14.dp),
                verticalArrangement = Arrangement.spacedBy(if (tight) 6.dp else 8.dp)) {
                ScriptRunStatusRow(state, tight, onToggleExpand)
                if (state.scriptRunPhase.progressing) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp))
                }
                ScriptRunLog(lines, listState, tight, Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}

@Composable
private fun ScriptRunStatusRow(state: ConsoleState, tight: Boolean, onCollapse: (() -> Unit)? = null) {
    val color = scriptRunColor(state.scriptRunPhase)
    val elapsedText = rememberScriptElapsedText(state)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(if (tight) 8.dp else 9.dp).background(color, HanppieTheme.shapes.pill))
            Spacer(Modifier.width(8.dp))
            SelectionContainer(Modifier.weight(1f)) {
                Text(
                    state.scriptStatus,
                    modifier = Modifier.heightIn(max = 80.dp).verticalScroll(rememberScrollState())
                        .testTag("script-run-status"),
                    style = if (tight) HanppieTheme.typography.bodySecondary else HanppieTheme.typography.cardTitle,
                    fontWeight = FontWeight.SemiBold,
                    color = color,
                )
            }
            elapsedText?.let {
                Text(it, style = HanppieTheme.typography.codeMeta,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
            if (onCollapse != null) {
                val collapseLabel = tr(Res.string.script_console_collapse)
                Box(
                    Modifier.size(HanppieTheme.sizes.touchTarget)
                        .testTag("script-console-collapse")
                        .clickable(role = Role.Button, onClick = onCollapse)
                        .semantics { contentDescription = collapseLabel },
                    contentAlignment = Alignment.Center,
                ) {
                    WorkbenchIcon(WorkbenchGlyph.CHEVRON_DOWN, MiuixTheme.colorScheme.onSurfaceVariantSummary, Modifier.size(16.dp))
                }
            }
        }
        if (tight) return@Column
        state.scriptTitle?.let {
            Text(it, style = HanppieTheme.typography.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ScriptRunLog(
    lines: List<String>,
    listState: LazyListState,
    tight: Boolean,
    modifier: Modifier,
) {
    Column(modifier.testTag("script-run-log")) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr(Res.string.run_log), Modifier.weight(1f),
                style = if (tight) HanppieTheme.typography.bodySecondary else HanppieTheme.typography.cardTitle,
                fontWeight = FontWeight.SemiBold)
            Text(lines.size.toString(), style = HanppieTheme.typography.caption, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        Spacer(Modifier.height(if (tight) 6.dp else 8.dp))
        if (lines.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(tr(Res.string.waiting_for_script_output), style = HanppieTheme.typography.caption,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        } else {
            Box(Modifier.weight(1f)) {
                SelectionContainer(Modifier.fillMaxSize().padding(end = 12.dp)) {
                    LazyColumn(Modifier.fillMaxSize(), state = listState,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(lines) { line ->
                            val isError = isTracebackOrErrorLine(line)
                            Text(
                                text = line,
                                modifier = Modifier.fillMaxWidth(),
                                style = HanppieTheme.typography.codeCompact,
                                fontFamily = FontFamily.Monospace,
                                color = if (isError) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                DesktopListScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }
}

internal fun isTracebackOrErrorLine(line: String): Boolean {
    val trimmed = line.trim()
    return line.startsWith("Traceback") ||
            line.startsWith("  File ") ||
            trimmed.startsWith("File \"") ||
            trimmed.startsWith("File '<") ||
            trimmed.contains("Exception:") ||
            trimmed.contains("Error:") ||
            trimmed.endsWith("Error") ||
            trimmed.endsWith("Exception") ||
            trimmed == "FAILED" ||
            trimmed == "脚本运行失败" ||
            trimmed == "Script run failed"
}

/** Ticking elapsed run time, shared by the console panel and the global run bar. */
@Composable
internal fun rememberScriptElapsedText(state: ConsoleState): String? {
    var now by remember { mutableStateOf(kotlin.time.Clock.System.now().toEpochMilliseconds()) }
    LaunchedEffect(state.scriptRunPhase.active, state.scriptStartedAtEpochMillis) {
        while (state.scriptRunPhase.active) {
            delay(1_000)
            now = kotlin.time.Clock.System.now().toEpochMilliseconds()
        }
    }
    val elapsed = state.scriptStartedAtEpochMillis?.let { ((now - it).coerceAtLeast(0) / 1_000) }
    return elapsed?.let { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" }
}

@Composable
internal fun scriptRunColor(phase: ScriptRunPhase) = when (phase) {
    ScriptRunPhase.COMPLETED -> HanppieTheme.colors.success
    ScriptRunPhase.FAILED, ScriptRunPhase.UNKNOWN, ScriptRunPhase.STOP_UNCONFIRMED -> MiuixTheme.colorScheme.error
    else -> MiuixTheme.colorScheme.primary
}
