@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package cn.elonzh.hanppie.ui.robot.album

import cn.elonzh.hanppie.ui.platform.toByteArray
import platform.AVFoundation.AVAssetImageGenerator
import platform.AVFoundation.AVURLAsset
import platform.CoreGraphics.CGImageRelease
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMake
import platform.Foundation.NSURL
import platform.UIKit.UIImage
import platform.UIKit.UIImagePNGRepresentation

internal actual suspend fun localVideoThumbnail(path: String): ByteArray {
    val asset = AVURLAsset.URLAssetWithURL(NSURL.fileURLWithPath(path), null)
    val generator = AVAssetImageGenerator(asset).apply {
        appliesPreferredTrackTransform = true
        requestedTimeToleranceBefore = CMTimeMake(0, 1)
        requestedTimeToleranceAfter = CMTimeMake(0, 1)
    }
    val durationSec = CMTimeGetSeconds(asset.duration)
    val targetMs = if (durationSec.isFinite() && durationSec > 0.35) minOf(500L, (durationSec * 1000.0 / 3.0).toLong()) else 0L
    val image = checkNotNull(
        generator.copyCGImageAtTime(CMTimeMake(targetMs, 1000), null, null)
            ?: generator.copyCGImageAtTime(CMTimeMake(0, 1), null, null),
    )
    try { return checkNotNull(UIImagePNGRepresentation(UIImage.imageWithCGImage(image))).toByteArray() }
    finally { CGImageRelease(image) }
}
