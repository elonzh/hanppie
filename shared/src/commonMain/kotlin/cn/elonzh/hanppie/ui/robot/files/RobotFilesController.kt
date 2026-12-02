package cn.elonzh.hanppie.ui.robot.files

import cn.elonzh.hanppie.resources.Res
import cn.elonzh.hanppie.resources.creating_folder_value
import cn.elonzh.hanppie.resources.deleting_file_value
import cn.elonzh.hanppie.resources.downloading_file_value
import cn.elonzh.hanppie.resources.file_count_value
import cn.elonzh.hanppie.resources.file_deleted_value
import cn.elonzh.hanppie.resources.file_downloaded_value
import cn.elonzh.hanppie.resources.file_ready_to_open_value
import cn.elonzh.hanppie.resources.file_renamed_value
import cn.elonzh.hanppie.resources.file_uploaded_as_value
import cn.elonzh.hanppie.resources.file_uploaded_value
import cn.elonzh.hanppie.resources.folder_created_value
import cn.elonzh.hanppie.resources.only_regular_files_can_be_downloaded
import cn.elonzh.hanppie.resources.opening_file_value
import cn.elonzh.hanppie.resources.refreshing_robot_files
import cn.elonzh.hanppie.resources.renaming_file_value
import cn.elonzh.hanppie.resources.robot_file_operation_failed_value
import cn.elonzh.hanppie.resources.robot_file_service_unavailable
import cn.elonzh.hanppie.resources.robot_is_not_connected
import cn.elonzh.hanppie.resources.uploading_file_value
import cn.elonzh.hanppie.robot.files.RobotFileEntry
import cn.elonzh.hanppie.robot.files.RobotFilePath
import cn.elonzh.hanppie.robot.files.RobotFileService
import cn.elonzh.hanppie.ui.i18n.UiText
import cn.elonzh.hanppie.ui.i18n.uiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.io.Sink
import kotlinx.io.Source

internal enum class RobotFileUploadResult {
    SUCCEEDED,
    FAILED,
    BUSY,
    MISMATCH,
}

/** App validation keeps its resource identity; FTP and host details remain unchanged. */
private class RobotFileFailure(val feedback: UiText) : IllegalStateException(feedback.resolve())

internal class RobotFilesController(
    private val scope: CoroutineScope,
    private val blockedReason: () -> UiText? = { null },
    private val available: () -> Boolean,
) : AutoCloseable {
    val state = MutableStateFlow(RobotFilesState())

    private data class ServiceBinding(
        val service: RobotFileService,
        val connectionRevision: Long,
        val verifiedMac: String?,
    )

    private var binding: ServiceBinding? = null
    private val files: RobotFileService? get() = binding?.service
    private var job: Job? = null

    fun attach(
        files: RobotFileService,
        connectionRevision: Long = 0L,
        verifiedMac: String? = null,
    ) {
        clear()
        this.binding = ServiceBinding(files, connectionRevision, verifiedMac)
    }

    fun refresh(path: String = state.value.path) = work(uiText(Res.string.refreshing_robot_files)) { service ->
        val normalized = RobotFilePath.normalize(path)
        val entries = service.list(normalized)
        state.value.copy(
            path = normalized,
            entries = entries,
            selectedPath = null,
            message = uiText(Res.string.file_count_value, entries.size),
        )
    }

    fun select(entry: RobotFileEntry?) {
        if (!state.value.busy) state.update { it.copy(selectedPath = entry?.path) }
    }

    fun openDirectory(entry: RobotFileEntry) {
        if (entry.isDirectory) refresh(entry.path)
    }

    fun openParentDirectory() {
        val path = state.value.path
        if (path != "/") refresh(path.substringBeforeLast('/', "").ifEmpty { "/" })
    }

    fun upload(directory: String, name: String, source: () -> Source) =
        work(uiText(Res.string.uploading_file_value, name)) { service ->
            val uploaded = source().use { service.upload(directory, name, it) }
            val entries = service.list(directory)
            state.value.copy(
                path = directory,
                entries = entries,
                selectedPath = uploaded.path,
                message = if (uploaded.name == name) {
                    uiText(Res.string.file_uploaded_value, uploaded.name)
                } else {
                    uiText(Res.string.file_uploaded_as_value, uploaded.name)
                },
            )
        }

    /**
     * Atomically binds to the current [ServiceBinding] (service + connectionRevision + freshly verified MAC)
     * and awaits the upload to completion so callers managing a staged temporary file can neither upload to a
     * replacement robot nor clean up the file before transfer exits (R2-ARCH-8, R4-ARCH P1, R3-ARCH P2-3/P2-5).
     */
    suspend fun uploadSuspending(
        directory: String,
        name: String,
        expectedConnectionRevision: Long? = null,
        expectedVerifiedMac: String? = null,
        onFinished: suspend () -> Unit = {},
        source: () -> Source,
    ): RobotFileUploadResult {
        if (job?.isActive == true) {
            return RobotFileUploadResult.BUSY
        }
        blockedReason()?.let { message ->
            state.update { it.copy(error = message) }
            onFinished()
            return RobotFileUploadResult.FAILED
        }
        if (!available()) {
            state.update { it.copy(error = uiText(Res.string.robot_is_not_connected)) }
            onFinished()
            return RobotFileUploadResult.FAILED
        }
        val activeBinding = binding ?: run {
            state.update { it.copy(error = uiText(Res.string.robot_file_service_unavailable)) }
            onFinished()
            return RobotFileUploadResult.FAILED
        }
        val matchesTarget = (expectedConnectionRevision == null && expectedVerifiedMac == null) ||
            (expectedConnectionRevision != null && activeBinding.connectionRevision == expectedConnectionRevision) ||
            (expectedVerifiedMac != null && activeBinding.verifiedMac != null && activeBinding.verifiedMac == expectedVerifiedMac)
        if (!matchesTarget) {
            onFinished()
            return RobotFileUploadResult.MISMATCH
        }
        val service = activeBinding.service
        var result = RobotFileUploadResult.FAILED
        state.update { it.copy(busy = true, operation = uiText(Res.string.uploading_file_value, name), error = null, message = null) }
        val activeJob = scope.launch {
            try {
                if (binding !== activeBinding || !available()) {
                    if (binding === activeBinding) {
                        state.update { it.copy(busy = false, operation = null) }
                    }
                    result = RobotFileUploadResult.MISMATCH
                    return@launch
                }
                val uploaded = source().use { service.upload(directory, name, it) }
                val entries = service.list(directory)
                if (files === service && available()) {
                    state.value = state.value.copy(
                        path = directory,
                        entries = entries,
                        selectedPath = uploaded.path,
                        busy = false,
                        operation = null,
                        error = null,
                        message = if (uploaded.name == name) {
                            uiText(Res.string.file_uploaded_value, uploaded.name)
                        } else {
                            uiText(Res.string.file_uploaded_as_value, uploaded.name)
                        },
                    )
                    result = RobotFileUploadResult.SUCCEEDED
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (files === service) {
                    state.update {
                        it.copy(
                            busy = false,
                            operation = null,
                            error = (error as? RobotFileFailure)?.feedback ?: uiText(
                                Res.string.robot_file_operation_failed_value,
                                error.message ?: error::class.simpleName.orEmpty(),
                            ),
                        )
                    }
                }
            } finally {
                onFinished()
            }
        }
        job = activeJob
        try {
            activeJob.join()
        } catch (error: CancellationException) {
            withContext(NonCancellable) { activeJob.cancelAndJoin() }
            throw error
        }
        return result
    }

    fun download(entry: RobotFileEntry, destination: () -> Sink) =
        download(entry, destination) {}

    fun download(entry: RobotFileEntry, destination: () -> Sink, onDownloaded: suspend () -> Unit) =
        work(uiText(Res.string.downloading_file_value, entry.name)) { service ->
            if (!entry.isRegularFile) throw RobotFileFailure(uiText(Res.string.only_regular_files_can_be_downloaded))
            destination().use { service.download(entry.path, it) }
            onDownloaded()
            state.value.copy(
                selectedPath = entry.path,
                message = uiText(Res.string.file_downloaded_value, entry.name),
            )
        }

    /**
     * Transfers [entry] into a caller-owned temporary cache sink and awaits completion WITHOUT publishing
     * "downloaded" yet. Caller must subsequently call [completeDownloaded], [cancelPendingDownload], or
     * [failPendingDownload] after host save completes (R2-ARCH-11).
     */
    suspend fun downloadToCache(entry: RobotFileEntry, destination: () -> Sink): Boolean {
        blockedReason()?.let { message ->
            state.update { it.copy(error = message) }
            return false
        }
        if (!available()) {
            state.update { it.copy(error = uiText(Res.string.robot_is_not_connected)) }
            return false
        }
        val service = files ?: run {
            state.update { it.copy(error = uiText(Res.string.robot_file_service_unavailable)) }
            return false
        }
        if (job?.isActive == true) return false
        var transferred = false
        state.update { it.copy(busy = true, operation = uiText(Res.string.downloading_file_value, entry.name), error = null, message = null) }
        val activeJob = scope.launch {
            try {
                if (!entry.isRegularFile) throw RobotFileFailure(uiText(Res.string.only_regular_files_can_be_downloaded))
                destination().use { service.download(entry.path, it) }
                transferred = true
            } catch (error: CancellationException) {
                if (files === service) {
                    state.update { it.copy(busy = false, operation = null) }
                }
                throw error
            } catch (error: Exception) {
                if (files === service) {
                    state.update {
                        it.copy(
                            busy = false,
                            operation = null,
                            error = (error as? RobotFileFailure)?.feedback ?: uiText(
                                Res.string.robot_file_operation_failed_value,
                                error.message ?: error::class.simpleName.orEmpty(),
                            ),
                        )
                    }
                }
            }
        }
        job = activeJob
        try {
            activeJob.join()
        } catch (error: CancellationException) {
            withContext(NonCancellable) { activeJob.cancelAndJoin() }
            throw error
        }
        return transferred
    }

    fun completeDownloaded(entry: RobotFileEntry) {
        state.update {
            it.copy(
                busy = false,
                operation = null,
                error = null,
                selectedPath = entry.path,
                message = uiText(Res.string.file_downloaded_value, entry.name),
            )
        }
    }

    fun cancelPendingDownload() {
        state.update { it.copy(busy = false, operation = null) }
    }

    fun failPendingDownload(feedback: UiText) {
        state.update { it.copy(busy = false, operation = null, error = feedback, message = null) }
    }

    fun open(entry: RobotFileEntry, destination: () -> Sink, onDownloaded: () -> Unit) =
        work(uiText(Res.string.opening_file_value, entry.name)) { service ->
            if (!entry.isRegularFile) throw RobotFileFailure(uiText(Res.string.only_regular_files_can_be_downloaded))
            destination().use { service.download(entry.path, it) }
            onDownloaded()
            state.value.copy(
                selectedPath = entry.path,
                message = uiText(Res.string.file_ready_to_open_value, entry.name),
            )
        }

    fun createDirectory(name: String) = work(uiText(Res.string.creating_folder_value, name)) { service ->
        val current = state.value.path
        val created = service.createDirectory(current, name)
        state.value.copy(
            entries = service.list(current),
            selectedPath = created.path,
            message = uiText(Res.string.folder_created_value, created.name),
        )
    }

    fun rename(entry: RobotFileEntry, newName: String) =
        work(uiText(Res.string.renaming_file_value, entry.name)) { service ->
            val current = state.value.path
            val renamed = service.rename(entry.path, newName)
            state.value.copy(
                entries = service.list(current),
                selectedPath = renamed,
                message = uiText(Res.string.file_renamed_value, newName),
            )
        }

    fun delete(entry: RobotFileEntry) = work(uiText(Res.string.deleting_file_value, entry.name)) { service ->
        val current = state.value.path
        service.delete(entry)
        state.value.copy(
            entries = service.list(current),
            selectedPath = null,
            message = uiText(Res.string.file_deleted_value, entry.name),
        )
    }

    private fun work(operation: UiText, action: suspend (RobotFileService) -> RobotFilesState) {
        blockedReason()?.let { message ->
            state.update { it.copy(error = message) }
            return
        }
        if (!available()) {
            state.update { it.copy(error = uiText(Res.string.robot_is_not_connected)) }
            return
        }
        val service = files ?: run {
            state.update { it.copy(error = uiText(Res.string.robot_file_service_unavailable)) }
            return
        }
        if (job?.isActive == true) return
        state.update { it.copy(busy = true, operation = operation, error = null, message = null) }
        job = scope.launch {
            try {
                val next = action(service)
                if (files === service && available()) {
                    state.value = next.copy(busy = false, operation = null, error = null)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (files === service) {
                    state.update {
                        it.copy(
                            busy = false,
                            operation = null,
                            error = (error as? RobotFileFailure)?.feedback ?: uiText(Res.string.robot_file_operation_failed_value,
                                error.message ?: error::class.simpleName.orEmpty()),
                        )
                    }
                }
            }
        }
    }

    fun clear() {
        val current = binding?.service
        binding = null
        job?.cancel()
        job = null
        current?.close()
        state.value = RobotFilesState()
    }

    override fun close() = clear()
}
