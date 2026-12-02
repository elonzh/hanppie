package cn.elonzh.hanppie.ui.design

import androidx.compose.runtime.*
import cn.elonzh.hanppie.ui.robot.device.LocalHomeAmbientMotion
import cn.elonzh.hanppie.ui.settings.AppearanceController

/** Layout/interaction suites settle deterministically without waiting on infinite ambient motion. */
@Composable
internal fun TestWorkbenchTheme(
    appearance: AppearanceController = remember { AppearanceController() },
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalHomeAmbientMotion provides false) {
        WorkbenchTheme(appearance, content)
    }
}
