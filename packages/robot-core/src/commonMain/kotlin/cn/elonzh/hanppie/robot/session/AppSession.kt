package cn.elonzh.hanppie.robot.session

import cn.elonzh.hanppie.robot.network.WifiCommands
import cn.elonzh.hanppie.robot.network.RobotWifiService
import cn.elonzh.hanppie.robot.network.RobotApCredentials
import cn.elonzh.hanppie.robot.network.WifiConfirmedField
import cn.elonzh.hanppie.robot.extensions.arm.*
import cn.elonzh.hanppie.robot.challenge.*

import cn.elonzh.hanppie.robot.lab.LabChannel
import cn.elonzh.hanppie.robot.media.SpeakerAudio
import cn.elonzh.hanppie.robot.media.SpeakerCommands
import cn.elonzh.hanppie.robot.media.CameraCommands
import cn.elonzh.hanppie.robot.media.VideoResolution
import cn.elonzh.hanppie.robot.protocol.AppEnvelope
import cn.elonzh.hanppie.robot.protocol.DiscoveredRobot
import cn.elonzh.hanppie.robot.protocol.DussFrame
import cn.elonzh.hanppie.robot.protocol.Protocol
import cn.elonzh.hanppie.robot.protocol.connectionSetup
import cn.elonzh.hanppie.robot.protocol.hexBytes
import cn.elonzh.hanppie.robot.protocol.u8
import cn.elonzh.hanppie.robot.protocol.u16
import cn.elonzh.hanppie.robot.product.RobotModel
import cn.elonzh.hanppie.robot.product.RobotProduct
import cn.elonzh.hanppie.robot.product.RobotProductProtocol
import cn.elonzh.hanppie.robot.remote.RemoteControl
import cn.elonzh.hanppie.robot.remote.remoteEffects
import cn.elonzh.hanppie.robot.remote.remoteExit
import cn.elonzh.hanppie.robot.remote.remoteSetup
import cn.elonzh.hanppie.robot.tracking.ObjectTracking
import cn.elonzh.hanppie.robot.telemetry.Telemetry
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

/** One owner per robot connection. Blocking UDP is confined to an IO coroutine. */
@OptIn(ExperimentalAtomicApi::class)
class AppSession(private val target: RobotTarget,
                 private val onFrame: (DussFrame) -> Unit = {},
                 private val onLog: (String) -> Unit = {},
                 private val network: RobotTransport = RobotTransport.Default,
                 mobileSensors: cn.elonzh.hanppie.robot.lab.mobile.MobileSensorSource = cn.elonzh.hanppie.robot.lab.mobile.NoMobileSensors,
                 private val onLost: (String) -> Unit = {}) : AutoCloseable, LabChannel {
    private val random = kotlin.random.Random.Default
    private val envelope = AppEnvelope(random.nextInt(65535) + 1, random.nextInt(8192) * 8)
    private val destination = target.ip
    private var sequence = 10072
    private val txLock = RobotLock()
    private data class PendingRequest(val receiver: Int, val set: Int, val id: Int,
        val reply: CompletableDeferred<ByteArray> = CompletableDeferred())
    private val pendingRequests = mutableMapOf<Int, PendingRequest>()
    private val logDispatch = Channel<String>(capacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private var mobileSensorsActive = true
    private val mobileInfo = cn.elonzh.hanppie.robot.lab.mobile.MobileInfoRelay(mobileSensors,
        { robotNanoTime() / 1_000_000 },
        { frame, result -> sendPacket(envelope.direct(Protocol.duss(Protocol.HOST_MOBILE, frame.sender,
            Protocol.ATTR_ACK, Protocol.CMDSET_RM, Protocol.CMD_RM_SUB_MOBILE_INFO,
            byteArrayOf(result.toByte()), frame.sequence))) },
        { payload -> send(Protocol.HOST_SCRATCH_SCRIPT, Protocol.ATTR_NO_ACK, Protocol.CMDSET_RM,
            Protocol.CMD_RM_MOBILE_INFO_PUSH, payload) }, { message -> logDispatch.trySend(message) })
    private fun mobileInfoAllowed() = connected && labRunning && mobileSensorsActive &&
        robotNanoTime() - lastReceivedNanos < 500_000_000
    fun setMobileSensorsActive(active: Boolean) = txLock.withLock {
        mobileSensorsActive = active
        if (!active) mobileInfo.tick(false)
    }
    private val labUiCommands = cn.elonzh.hanppie.robot.lab.ui.LabUiControl(
        { robotNanoTime() / 1_000_000 },
        { frame -> sendPacket(envelope.direct(Protocol.duss(Protocol.HOST_SCRATCH_CLIENT, frame.sender,
            Protocol.ATTR_ACK, Protocol.CMDSET_RM, cn.elonzh.hanppie.robot.lab.ui.LabUiProtocol.ATTRIBUTE,
            byteArrayOf(0), frame.sequence))) },
        { payload ->
            check(connected && labRunning) { "Lab 程序未在运行" }
            send(Protocol.HOST_SCRATCH_SCRIPT, Protocol.ATTR_NEED_ACK, Protocol.CMDSET_RM,
                cn.elonzh.hanppie.robot.lab.ui.LabUiProtocol.EVENT, payload)
        },
    )
    val labUi: cn.elonzh.hanppie.robot.lab.ui.RobotLabUiService = object : cn.elonzh.hanppie.robot.lab.ui.RobotLabUiService {
        override val state get() = labUiCommands.state
        override fun setVisible(runId: String, visible: Boolean) = txLock.withLock { labUiCommands.setVisible(runId, visible) }
        override fun interact(runId: String, key: cn.elonzh.hanppie.robot.lab.ui.LabWidgetKey, token: Long, event: Int,
            value: cn.elonzh.hanppie.robot.lab.ui.LabUiValue?, final: Boolean) = txLock.withLock {
            labUiCommands.interact(runId, key, token, event, value, final)
        }
    }
    override fun setLabRun(runId: String?) = txLock.withLock { labUiCommands.reset(runId); mobileInfo.reset(runId) }
    private val audioCommands = SpeakerCommands(::request) { robotNanoTime() / 1_000_000 }
    val audio: cn.elonzh.hanppie.robot.media.RobotAudioService get() = audioCommands
    private val wifiCommands = WifiCommands(request = ::request)
    private val healthStore = cn.elonzh.hanppie.robot.telemetry.RobotHealthStore()
    private val extensionCommands = cn.elonzh.hanppie.robot.extensions.ExtensionCommands(txLock, { healthStore.state.value }, ::requestChecked,
        { node, set, id, payload -> send(node, Protocol.ATTR_NEED_ACK, set, id, payload) })
    val extensions: cn.elonzh.hanppie.robot.extensions.RobotExtensionService = object : cn.elonzh.hanppie.robot.extensions.RobotExtensionService by extensionCommands {
        override suspend fun setObserving(kind: cn.elonzh.hanppie.robot.extensions.ExtensionKind?) {
            if (kind != null) extensionAccess { extensionCommands.setObserving(kind) }
            else if (firmware.state.value.loaderMayBeActive) extensionCommands.retire(sendCleanup = false)
            else extensionCommands.setObserving(null)
        }
        override suspend fun identify(component: cn.elonzh.hanppie.robot.product.RobotComponent) = maintenanceChange { extensionCommands.identify(component) }
        override fun stopIdentification() = txLock.withLock {
            if (firmware.state.value.loaderMayBeActive) extensionCommands.retireIdentification() else extensionCommands.stopIdentification()
        }
    }
    private val armCommands = ArmCommands(txLock, { healthStore.state.value }, ::requestChecked,
        { node, set, id, payload -> send(node, if (set == 0x33 && id == 0x10) Protocol.ATTR_NO_ACK else Protocol.ATTR_NEED_ACK, set, id, payload) })
    val arm: RobotArmService = object : RobotArmService by armCommands {
        override suspend fun setObserving(enabled: Boolean) {
            if (enabled) extensionAccess { armCommands.setObserving(true) }
            else if (firmware.state.value.loaderMayBeActive) { armCommands.retireIdentification(); armCommands.retireObservation() }
            else armCommands.setObserving(false)
        }
        override suspend fun readBinding() = extensionAccess { armCommands.readBinding() }
        override suspend fun setBinding(binding: ArmServoBinding, expected: ArmServoBinding) =
            maintenanceChange { armCommands.setBinding(binding, expected) }
        override suspend fun setLoadMode(mode: ArmLoadMode, expectedBinding: ArmServoBinding, expectedModeRaw: Int?) =
            maintenanceChange { armCommands.setLoadMode(mode, expectedBinding, expectedModeRaw) }
        override suspend fun identifyServo(id: Int) = maintenanceChange { armCommands.identifyServo(id) }
        override fun stopIdentification() = txLock.withLock {
            if (firmware.state.value.loaderMayBeActive) armCommands.retireIdentification() else armCommands.stopIdentification()
        }
        override fun beginControl(): ArmControlLease = txLock.withLock { checkArmControl(); armCommands.beginControl() }
        override fun move(lease: ArmControlLease, x: Double, y: Double, claw: Double) = txLock.withLock {
            try { checkArmControl() } catch (error: Exception) { armCommands.stopControl(); throw error }
            armCommands.move(lease, x, y, claw)
        }
    }
    private val addressingCommands = cn.elonzh.hanppie.robot.maintenance.AddressingCommands(txLock, { healthStore.state.value }, ::request,
        { node, set, id, payload -> send(node, Protocol.ATTR_NEED_ACK, set, id, payload) })
    val addressing: cn.elonzh.hanppie.robot.maintenance.RobotAddressingService = object : cn.elonzh.hanppie.robot.maintenance.RobotAddressingService by addressingCommands {
        override suspend fun begin(kind: cn.elonzh.hanppie.robot.maintenance.ModuleAddressingKind) = maintenanceChange { addressingCommands.begin(kind) }
        override suspend fun recover(kind: cn.elonzh.hanppie.robot.maintenance.ModuleAddressingKind) = maintenanceChange { addressingCommands.recover(kind) }
    }
    private val calibrationCommands = cn.elonzh.hanppie.robot.maintenance.CalibrationCommands(txLock, { healthStore.state.value }, ::request,
        { node, set, id, payload -> send(node, Protocol.ATTR_NEED_ACK, set, id, payload) })
    val calibration: cn.elonzh.hanppie.robot.maintenance.RobotCalibrationService = object : cn.elonzh.hanppie.robot.maintenance.RobotCalibrationService by calibrationCommands {
        override suspend fun begin(kind: cn.elonzh.hanppie.robot.maintenance.CalibrationKind) = maintenanceChange { calibrationCommands.begin(kind) }
        override suspend fun observeInterrupted(previous: cn.elonzh.hanppie.robot.maintenance.RobotCalibrationState) =
            maintenanceChange { calibrationCommands.observeInterrupted(previous) }
    }
    private val firmwareCommands = cn.elonzh.hanppie.robot.maintenance.firmware.FirmwareCommands(txLock, target.ip,
        { healthStore.state.value }, ::request, network::ftp,
        { node, set, id, payload -> send(node, Protocol.ATTR_NEED_ACK, set, id, payload) })
    val firmware: cn.elonzh.hanppie.robot.maintenance.firmware.RobotFirmwareService = object : cn.elonzh.hanppie.robot.maintenance.firmware.RobotFirmwareService by firmwareCommands {
        override suspend fun refreshConfiguration() = maintenanceChange(allowFirmware = true) { firmwareCommands.refreshConfiguration() }
        override suspend fun install(expected: cn.elonzh.hanppie.robot.maintenance.firmware.FirmwarePackageInspection,
            configuration: cn.elonzh.hanppie.robot.maintenance.firmware.FirmwareManifest,
            consent: cn.elonzh.hanppie.robot.maintenance.firmware.FirmwareInstallConsent, openArchive: () -> kotlinx.io.Source) =
            maintenanceChange(allowFirmware = true) { firmwareCommands.install(expected, configuration, consent, openArchive) }
        override suspend fun observeInterrupted(previous: cn.elonzh.hanppie.robot.maintenance.firmware.RobotFirmwareState) =
            maintenanceChange(allowFirmware = true) { firmwareCommands.observeInterrupted(previous) }
    }
    private val informationCommands = cn.elonzh.hanppie.robot.product.InformationCommands(::request)
    val information: cn.elonzh.hanppie.robot.product.RobotInformationService get() = informationCommands
    private val powerCommands = cn.elonzh.hanppie.robot.product.PowerCommands(::requestAfterSend)
    private val displayCommands = cn.elonzh.hanppie.robot.display.DisplayCommands(::requestChecked)
    val display: cn.elonzh.hanppie.robot.display.RobotDisplayService = object : cn.elonzh.hanppie.robot.display.RobotDisplayService by displayCommands {
        override suspend fun setSight(value: cn.elonzh.hanppie.robot.display.SightCalibration, onDispatch: () -> Unit) = withIdleControl {
            txLock.withLock { check(robotNanoTime() - lastReceivedNanos < 500_000_000) { "数据已过期，请检查连接后重试" } }
            displayCommands.setSight(value, onDispatch)
        }
        override suspend fun setHeadlights(percent: Int, onDispatch: () -> Unit) = withIdleControl {
            txLock.withLock { check(robotNanoTime() - lastReceivedNanos < 500_000_000) { "数据已过期，请检查连接后重试" } }
            displayCommands.setHeadlights(percent, onDispatch)
        }
    }
    private val motionCommands = cn.elonzh.hanppie.robot.remote.MotionCommands(::requestChecked)
    val motion: cn.elonzh.hanppie.robot.remote.RobotMotionService = object : cn.elonzh.hanppie.robot.remote.RobotMotionService {
        override suspend fun read() = withIdleControl { motionCommands.read() }
        override suspend fun setSpeedLevel(level: Int, onDispatch: () -> Unit) = withIdleControl {
            txLock.withLock { check(robotNanoTime() - lastReceivedNanos < 500_000_000) { "数据已过期，请检查连接后重试" } }
            motionCommands.setSpeedLevel(level, onDispatch)
        }
        override suspend fun setParameter(parameter: cn.elonzh.hanppie.robot.remote.ChassisParameter, value: Float, onDispatch: () -> Unit) = withIdleControl {
            txLock.withLock { check(robotNanoTime() - lastReceivedNanos < 500_000_000) { "数据已过期，请检查连接后重试" } }
            motionCommands.setParameter(parameter, value, onDispatch)
        }
    }
    val power: cn.elonzh.hanppie.robot.product.RobotPowerService = object : cn.elonzh.hanppie.robot.product.RobotPowerService by powerCommands {
        override suspend fun setPolicy(policy: cn.elonzh.hanppie.robot.product.LowPowerPolicy, onDispatch: () -> Unit) = powerChange { powerCommands.setPolicy(policy, onDispatch) }
        override suspend fun perform(action: cn.elonzh.hanppie.robot.product.RobotPowerAction, onDispatch: () -> Unit) = powerChange {
            // Stop media before dispatching power transition; latch powerTransition ONLY after the
            // power UDP packet itself has actually been handed to the transport.
            txLock.withLock { media(false) }
            var dispatched = false
            try {
                powerCommands.perform(action) {
                    txLock.withLock { powerTransition = true }
                    dispatched = true
                    onDispatch()
                }
            } catch (error: RobotRequestException) {
                if (!dispatched || error.problem == RequestProblem.REJECTED) {
                    txLock.withLock { powerTransition = false }
                }
                throw error
            } catch (error: Throwable) {
                if (!dispatched) txLock.withLock { powerTransition = false }
                throw error
            } finally {
                if (action == cn.elonzh.hanppie.robot.product.RobotPowerAction.EXIT_STANDBY) {
                    txLock.withLock { powerTransition = false }
                }
            }
        }
    }
    val health get() = healthStore.state
    private val sdrCommands = cn.elonzh.hanppie.robot.network.SdrCommands(::request)
    val sdr: cn.elonzh.hanppie.robot.network.RobotSdrService = object : cn.elonzh.hanppie.robot.network.RobotSdrService by sdrCommands {
        override suspend fun set(change: cn.elonzh.hanppie.robot.network.SdrChange, onDispatch: () -> Unit) = withIdleControl { sdrCommands.set(change, onDispatch) }
    }
    val wifi: RobotWifiService = object : RobotWifiService by wifiCommands {
        override suspend fun configure(credentials: RobotApCredentials,
            onConfirmed: (WifiConfirmedField) -> Unit) = withIdleControl { wifiCommands.configure(credentials, onConfirmed) }
        override suspend fun reboot() = withIdleControl { wifiCommands.reboot() }
        override suspend fun setChannelMode(mode: cn.elonzh.hanppie.robot.network.WifiChannelMode, onDispatch: () -> Unit) = withIdleControl { wifiCommands.setChannelMode(mode, onDispatch) }
        override suspend fun setChannel(channel: Int, onDispatch: () -> Unit) = withIdleControl { wifiCommands.setChannel(channel, onDispatch) }
    }
    private val storageAccess = Mutex()
    private fun checkStorageAllowed() = txLock.withLock {
        check(
            connected && !powerTransition &&
                !addressing.state.value.blocksControl &&
                !calibration.state.value.blocksControl &&
                !firmware.state.value.blocksControl,
        ) { "请先结束电源、编址、校准或固件任务" }
    }
    private val cameraCommands = CameraCommands(
        request = ::request,
        storageAccess = storageAccess,
        checkStorageAllowed = ::checkStorageAllowed,
        nowMillis = { robotNanoTime() / 1_000_000 },
    )
    private val albumCommands = cn.elonzh.hanppie.robot.media.album.NativeAlbum(storageAccess, cameraCommands::canReadStorage, ::request)
    val album: cn.elonzh.hanppie.robot.media.album.RobotAlbumService get() = albumCommands
    @Volatile private var cameraViewChanging = false
    private var cameraViewRevision = 0L
    @Volatile private var cameraZoomMayBeActive = false
    val camera: cn.elonzh.hanppie.robot.media.RobotCameraService = object : cn.elonzh.hanppie.robot.media.RobotCameraService by cameraCommands {
        override suspend fun formatStorage() { checkStorageAllowed(); cameraCommands.formatStorage() }
        override suspend fun takePhoto() { checkStorageAllowed(); cameraCommands.takePhoto() }
        override suspend fun setRecording(active: Boolean) {
            if (active) checkStorageAllowed()
            cameraCommands.setRecording(active)
        }
        override suspend fun switchCamera(index: Int) {
            txLock.withLock {
                check(connected && !labRunning && !cameraViewChanging && !tracking.value.blocksManualControl && !vision.value.ownsPipeline && !challenge.value.ownsRound && !addressing.state.value.blocksControl && !calibration.state.value.blocksControl && !firmware.state.value.blocksControl) { "请先退出跟随、挑战、脚本、编址、校准或固件任务" }
                cameraViewChanging = true
            }
            try { cameraCommands.switchCamera(index) }
            finally {
                txLock.withLock {
                    cameraViewChanging = false
                    cameraCommands.state.value.zoomHundredths?.let { cameraZoomMayBeActive = it != 100 }
                }
            }
        }
        override suspend fun setZoom(hundredths: Int, smooth: Boolean) {
            require(hundredths in 100..400)
            val revision = txLock.withLock {
                check(connected && !powerTransition && !labRunning && !cameraViewChanging && !tracking.value.blocksManualControl &&
                    !vision.value.ownsPipeline && !challenge.value.ownsRound && !addressing.state.value.blocksControl &&
                    !calibration.state.value.blocksControl && !firmware.state.value.blocksControl) { "请先结束跟随、挑战、脚本、电源或维护任务" }
                cameraViewChanging = true
                if (hundredths > 100) cameraZoomMayBeActive = true
                ++cameraViewRevision
            }
            try {
                cameraCommands.setZoomChecked(hundredths, smooth) { payload ->
                    try {
                        requestChecked(Protocol.HOST_CAMERA, Protocol.CMDSET_CAMERA, Protocol.CMD_SET_ZOOM_PARAM, payload) {
                            if (!connected || cameraViewRevision != revision) throw CancellationException("Camera zoom was retired")
                        }
                    } catch (error: RobotRequestException) {
                        if (txLock.withLock { cameraViewRevision != revision }) {
                            throw CancellationException("Camera zoom was retired")
                        }
                        throw error
                    }
                }
                if (hundredths == 100) txLock.withLock { if (cameraViewRevision == revision) cameraZoomMayBeActive = false }
            } finally { txLock.withLock { cameraViewChanging = false } }
        }
    }
    private val active = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private var connectStarted = false
    private var socket: RobotDatagram? = null
    private val receiverScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    // Channel 2 carries ~1 KB H.264 Annex-B UDP fragments; a single IDR frame bursts dozens of packets.
    private val videoDispatch = Channel<ByteArray>(capacity = VIDEO_DISPATCH_CAPACITY)
    private val videoDiscontinuityMarker = ByteArray(0)
    private val audioDispatch = Channel<ByteArray>(capacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val frameDispatch = Channel<DussFrame>(capacity = 256, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private class OutboundPacket(
        val bytes: ByteArray,
        val motionEpoch: Long? = null,
        val critical: Boolean = false,
        val onSent: (() -> Unit)? = null,
        val onFailed: ((Throwable) -> Unit)? = null,
    )
    private val outboundLock = RobotLock()
    private val urgentOutbound = ArrayDeque<OutboundPacket>()
    private val normalOutbound = ArrayDeque<OutboundPacket>()
    private var outboundClosed = false
    private val outboundSignal = Channel<Unit>(Channel.CONFLATED)
    private val outboundStarted = AtomicBoolean(false)
    private val pendingOutbound = AtomicInt(0)
    @Volatile private var mode = Protocol.MODE_NORMAL
    @Volatile private var labRunning = false
    private var labOperations = 0
    private var labOwner: Any? = null
    @Volatile private var remote = false
    private var remoteWorkModeActive = false
    private var controlEpoch = 0L
    @Volatile private var powerTransition = false
    @Volatile var product: RobotProduct = RobotProduct()
        private set
    private val modeMutex = Mutex()
    private val speakerUploadMutex = Mutex()
    private fun checkArmControl() {
        check(remote && connected && !labRunning && labOperations == 0 && !powerTransition && !tracking.value.blocksManualControl && !vision.value.ownsPipeline && !challenge.value.ownsRound &&
            !addressing.state.value.blocksControl && !calibration.state.value.blocksControl && !firmware.state.value.blocksControl &&
            robotNanoTime() - lastReceivedNanos < 500_000_000) { "请结束其他任务并检查连接后启用遥控" }
    }
    private suspend fun extensionAccess(action: suspend () -> Unit) {
        check(modeMutex.tryLock()) { "请等待控制模式切换结束" }
        try {
            txLock.withLock {
                check(connected && !labRunning && labOperations == 0 && !powerTransition && !addressing.state.value.blocksControl &&
                    !calibration.state.value.blocksControl && !firmware.state.value.blocksControl &&
                    robotNanoTime() - lastReceivedNanos < 500_000_000) { "请结束其他任务并检查连接后重试" }
            }
            action()
        } finally { modeMutex.unlock() }
    }
    private suspend fun <T> withIdleControl(allowFirmware: Boolean = false, action: suspend () -> T): T {
        check(modeMutex.tryLock()) { "请等待控制模式切换结束" }
        try {
            txLock.withLock { check(connected && !powerTransition && !remote && !labRunning && labOperations == 0 && !tracking.value.blocksManualControl && !vision.value.ownsPipeline && !challenge.value.ownsRound && !addressing.state.value.blocksControl && !calibration.state.value.blocksControl && (allowFirmware || !firmware.state.value.blocksControl)) { "请先退出遥控、挑战、脚本、编址、校准或固件任务" } }
            return action()
        } finally { modeMutex.unlock() }
    }
    private suspend fun powerChange(allowFirmware: Boolean = false, action: suspend () -> Unit) = withIdleControl(allowFirmware) {
        txLock.withLock { check(robotNanoTime() - lastReceivedNanos < 500_000_000) { "数据已过期，请检查连接后重试" } }
        check(storageAccess.tryLock()) { "请等待存储任务结束" }
        try {
            check(!cameraCommands.storageWritePending && cameraCommands.state.value.storage?.let { !it.recording && !it.formatting && !it.shooting } != false) { "请先停止机内拍录或格式化" }
            action()
        } finally { storageAccess.unlock() }
    }
    private suspend fun maintenanceChange(allowFirmware: Boolean = false, action: suspend () -> Unit) = powerChange(allowFirmware) {
        txLock.withLock {
            check(!cameraViewChanging && cameraCommands.state.value.storage?.shooting != true) { "请等待相机任务结束" }
            clearMotionInput()
            if (!allowFirmware || !firmware.state.value.loaderMayBeActive) media(false)
        }
        action()
    }
    private var controlPayload = RemoteControl.velocity(0.0,0.0,0.0)
    private var gimbalPayload = RemoteControl.gimbalVelocity(0.0, 0.0)
    private var gimbalInput = 0.0 to 0.0
    private var chassisYawInput = 0.0
    private var cameraInput = 0.0 to 0.0
    private var cameraRelative = false
    @Volatile private var yawSample: Pair<Double, Long>? = null
    val cameraYaw: Double? get() = yawSample?.takeIf { robotNanoTime() - it.second < 500_000_000 }?.first
    private var inputDeadline = 0L
    private var triggerDeadline = 0L
    private val objectTracking = ObjectTracking(
        send = { id, payload -> send(Protocol.HOST_VISION, Protocol.ATTR_NEED_ACK, Protocol.CMDSET_VISION, id, payload) },
        nowMillis = { robotNanoTime() / 1_000_000 },
        stopMotion = {
            controlPayload = RemoteControl.velocity(0.0, 0.0, 0.0)
            gimbalPayload = RemoteControl.gimbalVelocity(0.0, 0.0)
            gimbalInput = 0.0 to 0.0; chassisYawInput = 0.0; cameraInput = 0.0 to 0.0; triggerDeadline = 0
            runCatching { send(Protocol.HOST_CHASSIS, Protocol.ATTR_NEED_ACK, Protocol.CMDSET_RM, Protocol.CMD_RM_WHEEL_SPEED_SET, ByteArray(8)) }
            runCatching { send(Protocol.HOST_GIMBAL, Protocol.ATTR_NO_ACK, Protocol.CMDSET_GIMBAL, Protocol.CMD_GIMBAL_EXT_CTRL_ACCEL, gimbalPayload) }
        },
    )
    val tracking get() = objectTracking.state
    private val visionControl = cn.elonzh.hanppie.robot.vision.VisionControl(
        send = { receiver, id, payload -> send(receiver, Protocol.ATTR_NEED_ACK, Protocol.CMDSET_VISION, id, payload) },
        nowMillis = { robotNanoTime() / 1_000_000 },
        stopGimbal = {
            controlPayload = RemoteControl.velocity(0.0, 0.0, 0.0)
            cameraInput = 0.0 to 0.0; chassisYawInput = 0.0
            gimbalInput = 0.0 to 0.0
            gimbalPayload = RemoteControl.gimbalVelocity(0.0, 0.0)
            triggerDeadline = 0
            send(Protocol.HOST_GIMBAL, Protocol.ATTR_NO_ACK, Protocol.CMDSET_GIMBAL, Protocol.CMD_GIMBAL_EXT_CTRL_ACCEL, gimbalPayload)
        },
    )
    val vision get() = visionControl.state
    private val challengeSetup = ChallengeSetup(
        remoteEffects.first { it.set == Protocol.CMDSET_RM && it.id == Protocol.CMD_RM_GAME_STATE_SYNC }.payload.hexBytes(),
        { id, payload -> send(Protocol.HOST_HDVT_UAV, Protocol.ATTR_NEED_ACK, Protocol.CMDSET_RM, id, payload) },
        { robotNanoTime() / 1_000_000 })
    private var challengeVisionStarted = false
    private val challengeRound = ChallengeRound({ robotNanoTime() / 1_000_000 }, {
        challengeSetup.stop()
        visionControl.stop()
        clearChallengeMotion()
        if (active.load() && !firmware.state.value.loaderMayBeActive) {
            send(Protocol.HOST_CHASSIS, Protocol.ATTR_NEED_ACK, Protocol.CMDSET_RM, Protocol.CMD_RM_WHEEL_SPEED_SET, ByteArray(8))
            send(Protocol.HOST_GIMBAL, Protocol.ATTR_NO_ACK, Protocol.CMDSET_GIMBAL, Protocol.CMD_GIMBAL_EXT_CTRL_ACCEL, gimbalPayload)
        }
    })
    val challenge get() = challengeRound.state
    private val gunCoolingControl = cn.elonzh.hanppie.robot.remote.GunCooling({ robotNanoTime() / 1_000_000 }) { payload ->
        send(Protocol.HOST_HDVT_UAV, Protocol.ATTR_NEED_ACK, Protocol.CMDSET_RM, Protocol.CMD_RM_SYSTEM_STATUS_CONFIG, payload)
    }
    val gunCooling get() = gunCoolingControl.state
    private fun gunCoolingAllowed() = remote && active.load() && !labRunning && !powerTransition &&
        !addressing.state.value.blocksControl && !calibration.state.value.blocksControl && !firmware.state.value.blocksControl
    fun coolGun() = txLock.withLock {
        check(!modeMutex.isLocked && gunCoolingAllowed() && !tracking.value.blocksManualControl &&
            !vision.value.blocksManualControl && !challenge.value.blocksControl && robotNanoTime() - lastReceivedNanos < 500_000_000) { "当前不能请求枪管冷却" }
        triggerDeadline = 0
        gunCoolingControl.request()
    }
    fun startChallenge(configuration: ChallengeConfiguration) = txLock.withLock {
        check(!modeMutex.isLocked) { "请等待控制模式切换结束" }
        requireVisionAvailable()
        if (challenge.value.phase == ChallengePhase.RESULT && challenge.value.stopConfirmed) challengeRound.dismissResult()
        check(!challenge.value.ownsRound) { "请先结束当前挑战" }
        clearMotionInput()
        inputDeadline = robotNanoTime() + RemoteControl.INPUT_TIMEOUT_NS
        challengeVisionStarted = false
        challengeRound.prepare(configuration)
        challengeSetup.prepare(configuration)
    }
    fun stopChallenge() = txLock.withLock { challengeRound.cancel() }
    fun dismissChallenge() = txLock.withLock { challengeRound.dismissResult() }
    private fun clearChallengeMotion() {
        triggerDeadline = 0
        controlPayload = RemoteControl.velocity(0.0, 0.0, 0.0)
        gimbalPayload = RemoteControl.gimbalVelocity(0.0, 0.0)
        cameraInput = 0.0 to 0.0; gimbalInput = 0.0 to 0.0; chassisYawInput = 0.0
    }
    fun startVision(mode: cn.elonzh.hanppie.robot.vision.VisionMode, color: cn.elonzh.hanppie.robot.vision.VisionColor? = null) = txLock.withLock {
        requireVisionAvailable()
        check(!challenge.value.ownsRound) { "请先结束当前挑战" }
        clearMotionInput()
        inputDeadline = robotNanoTime() + RemoteControl.INPUT_TIMEOUT_NS
        visionControl.start(mode, color)
    }
    private fun requireVisionAvailable() {
        check(remote && active.load() && !labRunning && !powerTransition && !tracking.value.blocksManualControl &&
            !addressing.state.value.blocksControl && !calibration.state.value.blocksControl && !firmware.state.value.blocksControl &&
            robotNanoTime() - lastReceivedNanos < 500_000_000) { "请结束其他任务并检查连接后启用遥控" }
        check(!cameraViewChanging && !cameraZoomMayBeActive) { "请先将相机恢复到 1 倍变焦" }
        check(!vision.value.ownsPipeline) { "请先结束当前视觉模式" }
    }
    fun stopVision() = txLock.withLock { challengeRound.cancel(); visionControl.stop() }
    fun startTracking() = txLock.withLock {
        check(remote && active.load() && !labRunning && robotNanoTime() - lastReceivedNanos < 500_000_000)
        check(!vision.value.ownsPipeline && !challenge.value.ownsRound) { "请先结束当前视觉模式或挑战" }
        check(!cameraViewChanging && !cameraZoomMayBeActive) { "请先将相机恢复到 1 倍变焦" }
        armCommands.stopControl()
        inputDeadline = robotNanoTime() + RemoteControl.INPUT_TIMEOUT_NS
        objectTracking.start()
    }
    fun selectTrackingTarget(x: Float, y: Float) = txLock.withLock { objectTracking.select(x, y) }
    fun confirmTracking() = txLock.withLock {
        check(remote && active.load() && robotNanoTime() < inputDeadline && robotNanoTime() - lastReceivedNanos < 500_000_000)
        objectTracking.confirm()
    }
    fun stopTracking() = txLock.withLock { objectTracking.stop() }
    @Volatile var onVideo: ((ByteArray) -> Unit)? = null
    @Volatile var onVideoDiscontinuity: (() -> Unit)? = null
    @Volatile var onAudio: ((ByteArray) -> Unit)? = null

    suspend fun enterRemote() = withContext(Dispatchers.IO) {
        modeMutex.withLock {
            val (alreadyRemote, startEpoch) = txLock.withLock {
                check(!closed.load() && connected && !labRunning && labOperations == 0 && !powerTransition &&
                    !addressing.state.value.blocksControl && !calibration.state.value.blocksControl &&
                    !firmware.state.value.blocksControl) { "请先结束脚本、电源、编址、校准或固件任务" }
                remote to controlEpoch
            }
            if (!alreadyRemote) {
                txLock.withLock {
                    check(!closed.load() && active.load() && controlEpoch == startEpoch) { "遥控进入已被停止或关闭" }
                    cameraViewRevision++; gunCoolingControl.retire(); mode = Protocol.MODE_REMOTE
                }
                try {
                    for (c in remoteSetup + remoteEffects) {
                        currentCoroutineContext().ensureActive()
                        txLock.withLock {
                            check(!closed.load() && active.load() && controlEpoch == startEpoch) { "遥控进入已被停止或关闭" }
                            if (c.control) sendNeutral() else send(c.receiver, c.attr, c.set, c.id, c.payload.hexBytes(), flags = c.flags.hexBytes())
                        }
                        delay(10)
                    }
                    txLock.withLock {
                        check(!closed.load() && active.load() && controlEpoch == startEpoch) { "遥控进入已被停止或关闭" }
                        send(Protocol.HOST_CHASSIS, Protocol.ATTR_NEED_ACK, Protocol.CMDSET_RM, Protocol.CMD_RM_WORK_MODE_SET, byteArrayOf(1))
                        remoteWorkModeActive = true
                        send(Protocol.HOST_CHASSIS, Protocol.ATTR_NEED_ACK, Protocol.CMDSET_RM, Protocol.CMD_RM_SPEED_MODE_SET, byteArrayOf(0))
                        remote = true
                    }
                    halt()
                } catch (error: Throwable) {
                    txLock.withLock { if (!remote) mode = Protocol.MODE_NORMAL }
                    throw error
                }
            }
        }
    }
    fun drive(x: Double, y: Double, z: Double, pitch: Double, yaw: Double, cameraRelative: Boolean = false) = txLock.withLock {
        check(remote && active.load()) { "遥控未启用" }
        if (robotNanoTime() - lastReceivedNanos >= 500_000_000) {
            clearMotionInput()
            runCatching { sendNeutral(forceActuatorStop = true) }
            error("500 毫秒未收到机器人数据，遥控已安全停止")
        }
        // Validate and encode ALL axes before ANY branch that could renew deadlines or mutate state (R3-CORE P1-10, R4-CORE P2).
        val nextControl: ByteArray
        val nextGimbal: ByteArray
        try {
            nextControl = RemoteControl.velocity(x, y, z)
            nextGimbal = RemoteControl.gimbalVelocity(pitch, yaw)
        } catch (error: IllegalArgumentException) {
            clearMotionInput()
            runCatching { sendNeutral(forceActuatorStop = true) }
            throw error
        }
        if (tracking.value.blocksManualControl) {
            if (listOf(x, y, z, pitch, yaw).any { it != 0.0 }) objectTracking.stop()
            inputDeadline = robotNanoTime() + RemoteControl.INPUT_TIMEOUT_NS
            return@withLock
        }
        if (challenge.value.blocksControl) {
            clearChallengeMotion()
            inputDeadline = robotNanoTime() + RemoteControl.INPUT_TIMEOUT_NS
            return@withLock
        }
        if (vision.value.blocksManualControl || vision.value.ownsGimbal && (pitch != 0.0 || yaw != 0.0)) {
            if (pitch != 0.0 || yaw != 0.0) visionControl.stop()
            inputDeadline = robotNanoTime() + RemoteControl.INPUT_TIMEOUT_NS
            return@withLock
        }
        controlPayload = nextControl
        chassisYawInput = z
        gimbalInput = pitch to yaw
        this.cameraRelative = cameraRelative
        cameraInput = x to y
        gimbalPayload = nextGimbal
        inputDeadline = robotNanoTime() + RemoteControl.INPUT_TIMEOUT_NS
    }
    fun halt() = txLock.withLock {
        cameraViewRevision++
        addressingCommands.stopWheel()
        objectTracking.stop()
        clearMotionInput()
        if (active.load()) sendNeutral()
    }
    /** Best-effort stop for explicit disconnect, link loss, and a newly restored session. */
    fun safetyStop(repetitions: Int = 3) {
        require(repetitions in 1..10)
        txLock.withLock {
            controlEpoch++
            purgeStaleMotionOutbound(controlEpoch)
            remote = false
            cameraViewRevision++
            runCatching { objectTracking.stop() }
            runCatching { clearMotionInput() }
        }
        repeat(repetitions) { index ->
            txLock.withLock {
                if (active.load()) {
                    runCatching { addressingCommands.stopWheel() }
                    runCatching { sendNeutral(forceActuatorStop = true) }
                }
            }
            if (index + 1 < repetitions) robotSleep(20)
        }
    }
    private fun clearMotionInput() {
        challengeRound.cancel()
        visionControl.stop()
        armCommands.stopControl()
        if (firmware.state.value.loaderMayBeActive) armCommands.retireIdentification() else armCommands.stopIdentification()
        if (firmware.state.value.loaderMayBeActive) extensionCommands.retireIdentification() else extensionCommands.stopIdentification()
        inputDeadline = 0; triggerDeadline = 0
        controlPayload = RemoteControl.velocity(0.0,0.0,0.0)
        gimbalPayload = RemoteControl.gimbalVelocity(0.0, 0.0)
        cameraInput = 0.0 to 0.0
        gimbalInput = 0.0 to 0.0; chassisYawInput = 0.0
    }
    /** The S1-verified route sends 3f:51 to hdvt_uav_id (900 -> 0x09), not EP's 0x17. */
    suspend fun fireGelOnce(onSent: (Int) -> Unit = {}): Int = withContext(Dispatchers.IO) {
        var fireLedEnabled = false
        var blasterLedEnabled = false
        try {
            val fireSequence = txLock.withLock {
                check(remote && active.load() && robotNanoTime() - lastReceivedNanos < 500_000_000 && !labRunning && !gunCooling.value.ownsCooling && !tracking.value.blocksManualControl && !vision.value.blocksManualControl && !challenge.value.blocksControl && (!challenge.value.ownsRound || challenge.value.configuration?.firing == ChallengeFiring.GEL)) { "遥控未启用" }
                send(Protocol.HOST_HDVT_UAV, Protocol.ATTR_NEED_ACK, Protocol.CMDSET_RM, Protocol.CMD_RM_LED_COLOR_SET, RemoteControl.muzzleFireLed(true))
                fireLedEnabled = true
                send(Protocol.HOST_GUN, Protocol.ATTR_NEED_ACK, Protocol.CMDSET_RM, Protocol.CMD_RM_GUN_LED_SET, RemoteControl.blasterLed(true))
                blasterLedEnabled = true
                send(Protocol.HOST_HDVT_UAV, Protocol.ATTR_NEED_ACK, Protocol.CMDSET_RM, Protocol.CMD_RM_SHOOT_CMD, byteArrayOf(1))
            }
            onSent(fireSequence)
            delay(400)
            fireSequence
        } finally {
            if (fireLedEnabled || blasterLedEnabled) txLock.withLock {
                if (active.load()) runCatching {
                    if (blasterLedEnabled) send(Protocol.HOST_GUN, Protocol.ATTR_NEED_ACK, Protocol.CMDSET_RM, Protocol.CMD_RM_GUN_LED_SET, RemoteControl.blasterLed(false))
                    if (fireLedEnabled) send(Protocol.HOST_HDVT_UAV, Protocol.ATTR_NEED_ACK, Protocol.CMDSET_RM, Protocol.CMD_RM_LED_COLOR_SET, RemoteControl.muzzleFireLed(false))
                }
            }
        }
    }

    private fun checkSpeakerAllowed() {
        check(remote && active.load() && !labRunning && labOperations == 0 && !powerTransition) { "遥控未启用" }
    }

    /** Upload a bounded, length-prefixed Opus clip through the S1-verified speaker route without holding txLock across delays. */
    suspend fun playSpeaker(encoded: ByteArray): Int = withContext(Dispatchers.IO) {
        require(encoded.isNotEmpty()) { "对讲录音为空" }
        require(encoded.size <= 0xffff) { "对讲录音过长" }
        val chunks = encoded.asList().chunked(SpeakerAudio.chunkBytes).map { part -> part.toByteArray() }
        speakerUploadMutex.withLock {
            txLock.withLock {
                checkSpeakerAllowed()
                send(Protocol.HOST_HDVT_UAV, Protocol.ATTR_NEED_ACK, Protocol.CMDSET_RM, Protocol.CMD_RM_AUDIO_TRANSFER, SpeakerAudio.start(chunks.size, encoded.size))
            }
            delay(55)
            chunks.forEachIndexed { index, chunk ->
                currentCoroutineContext().ensureActive()
                txLock.withLock {
                    checkSpeakerAllowed()
                    send(Protocol.HOST_HDVT_UAV, Protocol.ATTR_NO_ACK, Protocol.CMDSET_COMMON, Protocol.CMD_FW_TRANSMIT, SpeakerAudio.block(chunk, index))
                }
                if (index + 1 < chunks.size) delay(6)
            }
            delay(55)
            currentCoroutineContext().ensureActive()
            txLock.withLock {
                checkSpeakerAllowed()
                send(Protocol.HOST_HDVT_UAV, Protocol.ATTR_NEED_ACK, Protocol.CMDSET_RM, Protocol.CMD_RM_AUDIO_TRANSFER,
                    byteArrayOf(2) + robotMd5(encoded))
            }
            delay(107)
            currentCoroutineContext().ensureActive()
            txLock.withLock {
                checkSpeakerAllowed()
                send(Protocol.HOST_HDVT_UAV, Protocol.ATTR_NEED_ACK, Protocol.CMDSET_RM, Protocol.CMD_RM_PLAY_SOUND_TASK, SpeakerAudio.playPayload)
            }
            chunks.size
        }
    }
    suspend fun exitRemote() = withContext(Dispatchers.IO) {
        modeMutex.withLock {
            val needsExit = txLock.withLock {
                cameraViewRevision++
                challengeRound.leave()
                val hadRemote = remote || remoteWorkModeActive
                remote = false
                if (hadRemote) {
                    runCatching { addressingCommands.stopWheel() }
                    runCatching { objectTracking.stop() }
                    clearMotionInput()
                    if (active.load()) runCatching { sendNeutral(forceActuatorStop = true) }
                }
                hadRemote
            }
            if (!needsExit) return@withLock
            try {
                if (connected) for (c in remoteExit) {
                    if (c.control) sendNeutral(forceActuatorStop = true)
                    else send(c.receiver, c.attr, c.set, c.id, c.payload.hexBytes(), flags = c.flags.hexBytes())
                    delay(10)
                }
            } finally {
                withContext(NonCancellable) {
                    txLock.withLock {
                        remote = false
                        clearMotionInput()
                        gunCoolingControl.retire()
                        if (active.load() && remoteWorkModeActive) {
                            runCatching { sendNeutral(forceActuatorStop = true) }
                            runCatching {
                                sendInternal(
                                    Protocol.HOST_CHASSIS,
                                    Protocol.ATTR_NEED_ACK,
                                    Protocol.CMDSET_RM,
                                    Protocol.CMD_RM_WORK_MODE_SET,
                                    byteArrayOf(0),
                                    urgent = true,
                                    critical = true,
                                )
                                remoteWorkModeActive = false
                            }
                        } else {
                            remoteWorkModeActive = false
                        }
                    }
                    normalMode()
                }
            }
        }
    }
    fun fireInfrared() = txLock.withLock {
        if (robotNanoTime() - lastReceivedNanos >= 500_000_000) {
            triggerDeadline = 0
            error("500 毫秒未收到机器人数据，发射已安全停止")
        }
        check(remote && active.load() && !gunCooling.value.ownsCooling && !tracking.value.blocksManualControl && !vision.value.blocksManualControl && !challenge.value.blocksControl && (!challenge.value.ownsRound || challenge.value.configuration?.firing == ChallengeFiring.INFRARED)) { "遥控未启用" }
        triggerDeadline = robotNanoTime() + 120_000_000
    }
    fun setLed(red: Int, green: Int, blue: Int, enabled: Boolean = true) = txLock.withLock {
        check(active.load()) { "机器人未连接" }
        send(Protocol.HOST_HDVT_UAV, Protocol.ATTR_NEED_ACK, Protocol.CMDSET_RM, Protocol.CMD_RM_LED_COLOR_SET, RemoteControl.led(red, green, blue, enabled))
    }
    fun setSpeakerVolume(volume: Int) = txLock.withLock {
        check(active.load()) { "机器人未连接" }
        val clamped = volume.coerceIn(0, 100)
        send(Protocol.HOST_CAMERA, Protocol.ATTR_NEED_ACK, Protocol.CMDSET_RM, Protocol.CMD_RM_SET_SPEAKER_VOLUME, byteArrayOf(clamped.toByte()))
    }
    fun media(start: Boolean, audio: Boolean = false, resolution: VideoResolution = VideoResolution.R720P) = txLock.withLock {
        check(!start || !powerTransition && !addressing.state.value.blocksControl && !calibration.state.value.blocksControl && !firmware.state.value.blocksControl) { "电源、编址、校准或固件操作期间不能开启媒体流" }
        if (start) send(Protocol.HOST_CAMERA, Protocol.ATTR_NEED_ACK, Protocol.CMDSET_CAMERA, Protocol.CMD_SET_VIDEO_FORMAT, resolution.payload)
        for (control in if (start) listOf(1, 2) else listOf(2, 1))
            send(Protocol.HOST_CAMERA, Protocol.ATTR_NEED_ACK, Protocol.CMDSET_RM, Protocol.CMD_RM_STREAM_CTRL, byteArrayOf(control.toByte(), if (start) 1 else 0, 0))
        if (start && audio) send(Protocol.HOST_CAMERA, Protocol.ATTR_NEED_ACK, Protocol.CMDSET_RM, Protocol.CMD_RM_SET_AUDIO_STATUS, byteArrayOf(1))
    }
    @Volatile var lastReceivedNanos: Long = 0; private set
    override val connected: Boolean get() = active.load()

    companion object {
        internal const val VIDEO_DISPATCH_CAPACITY = 512

        suspend fun discover(timeoutMillis: Long = 3000, localIp: String = "0.0.0.0", network: RobotTransport = RobotTransport.Default): List<DiscoveredRobot> =
            withContext(Dispatchers.IO) {
                require(timeoutMillis in 1..30000)
                val found = linkedMapOf<String, DiscoveredRobot>()
                network.openDatagram().use { socket ->
                    socket.reuseAddress = true
                    socket.broadcast = true
                    socket.bind(localIp, Protocol.APP_PORT)
                    socket.soTimeout = 200
                    val deadline = robotNanoTime() + timeoutMillis * 1_000_000
                    while (robotNanoTime() < deadline) {
                        coroutineContext.ensureActive()
                        val packet = socket.receive(2048) ?: continue
                        Protocol.broadcast(packet.bytes)?.let { decoded ->
                            // The official App routes by the UDP source. The embedded address may still
                            // contain the previous router lease while the robot changes network mode.
                            val sourceIp = packet.ip
                            val robot = decoded.copy(ip = sourceIp)
                            found["${robot.mac}/${robot.appId}"] = robot
                        }
                    }
                }
                found.values.toList()
            }

        /** Waits for the first pairing broadcast. The App session must be established before the final ACK. */
        suspend fun waitForRouterPairing(
            appId: String,
            timeoutMillis: Long = 120_000,
            localIp: String = "0.0.0.0",
            network: RobotTransport = RobotTransport.Default,
        ): RouterPairing = withContext(Dispatchers.IO) {
            require(Regex("[0-9a-fA-F]{8}").matches(appId)) { "AppID 必须是 8 位十六进制字符" }
            require(timeoutMillis in 1..360_000)
            val normalizedAppId = appId.lowercase()
            network.openDatagram().use { socket ->
                socket.reuseAddress = true
                socket.broadcast = true
                socket.bind(localIp, Protocol.APP_PORT)
                socket.soTimeout = 200
                val deadline = robotNanoTime() + timeoutMillis * 1_000_000
                while (robotNanoTime() < deadline) {
                    coroutineContext.ensureActive()
                    val packet = socket.receive(2048) ?: continue
                    val decoded = Protocol.broadcast(packet.bytes) ?: continue
                    val sourceIp = packet.ip
                    val robot = decoded.copy(ip = sourceIp)
                    if (!robot.pairing) continue
                    if (!robot.appId.equals(normalizedAppId, ignoreCase = true)) continue
                    return@withContext RouterPairing(robot, packet.port)
                }
            }
            error("扫码配网超时，请重试")
        }

        /** Completes router pairing after the App session is live, matching the official App sequence. */
        suspend fun acknowledgeRouterPairing(
            pairing: RouterPairing,
            appId: String,
            localIp: String = "0.0.0.0",
            network: RobotTransport = RobotTransport.Default,
        ) = withContext(Dispatchers.IO) {
            require(Regex("[0-9a-fA-F]{8}").matches(appId)) { "AppID 必须是 8 位十六进制字符" }
            require(pairing.robot.appId.equals(appId, ignoreCase = true)) { "配网 AppID 与二维码不一致" }
            val acknowledgement = appId.lowercase().encodeToByteArray()
            network.openDatagram().use { socket ->
                socket.reuseAddress = true
                socket.broadcast = true
                socket.bind(localIp, Protocol.APP_PORT)
                socket.send(acknowledgement, pairing.robot.ip, pairing.sourcePort)
            }
        }
    }

    suspend fun connect() = withContext(Dispatchers.IO) {
        txLock.withLock {
            check(!closed.load()) { "会话已关闭，请创建新会话" }
            check(!connectStarted && socket == null) { "会话已经打开" }
            connectStarted = true
        }
        product = RobotProduct()
        var openedUdp: RobotDatagram? = null
        try {
            claimIdentity()
            coroutineContext.ensureActive()
            val udp = network.openDatagram()
            openedUdp = udp
            txLock.withLock {
                check(!closed.load() && socket == null) { "会话已关闭" }
                socket = udp
            }
            udp.receiveBufferSize = 4 * 1024 * 1024
            udp.bind(target.localIp, target.localPort)
            udp.soTimeout = 200
            val deadline = robotNanoTime() + target.sessionTimeoutMillis * 1_000_000
            var acknowledged = false
            while (robotNanoTime() < deadline && !acknowledged) {
                coroutineContext.ensureActive()
                check(!closed.load()) { "会话已关闭" }
                sendPacket(envelope.preconnect())
                val packet = udp.receive() ?: continue
                val data = packet.bytes
                if (packet.ip != destination || packet.port != target.remotePort || !isValidOuterPacket(data, preconnect = true)) continue
                val incomingSession = data.u16(2)
                if (incomingSession == 0) continue
                if (incomingSession == envelope.session) {
                    txLock.withLock { envelope.observe(data) }
                    acknowledged = true
                } else envelope.session = ((incomingSession + 1) and 65535).coerceAtLeast(1)
            }
            check(acknowledged) { "机器人未响应，请检查连接或重试" }
            udp.soTimeout = 5
            // Fence activation against concurrent close() so connect() never publishes active into a cancelled scope (R4-CORE P1-12).
            startCallbackDispatchers()
            txLock.withLock {
                check(!closed.load() && socket === udp) { "会话已关闭" }
                lastReceivedNanos = robotNanoTime()
                active.store(true)
            }
            receiverScope.launch { receiveLoop() }
            for (command in connectionSetup) {
                coroutineContext.ensureActive()
                check(connected && !closed.load()) { "连接中断，请重试" }
                if (command.control) sendNeutral() else send(command.receiver, Protocol.ATTR_NEED_ACK, command.set,
                    command.id, command.payload.hexBytes(), flags = command.flags.hexBytes())
                delay(if (command.control) 20 else 6)
            }
            logDispatch.trySend("App 会话已建立：${target.ip}:${target.remotePort}")
            coroutineContext.ensureActive()
        } catch (error: Exception) {
            runCatching { openedUdp?.close() }
            close()
            throw error
        }
    }

    private suspend fun claimIdentity() {
        network.openDatagram().use { udp ->
            udp.reuseAddress = true
            udp.broadcast = true
            udp.bind(target.localIp, Protocol.APP_PORT)
            udp.soTimeout = 200
            val claim = target.appId.lowercase().encodeToByteArray()
            val deadline = robotNanoTime() + target.identityTimeoutMillis * 1_000_000
            var nextSend = 0L
            var claimSent = false
            var routeFailure: RobotRouteException? = null
            while (robotNanoTime() < deadline) {
                currentCoroutineContext().ensureActive()
                if (robotNanoTime() >= nextSend) {
                    try {
                        udp.send(claim, destination, Protocol.ROBOT_APP_PORT)
                        claimSent = true
                        routeFailure = null
                        nextSend = robotNanoTime() + 1_000_000_000
                    } catch (error: RobotRouteException) {
                        routeFailure = error
                        nextSend = robotNanoTime() + 250_000_000
                    }
                }
                val packet = udp.receive() ?: continue
                if (packet.ip != destination) continue
                val robot = Protocol.broadcast(packet.bytes) ?: continue
                if (robot.appId.equals(target.appId, true)) return
                // A robot switching from the official App can still advertise its previous AppID.
                // Keep claiming our stable identity, then let the App-session handshake decide reachability.
            }
            if (!claimSent) {
                throw RobotRouteException(
                    "无法访问机器人所在本地网络；请检查系统本地网络权限与当前网络路由",
                    routeFailure,
                )
            }
            onLog("未收到身份广播，使用指定目标进行会话握手")
        }
    }

    override fun send(receiver: Int, attr: Int, set: Int, id: Int, payload: ByteArray,
             sender: Int, flags: ByteArray): Int =
        sendInternal(receiver, attr, set, id, payload, sender, flags)

    private fun sendInternal(
        receiver: Int,
        attr: Int,
        set: Int,
        id: Int,
        payload: ByteArray = byteArrayOf(),
        sender: Int = Protocol.HOST_MOBILE,
        flags: ByteArray = byteArrayOf(attr.toByte(), 0),
        motionEpoch: Long? = null,
        urgent: Boolean = false,
        critical: Boolean = false,
        onSent: (() -> Unit)? = null,
        onFailed: ((Throwable) -> Unit)? = null,
    ): Int = txLock.withLock {
        check(active.load()) { "机器人未连接" }
        val seq = sequence
        sequence = (sequence + 1) and 65535
        sendPacket(
            envelope.direct(Protocol.duss(sender, receiver, attr, set, id, payload, seq), flags),
            motionEpoch = motionEpoch,
            urgent = urgent,
            critical = critical,
            onSent = onSent,
            onFailed = onFailed,
        )
        seq
    }

    private suspend fun request(receiver: Int, set: Int, id: Int, payload: ByteArray): ByteArray =
        checkReply(requestRaw(receiver, set, id, payload, beforeSend = {}))

    private suspend fun requestAfterSend(receiver: Int, set: Int, id: Int, payload: ByteArray, afterSend: () -> Unit): ByteArray =
        checkReply(requestRaw(receiver, set, id, payload, beforeSend = {}, afterSend = afterSend))

    override suspend fun requestLab(id: Int, payload: ByteArray): ByteArray {
        require(id == Protocol.CMD_RM_SCRIPT_CTRL || id == Protocol.CMD_RM_SCRIPT_DOWNLOAD_FINSH)
        return requestRaw(Protocol.HOST_SCRATCH_SYS, Protocol.CMDSET_RM, id, payload, beforeSend = {})
    }

    private suspend fun requestChecked(
        receiver: Int,
        set: Int,
        id: Int,
        payload: ByteArray,
        beforeSend: () -> Unit,
    ): ByteArray = checkReply(requestRaw(receiver, set, id, payload, beforeSend = beforeSend))

    private fun checkReply(reply: ByteArray): ByteArray {
        if (reply.isEmpty()) throw RobotRequestException(RequestProblem.INVALID_RESPONSE)
        if (reply.u8(0) != 0) throw RobotRequestException(RequestProblem.REJECTED, reply.u8(0))
        return reply
    }

    private suspend fun requestRaw(
        receiver: Int,
        set: Int,
        id: Int,
        payload: ByteArray,
        beforeSend: () -> Unit,
        afterSend: () -> Unit = {},
    ): ByteArray {
        currentCoroutineContext().ensureActive()
        val pending = PendingRequest(receiver, set, id)
        var seq = -1
        try {
            txLock.withLock {
                if (!connected) throw RobotRequestException(RequestProblem.DISCONNECTED)
                beforeSend()
                val next = sequence
                sequence = (sequence + 1) and 65535
                check(pendingRequests.put(next, pending) == null)
                seq = next
                sendPacket(
                    envelope.direct(
                        Protocol.duss(Protocol.HOST_MOBILE, receiver, Protocol.ATTR_NEED_ACK, set, id, payload, next),
                        byteArrayOf(Protocol.ATTR_NEED_ACK.toByte(), 0),
                    ),
                    critical = true,
                    onSent = {
                        try {
                            afterSend()
                        } catch (error: Throwable) {
                            pending.reply.completeExceptionally(error)
                        }
                    },
                    onFailed = {
                        pending.reply.completeExceptionally(RobotRequestException(RequestProblem.DISCONNECTED))
                    },
                )
            }
            return withTimeoutOrNull(1_500) { pending.reply.await() }
                ?: throw RobotRequestException(RequestProblem.TIMED_OUT)
        } finally {
            if (seq >= 0) {
                txLock.withLock { if (pendingRequests[seq] === pending) pendingRequests.remove(seq) }
            }
        }
    }

    private fun receiveReply(frame: DussFrame) {
        val pending = pendingRequests[frame.sequence] ?: return
        if (!frame.valid || frame.sender != pending.receiver || frame.receiver != Protocol.HOST_MOBILE ||
            frame.attr !in listOf(Protocol.ATTR_ACK, Protocol.ATTR_RESP_NEED_ACK) ||
            frame.set != pending.set || frame.id != pending.id) return
        pendingRequests.remove(frame.sequence)
        pending.reply.complete(frame.payload)
    }

    private fun failRequests() {
        firmwareCommands.close()
        txLock.withLock {
        labUiCommands.close()
        mobileInfo.close()
        armCommands.close(sendCleanup = !firmware.state.value.loaderMayBeActive)
        extensionCommands.close(sendCleanup = !firmware.state.value.loaderMayBeActive)
        txLock.withLock { visionControl.close(sendCleanup = !firmware.state.value.loaderMayBeActive) }
        calibrationCommands.close()
        addressingCommands.close()
        audioCommands.close()
        wifiCommands.close()
        healthStore.close()
        gunCoolingControl.close()
        informationCommands.close()
        powerCommands.close()
        motionCommands.close()
        displayCommands.close()
        sdrCommands.close()
        cameraCommands.close()
        albumCommands.close()
        pendingRequests.values.forEach { it.reply.completeExceptionally(RobotRequestException(RequestProblem.DISCONNECTED)) }
        pendingRequests.clear()
        }
    }

    private fun sendNeutral(forceActuatorStop: Boolean = false) = txLock.withLock {
        if (forceActuatorStop) {
            // Emergency / forced stop preempts queued normal traffic and bypasses routine ticks
            // so no non-actuator failure can skip any of the three independent stop packets.
            val seq = sequence
            sequence = (sequence + 1) and 65535
            val controlPacket = envelope.control(Protocol.duss(Protocol.HOST_MOBILE, Protocol.HOST_HDVT_UAV, Protocol.ATTR_NO_ACK, Protocol.CMDSET_SPECIAL, Protocol.CMD_SPECIAL_RM_CONTROL, Protocol.neutral, seq))
            runCatching { sendPacket(controlPacket, urgent = true, critical = true) }
            runCatching { sendInternal(Protocol.HOST_CHASSIS, Protocol.ATTR_NEED_ACK, Protocol.CMDSET_RM, Protocol.CMD_RM_WHEEL_SPEED_SET, ByteArray(8), urgent = true, critical = true) }
            runCatching { sendInternal(Protocol.HOST_GIMBAL, Protocol.ATTR_NO_ACK, Protocol.CMDSET_GIMBAL, Protocol.CMD_GIMBAL_EXT_CTRL_ACCEL, RemoteControl.gimbalVelocity(0.0, 0.0), urgent = true, critical = true) }
            return@withLock
        }
        if (gunCoolingAllowed()) gunCoolingControl.tick() else gunCoolingControl.retire()
        cameraCommands.expire()
        labUiCommands.tick(labRunning && robotNanoTime() - lastReceivedNanos < 500_000_000)
        mobileInfo.tick(mobileInfoAllowed())
        audioCommands.expire()
        wifiCommands.expire()
        healthStore.expire()
        informationCommands.updateAge()
        addressingCommands.tick(robotNanoTime() - lastReceivedNanos < 500_000_000)
        calibrationCommands.tick()
        firmwareCommands.tick()
        extensionCommands.tick()
        armCommands.tick(remote && !labRunning && !powerTransition && !tracking.value.blocksManualControl && !vision.value.ownsPipeline && !challenge.value.ownsRound &&
            !addressing.state.value.blocksControl && !calibration.state.value.blocksControl && !firmware.state.value.blocksControl,
            robotNanoTime() - lastReceivedNanos < 500_000_000)
        val seq = sequence
        sequence = (sequence + 1) and 65535
        val fresh = remote && robotNanoTime() < inputDeadline
        objectTracking.tick(fresh && robotNanoTime() - lastReceivedNanos < 500_000_000)
        challengeSetup.tick()
        if (fresh && robotNanoTime() - lastReceivedNanos < 500_000_000 && challenge.value.phase == ChallengePhase.PREPARING && challengeSetup.environment.ready && !challengeVisionStarted) {
            challengeVisionStarted = true
            visionControl.start(cn.elonzh.hanppie.robot.vision.VisionMode.MARKERS)
        }
        visionControl.tick(fresh && robotNanoTime() - lastReceivedNanos < 500_000_000)
        challengeRound.tick(fresh && robotNanoTime() - lastReceivedNanos < 500_000_000, vision.value, challengeSetup.environment)
        if (challenge.value.blocksControl) clearChallengeMotion()
        val linkFresh = robotNanoTime() - lastReceivedNanos < 500_000_000
        if (!linkFresh) triggerDeadline = 0
        val payload = if (remote && linkFresh && !challenge.value.blocksControl && robotNanoTime() < triggerDeadline)
            "0000042000010840000230".hexBytes()
            else Protocol.neutral
        val epoch = controlEpoch
        val controlPacket = envelope.control(Protocol.duss(Protocol.HOST_MOBILE, Protocol.HOST_HDVT_UAV, Protocol.ATTR_NO_ACK, Protocol.CMDSET_SPECIAL, Protocol.CMD_SPECIAL_RM_CONTROL, payload, seq))
        sendPacket(controlPacket)
        if (remote && !tracking.value.blocksManualControl) {
            val manualFresh = fresh && linkFresh && !vision.value.blocksManualControl && !challenge.value.blocksControl
            var velocity = if (manualFresh) controlPayload else RemoteControl.velocity(0.0,0.0,0.0)
            var gimbal = if (manualFresh) gimbalPayload else RemoteControl.gimbalVelocity(0.0,0.0)
            if (manualFresh && cameraRelative) {
                val angle = cameraYaw
                if (vision.value.ownsGimbal) {
                    val body = angle?.let { RemoteControl.cameraVelocity(cameraInput.first, cameraInput.second, it) }
                        ?: (0.0 to 0.0)
                    velocity = RemoteControl.velocity(body.first, body.second, chassisYawInput)
                } else {
                    val drive = RemoteControl.cameraDrive(cameraInput.first, cameraInput.second, chassisYawInput, gimbalInput.second, angle)
                    velocity = RemoteControl.velocity(drive.forward, drive.right, drive.turn)
                    gimbal = RemoteControl.gimbalVelocity(gimbalInput.first, drive.pan)
                }
            }
            // S1 ChassisCtrl.stop uses wheel RPM zero, not body velocity zero.
            // Ignore the sign bit of each float so -0.0 also enters the stop path.
            if (velocity.indices.all { index -> velocity[index] == 0.toByte() || (index % 4 == 3 && velocity[index] == 0x80.toByte()) })
                sendInternal(Protocol.HOST_CHASSIS, Protocol.ATTR_NEED_ACK, Protocol.CMDSET_RM, Protocol.CMD_RM_WHEEL_SPEED_SET, ByteArray(8))
            else sendInternal(Protocol.HOST_CHASSIS, Protocol.ATTR_NO_ACK, Protocol.CMDSET_RM, Protocol.CMD_RM_SPEED_SET, velocity, motionEpoch = epoch)
            if (!vision.value.ownsGimbal)
                sendInternal(Protocol.HOST_GIMBAL, Protocol.ATTR_NO_ACK, Protocol.CMDSET_GIMBAL, Protocol.CMD_GIMBAL_EXT_CTRL_ACCEL, gimbal, motionEpoch = epoch)
        }
    }

    private fun purgeStaleMotionOutbound(validEpoch: Long) {
        val dropped = mutableListOf<OutboundPacket>()
        outboundLock.withLock {
            val iterator = normalOutbound.iterator()
            while (iterator.hasNext()) {
                val item = iterator.next()
                if (item.motionEpoch != null && item.motionEpoch != validEpoch) {
                    iterator.remove()
                    pendingOutbound.addAndFetch(-1)
                    dropped += item
                }
            }
        }
        dropped.forEach { it.onFailed?.invoke(IllegalStateException("运动指令已被停止撤销")) }
    }

    private fun sendPacket(
        data: ByteArray,
        motionEpoch: Long? = null,
        urgent: Boolean = false,
        critical: Boolean = false,
        onSent: (() -> Unit)? = null,
        onFailed: ((Throwable) -> Unit)? = null,
    ) {
        val udp = checkNotNull(socket) { "会话已关闭" }
        if (!outboundStarted.load()) {
            try {
                udp.send(data, destination, target.remotePort)
            } catch (error: Throwable) {
                onFailed?.invoke(error)
                throw error
            }
            onSent?.invoke()
            return
        }
        val item = OutboundPacket(data, motionEpoch, critical, onSent, onFailed)
        val accepted = outboundLock.withLock {
            if (outboundClosed) return@withLock false
            if (urgent) {
                urgentOutbound.addLast(item)
                pendingOutbound.addAndFetch(1)
                true
            } else {
                if (normalOutbound.size >= 512) {
                    val dropIndex = normalOutbound.indexOfFirst { !it.critical }
                    if (dropIndex < 0) return@withLock false
                    normalOutbound.removeAt(dropIndex)
                    pendingOutbound.addAndFetch(-1)
                }
                normalOutbound.addLast(item)
                pendingOutbound.addAndFetch(1)
                true
            }
        }
        if (!accepted) {
            val failure = IllegalStateException("发送队列不可用")
            onFailed?.invoke(failure)
            throw failure
        }
        outboundSignal.trySend(Unit)
    }

    private fun nextOutboundPacket(): OutboundPacket? = outboundLock.withLock {
        if (urgentOutbound.isNotEmpty()) urgentOutbound.removeFirst()
        else if (normalOutbound.isNotEmpty()) normalOutbound.removeFirst()
        else null
    }

    private fun drainOutbound() {
        outboundLock.withLock { outboundClosed = true }
        outboundSignal.close()
        if (outboundStarted.load()) {
            val deadline = robotNanoTime() + 100_000_000L
            while (pendingOutbound.load() > 0 && robotNanoTime() < deadline) {
                robotSleep(2)
            }
        }
        val undelivered = mutableListOf<OutboundPacket>()
        outboundLock.withLock {
            while (urgentOutbound.isNotEmpty()) {
                undelivered += urgentOutbound.removeFirst()
                pendingOutbound.addAndFetch(-1)
            }
            while (normalOutbound.isNotEmpty()) {
                undelivered += normalOutbound.removeFirst()
                pendingOutbound.addAndFetch(-1)
            }
        }
        if (undelivered.isNotEmpty()) {
            val closedError = IllegalStateException("会话已关闭")
            undelivered.forEach { it.onFailed?.invoke(closedError) }
        }
    }

    override fun isLabOwner(owner: Any): Boolean = txLock.withLock { labOwner == null || labOwner === owner }

    override fun clearLabRunIfOwner(owner: Any): Boolean = txLock.withLock {
        if (labOwner != null && labOwner !== owner) return@withLock false
        labUiCommands.reset(null)
        mobileInfo.reset(null)
        true
    }

    override suspend fun <T> withLabAccess(owner: Any, action: suspend () -> T): T {
        modeMutex.withLock {
            txLock.withLock {
                check(
                    connected && !remote && !remoteWorkModeActive && !powerTransition &&
                        (labOwner == null || labOwner === owner) &&
                        !addressing.state.value.blocksControl && !calibration.state.value.blocksControl &&
                        !firmware.state.value.blocksControl && !vision.value.ownsPipeline &&
                        !challenge.value.ownsRound && !arm.state.value.busy && !extensions.state.value.busy,
                ) { "请先退出遥控、挑战、电源、编址、校准、固件或扩展任务" }
                labOwner = owner
                labOperations++
            }
        }
        return try {
            action()
        } finally {
            txLock.withLock {
                labOperations = (labOperations - 1).coerceAtLeast(0)
                if (labOperations == 0 && !labRunning) labOwner = null
            }
        }
    }

    override fun labMode(running: Boolean) {
        txLock.withLock {
            check(!remote && !remoteWorkModeActive && !modeMutex.isLocked && !powerTransition && !addressing.state.value.blocksControl && !calibration.state.value.blocksControl && !firmware.state.value.blocksControl && !vision.value.ownsPipeline && !challenge.value.ownsRound && !arm.state.value.busy && !extensions.state.value.busy) { "请先退出遥控、挑战、电源、编址、校准、固件或扩展任务" }
            mode = Protocol.MODE_LAB; labRunning = running
            if (!running) {
                mobileInfo.reset()
                if (labOperations == 0) labOwner = null
            }
            armCommands.stopControl()
            armCommands.stopIdentification()
            extensionCommands.retire()
        }
    }
    fun normalMode() = txLock.withLock {
        mode = Protocol.MODE_NORMAL
        labRunning = false
        if (labOperations == 0) labOwner = null
        mobileInfo.reset()
    }

    private fun isValidOuterPacket(data: ByteArray, preconnect: Boolean): Boolean {
        if (data.size < 12) return false
        val channel = data.u8(6)
        if (preconnect) {
            if (channel !in listOf(0, 1, 3)) return false
        } else {
            if (channel !in 1..5) return false
        }
        var xor = 0
        for (index in 0 until 7) xor = xor xor data.u8(index)
        if (xor != data.u8(7)) return false
        if ((data.u8(1) and 0x80) == 0) return false
        val declaredLen = data.u8(0) or ((data.u8(1) and 0x0f) shl 8)
        val minLen = when (channel) {
            0 -> 12
            1 -> 28
            2 -> 21
            3 -> 12
            4 -> 34
            5 -> 20
            else -> return false
        }
        if (declaredLen < minLen || declaredLen != data.size) return false
        if (channel == 1) {
            if (data.size == 28) return true
            if (data.size < 34) return false
            return 34 + data.u16(32) == data.size
        }
        if (channel == 4) {
            return 34 + data.u16(32) == data.size
        }
        return true
    }

    private fun enqueueVideoChunk(payload: ByteArray) {
        if (videoDispatch.trySend(payload).isSuccess || !active.load()) return
        // Raw H.264 UDP fragments cannot be silently dropped mid-NALU: flush stale chunks
        // and signal a discontinuity so downstream decoders reset and wait for the next IDR.
        while (videoDispatch.tryReceive().isSuccess) {}
        videoDispatch.trySend(videoDiscontinuityMarker)
        videoDispatch.trySend(payload)
    }

    private fun startCallbackDispatchers() {
        if (outboundStarted.compareAndSet(false, true)) {
            receiverScope.launch(Dispatchers.IO) {
                fun flushAvailable() {
                    while (true) {
                        val item = nextOutboundPacket() ?: return
                        try {
                            if (item.motionEpoch != null) {
                                val stillValid = txLock.withLock { controlEpoch == item.motionEpoch && remote && active.load() }
                                if (!stillValid) continue
                            }
                            val udp = socket ?: throw IllegalStateException("会话已关闭")
                            udp.send(item.bytes, destination, target.remotePort)
                            item.onSent?.invoke()
                        } catch (error: Exception) {
                            item.onFailed?.invoke(error)
                        } finally {
                            pendingOutbound.addAndFetch(-1)
                        }
                    }
                }
                for (signal in outboundSignal) {
                    flushAvailable()
                }
                flushAvailable()
            }
        }
        receiverScope.launch(Dispatchers.Default) {
            for (payload in videoDispatch) {
                if (payload === videoDiscontinuityMarker) {
                    runCatching { onVideoDiscontinuity?.invoke() }
                } else {
                    runCatching { onVideo?.invoke(payload) }
                }
            }
        }
        receiverScope.launch(Dispatchers.Default) {
            for (payload in audioDispatch) {
                runCatching { onAudio?.invoke(payload) }
            }
        }
        receiverScope.launch(Dispatchers.Default) {
            for (frame in frameDispatch) {
                runCatching { onFrame(frame) }
            }
        }
        receiverScope.launch(Dispatchers.Default) {
            for (message in logDispatch) {
                runCatching { onLog(message) }
            }
        }
    }

    private fun receiveLoop() {
        var nextControl = 0L
        var nextKeepalive = 0L
        try {
            while (active.load()) {
                val udp = socket ?: break
                val packet = udp.receive()
                if (packet != null) {
                    val data = packet.bytes
                    if (packet.ip == destination && packet.port == target.remotePort &&
                        isValidOuterPacket(data, preconnect = false) && data.u16(2) == envelope.session) {
                        val channel = data.u8(6)
                        if (channel == 2 && data.size > 20) {
                            lastReceivedNanos = robotNanoTime()
                            enqueueVideoChunk(data.copyOfRange(20, data.size))
                        } else {
                        val payloadSpan = if (channel == 1 || channel == 4) {
                            val dussLen = if (data.size >= 34) data.u16(32) else 0
                            if (dussLen > 0) data.copyOfRange(34, 34 + dussLen) else byteArrayOf()
                        } else {
                            if (data.size > 20) data.copyOfRange(20, data.size) else byteArrayOf()
                        }
                        val expectsDuss = payloadSpan.isNotEmpty()
                        val validFrames = if (expectsDuss) Protocol.frames(payloadSpan).filter { it.valid } else emptyList()
                        if (!expectsDuss || validFrames.isNotEmpty()) {
                        lastReceivedNanos = robotNanoTime()
                        txLock.withLock { envelope.observe(data) }
                        validFrames.forEach { frame ->
                            Telemetry.gimbalYaw(frame)?.let { yaw -> yawSample = yaw to robotNanoTime() }
                            txLock.withLock {
                                objectTracking.receive(frame)
                                visionControl.receive(frame)
                                challengeSetup.receive(frame)
                                if (gunCoolingAllowed()) gunCoolingControl.receive(frame) else gunCoolingControl.retire()
                                if (challengeFireReport(frame) != null) challenge.value.sight?.let { challengeRound.fireStatus(vision.value, it) }
                                labUiCommands.receive(frame)
                                mobileInfo.receive(frame, mobileInfoAllowed())
                                val revision = cameraCommands.state.value.revision
                                cameraCommands.receive(frame)
                                audioCommands.receive(frame)
                                wifiCommands.receive(frame)
                                healthStore.receive(frame)
                                armCommands.receive(frame)
                                extensionCommands.receive(frame)
                                addressingCommands.receive(frame)
                                calibrationCommands.receive(frame)
                                val firmwareWasBlocking = firmware.state.value.blocksControl
                                firmwareCommands.receive(frame)
                                if (!firmwareWasBlocking && firmware.state.value.blocksControl)
                                    extensionCommands.retire(sendCleanup = !firmware.state.value.loaderMayBeActive)
                                if (!firmwareWasBlocking && firmware.state.value.blocksControl && remote) {
                                    clearMotionInput()
                                    runCatching { sendNeutral(forceActuatorStop = true) }
                                    remote = false
                                }
                                informationCommands.receive(frame)
                                albumCommands.receive(frame)
                                if (cameraCommands.state.value.revision != revision &&
                                    cameraCommands.state.value.storage?.let { !it.inserted || it.formatting || it.hasError } == true)
                                    albumCommands.invalidateStorage()
                                if (cameraCommands.state.value.revision != revision && !cameraViewChanging)
                                    cameraZoomMayBeActive = cameraCommands.state.value.zoomHundredths?.let { it != 100 } ?: cameraZoomMayBeActive
                                receiveReply(frame)
                            }
                            updateProduct(frame)
                            if (frame.set == Protocol.CMDSET_RM && frame.id == Protocol.CMD_RM_AUDIO_TO_APP) audioDispatch.trySend(frame.payload)
                            else frameDispatch.trySend(frame)
                        }
                        }
                        }
                    }
                }
                val now = robotNanoTime()
                check(now - lastReceivedNanos < 5_000_000_000) { "连接超时，已断开" }
                if (now >= nextControl) { sendNeutral(); nextControl = now + 20_000_000 }
                if (now >= nextKeepalive && !labRunning) {
                    send(Protocol.HOST_HDVT_UAV, Protocol.ATTR_NO_ACK, Protocol.CMDSET_RM, Protocol.CMD_RM_SPECIAL_CONTROL, mode.hexBytes())
                    if (mode == Protocol.MODE_NORMAL) send(Protocol.HOST_WIFI, Protocol.ATTR_NEED_ACK, Protocol.CMDSET_WIFI, Protocol.CMD_WIFI_AP_KEEPALIVE)
                    nextKeepalive = now + 800_000_000
                }
            }
        } catch (error: Exception) {
            if (active.load()) runCatching { safetyStop() }
            firmwareCommands.close()
            txLock.withLock { calibrationCommands.close(); addressingCommands.close() }
            if (active.exchange(false)) onLost(error.message ?: error::class.simpleName.orEmpty())
        } finally {
            closed.store(true)
            failRequests()
            drainOutbound()
            val toClose = txLock.withLock {
                active.store(false)
                val s = socket
                socket = null
                s
            }
            videoDispatch.close()
            audioDispatch.close()
            frameDispatch.close()
            logDispatch.close()
            toClose?.close()
            receiverScope.cancel()
        }
    }

    private fun updateProduct(frame: DussFrame) {
        RobotProductProtocol.updated(product, frame)?.let { updated ->
            val previous = product
            product = updated
            if (updated.model != previous.model) {
                val name = when (updated.model) {
                    RobotModel.UNKNOWN -> "未知"
                    RobotModel.ROBOMASTER_S1 -> "RoboMaster S1"
                    RobotModel.ROBOMASTER_EP -> "RoboMaster EP"
                }
                logDispatch.trySend("机器人型号：$name")
            }
        }
    }

    override fun close() {
        val needsWorkModeReset = txLock.withLock {
            closed.store(true)
            controlEpoch++
            labUiCommands.state.value.runId?.let { labUiCommands.setVisible(it, false) }
            remote || remoteWorkModeActive
        }
        if (active.load()) runCatching { safetyStop() }
        challengeRound.close()
        challengeSetup.close()
        firmwareCommands.close()
        armCommands.close(sendCleanup = !firmware.state.value.loaderMayBeActive)
        extensionCommands.close(sendCleanup = !firmware.state.value.loaderMayBeActive)
        txLock.withLock { visionControl.close(sendCleanup = !firmware.state.value.loaderMayBeActive) }
        txLock.withLock { calibrationCommands.close(); addressingCommands.close() }
        runCatching {
            txLock.withLock {
                if (active.load() && (needsWorkModeReset || remote || remoteWorkModeActive)) {
                    send(Protocol.HOST_CHASSIS, Protocol.ATTR_NEED_ACK, Protocol.CMDSET_RM, Protocol.CMD_RM_WORK_MODE_SET, byteArrayOf(0))
                    remoteWorkModeActive = false
                }
            }
        }
        drainOutbound()
        val toClose = txLock.withLock {
            active.store(false)
            val s = socket
            socket = null
            s
        }
        videoDispatch.close()
        audioDispatch.close()
        frameDispatch.close()
        logDispatch.close()
        failRequests()
        toClose?.close()
        receiverScope.cancel()
        product = RobotProduct()
    }
}
