package cn.elonzh.hanppie.ui.robot.album

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.robot.media.album.RobotMediaEntry
import cn.elonzh.hanppie.ui.app.ConsoleController
import cn.elonzh.hanppie.ui.design.*
import cn.elonzh.hanppie.ui.i18n.DateTimeStyle
import cn.elonzh.hanppie.ui.i18n.formatLocalDateTime
import cn.elonzh.hanppie.ui.i18n.tr
import cn.elonzh.hanppie.ui.robot.device.ConnectionStatusChip
import cn.elonzh.hanppie.ui.robot.device.LocalConnectionMode
import cn.elonzh.hanppie.ui.robot.device.modeFor
import cn.elonzh.hanppie.ui.robot.files.formatRobotFileSize
import cn.elonzh.hanppie.ui.settings.CaptureStorage
import cn.elonzh.hanppie.ui.settings.ConnectionMode
import io.github.vinceglb.filekit.name
import io.github.vinceglb.filekit.path
import io.github.vinceglb.filekit.readBytes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.decodeToImageBitmap
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun RobotAlbumPage(
    model: ConsoleController,
    modifier: Modifier = Modifier,
    onBack: () -> Unit,
    onOpen: ((LocalRobotMedia) -> Unit)? = null,
    onExport: ((LocalRobotMedia) -> Unit)? = null,
    showBack: Boolean = true,
    onConnectionDetails: (() -> Unit)? = null,
) {
    val controller = model.robotAlbum
    val state by controller.state.collectAsState()
    val consoleState by model.state.collectAsState()
    val cameraState by model.robotCamera.state.collectAsState()
    val connectionPreferences by model.connectionPreferences.collectAsState()
    val connectionMode = connectionPreferences.modeFor(consoleState.connectedAddress)
        .takeIf { it != ConnectionMode.UNKNOWN } ?: LocalConnectionMode.current
    val localListState = rememberLazyListState()
    val remoteListState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(
        initialPage = if (model.mediaSettings.value.captureStorage != CaptureStorage.ROBOT_SD) 1 else 0,
    ) { 2 }
    val localTab = pagerState.currentPage == 1
    var selectedLocal by remember { mutableStateOf<LocalRobotMedia?>(null) }
    var remove by remember { mutableStateOf<LocalRobotMedia?>(null) }
    var selectingLocal by remember { mutableStateOf(false) }
    var selectedLocalPaths by remember { mutableStateOf(emptySet<String>()) }
    var removeBatch by remember { mutableStateOf<List<LocalRobotMedia>>(emptyList()) }
    val storageReady = cameraState.storage?.let { it.inserted && !it.formatting && !it.hasError } == true

    LaunchedEffect(state.connection) {
        if (state.connected) controller.refresh()
        controller.loadLocal()
    }
    LaunchedEffect(state.connection, storageReady) {
        if (state.connected && storageReady && !state.listed && !state.busy && !state.nativeBusy) {
            controller.refresh()
        }
    }
    LaunchedEffect(pagerState.currentPage, state.connected, storageReady) {
        if (pagerState.currentPage == 1) {
            controller.loadLocal()
        } else if (state.connected && !state.listed && !state.busy && !state.nativeBusy &&
            (cameraState.storage == null || storageReady)
        ) {
            controller.refresh()
        }
    }
    LaunchedEffect(localTab) {
        if (!localTab) {
            selectingLocal = false
            selectedLocalPaths = emptySet()
        }
    }
    LaunchedEffect(state.local) {
        val valid = state.local.mapTo(mutableSetOf()) { it.file.path }
        selectedLocalPaths = selectedLocalPaths.filterTo(mutableSetOf()) { it in valid }
        if (state.local.isEmpty()) selectingLocal = false
    }

    WorkbenchDialog(
        show = remove != null,
        onDismissRequest = { remove = null },
        title = tr(Res.string.album_remove_question),
        summary = tr(Res.string.album_remove_summary),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ remove = null }, Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text(tr(Res.string.cancel))
            }
            Button(
                onClick = {
                    val target = remove
                    target?.let(controller::removeLocal)
                    remove = null
                    if (selectedLocal == target) selectedLocal = null
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("album-remove-confirm"),
                colors = ButtonDefaults.buttonColors(
                    color = MiuixTheme.colorScheme.errorContainer,
                    contentColor = MiuixTheme.colorScheme.onErrorContainer,
                ),
            ) {
                Text(tr(Res.string.delete))
            }
        }
    }

    WorkbenchDialog(
        show = removeBatch.isNotEmpty(),
        onDismissRequest = { removeBatch = emptyList() },
        title = tr(Res.string.album_batch_remove_question, removeBatch.size),
        summary = tr(Res.string.album_batch_remove_summary),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ removeBatch = emptyList() }, Modifier.weight(1f).heightIn(min = 48.dp)) {
                Text(tr(Res.string.cancel))
            }
            Button(
                onClick = {
                    val targets = removeBatch
                    val targetPaths = targets.mapTo(mutableSetOf()) { it.file.path }
                    controller.removeLocalBatch(targets)
                    if (selectedLocal?.file?.path in targetPaths) selectedLocal = null
                    removeBatch = emptyList()
                    selectedLocalPaths = emptySet()
                    selectingLocal = false
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("album-batch-remove-confirm"),
                colors = ButtonDefaults.buttonColors(
                    color = MiuixTheme.colorScheme.errorContainer,
                    contentColor = MiuixTheme.colorScheme.onErrorContainer,
                ),
            ) {
                Text(tr(Res.string.delete))
            }
        }
    }

    LaunchedEffect(localTab, state.entries, state.local, state.selected) {
        snapshotFlow {
            if (localTab) localListState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String }
            else remoteListState.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? Long }
        }.distinctUntilChanged().collect { keys ->
            if (localTab) {
                controller.showRemotePreviews(emptyList())
                controller.showLocalPreviews(keys.filterIsInstance<String>())
            } else {
                controller.showLocalPreviews(emptyList())
                controller.showRemotePreviews(listOfNotNull(state.selected?.index) + keys.filterIsInstance<Long>())
            }
        }
    }

    DisposableEffect(controller) {
        onDispose {
            controller.showRemotePreviews(emptyList())
            controller.showLocalPreviews(emptyList())
        }
    }

    fun clearSelection() {
        if (localTab) selectedLocal = null else controller.deselect()
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val fontScale = LocalDensity.current.fontScale
        val wide = maxWidth >= 720.dp * fontScale
        val local = selectedLocal?.takeIf { it in state.local }
        val selected = if (localTab) local != null else state.selected != null
        val detailBackOnly = !wide && selected && !selectingLocal
        cn.elonzh.hanppie.ui.app.PlatformBackHandler(enabled = selectingLocal) {
            selectingLocal = false
            selectedLocalPaths = emptySet()
        }
        cn.elonzh.hanppie.ui.app.PlatformBackHandler(enabled = detailBackOnly, onBack = ::clearSelection)
        val topBarBack: (() -> Unit)? = when {
            detailBackOnly -> ::clearSelection
            showBack -> onBack
            else -> null
        }
        val topBarTitle = when {
            detailBackOnly && localTab && local != null -> localTitle(local)
            detailBackOnly && !localTab && state.selected != null -> remoteTitle(state.selected!!)
            else -> tr(Res.string.robot_album)
        }
        val tabLabels = listOf(tr(Res.string.album_onboard), tr(Res.string.album_downloaded))

        Column(Modifier.fillMaxSize().testTag("robot-album-page"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            WorkbenchTopBar(
                title = topBarTitle,
                compact = true,
                onBack = topBarBack,
                backLabel = tr(if (detailBackOnly) Res.string.album_back_to_list else Res.string.back),
                backTag = "album-back",
                actions = {
                    if (!detailBackOnly && onConnectionDetails != null) {
                        ConnectionStatusChip(consoleState, connectionMode = connectionMode, onClick = onConnectionDetails)
                    }
                },
            )

            Box(Modifier.weight(1f).fillMaxWidth()) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (wide || !selected) {
                        val listColumnWidth = if (wide) {
                            (304.dp * fontScale).coerceAtMost(this@BoxWithConstraints.maxWidth * 0.40f)
                        } else {
                            null
                        }
                        Column(
                            modifier = (if (listColumnWidth != null) Modifier.width(listColumnWidth) else Modifier.weight(1f))
                                .fillMaxHeight(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                WorkbenchSegmentedTabs(
                                    tabs = tabLabels,
                                    selectedIndex = pagerState.currentPage,
                                    onSelect = { index -> scope.launch { pagerState.animateScrollToPage(index) } },
                                    modifier = Modifier.weight(1f).testTag("album-tabs"),
                                    minTabWidth = 88.dp,
                                )
                                if (localTab && selectingLocal) {
                                    CompactTextPillButton(
                                        label = tr(Res.string.cancel),
                                        onClick = {
                                            selectingLocal = false
                                            selectedLocalPaths = emptySet()
                                        },
                                        tag = "album-batch-cancel",
                                    )
                                }
                            }
                            val pullRefreshTexts = listOf(
                                tr(Res.string.pull_to_refresh),
                                tr(Res.string.release_to_refresh),
                                tr(Res.string.refreshing),
                                tr(Res.string.refreshed),
                            )
                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier.weight(1f).fillMaxWidth().testTag("album-pager"),
                                userScrollEnabled = wide || !selected,
                            ) { page ->
                                val isLocalPage = page == 1
                                val pageRefreshing = if (isLocalPage) {
                                    state.localLoading && state.local.isNotEmpty()
                                } else {
                                    state.operation == AlbumOperation.REFRESH && state.entries.isNotEmpty()
                                }
                                val pullState = rememberPullToRefreshState()
                                PullToRefresh(
                                    isRefreshing = pageRefreshing,
                                    onRefresh = {
                                        if (isLocalPage) {
                                            if (!state.localLoading) controller.loadLocal()
                                        } else if (state.connected && !state.busy && !state.nativeBusy) {
                                            controller.refresh()
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                    pullToRefreshState = pullState,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    refreshTexts = pullRefreshTexts,
                                    refreshTextStyle = HanppieTheme.typography.caption.copy(
                                        fontWeight = FontWeight.Medium,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    ),
                                ) {
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize().then(
                                        if (page == pagerState.currentPage) Modifier.testTag("album-list") else Modifier,
                                    ),
                                    state = if (isLocalPage) localListState else remoteListState,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    contentPadding = PaddingValues(bottom = 8.dp),
                                ) {
                                    if (isLocalPage) {
                                        if (state.local.isEmpty()) item {
                                            when {
                                                state.localLoading -> Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.testTag("album-center-loading"),
                                                        size = 26.dp,
                                                        strokeWidth = 2.5.dp,
                                                    )
                                                }
                                                state.localLoadFailed -> AlbumEmptyState(
                                                    glyph = WorkbenchGlyph.MEDIA_LIBRARY,
                                                    message = tr(Res.string.album_local_failed),
                                                    modifier = Modifier.fillParentMaxSize(),
                                                    messageTag = "album-local-error",
                                                    actionLabel = tr(Res.string.album_retry),
                                                    actionTag = "album-local-retry",
                                                    onAction = controller::loadLocal,
                                                )
                                                state.localLoaded -> AlbumEmptyState(
                                                    glyph = WorkbenchGlyph.MEDIA_LIBRARY,
                                                    message = tr(Res.string.album_local_empty),
                                                    modifier = Modifier.fillParentMaxSize(),
                                                )
                                            }
                                        }
                                        items(state.local, key = { it.file.path }) { file ->
                                            val path = file.file.path
                                            val checked = path in selectedLocalPaths
                                            AlbumRow(
                                                title = localTitle(file),
                                                subtitle = creationTime(file),
                                                thumbnail = state.localThumbnails[path],
                                                video = file.content == MediaContent.VIDEO,
                                                selected = if (selectingLocal) checked else local == file,
                                                downloaded = false,
                                                selectionMode = selectingLocal,
                                                checked = checked,
                                                tag = "album-local-${file.file.hashCode()}",
                                                onClick = {
                                                    if (selectingLocal) {
                                                        selectedLocalPaths = if (checked) selectedLocalPaths - path else selectedLocalPaths + path
                                                    } else {
                                                        selectedLocal = file
                                                    }
                                                },
                                                onLongClick = {
                                                    selectingLocal = true
                                                    selectedLocalPaths = selectedLocalPaths + path
                                                },
                                            )
                                        }
                                    } else {
                                        if (!state.connected) item {
                                            AlbumEmptyState(
                                                glyph = WorkbenchGlyph.CONNECT,
                                                message = tr(Res.string.album_connect_first),
                                                modifier = Modifier.fillParentMaxSize(),
                                            )
                                        }
                                        else if (state.entries.isEmpty() && state.operation == AlbumOperation.REFRESH) item {
                                            Box(Modifier.fillParentMaxSize(), contentAlignment = Alignment.Center) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.testTag("album-center-loading"),
                                                    size = 26.dp,
                                                    strokeWidth = 2.5.dp,
                                                )
                                            }
                                        }
                                        else if (state.entries.isEmpty() && !state.busy) item {
                                            val storage = cameraState.storage
                                            when {
                                                storage != null && !storage.inserted -> AlbumEmptyState(
                                                    glyph = WorkbenchGlyph.MEDIA_LIBRARY,
                                                    message = tr(Res.string.camera_storage_absent),
                                                    modifier = Modifier.fillParentMaxSize(),
                                                )
                                                storage != null && storage.formatting -> AlbumEmptyState(
                                                    glyph = WorkbenchGlyph.MEDIA_LIBRARY,
                                                    message = tr(Res.string.camera_storage_formatting),
                                                    modifier = Modifier.fillParentMaxSize(),
                                                )
                                                storage != null && storage.hasError -> AlbumEmptyState(
                                                    glyph = WorkbenchGlyph.MEDIA_LIBRARY,
                                                    message = tr(Res.string.camera_storage_error),
                                                    modifier = Modifier.fillParentMaxSize(),
                                                )
                                                state.listed -> AlbumEmptyState(
                                                    glyph = WorkbenchGlyph.MEDIA_LIBRARY,
                                                    message = tr(Res.string.album_onboard_empty),
                                                    modifier = Modifier.fillParentMaxSize(),
                                                )
                                                else -> AlbumEmptyState(
                                                    glyph = WorkbenchGlyph.MEDIA_LIBRARY,
                                                    message = tr(Res.string.album_request_failed),
                                                    modifier = Modifier.fillParentMaxSize(),
                                                    actionLabel = tr(Res.string.album_retry),
                                                    actionTag = "album-remote-retry",
                                                    onAction = controller::refresh,
                                                )
                                            }
                                        }
                                        items(state.entries, key = { it.index }) { entry ->
                                            AlbumRow(
                                                title = remoteTitle(entry),
                                                subtitle = creationTime(entry),
                                                thumbnail = state.thumbnails[entry.index],
                                                video = entry.isVideo,
                                                selected = state.selected == entry,
                                                downloaded = entry.index in state.downloads,
                                                tag = "album-entry-${entry.index}",
                                                onClick = { controller.select(entry) },
                                            )
                                        }
                                    }
                                }
                                }
                            }
                            if (localTab && selectingLocal && state.local.isNotEmpty()) {
                                val allSelected = selectedLocalPaths.size == state.local.size
                                AlbumBatchBar(
                                    selectedCount = selectedLocalPaths.size,
                                    allSelected = allSelected,
                                    onToggleAll = {
                                        selectedLocalPaths = if (allSelected) {
                                            emptySet()
                                        } else {
                                            state.local.mapTo(mutableSetOf()) { it.file.path }
                                        }
                                    },
                                    onDelete = {
                                        removeBatch = state.local.filter { it.file.path in selectedLocalPaths }
                                    },
                                )
                            }
                        }
                    }

                    if (wide || selected) {
                        Box(Modifier.weight(1f).fillMaxHeight().testTag("album-detail")) {
                            when {
                                localTab && local != null -> LocalMediaDetailPane(
                                    file = local,
                                    onOpen = onOpen,
                                    onExport = onExport,
                                    onRemove = { remove = local },
                                )
                                !localTab && state.selected != null -> RemoteMediaDetailPane(
                                    entry = state.selected!!,
                                    state = state,
                                    onRetryThumbnail = { controller.thumbnail(state.selected!!) },
                                    onDownload = { controller.download(state.selected!!) },
                                    onOpen = onOpen,
                                    onExport = onExport,
                                    onRemoveLocal = { remove = it },
                                )
                                else -> Box(
                                    Modifier.fillMaxSize()
                                        .clip(HanppieTheme.shapes.card)
                                        .background(HanppieTheme.colors.stageWell)
                                        .border(1.dp, MiuixTheme.colorScheme.dividerLine.copy(alpha = 0.45f), HanppieTheme.shapes.card),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AlbumEmptyState(
                                        glyph = WorkbenchGlyph.MEDIA_LIBRARY,
                                        message = tr(Res.string.album_select_media),
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (state.operation == AlbumOperation.DOWNLOAD) {
                AlbumTransferCard(
                    title = state.entries.firstOrNull { it.index == state.transferring }?.let { remoteTitle(it) },
                    received = state.received,
                    total = state.total,
                    onCancel = controller::cancel,
                )
            }
        }

        val toastError = if (localTab) {
            state.localError
        } else {
            state.error?.takeUnless { state.entries.isEmpty() && !state.listed }
        }
        WorkbenchToast(toastError?.resolve(), controller::dismissError)
    }
}

@Composable
private fun RemoteMediaDetailPane(
    entry: RobotMediaEntry,
    state: RobotAlbumState,
    onRetryThumbnail: () -> Unit,
    onDownload: () -> Unit,
    onOpen: ((LocalRobotMedia) -> Unit)?,
    onExport: ((LocalRobotMedia) -> Unit)?,
    onRemoveLocal: (LocalRobotMedia) -> Unit,
) {
    val downloaded = state.downloads[entry.index]
    val thumbnail = state.thumbnails[entry.index]
    val mediaType = tr(
        when {
            entry.isPhoto -> Res.string.album_media_type_photo
            entry.isVideo -> Res.string.album_media_type_video
            else -> Res.string.album_media_type_file
        },
    )
    val metadataLine = "${creationTime(entry)} · ${formatRobotFileSize(entry.size)} · $mediaType"
    val downloadingThis = state.operation == AlbumOperation.DOWNLOAD && state.transferring == entry.index

    MediaDetailScaffold(
        preview = {
            MediaPreviewStage(Modifier.fillMaxSize().testTag("album-preview-area")) {
                when {
                    downloaded?.content in listOf(MediaContent.JPEG, MediaContent.PNG) -> {
                        LocalPhotoPreview(downloaded!!, Modifier.fillMaxSize().padding(12.dp))
                    }
                    downloaded?.content == MediaContent.VIDEO -> {
                        LocalMediaPlayback(downloaded, Modifier.fillMaxSize().padding(12.dp))
                    }
                    (!entry.isPhoto && !entry.isVideo) || thumbnail == MediaThumbnail.Unavailable -> {
                        AlbumEmptyState(
                            glyph = if (entry.isVideo) WorkbenchGlyph.VIDEO else WorkbenchGlyph.FILE,
                            message = tr(if (entry.isVideo) Res.string.album_video_preview else Res.string.album_file_preview),
                            modifier = Modifier.fillMaxSize().testTag("album-preview-download"),
                        )
                    }
                    else -> when (thumbnail) {
                        is MediaThumbnail.Ready -> RemoteThumbnailPreview(entry, thumbnail.image)
                        MediaThumbnail.Failed -> AlbumEmptyState(
                            glyph = WorkbenchGlyph.INFO,
                            message = tr(Res.string.album_thumbnail_failed),
                            modifier = Modifier.fillMaxSize(),
                            isError = true,
                            messageTag = "album-thumbnail-error",
                            actionLabel = tr(Res.string.album_retry),
                            actionTag = "album-thumbnail-retry",
                            actionEnabled = !state.busy,
                            onAction = onRetryThumbnail,
                        )
                        MediaThumbnail.Unavailable -> Unit
                        MediaThumbnail.Loading, null -> CircularProgressIndicator(
                            modifier = Modifier.testTag("album-preview-loading"),
                            size = 28.dp,
                            strokeWidth = 2.5.dp,
                        )
                    }
                }
            }
        },
        inspector = { compactSide ->
            MediaInspectorCard(
                title = remoteTitle(entry),
                metadata = metadataLine,
                metadataTag = if (downloaded == null) "album-file-size" else null,
                statusLabel = tr(if (downloaded != null) Res.string.album_saved_locally else Res.string.album_onboard),
                statusPositive = downloaded != null,
                statusTag = if (downloaded != null) "album-downloaded" else null,
                compactSide = compactSide,
            ) {
                if (downloaded == null) {
                    val downloadEnabled = state.connected && !state.busy
                    MediaActionButton(
                        label = tr(Res.string.album_download_original),
                        glyph = WorkbenchGlyph.DOWNLOAD,
                        onClick = onDownload,
                        enabled = downloadEnabled,
                        primary = true,
                        loading = downloadingThis,
                        tag = "album-download",
                    )
                } else {
                    MediaFileActions(
                        file = downloaded,
                        onOpen = onOpen,
                        onExport = onExport,
                        onRemove = { onRemoveLocal(downloaded) },
                        removeLabel = tr(Res.string.album_remove_downloaded),
                    )
                }
            }
        },
    )
}

@Composable
private fun LocalMediaDetailPane(
    file: LocalRobotMedia,
    onOpen: ((LocalRobotMedia) -> Unit)?,
    onExport: ((LocalRobotMedia) -> Unit)?,
    onRemove: () -> Unit,
) {
    val mediaType = tr(
        when (file.content) {
            MediaContent.JPEG, MediaContent.PNG -> Res.string.album_media_type_photo
            MediaContent.VIDEO -> Res.string.album_media_type_video
            MediaContent.UNKNOWN -> Res.string.album_media_type_file
        },
    )
    val metadataLine = "${creationTime(file)} · ${formatRobotFileSize(file.size)} · $mediaType"

    MediaDetailScaffold(
        preview = {
            MediaPreviewStage(Modifier.fillMaxSize()) {
                if (file.content == MediaContent.VIDEO) {
                    LocalMediaPlayback(file, Modifier.fillMaxSize().padding(12.dp))
                } else {
                    LocalPhotoPreview(file, Modifier.fillMaxSize().padding(12.dp))
                }
            }
        },
        inspector = { compactSide ->
            MediaInspectorCard(
                title = localTitle(file),
                metadata = metadataLine,
                metadataTag = null,
                statusLabel = tr(Res.string.album_downloaded),
                statusPositive = false,
                statusTag = null,
                compactSide = compactSide,
            ) {
                MediaFileActions(
                    file = file,
                    onOpen = onOpen,
                    onExport = onExport,
                    onRemove = onRemove,
                    removeLabel = tr(Res.string.album_remove_local),
                )
            }
        },
    )
}

@Composable
private fun MediaDetailScaffold(
    preview: @Composable () -> Unit,
    inspector: @Composable (compactSide: Boolean) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val fontScale = LocalDensity.current.fontScale
        val sideBySide = maxWidth >= 520.dp && maxHeight < 420.dp * fontScale
        if (sideBySide) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1.25f).fillMaxHeight()) { preview() }
                Box(
                    Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.TopStart,
                ) {
                    inspector(true)
                }
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1f).fillMaxWidth()) { preview() }
                inspector(false)
            }
        }
    }
}

@Composable
private fun MediaPreviewStage(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .clip(HanppieTheme.shapes.card)
            .background(HanppieTheme.colors.stageWell)
            .border(1.dp, MiuixTheme.colorScheme.dividerLine.copy(alpha = 0.45f), HanppieTheme.shapes.card),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

@Composable
private fun RemoteThumbnailPreview(entry: RobotMediaEntry, image: ImageBitmap) {
    val lowRes = image.width <= 320 || image.height <= 240
    val ratio = (image.width.toFloat() / image.height.coerceAtLeast(1).toFloat()).coerceIn(0.5f, 2.5f)
    Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
        Box(
            modifier = if (lowRes) {
                Modifier.widthIn(max = 360.dp).heightIn(max = 260.dp).clip(RoundedCornerShape(12.dp))
            } else {
                Modifier.fillMaxSize()
            },
            contentAlignment = Alignment.Center,
        ) {
            Image(
                bitmap = image,
                contentDescription = remoteTitle(entry),
                modifier = if (lowRes) {
                    Modifier.aspectRatio(ratio).testTag("album-thumbnail")
                } else {
                    Modifier.fillMaxSize().testTag("album-thumbnail")
                },
                contentScale = ContentScale.Fit,
            )
            if (entry.isVideo) {
                Box(
                    Modifier.size(48.dp)
                        .background(Color.Black.copy(alpha = 0.56f), CircleShape)
                        .border(1.5.dp, Color.White.copy(alpha = 0.75f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    WorkbenchIcon(WorkbenchGlyph.PLAY, Color.White, Modifier.size(22.dp))
                }
            }
        }
    }
}

@Composable
private fun MediaInspectorCard(
    title: String,
    metadata: String,
    metadataTag: String?,
    statusLabel: String,
    statusPositive: Boolean,
    statusTag: String?,
    compactSide: Boolean,
    actions: @Composable () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth(),
        insideMargin = PaddingValues(horizontal = if (compactSide) 12.dp else 14.dp, vertical = 10.dp),
        colors = CardDefaults.defaultColors(color = colors.surfaceContainer),
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = title,
                        modifier = Modifier.weight(1f),
                        style = HanppieTheme.typography.subPageTitleCompact,
                        color = colors.onSurface,
                        minLines = 1,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        modifier = Modifier
                            .then(if (statusTag != null) Modifier.testTag(statusTag) else Modifier)
                            .clip(HanppieTheme.shapes.pill)
                            .background(colors.surfaceContainerHigh)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            Modifier.size(6.dp).background(
                                if (statusPositive) HanppieTheme.colors.success else HanppieTheme.colors.neutralStatus,
                                CircleShape,
                            ),
                        )
                        Text(
                            text = statusLabel,
                            style = HanppieTheme.typography.caption,
                            fontWeight = if (statusPositive) FontWeight.Medium else FontWeight.Normal,
                            color = colors.onSurface,
                            maxLines = 1,
                        )
                    }
                }
                Text(
                    text = metadata,
                    modifier = if (metadataTag != null) Modifier.testTag(metadataTag) else Modifier,
                    style = HanppieTheme.typography.bodySecondary,
                    color = colors.onSurfaceVariantSummary,
                    minLines = 1,
                    maxLines = if (compactSide) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            actions()
        }
    }
}

@Composable
private fun AlbumTransferCard(
    title: String?,
    received: Long,
    total: Long,
    onCancel: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth().testTag("album-transfer"),
        insideMargin = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        colors = CardDefaults.defaultColors(color = colors.surfaceContainer),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(size = 20.dp, strokeWidth = 2.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                title?.let {
                    Text(
                        it,
                        style = HanppieTheme.typography.bodySecondary,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    tr(Res.string.album_download_progress, formatRobotFileSize(received), formatRobotFileSize(total)),
                    style = HanppieTheme.typography.caption,
                    color = colors.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (total > 0L) {
                    LinearProgressIndicator(
                        progress = (received.toFloat() / total.toFloat()).coerceIn(0f, 1f),
                        modifier = Modifier.fillMaxWidth().height(3.dp),
                    )
                }
            }
            WorkbenchIconButton(tr(Res.string.cancel), WorkbenchGlyph.STOP, onCancel, quiet = true, tag = "album-cancel")
        }
    }
}

@Composable
private fun AlbumEmptyState(
    glyph: WorkbenchGlyph,
    message: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
    messageTag: String? = null,
    actionLabel: String? = null,
    actionTag: String? = null,
    actionEnabled: Boolean = true,
    onAction: (() -> Unit)? = null,
) {
    val colors = MiuixTheme.colorScheme
    Box(modifier.padding(horizontal = 24.dp, vertical = 24.dp), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.widthIn(max = 300.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            WorkbenchIcon(
                glyph,
                if (isError) colors.error.copy(alpha = 0.8f) else colors.onSurfaceVariantSummary.copy(alpha = 0.65f),
                Modifier.size(28.dp),
            )
            Text(
                message,
                modifier = if (messageTag != null) Modifier.testTag(messageTag) else Modifier,
                style = HanppieTheme.typography.bodySecondary,
                color = colors.onSurfaceVariantSummary,
                textAlign = TextAlign.Center,
            )
            if (actionLabel != null && onAction != null) {
                MediaActionButton(
                    label = actionLabel,
                    glyph = WorkbenchGlyph.REFRESH,
                    onClick = onAction,
                    enabled = actionEnabled,
                    tag = actionTag ?: "album-empty-action",
                )
            }
        }
    }
}

@Composable
private fun AlbumBatchBar(
    selectedCount: Int,
    allSelected: Boolean,
    onToggleAll: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth().testTag("album-batch-bar"),
        colors = CardDefaults.defaultColors(color = colors.surfaceContainerHigh),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CompactTextPillButton(
                label = tr(if (allSelected) Res.string.album_batch_clear_all else Res.string.album_batch_select_all),
                onClick = onToggleAll,
                tag = "album-batch-select-all",
            )
            Text(
                text = tr(Res.string.album_batch_selected_count, selectedCount),
                modifier = Modifier.weight(1f),
                style = HanppieTheme.typography.caption,
                color = colors.onSurfaceVariantSummary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            MediaActionButton(
                label = tr(Res.string.delete),
                glyph = WorkbenchGlyph.DELETE,
                onClick = onDelete,
                enabled = selectedCount > 0,
                danger = true,
                tag = "album-batch-delete",
            )
        }
    }
}

@Composable
private fun CompactTextPillButton(
    label: String,
    onClick: () -> Unit,
    tag: String,
) {
    val colors = MiuixTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .heightIn(min = HanppieTheme.sizes.touchTarget)
            .testTag(tag)
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { role = Role.Button },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .heightIn(min = 36.dp)
                .clip(shape)
                .background(colors.surfaceContainer)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = HanppieTheme.typography.bodySecondary,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun AlbumRow(
    title: String,
    subtitle: String,
    thumbnail: MediaThumbnail?,
    video: Boolean,
    selected: Boolean,
    downloaded: Boolean,
    selectionMode: Boolean = false,
    checked: Boolean = false,
    tag: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val colors = MiuixTheme.colorScheme
    val thumbShape = RoundedCornerShape(10.dp)
    val rowClick = if (onLongClick != null) {
        Modifier.combinedClickable(role = Role.Button, onClick = onClick, onLongClick = onLongClick)
    } else {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    }
    Card(
        modifier = Modifier.fillMaxWidth()
            .testTag(tag)
            .semantics { this.selected = selected }
            .then(rowClick),
        colors = CardDefaults.defaultColors(
            color = if (selected) colors.primaryVariant else colors.surfaceContainer,
        ),
    ) {
        Row(
            Modifier.padding(10.dp).heightIn(min = 56.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (selectionMode) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (checked) colors.primary else Color.Transparent)
                        .border(
                            width = 1.5.dp,
                            color = if (checked) colors.primary else colors.onSurfaceVariantSummary.copy(alpha = 0.45f),
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (checked) {
                        WorkbenchIcon(WorkbenchGlyph.CHECK, colors.onPrimary, Modifier.size(13.dp))
                    }
                }
            }
            Box(
                Modifier.size(56.dp)
                    .clip(thumbShape)
                    .background(HanppieTheme.colors.stageWell),
                contentAlignment = Alignment.Center,
            ) {
                when (thumbnail) {
                    is MediaThumbnail.Ready -> Image(
                        thumbnail.image,
                        null,
                        Modifier.fillMaxSize().testTag("$tag-thumbnail"),
                        contentScale = ContentScale.Crop,
                    )
                    MediaThumbnail.Loading -> CircularProgressIndicator(
                        modifier = Modifier.testTag("$tag-loading"),
                        size = 20.dp,
                        strokeWidth = 2.dp,
                    )
                    else -> WorkbenchIcon(
                        if (video) WorkbenchGlyph.VIDEO else WorkbenchGlyph.FILE,
                        colors.onSurfaceVariantSummary,
                        Modifier.size(26.dp),
                    )
                }
                if (video && thumbnail is MediaThumbnail.Ready) {
                    Box(
                        Modifier.align(Alignment.BottomEnd)
                            .padding(3.dp)
                            .size(20.dp)
                            .background(Color.Black.copy(alpha = 0.65f), CircleShape)
                            .testTag("$tag-video"),
                        contentAlignment = Alignment.Center,
                    ) {
                        WorkbenchIcon(WorkbenchGlyph.PLAY, Color.White, Modifier.size(11.dp))
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = title,
                        modifier = Modifier.weight(1f),
                        style = HanppieTheme.typography.body,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) colors.onPrimaryVariant else colors.onSurface,
                        minLines = 1,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (downloaded) {
                        Box(
                            Modifier.padding(top = 6.dp)
                                .size(7.dp)
                                .background(HanppieTheme.colors.success, CircleShape),
                        )
                    }
                }
                Text(
                    text = subtitle,
                    style = HanppieTheme.typography.caption,
                    color = if (selected) colors.onPrimaryVariant.copy(alpha = 0.85f) else colors.onSurfaceVariantSummary,
                    minLines = 1,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun LocalPhotoPreview(file: LocalRobotMedia, modifier: Modifier) = key(file) {
    val photo = file.content in listOf(MediaContent.JPEG, MediaContent.PNG)
    val preview by produceState<Result<ImageBitmap>?>(null) {
        if (photo) value = withContext(Dispatchers.IO) {
            try {
                check(file.size <= 32L * 1024 * 1024)
                Result.success(file.file.readBytes().decodeToImageBitmap())
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Result.failure(error)
            }
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        preview?.getOrNull()?.let {
            Image(
                it,
                localTitle(file),
                Modifier.fillMaxSize().testTag("album-local-preview"),
                contentScale = ContentScale.Fit,
            )
        }
        if (photo && preview == null) CircularProgressIndicator(size = 28.dp, strokeWidth = 2.5.dp)
        else if (photo && preview?.isFailure == true) AlbumEmptyState(
            glyph = WorkbenchGlyph.INFO,
            message = tr(Res.string.album_preview_failed),
            isError = true,
        )
        else if (!photo) AlbumEmptyState(
            glyph = WorkbenchGlyph.FILE,
            message = tr(Res.string.album_media_type_file),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MediaFileActions(
    file: LocalRobotMedia,
    onOpen: ((LocalRobotMedia) -> Unit)?,
    onExport: ((LocalRobotMedia) -> Unit)?,
    onRemove: (() -> Unit)? = null,
    removeLabel: String = tr(Res.string.album_remove_local),
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (file.content != MediaContent.VIDEO) {
            MediaActionButton(
                label = tr(Res.string.album_open),
                glyph = WorkbenchGlyph.OPEN,
                onClick = { onOpen?.invoke(file) },
                enabled = onOpen != null,
                primary = true,
                tag = "album-open",
            )
        }
        MediaActionButton(
            label = tr(Res.string.album_export),
            glyph = WorkbenchGlyph.EXPORT,
            onClick = { onExport?.invoke(file) },
            enabled = onExport != null,
            tag = "album-export",
        )
        if (onRemove != null) {
            MediaActionButton(
                label = removeLabel,
                glyph = WorkbenchGlyph.DELETE,
                onClick = onRemove,
                danger = true,
                tag = "album-remove",
            )
        }
    }
}

/** Compact 36dp visual action pill inside a 48dp touch target, matching DESIGN.md button ergonomics. */
@Composable
private fun MediaActionButton(
    label: String,
    glyph: WorkbenchGlyph,
    onClick: () -> Unit,
    enabled: Boolean = true,
    primary: Boolean = false,
    danger: Boolean = false,
    loading: Boolean = false,
    tag: String,
) {
    val colors = MiuixTheme.colorScheme
    val background = when {
        danger -> colors.errorContainer
        primary -> colors.primary
        else -> colors.surfaceContainerHigh
    }.copy(alpha = if (enabled) 1f else 0.42f)
    val ink = when {
        danger -> colors.onErrorContainer
        primary -> colors.onPrimary
        else -> colors.onSurface
    }.copy(alpha = if (enabled) 1f else 0.45f)
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .heightIn(min = HanppieTheme.sizes.touchTarget)
            .testTag(tag)
            .clip(shape)
            .then(if (enabled) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                if (!enabled) disabled()
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 36.dp)
                .clip(shape)
                .background(background)
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (loading) {
                CircularProgressIndicator(size = 15.dp, strokeWidth = 2.dp)
            } else {
                WorkbenchIcon(glyph, ink, Modifier.size(16.dp))
            }
            Text(
                text = label,
                style = HanppieTheme.typography.bodySecondary,
                fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium,
                color = ink,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun remoteTitle(entry: RobotMediaEntry) = tr(
    when {
        entry.isPhoto -> Res.string.album_photo_name
        entry.isVideo -> Res.string.album_video_name
        else -> Res.string.album_media_name
    },
    entry.index,
)

private fun localTitle(file: LocalRobotMedia) = file.file.name

@Composable
private fun creationTime(file: LocalRobotMedia): String = file.createdAt?.let {
    tr(Res.string.media_created_at, formatLocalDateTime(it, DateTimeStyle.SHORT))
} ?: tr(Res.string.media_creation_unknown)

@Composable
private fun creationTime(entry: RobotMediaEntry): String = entry.createdAt?.let { date ->
    fun Int.two() = toString().padStart(2, '0')
    tr(
        Res.string.media_created_at,
        "${date.year}-${date.month.two()}-${date.day.two()} ${date.hour.two()}:${date.minute.two()}:${date.second.two()}",
    )
} ?: tr(Res.string.media_creation_unknown)
