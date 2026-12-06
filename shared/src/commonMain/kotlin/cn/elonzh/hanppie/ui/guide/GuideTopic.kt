package cn.elonzh.hanppie.ui.guide

import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.design.WorkbenchGlyph
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.StringResource

/** Read-only navigation intents. The manual never issues robot commands directly. */
internal enum class GuideDestination(val label: StringResource) {
    CONNECTION(Res.string.guide_open_connection),
    ROBOT(Res.string.guide_open_robot),
    ALBUM(Res.string.guide_open_album),
    SCRIPTS(Res.string.guide_open_scripts),
    HEALTH(Res.string.guide_open_health),
    ADDRESSING(Res.string.guide_open_addressing),
    CALIBRATION(Res.string.guide_open_calibration),
    FIRMWARE(Res.string.guide_open_firmware),
    ARM(Res.string.guide_open_arm),
}

internal data class GuideSection(
    val title: StringResource,
    val body: StringResource,
    val destination: GuideDestination? = null,
)

@Serializable
internal enum class GuideTopic(
    val title: StringResource,
    val summary: StringResource,
    val glyph: WorkbenchGlyph,
    val sections: List<GuideSection>,
) {
    CONNECTION(
        title = Res.string.guide_connection_title,
        summary = Res.string.guide_connection_summary,
        glyph = WorkbenchGlyph.WIFI,
        sections = listOf(
            GuideSection(Res.string.guide_connection_direct_title, Res.string.guide_connection_direct_body, GuideDestination.CONNECTION),
            GuideSection(Res.string.guide_connection_router_title, Res.string.guide_connection_router_body),
            GuideSection(Res.string.guide_connection_status_title, Res.string.guide_connection_status_body),
        ),
    ),
    DRIVING(
        title = Res.string.guide_driving_title,
        summary = Res.string.guide_driving_summary,
        glyph = WorkbenchGlyph.CROSSHAIR,
        sections = listOf(
            GuideSection(Res.string.guide_driving_controls_title, Res.string.guide_driving_controls_body, GuideDestination.ROBOT),
            GuideSection(Res.string.guide_driving_gear_fire_title, Res.string.guide_driving_gear_fire_body),
            GuideSection(Res.string.guide_driving_media_title, Res.string.guide_driving_media_body),
        ),
    ),
    VISION(
        title = Res.string.guide_vision_title,
        summary = Res.string.guide_vision_summary,
        glyph = WorkbenchGlyph.TRACKING,
        sections = listOf(
            GuideSection(Res.string.guide_vision_tracking_title, Res.string.guide_vision_tracking_body),
            GuideSection(Res.string.guide_vision_challenges_title, Res.string.guide_vision_challenges_body),
        ),
    ),
    MEDIA(
        title = Res.string.guide_media_title,
        summary = Res.string.guide_media_summary,
        glyph = WorkbenchGlyph.MEDIA_LIBRARY,
        sections = listOf(
            GuideSection(Res.string.guide_media_storage_title, Res.string.guide_media_storage_body),
            GuideSection(Res.string.guide_media_library_title, Res.string.guide_media_library_body, GuideDestination.ALBUM),
        ),
    ),
    SCRIPTS(
        title = Res.string.guide_scripts_title,
        summary = Res.string.guide_scripts_summary,
        glyph = WorkbenchGlyph.CODE,
        sections = listOf(
            GuideSection(Res.string.guide_scripts_python_title, Res.string.guide_scripts_python_body, GuideDestination.SCRIPTS),
            GuideSection(Res.string.guide_scripts_chat_title, Res.string.guide_scripts_chat_body),
        ),
    ),
    MAINTENANCE(
        title = Res.string.guide_maintenance_title,
        summary = Res.string.guide_maintenance_summary,
        glyph = WorkbenchGlyph.SETTINGS,
        sections = listOf(
            GuideSection(Res.string.guide_maintenance_status_title, Res.string.guide_maintenance_status_body, GuideDestination.HEALTH),
            GuideSection(Res.string.guide_maintenance_addressing_title, Res.string.guide_maintenance_addressing_body, GuideDestination.ADDRESSING),
            GuideSection(Res.string.guide_maintenance_calibration_title, Res.string.guide_maintenance_calibration_body, GuideDestination.CALIBRATION),
            GuideSection(Res.string.guide_maintenance_firmware_title, Res.string.guide_maintenance_firmware_body, GuideDestination.FIRMWARE),
            GuideSection(Res.string.guide_maintenance_accessories_title, Res.string.guide_maintenance_accessories_body, GuideDestination.ARM),
        ),
    ),
}
