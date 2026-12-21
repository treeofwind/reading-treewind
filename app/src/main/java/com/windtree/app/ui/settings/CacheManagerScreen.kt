package com.windtree.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.windtree.app.data.local.entity.BookEntity
import com.windtree.app.data.local.entity.BookItemEntity
import com.windtree.app.data.model.CacheStatus
import com.windtree.app.data.repository.LibraryRepository
import com.windtree.app.player.AudioCacheManager
import com.windtree.app.ui.bookshelf.BookCover
import com.windtree.app.util.Formatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CacheManagerScreen(
    libraryRepository: LibraryRepository,
    cacheManager: AudioCacheManager,
    onBack: () -> Unit,
    onOpenAudioEpisode: (bookId: String, episodeIndex: Int) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val allBooks by libraryRepository.observeAllBooks().collectAsState(initial = emptyList())
    val managedItems by libraryRepository.observeManagedCacheItems().collectAsState(initial = emptyList())
    val downloadMap by cacheManager.downloadProgress.collectAsState()

    val bookMap = remember(allBooks) { allBooks.associateBy { it.id } }

    val downloadingItems = remember(managedItems, downloadMap) {
        managedItems.filter { it.cacheStatus == CacheStatus.DOWNLOADING.name || downloadMap.containsKey(it.id) }
    }
    val failedItems = remember(managedItems) {
        managedItems.filter { it.cacheStatus == CacheStatus.FAILED.name }
    }
    val cachedItems = remember(managedItems) {
        managedItems.filter { it.cacheStatus == CacheStatus.CACHED.name }
    }
    val cachedByBook = remember(cachedItems) {
        cachedItems.groupBy { it.bookId }
    }

    var audioBytes by remember { mutableLongStateOf(0L) }
    var tempCacheBytes by remember { mutableLongStateOf(0L) }
    var localBooksBytes by remember { mutableLongStateOf(0L) }
    var refreshKey by remember { mutableStateOf(0) }
    var showClearAllDialog by remember { mutableStateOf(false) }

    val expandedBooks = remember { mutableStateMapOf<String, Boolean>() }

    LaunchedEffect(cachedItems, refreshKey) {
        withContext(Dispatchers.IO) {
            audioBytes = cachedItems.sumOf { item ->
                item.localAudioPath?.let { File(it).takeIf { f -> f.exists() }?.length() } ?: 0L
            }
            tempCacheBytes = dirSizeBytes(context.cacheDir)
            localBooksBytes = dirSizeBytes(File(context.filesDir, "local_books"))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                title = { Text("缓存与存储管理") }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Storage Overview Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f))
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Storage, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("存储占用总览", style = MaterialTheme.typography.titleMedium)
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        StorageMetricRow("离线音频缓存（${cachedItems.size} 集）", Formatters.formatFileSize(audioBytes))
                        StorageMetricRow("本地导入电子书原文件", Formatters.formatFileSize(localBooksBytes))
                        StorageMetricRow("临时缓存（更新包 / 图片 / 切片）", Formatters.formatFileSize(tempCacheBytes))
                        Spacer(modifier = Modifier.height(12.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(onClick = {
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        context.cacheDir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
                                    }
                                    refreshKey++
                                    snackbarHostState.showSnackbar("已清理临时缓存")
                                }
                            }) {
                                Icon(Icons.Default.CleaningServices, null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("清理临时缓存", maxLines = 1, softWrap = false)
                            }
                            if (cachedItems.isNotEmpty()) {
                                Button(onClick = { showClearAllDialog = true }) {
                                    Icon(Icons.Default.DeleteSweep, null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("清空全部音频", maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                }
            }

            // 2. Active Downloads Section
            if (downloadingItems.isNotEmpty()) {
                item {
                    Text(
                        "正在下载（${downloadingItems.size}）",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                items(downloadingItems, key = { "dl_${it.id}" }) { item ->
                    val bookTitle = bookMap[item.bookId]?.title.orEmpty()
                    val prog = downloadMap[item.id] ?: 0.05f
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                "${item.itemIndex + 1}. ${item.title}",
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (bookTitle.isNotBlank()) {
                                Text(bookTitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { prog.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text("${(prog * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }

            // 3. Failed Downloads Section (Retryable)
            if (failedItems.isNotEmpty()) {
                item {
                    Text(
                        "下载失败（${failedItems.size}）",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                items(failedItems, key = { "fail_${it.id}" }) { item ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "${item.itemIndex + 1}. ${item.title}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    bookMap[item.bookId]?.title.orEmpty(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { cacheManager.enqueueDownload(item) }) {
                                Icon(Icons.Default.Refresh, contentDescription = "重试下载")
                            }
                            IconButton(onClick = {
                                scope.launch { cacheManager.removeCache(item) }
                            }) {
                                Icon(Icons.Default.Delete, contentDescription = "移除记录")
                            }
                        }
                    }
                }
            }

            // 4. Cached Audiobooks Grouped by Book
            item {
                Text(
                    "已缓存离线音频（${cachedByBook.size} 部作品）",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (cachedByBook.isEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "暂无离线音频缓存。在听书播放页点击「缓存」或选集目录「缓存后5集」即可下载到本地离线收听。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                cachedByBook.forEach { (bookId, episodes) ->
                    item(key = "book_cache_$bookId") {
                        val book = bookMap[bookId]
                        val expanded = expandedBooks[bookId] ?: false
                        val bookBytes = remember(episodes) {
                            episodes.sumOf { ep ->
                                ep.localAudioPath?.let { File(it).takeIf { f -> f.exists() }?.length() } ?: 0L
                            }
                        }
                        CachedBookGroupCard(
                            book = book,
                            bookId = bookId,
                            episodes = episodes,
                            totalBytes = bookBytes,
                            expanded = expanded,
                            onToggleExpand = { expandedBooks[bookId] = !expanded },
                            onPlayEpisode = { ep -> onOpenAudioEpisode(ep.bookId, ep.itemIndex) },
                            onDeleteEpisode = { ep ->
                                scope.launch {
                                    cacheManager.removeCache(ep)
                                    refreshKey++
                                    snackbarHostState.showSnackbar("已删除缓存：${ep.title}")
                                }
                            },
                            onClearBookCache = {
                                scope.launch {
                                    libraryRepository.clearBookCachedAudio(bookId)
                                    refreshKey++
                                    snackbarHostState.showSnackbar("已清空《${book?.title ?: "该作品"}》的离线缓存")
                                }
                            }
                        )
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(48.dp)) }
        }
    }

    if (showClearAllDialog) {
        AlertDialog(
            onDismissRequest = { showClearAllDialog = false },
            title = { Text("清空全部离线音频") },
            text = { Text("将删除所有已下载的离线音频文件（共 ${Formatters.formatFileSize(audioBytes)}），不会删除书架记录、播放进度或已转写的文字稿。") },
            confirmButton = {
                Button(onClick = {
                    showClearAllDialog = false
                    scope.launch {
                        libraryRepository.clearAllCachedAudio()
                        refreshKey++
                        snackbarHostState.showSnackbar("已清空全部离线音频缓存")
                    }
                }) { Text("确认清空") }
            },
            dismissButton = {
                TextButton(onClick = { showClearAllDialog = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun StorageMetricRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun CachedBookGroupCard(
    book: BookEntity?,
    bookId: String,
    episodes: List<BookItemEntity>,
    totalBytes: Long,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onPlayEpisode: (BookItemEntity) -> Unit,
    onDeleteEpisode: (BookItemEntity) -> Unit,
    onClearBookCache: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (book != null) {
                    BookCover(book = book, size = 52.dp)
                    Spacer(modifier = Modifier.width(12.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = book?.title ?: bookId,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "已缓存 ${episodes.size} 集 · ${Formatters.formatFileSize(totalBytes)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                TextButton(onClick = onClearBookCache) {
                    Text("清整本")
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "收起" else "展开"
                )
            }

            if (expanded) {
                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider()
                Spacer(modifier = Modifier.height(6.dp))
                episodes.forEach { ep ->
                    val epSize = remember(ep.localAudioPath) {
                        ep.localAudioPath?.let { File(it).takeIf { f -> f.exists() }?.length() } ?: 0L
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPlayEpisode(ep) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.PlayArrow,
                            contentDescription = "离线播放",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${ep.itemIndex + 1}. ${ep.title}",
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = Formatters.formatFileSize(epSize),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = { onDeleteEpisode(ep) },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "删除此集缓存", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

private fun dirSizeBytes(dir: File): Long {
    if (!dir.exists()) return 0L
    if (dir.isFile) return dir.length()
    var sum = 0L
    dir.listFiles()?.forEach { child ->
        sum += dirSizeBytes(child)
    }
    return sum
}
