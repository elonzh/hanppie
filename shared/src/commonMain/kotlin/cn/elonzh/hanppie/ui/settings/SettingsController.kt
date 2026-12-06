package cn.elonzh.hanppie.ui.settings

import cn.elonzh.hanppie.resources.Res
import cn.elonzh.hanppie.resources.default_settings_restored
import cn.elonzh.hanppie.resources.settings_load_failed
import cn.elonzh.hanppie.resources.settings_save_failed
import cn.elonzh.hanppie.resources.settings_saved
import cn.elonzh.hanppie.ui.i18n.UiText
import cn.elonzh.hanppie.ui.i18n.uiText
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource

private val settingsLogger = KotlinLogging.logger {}

/** Serializes blocking settings I/O so user actions are never dropped while a previous operation is running. */
@OptIn(ExperimentalAtomicApi::class)
internal class SettingsController(
    private val store: SettingsStore,
    private val runtimeDefaults: () -> ModelSettings,
    private val applyEnvironmentOverrides: (ModelSettings) -> ModelSettings,
) : AutoCloseable {
    val model = MutableStateFlow(runtimeDefaults())
    val control = MutableStateFlow(ControlSettings())
    val media = MutableStateFlow(MediaSettings())
    val display = MutableStateFlow(DisplaySettings())
    val busy = MutableStateFlow(false)
    val message = MutableStateFlow<UiText?>(null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val commands = Channel<Command>(Channel.UNLIMITED)
    private val closed = AtomicBoolean(false)
    private val blockingCommands = AtomicInt(0)
    private var lastPersistedModel = runtimeDefaults()

    init {
        scope.launch {
            for (command in commands) {
                try {
                    execute(command)
                } finally {
                    if (command.blocksUi) {
                        busy.value = blockingCommands.addAndFetch(-1) > 0
                    }
                }
            }
        }
        enqueue(Command.Load)
    }

    fun save(showToast: Boolean = true) {
        val snapshot = SavedSettings(model.value, control.value, media.value, display.value)
        enqueue(Command.Save(snapshot, if (showToast) Res.string.settings_saved else null, silentValidation = !showToast))
    }

    fun restoreDefaults() {
        val persisted = SavedSettings()
        val runtime = persisted.copy(model = runtimeDefaults())
        enqueue(Command.Restore(runtime, persisted))
    }

    private fun enqueue(command: Command) {
        if (closed.load()) return
        if (command.blocksUi) {
            blockingCommands.addAndFetch(1)
            busy.value = true
        }
        message.value = null
        if (commands.trySend(command).isFailure && command.blocksUi) {
            busy.value = blockingCommands.addAndFetch(-1) > 0
        }
    }

    private suspend fun execute(command: Command) {
        when (command) {
            Command.Load -> try {
                val saved = store.load()
                lastPersistedModel = saved.model
                apply(saved.copy(model = applyEnvironmentOverrides(saved.model)))
            } catch (error: Exception) {
                settingsLogger.error { "Could not load settings: ${error::class.simpleName}" }
                message.value = uiText(Res.string.settings_load_failed)
            }
            is Command.Save -> persist(command.settings, command.success, command.silentValidation)
            is Command.Restore -> {
                apply(command.runtime)
                persist(command.persisted, Res.string.default_settings_restored, silentValidation = false)
            }
        }
    }

    private suspend fun persist(settings: SavedSettings, success: StringResource?, silentValidation: Boolean) {
        try {
            // Saving a blank key intentionally clears the previously stored credential.
            val toPersist = if (settings.model.apiKey.isNotBlank() && settings.model.validationError() != null) {
                if (silentValidation) {
                    // Keep persisting unrelated settings domains while an incomplete model draft is being edited.
                    settings.copy(model = lastPersistedModel)
                } else {
                    settings.model.validate()
                    settings
                }
            } else {
                settings
            }
            store.save(toPersist)
            lastPersistedModel = toPersist.model
            if (success != null) message.value = uiText(success)
        } catch (error: Exception) {
            settingsLogger.error { "Could not save settings: ${error::class.simpleName}" }
            message.value = uiText(Res.string.settings_save_failed)
        }
    }

    private fun apply(settings: SavedSettings) {
        model.value = settings.model
        control.value = settings.control
        media.value = settings.media
        display.value = settings.display
    }

    override fun close() {
        if (!closed.compareAndSet(expectedValue = false, newValue = true)) return
        commands.close()
        scope.cancel()
    }

    private sealed interface Command {
        val blocksUi: Boolean get() = true
        data object Load : Command
        data class Save(
            val settings: SavedSettings,
            val success: StringResource?,
            val silentValidation: Boolean = false,
        ) : Command {
            override val blocksUi: Boolean get() = !silentValidation
        }
        data class Restore(val runtime: SavedSettings, val persisted: SavedSettings) : Command
    }
}
