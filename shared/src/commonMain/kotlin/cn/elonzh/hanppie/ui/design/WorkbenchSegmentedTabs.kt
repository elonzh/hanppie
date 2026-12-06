package cn.elonzh.hanppie.ui.design

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Shared Graphite Orange segmented switcher over Miuix's visual tokens.
 *
 * Uses a recessed card track with an animated sliding active pill so selected vs. unselected
 * tabs are immediately distinguishable without bordered boxes, while keeping every tab's
 * interactive hit area at least 48dp tall for touch and keyboard accessibility.
 */
@Composable
internal fun WorkbenchSegmentedTabs(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    minTabWidth: Dp = 76.dp,
    maxWidth: Dp = Dp.Unspecified,
    tabTags: List<String> = emptyList(),
) {
    if (tabs.isEmpty()) return
    val colors = MiuixTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale
    val safeSelected = selectedIndex.coerceIn(0, tabs.lastIndex)
    val trackHeight = 40.dp
    val trackPadding = 3.dp
    val outerShape = RoundedCornerShape(14.dp)
    val pillShape = RoundedCornerShape(11.dp)
    val scaledMinTabWidth = minTabWidth * fontScale.coerceAtLeast(1f)
    val widthConstrained = if (maxWidth != Dp.Unspecified) {
        modifier.widthIn(max = maxWidth * fontScale.coerceAtLeast(1f)).fillMaxWidth()
    } else {
        modifier.fillMaxWidth()
    }

    BoxWithConstraints(
        modifier = widthConstrained
            .height(HanppieTheme.sizes.touchTarget)
            .selectableGroup()
            .semantics { collectionInfo = CollectionInfo(rowCount = 1, columnCount = tabs.size) },
        contentAlignment = Alignment.CenterStart,
    ) {
        val availableWidth = this.maxWidth
        val requiredWidth = scaledMinTabWidth * tabs.size + trackPadding * 2
        val scrollable = requiredWidth > availableWidth
        val contentWidth = if (scrollable) requiredWidth else availableWidth
        val innerWidth = (contentWidth - trackPadding * 2).coerceAtLeast(0.dp)
        val tabWidth = innerWidth / tabs.size
        val indicatorOffset by animateDpAsState(
            targetValue = tabWidth * safeSelected,
            animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
            label = "segmented-tab-indicator",
        )
        val scrollModifier = if (scrollable) Modifier.horizontalScroll(rememberScrollState()) else Modifier

        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(scrollModifier),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                modifier = Modifier
                    .width(contentWidth)
                    .fillMaxHeight(),
                contentAlignment = Alignment.CenterStart,
            ) {
                // Visual track centered inside the 48dp accessible hit area.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(trackHeight)
                        .clip(outerShape)
                        .background(colors.surfaceContainer)
                        .border(1.dp, colors.dividerLine.copy(alpha = 0.6f), outerShape)
                        .padding(trackPadding),
                ) {
                    Box(
                        modifier = Modifier
                            .offset(x = indicatorOffset)
                            .width(tabWidth)
                            .fillMaxHeight()
                            .clip(pillShape)
                            .background(colors.primaryVariant),
                    )
                }

                // Interactive 48dp-tall tab slots aligned with the track cells.
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = trackPadding),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    tabs.forEachIndexed { index, label ->
                        val isSelected = index == safeSelected
                        val textColor by animateColorAsState(
                            targetValue = if (isSelected) colors.onPrimaryVariant else colors.onSurfaceVariantSummary,
                            animationSpec = tween(durationMillis = 160),
                            label = "segmented-tab-text",
                        )
                        val tagModifier = tabTags.getOrNull(index)?.let { Modifier.testTag(it) } ?: Modifier
                        Box(
                            modifier = Modifier
                                .width(tabWidth)
                                .fillMaxHeight()
                                .then(tagModifier)
                                .clip(pillShape)
                                .selectable(
                                    selected = isSelected,
                                    onClick = { onSelect(index) },
                                    role = Role.Tab,
                                )
                                .semantics {
                                    collectionItemInfo = CollectionItemInfo(
                                        rowIndex = 0,
                                        rowSpan = 1,
                                        columnIndex = index,
                                        columnSpan = 1,
                                    )
                                }
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                style = HanppieTheme.typography.body,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = textColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
