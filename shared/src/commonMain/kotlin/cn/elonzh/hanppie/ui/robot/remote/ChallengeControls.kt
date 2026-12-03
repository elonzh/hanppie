package cn.elonzh.hanppie.ui.robot.remote

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.robot.challenge.*
import cn.elonzh.hanppie.ui.design.HanppieDesignTokens
import cn.elonzh.hanppie.ui.i18n.UiText
import cn.elonzh.hanppie.ui.i18n.tr
import top.yukonga.miuix.kmp.basic.*

@Composable
internal fun ChallengeHud(state: ChallengeState, modifier: Modifier, onStop: () -> Unit) {
    val configuration = state.configuration ?: return
    val modeTitle = challengeModeTitle(configuration.mode)
    HudNoticePill(modifier.widthIn(max = 460.dp).testTag("challenge-hud").semantics { contentDescription = modeTitle }) {
        Column(Modifier.weight(1f, fill = false).padding(vertical = 2.dp)) {
        Text(when (state.phase) {
            ChallengePhase.PREPARING -> tr(Res.string.challenge_preparing)
            ChallengePhase.COUNTDOWN -> when (val step = state.countdownStep) {
                null -> tr(Res.string.challenge_preparing)
                ChallengeCountdownStep.START -> tr(Res.string.challenge_go)
                else -> tr(Res.string.challenge_countdown, checkNotNull(step.number).toString())
            }
            ChallengePhase.WAVE_CLEAR -> tr(Res.string.challenge_wave_clear)
            ChallengePhase.LEVEL_CHANGE -> tr(Res.string.challenge_level_change, challengeStage(state.stage))
            ChallengePhase.STOPPING -> tr(Res.string.challenge_stopping)
            ChallengePhase.RESULT -> tr(Res.string.challenge_finished)
            else -> if (configuration.mode == ChallengeMode.TARGET_PRACTICE)
                tr(Res.string.challenge_practice_live, challengeStage(state.stage), state.wave.toString(), state.score.toString(), challengeTime(state.remainingMillis))
            else modeTitle + " · " + tr(Res.string.challenge_race_live, challengeTime(state.elapsedMillis))
        }, Modifier.testTag("challenge-status").semantics { if (state.phase != ChallengePhase.PLAYING) liveRegion = LiveRegionMode.Polite },
            color = HanppieDesignTokens.RemoteHudContent, fontSize = 13.sp)
        if (state.phase == ChallengePhase.PLAYING) Text(tr(Res.string.challenge_targets_left,
            state.targets.filterNot { it.completed }.joinToString(" · ") { (it.markerId - 10).toString() }),
            Modifier.testTag("challenge-targets").semantics { liveRegion = LiveRegionMode.Polite }, color = HanppieDesignTokens.RemoteHudContent, fontSize = 13.sp)
        }
        if (state.phase !in listOf(ChallengePhase.STOPPING, ChallengePhase.RESULT)) CockpitPillButton(
            tr(Res.string.challenge_stop), true, "challenge-stop", danger = true, action = onStop)
    }
}

private data class Score(val configuration: ChallengeConfiguration, val name: String?, val points: Int, val millis: Long)

/** Scores live with this cockpit, matching the fixed component's local list rather than inventing cloud persistence. */
@Composable
internal fun ChallengePanels(choosing: Boolean, state: ChallengeState, enabled: Boolean, sounds: Boolean, onSoundsChange: (Boolean) -> Unit, maxContentHeight: Dp, modifier: Modifier,
    onChooseClose: () -> Unit, onStart: (ChallengeConfiguration) -> UiText?, onStop: () -> Unit, onDismiss: () -> Unit) {
    var mode by remember { mutableStateOf(ChallengeMode.TARGET_PRACTICE) }
    var firing by remember { mutableStateOf(ChallengeFiring.INFRARED) }
    var markerCount by remember { mutableIntStateOf(5) }
    var name by remember { mutableStateOf("") }
    var scores by remember { mutableStateOf(emptyList<Score>()) }
    var savedRound by remember { mutableStateOf<Long?>(null) }
    var startError by remember { mutableStateOf<UiText?>(null) }
    LaunchedEffect(choosing) { if (choosing) startError = null }
    LaunchedEffect(state.phase) { if (state.phase == ChallengePhase.PREPARING) savedRound = null }
    val result = state.phase == ChallengePhase.RESULT
    val panelWidth = if (LocalDensity.current.fontScale > 1.15f) 288.dp else 256.dp
    if (choosing && !state.ownsRound) CockpitPanel(tr(Res.string.challenge_title), modifier,
        minWidth = 236.dp, maxWidth = panelWidth, onClose = onChooseClose) {
        Column(Modifier.fillMaxWidth().heightIn(max = maxContentHeight)
            .testTag("challenge-setup"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ChallengeMode.entries.forEach { value ->
                        CockpitPillButton(
                            label = challengeModeTitle(value),
                            enabled = true,
                            tag = "challenge-mode-${value.name.lowercase()}",
                            selected = mode == value,
                            modifier = Modifier.weight(1f).semantics { selected = mode == value },
                        ) {
                            mode = value
                            if (value == ChallengeMode.TARGET_PRACTICE) firing = ChallengeFiring.INFRARED
                        }
                    }
                }
                Text(
                    tr(if (mode == ChallengeMode.TARGET_PRACTICE) Res.string.challenge_practice_guide else Res.string.challenge_race_guide),
                    fontSize = 12.sp,
                    color = HanppieDesignTokens.RemoteHudMuted,
                )
                if (mode == ChallengeMode.TARGET_RACE) {
                    Text(tr(Res.string.challenge_marker_count), fontSize = 12.sp, color = HanppieDesignTokens.RemoteHudMuted)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        (1..5).forEach { count ->
                            CockpitPillButton(
                                label = count.toString(),
                                enabled = true,
                                tag = "challenge-count-$count",
                                selected = markerCount == count,
                                modifier = Modifier.weight(1f).semantics { selected = markerCount == count },
                            ) { markerCount = count }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ChallengeFiring.entries.forEach { value ->
                            CockpitPillButton(
                                label = tr(if (value == ChallengeFiring.GEL) Res.string.gel else Res.string.ir),
                                enabled = true,
                                tag = "challenge-firing-${value.name.lowercase()}",
                                selected = firing == value,
                                modifier = Modifier.weight(1f).semantics { selected = firing == value },
                            ) { firing = value }
                        }
                    }
                    if (firing == ChallengeFiring.GEL) Text(
                        tr(Res.string.challenge_gel_guide),
                        fontSize = 12.sp,
                        color = HanppieDesignTokens.RemoteHudMuted,
                    )
                }
                val soundsLabel = tr(Res.string.challenge_sounds)
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("challenge-sounds")
                    .toggleable(sounds, role = Role.Switch, onValueChange = onSoundsChange)
                    .semantics { contentDescription = soundsLabel },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(soundsLabel, Modifier.weight(1f), fontSize = 12.sp, color = HanppieDesignTokens.RemoteHudContent)
                    Switch(checked = sounds, onCheckedChange = null, modifier = Modifier.clearAndSetSemantics {})
                }
            }
            startError?.let {
                Text(it.resolve(), Modifier.testTag("challenge-start-error"), fontSize = 12.sp, color = HanppieDesignTokens.RemoteHudDanger)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CockpitPillButton(tr(Res.string.cancel), true, "challenge-setup-close", modifier = Modifier.weight(1f), action = onChooseClose)
                CockpitPillButton(
                    label = tr(Res.string.challenge_start),
                    enabled = enabled,
                    tag = "challenge-start",
                    selected = true,
                    modifier = Modifier.weight(1.3f),
                ) {
                    startError = onStart(ChallengeConfiguration(mode, firing, if (mode == ChallengeMode.TARGET_PRACTICE) 5 else markerCount))
                    if (startError == null) onChooseClose()
                }
            }
        }
    }
    if (result) CockpitPanel(tr(Res.string.challenge_finished), modifier,
        minWidth = 236.dp, maxWidth = panelWidth, onClose = onDismiss.takeIf { state.stopConfirmed }) {
        val configuration = state.configuration
        Column(Modifier.fillMaxWidth().heightIn(max = maxContentHeight)
            .testTag("challenge-result"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(challengeEndTitle(state), Modifier.testTag("challenge-result-reason").semantics { liveRegion = LiveRegionMode.Polite },
                    fontSize = 13.sp, color = HanppieDesignTokens.RemoteHudContent)
                if (!state.stopConfirmed) Text(tr(Res.string.challenge_cleanup_unknown), fontSize = 12.sp, color = HanppieDesignTokens.RemoteHudDanger)
                else if (configuration != null) {
                    val scoreable = state.end == ChallengeEnd.TIME_EXPIRED && configuration.mode == ChallengeMode.TARGET_PRACTICE || state.end == ChallengeEnd.COMPLETED
                    if (scoreable) {
                        val value = if (configuration.mode == ChallengeMode.TARGET_PRACTICE) tr(Res.string.challenge_score, state.score.toString()) else challengeTime(state.elapsedMillis)
                        Text(value, Modifier.testTag("challenge-result-value"), fontSize = 18.sp)
                        if (state.checkpoints.isNotEmpty()) Text(state.checkpoints.joinToString("\n") {
                            tr(Res.string.challenge_checkpoint, (it.markerId - 10).toString(), challengeTime(it.elapsedMillis))
                        }, fontSize = 12.sp, color = HanppieDesignTokens.RemoteHudMuted)
                        if (savedRound != state.roundId) {
                            TextField(name, { name = it.take(32) }, Modifier.fillMaxWidth().testTag("challenge-player-name"),
                                label = tr(Res.string.challenge_name), singleLine = true)
                            CockpitPillButton(tr(Res.string.challenge_save_score), true, "challenge-save-score",
                                modifier = Modifier.fillMaxWidth()) {
                                scores = scores + Score(configuration, name.trim().ifEmpty { null }, state.score, state.elapsedMillis)
                                savedRound = state.roundId
                            }
                        }
                        val ranking = scores.filter { it.configuration == configuration }.let { entries ->
                            if (configuration.mode == ChallengeMode.TARGET_PRACTICE) entries.sortedByDescending { it.points } else entries.sortedBy { it.millis }
                        }.take(5)
                        if (ranking.isNotEmpty()) {
                            Text(tr(Res.string.challenge_local_scores), fontSize = 12.sp, color = HanppieDesignTokens.RemoteHudMuted)
                            ranking.forEachIndexed { index, score -> Text("${index + 1}. ${score.name ?: tr(Res.string.challenge_default_player)} · " +
                                if (configuration.mode == ChallengeMode.TARGET_PRACTICE) tr(Res.string.challenge_score, score.points.toString()) else challengeTime(score.millis),
                                Modifier.testTag("challenge-ranking-$index"), fontSize = 12.sp) }
                        }
                    }
                }
            }
            if (!state.stopConfirmed) {
                CockpitPillButton(tr(Res.string.vision_retry_stop), true, "challenge-retry-stop", danger = true,
                    modifier = Modifier.fillMaxWidth(), action = onStop)
            } else if (configuration != null) {
                startError?.let {
                    Text(it.resolve(), Modifier.testTag("challenge-replay-error"), fontSize = 12.sp, color = HanppieDesignTokens.RemoteHudDanger)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CockpitPillButton(tr(Res.string.challenge_back_to_driving), true, "challenge-dismiss",
                        modifier = Modifier.weight(1f), action = onDismiss)
                    CockpitPillButton(tr(Res.string.challenge_replay), enabled, "challenge-replay", selected = true,
                        modifier = Modifier.weight(1f)) { startError = onStart(configuration) }
                }
            }
        }
    }
}

internal fun challengeTime(millis: Long): String {
    val value = millis.coerceAtLeast(0)
    return "${value / 60_000}:" + ((value / 1000) % 60).toString().padStart(2, '0') + "." + ((value / 10) % 100).toString().padStart(2, '0')
}

private fun challengeStage(id: Int) = "${id / 10}–${id % 10}"

@Composable
private fun challengeModeTitle(mode: ChallengeMode) = tr(if (mode == ChallengeMode.TARGET_PRACTICE) Res.string.challenge_practice else Res.string.challenge_race)

@Composable
private fun challengeEndTitle(state: ChallengeState): String = tr(when {
    state.problem == ChallengeProblem.CALIBRATION_UNAVAILABLE -> Res.string.challenge_calibration_failed
    state.problem == ChallengeProblem.RULES_REJECTED -> Res.string.challenge_rules_rejected
    state.problem == ChallengeProblem.RULES_TIMED_OUT -> Res.string.challenge_rules_timed_out
    state.end == ChallengeEnd.COMPLETED -> Res.string.challenge_completed
    state.end == ChallengeEnd.TIME_EXPIRED -> Res.string.challenge_time_expired
    state.end == ChallengeEnd.INPUT_LOST -> Res.string.challenge_input_lost
    state.end == ChallengeEnd.VISION_FAILED -> Res.string.challenge_vision_failed
    else -> Res.string.challenge_cancelled
})
