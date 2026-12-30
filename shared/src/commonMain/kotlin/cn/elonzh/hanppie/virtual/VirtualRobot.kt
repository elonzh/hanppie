package cn.elonzh.hanppie.virtual

import cn.elonzh.hanppie.resources.Res
import cn.elonzh.hanppie.resources.virtual_lost
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.robot.media.VideoResolution
import cn.elonzh.hanppie.robot.product.*
import cn.elonzh.hanppie.robot.protocol.DiscoveredRobot
import cn.elonzh.hanppie.robot.protocol.DussFrame
import cn.elonzh.hanppie.robot.protocol.Protocol
import cn.elonzh.hanppie.robot.session.*
import cn.elonzh.hanppie.robot.telemetry.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlin.concurrent.Volatile
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.combine

internal enum class VirtualScenario(val option: String) {
    SHOWCASE("showcase"), LOW_BATTERY("low-battery"), FULL_CARD("full-card"), DISCONNECT("disconnect");

    companion object {
        fun parse(option: String): VirtualScenario = entries.firstOrNull { it.option == option }
            ?: throw IllegalArgumentException("HANPPIE_DEMO: ${entries.joinToString { it.option }}")
    }
}

/** One in-process device. No address, including a manually entered one, can select a network transport. */
internal class VirtualRobotRuntime(
    private val studio: VirtualStudio,
    scenario: VirtualScenario = VirtualScenario.SHOWCASE,
) : RobotRuntime {
    val simulation = Simulation(scenario)
    private val device = DiscoveredRobot("192.0.2.1", "02:00:00:00:00:01", "00000001", false)
    private val settings = VirtualSettings()
    private val card = VirtualCard(studio, simulation)
    private val files = VirtualFiles()

    override suspend fun discover(timeoutMillis: Long): List<DiscoveredRobot> {
        delay(minOf(450, timeoutMillis))
        return listOf(device)
    }

    override suspend fun waitForRouterPairing(appId: String): RouterPairing = unavailable()
    override suspend fun acknowledgeRouterPairing(pairing: RouterPairing, appId: String) = unavailable()

    override fun open(target: RobotTarget, onFrame: (DussFrame) -> Unit, onLog: (String) -> Unit,
        onLost: (RobotSession, String) -> Unit): RobotSession {
        if (target.ip != device.ip) throw RobotRequestException(RequestProblem.DISCONNECTED)
        return VirtualSession(settings, files, card, studio, VirtualReports(onFrame), onLost, simulation)
    }
}

private class VirtualSession(
    private val settings: VirtualSettings,
    override val files: VirtualFiles,
    override val album: VirtualCard,
    private val studio: VirtualStudio,
    private val reports: VirtualReports,
    private val onLost: (RobotSession, String) -> Unit,
    private val simulation: Simulation,
) : VirtualPeripherals() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = RobotLock()
    private val streaming = MutableStateFlow<VideoResolution?>(null)
    private val online = MutableStateFlow(false)
    private val pose get() = simulation.state.value.motion.view
    private val conditions get() = simulation.state.value.conditions
    private var active = false
    override val connected get() = online.value
    override val cameraYaw get() = pose.pan
    @Volatile override var onVideo: ((ByteArray) -> Unit)? = null
    @Volatile override var onVideoDiscontinuity: (() -> Unit)? = null
    @Volatile override var onAudio: ((ByteArray) -> Unit)? = null
    override val camera = VirtualCamera(album, scope, simulation)
    override val lab = VirtualLab(scope, reports)
    override val wifi = settings.wifi
    override val audio = settings.audio
    override val motion = settings.motion
    override val display = settings.display
    override val power = settings.power
    override val information = settings.information
    override fun setSpeakerVolume(volume: Int) = audio.updateVolume(volume)
    private val modules = listOf(RobotComponent.CAMERA, RobotComponent.CHASSIS, RobotComponent.BATTERY,
        RobotComponent.GIMBAL, RobotComponent.IMAGE_TRANSMISSION).map { WorkingRobotDevice(it.deviceId, emptyList()) }
    override val product = RobotProduct(capabilities = RobotCapabilities(modules))
    override val health = MutableStateFlow(RobotHealth(modules, modules.map { it.deviceId }.toSet(),
        BatteryTelemetry(11800, 265, -400, conditions.battery)))

    override suspend fun connect() {
        delay(300)
        lock.withLock {
            check(scope.isActive && !connected)
            simulation.attach(this)
            online.value = true
        }
        scope.launch {
            var ticks = 0
            while (isActive && connected) {
                if (simulation.pulse(this@VirtualSession, settings.profile)) {
                    if (online.compareAndSet(true, false)) {
                        simulation.detach(this@VirtualSession)
                        onLost(this@VirtualSession, tr(Res.string.virtual_lost))
                    }
                    break
                }
                if (ticks++ % 10 == 0) {
                    val battery = conditions.battery
                    if (health.value.battery?.percent != battery) {
                        health.value = health.value.copy(battery = BatteryTelemetry(11800, 265, -400, battery))
                    }
                    reports.telemetry(pose, battery)
                }
                delay(10)
            }
        }
        scope.launch {
            val loss = simulation.state.map { it.conditions.videoLost }.distinctUntilChanged()
            val output = combine(streaming, loss) { resolution, blocked -> resolution.takeUnless { blocked } }
            output.distinctUntilChanged().collectLatest { resolution ->
                if (resolution != null) {
                    try {
                        studio.stream(resolution, { pose }) {
                            if (connected && !conditions.videoLost && streaming.value == resolution) onVideo?.invoke(it)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        onVideoDiscontinuity?.invoke()
                        streaming.compareAndSet(resolution, null)
                    }
                } else if (conditions.videoLost && streaming.value != null) onVideoDiscontinuity?.invoke()
            }
        }
    }

    override fun media(start: Boolean, audio: Boolean, resolution: VideoResolution) {
        streaming.value = resolution.takeIf { start && connected }
    }
    override suspend fun enterRemote() = lock.withLock { active = connected }
    override suspend fun exitRemote() = lock.withLock { active = false; simulation.command(this, null) }
    override fun drive(x: Double, y: Double, z: Double, pitch: Double, yaw: Double, cameraRelative: Boolean) {
        lock.withLock {
            check(connected && active)
            val command = try {
                StudioInput(x, y, z, pitch, yaw, cameraRelative)
            } catch (invalid: IllegalArgumentException) {
                simulation.command(this, null)
                throw invalid
            }
            simulation.command(this, command)
        }
    }
    override fun setLed(red: Int, green: Int, blue: Int, enabled: Boolean) {
        require(red in 0..255 && green in 0..255 && blue in 0..255)
        lock.withLock {
            check(connected)
            simulation.edit(simulation.beginDeviceEdit()) {
                it.copy(led = if (enabled) (red shl 16) or (green shl 8) or blue else null)
            }
        }
    }
    override fun halt() = simulation.command(this, null)
    override fun safetyStop() = halt()
    override fun close() {
        lock.withLock {
            online.value = false
            active = false
            simulation.detach(this)
            scope.cancel()
        }
        onVideo = null
        onVideoDiscontinuity = null
        onAudio = null
    }
}

/** Feed the same decoded-frame consumers as the App session, without building or sending network packets. */
internal class VirtualReports(private val emit: (DussFrame) -> Unit) {
    private var sequence = 0
    private val lock = RobotLock()
    fun send(set: Int, id: Int, data: ByteArray) {
        val serial = lock.withLock { sequence++ and 65535 }
        emit(DussFrame(0, Protocol.HOST_HDVT_UAV, Protocol.HOST_MOBILE, serial,
            Protocol.ATTR_NO_ACK, set, id, data, true))
    }
    private fun topic(id: Int, length: Int, fill: ByteArray.() -> Unit) {
        val data = ByteArray(length)
        data[1] = id.toByte()
        data.fill()
        send(Protocol.CMDSET_VIRTUAL_BUS, Protocol.CMD_VBUS_DATA_ANALYSIS, data)
    }
    fun telemetry(view: StudioView, battery: Int) {
        topic(1, 62) { this[10] = battery.toByte() }
        topic(13, 14) {
            val bits = view.heading.toFloat().toBits()
            repeat(4) { this[it + 2] = (bits ushr (8 * it)).toByte() }
        }
        topic(10, 11) {
            listOf(view.heading + view.pan, view.tilt, view.pan, view.tilt).forEachIndexed { i, angle ->
                val value = (angle * 10).toInt()
                this[2 + i * 2] = value.toByte()
                this[3 + i * 2] = (value shr 8).toByte()
            }
        }
        send(Protocol.CMDSET_WIFI, Protocol.CMD_WIFI_AP_PUSH_RSSI, byteArrayOf(94))
    }
}
