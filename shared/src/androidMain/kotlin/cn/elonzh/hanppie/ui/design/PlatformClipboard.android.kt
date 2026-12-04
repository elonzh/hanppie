package cn.elonzh.hanppie.ui.design

import android.content.ClipData
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.toClipEntry

internal actual fun plainTextClipEntry(text: String): ClipEntry =
    ClipData.newPlainText("", text).toClipEntry()

internal actual fun ClipEntry.readPlainText(): String? =
    if (clipData.itemCount > 0) clipData.getItemAt(0)?.text?.toString() else null
