package cn.elonzh.hanppie.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.app.HanppieBuildInfo
import cn.elonzh.hanppie.ui.app.getPlatformBuildInfo
import cn.elonzh.hanppie.ui.design.HanppieDesignTokens
import cn.elonzh.hanppie.ui.design.HanppieTheme
import cn.elonzh.hanppie.ui.design.WorkbenchGlyph
import cn.elonzh.hanppie.ui.design.WorkbenchIcon
import cn.elonzh.hanppie.ui.design.plainTextClipEntry
import cn.elonzh.hanppie.ui.i18n.tr
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun AboutSettingsContent(
    modifier: Modifier = Modifier,
    buildInfo: HanppieBuildInfo = remember { getPlatformBuildInfo() },
    onGuide: (() -> Unit)? = null,
    onDiagnostics: (() -> Unit)? = null,
) {
    val uriHandler = LocalUriHandler.current
    val clipboard = LocalClipboard.current
    val coroutineScope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxWidth().testTag("about-settings-content"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (onGuide != null || onDiagnostics != null) {
            Card(
                modifier = Modifier.fillMaxWidth().clip(HanppieTheme.shapes.card),
                colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    if (onGuide != null) {
                        AboutEntryRow(
                            title = tr(Res.string.guide_title),
                            summary = tr(Res.string.about_guide_summary),
                            glyph = WorkbenchGlyph.GUIDE,
                            tag = "about-user-guide",
                            onClick = onGuide,
                        )
                    }
                    if (onGuide != null && onDiagnostics != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .height(1.dp)
                                .background(MiuixTheme.colorScheme.dividerLine.copy(alpha = 0.5f)),
                        )
                    }
                    if (onDiagnostics != null) {
                        AboutEntryRow(
                            title = tr(Res.string.debug),
                            summary = tr(Res.string.about_diagnostics_summary),
                            glyph = WorkbenchGlyph.ACTIVITY,
                            tag = "about-diagnostics",
                            onClick = onDiagnostics,
                        )
                    }
                }
            }
        }
        // 1. Hero Brand Card
        Card(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(HanppieDesignTokens.CardRadius)),
            colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Image(
                    painter = painterResource(Res.drawable.hanppie_app_icon),
                    contentDescription = null,
                    modifier = Modifier
                        .size(76.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .border(1.dp, MiuixTheme.colorScheme.outline.copy(alpha = 0.2f), RoundedCornerShape(20.dp)),
                )

                Text(
                    text = buildInfo.appName,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = MiuixTheme.colorScheme.onSurface,
                )

                Text(
                    text = tr(Res.string.about_subtitle),
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    textAlign = TextAlign.Center,
                )

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(MiuixTheme.colorScheme.secondaryContainer)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "v${buildInfo.versionName}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = cn.elonzh.hanppie.ui.design.HanppieTheme.colors.accentText,
                    )
                }
            }
        }

        // 2. Build & System Info Card
        Card(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(HanppieDesignTokens.CardRadius)),
            colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = tr(Res.string.about_build_info),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                )

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AboutInfoRow(label = tr(Res.string.about_app_version), value = "v${buildInfo.versionName}")
                    AboutInfoRow(label = tr(Res.string.about_platform), value = buildInfo.platformName)
                    AboutInfoRow(label = tr(Res.string.about_runtime), value = buildInfo.runtimeVersion)
                    AboutInfoRow(label = tr(Res.string.about_framework), value = buildInfo.frameworkVersion)
                    AboutInfoRow(label = tr(Res.string.about_protocol), value = buildInfo.protocols)
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(MiuixTheme.colorScheme.dividerLine.copy(alpha = 0.4f)),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Button(
                        onClick = {
                            val report = buildInfo.formatDiagnosticReport()
                            copied = true
                            coroutineScope.launch {
                                clipboard.setClipEntry(plainTextClipEntry(report))
                                delay(2500)
                                copied = false
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("copy-diagnostic-info"),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            WorkbenchIcon(WorkbenchGlyph.COPY, MiuixTheme.colorScheme.onSurface, Modifier.size(16.dp))
                            Text(tr(Res.string.about_copy_system_info), fontSize = 13.sp)
                        }
                    }

                    AnimatedVisibility(
                        visible = copied,
                        enter = fadeIn(),
                        exit = fadeOut(),
                    ) {
                        Text(
                            text = tr(Res.string.about_info_copied),
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }

        // 3. Project & Open Source Card
        Card(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(HanppieDesignTokens.CardRadius)),
            colors = CardDefaults.defaultColors(color = MiuixTheme.colorScheme.surfaceContainer),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = tr(Res.string.about_project_info),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                )

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // Clickable repository link
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.Button) {
                                try {
                                    uriHandler.openUri(buildInfo.repositoryUrl)
                                } catch (_: Throwable) {
                                    val url = buildInfo.repositoryUrl
                                    coroutineScope.launch { clipboard.setClipEntry(plainTextClipEntry(url)) }
                                }
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = tr(Res.string.about_repository),
                            fontSize = 13.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "GitHub",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.primary,
                            )
                            WorkbenchIcon(WorkbenchGlyph.OPEN, MiuixTheme.colorScheme.primary, Modifier.size(14.dp))
                        }
                    }

                    AboutInfoRow(label = tr(Res.string.about_license), value = buildInfo.license)
                    AboutInfoRow(label = tr(Res.string.about_developer), value = "elonzh")
                }
            }
        }

        // 4. Footer
        Text(
            text = tr(Res.string.about_release_license, buildInfo.copyright, buildInfo.license),
            fontSize = 11.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp),
        )
    }
}

@Composable
private fun AboutEntryRow(
    title: String,
    summary: String,
    glyph: WorkbenchGlyph,
    tag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .testTag(tag)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        WorkbenchIcon(glyph, MiuixTheme.colorScheme.onSurfaceVariantActions, Modifier.size(20.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = HanppieTheme.typography.cardTitle, color = MiuixTheme.colorScheme.onSurface)
            Text(
                summary,
                style = HanppieTheme.typography.caption,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        WorkbenchIcon(WorkbenchGlyph.CHEVRON_RIGHT, MiuixTheme.colorScheme.onSurfaceVariantSummary, Modifier.size(18.dp))
    }
}

@Composable
private fun AboutInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = HanppieTheme.typography.bodySecondary,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Text(
            text = value,
            style = HanppieTheme.typography.bodySecondary,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 16.dp),
        )
    }
}
