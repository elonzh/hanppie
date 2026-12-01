package cn.elonzh.hanppie.ui.robot.device

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.app.ConsoleState
import cn.elonzh.hanppie.ui.design.HanppieTheme
import cn.elonzh.hanppie.ui.design.WorkbenchGlyph
import cn.elonzh.hanppie.ui.design.WorkbenchIcon
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.settings.ConnectionMode
import org.jetbrains.compose.resources.painterResource
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ConnectionStatusChip(
    state: ConsoleState,
    contentColor: Color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    sceneStyle: Boolean = false,
    connectionMode: ConnectionMode = ConnectionMode.UNKNOWN,
    onClick: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val semantic = HanppieTheme.colors
    val label = when {
        state.connected -> state.battery?.let { "$it%" } ?: tr(Res.string.connected)
        state.connecting -> tr(Res.string.connecting)
        else -> tr(Res.string.disconnected)
    }
    val indicator = when {
        state.connected -> semantic.success
        state.connecting -> colors.primary
        else -> semantic.neutralStatus
    }
    val status = if (state.connected) listOfNotNull(tr(Res.string.connected),
        state.battery?.let { "${tr(Res.string.battery)} $it%" }).joinToString(" · ") else label
    val description = "${tr(Res.string.connection_details)} · $status"
    val pillBackground = if (sceneStyle) semantic.sceneGlass else colors.surfaceContainerHigh
    val pillHeight = if (sceneStyle) HanppieTheme.sizes.scenePillHeight else 32.dp
    Box(
        Modifier.widthIn(max = 200.dp).heightIn(min = HanppieTheme.sizes.touchTarget)
            .testTag("connection-status")
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .padding(horizontal = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.height(pillHeight)
                .clip(HanppieTheme.shapes.pill)
                .background(pillBackground)
                .then(
                    if (sceneStyle) Modifier.border(1.dp, semantic.sceneGlassBorder, HanppieTheme.shapes.pill)
                    else Modifier
                )
                .padding(horizontal = if (sceneStyle) 10.dp else 9.dp),
            horizontalArrangement = Arrangement.spacedBy(if (sceneStyle) 5.dp else 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (sceneStyle && state.connected) {
                Image(painterResource(when (connectionMode) {
                    ConnectionMode.ROUTER -> Res.drawable.official_connection_router
                    ConnectionMode.DIRECT -> Res.drawable.official_connection_direct
                    ConnectionMode.UNKNOWN -> Res.drawable.official_connection_generic
                }), null, Modifier.size(18.dp), colorFilter = ColorFilter.tint(contentColor))
                state.battery?.let { battery ->
                    BatteryIcon(battery, contentColor, Modifier.size(18.dp))
                }
            } else Box(Modifier.size(6.dp).background(indicator, HanppieTheme.shapes.pill))
            Text(
                label,
                Modifier.weight(1f, fill = false),
                style = HanppieTheme.typography.caption,
                fontWeight = if (sceneStyle) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = contentColor,
            )
            if (!sceneStyle) WorkbenchIcon(WorkbenchGlyph.CHEVRON_RIGHT, contentColor, Modifier.size(14.dp))
        }
    }
}

@Composable
internal fun ConnectionDetail(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(label, style = HanppieTheme.typography.bodySecondary, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        Text(value, Modifier.weight(1f), style = HanppieTheme.typography.bodySecondary, textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}

/** Shared official battery artwork for the homepage and cockpit. */
@Composable
internal fun BatteryIcon(battery: Int?, color: Color, modifier: Modifier = Modifier.size(22.dp)) {
    Image(painterResource(when {
        battery == null || battery <= 0 -> Res.drawable.official_battery_empty
        battery > 65 -> Res.drawable.official_battery_full
        battery > 30 -> Res.drawable.official_battery_mid
        else -> Res.drawable.official_battery_low
    }), null, modifier, colorFilter = ColorFilter.tint(color))
}
