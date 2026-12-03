package cn.elonzh.hanppie.ui.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Custom 24dp vector icons aligned with Lucide's 2dp rounded-stroke language for cockpit semantics. */
internal object HanppieIcons {
    private val ink = SolidColor(Color.White)

    private fun vector(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply(block).build()

    private fun ImageVector.Builder.stroke(width: Float = 2f, block: PathBuilder.() -> Unit) {
        path(
            fill = null,
            stroke = ink,
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block,
        )
    }

    private fun ImageVector.Builder.filled(block: PathBuilder.() -> Unit) {
        path(fill = ink, pathBuilder = block)
    }

    private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
        moveTo(cx + r, cy)
        arcTo(r, r, 0f, isMoreThanHalf = true, isPositiveArc = true, cx - r, cy)
        arcTo(r, r, 0f, isMoreThanHalf = true, isPositiveArc = true, cx + r, cy)
        close()
    }

    /** Camera record glyph: crisp outer ring with solid inner recording dot. */
    val Record: ImageVector by lazy {
        vector("HanppieRecord") {
            stroke(1.75f) { circle(12f, 12f, 9f) }
            filled { circle(12f, 12f, 5f) }
        }
    }

    /** Active recording stop glyph: outer ring with solid rounded square inside. */
    val RecordStop: ImageVector by lazy {
        vector("HanppieRecordStop") {
            stroke(1.75f) { circle(12f, 12f, 9f) }
            filled {
                moveTo(9.5f, 8f)
                horizontalLineTo(14.5f)
                quadTo(16f, 8f, 16f, 9.5f)
                verticalLineTo(14.5f)
                quadTo(16f, 16f, 14.5f, 16f)
                horizontalLineTo(9.5f)
                quadTo(8f, 16f, 8f, 14.5f)
                verticalLineTo(9.5f)
                quadTo(8f, 8f, 9.5f, 8f)
                close()
            }
        }
    }

    /** Object tracking glyph: viewfinder corner brackets framing a person target. */
    val ObjectTracking: ImageVector by lazy {
        vector("HanppieObjectTracking") {
            stroke(2f) {
                // Four viewfinder corners
                moveTo(4f, 8f); verticalLineTo(6f); quadTo(4f, 4f, 6f, 4f); horizontalLineTo(8f)
                moveTo(16f, 4f); horizontalLineTo(18f); quadTo(20f, 4f, 20f, 6f); verticalLineTo(8f)
                moveTo(20f, 16f); verticalLineTo(18f); quadTo(20f, 20f, 18f, 20f); horizontalLineTo(16f)
                moveTo(8f, 20f); horizontalLineTo(6f); quadTo(4f, 20f, 4f, 18f); verticalLineTo(16f)
                // Target person silhouette
                circle(12f, 9.5f, 2.2f)
                moveTo(8f, 16.5f)
                curveTo(8f, 14.3f, 9.8f, 13f, 12f, 13f)
                curveTo(14.2f, 13f, 16f, 14.3f, 16f, 16.5f)
            }
        }
    }

    /** Computer vision glyph: viewfinder brackets framing an eye. */
    val VisionScan: ImageVector by lazy {
        vector("HanppieVisionScan") {
            stroke(2f) {
                moveTo(3f, 7f); verticalLineTo(5f); quadTo(3f, 3f, 5f, 3f); horizontalLineTo(7f)
                moveTo(17f, 3f); horizontalLineTo(19f); quadTo(21f, 3f, 21f, 5f); verticalLineTo(7f)
                moveTo(21f, 17f); verticalLineTo(19f); quadTo(21f, 21f, 19f, 21f); horizontalLineTo(17f)
                moveTo(7f, 21f); horizontalLineTo(5f); quadTo(3f, 21f, 3f, 19f); verticalLineTo(17f)
                // Eye contour
                moveTo(6.5f, 12f)
                curveTo(8f, 9.4f, 9.9f, 8.2f, 12f, 8.2f)
                curveTo(14.1f, 8.2f, 16f, 9.4f, 17.5f, 12f)
                curveTo(16f, 14.6f, 14.1f, 15.8f, 12f, 15.8f)
                curveTo(9.9f, 15.8f, 8f, 14.6f, 6.5f, 12f)
                close()
            }
            filled { circle(12f, 12f, 1.7f) }
        }
    }

    /** Challenge mode glyph: clean trophy cup. */
    val ChallengeTrophy: ImageVector by lazy {
        vector("HanppieChallengeTrophy") {
            stroke(2f) {
                // Cup body
                moveTo(7f, 4f); horizontalLineTo(17f); verticalLineTo(10f)
                curveTo(17f, 12.8f, 14.8f, 15f, 12f, 15f)
                curveTo(9.2f, 15f, 7f, 12.8f, 7f, 10f)
                close()
                // Handles
                moveTo(7f, 6f); horizontalLineTo(4.5f)
                curveTo(4.5f, 9.2f, 5.6f, 10.8f, 7f, 11f)
                moveTo(17f, 6f); horizontalLineTo(19.5f)
                curveTo(19.5f, 9.2f, 18.4f, 10.8f, 17f, 11f)
                // Stem & base
                moveTo(12f, 15f); verticalLineTo(19.5f)
                moveTo(8f, 20f); horizontalLineTo(16f)
            }
        }
    }

    /** Gyroscope aim glyph: phone flanked by curved tilt-motion arcs. */
    val GyroscopeMotion: ImageVector by lazy {
        vector("HanppieGyroscopeMotion") {
            stroke(1.9f) {
                // Phone outline
                moveTo(9.5f, 4.5f); horizontalLineTo(14.5f)
                quadTo(16.2f, 4.5f, 16.2f, 6.2f); verticalLineTo(17.8f)
                quadTo(16.2f, 19.5f, 14.5f, 19.5f); horizontalLineTo(9.5f)
                quadTo(7.8f, 19.5f, 7.8f, 17.8f); verticalLineTo(6.2f)
                quadTo(7.8f, 4.5f, 9.5f, 4.5f); close()
                moveTo(11f, 16.5f); horizontalLineTo(13f)
                // Left & right motion arcs with subtle tilt tips
                moveTo(4.6f, 8.2f)
                curveTo(3f, 10.4f, 3f, 13.6f, 4.6f, 15.8f)
                moveTo(3.2f, 9.6f); lineTo(4.6f, 8.2f); lineTo(5.2f, 10.2f)
                moveTo(19.4f, 8.2f)
                curveTo(21f, 10.4f, 21f, 13.6f, 19.4f, 15.8f)
                moveTo(20.8f, 14.4f); lineTo(19.4f, 15.8f); lineTo(18.8f, 13.8f)
            }
        }
    }

    /** Media library glyph: gallery photo frame with mountain peaks and sun. */
    val MediaLibrary: ImageVector by lazy {
        vector("HanppieMediaLibrary") {
            stroke(2f) {
                // Frame
                moveTo(5f, 4f); horizontalLineTo(19f)
                quadTo(21f, 4f, 21f, 6f); verticalLineTo(18f)
                quadTo(21f, 20f, 19f, 20f); horizontalLineTo(5f)
                quadTo(3f, 20f, 3f, 18f); verticalLineTo(6f)
                quadTo(3f, 4f, 5f, 4f); close()
                // Landscape peaks
                moveTo(20.5f, 15.5f); lineTo(15.8f, 10.8f); lineTo(7.2f, 19.5f)
                moveTo(3.5f, 16.5f); lineTo(7.5f, 12.8f); lineTo(10.8f, 16f)
            }
            filled { circle(8.5f, 8.8f, 1.5f) }
        }
    }

    /** Robotic arm glyph: base, lower link, elbow joint, forearm and open gripper claws. */
    val RobotArm: ImageVector by lazy {
        vector("HanppieRobotArm") {
            stroke(2f) {
                moveTo(4f, 20f); horizontalLineTo(12f)
                moveTo(7.5f, 20f); lineTo(6.5f, 13.2f)
                circle(6.8f, 11.5f, 1.7f)
                moveTo(8.3f, 10.6f); lineTo(14.8f, 7.2f)
                // Open gripper jaws
                moveTo(14.8f, 7.2f); lineTo(19.5f, 5.2f)
                moveTo(14.8f, 7.2f); lineTo(18.8f, 10.8f)
            }
        }
    }

    /** Gimbal recenter glyph: ring with four inward alignment ticks and solid center point. */
    val RecenterGimbal: ImageVector by lazy {
        vector("HanppieRecenterGimbal") {
            stroke(1.9f) {
                circle(12f, 12f, 6.8f)
                moveTo(12f, 2.5f); verticalLineTo(5.8f)
                moveTo(12f, 18.2f); verticalLineTo(21.5f)
                moveTo(2.5f, 12f); horizontalLineTo(5.8f)
                moveTo(18.2f, 12f); horizontalLineTo(21.5f)
            }
            filled { circle(12f, 12f, 2f) }
        }
    }
}
