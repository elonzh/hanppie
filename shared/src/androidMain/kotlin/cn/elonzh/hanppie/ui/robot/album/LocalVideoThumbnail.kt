package cn.elonzh.hanppie.ui.robot.album

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import java.io.ByteArrayOutputStream

internal actual suspend fun localVideoThumbnail(path: String): ByteArray {
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(path)
        val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        // Decode past any leading 5-frame GDR intra-refresh wave (~170 ms at 30 fps) so thumbnails are never green-bottomed.
        val targetUs = if (durationMs > 350L) minOf(500_000L, durationMs * 1000L / 3L) else 0L
        val frame = checkNotNull(
            retriever.getFrameAtTime(targetUs, MediaMetadataRetriever.OPTION_CLOSEST)
                ?: retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST)
                ?: retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC),
        )
        try { return ByteArrayOutputStream().use { output ->
            check(frame.compress(Bitmap.CompressFormat.PNG, 100, output)); output.toByteArray()
        } } finally { frame.recycle() }
    } finally { retriever.release() }
}
