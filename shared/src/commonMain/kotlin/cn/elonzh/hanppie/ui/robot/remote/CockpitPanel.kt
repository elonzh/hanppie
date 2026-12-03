package cn.elonzh.hanppie.ui.robot.remote

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.elonzh.hanppie.resources.Res
import cn.elonzh.hanppie.resources.close
import cn.elonzh.hanppie.ui.design.GraphiteOrangeDarkColors
import cn.elonzh.hanppie.ui.design.HanppieDesignTokens
import cn.elonzh.hanppie.ui.design.WorkbenchGlyph
import cn.elonzh.hanppie.ui.i18n.tr
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Keeps secondary cockpit actions in the same window as the live video and controls. */
@Composable
internal fun CockpitPanel(title: String, modifier: Modifier = Modifier, onClose: (() -> Unit)? = null, closeTag: String? = null,
    content: @Composable ColumnScope.() -> Unit) {
    MiuixTheme(colors = GraphiteOrangeDarkColors, textStyles = MiuixTheme.textStyles) {
        CompositionLocalProvider(LocalContentColor provides HanppieDesignTokens.RemoteHudContent) {
            Column(modifier.widthIn(max = 360.dp)
                .background(HanppieDesignTokens.RemoteHudSurface.copy(alpha = .97f), RoundedCornerShape(14.dp))
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f).padding(vertical = 6.dp), fontSize = 15.sp)
                    onClose?.let { HudIconButton(tr(Res.string.close), WorkbenchGlyph.CLOSE,
                        modifier = closeTag?.let { tag -> Modifier.testTag(tag) } ?: Modifier, action = it) }
                }
                content()
            }
        }
    }
}
