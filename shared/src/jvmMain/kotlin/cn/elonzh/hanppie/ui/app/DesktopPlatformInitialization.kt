package cn.elonzh.hanppie.ui.app

import cn.elonzh.hanppie.virtual.VirtualScenario
import io.github.vinceglb.filekit.FileKit

internal val desktopDemo = (System.getenv("HANPPIE_DEMO") ?: System.getProperty("hanppie.demo"))
    ?.let(VirtualScenario::parse)

fun initializeDesktopPlatform() {
    FileKit.init(if (desktopDemo == null) "cn.elonzh.hanppie" else "cn.elonzh.hanppie.demo")
}
