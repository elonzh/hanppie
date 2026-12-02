package cn.elonzh.hanppie.ui.robot.device

import cn.elonzh.hanppie.robot.product.RobotComponent
import cn.elonzh.hanppie.robot.product.RobotModel
import cn.elonzh.hanppie.ui.app.ConsoleState

internal enum class PoseStatus { STANDBY, WAITING, LIVE, STALE, STATIC }

/** Read-only snapshot of live robot orientation for the home companion stage. */
internal data class CompanionPoseState(
    val gimbalYaw: Float = 0f,
    val gimbalPitch: Float = 0f,
    val gimbalStatus: PoseStatus = PoseStatus.STANDBY,
    val chassisYaw: Float? = null,
    val chassisStatus: PoseStatus = PoseStatus.STANDBY,
) {
    val hasLiveTelemetry: Boolean
        get() = gimbalStatus == PoseStatus.LIVE || chassisStatus == PoseStatus.LIVE

    companion object {
        private const val LIVE_WINDOW_MILLIS = 1_000L

        fun from(state: ConsoleState, nowMillis: Long): CompanionPoseState {
            if (!state.connected) return CompanionPoseState()
            val components = state.robotProduct.capabilities.components
            fun freshness(received: Long?): PoseStatus = when {
                received == null -> PoseStatus.WAITING
                nowMillis - received in 0..LIVE_WINDOW_MILLIS -> PoseStatus.LIVE
                else -> PoseStatus.STALE
            }
            val chassisYaw = state.chassisAttitude?.yawDegrees?.takeIf { it.isFinite() }
            val chassisStatus = if (chassisYaw == null) PoseStatus.WAITING else freshness(state.chassisReceivedAtMillis)
            val hasGimbalHardware = RobotComponent.GIMBAL in components ||
                (components.isEmpty() && state.robotProduct.model != RobotModel.ROBOMASTER_EP)
            if (!hasGimbalHardware && state.gimbal == null) {
                return CompanionPoseState(
                    gimbalStatus = PoseStatus.STATIC,
                    chassisYaw = chassisYaw,
                    chassisStatus = chassisStatus,
                )
            }
            val pose = state.gimbal
            val received = state.gimbalReceivedAtMillis
            if (pose == null || received == null || !pose.yawDegrees.isFinite() || !pose.pitchDegrees.isFinite() ||
                pose.yawDegrees !in -360.0..360.0 || pose.pitchDegrees !in -180.0..180.0
            ) {
                return CompanionPoseState(
                    gimbalStatus = PoseStatus.WAITING,
                    chassisYaw = chassisYaw,
                    chassisStatus = chassisStatus,
                )
            }
            return CompanionPoseState(
                gimbalYaw = pose.yawDegrees.toFloat(),
                gimbalPitch = pose.pitchDegrees.toFloat(),
                gimbalStatus = freshness(received),
                chassisYaw = chassisYaw,
                chassisStatus = chassisStatus,
            )
        }
    }
}

/** Cross the signed-angle seam without showing a spurious full revolution. */
internal fun nearestYaw(previous: Float, next: Float): Float =
    previous + (((next - previous) % 360f + 540f) % 360f - 180f)
