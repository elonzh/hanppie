package cn.elonzh.hanppie.ui.robot.remote

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.elonzh.hanppie.resources.Res
import cn.elonzh.hanppie.resources.close
import cn.elonzh.hanppie.ui.design.GraphiteOrangeDarkColors
import cn.elonzh.hanppie.ui.design.HanppieDesignTokens
import cn.elonzh.hanppie.ui.design.WorkbenchGlyph
import cn.elonzh.hanppie.ui.design.WorkbenchIcon
import cn.elonzh.hanppie.ui.i18n.tr
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Keeps secondary cockpit actions in a compact glass popover anchored to the top bar. */
@Composable
internal fun CockpitPanel(
    title: String? = null,
    modifier: Modifier = Modifier,
    minWidth: Dp = 188.dp,
    maxWidth: Dp = 264.dp,
    onClose: (() -> Unit)? = null,
    closeTag: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(HanppieDesignTokens.RemoteHudPanelRadius)
    val hasHeader = title != null || onClose != null
    MiuixTheme(colors = GraphiteOrangeDarkColors, textStyles = MiuixTheme.textStyles) {
        CompositionLocalProvider(LocalContentColor provides HanppieDesignTokens.RemoteHudContent) {
            Column(
                modifier
                    .widthIn(min = minWidth, max = maxWidth)
                    .width(maxWidth)
                    .clip(shape)
                    .background(HanppieDesignTokens.RemoteHudSurface.copy(alpha = HanppieDesignTokens.RemoteHudPanelAlpha), shape)
                    .border(1.dp, HanppieDesignTokens.RemoteHudPanelBorder, shape)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .padding(horizontal = if (hasHeader) 10.dp else 8.dp, vertical = if (hasHeader) 6.dp else 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (hasHeader) Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        title.orEmpty(),
                        Modifier.weight(1f).padding(start = 2.dp),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    onClose?.let { close ->
                        Box(
                            Modifier
                                .size(HanppieDesignTokens.TouchTarget)
                                .then(closeTag?.let { tag -> Modifier.testTag(tag) } ?: Modifier)
                                .clickable(role = Role.Button, onClick = close)
                                .semantics {
                                    role = Role.Button
                                    contentDescription = tr(Res.string.close)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier
                                    .size(32.dp)
                                    .background(Color.White.copy(alpha = 0.09f), RoundedCornerShape(16.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                WorkbenchIcon(WorkbenchGlyph.CLOSE, HanppieDesignTokens.RemoteHudContent, Modifier.size(16.dp))
                            }
                        }
                    }
                }
                content()
            }
        }
    }
}

/** Uniform compact menu action row inside cockpit popovers (48dp touch height, 40dp visual pill). */
@Composable
internal fun CockpitMenuRow(
    label: String,
    enabled: Boolean,
    tag: String,
    glyph: WorkbenchGlyph? = null,
    description: String = label,
    selected: Boolean = false,
    trailing: WorkbenchGlyph? = null,
    modifier: Modifier = Modifier,
    action: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val visualHeight = HanppieDesignTokens.RemoteHudVisualHeight
    val ink = when {
        !enabled -> HanppieDesignTokens.RemoteHudMuted.copy(alpha = 0.6f)
        selected -> colors.onPrimary
        else -> HanppieDesignTokens.RemoteHudContent
    }
    val fill = when {
        selected -> colors.primary.copy(alpha = if (enabled) 0.85f else 0.4f)
        enabled -> Color.White.copy(alpha = 0.08f)
        else -> Color.White.copy(alpha = 0.04f)
    }
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = HanppieDesignTokens.TouchTarget)
            .testTag(tag)
            .semantics {
                role = Role.Button
                contentDescription = description
                if (!enabled) disabled()
            }
            .clickable(enabled = enabled, role = Role.Button, onClick = action)
            .drawBehind {
                val h = visualHeight.toPx().coerceAtMost(size.height)
                val vInset = ((size.height - h) / 2f).coerceAtLeast(0f)
                drawRoundRect(
                    fill,
                    topLeft = Offset(0f, vInset),
                    size = Size(size.width, h),
                    cornerRadius = CornerRadius(12.dp.toPx()),
                )
            }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        glyph?.let { WorkbenchIcon(it, ink, Modifier.size(18.dp)) }
        Text(
            label,
            Modifier.weight(1f),
            color = ink,
            fontSize = 13.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        trailing?.let { WorkbenchIcon(it, ink.copy(alpha = 0.7f), Modifier.size(16.dp)) }
    }
}

/** Compact pill button inside cockpit popovers and top HUD notices (48dp touch height, 36dp visual pill). */
@Composable
internal fun CockpitPillButton(
    label: String,
    enabled: Boolean,
    tag: String,
    description: String = label,
    selected: Boolean = false,
    danger: Boolean = false,
    modifier: Modifier = Modifier,
    action: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val fill = when {
        danger -> HanppieDesignTokens.RemoteHudDanger.copy(alpha = if (enabled) 0.24f else 0.12f)
        selected -> colors.primary.copy(alpha = if (enabled) 0.85f else 0.4f)
        else -> Color.White.copy(alpha = if (enabled) 0.11f else 0.05f)
    }
    val ink = when {
        !enabled -> HanppieDesignTokens.RemoteHudMuted.copy(alpha = 0.6f)
        danger -> HanppieDesignTokens.RemoteHudDanger
        selected -> colors.onPrimary
        else -> HanppieDesignTokens.RemoteHudContent
    }
    Box(
        modifier
            .heightIn(min = HanppieDesignTokens.TouchTarget)
            .testTag(tag)
            .semantics {
                role = Role.Button
                contentDescription = description
                if (!enabled) disabled()
            }
            .clickable(enabled = enabled, role = Role.Button, onClick = action)
            .drawBehind {
                val h = 36.dp.toPx().coerceAtMost(size.height)
                val vInset = ((size.height - h) / 2f).coerceAtLeast(0f)
                val corner = CornerRadius(10.dp.toPx())
                drawRoundRect(fill, topLeft = Offset(0f, vInset), size = Size(size.width, h), cornerRadius = corner)
                if (danger) {
                    drawRoundRect(
                        HanppieDesignTokens.RemoteHudDanger.copy(alpha = 0.45f),
                        topLeft = Offset(0f, vInset),
                        size = Size(size.width, h),
                        cornerRadius = corner,
                        style = Stroke(1.dp.toPx()),
                    )
                }
            }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = ink, fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 2)
    }
}

/** Shared glass pill container for the fixed top-center HUD notification slot. */
@Composable
internal fun HudNoticePill(
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    val border = if (danger) HanppieDesignTokens.RemoteHudDanger.copy(alpha = 0.5f)
        else HanppieDesignTokens.RemoteHudBorder
    Row(
        modifier
            .clip(shape)
            .background(HanppieDesignTokens.RemoteHudSurface.copy(alpha = 0.82f), shape)
            .border(1.dp, border, shape)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}
