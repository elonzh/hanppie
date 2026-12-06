package cn.elonzh.hanppie.ui.app

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.robot.session.RobotNetwork
import cn.elonzh.hanppie.robot.session.PlatformRobotRuntime
import cn.elonzh.hanppie.ui.chat.createAgentHttpClient
import cn.elonzh.hanppie.ui.design.WorkbenchDialog
import cn.elonzh.hanppie.ui.design.WorkbenchTheme
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.i18n.uiText
import cn.elonzh.hanppie.ui.robot.audio.AndroidLabAudioImporter
import cn.elonzh.hanppie.ui.robot.audio.AndroidLabAudioPlayer
import cn.elonzh.hanppie.ui.robot.remote.AndroidSpeakerInput
import java.net.DatagramSocket
import java.util.concurrent.ConcurrentHashMap
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Text

private class AndroidNetworkResources(app: Application) : AutoCloseable {
    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private val wifi = app.getSystemService(WifiManager::class.java)
    private val multicast = wifi.createMulticastLock("hanppie-discovery").apply { setReferenceCounted(false) }
    private val wifiNetworks = ConcurrentHashMap.newKeySet<Network>()
    private val wifiCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { wifiNetworks.add(network) }
        override fun onLost(network: Network) { wifiNetworks.remove(network) }
    }
    private val callbackRegistered = runCatching {
        connectivity.registerNetworkCallback(
            NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(),
            wifiCallback,
        )
    }.isSuccess

    private fun isWifi(network: Network): Boolean =
        connectivity.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true

    private fun wifiNetwork(): Network =
        wifiNetworks.firstOrNull(::isWifi)
            ?: connectivity.activeNetwork?.takeIf(::isWifi)
            ?: error(tr(Res.string.connect_to_the_robot_s_wi_fi_first))

    fun network(): RobotNetwork {
        val network = wifiNetwork()
        return object : RobotNetwork {
            override fun datagram(): DatagramSocket {
                val socket = DatagramSocket(null)
                try {
                    network.bindSocket(socket)
                    return socket
                } catch (error: Exception) {
                    runCatching { socket.close() }
                    throw error
                }
            }
            override val socketFactory get() = network.socketFactory
        }
    }

    @Synchronized fun prepare() {
        wifiNetwork()
        if (!multicast.isHeld) multicast.acquire()
    }

    @Synchronized fun releaseMulticast() {
        if (multicast.isHeld) multicast.release()
    }

    override fun close() {
        if (callbackRegistered) runCatching { connectivity.unregisterNetworkCallback(wifiCallback) }
        wifiNetworks.clear()
        releaseMulticast()
    }
}

private fun createAndroidWorkbenchViewModel(
    app: Application,
    systemLanguage: String,
    autoConnectOnStart: Boolean,
): WorkbenchViewModel {
    val storage = WorkbenchStorage.create()
    val network = AndroidNetworkResources(app)
    val audioPlayer = AndroidLabAudioPlayer()
    return try {
        val model = ConsoleModel(
            speakerInput = AndroidSpeakerInput(app),
            audioImporter = AndroidLabAudioImporter(),
            audioPlayer = audioPlayer,
            robotRuntime = PlatformRobotRuntime(network::network, { cn.elonzh.hanppie.ui.platform.AndroidMobileSensors(app) }),
            settingsStore = storage.settings,
            scriptRepository = storage.scripts,
            sessionHistory = storage.sessions,
            skills = storage.skills::await,
            createAgentHttpClient = ::createAgentHttpClient,
            prepareNetwork = network::prepare,
            autoConnectOnStart = autoConnectOnStart,
        )
        WorkbenchViewModel(
            model = model,
            storage = storage,
            systemLanguage = systemLanguage,
            pausePlatformResources = {
                audioPlayer.stop()
                network.releaseMulticast()
            },
            releasePlatformResources = {
                audioPlayer.close()
                network.close()
            },
        )
    } catch (error: Exception) {
        audioPlayer.close()
        network.close()
        storage.close()
        throw error
    }
}

@Composable
fun AndroidWorkbench(autoConnectOnStart: Boolean = true) {
    val context = LocalContext.current
    val systemLanguage = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].toLanguageTag()
    val holder: WorkbenchViewModel = viewModel(factory = viewModelFactory {
        initializer {
            createAndroidWorkbenchViewModel(
                context.applicationContext as Application,
                systemLanguage,
                autoConnectOnStart,
            )
        }
    })
    LaunchedEffect(systemLanguage) { holder.updateSystemLanguage(systemLanguage) }
    val owner = LocalLifecycleOwner.current
    var talkRequested by remember { mutableStateOf(false) }
    val talkPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && talkRequested && holder.model.isForeground) holder.model.beginPushToTalk()
        else if (!granted) talkRequested = false
    }
    fun startTalk() {
        talkRequested = true
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            holder.model.beginPushToTalk()
        else talkPermission.launch(Manifest.permission.RECORD_AUDIO)
    }
    fun stopTalk() {
        talkRequested = false
        holder.model.endPushToTalk()
    }
    var confirmExit by remember { mutableStateOf(false) }
    val state by holder.model.state.collectAsState()
    BackHandler(enabled = holder.document.value.dirty || state.connected || state.busy) { confirmExit = true }
    val windowInfo = LocalWindowInfo.current
    var resumed by remember(owner) { mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    LaunchedEffect(holder, resumed, windowInfo.isWindowFocused) {
        holder.setWindowActive(resumed && windowInfo.isWindowFocused)
    }
    DisposableEffect(owner, holder) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    resumed = false
                    holder.setWindowActive(false)
                }
                Lifecycle.Event.ON_RESUME -> {
                    resumed = true
                    holder.setWindowActive(windowInfo.isWindowFocused)
                }
                Lifecycle.Event.ON_STOP -> if (context.activity()?.isChangingConfigurations != true) {
                    holder.enterBackground()
                }
                Lifecycle.Event.ON_START -> holder.enterForeground()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    WorkbenchTheme(holder.appearance) {
        WorkbenchDialog(show = confirmExit, onDismissRequest = { confirmExit = false }, title = tr(Res.string.quit_hanppie_2),
            summary = tr(Res.string.unsaved_changes_will_be_lost_disconnecting_does_not_guarantee)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ confirmExit = false }, Modifier.weight(1f).heightIn(min = 48.dp)) { Text(tr(Res.string.back)) }
                Button({ (context as? Activity)?.finish() }, Modifier.weight(1f).heightIn(min = 48.dp), colors = ButtonDefaults.buttonColorsPrimary()) { Text(tr(Res.string.quit_anyway)) }
            }
        }
        val gyroscope = remember(context) { { cn.elonzh.hanppie.ui.platform.AndroidAimGyroscope(context) } }
        CompositionLocalProvider(
            cn.elonzh.hanppie.ui.robot.remote.input.LocalAimGyroscope provides gyroscope,
            cn.elonzh.hanppie.ui.robot.device.LocalHomeAmbientMotion provides autoConnectOnStart,
        ) {
            Console(holder.model, holder.document, onImport = holder::importScript, onImportAudio = holder::importScriptAudio, onImportRobotFirmware = holder::importRobotFirmware,
                onPushToTalkStart = ::startTalk, onPushToTalkStop = ::stopTalk,
                onExport = holder::exportScript, hostError = holder.hostError, onHostError = holder::updateHostError,
                onRobotFileUpload = holder::uploadRobotFile,
                onRobotFileDownload = holder::downloadRobotFile,
                onRobotFileOpen = holder::openRobotFile,
                onRobotMediaOpen = holder::openRobotMedia,
                onRobotMediaExport = holder::exportRobotMedia,
                onOpenWifiSettings = {
                    try { context.startActivity(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)) }
                    catch (_: Exception) { holder.updateHostError(uiText(Res.string.could_not_open_wifi_settings)) }
                })
        }
    }
}
internal fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}
