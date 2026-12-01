package cn.elonzh.hanppie.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import cn.elonzh.hanppie.ui.settings.AppearanceController
import cn.elonzh.hanppie.ui.settings.LocalAppearance
import top.yukonga.miuix.kmp.squircle.LocalSquircleEnabled
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal fun appearanceColors(dark: Boolean): Colors =
    if (dark) GraphiteOrangeDarkColors else GraphiteOrangeLightColors

@Composable internal expect fun ApplyPlatformAppearance(dark: Boolean)

internal val LocalSystemBarDarkOverride = staticCompositionLocalOf<MutableState<Boolean?>?> { null }
internal val LocalSystemBarDark = compositionLocalOf { false }

@Composable
internal fun WorkbenchTheme(
    appearance: AppearanceController = remember { AppearanceController() },
    content: @Composable () -> Unit,
) {
    val settings = appearance.settings
    val dark = settings.nightMode.isDark(isSystemInDarkTheme())
    val colors = remember(dark) { appearanceColors(dark) }
    val semanticColors = remember(dark) { hanppieSemanticColors(dark) }
    val typography = remember { HanppieTypography() }
    val textStyles = remember(typography) { hanppieTextStyles(typography) }
    val darkOverride = remember { mutableStateOf<Boolean?>(null) }
    val effectiveSystemBarDark = darkOverride.value ?: (colors.background.luminance() < .179f)
    ApplyPlatformAppearance(effectiveSystemBarDark)
    // Miuix 0.9.3's shader path links an older Skia ABI; use its round-rect renderer.
    CompositionLocalProvider(
        LocalSquircleEnabled provides false,
        LocalAppearance provides appearance,
        LocalSystemBarDarkOverride provides darkOverride,
        LocalSystemBarDark provides effectiveSystemBarDark,
        LocalHanppieColors provides semanticColors,
        LocalHanppieTypography provides typography,
    ) {
        MiuixTheme(colors = colors, textStyles = textStyles) {
            CompositionLocalProvider(LocalContentColor provides MiuixTheme.colorScheme.onBackground) {
                Box(Modifier.background(MiuixTheme.colorScheme.background)) { content() }
            }
        }
    }
}
