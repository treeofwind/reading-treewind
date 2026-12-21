package com.windtree.app.ui.discover

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.windtree.app.data.bilibili.BilibiliApiClient
import com.windtree.app.data.bilibili.BilibiliSearchResult
import com.windtree.app.data.repository.LibraryRepository
import kotlinx.coroutines.launch

private val PRESET_KEYWORDS = listOf(
    "有声小说",
    "凡人修仙传 有声书",
    "三体 有声书",
    "鬼吹灯 有声小说",
    "评书 单田芳",
    "历史 有声书",
    "悬疑推理 有声剧"
)

private val SEARCH_ORDERS = listOf(
    "totalrank" to "综合排序",
    "click" to "最多播放",
    "pubdate" to "最新发布"
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DiscoverScreen(
    bilibiliApiClient: BilibiliApiClient,
    libraryRepository: LibraryRepository,
    sharedText: String? = null,
    onSharedTextConsumed: () -> Unit = {},
    onOpenAudioPlayer: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var linkInput by remember { mutableStateOf("") }
    var isImportingLink by remember { mutableStateOf(false) }

    var searchQuery by remember { mutableStateOf("") }
    var searchOrder by remember { mutableStateOf("totalrank") }
    var isSearching by remember { mutableStateOf(false) }
    var searchResults by remember { mutableStateOf<List<BilibiliSearchResult>>(emptyList()) }
    var importingBvid by remember { mutableStateOf<String?>(null) }
    var errorHint by remember { mutableStateOf<String?>(null) }

    fun importFromInput(raw: String, openImmediately: Boolean) {
        if (raw.isBlank() || isImportingLink) return
        scope.launch {
            isImportingLink = true
            errorHint = null
            runCatching {
                val parsed = bilibiliApiClient.resolveInputToBook(raw)
                libraryRepository.saveBookWithItems(parsed.book, parsed.items)
                parsed
            }.onSuccess { parsed ->
                linkInput = ""
                snackbarHostState.showSnackbar("已加入书架：${parsed.book.title}（共 ${parsed.items.size} 集）")
                if (openImmediately) {
                    onOpenAudioPlayer(parsed.book.id)
                }
            }.onFailure { err ->
                errorHint = err.message ?: "解析失败，请检查链接或网络"
            }
            isImportingLink = false
        }
    }

    fun executeSearch(keyword: String, order: String = searchOrder) {
        if (keyword.isBlank()) return
        searchQuery = keyword
        scope.launch {
            isSearching = true
            errorHint = null
            runCatching {
                bilibiliApiClient.searchAudiobooks(keyword = keyword, order = order, page = 1)
            }.onSuccess { list ->
                searchResults = list
                if (list.isEmpty()) {
                    errorHint = "未找到相关内容，可以换个关键词试试"
                }
            }.onFailure { err ->
                errorHint = err.message ?: "搜索失败，可在设置中填入 B站 Cookie 后重试"
            }
            isSearching = false
        }
    }

    // Automatically receive shared text from Bilibili App
    LaunchedEffect(sharedText) {
        if (!sharedText.isNullOrBlank()) {
            linkInput = sharedText
            onSharedTextConsumed()
            importFromInput(sharedText, openImmediately = true)
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = { TopAppBar(title = { Text("B站有声书发现") }) },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Direct URL / BV / Share Text Import Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Link, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("粘贴链接 / BV号 一键导入", style = MaterialTheme.typography.titleMedium)
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            "支持 B站 App 分享口令、b23.tv 短链、BV号、多P长视频与合集，自动拆集并记录进度",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = linkInput,
                            onValueChange = { linkInput = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("粘贴 B站链接、分享文案或 BV1xxxxxxxxxx") },
                            maxLines = 3,
                            shape = RoundedCornerShape(12.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { importFromInput(linkInput, openImmediately = true) },
                                enabled = !isImportingLink && linkInput.isNotBlank()
                            ) {
                                if (isImportingLink) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                }
                                Text("解析并立即收听")
                            }
                            OutlinedButton(
                                onClick = { importFromInput(linkInput, openImmediately = false) },
                                enabled = !isImportingLink && linkInput.isNotBlank()
                            ) {
                                Text("仅加入书架")
                            }
                        }
                    }
                }
            }

            // 2. Search Bar & Hot Keywords
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("搜索 B站有声书、小说名、评书...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = {
                            if (isSearching) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else if (searchQuery.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .padding(end = 6.dp)
                                        .clickable { executeSearch(searchQuery) }
                                ) {
                                    Text(
                                        "搜索",
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { executeSearch(searchQuery) })
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        PRESET_KEYWORDS.forEach { kw ->
                            AssistChip(
                                onClick = { executeSearch(kw) },
                                label = { Text(kw) }
                            )
                        }
                    }

                    if (searchResults.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            SEARCH_ORDERS.forEach { (key, label) ->
                                FilterChip(
                                    selected = searchOrder == key,
                                    onClick = {
                                        searchOrder = key
                                        executeSearch(searchQuery, key)
                                    },
                                    label = { Text(label, maxLines = 1, softWrap = false) }
                                )
                            }
                        }
                    }
                }
            }

            if (errorHint != null) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = errorHint!!,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            // 3. Search Results
            items(searchResults, key = { it.bvid }) { item ->
                val busy = importingBvid == item.bvid
                SearchResultCard(
                    item = item,
                    isImporting = busy,
                    onAddToShelf = { openNow ->
                        if (importingBvid != null) return@SearchResultCard
                        scope.launch {
                            importingBvid = item.bvid
                            runCatching {
                                val parsed = bilibiliApiClient.fetchVideoDetails(bvid = item.bvid)
                                libraryRepository.saveBookWithItems(parsed.book, parsed.items)
                                parsed
                            }.onSuccess { parsed ->
                                snackbarHostState.showSnackbar("已加入书架：${parsed.book.title}（${parsed.items.size}集）")
                                if (openNow) {
                                    onOpenAudioPlayer(parsed.book.id)
                                }
                            }.onFailure { err ->
                                snackbarHostState.showSnackbar("导入失败：${err.message}")
                            }
                            importingBvid = null
                        }
                    }
                )
            }

            item { Spacer(modifier = Modifier.height(72.dp)) }
        }
    }
}

@Composable
private fun SearchResultCard(
    item: BilibiliSearchResult,
    isImporting: Boolean,
    onAddToShelf: (openNow: Boolean) -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onAddToShelf(true) },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(width = 112.dp, height = 70.dp)
                    .clip(RoundedCornerShape(10.dp))
            ) {
                AsyncImage(
                    model = item.coverUrl,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                if (item.durationText.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp)
                    ) {
                        Text(
                            text = item.durationText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "UP: ${item.author} · ${formatPlayCount(item.playCount)}播放",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.clickable(enabled = !isImporting) { onAddToShelf(true) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isImporting) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.PlayArrow, null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                            }
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("收听", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.clickable(enabled = !isImporting) { onAddToShelf(false) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Add, null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(2.dp))
                            Text("加书架", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

private fun formatPlayCount(count: Long): String {
    return when {
        count >= 10_000 -> String.format("%.1f万", count / 10_000.0)
        else -> count.toString()
    }
}
