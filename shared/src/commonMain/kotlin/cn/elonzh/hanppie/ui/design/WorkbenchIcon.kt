package cn.elonzh.hanppie.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Activity
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.ArrowRight
import com.composables.icons.lucide.ArrowUp
import com.composables.icons.lucide.ArrowDown
import com.composables.icons.lucide.ArrowLeftRight
import com.composables.icons.lucide.BatteryMedium
import com.composables.icons.lucide.Bot
import com.composables.icons.lucide.BookOpen
import com.composables.icons.lucide.Camera
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Signal
import com.composables.icons.lucide.SignalLow
import com.composables.icons.lucide.SignalMedium
import com.composables.icons.lucide.SignalZero
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.Circle
import com.composables.icons.lucide.ClipboardPaste
import com.composables.icons.lucide.CodeXml
import com.composables.icons.lucide.Copy
import com.composables.icons.lucide.Crosshair
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.Ellipsis
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.File
import com.composables.icons.lucide.FileInput
import com.composables.icons.lucide.FileOutput
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.Folder
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.Pencil
import com.composables.icons.lucide.Plug
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Router
import com.composables.icons.lucide.Save
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.SendHorizontal
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Square
import com.composables.icons.lucide.TextWrap
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.Upload
import com.composables.icons.lucide.Video
import com.composables.icons.lucide.VideoOff
import com.composables.icons.lucide.Volume2
import com.composables.icons.lucide.VolumeX
import com.composables.icons.lucide.Smartphone
import com.composables.icons.lucide.X
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.GripVertical
import com.composables.icons.lucide.Wifi
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal enum class WorkbenchGlyph {
    BACK, ADD, IMPORT, EXPORT, UPLOAD, DOWNLOAD, SAVE, EDIT, DELETE, STOP, ACTIVITY, CHEVRON_RIGHT, CHEVRON_DOWN, CHEVRON_UP,
    FILE, FILE_TEXT, FOLDER, REFRESH, MORE, OPEN, VIDEO, VIDEO_OFF, SPEAKER, MUTED, CAMERA, RECORD, RECORD_STOP,
    CROSSHAIR, SEARCH, CONNECT, WIFI, ROUTER, BATTERY, SIGNAL, SIGNAL_LOW, SIGNAL_MEDIUM, SIGNAL_UNKNOWN, PACKETS, MICROPHONE, SEND, ROBOT, CODE, CHAT, SETTINGS,
    PLAY, PAUSE, GRIP_VERTICAL, INFO, COPY, PASTE, ARROW_LEFT, ARROW_RIGHT, ARROW_UP, ARROW_DOWN, GUIDE, WRAP_TEXT,
    GYROSCOPE, TRACKING, VISION, CHALLENGE, MEDIA_LIBRARY, ROBOT_ARM, RECENTER_GIMBAL, CLOSE, CHECK,
}

internal val WorkbenchGlyph.icon: ImageVector get() = when (this) {
    WorkbenchGlyph.BACK -> Lucide.ArrowLeft
    WorkbenchGlyph.CLOSE -> Lucide.X
    WorkbenchGlyph.CHECK -> Lucide.Check
    WorkbenchGlyph.GYROSCOPE -> HanppieIcons.GyroscopeMotion
    WorkbenchGlyph.TRACKING -> HanppieIcons.ObjectTracking
    WorkbenchGlyph.VISION -> HanppieIcons.VisionScan
    WorkbenchGlyph.CHALLENGE -> HanppieIcons.ChallengeTrophy
    WorkbenchGlyph.MEDIA_LIBRARY -> HanppieIcons.MediaLibrary
    WorkbenchGlyph.ROBOT_ARM -> HanppieIcons.RobotArm
    WorkbenchGlyph.RECENTER_GIMBAL -> HanppieIcons.RecenterGimbal
    WorkbenchGlyph.GUIDE -> Lucide.BookOpen
    WorkbenchGlyph.ADD -> Lucide.Plus
    WorkbenchGlyph.IMPORT -> Lucide.FileInput
    WorkbenchGlyph.EXPORT -> Lucide.FileOutput
    WorkbenchGlyph.UPLOAD -> Lucide.Upload
    WorkbenchGlyph.DOWNLOAD -> Lucide.Download
    WorkbenchGlyph.SAVE -> Lucide.Save
    WorkbenchGlyph.EDIT -> Lucide.Pencil
    WorkbenchGlyph.DELETE -> Lucide.Trash2
    WorkbenchGlyph.STOP -> Lucide.Square
    WorkbenchGlyph.ACTIVITY -> Lucide.Activity
    WorkbenchGlyph.CHEVRON_RIGHT -> Lucide.ChevronRight
    WorkbenchGlyph.CHEVRON_DOWN -> Lucide.ChevronDown
    WorkbenchGlyph.CHEVRON_UP -> Lucide.ChevronUp
    WorkbenchGlyph.FILE -> Lucide.File
    WorkbenchGlyph.FILE_TEXT -> Lucide.FileText
    WorkbenchGlyph.FOLDER -> Lucide.Folder
    WorkbenchGlyph.REFRESH -> Lucide.RefreshCw
    WorkbenchGlyph.MORE -> Lucide.Ellipsis
    WorkbenchGlyph.OPEN -> Lucide.ExternalLink
    WorkbenchGlyph.VIDEO -> Lucide.Video
    WorkbenchGlyph.VIDEO_OFF -> Lucide.VideoOff
    WorkbenchGlyph.SPEAKER -> Lucide.Volume2
    WorkbenchGlyph.MUTED -> Lucide.VolumeX
    WorkbenchGlyph.CAMERA -> Lucide.Camera
    WorkbenchGlyph.RECORD -> HanppieIcons.Record
    WorkbenchGlyph.RECORD_STOP -> HanppieIcons.RecordStop
    WorkbenchGlyph.CROSSHAIR -> Lucide.Crosshair
    WorkbenchGlyph.SEARCH -> Lucide.Search
    WorkbenchGlyph.CONNECT -> Lucide.Plug
    WorkbenchGlyph.WIFI -> Lucide.Wifi
    WorkbenchGlyph.ROUTER -> Lucide.Router
    WorkbenchGlyph.BATTERY -> Lucide.BatteryMedium
    WorkbenchGlyph.SIGNAL -> Lucide.Signal
    WorkbenchGlyph.SIGNAL_LOW -> Lucide.SignalLow
    WorkbenchGlyph.SIGNAL_MEDIUM -> Lucide.SignalMedium
    WorkbenchGlyph.SIGNAL_UNKNOWN -> Lucide.SignalZero
    WorkbenchGlyph.PACKETS -> Lucide.ArrowLeftRight
    WorkbenchGlyph.MICROPHONE -> Lucide.Mic
    WorkbenchGlyph.SEND -> Lucide.SendHorizontal
    WorkbenchGlyph.ROBOT -> Lucide.Bot
    WorkbenchGlyph.CODE -> Lucide.CodeXml
    WorkbenchGlyph.CHAT -> Lucide.MessageSquare
    WorkbenchGlyph.SETTINGS -> Lucide.SlidersHorizontal
    WorkbenchGlyph.PLAY -> Lucide.Play
    WorkbenchGlyph.PAUSE -> Lucide.Pause
    WorkbenchGlyph.GRIP_VERTICAL -> Lucide.GripVertical
    WorkbenchGlyph.INFO -> Lucide.Info
    WorkbenchGlyph.COPY -> Lucide.Copy
    WorkbenchGlyph.PASTE -> Lucide.ClipboardPaste
    WorkbenchGlyph.ARROW_LEFT -> Lucide.ArrowLeft
    WorkbenchGlyph.ARROW_RIGHT -> Lucide.ArrowRight
    WorkbenchGlyph.ARROW_UP -> Lucide.ArrowUp
    WorkbenchGlyph.ARROW_DOWN -> Lucide.ArrowDown
    WorkbenchGlyph.WRAP_TEXT -> Lucide.TextWrap
}

@Composable
internal fun WorkbenchIconButton(
    label: String,
    glyph: WorkbenchGlyph,
    onClick: () -> Unit,
    enabled: Boolean = true,
    primary: Boolean = false,
    danger: Boolean = false,
    quiet: Boolean = false,
    tag: String? = null,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val background = when {
        danger -> colors.errorContainer
        primary -> colors.primary
        quiet -> Color.Transparent
        else -> colors.surfaceContainerHigh
    }
    val ink = when {
        danger -> colors.onErrorContainer
        primary -> colors.onPrimary
        quiet -> colors.onSurfaceVariantActions
        else -> colors.onSurfaceVariantActions
    }.copy(alpha = if (enabled) 1f else .38f)
    val visualSize = if (primary || danger) HanppieTheme.sizes.toolbarPrimaryVisual else HanppieTheme.sizes.toolbarVisual
    val iconSize = if (quiet) HanppieTheme.sizes.toolbarCompactIcon else HanppieTheme.sizes.toolbarIcon
    val tagged = if (tag == null) modifier else modifier.testTag(tag)
    Box(
        modifier = tagged.size(HanppieTheme.sizes.touchTarget)
            .clip(HanppieTheme.shapes.iconButton)
            .then(if (enabled) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .semantics {
                contentDescription = label
                role = Role.Button
                if (!enabled) disabled()
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(visualSize)
                .clip(HanppieTheme.shapes.iconButton)
                .background(if (background == Color.Transparent) Color.Transparent else background.copy(alpha = if (enabled) 1f else .35f)),
            contentAlignment = Alignment.Center,
        ) {
            WorkbenchIcon(glyph, ink, Modifier.size(iconSize))
        }
    }
}
/**
 * A secondary, in-place action (renaming a name, for example): a small icon that keeps the visual weight
 * of the text it belongs to instead of reading as a primary toolbar button.
 */
@Composable
internal fun WorkbenchSmallIconButton(
    label: String,
    glyph: WorkbenchGlyph,
    onClick: () -> Unit,
    enabled: Boolean = true,
    tag: String? = null,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier.then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .size(30.dp)
            .clip(RoundedCornerShape(50))
            .then(if (enabled) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .semantics {
                contentDescription = label
                role = Role.Button
                if (!enabled) disabled()
            },
        contentAlignment = Alignment.Center,
    ) {
        WorkbenchIcon(glyph, if (enabled) MiuixTheme.colorScheme.onSurfaceVariantSummary
            else MiuixTheme.colorScheme.disabledOnSurface, Modifier.size(17.dp))
    }
}

@Composable
internal fun WorkbenchIcon(
    glyph: WorkbenchGlyph,
    color: Color = MiuixTheme.colorScheme.onSurface,
    modifier: Modifier = Modifier,
) {
    Icon(glyph.icon, contentDescription = null, modifier = modifier.size(24.dp), tint = color)
}
