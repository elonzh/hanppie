package cn.elonzh.hanppie.ui.guide

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.app.PlatformBackHandler
import cn.elonzh.hanppie.ui.design.*
import cn.elonzh.hanppie.ui.i18n.tr
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Software reference manual: browse chapters on narrow screens or side-by-side on wide screens. */
@Composable
internal fun UsageGuidePage(
    topic: GuideTopic?,
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
    onSelect: (GuideTopic?) -> Unit,
    onOpen: (GuideDestination) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val typography = HanppieTheme.typography

    BoxWithConstraints(modifier.fillMaxSize().testTag("usage-guide-page")) {
        val fontScale = LocalDensity.current.fontScale
        val wide = maxWidth >= 720.dp * fontScale
        val activeTopic = topic ?: if (wide) GuideTopic.entries.first() else null
        val narrowTopic = if (!wide) topic else null
        val narrowChapter = narrowTopic != null
        PlatformBackHandler(narrowChapter) { onSelect(null) }

        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            WorkbenchTopBar(
                title = tr(narrowTopic?.title ?: Res.string.guide_title),
                compact = true,
                onBack = { if (narrowChapter) onSelect(null) else onBack() },
                backLabel = tr(if (narrowChapter) Res.string.guide_index else Res.string.back),
                backTag = "usage-guide-back",
            )

            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (wide || topic == null) {
                    val tocWidth = (260.dp * fontScale).coerceAtMost(this@BoxWithConstraints.maxWidth * 0.38f)
                    Column(
                        modifier = (if (wide) Modifier.width(tocWidth) else Modifier.fillMaxWidth())
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (!wide) {
                            Text(
                                tr(Res.string.guide_intro),
                                style = typography.bodySecondary,
                                color = colors.onSurfaceVariantSummary,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                        Card(
                            modifier = Modifier.fillMaxWidth().clip(HanppieTheme.shapes.card),
                            colors = CardDefaults.defaultColors(color = colors.surfaceContainer),
                        ) {
                            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                GuideTopic.entries.forEachIndexed { idx, item ->
                                    if (idx > 0) {
                                        Box(
                                            Modifier.fillMaxWidth()
                                                .padding(horizontal = 16.dp)
                                                .height(1.dp)
                                                .background(colors.dividerLine.copy(alpha = 0.45f)),
                                        )
                                    }
                                    val isSelected = wide && activeTopic == item
                                    Row(
                                        Modifier.fillMaxWidth()
                                            .heightIn(min = 58.dp)
                                            .background(if (isSelected) colors.primaryVariant else androidx.compose.ui.graphics.Color.Transparent)
                                            .testTag("usage-guide-topic-${item.name}")
                                            .semantics { selected = isSelected }
                                            .clickable(role = Role.Button) { onSelect(item) }
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Box(
                                            Modifier.size(34.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(
                                                    if (isSelected) colors.primary.copy(alpha = 0.16f)
                                                    else colors.surfaceContainerHigh,
                                                ),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            WorkbenchIcon(
                                                item.glyph,
                                                if (isSelected) colors.onPrimaryVariant else colors.onSurfaceVariantActions,
                                                Modifier.size(18.dp),
                                            )
                                        }
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                tr(item.title),
                                                style = typography.cardTitle,
                                                color = if (isSelected) colors.onPrimaryVariant else colors.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                tr(item.summary),
                                                style = typography.caption,
                                                color = if (isSelected) colors.onPrimaryVariant.copy(alpha = 0.85f)
                                                else colors.onSurfaceVariantSummary,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        if (!wide) {
                                            WorkbenchIcon(
                                                WorkbenchGlyph.CHEVRON_RIGHT,
                                                colors.onSurfaceVariantSummary,
                                                Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (activeTopic != null) {
                    key(activeTopic) {
                        Column(
                            modifier = Modifier.weight(1f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState())
                                .testTag("usage-guide-body")
                                .padding(bottom = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Column(
                                Modifier.widthIn(max = HanppieDesignTokens.SettingsFormMaxWidth).fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (wide) {
                                    Column(
                                        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            tr(activeTopic.title),
                                            Modifier.testTag("usage-guide-chapter-title"),
                                            style = typography.subPageTitleExpanded,
                                            color = colors.onSurface,
                                        )
                                        Text(
                                            tr(activeTopic.summary),
                                            style = typography.bodySecondary,
                                            color = colors.onSurfaceVariantSummary,
                                        )
                                    }
                                }
                                activeTopic.sections.forEachIndexed { index, section ->
                                    Card(
                                        modifier = Modifier.fillMaxWidth().clip(HanppieTheme.shapes.card),
                                        colors = CardDefaults.defaultColors(color = colors.surfaceContainer),
                                    ) {
                                        Column(
                                            Modifier.fillMaxWidth().padding(16.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Text(
                                                tr(section.title),
                                                Modifier.testTag("usage-guide-section-title-$index"),
                                                style = typography.sectionTitle,
                                                color = colors.onSurface,
                                            )
                                            Text(
                                                tr(section.body),
                                                Modifier.testTag("usage-guide-section-body-$index"),
                                                style = typography.body.copy(lineHeight = 22.sp),
                                                color = colors.onSurfaceVariantSummary,
                                            )
                                            section.destination?.let { target ->
                                                Spacer(Modifier.height(2.dp))
                                                Button(
                                                    onClick = { onOpen(target) },
                                                    modifier = Modifier.heightIn(min = 48.dp)
                                                        .testTag("usage-guide-open-${target.name}"),
                                                ) {
                                                    Text(tr(target.label), fontWeight = FontWeight.Medium)
                                                    Spacer(Modifier.width(6.dp))
                                                    WorkbenchIcon(WorkbenchGlyph.CHEVRON_RIGHT, colors.onSecondary, Modifier.size(16.dp))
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
        }
    }
}
