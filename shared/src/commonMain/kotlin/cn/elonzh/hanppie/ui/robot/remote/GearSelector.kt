package cn.elonzh.hanppie.ui.robot.remote

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cn.elonzh.hanppie.resources.Res
import cn.elonzh.hanppie.resources.gear_value
import cn.elonzh.hanppie.ui.design.HanppieDesignTokens
import cn.elonzh.hanppie.ui.i18n.tr
import kotlin.math.abs
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun GearSelector(gear: Int, enabled: Boolean, onSelect: (Int) -> Unit) {
    var expanded by remember(enabled) { mutableStateOf(false) }
    var preview by remember(enabled) { mutableStateOf<Int?>(null) }
    val currentSelect by rememberUpdatedState(onSelect)
    val currentGear by rememberUpdatedState(gear)
    val slot = HanppieDesignTokens.TouchTarget
    val visualSize = HanppieDesignTokens.RemoteHudVisualHeight
    val primary = MiuixTheme.colorScheme.primary
    val onPrimary = MiuixTheme.colorScheme.onPrimary
    val open = expanded || preview != null
    Box(Modifier.size(slot).testTag("remote-gear-bar")) {
        HudTextButton(
            label = if (open) "" else gear.toString(),
            enabled = enabled,
            tag = "remote-gear",
            description = tr(Res.string.gear_value, gear),
            modifier = Modifier.size(slot)
                .drawBehind {
                    if (!open) {
                        val radius = visualSize.toPx() / 2f
                        drawCircle(HanppieDesignTokens.RemoteHudSurface.copy(alpha = HanppieDesignTokens.RemoteHudAlpha), radius)
                        drawCircle(HanppieDesignTokens.RemoteHudBorder, radius, style = Stroke(1.dp.toPx()))
                    }
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(pass = PointerEventPass.Initial)
                        down.consume()
                        preview = currentGear
                        var sliding = false
                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                                val distance = pointer.position.x - down.position.x
                                if (abs(distance) > viewConfiguration.touchSlop || sliding) {
                                    sliding = true
                                    preview = ((pointer.position.x / size.width).toInt() + 1).coerceIn(1, DriveSpeed.gearCount)
                                }
                                val consumed = pointer.isConsumed
                                pointer.consume()
                                if (!pointer.pressed) {
                                    if (!consumed) {
                                        if (sliding) preview?.let { currentSelect(it) } else expanded = !expanded
                                    }
                                    break
                                }
                            }
                        } finally {
                            if (sliding) expanded = false
                            preview = null
                        }
                    }
                },
        ) { expanded = !expanded }
        if (open) {
            Row(
                Modifier.wrapContentSize(Alignment.CenterStart, unbounded = true)
                    .drawBehind {
                        val pillHeight = visualSize.toPx()
                        val inset = ((size.height - pillHeight) / 2f).coerceAtLeast(0f)
                        val corner = CornerRadius(pillHeight / 2f)
                        val pillSize = Size((size.width - inset * 2f).coerceAtLeast(0f), pillHeight)
                        drawRoundRect(
                            HanppieDesignTokens.RemoteHudSurface.copy(alpha = HanppieDesignTokens.RemoteHudPanelAlpha),
                            topLeft = Offset(inset, inset),
                            size = pillSize,
                            cornerRadius = corner,
                        )
                        drawRoundRect(
                            HanppieDesignTokens.RemoteHudBorder,
                            topLeft = Offset(inset, inset),
                            size = pillSize,
                            cornerRadius = corner,
                            style = Stroke(1.dp.toPx()),
                        )
                    }
                    .testTag("remote-gear-picker"),
            ) {
                for (index in 1..DriveSpeed.gearCount) {
                    val active = index == (preview ?: currentGear)
                    HudTextButton(
                        label = index.toString(),
                        enabled = enabled,
                        tag = "remote-gear-$index",
                        description = tr(Res.string.gear_value, index),
                        textColor = if (active) onPrimary else null,
                        modifier = Modifier.size(slot).drawBehind {
                            if (active) drawCircle(primary.copy(alpha = 0.88f), 16.dp.toPx())
                        },
                    ) {
                        currentSelect(index)
                        expanded = false
                    }
                }
            }
        }
    }
}
