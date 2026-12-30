package cn.elonzh.hanppie.virtual

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Baked lighting on the six faces of a 12 × 12 × 4.5 m room. UV coordinates follow the bake cameras. */
internal class StudioRenderer(load: (String) -> Texture) {
    private val front = load("front")
    private val back = load("back")
    private val east = load("east")
    private val west = load("west")
    private val track = load("track")
    private val roof = load("roof")

    class Texture(private val w: Int, private val h: Int, private val pixels: IntArray) {
        fun at(u: Double, v: Double): Int {
            val x = (u * (w - 1)).coerceIn(0.0, w - 1.001)
            val y = (v * (h - 1)).coerceIn(0.0, h - 1.001)
            val offset = y.toInt() * w + x.toInt()
            val fx = ((x - x.toInt()) * 256).toInt()
            val top = blend(pixels[offset], pixels[offset + 1], fx)
            val bottom = blend(pixels[offset + w], pixels[offset + w + 1], fx)
            return blend(top, bottom, ((y - y.toInt()) * 256).toInt())
        }

        private fun blend(a: Int, b: Int, t: Int): Int {
            val rb = ((a and 0xff00ff) * (256 - t) + (b and 0xff00ff) * t) ushr 8
            val g = ((a and 0xff00) * (256 - t) + (b and 0xff00) * t) ushr 8
            return (rb and 0xff00ff) or (g and 0xff00)
        }
    }

    fun render(view: StudioView, width: Int, height: Int, output: ByteArray) {
        val yaw = (view.heading + view.pan) * PI / 180
        val pitch = (view.tilt + 3.3) * PI / 180
        val right = cos(yaw)
        val forward = sin(yaw)
        val focus = width * view.focalRatio
        val eye = 0.76
        var offset = 0
        for (row in 0 until height) {
            val vertical = (height / 2.0 - row - 0.5) / focus
            val dz = sin(pitch) + vertical * cos(pitch)
            val horizontal = cos(pitch) - vertical * sin(pitch)
            val tz = if (dz > 0) (4.5 - eye) / dz else if (dz < 0) -eye / dz else Double.POSITIVE_INFINITY
            for (column in 0 until width) {
                val lateral = (column + 0.5 - width / 2.0) / focus
                val dx = forward * horizontal + right * lateral
                val dy = right * horizontal - forward * lateral
                val tx = if (dx >= 0) (6 - view.x) / dx else (-6 - view.x) / dx
                val ty = if (dy >= 0) (6 - view.y) / dy else (-6 - view.y) / dy
                val color = when {
                    tz < tx && tz < ty -> {
                        val x = (view.x + tz * dx) / 12
                        val y = (view.y + tz * dy) / 12
                        if (dz < 0) track.at(.5 + x, .5 - y) else roof.at(.5 + x, .5 + y)
                    }
                    tx < ty -> {
                        val y = (view.y + tx * dy) / 12
                        val v = 1 - (eye + tx * dz) / 4.5
                        if (dx > 0) east.at(.5 - y, v) else west.at(.5 + y, v)
                    }
                    else -> {
                        val x = (view.x + ty * dx) / 12
                        val v = 1 - (eye + ty * dz) / 4.5
                        if (dy > 0) front.at(.5 + x, v) else back.at(.5 - x, v)
                    }
                }
                output[offset++] = color.toByte()
                output[offset++] = (color shr 8).toByte()
                output[offset++] = (color shr 16).toByte()
                output[offset++] = -1
            }
        }
    }
}
