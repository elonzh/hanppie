package cn.elonzh.hanppie.virtual

import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import cn.elonzh.hanppie.resources.Res
import cn.elonzh.hanppie.resources.sim_console
import cn.elonzh.hanppie.ui.design.WorkbenchTheme
import cn.elonzh.hanppie.ui.app.ConsoleController
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.settings.AppearanceController
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.filesDir
import io.github.vinceglb.filekit.path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.awt.Dimension
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Only accessed under the isolated demo application directory. */
internal class DriveArchive(private val directory: File) {
    private val file = File(directory, "last-drive.json")

    fun load(): DriveRecording? {
        if (!file.exists()) return null
        require(file.length() in 1..16_777_216)
        return Json.decodeFromString<DriveRecording>(file.readText())
    }

    fun save(tape: DriveRecording) {
        directory.mkdirs()
        val pending = File.createTempFile("drive-", ".tmp", directory)
        try {
            pending.writeText(Json.encodeToString(tape))
            Files.move(pending.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            pending.delete()
        }
    }
}

@Composable
internal fun SimulationWindow(sim: Simulation, model: ConsoleController, appearance: AppearanceController, visible: Boolean, hide: () -> Unit) {
    val state = rememberWindowState(position = WindowPosition(Alignment.CenterEnd), width = 478.dp, height = 866.dp)
    var loadFailed by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    LaunchedEffect(sim) {
        val archive = DriveArchive(File(FileKit.filesDir.path))
        val saved = withContext(Dispatchers.IO) { runCatching { archive.load() } }
        loadFailed = saved.isFailure
        saved.getOrNull()?.let(sim::restore)
        sim.recording.filterNotNull().collect { recording ->
            if (recording !== saved.getOrNull()) {
                loadFailed = false
                saveFailed = withContext(Dispatchers.IO) { runCatching { archive.save(recording) }.isFailure }
            }
        }
    }
    if (visible) Window(
        onCloseRequest = hide, title = tr(Res.string.sim_console) + " · Hanppie", state = state,
    ) {
        DisposableEffect(window) {
            window.minimumSize = Dimension(432, 440)
            onDispose { }
        }
        val status by model.state.collectAsState()
        WorkbenchTheme(appearance) {
            SimulationPanel(sim, loadFailed, saveFailed, status.connecting || status.busy || status.connected, model::discover)
        }
    }
}
