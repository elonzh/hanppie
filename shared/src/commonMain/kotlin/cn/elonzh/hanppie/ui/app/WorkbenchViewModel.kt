package cn.elonzh.hanppie.ui.app

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cn.elonzh.hanppie.resources.Res
import cn.elonzh.hanppie.resources.firmware_target_changed
import cn.elonzh.hanppie.resources.no_application_can_open_this_file
import cn.elonzh.hanppie.resources.host_file_failed_value
import cn.elonzh.hanppie.resources.host_preferences_load_failed_value
import cn.elonzh.hanppie.resources.host_preferences_save_failed_value
import cn.elonzh.hanppie.resources.robot_is_not_connected
import cn.elonzh.hanppie.robot.files.RobotFileEntry
import cn.elonzh.hanppie.ui.i18n.Localization
import cn.elonzh.hanppie.ui.i18n.UiText
import cn.elonzh.hanppie.ui.i18n.uiText
import cn.elonzh.hanppie.ui.robot.files.RobotFileUploadResult
import cn.elonzh.hanppie.ui.scripts.EditorDocument
import cn.elonzh.hanppie.ui.scripts.suggestedScriptFileName
import cn.elonzh.hanppie.ui.settings.AppearanceController
import cn.elonzh.hanppie.ui.settings.AppearanceSettings
import io.github.oshai.kotlinlogging.KotlinLogging
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.cacheDir
import io.github.vinceglb.filekit.copyTo
import cn.elonzh.hanppie.ui.robot.album.LocalRobotMedia
import io.github.vinceglb.filekit.createDirectories
import io.github.vinceglb.filekit.delete
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.openFilePicker
import io.github.vinceglb.filekit.dialogs.openFileSaver
import io.github.vinceglb.filekit.dialogs.openFileWithDefaultApplication
import io.github.vinceglb.filekit.name
import io.github.vinceglb.filekit.readString
import io.github.vinceglb.filekit.sink
import io.github.vinceglb.filekit.source
import io.github.vinceglb.filekit.size
import io.github.vinceglb.filekit.writeString
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.buffered

private val workbenchLogger = KotlinLogging.logger {}
private class HostFileFailure(val feedback: UiText, cause: Exception) : IllegalStateException(cause)

/** Container formats the platform importers can decode; the DSP itself always stores Opus. */
private val AUDIO_EXTENSIONS = FileKitType.File("wav", "mp3", "ogg", "opus", "m4a", "aac", "flac", "wma")

@OptIn(ExperimentalAtomicApi::class, ExperimentalUuidApi::class)
internal class WorkbenchViewModel(
    val model: ConsoleController,
    private val storage: WorkbenchStorage,
    systemLanguage: String,
    private val pausePlatformResources: () -> Unit = {},
    private val releasePlatformResources: () -> Unit = {},
) : ViewModel() {
    var restoredWindowPosition by mutableStateOf<cn.elonzh.hanppie.ui.settings.SavedWindowPosition?>(null)
        private set
    var uiPreferencesLoaded by mutableStateOf(false)
        private set

    suspend fun saveWindowPosition(position: cn.elonzh.hanppie.ui.settings.SavedWindowPosition) {
        persistUi("window position") { storage.settings.saveWindowPosition(position) }
    }

    val document: MutableState<EditorDocument> = mutableStateOf(EditorDocument())
    var hostError by mutableStateOf<UiText?>(null)
        private set
    private var preferenceFailure: String? = null
    val appearance = AppearanceController { encoded ->
        viewModelScope.launch {
            persistUi("appearance") { storage.settings.saveAppearance(AppearanceSettings.decode(encoded)) }
        }
    }

    private data class PendingRobotUpload(
        val verifiedMac: String,
        val directory: String,
        val name: String,
        val stagedFile: PlatformFile,
    )

    private val closed = AtomicBoolean(false)
    private var thawReconnectJob: Job? = null
    private var fileAction: Job? = null
    private val fileActionBusy = kotlinx.coroutines.flow.MutableStateFlow(false)
    private var pendingUpload: PendingRobotUpload? = null
    private var foreground = true
    private var backgroundReconnectEligible = false
    private var systemLanguage = systemLanguage
    private val persistLanguage: (String) -> Unit = { language ->
        viewModelScope.launch { persistUi("language") { storage.settings.saveLanguage(language) } }
    }

    init {
        Localization.initialize(systemLanguage, null, persistLanguage)
        viewModelScope.launch {
            combine(
                model.state.map { it.connected }.distinctUntilChanged(),
                model.robotFiles.state.map { it.busy }.distinctUntilChanged(),
                fileActionBusy,
            ) { connected, filesBusy, hostBusy -> connected && !filesBusy && !hostBusy }
                .distinctUntilChanged()
                .filter { it }
                .collect {
                    val pending = pendingUpload ?: return@collect
                    if (model.currentVerifiedRobotMac != pending.verifiedMac) {
                        pendingUpload = null
                        withContext(Dispatchers.IO) { runCatching { pending.stagedFile.delete(mustExist = false) } }
                        return@collect
                    }
                    pendingUpload = null
                    launchFileAction("resume staged robot upload") {
                        try {
                            val outcome = model.robotFiles.uploadSuspending(
                                directory = pending.directory,
                                name = pending.name,
                                expectedVerifiedMac = pending.verifiedMac,
                                onFinished = {
                                    withContext(NonCancellable + Dispatchers.IO) {
                                        runCatching { pending.stagedFile.delete(mustExist = false) }
                                    }
                                },
                            ) { pending.stagedFile.source().buffered() }
                            if (outcome == RobotFileUploadResult.BUSY) {
                                // Keep the staged file if another file operation beat us to the controller (R3-ARCH P2-3).
                                if (pendingUpload == null) pendingUpload = pending
                                else withContext(NonCancellable + Dispatchers.IO) {
                                    runCatching { pending.stagedFile.delete(mustExist = false) }
                                }
                            }
                        } catch (error: Throwable) {
                            withContext(NonCancellable + Dispatchers.IO) {
                                runCatching { pending.stagedFile.delete(mustExist = false) }
                            }
                            throw error
                        }
                    }
                }
        }
        viewModelScope.launch {
            try {
                val preferences = storage.settings.loadUi()
                Localization.initialize(this@WorkbenchViewModel.systemLanguage, preferences.language, persistLanguage)
                appearance.load(preferences.appearance)
                restoredWindowPosition = preferences.windowPosition
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                workbenchLogger.error(error) { "Could not load UI preferences" }
                hostError = uiText(Res.string.host_preferences_load_failed_value, error.message ?: error::class.simpleName.orEmpty())
            } finally {
                uiPreferencesLoaded = true
            }
        }
    }

    fun updateSystemLanguage(language: String) {
        if (language == systemLanguage) return
        systemLanguage = language
        Localization.initialize(language, Localization.choice, persistLanguage)
    }

    fun updateHostError(message: UiText?) {
        preferenceFailure = null
        hostError = message
    }

    fun importScript() = documentOperation("import script") {
        val file = FileKit.openFilePicker(FileKitType.File("py")) ?: return@documentOperation
        document.value = EditorDocument(source = file.readString(), path = file.name)
    }

    /** Reads one host audio file with bounded size checks and hands it to the script's custom audio library. */
    fun importScriptAudio() = launchFileAction("import audio") {
        val file = FileKit.openFilePicker(AUDIO_EXTENSIONS) ?: return@launchFileAction
        val knownSize = runCatching { withContext(Dispatchers.IO) { file.size() } }.getOrNull()
        try { model.scriptAudio.import(file.name, knownSize = knownSize) { file.source().buffered() } }
        catch (error: CancellationException) { throw error }
        catch (_: Exception) { /* The library presents its own localized operation feedback. */ }
    }

    fun exportScript() = documentOperation("export script") {
        val file = FileKit.openFileSaver(
            suggestedName = suggestedScriptFileName(document.value.displayName),
            defaultExtension = "py",
            allowedExtensions = setOf("py"),
        ) ?: return@documentOperation
        file.writeString(document.value.source)
    }

    fun importRobotFirmware() = launchFileAction("select firmware package") {
        // Firmware package selection inspects the archive locally; actual installation is
        // independently guarded by RobotFirmwareController's connection & manifest checks (R2-ARCH-8).
        val file = FileKit.openFilePicker(FileKitType.File("tar")) ?: return@launchFileAction
        model.robotFirmware.selectPackage(file.name, { file.size() }) { file.source().buffered() }
    }

    fun uploadRobotFile(directory: String) = launchFileAction("select robot upload") {
        uploadRobotFileWithPicker(directory) { FileKit.openFilePicker(FileKitType.File()) }
    }

    internal suspend fun uploadRobotFileWithPicker(
        directory: String,
        pickFile: suspend () -> PlatformFile?,
    ) {
        val originRevision = model.currentConnectionRevision
        val originVerifiedMac = model.currentVerifiedRobotMac
        val file = pickFile() ?: return
        // Stage a managed temporary copy immediately while the picker's read permission is active
        // so an Android ON_STOP background transition during picking cannot lose the file (R2-ARCH-8).
        val stageDir = PlatformFile(FileKit.cacheDir, "robot-uploads").apply { createDirectories() }
        val staged = PlatformFile(stageDir, "${Uuid.random()}-${file.name.replace('/', '_')}")
        var handedOff = false
        try {
            withContext(Dispatchers.IO) { file.copyTo(staged) }
            val sameSession = model.state.value.connected && model.currentConnectionRevision == originRevision
            val sameVerifiedRobot = model.state.value.connected &&
                originVerifiedMac != null && model.currentVerifiedRobotMac == originVerifiedMac
            if (sameSession || sameVerifiedRobot) {
                handedOff = true
                val outcome = model.robotFiles.uploadSuspending(
                    directory = directory,
                    name = file.name,
                    expectedConnectionRevision = originRevision,
                    expectedVerifiedMac = originVerifiedMac,
                    onFinished = {
                        withContext(NonCancellable + Dispatchers.IO) {
                            runCatching { staged.delete(mustExist = false) }
                        }
                    },
                ) { staged.source().buffered() }
                if (outcome == RobotFileUploadResult.BUSY) {
                    if (originVerifiedMac != null) {
                        val previous = pendingUpload
                        pendingUpload = PendingRobotUpload(originVerifiedMac, directory, file.name, staged)
                        if (previous != null) {
                            withContext(NonCancellable + Dispatchers.IO) {
                                runCatching { previous.stagedFile.delete(mustExist = false) }
                            }
                        }
                    } else {
                        handedOff = false
                    }
                }
            } else if (originVerifiedMac != null && !model.state.value.connected) {
                // Robot paused while picker was open: preserve staged file ONLY when bound to a
                // freshly observed hardware MAC so same-IP replacement robots never receive it (R4-ARCH P1).
                val previous = pendingUpload
                pendingUpload = PendingRobotUpload(originVerifiedMac, directory, file.name, staged)
                handedOff = true
                if (previous != null) {
                    withContext(NonCancellable + Dispatchers.IO) {
                        runCatching { previous.stagedFile.delete(mustExist = false) }
                    }
                }
            } else {
                throw HostFileFailure(uiText(Res.string.robot_is_not_connected), IllegalStateException("target robot changed during file pick"))
            }
        } finally {
            if (!handedOff) {
                withContext(NonCancellable + Dispatchers.IO) {
                    runCatching { staged.delete(mustExist = false) }
                }
            }
        }
    }

    fun downloadRobotFile(entry: RobotFileEntry) = launchFileAction("select robot download") {
        downloadRobotFileWithSaver(entry) { suggestedName, extension ->
            FileKit.openFileSaver(suggestedName = suggestedName, defaultExtension = extension)
        }
    }

    internal suspend fun downloadRobotFileWithSaver(
        entry: RobotFileEntry,
        openSaver: suspend (suggestedName: String, extension: String?) -> PlatformFile?,
    ) {
        // Download to app cache while the robot session is still active so opening a full-screen
        // system saver on mobile (which can trigger ON_STOP) cannot interrupt the robot transfer,
        // and clean up the temporary cache unconditionally across all failure/cancel paths (R2-ARCH-11).
        val directory = PlatformFile(FileKit.cacheDir, "robot-files").apply { createDirectories() }
        val extension = entry.name.substringAfterLast('.', "").takeIf {
            it.isNotBlank() && it.length <= 12 && it.all(Char::isLetterOrDigit)
        }
        val temporary = PlatformFile(directory, "${Uuid.random()}${extension?.let { ".$it" }.orEmpty()}")
        try {
            val transferred = model.robotFiles.downloadToCache(entry) { temporary.sink().buffered() }
            if (!transferred) return
            val destination = openSaver(entry.name, extension)
            if (destination == null) {
                model.robotFiles.cancelPendingDownload()
                return
            }
            withContext(Dispatchers.IO) { temporary.copyTo(destination) }
            model.robotFiles.completeDownloaded(entry)
        } catch (error: CancellationException) {
            model.robotFiles.cancelPendingDownload()
            throw error
        } catch (error: Exception) {
            val feedback = (error as? HostFileFailure)?.feedback
                ?: uiText(Res.string.host_file_failed_value, error.message ?: error::class.simpleName.orEmpty())
            model.robotFiles.failPendingDownload(feedback)
            throw error
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                runCatching { temporary.delete(mustExist = false) }
            }
        }
    }

    fun openRobotFile(entry: RobotFileEntry) = launchFileAction("open robot file") {
        val directory = PlatformFile(FileKit.cacheDir, "robot-files").apply { createDirectories() }
        val extension = entry.name.substringAfterLast('.', "").takeIf {
            it.isNotBlank() && it.length <= 12 && it.all(Char::isLetterOrDigit)
        }
        val temporary = PlatformFile(directory, "${Uuid.random()}${extension?.let { ".$it" }.orEmpty()}")
        val transferred = try {
            model.robotFiles.downloadToCache(entry) { temporary.sink().buffered() }
        } catch (error: CancellationException) {
            withContext(NonCancellable + Dispatchers.IO) { runCatching { temporary.delete(mustExist = false) } }
            throw error
        }
        if (!transferred) {
            withContext(NonCancellable + Dispatchers.IO) { runCatching { temporary.delete(mustExist = false) } }
            return@launchFileAction
        }
        try {
            FileKit.openFileWithDefaultApplication(temporary)
            model.robotFiles.cancelPendingDownload()
            clearFileError()
        } catch (error: CancellationException) {
            model.robotFiles.cancelPendingDownload()
            throw error
        } catch (error: Exception) {
            model.robotFiles.cancelPendingDownload()
            workbenchLogger.warn(error) { "No application could open ${entry.name}" }
            updateHostError(uiText(Res.string.no_application_can_open_this_file))
        }
    }

    fun openRobotMedia(file: LocalRobotMedia) = launchFileAction("open downloaded robot media") {
        try { FileKit.openFileWithDefaultApplication(file.file) }
        catch (error: CancellationException) { throw error }
        catch (error: Exception) { throw HostFileFailure(uiText(Res.string.no_application_can_open_this_file), error) }
    }

    fun exportRobotMedia(file: LocalRobotMedia) = launchFileAction("export downloaded robot media") {
        val suggestedName = if (!file.captured && file.file.name.startsWith("sd-")) {
            "SD_${file.sourceIndex}"
        } else {
            file.file.name.substringBeforeLast('.')
        }
        val destination = FileKit.openFileSaver(suggestedName = suggestedName, defaultExtension = file.content.extension)
            ?: return@launchFileAction
        file.file.copyTo(destination)
    }

    fun setWindowActive(active: Boolean) {
        model.setWindowActive(active)
    }

    fun enterBackground() {
        foreground = false
        thawReconnectJob?.cancel()
        thawReconnectJob = null
        if (model.state.value.connected || model.state.value.connecting) {
            backgroundReconnectEligible = true
        }
        model.setWindowActive(false)
        model.setForeground(false)
        pausePlatformResources()
    }

    fun enterForeground() {
        foreground = true
        model.setForeground(true)
        if (!backgroundReconnectEligible) return
        backgroundReconnectEligible = false
        if (tryRecoverBackgroundDrop()) return
        // If the OS suspended the process while backgrounded, AppSession.receiveLoop() may
        // report its 5s link timeout milliseconds after ON_START thaws execution.
        thawReconnectJob?.cancel()
        thawReconnectJob = viewModelScope.launch {
            withTimeoutOrNull(1_500) {
                model.state.first { !it.connected && !it.connecting }
            } ?: return@launch
            if (foreground) tryRecoverBackgroundDrop()
        }
    }

    private fun tryRecoverBackgroundDrop(): Boolean {
        val snapshot = model.state.value
        if (snapshot.connected || snapshot.connecting || snapshot.busy) return false
        if (snapshot.error == null) return false
        if (model.chat.state.value.running) return false
        if (hasManagedRecoveryFlow()) return false
        model.discover()
        return true
    }

    private fun hasManagedRecoveryFlow(): Boolean =
        model.robotWifi.state.value.recovery != null ||
            model.robotSdr.state.value.recovery != null ||
            model.robotFirmware.state.value.recovery != null

    fun shutdown(onComplete: () -> Unit = {}) {
        if (!closed.compareAndSet(expectedValue = false, newValue = true)) return
        thawReconnectJob?.cancel()
        thawReconnectJob = null
        viewModelScope.cancel()
        val staged = pendingUpload
        pendingUpload = null
        // Release robot sockets and platform resources immediately without waiting on chat I/O (R2-AGENT-9).
        val completed = AtomicBoolean(false)
        val finishOnce = { if (completed.compareAndSet(expectedValue = false, newValue = true)) onComplete() }
        val shutdownGuard = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        if (staged != null) {
            shutdownGuard.launch(Dispatchers.IO) { runCatching { staged.stagedFile.delete(mustExist = false) } }
        }
        val timeoutJob = shutdownGuard.launch {
            delay(3_000)
            finishOnce()
            shutdownGuard.cancel()
        }
        model.chat.closeWhenSettled {
            storage.close()
            timeoutJob.cancel()
            finishOnce()
            shutdownGuard.cancel()
        }
        model.close()
        releasePlatformResources()
    }

    override fun onCleared() {
        shutdown()
    }

    private fun documentOperation(name: String, action: suspend () -> Unit) {
        if (document.value.busy || fileAction?.isActive == true) return
        document.value = document.value.copy(busy = true)
        fileActionBusy.value = true
        fileAction = viewModelScope.launch {
            try {
                action()
                clearFileError()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                workbenchLogger.error(error) { "Could not $name" }
                updateHostError((error as? HostFileFailure)?.feedback ?: uiText(Res.string.host_file_failed_value, error.message ?: error::class.simpleName.orEmpty()))
            } finally {
                document.value = document.value.copy(busy = false)
                fileActionBusy.value = false
            }
        }
    }

    private fun launchFileAction(name: String, action: suspend () -> Unit) {
        if (fileAction?.isActive == true) return
        fileActionBusy.value = true
        fileAction = viewModelScope.launch {
            try {
                action()
                clearFileError()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                workbenchLogger.error(error) { "Could not $name" }
                updateHostError((error as? HostFileFailure)?.feedback ?: uiText(Res.string.host_file_failed_value, error.message ?: error::class.simpleName.orEmpty()))
            } finally {
                fileActionBusy.value = false
            }
        }
    }

    private suspend fun persistUi(name: String, action: suspend () -> Unit) {
        try {
            action()
            if (preferenceFailure == name && hostError?.resource == Res.string.host_preferences_save_failed_value) updateHostError(null)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            workbenchLogger.error(error) { "Could not persist $name preference" }
            preferenceFailure = name
            hostError = uiText(Res.string.host_preferences_save_failed_value, error.message ?: error::class.simpleName.orEmpty())
        }
    }

    private fun clearFileError() {
        if (hostError?.resource == Res.string.host_file_failed_value || hostError?.resource == Res.string.no_application_can_open_this_file)
            updateHostError(null)
    }
}
