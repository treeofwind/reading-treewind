package com.windtree.app.ui.reader

import android.app.Activity
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.windtree.app.data.local.AppSettings
import com.windtree.app.data.local.SettingsRepository
import com.windtree.app.data.local.dao.ChapterSearchHit
import com.windtree.app.data.model.PageTurnMode
import com.windtree.app.data.model.ReaderTheme
import com.windtree.app.data.repository.LibraryRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EbookReaderScreen(
    bookId: String,
    initialChapterIndex: Int? = null,
    libraryRepository: LibraryRepository,
    settingsRepository: SettingsRepository,
    onBack: () -> Unit,
    activeTtsChapterIndex: Int? = null,
    activeTtsParagraphIndex: Int? = null,
    isTtsReadingThisBook: Boolean = false,
    onStartTtsFromParagraph: ((chapterIndex: Int, chapterTitle: String, paragraphs: List<String>, startParagraphIndex: Int) -> Unit)? = null,
    ttsOverlayBar: (@Composable () -> Unit)? = null
) {
    val book by libraryRepository.observeBook(bookId).collectAsState(initial = null)
    val chapters by libraryRepository.observeBookItems(bookId).collectAsState(initial = emptyList())
    val bookmarks by libraryRepository.observeBookmarks(bookId).collectAsState(initial = emptyList())
    val settings by settingsRepository.settingsFlow.collectAsState(initial = AppSettings())

    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var currentChapterIndex by remember { mutableIntStateOf(initialChapterIndex ?: 0) }
    var initializedChapter by remember { mutableStateOf(false) }
    var chapterText by remember { mutableStateOf<String?>(null) }
    var pendingScrollItemIndex by remember { mutableStateOf<Int?>(null) }
    var showOverlay by remember { mutableStateOf(false) }

    var showTocSheet by remember { mutableStateOf(false) }
    var showStyleSheet by remember { mutableStateOf(false) }
    var showSearchSheet by remember { mutableStateOf(false) }
    var showBookmarksSheet by remember { mutableStateOf(false) }
    var showAddBookmarkDialog by remember { mutableStateOf(false) }

    // Sync status bar icon dark/light contrast with the selected reader background theme
    val isLightReaderBg = settings.readerTheme != ReaderTheme.DARK_NIGHT && settings.readerTheme != ReaderTheme.OLED_BLACK
    DisposableEffect(isLightReaderBg) {
        val window = (context as? Activity)?.window
        val controller = if (window != null) WindowCompat.getInsetsController(window, view) else null
        val prevLightStatus = controller?.isAppearanceLightStatusBars
        val prevLightNav = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = isLightReaderBg
        controller?.isAppearanceLightNavigationBars = isLightReaderBg
        onDispose {
            if (prevLightStatus != null) controller.isAppearanceLightStatusBars = prevLightStatus
            if (prevLightNav != null) controller.isAppearanceLightNavigationBars = prevLightNav
        }
    }

    // Apply custom reader brightness safely and restore on exit
    DisposableEffect(settings.readerBrightness) {
        val activity = context as? Activity
        val original = activity?.window?.attributes?.screenBrightness ?: -1f
        if (activity != null && settings.readerBrightness >= 0f) {
            val lp = activity.window.attributes
            lp.screenBrightness = settings.readerBrightness.coerceIn(0.02f, 1f)
            activity.window.attributes = lp
        }
        onDispose {
            if (activity != null) {
                val lp = activity.window.attributes
                lp.screenBrightness = original
                activity.window.attributes = lp
            }
        }
    }

    // Initialize chapter from saved DB progress
    LaunchedEffect(book, chapters) {
        if (!initializedChapter && book != null && chapters.isNotEmpty()) {
            val startCh = (initialChapterIndex ?: book!!.currentItemIndex).coerceIn(0, chapters.lastIndex)
            currentChapterIndex = startCh
            // Restore saved paragraph position only when reopening the saved chapter
            pendingScrollItemIndex = if (initialChapterIndex == null || initialChapterIndex == book!!.currentItemIndex) {
                book!!.currentPositionMs.toInt().coerceAtLeast(0)
            } else {
                0
            }
            initializedChapter = true
        }
    }

    val currentChapter = chapters.getOrNull(currentChapterIndex)

    // Load chapter content & persist reading progress
    LaunchedEffect(currentChapter?.id) {
        val ch = currentChapter ?: return@LaunchedEffect
        chapterText = null
        val content = libraryRepository.getChapterContent(ch.id).orEmpty()
        chapterText = content
        val paraCount = content.split(Regex("\n+")).count { it.isNotBlank() }.coerceAtLeast(1)
        val initialPos = (pendingScrollItemIndex ?: 0).coerceIn(0, paraCount)
        libraryRepository.saveProgress(
            bookId = bookId,
            itemId = ch.id,
            itemIndex = ch.itemIndex,
            itemTitle = ch.title,
            positionMs = initialPos.toLong(),
            durationMs = paraCount.toLong(),
            recordHistory = true
        )
    }

    val paragraphs = remember(chapterText, currentChapter?.title) {
        val raw = chapterText.orEmpty()
            .split(Regex("\n+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val chTitle = currentChapter?.title?.trim().orEmpty()
        if (raw.size > 1 && chTitle.isNotEmpty() && raw.first() == chTitle) {
            raw.drop(1)
        } else {
            raw
        }
    }

    val theme = settings.readerTheme
    val bgColor = Color(theme.backgroundHex)
    val textColor = Color(theme.textHex)
    val secondaryColor = Color(theme.secondaryTextHex)
    val highlightColor = Color(theme.highlightHex)

    val listState = rememberLazyListState()

    fun switchChapter(targetIndex: Int, scrollToItem: Int = 0) {
        if (chapters.isEmpty()) return
        val clamped = targetIndex.coerceIn(0, chapters.lastIndex)
        pendingScrollItemIndex = scrollToItem.coerceAtLeast(0)
        if (clamped == currentChapterIndex) {
            scope.launch {
                listState.scrollToItem(scrollToItem.coerceIn(0, paragraphs.size))
            }
        } else {
            currentChapterIndex = clamped
        }
    }

    // Reset or restore LazyColumn scroll position whenever a chapter finishes loading
    LaunchedEffect(currentChapter?.id, chapterText) {
        if (chapterText == null) return@LaunchedEffect
        val target = (pendingScrollItemIndex ?: 0).coerceIn(0, paragraphs.size)
        pendingScrollItemIndex = null
        listState.scrollToItem(target)
    }

    // Continuously persist reading paragraph progress while scrolling
    LaunchedEffect(currentChapter?.id, paragraphs.size, settings.pageTurnMode) {
        if (settings.pageTurnMode != PageTurnMode.SCROLL) return@LaunchedEffect
        val ch = currentChapter ?: return@LaunchedEffect
        if (paragraphs.isEmpty()) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { visibleIdx ->
                delay(600L)
                libraryRepository.saveProgress(
                    bookId = bookId,
                    itemId = ch.id,
                    itemIndex = ch.itemIndex,
                    itemTitle = ch.title,
                    positionMs = visibleIdx.toLong(),
                    durationMs = paragraphs.size.toLong().coerceAtLeast(1L),
                    recordHistory = false
                )
            }
    }

    // Auto-follow chapter switches when TTS advances to the next chapter
    LaunchedEffect(activeTtsChapterIndex, isTtsReadingThisBook) {
        if (isTtsReadingThisBook && activeTtsChapterIndex != null && activeTtsChapterIndex in chapters.indices) {
            if (activeTtsChapterIndex != currentChapterIndex) {
                switchChapter(activeTtsChapterIndex, scrollToItem = 0)
            }
        }
    }

    // Auto-scroll to currently spoken TTS paragraph
    LaunchedEffect(activeTtsParagraphIndex, isTtsReadingThisBook) {
        if (isTtsReadingThisBook && activeTtsParagraphIndex != null && activeTtsParagraphIndex in paragraphs.indices) {
            listState.animateScrollToItem((activeTtsParagraphIndex + 1).coerceAtMost(paragraphs.size))
        }
    }

    // Clock & Battery for bottom status bar
    var clockText by remember { mutableStateOf("") }
    var batteryPct by remember { mutableIntStateOf(100) }
    LaunchedEffect(Unit) {
        val sdf = SimpleDateFormat("HH:mm", Locale.CHINA)
        while (true) {
            clockText = sdf.format(Date())
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            if (level >= 0 && scale > 0) batteryPct = (level * 100) / scale
            delay(30_000L)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
    ) {
        if (chapterText == null) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = MaterialTheme.colorScheme.primary
            )
        } else if (settings.pageTurnMode == PageTurnMode.SCROLL) {
            // --- Scroll Reading Mode ---
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { showOverlay = !showOverlay },
                contentPadding = PaddingValues(
                    start = settings.readerHorizontalPaddingDp.dp,
                    end = settings.readerHorizontalPaddingDp.dp,
                    top = 20.dp,
                    bottom = 64.dp
                ),
                verticalArrangement = Arrangement.spacedBy(settings.readerParagraphSpacingDp.dp)
            ) {
                item(key = "chapter_title") {
                    Text(
                        text = currentChapter?.title.orEmpty(),
                        fontSize = (settings.readerFontSizeSp + 4f).sp,
                        lineHeight = (settings.readerFontSizeSp + 10f).sp,
                        fontWeight = FontWeight.Bold,
                        color = textColor,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                }

                itemsIndexed(paragraphs, key = { idx, _ -> "${currentChapter?.id}_p_$idx" }) { idx, para ->
                    val isSpoken = isTtsReadingThisBook && activeTtsParagraphIndex == idx
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isSpoken) highlightColor else Color.Transparent)
                            .padding(horizontal = if (isSpoken) 6.dp else 0.dp, vertical = if (isSpoken) 4.dp else 0.dp)
                    ) {
                        Text(
                            text = "　　$para",
                            fontSize = settings.readerFontSizeSp.sp,
                            lineHeight = (settings.readerFontSizeSp * settings.readerLineHeightMultiplier).sp,
                            color = textColor
                        )
                    }
                }

                item(key = "chapter_nav_footer") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 24.dp, bottom = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        OutlinedButton(
                            onClick = { if (currentChapterIndex > 0) switchChapter(currentChapterIndex - 1, 0) },
                            enabled = currentChapterIndex > 0
                        ) { Text("上一章") }

                        Button(
                            onClick = { if (currentChapterIndex + 1 < chapters.size) switchChapter(currentChapterIndex + 1, 0) },
                            enabled = currentChapterIndex + 1 < chapters.size
                        ) { Text("下一章") }
                    }
                }
            }
        } else {
            // --- Paged Reading Mode (HorizontalPager) ---
            val charsPerPage = remember(settings.readerFontSizeSp, settings.readerLineHeightMultiplier) {
                val base = (24f / settings.readerFontSizeSp) * (1.6f / settings.readerLineHeightMultiplier)
                (440 * base).toInt().coerceIn(180, 900)
            }
            val pages = remember(paragraphs, charsPerPage) {
                paginateParagraphs(paragraphs, charsPerPage)
            }
            val pagerState = rememberPagerState(pageCount = { pages.size.coerceAtLeast(1) })

            LaunchedEffect(currentChapter?.id) {
                pagerState.scrollToPage(0)
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
            ) { pageIndex ->
                val pageParas = pages.getOrElse(pageIndex) { emptyList() }
                Box(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                start = settings.readerHorizontalPaddingDp.dp,
                                end = settings.readerHorizontalPaddingDp.dp,
                                top = 16.dp,
                                bottom = 44.dp
                            ),
                        verticalArrangement = Arrangement.spacedBy(settings.readerParagraphSpacingDp.dp)
                    ) {
                        if (pageIndex == 0) {
                            Text(
                                text = currentChapter?.title.orEmpty(),
                                fontSize = (settings.readerFontSizeSp + 3f).sp,
                                fontWeight = FontWeight.Bold,
                                color = textColor,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                        }
                        pageParas.forEach { para ->
                            Text(
                                text = "　　$para",
                                fontSize = settings.readerFontSizeSp.sp,
                                lineHeight = (settings.readerFontSizeSp * settings.readerLineHeightMultiplier).sp,
                                color = textColor
                            )
                        }
                    }

                    // 3-zone tap areas: Left = Prev, Center = Menu, Right = Next
                    Row(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    scope.launch {
                                        if (pagerState.currentPage > 0) {
                                            pagerState.animateScrollToPage(pagerState.currentPage - 1)
                                        } else if (currentChapterIndex > 0) {
                                            switchChapter(currentChapterIndex - 1, 0)
                                        }
                                    }
                                }
                        )
                        Box(
                            modifier = Modifier
                                .weight(1.2f)
                                .fillMaxSize()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { showOverlay = !showOverlay }
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    scope.launch {
                                        if (pagerState.currentPage + 1 < pages.size) {
                                            pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                        } else if (currentChapterIndex + 1 < chapters.size) {
                                            switchChapter(currentChapterIndex + 1, 0)
                                        }
                                    }
                                }
                        )
                    }
                }
            }
        }

        // Persistent Bottom Status Line (Chapter + Progress + Time + Battery)
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(bgColor.copy(alpha = 0.92f))
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = currentChapter?.title.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = secondaryColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            val pct = if (chapters.isNotEmpty()) {
                String.format(Locale.US, "%.1f%%", (currentChapterIndex + 1) * 100.0 / chapters.size)
            } else "0%"
            Text(
                text = "$pct · $clockText · ${batteryPct}%",
                style = MaterialTheme.typography.labelSmall,
                color = secondaryColor
            )
        }

        // Floating TTS Control Bar when reading aloud
        if (isTtsReadingThisBook && ttsOverlayBar != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 32.dp, start = 12.dp, end = 12.dp)
            ) {
                ttsOverlayBar()
            }
        }

        // Top HUD Overlay
        AnimatedVisibility(
            visible = showOverlay,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                shadowElevation = 6.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .statusBarsPadding()
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = book?.title.orEmpty(),
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "第${currentChapterIndex + 1}/${chapters.size.coerceAtLeast(1)}章",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { showSearchSheet = true }) {
                        Icon(Icons.Default.Search, contentDescription = "书内搜索")
                    }
                    IconButton(onClick = { showAddBookmarkDialog = true }) {
                        Icon(Icons.Default.BookmarkAdd, contentDescription = "添加书签")
                    }
                    IconButton(onClick = { showBookmarksSheet = true }) {
                        Icon(Icons.Default.Bookmarks, contentDescription = "书签列表")
                    }
                }
            }
        }

        // Bottom HUD Overlay
        AnimatedVisibility(
            visible = showOverlay,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                shadowElevation = 8.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    // Quick chapter slider
                    if (chapters.size > 1) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TextButton(
                                onClick = { if (currentChapterIndex > 0) switchChapter(currentChapterIndex - 1, 0) },
                                enabled = currentChapterIndex > 0
                            ) { Text("上一章") }
                            Slider(
                                value = currentChapterIndex.toFloat(),
                                onValueChange = { switchChapter(it.toInt(), 0) },
                                valueRange = 0f..chapters.lastIndex.toFloat(),
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = { if (currentChapterIndex + 1 < chapters.size) switchChapter(currentChapterIndex + 1, 0) },
                                enabled = currentChapterIndex + 1 < chapters.size
                            ) { Text("下一章") }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceAround
                    ) {
                        ReaderMenuButton(Icons.AutoMirrored.Filled.List, "目录") {
                            showOverlay = false
                            showTocSheet = true
                        }
                        ReaderMenuButton(Icons.Default.Headphones, "语音朗读") {
                            showOverlay = false
                            val ch = currentChapter
                            if (ch != null && onStartTtsFromParagraph != null) {
                                val startIdx = (listState.firstVisibleItemIndex - 1).coerceIn(0, (paragraphs.size - 1).coerceAtLeast(0))
                                onStartTtsFromParagraph(ch.itemIndex, ch.title, paragraphs, startIdx)
                            } else {
                                scope.launch { snackbarHostState.showSnackbar("TTS 朗读引擎正在准备中") }
                            }
                        }
                        ReaderMenuButton(Icons.Default.Tune, "排版主题") {
                            showOverlay = false
                            showStyleSheet = true
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 36.dp)
        )
    }

    // --- TOC BottomSheet ---
    if (showTocSheet) {
        var reversed by remember { mutableStateOf(false) }
        var tocQuery by remember { mutableStateOf("") }
        val displayChapters = remember(chapters, reversed, tocQuery) {
            val filtered = if (tocQuery.isBlank()) chapters else chapters.filter {
                it.title.contains(tocQuery, ignoreCase = true)
            }
            if (reversed) filtered.reversed() else filtered
        }
        val tocListState = rememberLazyListState(
            initialFirstVisibleItemIndex = (currentChapterIndex - 3).coerceAtLeast(0)
        )
        ModalBottomSheet(onDismissRequest = { showTocSheet = false }) {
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
                    Text("目录（共 ${chapters.size} 章）", style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = { reversed = !reversed }) {
                        Icon(Icons.Default.SwapVert, contentDescription = "倒序")
                    }
                }
                OutlinedTextField(
                    value = tocQuery,
                    onValueChange = { tocQuery = it },
                    placeholder = { Text("筛选章节名...") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                LazyColumn(
                    state = tocListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(420.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(displayChapters, key = { it.id }) { ch ->
                        val isCurrent = ch.itemIndex == currentChapterIndex
                        Text(
                            text = ch.title,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    switchChapter(ch.itemIndex, 0)
                                    showTocSheet = false
                                }
                                .padding(vertical = 12.dp, horizontal = 6.dp)
                        )
                    }
                }
            }
        }
    }

    // --- Style & Theme BottomSheet ---
    if (showStyleSheet) {
        ModalBottomSheet(onDismissRequest = { showStyleSheet = false }) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("阅读排版与主题", style = MaterialTheme.typography.titleMedium)

                // Theme Swatches
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    ReaderTheme.entries.forEach { t ->
                        val selected = t == settings.readerTheme
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable {
                                scope.launch { settingsRepository.updateReaderStyle(theme = t) }
                            }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(Color(t.backgroundHex))
                                    .border(
                                        width = if (selected) 3.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary else Color.Gray.copy(alpha = 0.4f),
                                        shape = CircleShape
                                    )
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(t.label, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                // Page Turn Mode
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PageTurnMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.pageTurnMode == mode,
                            onClick = { scope.launch { settingsRepository.updateReaderStyle(pageTurnMode = mode) } },
                            label = { Text(mode.label) }
                        )
                    }
                }

                Text("字号：${settings.readerFontSizeSp.toInt()} sp")
                Slider(
                    value = settings.readerFontSizeSp,
                    onValueChange = { v -> scope.launch { settingsRepository.updateReaderStyle(fontSizeSp = v) } },
                    valueRange = 13f..30f
                )

                Text("行距：${String.format(Locale.US, "%.2f", settings.readerLineHeightMultiplier)}")
                Slider(
                    value = settings.readerLineHeightMultiplier,
                    onValueChange = { v -> scope.launch { settingsRepository.updateReaderStyle(lineHeight = v) } },
                    valueRange = 1.25f..2.3f
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (settings.readerBrightness < 0f) "亮度：跟随系统" else "亮度：${(settings.readerBrightness * 100).toInt()}%"
                    )
                    TextButton(onClick = { scope.launch { settingsRepository.updateReaderStyle(brightness = -1f) } }) {
                        Text("跟随系统")
                    }
                }
                Slider(
                    value = if (settings.readerBrightness < 0f) 0.5f else settings.readerBrightness,
                    onValueChange = { v -> scope.launch { settingsRepository.updateReaderStyle(brightness = v) } },
                    valueRange = 0.05f..1.0f
                )
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    // --- Full-Text Search BottomSheet ---
    if (showSearchSheet) {
        var keyword by remember { mutableStateOf("") }
        var hits by remember { mutableStateOf<List<ChapterSearchHit>>(emptyList()) }
        var searching by remember { mutableStateOf(false) }

        ModalBottomSheet(onDismissRequest = { showSearchSheet = false }) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("全文搜索", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        placeholder = { Text("输入关键词...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        enabled = keyword.isNotBlank() && !searching,
                        onClick = {
                            scope.launch {
                                searching = true
                                hits = libraryRepository.searchInBook(bookId, keyword)
                                searching = false
                            }
                        }
                    ) { Text("搜") }
                }
                Spacer(modifier = Modifier.height(10.dp))
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(hits, key = { it.itemId }) { hit ->
                        val idx = hit.content.indexOf(keyword, ignoreCase = true)
                        val snippet = if (idx >= 0) {
                            val start = (idx - 24).coerceAtLeast(0)
                            val end = (idx + keyword.length + 48).coerceAtMost(hit.content.length)
                            "…" + hit.content.substring(start, end).replace("\n", " ") + "…"
                        } else hit.content.take(80)

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    switchChapter(hit.itemIndex, 0)
                                    showSearchSheet = false
                                }
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(hit.title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(snippet, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }

    // --- Add Bookmark Dialog ---
    if (showAddBookmarkDialog && currentChapter != null) {
        var note by remember { mutableStateOf("") }
        val excerpt = paragraphs.getOrNull((listState.firstVisibleItemIndex - 1).coerceAtLeast(0))?.take(80).orEmpty()
        AlertDialog(
            onDismissRequest = { showAddBookmarkDialog = false },
            title = { Text("添加阅读书签") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(currentChapter.title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    if (excerpt.isNotBlank()) {
                        Text("“$excerpt…”", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("读书笔记（可选）") },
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
                            itemId = currentChapter.id,
                            itemIndex = currentChapter.itemIndex,
                            itemTitle = currentChapter.title,
                            positionMs = listState.firstVisibleItemIndex.toLong(),
                            excerpt = excerpt,
                            note = note.trim()
                        )
                        snackbarHostState.showSnackbar("已保存阅读书签")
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
                Text("书签与笔记（${bookmarks.size}）", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(10.dp))
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(bookmarks, key = { it.id }) { bm ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    switchChapter(bm.itemIndex, bm.positionMs.toInt())
                                    showBookmarksSheet = false
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(bm.itemTitle, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                    if (bm.excerpt.isNotBlank()) {
                                        Text(bm.excerpt, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                    if (bm.note.isNotBlank()) {
                                        Text("笔记：${bm.note}", style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                                IconButton(onClick = { scope.launch { libraryRepository.deleteBookmark(bm.id) } }) {
                                    Icon(Icons.Default.Delete, contentDescription = "删除")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderMenuButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Icon(icon, contentDescription = label)
        Spacer(modifier = Modifier.height(3.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

private fun paginateParagraphs(paragraphs: List<String>, charsPerPage: Int): List<List<String>> {
    if (paragraphs.isEmpty()) return listOf(emptyList())
    val pages = mutableListOf<List<String>>()
    var current = mutableListOf<String>()
    var count = 0
    for (p in paragraphs) {
        if (count + p.length > charsPerPage && current.isNotEmpty()) {
            pages.add(current)
            current = mutableListOf()
            count = 0
        }
        if (p.length > charsPerPage) {
            var idx = 0
            while (idx < p.length) {
                val end = (idx + charsPerPage).coerceAtMost(p.length)
                pages.add(listOf(p.substring(idx, end)))
                idx = end
            }
        } else {
            current.add(p)
            count += p.length + 24
        }
    }
    if (current.isNotEmpty()) pages.add(current)
    return pages
}
