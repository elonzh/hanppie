package cn.elonzh.hanppie.ui.robot.remote

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.design.WorkbenchGlyph
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.robot.camera.*
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun OnboardCaptureButton(controller: RobotCameraController, enabled: Boolean, onOpen: () -> Unit) {
    val state by controller.state.collectAsState()
    val recording = state.storage?.takeIf { it.recording }
    HudIconButton(tr(Res.string.camera_capture_title), WorkbenchGlyph.SAVE, enabled = enabled,
        selected = recording != null, stateLabel = recording?.let { tr(Res.string.camera_capture_recording_badge, it.recordingSeconds) },
        modifier = Modifier.testTag("onboard-capture-open"), action = onOpen)
}

@Composable
internal fun OnboardCapturePanel(controller: RobotCameraController, connected: Boolean, enabled: Boolean,
    contentMaxHeight: Dp, modifier: Modifier = Modifier, onAlbum: (() -> Unit)? = null, onClose: () -> Unit) {
    val state by controller.state.collectAsState()
    val storage = state.storage.takeIf { connected }
    var statusLate by remember(state.connection, storage != null) { mutableStateOf(false) }
    LaunchedEffect(connected, state.connection, storage != null) {
        if (connected && storage == null) { delay(2_000); statusLate = true }
    }
    CockpitPanel(tr(Res.string.camera_capture_title), modifier.testTag("onboard-capture-panel"),
        onClose = onClose, closeTag = "onboard-capture-close") {
        Column(Modifier.fillMaxWidth().heightIn(max = contentMaxHeight).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr(Res.string.cockpit_actions_paused), fontSize = 12.sp)
            Text(tr(Res.string.camera_capture_destination), fontSize = 13.sp)
            val status = if (connected && storage == null && statusLate) Res.string.camera_storage_status_late
                else cameraStorageStatusText(connected, storage)
            Text(tr(status), Modifier.testTag("onboard-capture-status"), fontSize = 14.sp)
            if (storage?.recording == true) Text(tr(Res.string.camera_capture_recording_badge, storage.recordingSeconds), fontSize = 13.sp)
            when (val request = state.capture) {
                CameraRequest.Loading -> Text(tr(Res.string.camera_capture_pending), Modifier.testTag("onboard-capture-result"), fontSize = 14.sp)
                is CameraRequest.Value -> Text(tr(when (request.value) {
                    CaptureAction.PHOTO -> Res.string.camera_capture_photo_ack
                    CaptureAction.START_RECORDING -> Res.string.camera_capture_recording_started
                    CaptureAction.STOP_RECORDING -> Res.string.camera_capture_recording_stopped
                }), Modifier.testTag("onboard-capture-result"), fontSize = 14.sp)
                is CameraRequest.Failed -> Text(request.message.resolve(), Modifier.testTag("onboard-capture-result"),
                    fontSize = 14.sp, color = MiuixTheme.colorScheme.error)
                CameraRequest.Idle -> Unit
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ controller.capture(CaptureAction.PHOTO) }, Modifier.weight(1f).heightIn(min = 48.dp).testTag("onboard-photo"),
                    enabled = enabled && storage?.canCapture == true && !state.storageBusy) { Text(tr(Res.string.take_photo)) }
                Button({ controller.capture(CaptureAction.START_RECORDING) }, Modifier.weight(1f).heightIn(min = 48.dp).testTag("onboard-record-start"),
                    enabled = enabled && storage?.canCapture == true && !state.storageBusy) { Text(tr(Res.string.start_recording)) }
            }
            Button({ controller.capture(CaptureAction.STOP_RECORDING) }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("onboard-record-stop"),
                enabled = enabled && !state.storageBusy && (storage == null || storage.recording || state.capture is CameraRequest.Failed)) {
                Text(tr(Res.string.stop_recording))
            }
            if (onAlbum != null) Button({ onClose(); onAlbum() }, Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .testTag("onboard-album-open")) { Text(tr(Res.string.album_browse)) }
        }
    }
}
