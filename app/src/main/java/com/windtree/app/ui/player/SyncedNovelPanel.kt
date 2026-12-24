package com.windtree.app.ui.player

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.windtree.app.asr.TranscriptFormatter
import com.windtree.app.asr.TranscriptManager
import com.windtree.app.data.local.entity.BookItemEntity
import com.windtree.app.data.repository.LibraryRepository
import com.windtree.app.util.Formatters
import kotlinx.coroutines.launch

@Composable
fun SyncedNovelPanel(
    item: BookItemEntity,
    currentPositionMs: Long,
    libraryRepository: LibraryRepository,
    transcriptManager: TranscriptManager,
    onSeekTo: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    onShowToast: (String) -> Unit
) {
    val segments by libraryRepository.observeTranscript(item.id).collectAsState(initial = emptyList())
    val progressMap by transcriptManager.progressMap.collectAsState()
    val jobProgress = progressMap[item.id]

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var autoFollow by remember { mutableStateOf(true) }
    var fontSizeSp by remember { mutableFloatStateOf(17.5f) }
    var showImportDialog by remember { mutableStateOf(false) }

    val activeIndex = remember(segments, currentPositionMs) {
        TranscriptFormatter.findActiveSegmentIndex(segments, currentPositionMs)
    }

    // Only pause auto-follow when the USER physically drags the list (not during programmatic auto-scroll!)
    val isUserDragging by listState.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(isUserDragging) {
        if (isUserDragging && autoFollow) {
            autoFollow = false
        }
    }

    // Auto-scroll to active spoken sentence (instant jump on far seek/open, smooth animate on step advance)
    LaunchedEffect(item.id, segments.size, activeIndex, autoFollow) {
        if (autoFollow && activeIndex in segments.indices && !isUserDragging) {
            // LazyColumn item 0 is the header, so segment `activeIndex` is at layout index `activeIndex + 1`.
            // Scrolling to `activeIndex` keeps 1 sentence of context above the active highlighted sentence.
            val target = activeIndex.coerceAtLeast(0)
            val distance = kotlin.math.abs(listState.firstVisibleItemIndex - target)
            if (distance > 12) {
                listState.scrollToItem(target)
            } else {
                listState.animateScrollToItem(target)
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Mini novel control bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = autoFollow,
                    onClick = { autoFollow = !autoFollow },
                    label = { Text(if (autoFollow) "跟随中" else "自由阅读", style = MaterialTheme.typography.labelSmall) }
                )
                TextButton(
                    onClick = { fontSizeSp = (fontSizeSp - 1.5f).coerceAtLeast(14f) },
                    contentPadding = PaddingValues(horizontal = 6.dp)
                ) { Text("A-") }
                TextButton(
                    onClick = { fontSizeSp = (fontSizeSp + 1.5f).coerceAtMost(26f) },
                    contentPadding = PaddingValues(horizontal = 6.dp)
                ) { Text("A+") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (segments.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            val novelText = TranscriptFormatter.exportAsNovelText(item.title, segments)
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText(item.title, novelText))
                            onShowToast("已复制整集小说文字到剪贴板")
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "复制全文", modifier = Modifier.size(18.dp))
                    }
                    IconButton(
                        onClick = { transcriptManager.startTranscription(item, forceRetranscribe = true) },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "重新转写", modifier = Modifier.size(18.dp))
                    }
                }
                IconButton(
                    onClick = { showImportDialog = true },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Default.UploadFile, contentDescription = "导入字幕/文本", modifier = Modifier.size(18.dp))
                }
            }
        }

        // Live transcription progress or error banner
        if (jobProgress != null) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (jobProgress.error != null) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    }
                ),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = jobProgress.error ?: jobProgress.statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (jobProgress.error != null) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        }
                    )
                    if (jobProgress.error == null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { jobProgress.progress.coerceIn(0.05f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = onOpenSettings) {
                                Icon(Icons.Default.Settings, null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("前往设置")
                            }
                            TextButton(onClick = { transcriptManager.clearError(item.id) }) {
                                Text("关闭提示")
                            }
                        }
                    }
                }
            }
        }

        if (segments.isEmpty()) {
            // Empty state: one-click generate synchronized novel text
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text("把这集有声书转成同步小说", style = MaterialTheme.typography.titleMedium)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            "优先自动提取 B站原生/AI 字幕；若无字幕则调用已配置的 AI 语音转写并永久缓存到本地，边听边看、点哪句跳哪句。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = { transcriptManager.startTranscription(item) },
                            enabled = jobProgress == null || jobProgress.error != null
                        ) {
                            Icon(Icons.Default.AutoAwesome, null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("一键生成同步文字稿")
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { showImportDialog = true }) {
                                Text("粘贴/导入文本")
                            }
                            OutlinedButton(onClick = onOpenSettings) {
                                Text("配置转写引擎")
                            }
                        }
                    }
                }
            }
        } else {
            // Synchronized novel reading view
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f))
            ) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    item(key = "transcript_header") {
                        Column(modifier = Modifier.padding(bottom = 12.dp)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            if (!item.transcriptSource.isNullOrBlank()) {
                                Text(
                                    text = "来源：${item.transcriptSource} · 点击任意句子跳转音频",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    itemsIndexed(segments, key = { _, seg -> seg.id }) { idx, seg ->
                        val isActive = idx == activeIndex
                        Column {
                            if (seg.paragraphBreak) {
                                Spacer(modifier = Modifier.height(10.dp))
                            }
                            Surface(
                                color = if (isActive) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f)
                                } else {
                                    MaterialTheme.colorScheme.surface.copy(alpha = 0.0f)
                                },
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onSeekTo(seg.startMs)
                                        autoFollow = true
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Text(
                                        text = if (seg.paragraphBreak || idx == 0) "　　${seg.text}" else seg.text,
                                        fontSize = fontSizeSp.sp,
                                        lineHeight = (fontSizeSp * 1.65f).sp,
                                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isActive) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f)
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (isActive) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = Formatters.formatDuration(seg.startMs),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item { Spacer(modifier = Modifier.height(48.dp)) }
                }

                if (!autoFollow && activeIndex in segments.indices) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(99.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(12.dp)
                            .clickable {
                                autoFollow = true
                                scope.launch {
                                    val target = activeIndex.coerceAtLeast(0)
                                    val distance = kotlin.math.abs(listState.firstVisibleItemIndex - target)
                                    if (distance > 12) {
                                        listState.scrollToItem(target)
                                    } else {
                                        listState.animateScrollToItem(target)
                                    }
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.MyLocation,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                "回到当前句",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }
                }
            }
        }
    }

    if (showImportDialog) {
        var pastedText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("导入字幕或小说章节文本") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "支持直接粘贴 SRT 字幕、LRC 歌词或纯小说文本（纯文本会自动按时长智能分配同步时间轴）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = pastedText,
                        onValueChange = { pastedText = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp),
                        placeholder = { Text("在此粘贴 SRT / LRC / 小说正文...") }
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = pastedText.isNotBlank(),
                    onClick = {
                        val content = pastedText
                        showImportDialog = false
                        scope.launch {
                            runCatching {
                                transcriptManager.importCustomTranscript(item, content)
                            }.onSuccess { count ->
                                onShowToast("已导入并同步 $count 条文本段落")
                            }.onFailure { err ->
                                onShowToast("导入失败：${err.message}")
                            }
                        }
                    }
                ) { Text("导入并同步") }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("取消") }
            }
        )
    }
}
