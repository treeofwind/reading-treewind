package com.windtree.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.windtree.app.data.local.AppSettings
import com.windtree.app.data.local.SettingsRepository
import com.windtree.app.data.local.entity.BookItemEntity
import com.windtree.app.data.local.entity.BookmarkEntity
import com.windtree.app.data.model.CacheStatus
import com.windtree.app.data.repository.LibraryRepository
import com.windtree.app.player.AudioCacheManager
import com.windtree.app.player.AudioPlayerController
import com.windtree.app.util.Formatters
import kotlinx.coroutines.launch
import java.util.Locale

private val SPEED_PRESETS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f)
private val SLEEP_PRESETS = listOf(15, 30, 45, 60, 90)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AudioPlayerScreen(
    bookId: String,
    initialEpisodeIndex: Int? = null,
    initialPositionMs: Long? = null,
    playerController: AudioPlayerController,
    cacheManager: AudioCacheManager,
    libraryRepository: LibraryRepository,
    settingsRepository: SettingsRepository,
    onBack: () -> Unit,
    onOpenCacheManager: () -> Unit = {},
    transcriptPanel: (@Composable (item: BookItemEntity, currentPositionMs: Long, onSeekTo: (Long) -> Unit) -> Unit)? = null
) {
    val playerState by playerController.state.collectAsState()
    val downloadMap by cacheManager.downloadProgress.collectAsState()
    val settings by settingsRepository.settingsFlow.collectAsState(initial = AppSettings())
    val dbItems by libraryRepository.observeBookItems(bookId).collectAsState(initial = emptyList())
    val bookmarks by libraryRepository.observeBookmarks(bookId).collectAsState(initial = emptyList())

    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var showNovelMode by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showSleepSheet by remember { mutableStateOf(false) }
    var showEpisodesSheet by remember { mutableStateOf(false) }
    var showBookmarksSheet by remember { mutableStateOf(false) }
    var showAddBookmarkDialog by remember { mutableStateOf(false) }
    var showSkipDialog by remember { mutableStateOf(false) }

    LaunchedEffect(bookId, initialEpisodeIndex, initialPositionMs) {
        playerController.openAndPlayBook(
            bookId = bookId,
            episodeIndex = initialEpisodeIndex,
            startPositionMs = initialPositionMs,
            autoPlay = true
        )
    }

    // Keep live episode metadata (like cacheStatus / transcriptStatus) synced from Room
    val activeItem = remember(dbItems, playerState.currentIndex, playerState.currentItem) {
        dbItems.getOrNull(playerState.currentIndex) ?: playerState.currentItem
    }
    val book = playerState.book

    var isDraggingSlider by remember { mutableStateOf(false) }
    var sliderDragPos by remember { mutableFloatStateOf(0f) }

    val displayPositionMs = if (isDraggingSlider) sliderDragPos.toLong() else playerState.positionMs
    val totalDurationMs = playerState.durationMs.coerceAtLeast(1L)

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                title = {
                    Column {
                        Text(
                            text = book?.title ?: "风树听书",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (activeItem != null) {
                            Text(
                                text = "第${playerState.currentIndex + 1}/${(dbItems.size).coerceAtLeast(1)}集 · ${book?.author.orEmpty()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    // Toggle Cover <-> Synchronized Novel/Transcript Mode
                    FilterChip(
                        selected = showNovelMode,
                        onClick = { showNovelMode = !showNovelMode },
                        label = { Text(if (showNovelMode) "听书封面" else "同步小说") },
                        leadingIcon = {
                            Icon(
                                imageVector = if (showNovelMode) Icons.Default.Headphones else Icons.AutoMirrored.Filled.MenuBook,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        modifier = Modifier.padding(end = 4.dp)
                    )
                    IconButton(onClick = { showSkipDialog = true }) {
                        Icon(Icons.Default.FastForward, contentDescription = "跳过片头片尾")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Main center area: Either Cover View OR Synchronized Novel Transcript View
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                if (showNovelMode && activeItem != null) {
                    if (transcriptPanel != null) {
                        transcriptPanel(activeItem, playerState.positionMs) { targetMs ->
                            playerController.seekTo(targetMs)
                        }
                    } else {
                        Text("同步文字模块加载中...", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Card(
                            shape = RoundedCornerShape(24.dp),
                            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                            modifier = Modifier
                                .fillMaxWidth(0.72f)
                                .aspectRatio(1f)
                        ) {
                            if (!book?.coverUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = book!!.coverUrl,
                                    contentDescription = book.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.Headphones,
                                        contentDescription = null,
                                        modifier = Modifier.size(72.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(22.dp))
                        Text(
                            text = activeItem?.title ?: "加载中...",
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(6.dp))

                        // Status badges: Sleep Timer / Skip Intro / Offline Cache
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (activeItem?.cacheStatus == CacheStatus.CACHED.name) {
                                StatusPill("离线已缓存")
                            }
                            if (playerState.sleepAfterCurrentEpisode) {
                                StatusPill("播完本集停止")
                            } else if (playerState.sleepTimerRemainingMs != null) {
                                StatusPill("定时 ${Formatters.formatDuration(playerState.sleepTimerRemainingMs!!)}")
                            }
                            if ((book?.skipIntroSec ?: 0) > 0 || (book?.skipOutroSec ?: 0) > 0) {
                                StatusPill("跳过片头${book?.skipIntroSec}s/片尾${book?.skipOutroSec}s")
                            }
                        }
                    }
                }
            }

            if (playerState.errorMessage != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                ) {
                    Text(
                        text = playerState.errorMessage!!,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            // Progress Slider
            Slider(
                value = displayPositionMs.toFloat().coerceIn(0f, totalDurationMs.toFloat()),
                onValueChange = {
                    isDraggingSlider = true
                    sliderDragPos = it
                },
                onValueChangeFinished = {
                    isDraggingSlider = false
                    playerController.seekTo(sliderDragPos.toLong())
                },
                valueRange = 0f..totalDurationMs.toFloat(),
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = Formatters.formatDuration(displayPositionMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = Formatters.formatDuration(playerState.durationMs),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Primary Playback Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { playerController.previousEpisode() },
                    enabled = playerState.currentIndex > 0
                ) {
                    Icon(Icons.Default.SkipPrevious, contentDescription = "上一集", modifier = Modifier.size(30.dp))
                }
                IconButton(onClick = { playerController.seekRelative(-settings.seekBackwardSec * 1000L) }) {
                    Icon(Icons.Default.Replay10, contentDescription = "快退", modifier = Modifier.size(30.dp))
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .clickable { playerController.togglePlayPause() }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (playerState.isLoadingStream || playerState.isBuffering) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(28.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 3.dp
                            )
                        } else {
                            Icon(
                                imageVector = if (playerState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (playerState.isPlaying) "暂停" else "播放",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }
                }
                IconButton(onClick = { playerController.seekRelative(settings.seekForwardSec * 1000L) }) {
                    Icon(Icons.Default.Forward10, contentDescription = "快进", modifier = Modifier.size(30.dp))
                }
                IconButton(
                    onClick = { playerController.nextEpisode() },
                    enabled = playerState.currentIndex + 1 < dbItems.size
                ) {
                    Icon(Icons.Default.SkipNext, contentDescription = "下一集", modifier = Modifier.size(30.dp))
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Secondary Audiobook Action Toolbar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                PlayerToolAction(
                    icon = Icons.Default.Speed,
                    label = "${String.format(Locale.US, "%.2g", playerState.playbackSpeed)}x",
                    onClick = { showSpeedSheet = true }
                )
                PlayerToolAction(
                    icon = Icons.Default.Timer,
                    label = when {
                        playerState.sleepAfterCurrentEpisode -> "本集停"
                        playerState.sleepTimerRemainingMs != null -> "${(playerState.sleepTimerRemainingMs!! / 60_000L) + 1}分"
                        else -> "定时"
                    },
                    onClick = { showSleepSheet = true }
                )
                PlayerToolAction(
                    icon = Icons.Default.BookmarkAdd,
                    label = "打点",
                    onClick = { showAddBookmarkDialog = true }
                )
                PlayerToolAction(
                    icon = Icons.Default.Bookmarks,
                    label = "书签(${bookmarks.size})",
                    onClick = { showBookmarksSheet = true }
                )
                val isCached = activeItem?.cacheStatus == CacheStatus.CACHED.name
                val dlProgress = activeItem?.let { downloadMap[it.id] }
                PlayerToolAction(
                    icon = if (isCached) Icons.Default.DownloadDone else Icons.Default.Download,
                    label = when {
                        dlProgress != null -> "${(dlProgress * 100).toInt()}%"
                        isCached -> "已缓存"
                        else -> "缓存"
                    },
                    onClick = {
                        val item = activeItem ?: return@PlayerToolAction
                        if (isCached) {
                            scope.launch { snackbarHostState.showSnackbar("当前分集已缓存在本地，可离线收听") }
                        } else {
                            cacheManager.enqueueDownload(item)
                            scope.launch { snackbarHostState.showSnackbar("开始缓存：${item.title}") }
                        }
                    }
                )
                PlayerToolAction(
                    icon = Icons.AutoMirrored.Filled.QueueMusic,
                    label = "选集",
                    onClick = { showEpisodesSheet = true }
                )
            }
        }
    }

    // --- Speed BottomSheet ---
    if (showSpeedSheet) {
        ModalBottomSheet(onDismissRequest = { showSpeedSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Text(
                    "播放倍速：${String.format(Locale.US, "%.2fx", playerState.playbackSpeed)}",
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.height(10.dp))
                Slider(
                    value = playerState.playbackSpeed,
                    onValueChange = { playerController.setPlaybackSpeed(it) },
                    valueRange = 0.5f..3.0f
                )
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SPEED_PRESETS.forEach { spd ->
                        FilterChip(
                            selected = kotlin.math.abs(playerState.playbackSpeed - spd) < 0.04f,
                            onClick = { playerController.setPlaybackSpeed(spd) },
                            label = { Text("${spd}x", maxLines = 1, softWrap = false) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    // --- Sleep Timer BottomSheet ---
    if (showSleepSheet) {
        var customMinutesInput by remember { mutableStateOf("") }
        ModalBottomSheet(onDismissRequest = { showSleepSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("定时关闭", style = MaterialTheme.typography.titleMedium)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = playerState.sleepTimerRemainingMs == null && !playerState.sleepAfterCurrentEpisode,
                        onClick = {
                            playerController.setSleepTimerMinutes(0)
                            showSleepSheet = false
                        },
                        label = { Text("关闭定时", maxLines = 1, softWrap = false) }
                    )
                    FilterChip(
                        selected = playerState.sleepAfterCurrentEpisode,
                        onClick = {
                            playerController.setSleepAfterCurrentEpisode(true)
                            showSleepSheet = false
                        },
                        label = { Text("播完本集停止", maxLines = 1, softWrap = false) }
                    )
                    SLEEP_PRESETS.forEach { mins ->
                        FilterChip(
                            selected = false,
                            onClick = {
                                playerController.setSleepTimerMinutes(mins)
                                showSleepSheet = false
                            },
                            label = { Text("${mins}分钟", maxLines = 1, softWrap = false) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = customMinutesInput,
                        onValueChange = { s -> customMinutesInput = s.filter { it.isDigit() }.take(3) },
                        placeholder = { Text("自定义分钟（如 25）") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    )
                    Button(
                        enabled = (customMinutesInput.toIntOrNull() ?: 0) > 0,
                        onClick = {
                            val mins = customMinutesInput.toIntOrNull() ?: return@Button
                            playerController.setSleepTimerMinutes(mins)
                            showSleepSheet = false
                        }
                    ) {
                        Text("确定")
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    // --- Episodes BottomSheet ---
    if (showEpisodesSheet) {
        var reversed by remember { mutableStateOf(false) }
        var filterEp by remember { mutableStateOf("") }
        val shownItems = remember(dbItems, reversed, filterEp) {
            val base = if (filterEp.isBlank()) dbItems else dbItems.filter {
                it.title.contains(filterEp, ignoreCase = true) || "${it.itemIndex + 1}".contains(filterEp)
            }
            if (reversed) base.reversed() else base
        }

        val epListState = rememberLazyListState(
            initialFirstVisibleItemIndex = (playerState.currentIndex - 2).coerceAtLeast(0)
        )

        ModalBottomSheet(onDismissRequest = { showEpisodesSheet = false }) {
            Column(
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("选集目录（共 ${dbItems.size} 集）", style = MaterialTheme.typography.titleMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = {
                            val nextFive = dbItems.drop(playerState.currentIndex).take(5)
                            cacheManager.enqueueBatchDownload(nextFive)
                            scope.launch { snackbarHostState.showSnackbar("已加入后续 ${nextFive.size} 集离线缓存队列") }
                        }) {
                            Text("缓存后5集")
                        }
                        TextButton(onClick = {
                            showEpisodesSheet = false
                            onOpenCacheManager()
                        }) {
                            Text("缓存管理")
                        }
                        IconButton(onClick = { reversed = !reversed }) {
                            Icon(Icons.Default.SwapVert, contentDescription = "正序/倒序")
                        }
                    }
                }
                OutlinedTextField(
                    value = filterEp,
                    onValueChange = { filterEp = it },
                    placeholder = { Text("搜索集数或标题...") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                LazyColumn(
                    state = epListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(400.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(shownItems, key = { it.id }) { ep ->
                        val isCurrent = ep.itemIndex == playerState.currentIndex
                        val dlProg = downloadMap[ep.id]
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    playerController.playEpisode(ep.itemIndex)
                                    showEpisodesSheet = false
                                }
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "${ep.itemIndex + 1}. ${ep.title}",
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (ep.isFinished) {
                                        Icon(
                                            Icons.Default.CheckCircle,
                                            contentDescription = "已听完",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }
                                    if (ep.cacheStatus == CacheStatus.CACHED.name) {
                                        Icon(
                                            Icons.Default.DownloadDone,
                                            contentDescription = "已缓存",
                                            tint = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    } else if (dlProg != null) {
                                        Text("${(dlProg * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                                    } else {
                                        IconButton(
                                            onClick = { cacheManager.enqueueDownload(ep) },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(Icons.Default.Download, contentDescription = "缓存本集", modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(3.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = if (ep.lastPositionMs > 0L) "上次听到 ${Formatters.formatDuration(ep.lastPositionMs)}" else "未播放",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = Formatters.formatDuration(ep.durationMs),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (ep.durationMs > 0L && ep.lastPositionMs > 0L) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                    LinearProgressIndicator(
                                        progress = { (ep.lastPositionMs.toFloat() / ep.durationMs.toFloat()).coerceIn(0f, 1f) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(3.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // --- Add Bookmark Dialog ---
    if (showAddBookmarkDialog && activeItem != null) {
        var noteText by remember { mutableStateOf("") }
        val snapPos = playerState.positionMs
        AlertDialog(
            onDismissRequest = { showAddBookmarkDialog = false },
            title = { Text("添加时间点书签") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "位置：第${activeItem.itemIndex + 1}集 · ${Formatters.formatDuration(snapPos)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        label = { Text("备注（可选）") },
                        placeholder = { Text("例如：精彩伏笔 / 重要情节") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    showAddBookmarkDialog = false
                    scope.launch {
                        libraryRepository.addBookmark(
                            bookId = bookId,
                            itemId = activeItem.id,
                            itemIndex = activeItem.itemIndex,
                            itemTitle = activeItem.title,
                            positionMs = snapPos,
                            excerpt = "音频时间点 ${Formatters.formatDuration(snapPos)}",
                            note = noteText.trim()
                        )
                        snackbarHostState.showSnackbar("已保存书签")
                    }
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showAddBookmarkDialog = false }) { Text("取消") }
            }
        )
    }

    // --- Bookmarks Sheet ---
    if (showBookmarksSheet) {
        ModalBottomSheet(onDismissRequest = { showBookmarksSheet = false }) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("听书书签（${bookmarks.size}）", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(10.dp))
                if (bookmarks.isEmpty()) {
                    Text(
                        "暂无书签，收听时可点击「打点」随时记录精彩位置",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(340.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(bookmarks, key = { it.id }) { bm: BookmarkEntity ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showBookmarksSheet = false
                                        playerController.playEpisode(bm.itemIndex, bm.positionMs)
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "第${bm.itemIndex + 1}集 · ${Formatters.formatDuration(bm.positionMs)}",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(bm.itemTitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (bm.note.isNotBlank()) {
                                            Text(bm.note, style = MaterialTheme.typography.bodyMedium)
                                        }
                                    }
                                    IconButton(onClick = {
                                        scope.launch { libraryRepository.deleteBookmark(bm.id) }
                                    }) {
                                        Icon(Icons.Default.Delete, contentDescription = "删除")
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    // --- Skip Intro / Outro Dialog ---
    if (showSkipDialog && book != null) {
        var introSec by remember(book.skipIntroSec) { mutableIntStateOf(book.skipIntroSec) }
        var outroSec by remember(book.skipOutroSec) { mutableIntStateOf(book.skipOutroSec) }
        AlertDialog(
            onDismissRequest = { showSkipDialog = false },
            title = { Text("跳过片头 / 片尾") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("仅对当前作品《${book.title}》生效", style = MaterialTheme.typography.bodySmall)
                    Text("跳过片头：${introSec} 秒")
                    Slider(
                        value = introSec.toFloat(),
                        onValueChange = { introSec = it.toInt() },
                        valueRange = 0f..180f
                    )
                    Text("跳过片尾：${outroSec} 秒")
                    Slider(
                        value = outroSec.toFloat(),
                        onValueChange = { outroSec = it.toInt() },
                        valueRange = 0f..180f
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    playerController.updateSkipSettings(introSec, outroSec)
                    showSkipDialog = false
                }) { Text("保存") }
            },
            dismissButton = {
                OutlinedButton(onClick = {
                    introSec = 0
                    outroSec = 0
                    playerController.updateSkipSettings(0, 0)
                    showSkipDialog = false
                }) { Text("重置") }
            }
        )
    }
}

@Composable
private fun StatusPill(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(99.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun PlayerToolAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp)
    ) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(22.dp))
        Spacer(modifier = Modifier.height(3.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
    }
}
