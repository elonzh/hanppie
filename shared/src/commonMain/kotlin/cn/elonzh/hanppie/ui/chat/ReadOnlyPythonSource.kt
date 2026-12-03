package cn.elonzh.hanppie.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import cn.elonzh.hanppie.agent.runtime.ScriptPreviewInfo
import cn.elonzh.hanppie.resources.Res
import cn.elonzh.hanppie.resources.chat_preview_audio
import cn.elonzh.hanppie.ui.code.rememberPythonHighlight
import cn.elonzh.hanppie.ui.design.HanppieTheme
import cn.elonzh.hanppie.ui.i18n.tr
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ReadOnlyPythonSource(source: String, modifier: Modifier = Modifier, info: ScriptPreviewInfo? = null) {
    val highlighter = rememberPythonHighlight()
    val highlighted = remember(source, highlighter) { highlighter.filter(AnnotatedString(source)).text }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (info != null) {
            BasicText(info.name, style = HanppieTheme.typography.cardTitle.copy(color = MiuixTheme.colorScheme.onSurface))
            for (clip in info.audio) {
                BasicText(tr(Res.string.chat_preview_audio, clip.slot, clip.name, clip.durationMillis),
                    style = HanppieTheme.typography.caption.copy(color = MiuixTheme.colorScheme.onSurfaceVariantSummary))
            }
        }
        Box(Modifier.fillMaxWidth().background(MiuixTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(10.dp))
            .horizontalScroll(rememberScrollState()).padding(10.dp)) {
            SelectionContainer {
                BasicText(highlighted, Modifier.testTag("chat-python-source"), softWrap = false,
                    style = HanppieTheme.typography.code.copy(color = MiuixTheme.colorScheme.onSurface))
            }
        }
    }
}
