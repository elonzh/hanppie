package cn.elonzh.hanppie.ui.robot.device

import cn.elonzh.hanppie.robot.product.*
import cn.elonzh.hanppie.robot.telemetry.ChassisAttitude
import cn.elonzh.hanppie.robot.telemetry.GimbalTelemetry
import cn.elonzh.hanppie.ui.app.ConsoleState
import kotlin.test.*

class CompanionPoseStateTest {
    private val connected = ConsoleState(
        connected = true,
        robotProduct = RobotProduct(RobotModel.ROBOMASTER_S1),
        gimbal = GimbalTelemetry(89.0, 45.0, -32.0, 12.0, 0),
        gimbalReceivedAtMillis = 1_000L,
    )

    @Test fun chassisFreshnessTracksIndependentlyAndClearsOnDisconnect() {
        val state = connected.copy(
            chassisAttitude = ChassisAttitude(15f, 2f, 3f),
            chassisReceivedAtMillis = 1_000L,
        )
        val pose = CompanionPoseState.from(state, 1_200L)
        assertEquals(15f, pose.chassisYaw)
        assertEquals(PoseStatus.LIVE, pose.chassisStatus)
        assertTrue(pose.hasLiveTelemetry)

        val stale = CompanionPoseState.from(state, 2_500L)
        assertEquals(PoseStatus.STALE, stale.chassisStatus)
        assertFalse(stale.hasLiveTelemetry)

        val lost = state.lost("test")
        assertNull(lost.chassisAttitude)
        assertEquals(PoseStatus.STANDBY, CompanionPoseState.from(lost, 1_200L).chassisStatus)
        assertNull(CompanionPoseState.from(lost, 1_200L).chassisYaw)
    }

    @Test fun poseUsesRelativeAnglesAndExpiresWithoutAnotherPacket() {
        val live = CompanionPoseState.from(connected, 1_100L)
        assertEquals(PoseStatus.LIVE, live.gimbalStatus)
        assertEquals(-32f, live.gimbalYaw)
        assertEquals(12f, live.gimbalPitch)
        assertEquals(PoseStatus.STALE, CompanionPoseState.from(connected, 2_001L).gimbalStatus)
        assertEquals(PoseStatus.STALE, CompanionPoseState.from(connected, 999L).gimbalStatus)
        assertEquals(live.gimbalYaw, CompanionPoseState.from(connected, 2_001L).gimbalYaw)
    }

    @Test fun signedAngleWrapUsesShortestPath() {
        assertEquals(181f, nearestYaw(179f, -179f))
        assertEquals(-181f, nearestYaw(-179f, 179f))
        assertEquals(370f, nearestYaw(350f, 10f))
    }

    @Test fun disconnectClearsPoseAndTimestamp() {
        val lost = connected.lost("test")
        assertNull(lost.gimbalReceivedAtMillis)
        assertNull(lost.gimbal)
        val pose = CompanionPoseState.from(lost, 1_100L)
        assertEquals(PoseStatus.STANDBY, pose.gimbalStatus)
        assertEquals(0f, pose.gimbalYaw)
    }

    @Test fun missingOrInvalidTelemetryDoesNotInventAPose() {
        assertEquals(PoseStatus.WAITING, CompanionPoseState.from(connected.copy(gimbalReceivedAtMillis = null), 1_100L).gimbalStatus)
        for (yaw in listOf(Double.NaN, Double.POSITIVE_INFINITY, 361.0)) {
            assertEquals(
                PoseStatus.WAITING,
                CompanionPoseState.from(connected.copy(gimbal = connected.gimbal!!.copy(yawDegrees = yaw)), 1_100L).gimbalStatus,
            )
        }
    }

    @Test fun epWithoutGimbalIsStatic() {
        val epState = ConsoleState(
            connected = true,
            robotProduct = RobotProduct(
                RobotModel.ROBOMASTER_EP,
                RobotCapabilities(listOf(WorkingRobotDevice(RobotComponent.ARM.deviceId, emptyList()))),
            ),
        )
        val epPose = CompanionPoseState.from(epState, 1_100L)
        assertEquals(PoseStatus.STATIC, epPose.gimbalStatus)
    }
}
