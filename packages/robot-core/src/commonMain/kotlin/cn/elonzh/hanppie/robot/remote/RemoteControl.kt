package cn.elonzh.hanppie.robot.remote

import cn.elonzh.hanppie.robot.protocol.hexBytes
import cn.elonzh.hanppie.robot.protocol.put16
import kotlin.math.roundToInt

object RemoteControl {
    const val INPUT_TIMEOUT_NS = 250_000_000L
    const val MAX_TRANSLATION = 1.0
    const val MAX_TURN = 150.0
    const val MAX_GIMBAL = 120.0

    data class CameraDrive(val forward: Double, val right: Double, val turn: Double, val pan: Double)

    /** Resolve a manual command before encoding it on the wire or integrating the simulated chassis. */
    fun cameraDrive(forward: Double, right: Double, turn: Double, pan: Double, angle: Double?): CameraDrive {
        val body = angle?.let { cameraVelocity(forward, right, it) } ?: (0.0 to 0.0)
        val follow = follow(angle, pan)
        return CameraDrive(body.first, body.second, turn + follow.chassisYaw, follow.gimbalYaw)
    }

    data class Follow(val chassisYaw: Double, val gimbalYaw: Double)
    /** Only outward user input engages follow; no autonomous centering while idle. */
    fun follow(relativeYaw: Double?, requestedYaw: Double): Follow {
        require(requestedYaw.isFinite())
        if (relativeYaw == null || !relativeYaw.isFinite()) return Follow(0.0, 0.0)
        val outward = relativeYaw * requestedYaw > 0
        if (!outward) return Follow(0.0, requestedYaw)
        val angle = kotlin.math.abs(relativeYaw)
        val weight = ((angle - 60.0) / 30.0).coerceIn(0.0, 1.0)
        val chassis = (requestedYaw * 2 * weight).coerceIn(-60.0, 60.0)
        return Follow(chassis, if (angle >= 230.0) 0.0 else requestedYaw)
    }
    /** Camera forward/right to chassis forward/right; positive yaw is clockwise. */
    fun cameraVelocity(forward: Double, right: Double, yawDegrees: Double): Pair<Double, Double> {
        require(listOf(forward, right, yawDegrees).all { it.isFinite() })
        val angle = yawDegrees * kotlin.math.PI / 180
        return (forward * kotlin.math.cos(angle) - right * kotlin.math.sin(angle)) to
            (forward * kotlin.math.sin(angle) + right * kotlin.math.cos(angle))
    }
    fun velocity(x: Double, y: Double, z: Double): ByteArray {
        require(listOf(x,y,z).all { it.isFinite() })
        return listOf(x.coerceIn(-MAX_TRANSLATION, MAX_TRANSLATION),y.coerceIn(-MAX_TRANSLATION, MAX_TRANSLATION),z.coerceIn(-MAX_TURN, MAX_TURN)).flatMap { value ->
            val bits=value.toFloat().toBits(); List(4) { (bits ushr (it*8)).toByte() }
        }.toByteArray()
    }
    const val GIMBAL_ACCEL_CTRL_BYTE = 0xdc
    const val ARMOR_ALL_MASK = 0x3f
    const val SUBCOMPONENT_ALL_MASK = 0xff
    const val LED_EFFECT_SOLID_ON = 0x71
    const val LED_EFFECT_SOLID_OFF = 0x70

    /** S1-verified rm_module.Gimbal.set_accel_ctrl: yaw/roll/pitch in 0.1 deg/s. */
    fun gimbalVelocity(pitch: Double, yaw: Double): ByteArray {
        require(pitch.isFinite() && yaw.isFinite())
        return ByteArray(7).apply {
            put16(0,(yaw.coerceIn(-MAX_GIMBAL, MAX_GIMBAL)*10).roundToInt())
            put16(4,(pitch.coerceIn(-MAX_GIMBAL, MAX_GIMBAL)*10).roundToInt())
            this[6] = GIMBAL_ACCEL_CTRL_BYTE.toByte()
        }
    }

    /** S1-verified armor LEDs through RM common LED command 0x3f:0x33. */
    fun led(red: Int, green: Int, blue: Int, enabled: Boolean = true): ByteArray {
        require(red in 0..255 && green in 0..255 && blue in 0..255)
        return byteArrayOf(
            ARMOR_ALL_MASK.toByte(), 0, 0, 0, // all armor LEDs
            SUBCOMPONENT_ALL_MASK.toByte(), 0, // all subcomponents
            (if (enabled) LED_EFFECT_SOLID_ON else LED_EFFECT_SOLID_OFF).toByte(),
            red.toByte(), green.toByte(), blue.toByte(),
            0, // repeat count
            0xe8.toByte(), 0x03, // one-second on interval (unused for solid)
            0xe8.toByte(), 0x03, // one-second off interval (unused for solid)
        )
    }

    /** S1-verified firing-channel muzzle LED payload for RM common LED command 0x3f:0x33. */
    fun muzzleFireLed(enabled: Boolean): ByteArray =
        (if (enabled) "40000000ff0001ffffff6401000100" else "40000000ff0000ffffff6401000100").hexBytes()

    /** S1-verified visible blaster LED payload for ProtoBlasterSetLed 0x3f:0x55. */
    fun blasterLed(enabled: Boolean): ByteArray =
        (if (enabled) "71ffffff0164006400" else "70ffffff0164006400").hexBytes()
}
