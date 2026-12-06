package cn.elonzh.hanppie.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.robot.media.CameraPhotoSize
import cn.elonzh.hanppie.robot.media.VideoTransmissionRate
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.robot.camera.CameraRequest
import cn.elonzh.hanppie.ui.robot.camera.RobotCameraController
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun CameraImagingContent(controller: RobotCameraController, connected: Boolean, enabled: Boolean,
    storageReading: Boolean, canSwitch: Boolean) {
    val state by controller.state.collectAsState()
    SettingsGroup(tr(Res.string.camera_imaging)) {
        Column(Modifier.fillMaxWidth().testTag("camera-imaging")) {
            if (!connected) {
                Text(
                    tr(Res.string.camera_settings_connect_first),
                    Modifier.padding(16.dp),
                    fontSize = 14.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            } else {
                val imaging = state.imaging
                Text(
                    tr(Res.string.camera_video_format, imaging?.resolution?.let { "${it.label} · 30 fps" } ?: tr(Res.string.unknown)),
                    Modifier.padding(horizontal = 16.dp, vertical = 14.dp).testTag("camera-video-format"),
                    fontSize = 14.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                SettingsDivider()
                val idle = state.storage?.let { !it.recording && !it.shooting && !it.formatting } == true && !state.storageBusy
                if (imaging == null) {
                    Text(
                        tr(Res.string.camera_imaging_wait),
                        Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        fontSize = 14.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                } else {
                    SettingsDropdown(
                        label = tr(Res.string.camera_photo_size),
                        tag = "camera-photo-size",
                        selected = imaging.photo?.name ?: tr(Res.string.unknown),
                        values = CameraPhotoSize.entries.map { it.name to it.label },
                        enabled = enabled && idle,
                    ) { controller.setPhotoSize(CameraPhotoSize.valueOf(it)) }
                    ImagingRequestStatus(state.photoSize, "camera-photo-result")
                    SettingsDivider()
                    val names = listOf(tr(Res.string.camera_main), tr(Res.string.camera_secondary))
                    if (imaging.availableCameras.size > 1) {
                        SettingsDropdown(
                            label = tr(Res.string.camera_source),
                            tag = "camera-source",
                            selected = imaging.cameraIndex.toString().takeIf { imaging.cameraIndex in 0..1 } ?: tr(Res.string.unknown),
                            values = imaging.availableCameras.map { it.toString() to names[it] },
                            enabled = enabled && idle && !storageReading && canSwitch,
                        ) { controller.switchCamera(it.toInt()) }
                        if (!canSwitch) {
                            Text(
                                tr(Res.string.camera_switch_task_active),
                                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                                fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        } else if (!idle || storageReading) {
                            Text(
                                tr(Res.string.camera_switch_busy),
                                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                                fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    } else {
                        Text(
                            tr(Res.string.camera_source_value, names.getOrNull(imaging.cameraIndex) ?: tr(Res.string.unknown)),
                            Modifier.padding(horizontal = 16.dp, vertical = 14.dp).testTag("camera-source-value"),
                            fontSize = 14.sp,
                        )
                    }
                    ImagingRequestStatus(state.cameraSwitch, "camera-switch-result")
                }
                SettingsDivider()
                val videoBusy = state.transmissionRate == CameraRequest.Loading || state.keyFrame == CameraRequest.Loading
                SettingsDropdown(
                    label = tr(Res.string.camera_transmission_rate),
                    tag = "camera-transmission-rate",
                    selected = (state.transmissionRate as? CameraRequest.Value)?.value?.name ?: tr(Res.string.camera_rate_choose),
                    values = VideoTransmissionRate.entries.map { it.name to it.label },
                    enabled = enabled && !videoBusy,
                ) { controller.setTransmissionRate(VideoTransmissionRate.valueOf(it)) }
                ImagingRequestStatus(state.transmissionRate, "camera-rate-result")
                SettingsDivider()
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = controller::requestKeyFrame,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("camera-request-keyframe"),
                        enabled = enabled && !videoBusy,
                    ) {
                        Text(tr(Res.string.camera_keyframe))
                    }
                    ImagingRequestStatus(state.keyFrame, "camera-keyframe-result", inset = false)
                }
            }
        }
    }
}

@Composable
private fun ImagingRequestStatus(request: CameraRequest<*>, tag: String, inset: Boolean = true) {
    val padding = if (inset) Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp) else Modifier
    when (request) {
        CameraRequest.Loading -> Text(tr(Res.string.camera_imaging_applying), padding.testTag(tag), fontSize = 13.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        is CameraRequest.Failed -> Text(request.message.resolve(), padding.testTag(tag), fontSize = 13.sp,
            color = MiuixTheme.colorScheme.error)
        is CameraRequest.Value -> Unit
        CameraRequest.Idle -> Unit
    }
}
