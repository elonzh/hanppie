package cn.elonzh.hanppie.ui.robot.remote

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cn.elonzh.hanppie.resources.Res
import cn.elonzh.hanppie.resources.gear_value
import cn.elonzh.hanppie.ui.design.HanppieDesignTokens
import cn.elonzh.hanppie.ui.i18n.tr
import kotlin.math.abs

@Composable
internal fun GearSelector(gear: Int, enabled: Boolean, onSelect: (Int) -> Unit) {
    var expanded by remember(enabled) { mutableStateOf(false) }
    var preview by remember(enabled) { mutableStateOf<Int?>(null) }
    val currentSelect by rememberUpdatedState(onSelect)
    val currentGear by rememberUpdatedState(gear)
    val slot = HanppieDesignTokens.TouchTarget
    val shape = RoundedCornerShape(24.dp)
    Box(Modifier.size(slot).testTag("remote-gear-bar")) {
        HudTextButton(gear.toString(), enabled, "remote-gear", tr(Res.string.gear_value, gear), modifier = Modifier.size(slot)
            .background(HanppieDesignTokens.RemoteHudSurface.copy(alpha = .84f), shape)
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
            }) { expanded = !expanded }
        if (expanded || preview != null) {
            Row(Modifier.wrapContentSize(Alignment.CenterStart, unbounded = true)
                .background(HanppieDesignTokens.RemoteHudSurface, shape).testTag("remote-gear-picker")) {
                for (index in 1..DriveSpeed.gearCount) {
                    HudTextButton(index.toString(), enabled, "remote-gear-$index", tr(Res.string.gear_value, index),
                        Modifier.size(slot).then(if (index == (preview ?: currentGear))
                            Modifier.background(HanppieDesignTokens.RemoteHudMuted.copy(alpha = .32f), shape) else Modifier)) {
                        currentSelect(index)
                        expanded = false
                    }
                }
            }
        }
    }
}
