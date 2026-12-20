package com.windtree.app.tts

import android.content.Context
import com.windtree.app.data.local.SettingsRepository
import com.windtree.app.data.model.TtsEngineType
import com.windtree.app.data.repository.LibraryRepository
import com.windtree.app.player.AudioPlayerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

data class TtsPlaybackState(
    val isActive: Boolean = false,
    val isSpeaking: Boolean = false,
    val isPaused: Boolean = false,
    val bookId: String? = null,
    val bookTitle: String = "",
    val chapterIndex: Int = 0,
    val chapterTitle: String = "",
    val paragraphIndex: Int = 0,
    val totalParagraphs: Int = 0,
    val engineType: TtsEngineType = TtsEngineType.SYSTEM,
    val sleepTimerRemainingMs: Long? = null,
    val errorMessage: String? = null
)

class TtsPlaybackController(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val libraryRepository: LibraryRepository,
    private val settingsRepository: SettingsRepository,
    private val audioPlayerController: AudioPlayerController
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val systemEngine = SystemTtsEngine(context)
    private val edgeEngine = EdgeTtsEngine(context, okHttpClient)
    private val customApiEngine = CustomApiTtsEngine(context, okHttpClient)

    private val _state = MutableStateFlow(TtsPlaybackState())
    val state: StateFlow<TtsPlaybackState> = _state.asStateFlow()

    private var readingJob: Job? = null
    private var sleepJob: Job? = null
    private var currentParagraphs: List<String> = emptyList()

    private fun engineFor(type: TtsEngineType): TtsEngine = when (type) {
        TtsEngineType.SYSTEM -> systemEngine
        TtsEngineType.EDGE_TTS -> edgeEngine
        TtsEngineType.CUSTOM_API -> customApiEngine
    }

    fun startReading(
        bookId: String,
        bookTitle: String,
        chapterIndex: Int,
        chapterTitle: String,
        paragraphs: List<String>,
        startParagraphIndex: Int = 0
    ) {
        if (paragraphs.isEmpty()) return
        // Ensure Bilibili audio player doesn't talk over TTS
        audioPlayerController.pause()

        stopActiveEngineOnly()
        currentParagraphs = paragraphs

        _state.update {
            it.copy(
                isActive = true,
                isSpeaking = true,
                isPaused = false,
                bookId = bookId,
                bookTitle = bookTitle,
                chapterIndex = chapterIndex,
                chapterTitle = chapterTitle,
                paragraphIndex = startParagraphIndex.coerceIn(0, paragraphs.lastIndex),
                totalParagraphs = paragraphs.size,
                errorMessage = null
            )
        }

        launchReadingLoop(bookId, bookTitle, chapterIndex, chapterTitle, startParagraphIndex)
    }

    private fun launchReadingLoop(
        bookId: String,
        bookTitle: String,
        initialChapterIdx: Int,
        initialChapterTitle: String,
        initialParaIdx: Int
    ) {
        readingJob?.cancel()
        readingJob = scope.launch {
            var chIdx = initialChapterIdx
            var chTitle = initialChapterTitle
            var pIdx = initialParaIdx
            var paras = currentParagraphs

            while (isActive) {
                val settings = settingsRepository.getSettings()
                val engineType = settings.ttsEngineType
                _state.update { it.copy(engineType = engineType, errorMessage = null) }

                TtsForegroundService.startOrUpdate(
                    context,
                    title = "正在朗读：$bookTitle",
                    subtitle = "$chTitle (${pIdx + 1}/${paras.size})"
                )

                while (pIdx < paras.size && isActive) {
                    val currentSettings = settingsRepository.getSettings()
                    val activeType = currentSettings.ttsEngineType
                    val engine = engineFor(activeType)

                    _state.update {
                        it.copy(
                            isActive = true,
                            isSpeaking = true,
                            isPaused = false,
                            chapterIndex = chIdx,
                            chapterTitle = chTitle,
                            paragraphIndex = pIdx,
                            totalParagraphs = paras.size,
                            engineType = activeType
                        )
                    }

                    val paragraphText = paras[pIdx]
                    val completed = try {
                        engine.speak(paragraphText, currentSettings)
                    } catch (e: Exception) {
                        // Graceful fallback to System TTS if Edge/API fails once
                        if (activeType != TtsEngineType.SYSTEM) {
                            _state.update {
                                it.copy(errorMessage = "${activeType.label}失败(${e.message})，已临时切换系统TTS")
                            }
                            runCatching { systemEngine.speak(paragraphText, currentSettings) }.getOrDefault(false)
                        } else {
                            _state.update {
                                it.copy(
                                    isSpeaking = false,
                                    isPaused = true,
                                    errorMessage = e.message ?: "朗读出错"
                                )
                            }
                            return@launch
                        }
                    }

                    if (!completed || !isActive) {
                        return@launch
                    }
                    pIdx++
                }

                // Auto-advance to the next chapter seamlessly!
                val items = libraryRepository.getBookItems(bookId)
                val nextChapterIdx = chIdx + 1
                if (nextChapterIdx >= items.size) {
                    stop()
                    return@launch
                }

                val nextItem = items[nextChapterIdx]
                val nextText = libraryRepository.getChapterContent(nextItem.id).orEmpty()
                val nextParas = nextText
                    .split(Regex("\n+"))
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }

                if (nextParas.isEmpty()) {
                    chIdx = nextChapterIdx
                    continue
                }

                libraryRepository.saveProgress(
                    bookId = bookId,
                    itemId = nextItem.id,
                    itemIndex = nextItem.itemIndex,
                    itemTitle = nextItem.title,
                    positionMs = 0L,
                    durationMs = nextText.length.toLong().coerceAtLeast(1L),
                    recordHistory = true
                )

                chIdx = nextChapterIdx
                chTitle = nextItem.title
                paras = nextParas
                currentParagraphs = nextParas
                pIdx = 0
            }
        }
    }

    fun togglePauseResume() {
        val st = _state.value
        if (!st.isActive) return
        if (st.isPaused) {
            val bookId = st.bookId ?: return
            _state.update { it.copy(isPaused = false, isSpeaking = true) }
            launchReadingLoop(bookId, st.bookTitle, st.chapterIndex, st.chapterTitle, st.paragraphIndex)
        } else {
            stopActiveEngineOnly()
            _state.update { it.copy(isPaused = true, isSpeaking = false) }
        }
    }

    fun skipParagraph(delta: Int) {
        val st = _state.value
        val bookId = st.bookId ?: return
        if (currentParagraphs.isEmpty()) return
        val next = (st.paragraphIndex + delta).coerceIn(0, currentParagraphs.lastIndex)
        stopActiveEngineOnly()
        launchReadingLoop(bookId, st.bookTitle, st.chapterIndex, st.chapterTitle, next)
    }

    fun switchEngine(engineType: TtsEngineType) {
        scope.launch {
            settingsRepository.updateTtsEngine(engineType)
            val st = _state.value
            if (st.isActive && !st.isPaused && st.bookId != null) {
                stopActiveEngineOnly()
                launchReadingLoop(st.bookId, st.bookTitle, st.chapterIndex, st.chapterTitle, st.paragraphIndex)
            }
        }
    }

    fun setSleepTimerMinutes(minutes: Int) {
        sleepJob?.cancel()
        if (minutes <= 0) {
            _state.update { it.copy(sleepTimerRemainingMs = null) }
            return
        }
        val totalMs = minutes * 60_000L
        _state.update { it.copy(sleepTimerRemainingMs = totalMs) }
        sleepJob = scope.launch {
            var remaining = totalMs
            while (remaining > 0L && isActive) {
                delay(1000L)
                remaining = (remaining - 1000L).coerceAtLeast(0L)
                _state.update { it.copy(sleepTimerRemainingMs = remaining) }
            }
            if (isActive) {
                stop()
            }
        }
    }

    fun stop() {
        sleepJob?.cancel()
        stopActiveEngineOnly()
        TtsForegroundService.stopService(context)
        _state.value = TtsPlaybackState()
    }

    private fun stopActiveEngineOnly() {
        readingJob?.cancel()
        readingJob = null
        systemEngine.stop()
        edgeEngine.stop()
        customApiEngine.stop()
    }
}
