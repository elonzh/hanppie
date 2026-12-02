package cn.elonzh.hanppie.ui.design

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.theme.TextStyles
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.defaultTextStyles
import top.yukonga.miuix.kmp.theme.lightColorScheme

/** Graphite Orange is the branded surface layer over Miuix, not a replacement component system. */
internal object HanppieDesignTokens {
    object Light {
        val CodeKeyword = Color(0xff91401c)
        val CodeString = Color(0xff28664c)
        val CodeNumber = Color(0xff5551a0)
        val Success = Color(0xff20865c)
        val NeutralStatus = Color(0xff8a949e)
        val Background = Color(0xfff3f5f7)
        val Surface = Color(0xffffffff)
        val SurfaceMuted = Color(0xffe9edf1)
        val Ink = Color(0xff20242b)
        val MutedInk = Color(0xff5c6670)
        val Accent = Color(0xffdf6b38)
        val Information = Color(0xff688b99)
        val Outline = Color(0xffb9c1c9)
        val Divider = Color(0xffd8dde3)
    }

    object Dark {
        val CodeKeyword = Color(0xffffac80)
        val CodeString = Color(0xff94c9a9)
        val CodeNumber = Color(0xffbdb5ff)
        val Success = Color(0xff4cc994)
        val NeutralStatus = Color(0xff6f7a85)
        val Background = Color(0xff11161c)
        val Surface = Color(0xff1c232b)
        val SurfaceRaised = Color(0xff27313a)
        val Ink = Color(0xffe7ecf1)
        val MutedInk = Color(0xffa8b1ba)
        val Accent = Color(0xffe0713c)
        val Information = Color(0xff6f929d)
        val Outline = Color(0xff46515c)
        val Divider = Color(0xff303944)
    }

    val CompactBreakpoint = 720.dp
    val CompactHeightBreakpoint = 440.dp
    val PageMaxWidth = 1080.dp
    val SettingsFormMaxWidth = 760.dp
    val PagePaddingCompact = 16.dp
    val PagePaddingExpanded = 28.dp
    val CardRadius = 20.dp
    val EditorRadius = 14.dp
    val ControlRadius = 12.dp
    val TouchTarget = 48.dp
    val ToolbarVisualSize = 36.dp
    val ToolbarPrimaryVisualSize = 38.dp
    val TopBarDenseHeight = 48.dp
    val TopBarCompactHeight = 52.dp
    val TopBarExpandedHeight = 64.dp
    val ScenePillHeight = 36.dp
    val RemoteStick = 132.dp
    val RemoteStickCompactMin = 96.dp
    val RemoteStickCompactMax = 116.dp
    val RemoteEdgePadding = 16.dp
    val RemoteEdgePaddingCompact = 8.dp
    val RemoteTaskSideMaxWidth = 200.dp
    val RemoteHudSurface = Color(0xff1c232b)
    val RemoteHudContent = Color(0xfff4f7fa)
    val RemoteHudMuted = Color(0xffb7c0c8)
    val RemoteHudDanger = Color(0xffff7165)
    val SceneAccent = Color(0xffe97635)
    val SceneOnAccent = Color(0xff201a16)
    val SceneGlassSurface = Color(0xff14191f)
    const val RemoteHudAlpha = 0.60f
}

/** Semantic theme colors extending Miuix's ColorScheme for syntax, status, navigation, and 3D scene overlays. */
@Immutable
internal data class HanppieSemanticColors(
    val dark: Boolean,
    val accentText: Color,
    val success: Color,
    val neutralStatus: Color,
    val codeKeyword: Color,
    val codeString: Color,
    val codeNumber: Color,
    val codeGutterSurface: Color,
    val codeDivider: Color,
    val navContainer: Color,
    val navActiveIndicator: Color,
    val navActiveContent: Color,
    val navInactiveContent: Color,
    val sceneGlass: Color,
    val sceneGlassBorder: Color,
    val sceneContent: Color,
    val sceneMuted: Color,
    val sceneAccent: Color,
    val sceneOnAccent: Color,
    val sceneScrimTop: Color,
    val sceneScrimBottom: Color,
    val hudSurface: Color,
    val hudContent: Color,
    val hudMuted: Color,
    val hudDanger: Color,
)

internal fun hanppieSemanticColors(dark: Boolean): HanppieSemanticColors =
    if (dark) {
        HanppieSemanticColors(
            dark = true,
            accentText = GraphiteOrangeDarkColors.onPrimaryVariant,
            success = HanppieDesignTokens.Dark.Success,
            neutralStatus = HanppieDesignTokens.Dark.NeutralStatus,
            codeKeyword = HanppieDesignTokens.Dark.CodeKeyword,
            codeString = HanppieDesignTokens.Dark.CodeString,
            codeNumber = HanppieDesignTokens.Dark.CodeNumber,
            codeGutterSurface = GraphiteOrangeDarkColors.surfaceVariant,
            codeDivider = HanppieDesignTokens.Dark.Divider,
            navContainer = GraphiteOrangeDarkColors.surfaceVariant,
            navActiveIndicator = GraphiteOrangeDarkColors.primaryVariant,
            navActiveContent = GraphiteOrangeDarkColors.onPrimaryVariant,
            navInactiveContent = GraphiteOrangeDarkColors.onSurfaceVariantSummary,
            sceneGlass = HanppieDesignTokens.SceneGlassSurface.copy(alpha = 0.62f),
            sceneGlassBorder = Color.White.copy(alpha = 0.16f),
            sceneContent = HanppieDesignTokens.RemoteHudContent,
            sceneMuted = HanppieDesignTokens.RemoteHudContent.copy(alpha = 0.80f),
            sceneAccent = HanppieDesignTokens.SceneAccent,
            sceneOnAccent = HanppieDesignTokens.SceneOnAccent,
            sceneScrimTop = Color.Black.copy(alpha = 0.44f),
            sceneScrimBottom = Color.Black.copy(alpha = 0.56f),
            hudSurface = HanppieDesignTokens.RemoteHudSurface,
            hudContent = HanppieDesignTokens.RemoteHudContent,
            hudMuted = HanppieDesignTokens.RemoteHudMuted,
            hudDanger = HanppieDesignTokens.RemoteHudDanger,
        )
    } else {
        HanppieSemanticColors(
            dark = false,
            accentText = GraphiteOrangeLightColors.onPrimaryVariant,
            success = HanppieDesignTokens.Light.Success,
            neutralStatus = HanppieDesignTokens.Light.NeutralStatus,
            codeKeyword = HanppieDesignTokens.Light.CodeKeyword,
            codeString = HanppieDesignTokens.Light.CodeString,
            codeNumber = HanppieDesignTokens.Light.CodeNumber,
            codeGutterSurface = GraphiteOrangeLightColors.surfaceVariant.copy(alpha = 0.55f),
            codeDivider = HanppieDesignTokens.Light.Divider,
            navContainer = GraphiteOrangeLightColors.surfaceVariant,
            navActiveIndicator = GraphiteOrangeLightColors.primaryVariant,
            navActiveContent = GraphiteOrangeLightColors.onPrimaryVariant,
            navInactiveContent = GraphiteOrangeLightColors.onSurfaceVariantSummary,
            sceneGlass = HanppieDesignTokens.SceneGlassSurface.copy(alpha = 0.58f),
            sceneGlassBorder = Color.White.copy(alpha = 0.18f),
            sceneContent = HanppieDesignTokens.RemoteHudContent,
            sceneMuted = HanppieDesignTokens.RemoteHudContent.copy(alpha = 0.82f),
            sceneAccent = HanppieDesignTokens.SceneAccent,
            sceneOnAccent = HanppieDesignTokens.SceneOnAccent,
            sceneScrimTop = Color.Black.copy(alpha = 0.44f),
            sceneScrimBottom = Color.Black.copy(alpha = 0.56f),
            hudSurface = HanppieDesignTokens.RemoteHudSurface,
            hudContent = HanppieDesignTokens.RemoteHudContent,
            hudMuted = HanppieDesignTokens.RemoteHudMuted,
            hudDanger = HanppieDesignTokens.RemoteHudDanger,
        )
    }

/** Shared semantic type scale aligned with MiuixTextStyles so screens avoid ad-hoc font sizes. */
@Immutable
internal data class HanppieTypography(
    val pageTitleCompact: TextStyle = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold),
    val pageTitleExpanded: TextStyle = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold),
    val subPageTitleCompact: TextStyle = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    val subPageTitleExpanded: TextStyle = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    val sectionTitle: TextStyle = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    val cardTitle: TextStyle = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold),
    val body: TextStyle = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal),
    val bodySecondary: TextStyle = TextStyle(fontSize = 13.sp, lineHeight = 19.sp, fontWeight = FontWeight.Normal),
    val caption: TextStyle = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal),
    val label: TextStyle = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium),
    val labelCompact: TextStyle = TextStyle(fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium),
    val overline: TextStyle = TextStyle(fontSize = 10.sp, lineHeight = 13.sp, letterSpacing = 2.5.sp, fontWeight = FontWeight.Medium),
    val code: TextStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.5.sp, lineHeight = 20.sp),
    val codeCompact: TextStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 18.sp),
    val codeMeta: TextStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp),
)

internal fun hanppieTextStyles(typography: HanppieTypography = HanppieTypography()): TextStyles =
    defaultTextStyles(
        title2 = typography.pageTitleExpanded,
        title3 = typography.subPageTitleExpanded,
        title4 = typography.subPageTitleCompact,
        subtitle = typography.sectionTitle,
        body1 = typography.body,
        body2 = typography.bodySecondary,
        footnote1 = typography.caption,
        footnote2 = typography.label,
    )

@Immutable
internal object HanppieShapes {
    val card = RoundedCornerShape(HanppieDesignTokens.CardRadius)
    val editor = RoundedCornerShape(HanppieDesignTokens.EditorRadius)
    val control = RoundedCornerShape(HanppieDesignTokens.ControlRadius)
    val iconButton = RoundedCornerShape(11.dp)
    val navIndicator = RoundedCornerShape(14.dp)
    val pill = RoundedCornerShape(50)
}

@Immutable
internal object HanppieSpacing {
    val xxs: Dp = 2.dp
    val xs: Dp = 4.dp
    val sm: Dp = 8.dp
    val md: Dp = 12.dp
    val lg: Dp = 16.dp
    val xl: Dp = 24.dp
}

@Immutable
internal object HanppieSizes {
    val touchTarget: Dp = HanppieDesignTokens.TouchTarget
    val toolbarVisual: Dp = HanppieDesignTokens.ToolbarVisualSize
    val toolbarPrimaryVisual: Dp = HanppieDesignTokens.ToolbarPrimaryVisualSize
    val toolbarIcon: Dp = 20.dp
    val toolbarCompactIcon: Dp = 18.dp
    val scenePillHeight: Dp = HanppieDesignTokens.ScenePillHeight
    fun topBarHeight(compact: Boolean, dense: Boolean): Dp = when {
        dense -> HanppieDesignTokens.TopBarDenseHeight
        compact -> HanppieDesignTokens.TopBarCompactHeight
        else -> HanppieDesignTokens.TopBarExpandedHeight
    }
}

internal val LocalHanppieColors = staticCompositionLocalOf { hanppieSemanticColors(dark = false) }
internal val LocalHanppieTypography = staticCompositionLocalOf { HanppieTypography() }

/** Single access point for Hanppie's semantic theme layer over MiuixTheme. */
internal object HanppieTheme {
    val colors: HanppieSemanticColors
        @Composable @ReadOnlyComposable get() = LocalHanppieColors.current

    val typography: HanppieTypography
        @Composable @ReadOnlyComposable get() = LocalHanppieTypography.current

    val shapes: HanppieShapes get() = HanppieShapes
    val spacing: HanppieSpacing get() = HanppieSpacing
    val sizes: HanppieSizes get() = HanppieSizes
}

internal val GraphiteOrangeLightColors = lightColorScheme(
    primary = HanppieDesignTokens.Light.Accent,
    onPrimary = Color(0xff2b1308),
    primaryVariant = Color(0xfff2d8cc),
    onPrimaryVariant = Color(0xff713016),
    primaryContainer = HanppieDesignTokens.Light.Accent,
    onPrimaryContainer = Color(0xff2b1308),
    disabledPrimary = Color(0xffead0c4),
    disabledOnPrimary = Color(0xff86695c),
    disabledPrimaryButton = Color(0xffead0c4),
    disabledOnPrimaryButton = Color(0xff86695c),
    secondary = Color(0xffdde5e8),
    onSecondary = Color(0xff223038),
    secondaryVariant = Color(0xffe8eef0),
    onSecondaryVariant = Color(0xff364850),
    secondaryContainer = Color(0xffdde5e8),
    onSecondaryContainer = Color(0xff364850),
    secondaryContainerVariant = Color(0xffe8eef0),
    onSecondaryContainerVariant = Color(0xff4b5d65),
    disabledSecondary = Color(0xffeef1f4),
    disabledOnSecondary = Color(0xff89939d),
    disabledSecondaryVariant = Color(0xffeef1f4),
    disabledOnSecondaryVariant = Color(0xff89939d),
    tertiaryContainer = Color(0xffdce9ed),
    onTertiaryContainer = Color(0xff315763),
    background = HanppieDesignTokens.Light.Background,
    onBackground = HanppieDesignTokens.Light.Ink,
    onBackgroundVariant = HanppieDesignTokens.Light.MutedInk,
    surface = HanppieDesignTokens.Light.Background,
    onSurface = HanppieDesignTokens.Light.Ink,
    surfaceVariant = HanppieDesignTokens.Light.SurfaceMuted,
    onSurfaceSecondary = HanppieDesignTokens.Light.MutedInk,
    onSurfaceVariantSummary = HanppieDesignTokens.Light.MutedInk,
    onSurfaceVariantActions = Color(0xff46515b),
    surfaceContainer = HanppieDesignTokens.Light.Surface,
    onSurfaceContainer = HanppieDesignTokens.Light.Ink,
    onSurfaceContainerVariant = HanppieDesignTokens.Light.MutedInk,
    surfaceContainerHigh = Color(0xffeef1f4),
    onSurfaceContainerHigh = Color(0xff46515b),
    surfaceContainerHighest = Color(0xffe2e7eb),
    onSurfaceContainerHighest = HanppieDesignTokens.Light.Ink,
    outline = HanppieDesignTokens.Light.Outline,
    dividerLine = HanppieDesignTokens.Light.Divider,
    error = Color(0xffb3261e),
    onError = Color.White,
    errorContainer = Color(0xfff9dedc),
    onErrorContainer = Color(0xff410e0b),
)

internal val GraphiteOrangeDarkColors = darkColorScheme(
    primary = HanppieDesignTokens.Dark.Accent,
    onPrimary = Color(0xff2a1408),
    primaryVariant = Color(0xff4a2d20),
    onPrimaryVariant = Color(0xffffb995),
    primaryContainer = HanppieDesignTokens.Dark.Accent,
    onPrimaryContainer = Color(0xff2a1408),
    disabledPrimary = Color(0xff4a2d20),
    disabledOnPrimary = Color(0xffa98370),
    disabledPrimaryButton = Color(0xff4a2d20),
    disabledOnPrimaryButton = Color(0xffa98370),
    secondary = Color(0xff29343c),
    onSecondary = HanppieDesignTokens.Dark.Ink,
    secondaryVariant = Color(0xff243039),
    onSecondaryVariant = HanppieDesignTokens.Dark.Ink,
    secondaryContainer = Color(0xff29343c),
    onSecondaryContainer = HanppieDesignTokens.Dark.MutedInk,
    secondaryContainerVariant = Color(0xff243039),
    onSecondaryContainerVariant = HanppieDesignTokens.Dark.MutedInk,
    disabledSecondary = Color(0xff1a2128),
    disabledOnSecondary = Color(0xff77818a),
    disabledSecondaryVariant = Color(0xff1a2128),
    disabledOnSecondaryVariant = Color(0xff77818a),
    tertiaryContainer = Color(0xff24383f),
    onTertiaryContainer = Color(0xffa9c5ce),
    background = HanppieDesignTokens.Dark.Background,
    onBackground = HanppieDesignTokens.Dark.Ink,
    onBackgroundVariant = HanppieDesignTokens.Dark.MutedInk,
    surface = HanppieDesignTokens.Dark.Background,
    onSurface = HanppieDesignTokens.Dark.Ink,
    surfaceVariant = Color(0xff171d24),
    onSurfaceSecondary = HanppieDesignTokens.Dark.MutedInk,
    onSurfaceVariantSummary = HanppieDesignTokens.Dark.MutedInk,
    onSurfaceVariantActions = Color(0xffbdc7d0),
    surfaceContainer = HanppieDesignTokens.Dark.Surface,
    onSurfaceContainer = HanppieDesignTokens.Dark.Ink,
    onSurfaceContainerVariant = HanppieDesignTokens.Dark.MutedInk,
    surfaceContainerHigh = HanppieDesignTokens.Dark.SurfaceRaised,
    onSurfaceContainerHigh = HanppieDesignTokens.Dark.MutedInk,
    surfaceContainerHighest = Color(0xff303b45),
    onSurfaceContainerHighest = HanppieDesignTokens.Dark.Ink,
    outline = HanppieDesignTokens.Dark.Outline,
    dividerLine = HanppieDesignTokens.Dark.Divider,
    error = Color(0xffffb4ab),
    onError = Color(0xff690005),
    errorContainer = Color(0xff73322c),
    onErrorContainer = Color(0xffffdad6),
)
