package cn.elonzh.hanppie.ui.app

import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.robot.protocol.DiscoveredRobot
import cn.elonzh.hanppie.robot.product.RobotProduct
import cn.elonzh.hanppie.robot.lab.ScriptRunPhase
import cn.elonzh.hanppie.robot.telemetry.GimbalTelemetry
import cn.elonzh.hanppie.robot.telemetry.ChassisAttitude
import cn.elonzh.hanppie.robot.telemetry.WheelTelemetry
import cn.elonzh.hanppie.ui.i18n.UiText
import cn.elonzh.hanppie.ui.i18n.uiText

internal data class ConsoleState(
    val connected: Boolean = false,
    val connectedAddress: String? = null,
    val connecting: Boolean = false,
    val busy: Boolean = false,
    val statusMessage: UiText = uiText(Res.string.disconnected),
    val error: UiText? = null,
    val devices: List<DiscoveredRobot> = emptyList(),
    val robotProduct: RobotProduct = RobotProduct(),
    val packets: Long = 0,
    val labMessagePackets: Long = 0,
    val battery: Int? = null,
    val signalQuality: Int? = null,
    val values: List<Pair<String, String>> = emptyList(),
    val gimbal: GimbalTelemetry? = null,
    val gimbalReceivedAtMillis: Long? = null,
    val chassisAttitude: ChassisAttitude? = null,
    val chassisReceivedAtMillis: Long? = null,
    val wheels: WheelTelemetry? = null,
    val wheelsReceivedAtMillis: Long? = null,
    val logs: List<String> = emptyList(),
    val frames: List<String> = emptyList(),
    val scriptMessage: UiText = uiText(Res.string.no_script_running),
    val scriptMessages: List<String> = emptyList(),
    val scriptRunId: String? = null,
    val scriptTitle: String? = null,
    val scriptRunPhase: ScriptRunPhase = ScriptRunPhase.IDLE,
    val scriptStartedAtEpochMillis: Long? = null,
    val scriptFinishedAtEpochMillis: Long? = null,
) {
    val productName: String get() = when (robotProduct.model) {
        cn.elonzh.hanppie.robot.product.RobotModel.UNKNOWN -> "RoboMaster"
        cn.elonzh.hanppie.robot.product.RobotModel.ROBOMASTER_S1 -> "RoboMaster S1"
        cn.elonzh.hanppie.robot.product.RobotModel.ROBOMASTER_EP -> "RoboMaster EP"
    }
    val status: String get() = statusMessage.resolve()
    val scriptStatus: String get() = scriptMessage.resolve()
    fun canRun(source: String): Boolean = connected && !busy && !scriptRunPhase.mayBeExecuting && source.isNotBlank()
    val canStop: Boolean get() = connected &&
        (scriptRunPhase == ScriptRunPhase.STARTING || scriptRunPhase == ScriptRunPhase.RUNNING ||
            scriptRunPhase == ScriptRunPhase.UNKNOWN)

    fun lost(reason: String, errorText: UiText = uiText(Res.string.error_value, reason)): ConsoleState = copy(connected = false, connectedAddress = null, connecting = false, statusMessage = uiText(Res.string.connection_lost), error = errorText,
        robotProduct = RobotProduct(), battery = null, signalQuality = null, values = emptyList(), gimbal = null, gimbalReceivedAtMillis = null,
        chassisAttitude = null, chassisReceivedAtMillis = null, wheels = null, wheelsReceivedAtMillis = null,
        scriptRunPhase = if (scriptRunPhase.mayBeExecuting) ScriptRunPhase.UNKNOWN else scriptRunPhase,
        scriptMessage = if (scriptRunPhase.mayBeExecuting) uiText(Res.string.connection_lost_robot_execution_state_unknown) else scriptMessage)
}
