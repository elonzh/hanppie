package cn.elonzh.hanppie.virtual

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.design.HanppieDesignTokens as Tokens
import cn.elonzh.hanppie.ui.i18n.tr
import kotlin.math.*
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val accent = Tokens.Dark.Accent
private fun seconds(ticks: Long): String {
    val ms = ticks * STEP_MS
    return "${ms / 1000}.${(ms / 10 % 100).toString().padStart(2, '0')} s"
}

private fun decimal(value: Double): String {
    val scaled = (value * 100).roundToInt()
    return (if (scaled < 0) "−" else "") + (abs(scaled) / 100) + "." + (abs(scaled) % 100).toString().padStart(2, '0')
}

@Composable
internal fun SimulationPanel(
    sim: Simulation, loadFailed: Boolean, saveFailed: Boolean, connecting: Boolean, connect: () -> Unit,
) {
    val state = sim.state.collectAsState().value
    val recording by sim.recording.collectAsState()
    val duration = recording?.steps?.toLong()
    val colors = MiuixTheme.colorScheme
    val idle = state.mode == RunMode.LIVE
    val playing = state.mode == RunMode.REPLAY
    val recordingNow = state.mode == RunMode.RECORDING
    val editable = !playing
    val device = state.conditions
    val card = RoundedCornerShape(Tokens.CardRadius)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr(Res.string.sim_scenario), fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(8.dp).background(if (state.connected) Tokens.Light.Success else colors.outline, CircleShape))
            Spacer(Modifier.width(7.dp))
            Text(tr(if (state.connected) Res.string.sim_online else Res.string.sim_offline), fontSize = 14.sp)
            Spacer(Modifier.width(12.dp))
            Control(tr(Res.string.sim_reset), "reset", enabled = idle) { sim.reset() }
        }
        Controls {
            for (scenario in VirtualScenario.entries) {
                val title = when (scenario) {
                    VirtualScenario.SHOWCASE -> Res.string.sim_normal
                    VirtualScenario.LOW_BATTERY -> Res.string.sim_low
                    VirtualScenario.FULL_CARD -> Res.string.sim_full
                    VirtualScenario.DISCONNECT -> Res.string.sim_lost
                }
                Control(tr(title), scenario.option, Modifier.weight(1f), enabled = idle,
                    selected = state.scenario == scenario) { sim.reset(scenario) }
            }
        }
        Column(Modifier.fillMaxWidth().background(Tokens.Dark.Surface, card).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val label = when {
                    state.paused -> Res.string.sim_paused
                    playing -> Res.string.sim_playing
                    recordingNow -> Res.string.sim_recording
                    else -> Res.string.sim_live
                }
                Text(tr(label), color = if (recordingNow || state.paused) accent else Tokens.Dark.Ink, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(10.dp))
                Text(seconds(if (recordingNow) state.cursor.toLong() else state.tick), fontSize = 16.sp, color = Tokens.Dark.Ink)
                Spacer(Modifier.weight(1f))
                Text(when {
                    !state.connected -> tr(Res.string.sim_setup)
                    state.disconnectIn != null -> tr(Res.string.sim_countdown) + " " + seconds(state.disconnectIn.toLong())
                    playing -> seconds(duration ?: 0)
                    recordingNow -> " / 300 s"
                    state.paused -> tr(Res.string.sim_place)
                    else -> tr(Res.string.sim_move)
                }, fontSize = 12.sp, color = Tokens.Dark.MutedInk)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TopView(state, sim, Modifier.weight(.94f).aspectRatio(1f))
                val motion = state.motion
                val pose = motion.view
                val input = state.input
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Readout("X / Y", decimal(pose.x) + " / " + decimal(pose.y))
                    Readout(tr(Res.string.sim_heading), "${pose.heading.roundToInt()}°")
                    Readout(tr(Res.string.sim_gimbal), "${pose.pan.roundToInt()}° / ${pose.tilt.roundToInt()}°")
                    Readout(tr(Res.string.sim_speed), decimal(if (state.paused) 0.0 else hypot(motion.forward, motion.right)) + " m/s")
                    Readout(tr(Res.string.sim_input), decimal(input?.forward ?: 0.0) + " / " + decimal(input?.right ?: 0.0))
                    Readout(tr(Res.string.sim_led), device.led?.let { "#" + it.toString(16).padStart(6,'0').uppercase() }
                        ?: tr(Res.string.sim_off), device.led)
                }
            }
        }
        Controls {
            Control(tr(if (state.paused) Res.string.sim_resume else Res.string.sim_pause), "pause",
                Modifier.weight(1.25f), enabled = state.connected, primary = true) { sim.pause() }
            Control(tr(Res.string.sim_step), "step", Modifier.weight(1f), enabled = state.connected && state.paused) { sim.step() }
            for (speed in listOf(0.5, 1.0, 2.0)) {
                Control(if (speed == .5) "0.5×" else "${speed.toInt()}×", "speed-$speed",
                    Modifier.weight(.83f), selected = state.speed == speed) { sim.setSpeed(speed) }
            }
        }
        Column(Modifier.fillMaxWidth().background(colors.surface, card).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr(Res.string.sim_events), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Controls {
                Text(tr(Res.string.battery) + " ${device.battery}%", fontSize = 14.sp, modifier = Modifier.weight(1.6f))
                for (level in listOf(8, 20, 50, 86)) {
                    Control("$level%", "battery-$level", Modifier.weight(1f), enabled = editable,
                        selected = device.battery == level) { sim.edit { it.copy(battery = level) } }
                }
            }
            Controls {
                Control(tr(Res.string.sim_card), "card", Modifier.weight(1f), enabled = editable, selected = device.full) {
                    sim.edit { it.copy(full = !it.full) }
                }
                Control(tr(Res.string.sim_video), "video", Modifier.weight(1f), enabled = editable, selected = device.videoLost) {
                    sim.edit { it.copy(videoLost = !it.videoLost) }
                }
            }
            Controls {
                Control(tr(Res.string.sim_delay) + " 200 ms", "delay", Modifier.weight(1f), enabled = editable, selected = device.delayed) {
                    sim.edit { it.copy(delayed = !it.delayed) }
                }
                if (state.connected) {
                    Control(tr(Res.string.sim_drop), "drop", Modifier.weight(1f), enabled = editable) { sim.disconnect() }
                } else {
                    Control(tr(if (connecting) Res.string.connecting else Res.string.connect), "connect",
                        Modifier.weight(1f), enabled = !connecting, primary = true, click = connect)
                }
            }
        }
        Column(Modifier.fillMaxWidth().background(colors.surface, card).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr(Res.string.sim_timeline), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(when {
                saveFailed -> tr(Res.string.sim_save_error)
                loadFailed -> tr(Res.string.sim_load_error)
                duration == null -> tr(Res.string.sim_empty)
                else -> tr(Res.string.sim_saved) + " " + seconds(duration)
            }, color = colors.onSurfaceVariantSummary, fontSize = 13.sp)
            Controls {
                Control(tr(if (recordingNow) Res.string.sim_stop else Res.string.sim_record), "record", Modifier.weight(1f),
                    enabled = state.connected && editable, primary = recordingNow) {
                    if (recordingNow) sim.stop() else sim.record()
                }
                Control(tr(if (playing) Res.string.sim_end else Res.string.sim_replay), "replay", Modifier.weight(1f),
                    enabled = state.connected && !recordingNow && recording != null, primary = playing) {
                    if (playing) sim.stop() else sim.replay()
                }
            }
        }
    }
}

@Composable
private fun Controls(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
private fun Control(label: String, tag: String, modifier: Modifier = Modifier, enabled: Boolean = true,
    selected: Boolean? = null, primary: Boolean = false, click: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val shape = RoundedCornerShape(Tokens.ControlRadius)
    val active = selected == true
    val bg = when {
        primary && enabled -> colors.primary
        active -> colors.primary.copy(alpha = .13f)
        else -> colors.surfaceContainerHigh
    }
    Box(modifier.heightIn(min = Tokens.TouchTarget).clip(shape).background(bg)
        .then(if (active) Modifier.border(1.dp, colors.primary, shape) else Modifier)
        .testTag("sim-$tag").semantics { if (selected != null) this.selected = selected }
        .clickable(enabled = enabled, role = Role.Button, onClick = click).padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center) {
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = when {
            !enabled -> colors.disabledOnSurface
            primary -> colors.onPrimary
            else -> colors.onSurface
        })
    }
}

@Composable
private fun Readout(label: String, value: String, led: Int? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Tokens.Dark.MutedInk, fontSize = 13.sp)
        Spacer(Modifier.weight(1f))
        if (led != null) Box(Modifier.padding(end = 6.dp).size(12.dp).background(Color(led or 0xff000000.toInt()), CircleShape))
        Text(value, color = Tokens.Dark.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun TopView(state: SimulationState, sim: Simulation, modifier: Modifier) {
    Canvas(modifier.clip(RoundedCornerShape(10.dp)).background(Tokens.Dark.Background)
        .pointerInput(sim) { detectTapGestures { sim.place(it.x / size.width * 12.0 - 6, 6 - it.y / size.height * 12.0) } }) {
        val scale = size.width / 12f
        fun point(pose: StudioView) = Offset(center.x + pose.x.toFloat() * scale, center.y - pose.y.toFloat() * scale)
        val view = state.motion.view
        val here = point(view)
        for (i in 1..11) {
            val color = Tokens.Dark.Outline.copy(alpha = if (i == 6) .8f else .34f)
            drawLine(color, Offset(i * scale, 0f), Offset(i * scale, size.height))
            drawLine(color, Offset(0f, i * scale), Offset(size.width, i * scale))
        }
        drawRect(Tokens.Dark.Outline, style = Stroke(2.dp.toPx()))
        val trail = Path()
        state.trail.forEachIndexed { i, v ->
            val p = point(v)
            if (i == 0) trail.moveTo(p.x, p.y) else trail.lineTo(p.x, p.y)
        }
        trail.lineTo(here.x, here.y)
        drawPath(trail, accent, style = Stroke(2.dp.toPx()))
        val angle = atan(0.5 / view.focalRatio) * 180 / PI
        val radius = size.width * 1.45f
        rotate((view.heading + view.pan).toFloat(), here) {
            drawArc(Color(0xff67c9ef).copy(alpha = .18f), -90f - angle.toFloat(), 2f * angle.toFloat(), true,
                here - Offset(radius, radius), androidx.compose.ui.geometry.Size(radius * 2, radius * 2))
            drawLine(Color(0xff97ddf4), here, here - Offset(0f, 1.8f * scale), 2.dp.toPx())
        }
        rotate(view.heading.toFloat(), here) {
            val r = scale * .54f
            drawPath(Path().apply {
                moveTo(here.x, here.y - r * 1.35f)
                lineTo(here.x + r, here.y + r)
                lineTo(here.x, here.y + r * .62f)
                lineTo(here.x - r, here.y + r)
                close()
            }, accent)
            drawCircle(Color.White, r * .23f, here)
        }
    }
}
