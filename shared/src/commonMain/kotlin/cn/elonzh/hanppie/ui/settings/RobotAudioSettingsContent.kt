package cn.elonzh.hanppie.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.robot.media.SpeakerLanguage
import cn.elonzh.hanppie.ui.design.HanppieTheme
import cn.elonzh.hanppie.ui.design.WorkbenchGlyph
import cn.elonzh.hanppie.ui.design.WorkbenchIconButton
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.robot.audio.AudioSetting
import cn.elonzh.hanppie.ui.robot.audio.RobotAudioController
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun RobotAudioSettingsContent(controller: RobotAudioController, connected: Boolean, volume: Int, enabled: Boolean) {
    val state by controller.state.collectAsState()
    LaunchedEffect(controller, connected) { if (connected) controller.refresh() }
    SettingsGroup(
        title = tr(Res.string.robot_audio_settings),
        headerAction = if (connected) {
            {
                Box(Modifier.size(HanppieTheme.sizes.touchTarget), contentAlignment = Alignment.Center) {
                    if (state.busy) {
                        CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
                    } else {
                        WorkbenchIconButton(
                            label = tr(Res.string.refresh),
                            glyph = WorkbenchGlyph.REFRESH,
                            onClick = controller::refresh,
                            enabled = enabled,
                            quiet = true,
                            tag = "robot-audio-refresh",
                        )
                    }
                }
            }
        } else null,
    ) {
        Column(Modifier.fillMaxWidth().testTag("robot-audio-settings")) {
            when {
                !connected -> Text(
                    tr(Res.string.robot_audio_connect_first),
                    Modifier.padding(16.dp),
                    fontSize = 14.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                state.busy -> Text(
                    tr(Res.string.robot_audio_reading),
                    Modifier.padding(16.dp).testTag("robot-audio-busy"),
                    fontSize = 14.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                else -> {
                    state.error?.let {
                        Box(Modifier.padding(16.dp)) {
                            SettingsNotice(it.resolve(), Modifier.testTag("robot-audio-error"), error = true)
                        }
                    }
                    val current = state.settings
                    if (current != null) {
                        SettingsDropdown(
                            label = tr(Res.string.robot_speaker_language),
                            tag = "robot-speaker-language",
                            selected = current.language?.name ?: tr(Res.string.unknown),
                            values = SpeakerLanguage.entries.map { it.name to speakerLanguageName(it) },
                            enabled = enabled,
                        ) { name ->
                            controller.setLanguage(SpeakerLanguage.valueOf(name))
                        }
                        if (current.language == null) {
                            Text(
                                tr(Res.string.robot_speaker_language_unknown),
                                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                                fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                        SettingsDivider()
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(tr(Res.string.robot_audio_current_volume, current.volume), fontSize = 14.sp)
                            Button(
                                onClick = { controller.applyVolume(volume) },
                                enabled = enabled,
                                modifier = Modifier.heightIn(min = 48.dp).testTag("robot-audio-apply-volume"),
                            ) {
                                Text(tr(Res.string.robot_audio_apply_volume, volume))
                            }
                        }
                    }
                }
            }
        }
    }
    if (connected) {
        SettingsGroup(tr(Res.string.native_audio_title)) {
            Column(Modifier.fillMaxWidth().testTag("robot-audio-signal")) {
                val feedback = state.antiFeedback
                SettingsDropdown(
                    label = tr(Res.string.anti_feedback),
                    tag = "robot-anti-feedback",
                    selected = (feedback as? AudioSetting.Value)?.value?.toString() ?: tr(Res.string.anti_feedback_choose),
                    values = listOf("true" to tr(Res.string.native_audio_on), "false" to tr(Res.string.native_audio_off)),
                    enabled = enabled && feedback != AudioSetting.Loading,
                ) { controller.setAntiFeedback(it == "true") }
                when (feedback) {
                    AudioSetting.Loading -> Text(
                        tr(Res.string.anti_feedback_applying),
                        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp).testTag("robot-feedback-result"),
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    is AudioSetting.Failed -> Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                        SettingsNotice(feedback.message.resolve(), Modifier.testTag("robot-feedback-result"), error = true)
                    }
                    else -> Unit
                }
                SettingsDivider()
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (val sound = state.soundEnabled) {
                        is AudioSetting.Value -> Text(
                            tr(if (sound.value) Res.string.native_audio_snapshot_on else Res.string.native_audio_snapshot_off),
                            Modifier.testTag("robot-sound-snapshot"),
                            fontSize = 14.sp,
                        )
                        is AudioSetting.Failed -> SettingsNotice(sound.message.resolve(), Modifier.testTag("robot-sound-error"), error = true)
                        else -> Text(
                            tr(if (sound == AudioSetting.Loading) Res.string.native_audio_reading else Res.string.native_audio_unknown),
                            fontSize = 14.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                    Text(tr(Res.string.native_audio_scope), fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    val playback = state.playback
                    Text(
                        when {
                            playback == null -> tr(Res.string.robot_playback_wait)
                            !playback.playing -> tr(Res.string.robot_playback_stopped)
                            playback.percent != null -> tr(Res.string.robot_playback_progress, playback.percent!!)
                            else -> tr(Res.string.robot_playback_running)
                        },
                        Modifier.testTag("robot-playback-status"),
                        fontSize = 14.sp,
                    )
                }
            }
        }
    }
}

private fun speakerLanguageName(language: SpeakerLanguage): String = tr(when (language) {
    SpeakerLanguage.ENGLISH -> Res.string.speaker_language_en
    SpeakerLanguage.CHINESE -> Res.string.speaker_language_zh
    SpeakerLanguage.JAPANESE -> Res.string.speaker_language_ja
    SpeakerLanguage.GERMAN -> Res.string.speaker_language_de
    SpeakerLanguage.SPANISH -> Res.string.speaker_language_es
    SpeakerLanguage.KOREAN -> Res.string.speaker_language_ko
    SpeakerLanguage.FRENCH -> Res.string.speaker_language_fr
    SpeakerLanguage.RUSSIAN -> Res.string.speaker_language_ru
})
