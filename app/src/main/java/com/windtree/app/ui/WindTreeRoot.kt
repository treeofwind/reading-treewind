package com.windtree.app.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.windtree.app.data.model.BookType
import com.windtree.app.di.AppContainer
import com.windtree.app.ui.bookshelf.BookshelfScreen
import com.windtree.app.ui.discover.DiscoverScreen
import com.windtree.app.ui.history.HistoryScreen
import com.windtree.app.ui.player.AudioPlayerScreen
import com.windtree.app.ui.player.MiniPlayerBar
import com.windtree.app.ui.player.SyncedNovelPanel
import com.windtree.app.ui.reader.EbookReaderScreen
import com.windtree.app.ui.reader.MiniTtsBar
import com.windtree.app.ui.reader.TtsControlBar
import com.windtree.app.ui.settings.AppUpdateDialog
import com.windtree.app.ui.settings.CacheManagerScreen
import com.windtree.app.ui.settings.SettingsScreen
import kotlinx.coroutines.launch

enum class TopTab(val route: String, val label: String, val icon: ImageVector) {
    BOOKSHELF("bookshelf", "书架", Icons.AutoMirrored.Filled.LibraryBooks),
    DISCOVER("discover", "B站发现", Icons.Default.Explore),
    HISTORY("history", "历史", Icons.Default.History),
    SETTINGS("settings", "设置", Icons.Default.Settings)
}

@Composable
fun WindTreeRoot(
    container: AppContainer,
    sharedText: String? = null,
    onSharedTextConsumed: () -> Unit = {}
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val isTopLevel = TopTab.entries.any { it.route == currentDestination?.route }

    val playerState by container.audioPlayerController.state.collectAsState()
    val ttsState by container.ttsPlaybackController.state.collectAsState()
    val updateState by container.appUpdater.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Silent update check once on app startup when enabled
    LaunchedEffect(Unit) {
        val settings = container.settingsRepository.getSettings()
        if (settings.autoCheckUpdateOnLaunch) {
            container.appUpdater.checkForUpdate(silent = true)
        }
    }

    fun openAudioPlayer(bookId: String, epIdx: Int? = null, posMs: Long? = null) {
        val encoded = Uri.encode(bookId)
        val ep = epIdx ?: -1
        val pos = posMs ?: -1L
        navController.navigate("audio_player/$encoded?ep=$ep&pos=$pos")
    }

    fun openEbookReader(bookId: String, chapterIdx: Int? = null) {
        val encoded = Uri.encode(bookId)
        val ch = chapterIdx ?: -1
        navController.navigate("ebook_reader/$encoded?ch=$ch")
    }

    // System document picker for importing TXT / EPUB books
    val bookPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                Toast.makeText(context, "正在导入解析电子书...", Toast.LENGTH_SHORT).show()
                runCatching {
                    container.localBookImporter.importFromUri(uri)
                }.onSuccess { imported ->
                    Toast.makeText(
                        context,
                        "已导入《${imported.title}》（共 ${imported.totalItems} 章）",
                        Toast.LENGTH_SHORT
                    ).show()
                    openEbookReader(imported.id)
                }.onFailure { err ->
                    Toast.makeText(
                        context,
                        "导入失败：${err.message ?: "请确认文件为 TXT 或 EPUB"}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    fun navigateToTab(tab: TopTab) {
        if (currentDestination?.route == tab.route) return
        if (tab == TopTab.BOOKSHELF) {
            val popped = navController.popBackStack(TopTab.BOOKSHELF.route, inclusive = false)
            if (!popped) {
                navController.navigate(TopTab.BOOKSHELF.route) {
                    popUpTo(0) { inclusive = true }
                    launchSingleTop = true
                }
            }
        } else {
            navController.navigate(tab.route) {
                popUpTo(TopTab.BOOKSHELF.route) {
                    saveState = false
                }
                launchSingleTop = true
                restoreState = false
            }
        }
    }

    // Jump straight to Discover when receiving a Bilibili share intent
    LaunchedEffect(sharedText) {
        if (!sharedText.isNullOrBlank()) {
            navigateToTab(TopTab.DISCOVER)
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (isTopLevel) {
                Column {
                    if (ttsState.isActive) {
                        MiniTtsBar(
                            state = ttsState,
                            onOpenReader = { bookId, chIdx -> openEbookReader(bookId, chIdx) },
                            onTogglePause = { container.ttsPlaybackController.togglePauseResume() },
                            onStop = { container.ttsPlaybackController.stop() }
                        )
                    } else if (playerState.hasActiveSession) {
                        MiniPlayerBar(
                            state = playerState,
                            onOpenPlayer = { bookId -> openAudioPlayer(bookId) },
                            onTogglePlayPause = { container.audioPlayerController.togglePlayPause() },
                            onNextEpisode = { container.audioPlayerController.nextEpisode() }
                        )
                    }
                    NavigationBar {
                        TopTab.entries.forEach { tab ->
                            val selected = currentDestination?.hierarchy?.any { it.route == tab.route } == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(tab) },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) }
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(bottom = innerPadding.calculateBottomPadding())) {
            NavHost(
                navController = navController,
                startDestination = TopTab.BOOKSHELF.route
            ) {
                composable(TopTab.BOOKSHELF.route) {
                    BookshelfScreen(
                        libraryRepository = container.libraryRepository,
                        onOpenBook = { book ->
                            val type = BookType.fromString(book.type)
                            if (type.isAudio) {
                                openAudioPlayer(book.id)
                            } else {
                                openEbookReader(book.id)
                            }
                        },
                        onImportBilibiliClick = { navigateToTab(TopTab.DISCOVER) },
                        onImportLocalBookClick = {
                            bookPickerLauncher.launch(
                                arrayOf("text/plain", "application/epub+zip", "application/octet-stream", "*/*")
                            )
                        }
                    )
                }
                composable(TopTab.DISCOVER.route) {
                    DiscoverScreen(
                        bilibiliApiClient = container.bilibiliApiClient,
                        libraryRepository = container.libraryRepository,
                        sharedText = sharedText,
                        onSharedTextConsumed = onSharedTextConsumed,
                        onOpenAudioPlayer = { bookId -> openAudioPlayer(bookId) }
                    )
                }
                composable(TopTab.HISTORY.route) {
                    HistoryScreen(
                        libraryRepository = container.libraryRepository,
                        onResumeHistory = { entry ->
                            val type = BookType.fromString(entry.bookType)
                            if (type.isAudio) {
                                openAudioPlayer(entry.bookId, entry.itemIndex, entry.positionMs)
                            } else {
                                openEbookReader(entry.bookId, entry.itemIndex)
                            }
                        }
                    )
                }
                composable(TopTab.SETTINGS.route) {
                    SettingsScreen(
                        settingsRepository = container.settingsRepository,
                        libraryRepository = container.libraryRepository,
                        bilibiliAuthManager = container.bilibiliAuthManager,
                        bilibiliWbiSigner = container.bilibiliWbiSigner,
                        appUpdater = container.appUpdater,
                        onOpenCacheManager = { navController.navigate("cache_manager") }
                    )
                }
                composable("cache_manager") {
                    CacheManagerScreen(
                        libraryRepository = container.libraryRepository,
                        cacheManager = container.audioCacheManager,
                        onBack = { navController.popBackStack() },
                        onOpenAudioEpisode = { bookId, epIdx ->
                            openAudioPlayer(bookId, epIdx)
                        }
                    )
                }
                composable(
                    route = "audio_player/{bookId}?ep={ep}&pos={pos}",
                    arguments = listOf(
                        navArgument("bookId") { type = NavType.StringType },
                        navArgument("ep") { type = NavType.IntType; defaultValue = -1 },
                        navArgument("pos") { type = NavType.LongType; defaultValue = -1L }
                    )
                ) { entry ->
                    val bookId = Uri.decode(entry.arguments?.getString("bookId").orEmpty())
                    val ep = entry.arguments?.getInt("ep")?.takeIf { it >= 0 }
                    val pos = entry.arguments?.getLong("pos")?.takeIf { it >= 0L }
                    AudioPlayerScreen(
                        bookId = bookId,
                        initialEpisodeIndex = ep,
                        initialPositionMs = pos,
                        playerController = container.audioPlayerController,
                        cacheManager = container.audioCacheManager,
                        libraryRepository = container.libraryRepository,
                        settingsRepository = container.settingsRepository,
                        onBack = { navController.popBackStack() },
                        onOpenCacheManager = { navController.navigate("cache_manager") },
                        transcriptPanel = { activeItem, currentPosMs, onSeek ->
                            SyncedNovelPanel(
                                item = activeItem,
                                currentPositionMs = currentPosMs,
                                libraryRepository = container.libraryRepository,
                                transcriptManager = container.transcriptManager,
                                onSeekTo = onSeek,
                                onOpenSettings = { navigateToTab(TopTab.SETTINGS) },
                                onShowToast = { msg ->
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                    )
                }
                composable(
                    route = "ebook_reader/{bookId}?ch={ch}",
                    arguments = listOf(
                        navArgument("bookId") { type = NavType.StringType },
                        navArgument("ch") { type = NavType.IntType; defaultValue = -1 }
                    )
                ) { entry ->
                    val bookId = Uri.decode(entry.arguments?.getString("bookId").orEmpty())
                    val ch = entry.arguments?.getInt("ch")?.takeIf { it >= 0 }
                    val book by container.libraryRepository.observeBook(bookId).collectAsState(initial = null)
                    val isTtsThisBook = ttsState.isActive && ttsState.bookId == bookId

                    EbookReaderScreen(
                        bookId = bookId,
                        initialChapterIndex = ch,
                        libraryRepository = container.libraryRepository,
                        settingsRepository = container.settingsRepository,
                        onBack = { navController.popBackStack() },
                        activeTtsChapterIndex = if (isTtsThisBook) ttsState.chapterIndex else null,
                        activeTtsParagraphIndex = if (isTtsThisBook) ttsState.paragraphIndex else null,
                        isTtsReadingThisBook = isTtsThisBook,
                        onStartTtsFromParagraph = { chIdx, chTitle, paras, startIdx ->
                            container.ttsPlaybackController.startReading(
                                bookId = bookId,
                                bookTitle = book?.title.orEmpty(),
                                chapterIndex = chIdx,
                                chapterTitle = chTitle,
                                paragraphs = paras,
                                startParagraphIndex = startIdx
                            )
                        },
                        ttsOverlayBar = {
                            TtsControlBar(
                                state = ttsState,
                                onTogglePause = { container.ttsPlaybackController.togglePauseResume() },
                                onPrevParagraph = { container.ttsPlaybackController.skipParagraph(-1) },
                                onNextParagraph = { container.ttsPlaybackController.skipParagraph(1) },
                                onSwitchEngine = { container.ttsPlaybackController.switchEngine(it) },
                                onSetSleepMinutes = { container.ttsPlaybackController.setSleepTimerMinutes(it) },
                                onStop = { container.ttsPlaybackController.stop() }
                            )
                        }
                    )
                }
            }
        }
    }

    AppUpdateDialog(
        state = updateState,
        onStartDownload = { release ->
            scope.launch { container.appUpdater.downloadUpdate(release) }
        },
        onInstallApk = { apkFile ->
            val launched = container.appUpdater.installApk(apkFile)
            if (!launched) {
                Toast.makeText(context, "请先允许「风树」安装未知应用，返回后再点立即安装", Toast.LENGTH_LONG).show()
            }
        },
        onDismiss = { container.appUpdater.dismiss() }
    )
}
