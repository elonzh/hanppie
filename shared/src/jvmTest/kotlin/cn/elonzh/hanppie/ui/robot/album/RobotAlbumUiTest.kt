package cn.elonzh.hanppie.ui.robot.album

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cn.elonzh.hanppie.robot.media.CameraStorageStatus
import cn.elonzh.hanppie.ui.app.Console
import cn.elonzh.hanppie.ui.app.testConsoleModel
import cn.elonzh.hanppie.ui.design.TestWorkbenchTheme
import cn.elonzh.hanppie.ui.i18n.Localization
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.ui.robot.camera.RobotCameraUiState
import cn.elonzh.hanppie.ui.scripts.EditorDocument
import cn.elonzh.hanppie.ui.settings.*
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.readBytes
import io.github.vinceglb.filekit.name
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.*

class RobotAlbumUiTest {
    @get:Rule val rule = createComposeRule()

    @Test fun defaultTabFollowsCaptureStorageSettingAndRemoteEntriesAreNewestFirst() {
        Localization.initialize("zh", null)
        val root = Files.createTempDirectory("hanppie-album-default-tab").toFile()
        val model = testConsoleModel(albumDirectory = { PlatformFile(root) })
        model.mediaSettings.value = model.mediaSettings.value.copy(captureStorage = CaptureStorage.ROBOT_SD)
        val service = AlbumFixture().apply {
            entries = listOf(
                cn.elonzh.hanppie.robot.media.album.RobotMediaEntry(1, photo.size.toLong(), 0,
                    cn.elonzh.hanppie.robot.media.CameraDate(2025, 1, 1, 10, 0, 0)),
                cn.elonzh.hanppie.robot.media.album.RobotMediaEntry(2, photo.size.toLong(), 0,
                    cn.elonzh.hanppie.robot.media.CameraDate(2025, 1, 2, 10, 0, 0)),
            )
        }
        model.robotAlbum.attach(service)
        try {
            rule.setContent { TestWorkbenchTheme { RobotAlbumPage(model, onBack = {}) } }
            rule.waitUntil(3_000) { model.robotAlbum.state.value.entries.size == 2 }
            assertEquals(listOf(2L, 1L), model.robotAlbum.state.value.entries.map { it.index })
            val newest = rule.onNodeWithTag("album-entry-2").assertIsDisplayed().getBoundsInRoot()
            val older = rule.onNodeWithTag("album-entry-1").assertIsDisplayed().getBoundsInRoot()
            assertTrue(newest.top < older.top, "Newest media entry must appear above older entries")
        } finally { model.close(); root.deleteRecursively() }
    }

    @Test fun visibleRowsLoadWithoutSelectionAndKeepFeedbackInsideTheThumbnail() {
        Localization.initialize("zh", null)
        val root = Files.createTempDirectory("hanppie-album-preview-loading").toFile()
        val model = testConsoleModel(albumDirectory = { PlatformFile(root) })
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val service = AlbumFixture().apply { thumbnailGate = gate }
        model.robotAlbum.attach(service)
        try {
            rule.setContent { TestWorkbenchTheme { RobotAlbumPage(model, onBack = {}) } }
            rule.onNodeWithText(tr(Res.string.album_onboard), useUnmergedTree = true).performClick()
            rule.waitUntil(3_000) { model.robotAlbum.state.value.thumbnails[1] == MediaThumbnail.Loading }
            assertNull(model.robotAlbum.state.value.selected)
            rule.onNodeWithTag("album-entry-1-loading", useUnmergedTree = true).assertIsDisplayed()
            rule.onNodeWithTag("album-progress").assertDoesNotExist()
            rule.onNodeWithText(tr(Res.string.album_thumbnail_loading)).assertDoesNotExist()
            val row = rule.onNodeWithTag("album-entry-1").getBoundsInRoot()
            rule.onNodeWithTag("album-entry-2").assertIsEnabled().performClick()
            assertEquals(2, model.robotAlbum.state.value.selected?.index)
            snapshot("album-visible-loading", rule.onRoot())
            gate.complete(Unit)
            rule.waitUntil(3_000) { model.robotAlbum.state.value.thumbnails.values.all { it is MediaThumbnail.Ready } }
            assertEquals(row, rule.onNodeWithTag("album-entry-1").getBoundsInRoot())
            rule.onNodeWithTag("album-entry-1-thumbnail", useUnmergedTree = true).assertIsDisplayed()
        } finally { gate.complete(Unit); model.close(); root.deleteRecursively() }
    }

    @Test fun switchingMediaSourcesDoesNotCarryTheOtherListsScrollPosition() {
        Localization.initialize("zh", null)
        val root = Files.createTempDirectory("hanppie-album-scroll").toFile()
        val model = testConsoleModel(albumDirectory = { PlatformFile(root) })
        val service = AlbumFixture().apply { entries = (1..30).map { cn.elonzh.hanppie.robot.media.album.RobotMediaEntry(it.toLong(), photo.size.toLong(), 0) } }
        repeat(10) { File(root, "sd-1000-${100 + it}-00000000-0000-0000-0000-000000000000.jpg").writeBytes(service.photo) }
        model.robotAlbum.attach(service)
        try {
            rule.setContent { TestWorkbenchTheme { RobotAlbumPage(model, onBack = {}) } }
            rule.waitUntil(3_000) { !model.robotAlbum.state.value.localLoading && model.robotAlbum.state.value.entries.size == 30 }
            val originalLocal = model.robotAlbum.state.value.local.first()
            rule.onNodeWithText(tr(Res.string.album_onboard), useUnmergedTree = true).performClick()
            rule.onNodeWithTag("album-list").performScrollToNode(hasTestTag("album-entry-30"))
            rule.onNodeWithTag("album-entry-30").performClick()
            rule.waitUntil(3_000) { !model.robotAlbum.state.value.busy }
            rule.onNodeWithTag("album-download").performClick()
            rule.waitUntil(3_000) { model.robotAlbum.state.value.downloads[30] != null }
            rule.onNodeWithText(tr(Res.string.album_downloaded), useUnmergedTree = true).performClick()
            val row = rule.onNodeWithTag("album-local-${originalLocal.file.hashCode()}").assertIsDisplayed().getBoundsInRoot()
            val list = rule.onNodeWithTag("album-list").getBoundsInRoot()
            assertTrue(row.top >= list.top && row.bottom <= list.bottom)
        } finally { model.close(); root.deleteRecursively() }
    }

    @Test fun videoNv16ThumbnailAndCameraCreationTimeAreVisible() {
        Localization.initialize("zh", null)
        val root = Files.createTempDirectory("hanppie-album-video-thumbnail").toFile()
        val model = testConsoleModel(albumDirectory = { PlatformFile(root) })
        val service = AlbumFixture().apply {
            entries = listOf(cn.elonzh.hanppie.robot.media.album.RobotMediaEntry(2, 100, 3,
                cn.elonzh.hanppie.robot.media.CameraDate(2024, 2, 29, 12, 34, 56)))
            thumbnailBytes = ByteArray(38400) { if (it < 19200) 81 else if (it % 2 == 0) 90 else 240.toByte() }
        }
        model.robotAlbum.attach(service)
        try {
            rule.setContent { TestWorkbenchTheme { RobotAlbumPage(model, onBack = {}) } }
            rule.onNodeWithText(tr(Res.string.album_onboard), useUnmergedTree = true).performClick()
            rule.waitUntil(3_000) { model.robotAlbum.state.value.entries.isNotEmpty() }
            rule.waitUntil(3_000) { model.robotAlbum.state.value.thumbnails[2] is MediaThumbnail.Ready }
            rule.onNodeWithTag("album-entry-2-thumbnail", useUnmergedTree = true).assertIsDisplayed()
            assertNull(model.robotAlbum.state.value.selected)
            rule.onNodeWithTag("album-progress").assertDoesNotExist()
            rule.onNodeWithTag("album-entry-2").assertTextContains("创建时间：2024-02-29 12:34:56").performClick()
            rule.waitUntil(3_000) { rule.onAllNodesWithTag("album-thumbnail").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("album-thumbnail").assertIsDisplayed()
            rule.onNodeWithTag("album-thumbnail-error").assertDoesNotExist()
            rule.onNodeWithTag("album-thumbnail-retry").assertDoesNotExist()
            rule.onNodeWithTag("album-download").assertIsDisplayed().assertIsEnabled()
            snapshot("album-nv16-ui", rule.onRoot())
        } finally { model.close(); root.deleteRecursively() }
    }

    @Test fun unavailablePreviewOffersDownloadAndShowsTheDownloadedPhotoWithoutAnotherThumbnailRequest() {
        Localization.initialize("zh", null)
        val root = Files.createTempDirectory("hanppie-album-no-thumbnail").toFile()
        val model = testConsoleModel(albumDirectory = { PlatformFile(root) })
        val service = AlbumFixture().apply { thumbnailBytes = byteArrayOf() }
        model.robotAlbum.attach(service)
        try {
            rule.setContent { TestWorkbenchTheme { RobotAlbumPage(model, onBack = {}) } }
            rule.onNodeWithText(tr(Res.string.album_onboard), useUnmergedTree = true).performClick()
            rule.waitUntil(3_000) { model.robotAlbum.state.value.entries.isNotEmpty() }
            rule.onNodeWithTag("album-entry-1").performClick()
            rule.waitUntil(3_000) { model.robotAlbum.state.value.thumbnails[1] == MediaThumbnail.Unavailable }
            rule.onNodeWithTag("album-thumbnail-retry").assertDoesNotExist()
            rule.onNodeWithTag("album-preview-download").assertIsDisplayed()
            val bounds = rule.onNodeWithTag("album-download").getBoundsInRoot()
            rule.onNodeWithTag("album-download").performClick()
            rule.waitUntil(3_000) { rule.onAllNodesWithTag("album-local-preview").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("album-preview-download").assertDoesNotExist()
            assertEquals(bounds.top, rule.onNodeWithTag("album-open").getBoundsInRoot().top)
            assertEquals(1, service.downloads.count { it == cn.elonzh.hanppie.robot.media.album.RobotMediaPart.ORIGINAL })
        } finally { model.close(); root.deleteRecursively() }
    }

    @Test fun mediaLibraryHasItsOwnNavigationDestinationAndWorksOffline() {
        Localization.initialize("zh", null)
        val root = Files.createTempDirectory("hanppie-album-ui").toFile()
        val model = testConsoleModel(albumDirectory = { PlatformFile(root) })
        val service = AlbumFixture()
        model.robotAlbum.attach(service)
        try {
            rule.setContent { TestWorkbenchTheme { Console(model, remember { mutableStateOf(EditorDocument()) }) } }
            rule.onNodeWithContentDescription("设置").performClick()
            rule.onNodeWithTag("navigate-5").assertIsNotSelected().performClick()
            rule.onNodeWithTag("navigate-5").assertIsSelected()
            rule.onNodeWithTag("navigate-0").assertIsNotSelected()
            rule.onNodeWithTag("album-back").assertDoesNotExist()
            rule.onNodeWithTag("robot-album-page").assertIsDisplayed()
            rule.onNodeWithText(tr(Res.string.album_onboard), useUnmergedTree = true).performClick()
            rule.waitUntil(3_000) { rule.onAllNodes(hasTestTag("album-entry-1")).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("navigate-4").performClick()
            rule.onNodeWithTag("settings-category-media").performScrollTo().performClick()
            rule.onNodeWithTag("settings-media-library").assertDoesNotExist()
        } finally { model.close(); root.deleteRecursively() }
    }

    @Test fun thumbnailFailureDoesNotBlockDownloadAndCompletedMediaOpensAndExportsOffline() {
        Localization.initialize("zh", null)
        val root = Files.createTempDirectory("hanppie-album-ui").toFile()
        val model = testConsoleModel(albumDirectory = { PlatformFile(root) })
        val service = AlbumFixture().apply { thumbnailError = true }
        var opened: LocalRobotMedia? = null
        var exported: LocalRobotMedia? = null
        model.robotAlbum.attach(service)
        try {
            rule.setContent { TestWorkbenchTheme { RobotAlbumPage(model, onBack = {}, onOpen = { opened = it }, onExport = { exported = it }) } }
            rule.onNodeWithText(tr(Res.string.album_onboard), useUnmergedTree = true).performClick()
            rule.waitUntil(3_000) { rule.onAllNodes(hasTestTag("album-entry-1")).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("album-entry-1").performClick()
            rule.waitUntil(3_000) { rule.onAllNodes(hasTestTag("album-thumbnail-error")).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("album-download").assertIsEnabled().performClick()
            rule.waitUntil(3_000) { rule.onAllNodes(hasTestTag("album-downloaded")).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("album-open").performClick()
            rule.onNodeWithTag("album-export").performClick()
            assertNotNull(opened); assertEquals(opened, exported)
            assertContentEquals(service.photo, runBlocking { opened.file.readBytes() })
            rule.runOnIdle { model.robotAlbum.clear() }
            rule.onNodeWithText("本地媒体", useUnmergedTree = true).performClick()
            val filename = opened.file.name
            rule.waitUntil(3_000) { rule.onAllNodes(hasText(filename)).fetchSemanticsNodes().isNotEmpty() }
            rule.onNode(hasText(filename) and hasClickAction()).assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).performClick()
            rule.onNode(hasText(filename) and hasClickAction()).assertIsSelected()
            rule.onNodeWithTag("album-open").assertIsEnabled()
            rule.onNodeWithTag("album-remove").performClick()
            rule.onNodeWithText("将从本机删除此文件。机器人 SD 卡上的文件不受影响。").assertIsDisplayed()
            rule.onNodeWithTag("album-remove-confirm").performClick()
            rule.waitUntil(3_000) { model.robotAlbum.state.value.local.isEmpty() }
            rule.onNodeWithText("还没有保存的照片或录像。").assertIsDisplayed()
        } finally { model.close(); root.deleteRecursively() }
    }

    @Test fun activeAlbumTransferDisablesFormattingWithoutHidingItsReason() {
        Localization.initialize("zh", null)
        val model = testConsoleModel()
        val service = AlbumFixture().apply { busy.value = true }
        model.state.value = model.state.value.copy(connected = true)
        model.robotCamera.state.value = RobotCameraUiState(storage = CameraStorageStatus(true, 0, 1024, 512, 10, 20, false, false, 0))
        model.robotAlbum.attach(service)
        try {
            rule.setContent { TestWorkbenchTheme { SettingsPage(model) } }
            rule.onNodeWithTag("settings-category-media").performScrollTo().performClick()
            rule.onNodeWithTag("settings-media-storage").performScrollTo().performClick()
            rule.onNodeWithTag("camera-storage-format").performScrollTo().assertIsNotEnabled()
            rule.onNodeWithText("正在读取存储卡，传输结束后可格式化。").assertIsDisplayed()
            rule.runOnIdle { service.busy.value = false }
            rule.waitUntil(3_000) { !model.robotAlbum.state.value.nativeBusy }
            rule.onNodeWithTag("camera-storage-format").assertIsEnabled()
        } finally { model.close() }
    }

    @Test fun horizontalSwipeSwitchesBetweenRobotSdAndLocalMedia() {
        Localization.initialize("zh", null)
        val root = Files.createTempDirectory("hanppie-album-swipe").toFile()
        val service = AlbumFixture()
        val localFile = File(root, "sd-1000-101-00000000-0000-0000-0000-000000000000.jpg").apply { writeBytes(service.photo) }
        val model = testConsoleModel(albumDirectory = { PlatformFile(root) })
        model.mediaSettings.value = model.mediaSettings.value.copy(captureStorage = CaptureStorage.ROBOT_SD)
        model.robotAlbum.attach(service)
        try {
            rule.setContent { TestWorkbenchTheme { RobotAlbumPage(model, onBack = {}) } }
            rule.waitUntil(3_000) { rule.onAllNodesWithTag("album-entry-1").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("album-entry-1").assertIsDisplayed()
            rule.onNodeWithTag("album-pager").performTouchInput { swipeLeft() }
            rule.waitUntil(3_000) { rule.onAllNodesWithText(localFile.name).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText(localFile.name).assertIsDisplayed()
            rule.onNodeWithTag("album-pager").performTouchInput { swipeRight() }
            rule.waitUntil(3_000) { rule.onAllNodesWithTag("album-entry-1").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("album-entry-1").assertIsDisplayed()
        } finally { model.close(); root.deleteRecursively() }
    }

    @Test fun downloadedSdMediaCanDeleteLocalCopyFromDetail() {
        Localization.initialize("zh", null)
        val root = Files.createTempDirectory("hanppie-album-sd-delete-local").toFile()
        val model = testConsoleModel(albumDirectory = { PlatformFile(root) })
        val service = AlbumFixture()
        model.robotAlbum.attach(service)
        try {
            rule.setContent { TestWorkbenchTheme { RobotAlbumPage(model, onBack = {}, onOpen = {}, onExport = {}) } }
            rule.onNodeWithText(tr(Res.string.album_onboard), useUnmergedTree = true).performClick()
            rule.waitUntil(3_000) { rule.onAllNodesWithTag("album-entry-1").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithTag("album-entry-1").performClick()
            rule.waitUntil(3_000) { !model.robotAlbum.state.value.busy }
            rule.onNodeWithTag("album-download").performClick()
            rule.waitUntil(3_000) { model.robotAlbum.state.value.downloads[1] != null }
            rule.onNodeWithTag("album-downloaded").assertIsDisplayed()
            rule.onNodeWithTag("album-remove").assertIsDisplayed().performClick()
            rule.onNodeWithTag("album-remove-confirm").performClick()
            rule.waitUntil(3_000) { model.robotAlbum.state.value.downloads[1] == null }
            rule.onNodeWithTag("album-download").assertIsDisplayed()
        } finally { model.close(); root.deleteRecursively() }
    }

    @Test fun emptySdCardDistinguishesEmptyCardFromMissingCard() {
        Localization.initialize("zh", null)
        val root = Files.createTempDirectory("hanppie-album-empty-sd").toFile()
        val model = testConsoleModel(albumDirectory = { PlatformFile(root) })
        val service = AlbumFixture().apply { entries = emptyList() }
        model.mediaSettings.value = model.mediaSettings.value.copy(captureStorage = CaptureStorage.ROBOT_SD)
        model.robotCamera.state.value = RobotCameraUiState(storage = CameraStorageStatus(true, 0, 32768, 32768, 9999, 7200, false, false, 0))
        model.robotAlbum.attach(service)
        try {
            rule.setContent { TestWorkbenchTheme { RobotAlbumPage(model, onBack = {}) } }
            rule.waitUntil(3_000) { model.robotAlbum.state.value.listed }
            rule.onNodeWithText("SD 卡中暂无照片或录像。").assertIsDisplayed()
            rule.runOnIdle {
                model.robotCamera.state.value = RobotCameraUiState(storage = CameraStorageStatus(false, 0, null, null, null, null, false, false, 0))
            }
            rule.onNodeWithText("未插入存储卡").assertIsDisplayed()
        } finally { model.close(); root.deleteRecursively() }
    }
}

@OptIn(ExperimentalTestApi::class)
class RobotAlbumLayoutTest {
    @Test fun compactLandscape() = layout(844, 390)
    @Test fun tabletLandscape() = layout(1024, 600)
    @Test fun desktopLandscape() = layout(1280, 720)
    @Test fun chineseLargeText() = layout(844, 390, "zh", 1.4f)
    @Test fun englishLargeText() = layout(844, 390, "en", 1.4f)

    @Test fun emptyRemoteRetryShowsOnlyCenteredLoadingAndCompactErrorUi() = runDesktopComposeUiTest(width = 390, height = 780) {
        Localization.initialize("zh", "zh")
        val root = Files.createTempDirectory("hanppie-album-error-loading").toFile()
        val model = testConsoleModel(albumDirectory = { PlatformFile(root) })
        model.mediaSettings.value = model.mediaSettings.value.copy(captureStorage = CaptureStorage.ROBOT_SD)
        val service = AlbumFixture().apply { listError = true }
        model.robotAlbum.attach(service)
        val retryGate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val refreshGate = kotlinx.coroutines.CompletableDeferred<Unit>()
        try {
            setContent { TestWorkbenchTheme { RobotAlbumPage(model, Modifier.fillMaxSize().padding(16.dp), onBack = {}) } }
            waitUntil(timeoutMillis = 3_000) { onAllNodesWithTag("album-remote-retry").fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("album-remote-retry").assertIsDisplayed()
            onNodeWithTag("album-center-loading").assertDoesNotExist()
            onNodeWithTag("album-refresh").assertDoesNotExist()
            snapshot("album-remote-error-portrait", onRoot())

            service.listError = false
            service.listGate = retryGate
            onNodeWithTag("album-remote-retry").performClick()
            waitUntil(timeoutMillis = 3_000) { onAllNodesWithTag("album-center-loading").fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("album-center-loading").assertIsDisplayed()
            snapshot("album-remote-loading-portrait", onRoot())

            retryGate.complete(Unit)
            waitUntil(timeoutMillis = 3_000) { onAllNodesWithTag("album-entry-1").fetchSemanticsNodes().isNotEmpty() }

            service.listGate = refreshGate
            onNodeWithTag("album-list").performTouchInput { swipeDown(startY = top + 40f, endY = bottom - 40f) }
            waitUntil(timeoutMillis = 3_000) { model.robotAlbum.state.value.operation == cn.elonzh.hanppie.ui.robot.album.AlbumOperation.REFRESH }
            onNodeWithTag("album-center-loading").assertDoesNotExist()
            refreshGate.complete(Unit)
            waitUntil(timeoutMillis = 3_000) { !model.robotAlbum.state.value.busy }
        } finally {
            retryGate.complete(Unit)
            refreshGate.complete(Unit)
            model.close()
            root.deleteRecursively()
            Localization.initialize("zh", null)
        }
    }

    private fun layout(width: Int, height: Int, language: String = "zh", fontScale: Float = 1f) =
        runDesktopComposeUiTest(width = width, height = height) {
            Localization.initialize(language, null)
            val root = Files.createTempDirectory("hanppie-album-layout").toFile()
            val model = testConsoleModel(albumDirectory = { PlatformFile(root) })
            model.robotAlbum.attach(AlbumFixture())
            try {
                setContent { TestWorkbenchTheme {
                    CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                        RobotAlbumPage(model, Modifier.fillMaxSize().padding(16.dp), onBack = {}, onOpen = {}, onExport = {})
                    }
                } }
                onNodeWithText(tr(Res.string.album_onboard), useUnmergedTree = true).performClick()
                waitUntil(timeoutMillis = 3_000) { onAllNodes(hasTestTag("album-entry-1")).fetchSemanticsNodes().isNotEmpty() }
                onNodeWithTag("album-entry-1").assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
                    .assertHasClickAction().assertIsNotSelected().performClick()
                assertEquals(1, model.robotAlbum.state.value.selected?.index)
                if (onAllNodesWithTag("album-entry-1").fetchSemanticsNodes().isNotEmpty()) {
                    onNodeWithTag("album-entry-1").assertIsSelected()
                } else {
                    onNodeWithTag("album-list").assertDoesNotExist()
                    onNodeWithTag("album-back").assertIsDisplayed().performClick()
                    onNodeWithTag("album-entry-1").assertIsNotSelected().performClick()
                }
                waitUntil(timeoutMillis = 3_000) { onAllNodes(hasTestTag("album-thumbnail")).fetchSemanticsNodes().isNotEmpty() }
                onNodeWithTag("album-download").assertIsDisplayed().assertIsEnabled()
                assertTrue(onNodeWithTag("album-download").fetchSemanticsNode().boundsInRoot.height >= 48)
                snapshot("album-$width-$height-$language-$fontScale", onNodeWithTag("robot-album-page"))
                onNodeWithTag("album-download").performClick()
                waitUntil(timeoutMillis = 3_000) { onAllNodes(hasTestTag("album-downloaded")).fetchSemanticsNodes().isNotEmpty() }
                onNodeWithTag("album-export").assertIsDisplayed().assertIsEnabled()
                snapshot("album-downloaded-$width-$height-$language-$fontScale", onNodeWithTag("robot-album-page"))
            } finally { model.close(); root.deleteRecursively(); Localization.initialize("zh", null) }
        }

}

/** Selection ownership and recovery in every supported landscape layout. */
@OptIn(ExperimentalTestApi::class)
class RobotAlbumLocalMediaTest {
    @Test fun compactLandscape() = localMedia(844, 390)
    @Test fun tabletLandscape() = localMedia(1024, 600, dark = true)
    @Test fun desktopLandscape() = localMedia(1280, 720)
    @Test fun chineseLargeText() = localMedia(844, 390, "zh", 1.4f, dark = true)
    @Test fun englishLargeText() = localMedia(844, 390, "en", 1.4f, dark = true)

    private fun localMedia(width: Int, height: Int, language: String = "zh", fontScale: Float = 1f, dark: Boolean = false) =
        runDesktopComposeUiTest(width = width, height = height) {
            Localization.initialize(language, null)
            val root = Files.createTempDirectory("hanppie-album-preview").toFile()
            fun file(index: Int, extension: String) = File(root, "sd-1000-$index-00000000-0000-0000-0000-000000000000.$extension")
            val colors = listOf(java.awt.Color(231, 77, 29), java.awt.Color(25, 107, 213))
            colors.forEachIndexed { index, color ->
                val image = BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB)
                image.createGraphics().apply { this.color = color; fillRect(0, 0, 32, 32); dispose() }
                ImageIO.write(image, "png", file(index + 1, "png"))
            }
            file(3, "mp4").writeBytes(byteArrayOf(0, 0, 0, 12, 102, 116, 121, 112, 105, 115, 111, 109))
            file(4, "bin").writeText("unknown media")
            file(5, "png").writeText("broken photo")
            val model = testConsoleModel(albumDirectory = { PlatformFile(root) })
            var opened: LocalRobotMedia? = null
            var exported: LocalRobotMedia? = null
            fun select(title: String) {
                if (onAllNodesWithTag("album-list").fetchSemanticsNodes().isEmpty()) {
                    onNodeWithTag("album-back").performClick()
                }
                val row = hasText(title, substring = true) and hasClickAction()
                onNodeWithTag("album-list").performScrollToNode(row)
                onNode(row).performClick()
            }
            fun assertPhoto(color: java.awt.Color) {
                waitUntil(timeoutMillis = 3_000) { onAllNodesWithTag("album-local-preview").fetchSemanticsNodes().isNotEmpty() }
                val image = onNodeWithTag("album-local-preview").captureToImage()
                val pixel = IntArray(1)
                image.readPixels(pixel, image.width / 2, image.height / 2, 1, 1)
                assertEquals(color.rgb, pixel.single())
                val pixels = IntArray(image.width * image.height)
                image.readPixels(pixels)
                var left = image.width; var right = -1; var top = image.height; var bottom = -1
                pixels.forEachIndexed { index, value -> if (value == color.rgb) {
                    val x = index % image.width; val y = index / image.width
                    left = minOf(left, x); right = maxOf(right, x); top = minOf(top, y); bottom = maxOf(bottom, y)
                } }
                val visibleWidth = right - left + 1; val visibleHeight = bottom - top + 1
                assertTrue(kotlin.math.abs(visibleWidth - visibleHeight) <= 1,
                    "The entire square photo must be visible without scrolling: $visibleWidth x $visibleHeight")
            }
            try {
                setContent { TestWorkbenchTheme(AppearanceController(AppearanceSettings(if (dark) NightMode.DARK else NightMode.LIGHT))) {
                    CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                        RobotAlbumPage(model, Modifier.fillMaxSize().padding(16.dp), onBack = {}, onOpen = { opened = it }, onExport = { exported = it })
                    }
                } }
                waitUntil(timeoutMillis = 3_000) { model.robotAlbum.state.value.local.size == 5 }
                select(file(1, "png").name)
                assertPhoto(colors[0])
                snapshot("album-local-photo-$width-$height-$language-$fontScale", onNodeWithTag("robot-album-page"))
                select(file(3, "mp4").name)
                onNodeWithTag("album-local-preview").assertDoesNotExist()
                snapshot("album-local-video-$width-$height-$language-$fontScale", onNodeWithTag("robot-album-page"))
                onNodeWithTag("album-open").assertDoesNotExist()
                onNodeWithTag("local-media-player").assertIsDisplayed()
                waitUntil(timeoutMillis = 5_000) { onAllNodesWithText(tr(Res.string.media_preview_failed)).fetchSemanticsNodes().isNotEmpty() }
                assertNull(opened)
                select(file(2, "png").name)
                assertPhoto(colors[1])
                select(file(4, "bin").name)
                onNodeWithTag("album-local-preview").assertDoesNotExist()
                snapshot("album-local-unknown-$width-$height-$language-$fontScale", onNodeWithTag("robot-album-page"))
                onNodeWithTag("album-export").assertIsDisplayed().performClick()
                assertEquals(4L, exported?.sourceIndex)
                select(file(1, "png").name)
                assertPhoto(colors[0])
                select(file(5, "png").name)
                waitUntil(timeoutMillis = 3_000) { onAllNodesWithText(tr(Res.string.album_preview_failed)).fetchSemanticsNodes().isNotEmpty() }
                onNodeWithTag("album-local-preview").assertDoesNotExist()
                snapshot("album-local-broken-$width-$height-$language-$fontScale", onNodeWithTag("robot-album-page"))
                select(file(2, "png").name)
                assertPhoto(colors[1])
            } finally { model.close(); root.deleteRecursively(); Localization.initialize("zh", null) }
        }

    @Test fun localBatchSelectionDeletesSelectedMediaAndPhoneEmptyStateIsClean() =
        runDesktopComposeUiTest(width = 390, height = 844) {
            Localization.initialize("zh", null)
            val root = Files.createTempDirectory("hanppie-album-batch-phone-").toFile()
            val photo = AlbumFixture().photo
            val f1 = File(root, "IMG_20261206_120001.jpg").apply { writeBytes(photo) }
            val f2 = File(root, "IMG_20261206_120002.jpg").apply { writeBytes(photo) }
            val f3 = File(root, "IMG_20261206_120003.jpg").apply { writeBytes(photo) }
            val model = testConsoleModel(albumDirectory = { PlatformFile(root) })
            var listAttempts = 0
            val service = object : cn.elonzh.hanppie.robot.media.album.RobotAlbumService {
                override val busy = kotlinx.coroutines.flow.MutableStateFlow(false)
                override suspend fun list(): List<cn.elonzh.hanppie.robot.media.album.RobotMediaEntry> {
                    listAttempts++
                    if (listAttempts == 1) error("storage status not ready yet")
                    return listOf(cn.elonzh.hanppie.robot.media.album.RobotMediaEntry(1, photo.size.toLong(), 0))
                }
                override suspend fun download(
                    entry: cn.elonzh.hanppie.robot.media.album.RobotMediaEntry,
                    part: cn.elonzh.hanppie.robot.media.album.RobotMediaPart,
                    destination: kotlinx.io.Sink,
                    onProgress: (Long, Long) -> Unit,
                ) = Unit
            }
            model.robotAlbum.attach(service)
            try {
                setContent {
                    TestWorkbenchTheme {
                        RobotAlbumPage(model, Modifier.fillMaxSize().padding(16.dp), onBack = {})
                    }
                }
                waitUntil(timeoutMillis = 3_000) { model.robotAlbum.state.value.local.size == 3 && listAttempts == 1 }
                // Enter multi-select via long-press on a row, select a second item, verify batch bar & delete.
                onNodeWithTag("album-batch-toggle").assertDoesNotExist()
                onNodeWithTag("album-local-${f1.hashCode()}").performTouchInput { longClick() }
                onNodeWithTag("album-batch-bar").assertIsDisplayed()
                onNodeWithTag("album-batch-delete").assertIsEnabled()
                onNodeWithTag("album-local-${f2.hashCode()}").performClick()
                onNodeWithTag("album-batch-delete").assertIsEnabled()
                snapshot("album-batch-phone", onNodeWithTag("robot-album-page"))
                onNodeWithTag("album-batch-delete").performClick()
                onNodeWithTag("album-batch-remove-confirm").performClick()
                waitUntil(timeoutMillis = 3_000) { model.robotAlbum.state.value.local.size == 1 }
                assertFalse(f1.exists())
                assertFalse(f2.exists())
                assertTrue(f3.exists())
                onNodeWithTag("album-batch-bar").assertDoesNotExist()

                // Switch to SD card tab where initial pre-0xE4 list failed; once storage becomes ready it auto-refreshes.
                onNodeWithText(tr(Res.string.album_onboard), useUnmergedTree = true).performClick()
                waitUntil(timeoutMillis = 3_000) { model.robotAlbum.state.value.entries.size == 1 }
                assertTrue(listAttempts >= 2, "Switching to SD tab or storage readiness must auto-refresh after an initial failure")
            } finally { model.close(); root.deleteRecursively(); Localization.initialize("zh", null) }
        }

    @Test fun sdCardErrorStateOnPhoneIsCompactAndHarmonious() =
        runDesktopComposeUiTest(width = 390, height = 844) {
            Localization.initialize("zh", null)
            val root = Files.createTempDirectory("hanppie-album-error-phone-").toFile()
            val model = testConsoleModel(albumDirectory = { PlatformFile(root) })
            model.mediaSettings.value = model.mediaSettings.value.copy(captureStorage = CaptureStorage.ROBOT_SD)
            val failingService = object : cn.elonzh.hanppie.robot.media.album.RobotAlbumService {
                override val busy = kotlinx.coroutines.flow.MutableStateFlow(false)
                override suspend fun list(): List<cn.elonzh.hanppie.robot.media.album.RobotMediaEntry> = error("sd busy")
                override suspend fun download(
                    entry: cn.elonzh.hanppie.robot.media.album.RobotMediaEntry,
                    part: cn.elonzh.hanppie.robot.media.album.RobotMediaPart,
                    destination: kotlinx.io.Sink,
                    onProgress: (Long, Long) -> Unit,
                ) = Unit
            }
            model.robotAlbum.attach(failingService)
            try {
                setContent {
                    TestWorkbenchTheme {
                        RobotAlbumPage(model, Modifier.fillMaxSize().padding(16.dp), onBack = {})
                    }
                }
                waitUntil(timeoutMillis = 3_000) { onAllNodesWithTag("album-remote-retry").fetchSemanticsNodes().isNotEmpty() }
                onNodeWithText("无法读取 SD 卡媒体").assertIsDisplayed()
                onNodeWithTag("album-remote-retry").assertIsDisplayed().assertIsEnabled()
                snapshot("album-sd-error-phone", onNodeWithTag("robot-album-page"))
            } finally { model.close(); root.deleteRecursively(); Localization.initialize("zh", null) }
        }
}

private fun snapshot(name: String, node: SemanticsNodeInteraction) {
    val image = node.captureToImage()
    val pixels = IntArray(image.width * image.height); image.readPixels(pixels)
    val out = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_ARGB)
    out.setRGB(0, 0, image.width, image.height, pixels, 0, image.width)
    val file = File("build/reports/ui/$name.png").apply { parentFile.mkdirs() }
    ImageIO.write(out, "png", file)
}
