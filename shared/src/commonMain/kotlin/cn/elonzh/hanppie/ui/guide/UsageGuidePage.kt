package cn.elonzh.hanppie.ui.guide

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.design.HanppieTheme
import cn.elonzh.hanppie.ui.design.WorkbenchGlyph
import cn.elonzh.hanppie.ui.design.WorkbenchIcon
import cn.elonzh.hanppie.ui.design.WorkbenchIconButton
import cn.elonzh.hanppie.ui.design.WorkbenchTopBar
import cn.elonzh.hanppie.ui.i18n.tr
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** The app navigation entry owns topic/step; reading and replay never mark device work complete. */
@Composable
internal fun UsageGuidePage(
    topic: GuideTopic?, stepIndex: Int, modifier: Modifier = Modifier,
    onBack: () -> Unit, onSelect: (GuideTopic?) -> Unit,
    onStep: (Int) -> Unit, onOpen: (GuideDestination) -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val typography = HanppieTheme.typography
    Column(modifier.fillMaxSize().testTag("usage-guide-page"), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            WorkbenchTopBar(
                title = tr(topic?.title ?: Res.string.guide_title),
                compact = true,
                onBack = { if (topic == null) onBack() else onSelect(null) },
                backLabel = tr(if (topic == null) Res.string.back else Res.string.guide_index),
                backTag = "usage-guide-back",
                actions = {
                    if (topic != null && stepIndex > 0) {
                        WorkbenchIconButton(tr(Res.string.guide_restart), WorkbenchGlyph.REFRESH,
                            { onStep(0) }, quiet = true, tag = "usage-guide-restart")
                    }
                },
            )
            key(topic, stepIndex) {
                val scroll = rememberScrollState()
                val scope = rememberCoroutineScope()
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val fullBodyHeight = with(LocalDensity.current) { maxHeight.roundToPx() }
                    // Measuring against the full viewport prevents the hint from creating its own overflow.
                    val overflowsBody = scroll.maxValue.toLong() + scroll.viewportSize > fullBodyHeight
                    Column(Modifier.fillMaxSize()) {
                        Column(
                            Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).testTag("usage-guide-body"),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            if (topic == null) {
                                Text(
                                    tr(Res.string.guide_intro),
                                    style = typography.body.copy(lineHeight = 22.sp),
                                    color = colors.onSurfaceVariantSummary,
                                )
                                Button(
                                    { onSelect(GuideTopic.FIRST_CONNECTION) },
                                    Modifier.fillMaxWidth().heightIn(min = 52.dp)
                                        .testTag("usage-guide-topic-FIRST_CONNECTION"),
                                    colors = ButtonDefaults.buttonColorsPrimary(),
                                ) {
                                    Text(tr(Res.string.guide_start))
                                }
                                Card(
                                    modifier = Modifier.fillMaxWidth().clip(HanppieTheme.shapes.card),
                                    colors = CardDefaults.defaultColors(color = colors.surfaceContainer),
                                ) {
                                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                        val items = GuideTopic.entries.filter { it != GuideTopic.FIRST_CONNECTION }
                                        items.forEachIndexed { idx, item ->
                                            if (idx > 0) {
                                                Box(
                                                    Modifier.fillMaxWidth()
                                                        .padding(horizontal = 16.dp)
                                                        .height(1.dp)
                                                        .background(colors.dividerLine.copy(alpha = 0.45f)),
                                                )
                                            }
                                            Row(
                                                Modifier.fillMaxWidth()
                                                    .heightIn(min = 58.dp)
                                                    .testTag("usage-guide-topic-${item.name}")
                                                    .clickable(role = Role.Button) { onSelect(item) }
                                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            ) {
                                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                    Text(tr(item.title), style = typography.cardTitle, color = colors.onSurface)
                                                    Text(
                                                        tr(item.summary),
                                                        style = typography.bodySecondary,
                                                        color = colors.onSurfaceVariantSummary,
                                                    )
                                                }
                                                WorkbenchIcon(WorkbenchGlyph.CHEVRON_RIGHT, colors.onSurfaceVariantSummary, Modifier.size(18.dp))
                                            }
                                        }
                                    }
                                }
                            } else {
                                val step = topic.steps[stepIndex]
                                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        tr(Res.string.guide_progress, stepIndex + 1, topic.steps.size),
                                        Modifier.testTag("usage-guide-progress"),
                                        style = typography.caption,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.onSurfaceVariantSummary,
                                    )
                                    if (topic.steps.size > 1) {
                                        LinearProgressIndicator(
                                            progress = (stepIndex + 1).toFloat() / topic.steps.size.toFloat(),
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                                Card(
                                    modifier = Modifier.fillMaxWidth().clip(HanppieTheme.shapes.card),
                                    colors = CardDefaults.defaultColors(color = colors.surfaceContainer),
                                ) {
                                    Column(
                                        Modifier.fillMaxWidth().padding(18.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Text(
                                            tr(step.title),
                                            Modifier.testTag("usage-guide-step-title"),
                                            style = typography.subPageTitleCompact,
                                            color = colors.onSurface,
                                        )
                                        Text(
                                            tr(step.body),
                                            Modifier.testTag("usage-guide-step-text"),
                                            style = typography.body.copy(lineHeight = 22.sp),
                                            color = colors.onSurface,
                                        )
                                    }
                                }
                                step.destination?.let { target ->
                                    Button(
                                        { onOpen(target) },
                                        Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("usage-guide-open-${target.name}"),
                                    ) {
                                        Text(tr(target.label))
                                    }
                                }
                            }
                        }
                        if (topic != null && overflowsBody && scroll.canScrollForward) {
                            Spacer(Modifier.height(8.dp))
                            Button(
                                { scope.launch { scroll.animateScrollTo(scroll.maxValue) } },
                                Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("usage-guide-more"),
                            ) {
                                Text(tr(Res.string.guide_continue_reading))
                                Spacer(Modifier.width(8.dp))
                                WorkbenchIcon(WorkbenchGlyph.ARROW_DOWN, colors.onSurface)
                            }
                        }
                    }
                }
            }
            if (topic != null) Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    { onStep(stepIndex - 1) },
                    Modifier.weight(1f).heightIn(min = 48.dp).testTag("usage-guide-previous"),
                    enabled = stepIndex > 0,
                ) {
                    Text(tr(Res.string.guide_previous))
                }
                Button(
                    { if (stepIndex + 1 < topic.steps.size) onStep(stepIndex + 1) else onSelect(null) },
                    Modifier.weight(1f).heightIn(min = 48.dp).testTag("usage-guide-next"),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) {
                    Text(tr(if (stepIndex + 1 < topic.steps.size) Res.string.guide_next else Res.string.guide_index))
                }
            }
        }
    }
}
