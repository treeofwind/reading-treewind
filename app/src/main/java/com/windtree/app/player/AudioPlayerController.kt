package com.windtree.app.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.windtree.app.data.bilibili.BilibiliApiClient
import com.windtree.app.data.local.SettingsRepository
import com.windtree.app.data.local.entity.BookEntity
import com.windtree.app.data.local.entity.BookItemEntity
import com.windtree.app.data.repository.LibraryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

data class AudioPlayerState(
    val book: BookEntity? = null,
    val items: List<BookItemEntity> = emptyList(),
    val currentIndex: Int = 0,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val isLoadingStream: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val sleepTimerRemainingMs: Long? = null,
    val sleepAfterCurrentEpisode: Boolean = false,
    val errorMessage: String? = null
) {
    val currentItem: BookItemEntity? get() = items.getOrNull(currentIndex)
    val hasActiveSession: Boolean get() = book != null && currentItem != null
}

class AudioPlayerController(
    private val context: Context,
    private val libraryRepository: LibraryRepository,
    private val bilibiliApiClient: BilibiliApiClient,
    private val settingsRepository: SettingsRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var onBeforeStartAudio: (() -> Unit)? = null

    private val _state = MutableStateFlow(AudioPlayerState())
    val state: StateFlow<AudioPlayerState> = _state.asStateFlow()

    private var mediaController: MediaController? = null
    private var progressJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var lastSavedAtMs: Long = 0L
    private var retryCountForCurrentItem: Int = 0
    private var outroSkippedForItemId: String? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.update { it.copy(isPlaying = isPlaying) }
            if (!isPlaying) {
                persistCurrentProgress(recordHistory = true)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val buffering = playbackState == Player.STATE_BUFFERING
            _state.update { it.copy(isBuffering = buffering) }
            if (playbackState == Player.STATE_READY) {
                retryCountForCurrentItem = 0
                val controller = mediaController
                val dur = controller?.duration?.takeIf { it > 0L } ?: _state.value.durationMs
                _state.update { it.copy(durationMs = dur, isLoadingStream = false, errorMessage = null) }
            } else if (playbackState == Player.STATE_ENDED) {
                handleEpisodeEnded()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            // Bilibili stream URLs expire after ~2 hours; auto-retry once with fresh URL
            if (retryCountForCurrentItem < 1) {
                retryCountForCurrentItem++
                val st = _state.value
                val book = st.book
                if (book != null) {
                    scope.launch {
                        playEpisodeInternal(
                            book = book,
                            items = st.items,
                            index = st.currentIndex,
                            startPositionMs = st.positionMs,
                            autoPlay = true,
                            forceOnlineRefresh = true
                        )
                    }
                    return
                }
            }
            _state.update {
                it.copy(
                    isPlaying = false,
                    isBuffering = false,
                    isLoadingStream = false,
                    errorMessage = "播放出错：${error.message ?: "请检查网络或重试"}"
                )
            }
        }
    }

    private suspend fun ensureController(): MediaController {
        mediaController?.let { return it }
        val sessionToken = SessionToken(
            context,
            ComponentName(context, WindTreePlaybackService::class.java)
        )
        val controller = MediaController.Builder(context, sessionToken).buildAsync().await()
        controller.addListener(playerListener)
        mediaController = controller
        startProgressTicker()
        return controller
    }

    fun openAndPlayBook(
        bookId: String,
        episodeIndex: Int? = null,
        startPositionMs: Long? = null,
        autoPlay: Boolean = true
    ) {
        scope.launch {
            val book = libraryRepository.getBook(bookId) ?: return@launch
            val items = libraryRepository.getBookItems(bookId)
            if (items.isEmpty()) {
                _state.update { it.copy(errorMessage = "该有声书暂无可播放的分集") }
                return@launch
            }

            val targetIndex = (episodeIndex ?: book.currentItemIndex).coerceIn(0, items.lastIndex)
            val targetItem = items[targetIndex]

            // If already loaded on the exact same book & episode and no explicit position override
            val current = _state.value
            if (current.book?.id == bookId && current.currentIndex == targetIndex && startPositionMs == null && mediaController?.mediaItemCount ?: 0 > 0) {
                _state.update { it.copy(book = book, items = items) }
                if (autoPlay && current.isPlaying.not()) {
                    mediaController?.play()
                }
                return@launch
            }

            // Persist previous book before switching
            persistCurrentProgress(recordHistory = true)

            val savedPosition = when {
                startPositionMs != null -> startPositionMs
                episodeIndex == null -> book.currentPositionMs
                else -> targetItem.lastPositionMs
            }

            playEpisodeInternal(
                book = book,
                items = items,
                index = targetIndex,
                startPositionMs = savedPosition,
                autoPlay = autoPlay
            )
        }
    }

    fun playEpisode(index: Int, startPositionMs: Long? = null) {
        val st = _state.value
        val book = st.book ?: return
        if (index !in st.items.indices) return
        scope.launch {
            persistCurrentProgress(recordHistory = true)
            val refreshedItems = libraryRepository.getBookItems(book.id)
            val refreshedBook = libraryRepository.getBook(book.id) ?: book
            val item = refreshedItems.getOrNull(index) ?: return@launch
            val pos = startPositionMs ?: if (item.isFinished) 0L else item.lastPositionMs
            playEpisodeInternal(
                book = refreshedBook,
                items = refreshedItems,
                index = index,
                startPositionMs = pos,
                autoPlay = true
            )
        }
    }

    private suspend fun playEpisodeInternal(
        book: BookEntity,
        items: List<BookItemEntity>,
        index: Int,
        startPositionMs: Long,
        autoPlay: Boolean,
        forceOnlineRefresh: Boolean = false
    ) {
        val item = items.getOrNull(index) ?: return
        outroSkippedForItemId = null
        retryCountForCurrentItem = if (forceOnlineRefresh) retryCountForCurrentItem else 0

        // Apply skip intro when starting near the beginning
        val effectiveStartMs = if (startPositionMs < book.skipIntroSec * 1000L && book.skipIntroSec > 0) {
            book.skipIntroSec * 1000L
        } else {
            startPositionMs.coerceAtLeast(0L)
        }

        _state.update {
            it.copy(
                book = book,
                items = items,
                currentIndex = index,
                positionMs = effectiveStartMs,
                durationMs = item.durationMs,
                playbackSpeed = book.playbackSpeed,
                isLoadingStream = true,
                errorMessage = null
            )
        }

        try {
            val controller = ensureController()

            val localFile = item.localAudioPath?.let { File(it) }?.takeIf { it.exists() && it.length() > 1024L }
            val mediaUri: Uri = if (localFile != null && !forceOnlineRefresh) {
                Uri.fromFile(localFile)
            } else {
                val bvid = item.bvid ?: book.bvid
                    ?: throw IllegalStateException("缺少视频 BV 号")
                val cid = item.cid ?: throw IllegalStateException("缺少分集 CID")
                val stream = bilibiliApiClient.fetchAudioStreamUrl(bvid, cid)
                Uri.parse(stream.primaryUrl)
            }

            val metadata = MediaMetadata.Builder()
                .setTitle(item.title)
                .setArtist(book.author.ifBlank { "B站有声书" })
                .setAlbumTitle(book.title)
                .apply {
                    if (book.coverUrl.isNotBlank()) {
                        setArtworkUri(Uri.parse(book.coverUrl))
                    }
                }
                .build()

            val mediaItem = MediaItem.Builder()
                .setMediaId(item.id)
                .setUri(mediaUri)
                .setMediaMetadata(metadata)
                .build()

            if (autoPlay) {
                onBeforeStartAudio?.invoke()
            }
            controller.setMediaItem(mediaItem, effectiveStartMs)
            controller.playbackParameters = PlaybackParameters(book.playbackSpeed)
            controller.prepare()
            controller.playWhenReady = autoPlay

            // Save opening record immediately so History & Bookshelf reflect it right away
            libraryRepository.saveProgress(
                bookId = book.id,
                itemId = item.id,
                itemIndex = index,
                itemTitle = item.title,
                positionMs = effectiveStartMs,
                durationMs = item.durationMs,
                recordHistory = true
            )
        } catch (e: Exception) {
            _state.update {
                it.copy(
                    isLoadingStream = false,
                    isPlaying = false,
                    errorMessage = e.message ?: "无法加载音频流"
                )
            }
        }
    }

    fun togglePlayPause() {
        val controller = mediaController ?: run {
            _state.value.book?.let { openAndPlayBook(it.id, autoPlay = true) }
            return
        }
        if (controller.isPlaying) {
            controller.pause()
        } else {
            if (controller.playbackState == Player.STATE_ENDED) {
                controller.seekTo(0L)
            }
            onBeforeStartAudio?.invoke()
            controller.play()
        }
    }

    fun pause() {
        mediaController?.pause()
    }

    fun seekTo(positionMs: Long) {
        val controller = mediaController ?: return
        val clamped = positionMs.coerceAtLeast(0L)
        controller.seekTo(clamped)
        _state.update { it.copy(positionMs = clamped) }
        persistCurrentProgress(recordHistory = false)
    }

    fun seekRelative(deltaMs: Long) {
        val current = mediaController?.currentPosition ?: _state.value.positionMs
        val duration = _state.value.durationMs
        val target = (current + deltaMs).coerceIn(0L, if (duration > 0L) duration else Long.MAX_VALUE)
        seekTo(target)
    }

    fun nextEpisode() {
        val st = _state.value
        if (st.currentIndex + 1 < st.items.size) {
            playEpisode(st.currentIndex + 1, startPositionMs = 0L)
        }
    }

    fun previousEpisode() {
        val st = _state.value
        if (st.currentIndex - 1 >= 0) {
            playEpisode(st.currentIndex - 1, startPositionMs = 0L)
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 3.0f)
        mediaController?.playbackParameters = PlaybackParameters(clamped)
        _state.update { it.copy(playbackSpeed = clamped) }
        val bookId = _state.value.book?.id ?: return
        scope.launch {
            libraryRepository.updatePlaybackSpeed(bookId, clamped)
            _state.update { st -> st.copy(book = st.book?.copy(playbackSpeed = clamped)) }
        }
    }

    fun updateSkipSettings(introSec: Int, outroSec: Int) {
        val bookId = _state.value.book?.id ?: return
        scope.launch {
            libraryRepository.updateSkipSettings(bookId, introSec, outroSec)
            _state.update { st ->
                st.copy(book = st.book?.copy(skipIntroSec = introSec, skipOutroSec = outroSec))
            }
        }
    }

    fun setSleepTimerMinutes(minutes: Int) {
        sleepTimerJob?.cancel()
        if (minutes <= 0) {
            _state.update { it.copy(sleepTimerRemainingMs = null, sleepAfterCurrentEpisode = false) }
            return
        }
        val totalMs = minutes * 60_000L
        _state.update { it.copy(sleepTimerRemainingMs = totalMs, sleepAfterCurrentEpisode = false) }
        sleepTimerJob = scope.launch {
            var remaining = totalMs
            while (remaining > 0L && isActive) {
                delay(1000L)
                remaining = (remaining - 1000L).coerceAtLeast(0L)
                _state.update { it.copy(sleepTimerRemainingMs = remaining) }
            }
            if (isActive) {
                mediaController?.pause()
                persistCurrentProgress(recordHistory = true)
                _state.update { it.copy(sleepTimerRemainingMs = null) }
            }
        }
    }

    fun setSleepAfterCurrentEpisode(enabled: Boolean) {
        sleepTimerJob?.cancel()
        _state.update {
            it.copy(
                sleepTimerRemainingMs = null,
                sleepAfterCurrentEpisode = enabled
            )
        }
    }

    fun refreshItemsForCurrentBook() {
        val bookId = _state.value.book?.id ?: return
        scope.launch {
            val items = libraryRepository.getBookItems(bookId)
            val book = libraryRepository.getBook(bookId)
            _state.update { it.copy(book = book ?: it.book, items = items) }
        }
    }

    private fun handleEpisodeEnded() {
        val st = _state.value
        val item = st.currentItem
        val book = st.book
        if (book != null && item != null) {
            scope.launch {
                val dur = st.durationMs.coerceAtLeast(item.durationMs)
                libraryRepository.saveProgress(
                    bookId = book.id,
                    itemId = item.id,
                    itemIndex = st.currentIndex,
                    itemTitle = item.title,
                    positionMs = dur,
                    durationMs = dur,
                    recordHistory = true
                )
            }
        }
        if (st.sleepAfterCurrentEpisode) {
            _state.update { it.copy(sleepAfterCurrentEpisode = false, isPlaying = false) }
            return
        }
        if (st.currentIndex + 1 < st.items.size) {
            playEpisode(st.currentIndex + 1, startPositionMs = 0L)
        }
    }

    private fun startProgressTicker() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                val controller = mediaController
                val st = _state.value
                if (controller != null && st.hasActiveSession) {
                    val pos = controller.currentPosition.coerceAtLeast(0L)
                    val dur = controller.duration.takeIf { it > 0L } ?: st.durationMs
                    _state.update {
                        it.copy(
                            positionMs = pos,
                            durationMs = dur,
                            isPlaying = controller.isPlaying
                        )
                    }

                    // Check skip outro
                    val outroSec = st.book?.skipOutroSec ?: 0
                    val item = st.currentItem
                    if (controller.isPlaying && outroSec > 0 && dur > outroSec * 1000L + 5000L && item != null) {
                        if (pos >= dur - outroSec * 1000L && outroSkippedForItemId != item.id) {
                            outroSkippedForItemId = item.id
                            handleEpisodeEnded()
                        }
                    }

                    // Auto-save progress every 3 seconds while playing
                    val now = System.currentTimeMillis()
                    if (controller.isPlaying && now - lastSavedAtMs >= 3000L) {
                        lastSavedAtMs = now
                        persistCurrentProgress(recordHistory = true)
                    }
                }
                delay(400L)
            }
        }
    }

    fun persistCurrentProgress(recordHistory: Boolean) {
        val st = _state.value
        val book = st.book ?: return
        val item = st.currentItem ?: return
        val pos = mediaController?.currentPosition?.coerceAtLeast(0L) ?: st.positionMs
        val dur = mediaController?.duration?.takeIf { it > 0L } ?: st.durationMs.coerceAtLeast(item.durationMs)
        scope.launch(Dispatchers.IO) {
            libraryRepository.saveProgress(
                bookId = book.id,
                itemId = item.id,
                itemIndex = st.currentIndex,
                itemTitle = item.title,
                positionMs = pos,
                durationMs = dur,
                recordHistory = recordHistory
            )
        }
    }
}
