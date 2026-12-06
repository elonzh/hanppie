package cn.elonzh.hanppie.ui.scripts

import cn.elonzh.hanppie.ui.i18n.AppLanguage
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.app.*
import cn.elonzh.hanppie.ui.design.WorkbenchTheme
import cn.elonzh.hanppie.ui.i18n.Localization
import cn.elonzh.hanppie.ui.settings.*
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import javax.imageio.ImageIO
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.*

/** Real script editor and library with synthetic storage failures; no network or robot. */
@OptIn(ExperimentalTestApi::class)
class ScriptLibraryFeedbackUiTest {
    @Test fun compact() = scenario(844,390,1f,false)
    @Test fun tabletDark() = scenario(1024,768,1f,true)
    @Test fun desktop() = scenario(1280,720,1f,false)
    @Test fun largeText() = scenario(844,390,1.4f,true)

    private fun scenario(width: Int,height: Int,scale: Float,dark: Boolean) =
        runDesktopComposeUiTest(width=width,height=height) {
            Localization.initialize("en","en")
            val store=MemoryScriptRepository()
            val original=StoredScript("saved-id","kept","print('saved')",1,1)
            runBlocking { store.insert(original) }
            val failLoad=AtomicBoolean(true);val failWrite=AtomicBoolean(false)
            val repository=object : ScriptRepository by store {
                override suspend fun all(): List<StoredScript> =
                    if (failLoad.get()) error("synthetic EACCES") else store.all()
                override suspend fun update(script: StoredScript) {
                    if (failWrite.get()) error("synthetic EIO")
                    store.update(script)
                }
            }
            val model=testConsoleModel(scriptRepository=repository)
            val document=mutableStateOf(EditorDocument.from(original).copy(source="print('before')"))
            val appearance=AppearanceController(AppearanceSettings(if (dark) NightMode.DARK else NightMode.LIGHT))
            val copiedErrors=mutableListOf<cn.elonzh.hanppie.ui.i18n.UiText>()
            fun capture(name: String) {
                waitForIdle()
                val image=onNode(isRoot() and hasAnyDescendant(hasTestTag("script-editor"))).captureToImage()
                val pixels=IntArray(image.width*image.height);image.readPixels(pixels)
                val bitmap=BufferedImage(image.width,image.height,BufferedImage.TYPE_INT_ARGB)
                bitmap.setRGB(0,0,image.width,image.height,pixels,0,image.width)
                val file=File("build/reports/ui/script-library-feedback-$width-$height-$scale-$name.png")
                file.parentFile.mkdirs();ImageIO.write(bitmap,"png",file)
            }
            fun inspectError() {
                onAllNodesWithTag("script-library-error").assertCountEquals(1)
                onAllNodesWithTag("script-back").assertCountEquals(1)
                onNodeWithTag("script-library-error").assertIsDisplayed()
                    .assertTextEquals(checkNotNull(model.scriptLibrary.state.value.error).resolve())
                onNodeWithTag("script-library-reload").assertIsDisplayed().assertIsEnabled().assertHeightIsAtLeast(48.dp)
                onNodeWithTag("script-editor").assertIsDisplayed()
                assertEquals("print('draft')",document.value.source)
            }
            try {
                waitUntil(timeoutMillis=5000) { !model.scriptLibrary.state.value.loading }
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(1f,scale)) {
                        WorkbenchTheme(appearance) {
                            ScriptPage(model,document,compact=width<1200,onImport={},onExport={},
                                onHostError={ if(it!=null) copiedErrors+=it })
                        }
                    }
                }
                onNodeWithTag("script-editor").performTextReplacement("print('draft')")
                waitUntil(timeoutMillis=5000) { document.value.source == "print('draft')" }
                val feedback=checkNotNull(model.scriptLibrary.state.value.error)
                for(language in AppLanguage.entries.map { it.preference }) {
                    runOnIdle { Localization.select(language) }
                    capture("load-$language");inspectError();onNodeWithTag("script-save").assertIsNotEnabled()
                    assertEquals(feedback,model.scriptLibrary.state.value.error)
                }
                failLoad.set(false)
                onNodeWithTag("script-library-reload").performClick()
                waitUntil(timeoutMillis=5000) { model.scriptLibrary.state.value.initialized && !model.scriptLibrary.state.value.loading }
                onNodeWithTag("script-library-error").assertDoesNotExist()
                onNodeWithTag("script-save").assertIsEnabled();capture("reloaded")
                assertEquals("print('draft')",document.value.source)
                failWrite.set(true)
                onNodeWithTag("script-save").performClick()
                waitUntil(timeoutMillis=5000) { model.scriptLibrary.state.value.error?.resource == Res.string.script_library_operation_failed_value && !document.value.busy }
                inspectError();capture("save-failed")
                assertTrue(copiedErrors.isEmpty(),"One library error must not be duplicated into file feedback")
                assertEquals("print('saved')",runBlocking { store.all().single().source })
                failWrite.set(false)
                onNodeWithTag("script-save").performClick()
                waitUntil(timeoutMillis=5000) { model.scriptLibrary.state.value.error==null && !document.value.dirty && !document.value.busy }
                onNodeWithTag("script-library-error").assertDoesNotExist()
                assertEquals("saved-id",document.value.scriptId)
                assertEquals("print('draft')",runBlocking { store.all().single().source })
                capture("saved")
                assertFalse(model.state.value.connected)
            } finally { model.close();Localization.initialize("zh",null) }
        }

    @Test fun libraryQuickRunExecutesSavedAndPresetScriptsWithoutOpeningEditor() = runDesktopComposeUiTest(width = 1120, height = 658) {
        Localization.initialize("zh", null)
        val store = MemoryScriptRepository()
        val clip = cn.elonzh.hanppie.robot.lab.LabAudioClip(0, "beep", 200, byteArrayOf(1, 2, 3))
        val saved = StoredScript("patrol-1", "巡逻脚本", "def start():\n    pass\n", 1_700_000_000_000L, 1_700_000_000_000L)
        runBlocking {
            store.insert(saved)
            store.insertAudio(saved.id, clip)
        }
        val model = testConsoleModel(scriptRepository = store)
        val launched = mutableListOf<Triple<String, String, List<cn.elonzh.hanppie.robot.lab.LabAudioClip>>>()
        var stopCalls = 0
        val controller = object : ConsoleController by model {
            override fun runScript(source: String, title: String, audio: List<cn.elonzh.hanppie.robot.lab.LabAudioClip>) {
                launched += Triple(source, title, audio)
                // Mirror ConsoleModel.runScript's async state transition so quickRunScriptId cannot race on IDLE -> RUNNING.
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
                    kotlinx.coroutines.delay(40)
                    model.state.value = model.state.value.copy(
                        scriptTitle = title,
                        scriptRunPhase = cn.elonzh.hanppie.robot.lab.ScriptRunPhase.RUNNING,
                    )
                }
            }
            override fun stop() {
                stopCalls++
                model.state.value = model.state.value.copy(
                    scriptRunPhase = cn.elonzh.hanppie.robot.lab.ScriptRunPhase.IDLE,
                )
            }
        }
        val document = mutableStateOf(EditorDocument())
        try {
            waitUntil(timeoutMillis = 5_000) { model.scriptLibrary.state.value.initialized && !model.scriptLibrary.state.value.loading }
            setContent {
                WorkbenchTheme {
                    ScriptPage(controller, document, compact = false, onImport = {}, onExport = {}, onHostError = {})
                }
            }
            onNodeWithTag("script-library").assertIsDisplayed()
            onNodeWithTag("script-editor").assertDoesNotExist()
            // Disconnected: quick-run buttons are visible but disabled.
            onNodeWithTag("script-quick-run-${saved.id}").assertIsDisplayed().assertIsNotEnabled()

            // Connected: clicking quick-run executes the saved script with its audio without opening the editor.
            runOnIdle { model.state.value = model.state.value.copy(connected = true) }
            onNodeWithTag("script-quick-run-${saved.id}").assertIsEnabled().performClick()
            waitUntil(timeoutMillis = 3_000) { launched.size == 1 && model.state.value.canStop }
            assertEquals(Triple(saved.source, saved.name, listOf(clip)), launched.single())
            onNodeWithTag("script-library").assertIsDisplayed()
            onNodeWithTag("script-editor").assertDoesNotExist()

            // Stop lives right on the running script's card, never duplicated in the top bar.
            onNodeWithTag("script-quick-stop-${saved.id}").assertIsDisplayed().assertIsEnabled()
            onNodeWithTag("script-library-stop").assertDoesNotExist()
            val preset = model.scriptLibrary.state.value.presets.first()
            onNodeWithTag("script-quick-run-${preset.id}").assertIsNotEnabled()

            // Stopping from the card clears active run and re-enables quick-run on presets.
            onNodeWithTag("script-quick-stop-${saved.id}").performClick()
            waitUntil(timeoutMillis = 3_000) { stopCalls == 1 && !model.state.value.canStop }
            onNodeWithTag("script-quick-run-${preset.id}").assertIsEnabled().performClick()
            waitUntil(timeoutMillis = 3_000) { launched.size == 2 && model.state.value.canStop }
            assertEquals(preset.name, launched[1].second)
            onNodeWithTag("script-quick-stop-${preset.id}").assertIsDisplayed().assertIsEnabled()
            onNodeWithTag("script-library-stop").assertDoesNotExist()
            onNodeWithTag("script-editor").assertDoesNotExist()
        } finally {
            model.close()
        }
    }
}
