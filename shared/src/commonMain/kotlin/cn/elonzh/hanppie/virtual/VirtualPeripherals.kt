package cn.elonzh.hanppie.virtual

import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.robot.challenge.*
import cn.elonzh.hanppie.robot.extensions.*
import cn.elonzh.hanppie.robot.extensions.arm.*
import cn.elonzh.hanppie.robot.lab.ui.*
import cn.elonzh.hanppie.robot.maintenance.*
import cn.elonzh.hanppie.robot.maintenance.firmware.*
import cn.elonzh.hanppie.robot.network.*
import cn.elonzh.hanppie.robot.product.RobotComponent
import cn.elonzh.hanppie.robot.remote.GunCoolingState
import cn.elonzh.hanppie.robot.session.RobotSession
import cn.elonzh.hanppie.robot.tracking.TrackingState
import cn.elonzh.hanppie.robot.vision.*
import cn.elonzh.hanppie.ui.i18n.tr
import kotlinx.coroutines.flow.MutableStateFlow

internal fun unavailable(): Nothing = throw UnsupportedOperationException(tr(Res.string.virtual_unavailable))

/** Unsupported hardware has no active subscriptions and never acknowledges an operation. */
internal abstract class VirtualPeripherals : RobotSession {
    override val gunCooling = MutableStateFlow(GunCoolingState())
    override val challenge = MutableStateFlow(ChallengeState())
    override val vision = MutableStateFlow(VisionState())
    override val tracking = MutableStateFlow(TrackingState())
    override fun setMobileSensorsActive(active: Boolean) = Unit
    override fun fireInfrared() = unavailable()
    override suspend fun fireGelOnce(onSent: (Int) -> Unit) = unavailable()
    override fun coolGun() = unavailable()
    override fun startChallenge(configuration: ChallengeConfiguration) = unavailable()
    override fun stopChallenge() = Unit
    override fun dismissChallenge() = Unit
    override fun startVision(mode: VisionMode, color: VisionColor?) = unavailable()
    override fun stopVision() = Unit
    override fun startTracking() = unavailable()
    override fun selectTrackingTarget(x: Float, y: Float) = unavailable()
    override fun confirmTracking() = unavailable()
    override fun stopTracking() = Unit
    override suspend fun playSpeaker(encoded: ByteArray) = unavailable()
    override val sdr = object : RobotSdrService {
        override suspend fun read(): SdrSettings? = null
        override suspend fun set(change: SdrChange, onDispatch: () -> Unit) = unavailable()
    }
    override val labUi = object : RobotLabUiService {
        override val state = MutableStateFlow(LabUiState())
        override fun setVisible(runId: String, visible: Boolean) = Unit
        override fun interact(runId: String, key: LabWidgetKey, token: Long, event: Int, value: LabUiValue?, final: Boolean) = unavailable()
    }
    override val extensions: RobotExtensionService = object : RobotExtensionService {
        override val state = MutableStateFlow(RobotExtensionState())
        override suspend fun setObserving(kind: ExtensionKind?) {}
        override suspend fun identify(component: RobotComponent) = unavailable()
        override fun stopIdentification() {}
    }
    override val arm: RobotArmService = object : RobotArmService {
        override val state = MutableStateFlow(RobotArmState())
        override suspend fun setObserving(enabled: Boolean) {}
        override suspend fun readBinding() = unavailable()
        override suspend fun setBinding(binding: ArmServoBinding, expected: ArmServoBinding) = unavailable()
        override suspend fun setLoadMode(mode: ArmLoadMode, expectedBinding: ArmServoBinding, expectedModeRaw: Int?) = unavailable()
        override suspend fun identifyServo(id: Int) = unavailable()
        override fun stopIdentification() {}
        override fun beginControl(): ArmControlLease = unavailable()
        override fun move(lease: ArmControlLease, x: Double, y: Double, claw: Double) = unavailable()
        override fun stopControl() {}
    }
    override val calibration: RobotCalibrationService = object : RobotCalibrationService {
        override val state = MutableStateFlow(RobotCalibrationState())
        override suspend fun begin(kind: CalibrationKind) = unavailable()
        override suspend fun startGimbal() = unavailable()
        override suspend fun cancel() = unavailable()
        override suspend fun retryArm() = unavailable()
        override fun confirmRestarted() = unavailable()
        override suspend fun observeInterrupted(previous: RobotCalibrationState) = unavailable()
    }
    override val addressing: RobotAddressingService = object : RobotAddressingService {
        override val state = MutableStateFlow(RobotAddressingState())
        override suspend fun begin(kind: ModuleAddressingKind) = unavailable()
        override suspend fun assign(id: Int, candidate: Int) = unavailable()
        override suspend fun skipArmor(step: Int) = unavailable()
        override suspend fun prepareVerification() = unavailable()
        override suspend fun identify(id: Int) = unavailable()
        override fun holdWheel(wheel: AddressingWheel?) {}
        override fun renewWheel() {}
        override fun confirmWheel(wheel: AddressingWheel) = unavailable()
        override fun confirmModule(id: Int) = unavailable()
        override suspend fun end() = unavailable()
        override suspend fun recover(kind: ModuleAddressingKind) = unavailable()
    }
    override val firmware: RobotFirmwareService = object : RobotFirmwareService {
        override val state = MutableStateFlow(RobotFirmwareState())
        override suspend fun refreshConfiguration() = unavailable()
        override suspend fun install(expected: FirmwarePackageInspection,
            configuration: FirmwareManifest,
            consent: FirmwareInstallConsent, openArchive: () -> kotlinx.io.Source) = unavailable()
        override fun interruptTransfer() = Unit
        override suspend fun observeInterrupted(previous: RobotFirmwareState) = unavailable()
        override fun confirmRestartedAndChecked() = unavailable()
    }
}
