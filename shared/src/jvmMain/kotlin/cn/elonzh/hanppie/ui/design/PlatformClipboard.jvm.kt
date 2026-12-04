package cn.elonzh.hanppie.ui.design

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable

@OptIn(ExperimentalComposeUiApi::class)
internal actual fun plainTextClipEntry(text: String): ClipEntry =
    ClipEntry(StringSelection(text))

@OptIn(ExperimentalComposeUiApi::class)
internal actual fun ClipEntry.readPlainText(): String? = runCatching {
    val transferable = nativeClipEntry as? Transferable ?: return null
    if (transferable.isDataFlavorSupported(DataFlavor.stringFlavor)) {
        transferable.getTransferData(DataFlavor.stringFlavor) as? String
    } else null
}.getOrNull()
