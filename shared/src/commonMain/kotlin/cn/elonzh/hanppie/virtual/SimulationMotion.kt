package cn.elonzh.hanppie.virtual

import cn.elonzh.hanppie.robot.remote.ChassisParameter
import cn.elonzh.hanppie.robot.remote.RemoteControl
import cn.elonzh.hanppie.robot.remote.RobotMotionConfiguration
import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@Serializable
internal data class StudioView(
    val x: Double = 0.0, val y: Double = -3.65, val heading: Double = 0.0,
    val pan: Double = 0.0, val tilt: Double = 0.0, val zoom: Int = 100,
) {
    val focalRatio get() = 0.58 * zoom / 100.0

    init {
        require(x in -5.4..5.4 && y in -5.4..5.4 && heading in -180.0..360.0)
        require(pan in -160.0..160.0 && tilt in -35.0..45.0 && zoom in 100..400)
    }
}

@Serializable
internal data class StudioInput(
    val forward: Double = 0.0, val right: Double = 0.0, val turn: Double = 0.0,
    val tilt: Double = 0.0, val pan: Double = 0.0, val cameraRelative: Boolean = true,
) {
    init { require(listOf(forward, right, turn, tilt, pan).all { it.isFinite() }) }
}

// Presets are simulator parameters, not measured calibration values.
@Serializable
internal data class MotionProfile(
    val forward: Double = 1.0, val backward: Double = forward, val lateral: Double = forward,
    val acceleration: Double = 0.0, val lateralAcceleration: Double = acceleration,
    val braking: Double = 0.0, val lateralBraking: Double = braking,
) {
    init {
        require(listOf(forward, backward, lateral).all { it in 0.1..3.0 })
        require(listOf(acceleration, lateralAcceleration, braking, lateralBraking).all { it in 0.0..3.0 })
    }

    companion object {
        fun from(config: RobotMotionConfiguration): MotionProfile {
            fun get(key: ChassisParameter) = config.parameters.getValue(key).value.toDouble()
            return when (config.speedLevelRaw) {
                1 -> MotionProfile(0.55)
                2 -> MotionProfile()
                3 -> MotionProfile(1.4)
                else -> MotionProfile(
                    get(ChassisParameter.FORWARD_SPEED), get(ChassisParameter.BACKWARD_SPEED),
                    get(ChassisParameter.LATERAL_SPEED), get(ChassisParameter.FORWARD_ACCELERATION),
                    get(ChassisParameter.LATERAL_ACCELERATION), get(ChassisParameter.FORWARD_BRAKING),
                    get(ChassisParameter.LATERAL_BRAKING),
                )
            }
        }
    }
}

@Serializable
internal data class MotionState(val view: StudioView = StudioView(), val forward: Double = 0.0, val right: Double = 0.0) {
    init { require(forward in -3.0..3.0 && right in -3.0..3.0) }

    fun advance(input: StudioInput, profile: MotionProfile): MotionState {
        val drive = if (input.cameraRelative) RemoteControl.cameraDrive(
            input.forward, input.right, input.turn, input.pan, view.pan,
        ) else RemoteControl.CameraDrive(input.forward, input.right, input.turn, input.pan)
        val angle = view.heading * PI / 180
        fun axis(speed: Double, target: Double, acceleration: Double, braking: Double): Double {
            val reversing = speed * target < 0
            val rate = if (reversing || abs(target) < abs(speed)) braking else acceleration
            if (rate == 0.0) return target
            val delta = rate * STEP_SECONDS
            return (if (reversing) 0.0 else target).coerceIn(speed - delta, speed + delta)
        }
        fun translation(value: Double) = value.coerceIn(-RemoteControl.MAX_TRANSLATION, RemoteControl.MAX_TRANSLATION)
        fun gimbal(value: Double) = value.coerceIn(-RemoteControl.MAX_GIMBAL, RemoteControl.MAX_GIMBAL)
        val f = axis(forward, translation(drive.forward) * (if (drive.forward < 0) profile.backward else profile.forward),
            profile.acceleration, profile.braking)
        val r = axis(right, translation(drive.right) * profile.lateral, profile.lateralAcceleration, profile.lateralBraking)
        val turn = drive.turn.coerceIn(-RemoteControl.MAX_TURN, RemoteControl.MAX_TURN)
        val next = view.copy(
            x = (view.x + (f * sin(angle) + r * cos(angle)) * STEP_SECONDS).coerceIn(-5.4, 5.4),
            y = (view.y + (f * cos(angle) - r * sin(angle)) * STEP_SECONDS).coerceIn(-5.4, 5.4),
            heading = (view.heading + turn * STEP_SECONDS + 540) % 360 - 180,
            pan = (view.pan + gimbal(drive.pan) * STEP_SECONDS).coerceIn(-160.0, 160.0),
            tilt = (view.tilt + gimbal(input.tilt) * STEP_SECONDS).coerceIn(-35.0, 45.0),
        )
        return MotionState(next, f, r)
    }
}
