package cn.elonzh.hanppie.ui.design

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Unified single-row header across workbench pages and subpages.
 * Keeps navigation back actions, single-line titles, and trailing controls aligned on one axis.
 */
@Composable
internal fun WorkbenchTopBar(
    title: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    dense: Boolean = false,
    onBack: (() -> Unit)? = null,
    backLabel: String = "",
    backEnabled: Boolean = true,
    backTag: String? = null,
    titleTrailing: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val barHeight = HanppieTheme.sizes.topBarHeight(compact = compact, dense = dense)
    val typography = HanppieTheme.typography
    val titleStyle = when {
        onBack == null && !compact && !dense -> typography.pageTitleExpanded
        onBack == null -> typography.pageTitleCompact
        !compact && !dense -> typography.subPageTitleExpanded
        else -> typography.subPageTitleCompact
    }
    Row(
        modifier = modifier.fillMaxWidth().height(barHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            WorkbenchIconButton(
                label = backLabel,
                glyph = WorkbenchGlyph.BACK,
                onClick = onBack,
                enabled = backEnabled,
                quiet = true,
                tag = backTag,
            )
            Spacer(Modifier.width(2.dp))
        }
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                modifier = Modifier.weight(1f, fill = false),
                style = titleStyle,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            titleTrailing?.invoke()
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            content = actions,
        )
    }
}
