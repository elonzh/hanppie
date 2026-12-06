package cn.elonzh.hanppie.ui.robot.remote

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.design.*
import cn.elonzh.hanppie.ui.i18n.tr
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Text

/** Fixed-geometry push-to-talk trigger; never renders inline status text that could shift touch controls. */
@Composable
internal fun PushToTalkButton(
    controller: PushToTalkController,
    state: PushToTalkState,
    enabled: Boolean,
    onPress: (Boolean) -> Unit,
    onCancel: () -> Unit,
    onToggle: () -> Unit,
) {
    if (!controller.available) return
    HudIconButton(
        label = tr(when (state.phase) {
            TalkPhase.PREPARING -> Res.string.cancel
            TalkPhase.RECORDING -> Res.string.talk_send
            TalkPhase.SENDING -> Res.string.sending_talk
            else -> Res.string.talk_hold
        }),
        symbol = WorkbenchGlyph.MICROPHONE,
        enabled = enabled && !state.busy,
        selected = state.recording,
        modifier = Modifier.testTag("push-to-talk-button"),
        onPressChange = onPress,
        onPressCancel = onCancel,
        onAccessibilityClick = onToggle,
    )
}

/** Renders push-to-talk active status and error entry in the fixed top-center HUD notification slot. */
@Composable
internal fun PushToTalkNotice(controller: PushToTalkController, state: PushToTalkState) {
    var details by remember(state.error) { mutableStateOf(false) }
    if (state.active) {
        HudNoticePill {
            Text(
                tr(when (state.phase) {
                    TalkPhase.PREPARING -> Res.string.microphone_preparing
                    TalkPhase.RECORDING -> Res.string.talking
                    else -> Res.string.sending_talk
                }),
                Modifier.padding(vertical = 4.dp).testTag("push-to-talk-status")
                    .semantics { liveRegion = LiveRegionMode.Polite },
                color = HanppieDesignTokens.RemoteHudContent,
                fontSize = 12.sp,
            )
        }
    } else if (state.error != null) {
        HudNoticePill(danger = true) {
            Text(
                tr(Res.string.talk_problem_title),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = HanppieDesignTokens.RemoteHudContent,
                fontSize = 12.sp,
            )
            CockpitPillButton(
                label = tr(Res.string.vision_details),
                enabled = true,
                tag = "push-to-talk-problem",
                description = tr(Res.string.talk_problem_details),
                danger = true,
            ) { details = true }
        }
    }
    WorkbenchDialog(details && state.error != null, { details = false }, tr(Res.string.talk_problem_title)) {
        state.error?.let { Text(it.resolve(), Modifier.heightIn(max = 120.dp).verticalScroll(rememberScrollState())
            .testTag("push-to-talk-error"), fontSize = 14.sp) }
        Text(tr(Res.string.talk_retry_hint), fontSize = 14.sp)
        Button({ controller.dismissError(); details = false }, Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .testTag("push-to-talk-error-close")) { Text(tr(Res.string.close)) }
    }
}
