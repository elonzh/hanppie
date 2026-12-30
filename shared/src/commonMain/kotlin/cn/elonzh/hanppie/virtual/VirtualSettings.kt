package cn.elonzh.hanppie.virtual

import cn.elonzh.hanppie.robot.display.*
import cn.elonzh.hanppie.robot.media.*
import cn.elonzh.hanppie.robot.network.*
import cn.elonzh.hanppie.robot.product.*
import cn.elonzh.hanppie.robot.remote.*
import cn.elonzh.hanppie.robot.telemetry.RobotSystemStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Device preferences survive a reconnect, but never leave the simulation. */
internal class VirtualSettings {
    val audio = VirtualAudio()
    val information = object : RobotInformationService {
        override val systemStatus = MutableStateFlow(RobotSystemStatus(0, 0, false))
        override suspend fun readFirmware(target: RobotVersionTarget) = "Virtual 1.0"
        override suspend fun readActivated() = true
    }
    val power = object : RobotPowerService {
        private val policy = MutableStateFlow(LowPowerPolicy(true, 300))
        override suspend fun readPolicy() = policy.value
        override suspend fun setPolicy(policy: LowPowerPolicy, onDispatch: () -> Unit) {
            onDispatch()
            this.policy.value = policy
        }
        override suspend fun perform(action: RobotPowerAction, onDispatch: () -> Unit) = unavailable()
    }
    val display = object : RobotDisplayService {
        private val sight = MutableStateFlow(SightCalibration())
        private val lights = MutableStateFlow(HeadlightBrightness(75, 75))
        override suspend fun readSight() = sight.value
        override suspend fun setSight(value: SightCalibration, onDispatch: () -> Unit): SightCalibration {
            onDispatch()
            sight.value = value
            return value
        }
        override suspend fun readHeadlights() = lights.value
        override suspend fun setHeadlights(percent: Int, onDispatch: () -> Unit): HeadlightBrightness {
            require(percent in 0..100)
            onDispatch()
            return HeadlightBrightness(percent, percent).also { lights.value = it }
        }
    }
    private data class MotionSettings(val configuration: RobotMotionConfiguration) {
        val profile = MotionProfile.from(configuration)
    }
    private val config = MutableStateFlow(MotionSettings(RobotMotionConfiguration(2, ChassisParameter.entries.associateWith {
        ChassisParameterReading(ChassisParameterRange(0.1f, 3f, 1f, 9, 0), 1f)
    })))
    val profile get() = config.value.profile
    val motion = object : RobotMotionService {
        override suspend fun read() = config.value.configuration
        override suspend fun setSpeedLevel(level: Int, onDispatch: () -> Unit): RobotMotionConfiguration {
            require(level in 1..4)
            onDispatch()
            config.update { MotionSettings(it.configuration.copy(speedLevelRaw = level)) }
            return read()
        }
        override suspend fun setParameter(parameter: ChassisParameter, value: Float, onDispatch: () -> Unit): ChassisParameterReading {
            val reading = read().parameters.getValue(parameter)
            require(read().speedLevelRaw == 4 && reading.range.accepts(value))
            onDispatch()
            val updated = reading.copy(value = value)
            config.update {
                MotionSettings(it.configuration.copy(parameters = it.configuration.parameters + (parameter to updated)))
            }
            return updated
        }
    }
    val wifi = object : RobotWifiService {
        private val radio = MutableStateFlow(WifiRadioSettings(0, 0, 36, listOf(1, 6, 11, 36, 40, 44, 48)))
        override val signals = MutableStateFlow(WifiSignals())
        override suspend fun readRadio() = radio.value
        override suspend fun setChannelMode(mode: WifiChannelMode, onDispatch: () -> Unit) {
            onDispatch()
            radio.update { it.copy(selectionCode = mode.code) }
        }
        override suspend fun setChannel(channel: Int, onDispatch: () -> Unit) {
            require(channel in radio.value.availableChannels)
            onDispatch()
            radio.update { it.copy(currentChannel = channel) }
        }
        override suspend fun setSignalReports(enabled: Boolean) {
            signals.value = if (enabled) WifiSignals(radio.value.availableChannels.map {
                WifiChannelSignal(it, 24 + it % 7 * 9)
            }, 0) else WifiSignals()
        }
        override suspend fun read() = RobotWifiProfile(0, "Hanppie-Studio", null)
        override suspend fun configure(credentials: RobotApCredentials, onConfirmed: (WifiConfirmedField) -> Unit) = unavailable()
        override suspend fun reboot() = unavailable()
    }
}

internal class VirtualAudio : RobotAudioService {
    override val playback = MutableStateFlow<RobotSpeakerPlayback?>(null)
    private val settings = MutableStateFlow(RobotAudioSettings(50, 1))
    fun updateVolume(volume: Int) = settings.update { it.copy(volume = volume) }
    override suspend fun readSoundEnabled() = settings.value.volume > 0
    override suspend fun setAntiFeedback(enabled: Boolean) = unavailable()
    override suspend fun read() = settings.value
    override suspend fun applyVolume(volume: Int): RobotAudioSettings {
        updateVolume(volume)
        return read()
    }
    override suspend fun setLanguage(language: SpeakerLanguage): RobotAudioSettings {
        settings.update { it.copy(languageCode = language.wireValue) }
        return read()
    }
}
