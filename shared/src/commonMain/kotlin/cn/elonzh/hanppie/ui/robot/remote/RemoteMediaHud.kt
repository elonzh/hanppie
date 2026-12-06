package cn.elonzh.hanppie.ui.robot.remote

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.design.WorkbenchGlyph
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.robot.camera.RobotCameraUiState
import cn.elonzh.hanppie.ui.settings.CaptureStorage

/** Media actions belong to the interactive cockpit, above its full-window input surface. */
@Composable
internal fun RemoteMediaHud(
    controls: RemoteMediaController,
    enabled: Boolean,
    storage: CaptureStorage = CaptureStorage.LOCAL,
    camera: RobotCameraUiState = RobotCameraUiState(),
    localRecordingSeconds: Int = 0,
    forceStopOnboard: Boolean = false,
    onPhoto: () -> Unit = controls::takePhoto,
    onRecord: () -> Unit = controls::toggleRecording,
    modifier: Modifier = Modifier,
    spacing: androidx.compose.ui.unit.Dp = 8.dp,
) {
    val media by controls.state.collectAsState()
    val onboardRecording = camera.storage?.takeIf { it.recording }
    val useSd = storage == CaptureStorage.ROBOT_SD
    val recording = if (onboardRecording != null || forceStopOnboard) true else if (useSd) false else media.recording
    val photoEnabled = when {
        !enabled -> false
        useSd -> !camera.storageBusy && onboardRecording == null && !forceStopOnboard
        else -> media.videoReady && !media.saving
    }
    val recordEnabled = when {
        !enabled -> false
        onboardRecording != null || forceStopOnboard -> !camera.storageBusy
        useSd -> !camera.storageBusy
        else -> !media.saving && (media.recording || media.playing && media.videoReady)
    }
    val recordingStateLabel = when {
        onboardRecording != null -> tr(Res.string.camera_capture_recording_badge, onboardRecording.recordingSeconds)
        forceStopOnboard -> null
        recording -> tr(Res.string.media_local_recording_badge, localRecordingSeconds)
        else -> null
    }
    Row(modifier.testTag("remote-media-hud"), horizontalArrangement = Arrangement.spacedBy(spacing)) {
        HudIconButton(tr(if (media.sound) Res.string.mute else Res.string.listen),
            if (media.sound) WorkbenchGlyph.SPEAKER else WorkbenchGlyph.MUTED,
            enabled && !media.recording && !media.saving, selected = media.sound,
            modifier = Modifier.testTag("remote-audio-toggle"), action = controls::toggleRobotMicrophone)
        HudIconButton(tr(Res.string.take_photo), WorkbenchGlyph.CAMERA,
            photoEnabled,
            modifier = Modifier.testTag("remote-photo"), action = onPhoto)
        HudIconButton(tr(if (recording) Res.string.stop_recording else Res.string.start_recording),
            if (recording) WorkbenchGlyph.RECORD_STOP else WorkbenchGlyph.RECORD,
            recordEnabled, selected = recording,
            stateLabel = recordingStateLabel,
            modifier = Modifier.testTag("remote-record"), action = onRecord)
    }
}
