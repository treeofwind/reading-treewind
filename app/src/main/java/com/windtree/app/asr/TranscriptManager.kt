package com.windtree.app.asr

import android.content.Context
import com.windtree.app.data.bilibili.BilibiliApiClient
import com.windtree.app.data.bilibili.BilibiliAuthManager
import com.windtree.app.data.local.SettingsRepository
import com.windtree.app.data.local.entity.BookItemEntity
import com.windtree.app.data.model.AsrEngineMode
import com.windtree.app.data.model.TranscriptStatus
import com.windtree.app.data.repository.LibraryRepository
import com.windtree.app.player.AudioCacheManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class TranscriptJobProgress(
    val itemId: String,
    val statusText: String,
    val progress: Float = 0f,
    val error: String? = null
)

class TranscriptManager(
    private val context: Context,
    private val bilibiliApiClient: BilibiliApiClient,
    private val bilibiliAuthManager: BilibiliAuthManager,
    private val audioCacheManager: AudioCacheManager,
    private val whisperApiAsrEngine: WhisperApiAsrEngine,
    private val geminiApiAsrEngine: GeminiApiAsrEngine,
    private val libraryRepository: LibraryRepository,
    private val settingsRepository: SettingsRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val _progressMap = MutableStateFlow<Map<String, TranscriptJobProgress>>(emptyMap())
    val progressMap: StateFlow<Map<String, TranscriptJobProgress>> = _progressMap.asStateFlow()

    fun startTranscription(item: BookItemEntity, forceRetranscribe: Boolean = false) {
        if (activeJobs[item.id]?.isActive == true) return
        val job = scope.launch {
            try {
                runPipeline(item, forceRetranscribe)
            } catch (e: Exception) {
                libraryRepository.updateTranscriptStatus(item.id, TranscriptStatus.FAILED)
                updateProgress(
                    item.id,
                    TranscriptJobProgress(
                        itemId = item.id,
                        statusText = "转写失败",
                        progress = 0f,
                        error = e.message ?: "转写过程发生错误"
                    )
                )
            } finally {
                activeJobs.remove(item.id)
            }
        }
        activeJobs[item.id] = job
    }

    fun cancelTranscription(itemId: String) {
        activeJobs.remove(itemId)?.cancel()
        _progressMap.update { it - itemId }
    }

    fun clearError(itemId: String) {
        _progressMap.update { it - itemId }
    }

    suspend fun importCustomTranscript(
        item: BookItemEntity,
        rawText: String,
        sourceLabel: String = "手动导入文本"
    ): Int = withContext(Dispatchers.IO) {
        val cues = TranscriptFormatter.parseSrtOrLrcOrPlainText(rawText, item.durationMs.coerceAtLeast(60_000L))
        if (cues.isEmpty()) throw IllegalArgumentException("导入内容为空，无法生成文字稿")
        val segments = TranscriptFormatter.formatToNovelSegments(item.bookId, item.id, cues)
        libraryRepository.saveTranscript(item.id, item.bookId, segments, sourceLabel)
        _progressMap.update { it - item.id }
        segments.size
    }

    private suspend fun runPipeline(item: BookItemEntity, forceRetranscribe: Boolean) {
        val settings = settingsRepository.getSettings()
        val bvid = item.bvid
        val cid = item.cid

        // Tier 1: Try Bilibili Native/AI Subtitles first when configured
        if (!forceRetranscribe && settings.asrEngineMode == AsrEngineMode.AUTO_SUBTITLE_FIRST && !bvid.isNullOrBlank() && cid != null) {
            libraryRepository.updateTranscriptStatus(item.id, TranscriptStatus.FETCHING)
            updateProgress(item.id, TranscriptJobProgress(item.id, "正在查询 B站原生/AI 字幕...", 0.15f))

            val subResult = runCatching { bilibiliApiClient.fetchSubtitles(bvid, cid) }.getOrNull()
            if (subResult != null && subResult.cues.isNotEmpty()) {
                val rawCues = subResult.cues.map { RawTranscriptCue(it.startMs, it.endMs, it.text) }
                val segments = TranscriptFormatter.formatToNovelSegments(item.bookId, item.id, rawCues)
                libraryRepository.saveTranscript(
                    itemId = item.id,
                    bookId = item.bookId,
                    segments = segments,
                    source = "B站字幕 (${subResult.languageLabel})"
                )
                _progressMap.update { it - item.id }
                return
            }
        }

        // Choose AI transcription backend: Gemini OR Whisper-compatible API
        val useGemini = when (settings.asrEngineMode) {
            AsrEngineMode.GEMINI_API -> true
            AsrEngineMode.WHISPER_API -> false
            AsrEngineMode.AUTO_SUBTITLE_FIRST -> {
                settings.geminiApiKey.isNotBlank() && settings.whisperApiKey.isBlank()
            }
        }

        if (useGemini && settings.geminiApiKey.isBlank()) {
            throw IllegalStateException("尚未配置 Google Gemini API Key，请前往「设置」填入（在 aistudio.google.com 免费获取）。")
        }

        if (!useGemini && settings.whisperApiKey.isBlank()) {
            // Give a precise diagnostic about whether Bilibili Cookie was actually logged in
            val accountStatus = bilibiliAuthManager.checkLoginStatus(settings.bilibiliCookie)
            val loginHint = if (accountStatus.isLoggedIn) {
                "B站账号已登录（${accountStatus.username}），但该集视频本身没有提供 B站原生/AI 字幕。"
            } else {
                "当前 B站未登录或 Cookie 已失效（${accountStatus.message}），且未检测到公开字幕。"
            }
            throw IllegalStateException(
                "$loginHint\n请在「设置」中扫码登录 B站，或填入免费 AI 转写 Key（推荐：硅基流动 SenseVoice / Groq / Google Gemini）自动语音转文字。"
            )
        }

        libraryRepository.updateTranscriptStatus(item.id, TranscriptStatus.TRANSCRIBING)
        updateProgress(item.id, TranscriptJobProgress(item.id, "正在获取音频文件...", 0.2f))

        val localAudioFile = audioCacheManager.ensureLocalAudioFile(item)
        val tempDir = File(context.cacheDir, "asr_chunks_${item.id.hashCode()}")

        val chunks = try {
            updateProgress(item.id, TranscriptJobProgress(item.id, "正在切分音频片段...", 0.3f))
            AudioChunkSplitter.prepareChunks(
                sourceFile = localAudioFile,
                tempDir = tempDir,
                fallbackDurationMs = item.durationMs.coerceAtLeast(60_000L),
                maxDirectBytes = if (useGemini) 6L * 1024L * 1024L else 20L * 1024L * 1024L,
                chunkDurationMinutes = if (useGemini) 5L else 10L
            )
        } catch (e: Exception) {
            throw IllegalStateException("音频切分失败：${e.message}")
        }

        val allCues = mutableListOf<RawTranscriptCue>()
        try {
            chunks.forEachIndexed { idx, chunk ->
                val frac = 0.35f + (idx.toFloat() / chunks.size.toFloat()) * 0.6f
                val engineLabel = if (useGemini) "Gemini" else "AI"
                updateProgress(
                    item.id,
                    TranscriptJobProgress(
                        itemId = item.id,
                        statusText = "正在 $engineLabel 语音转写（第 ${idx + 1}/${chunks.size} 段）...",
                        progress = frac
                    )
                )
                val cues = if (useGemini) {
                    geminiApiAsrEngine.transcribeChunk(
                        audioFile = chunk.file,
                        offsetMs = chunk.offsetMs,
                        chunkDurationMs = chunk.durationMs,
                        settings = settings
                    )
                } else {
                    whisperApiAsrEngine.transcribeChunk(
                        audioFile = chunk.file,
                        offsetMs = chunk.offsetMs,
                        chunkDurationMs = chunk.durationMs,
                        settings = settings
                    )
                }
                allCues.addAll(cues)
            }
        } finally {
            chunks.filter { it.isTemporary }.forEach { runCatching { it.file.delete() } }
            runCatching { tempDir.deleteRecursively() }
        }

        if (allCues.isEmpty()) {
            throw IllegalStateException("转写完成但未识别出有效文字内容")
        }

        val segments = TranscriptFormatter.formatToNovelSegments(item.bookId, item.id, allCues)
        val sourceLabel = if (useGemini) {
            "Gemini 转写 (${settings.geminiModel})"
        } else {
            "AI 转写 (${settings.whisperModel})"
        }
        libraryRepository.saveTranscript(
            itemId = item.id,
            bookId = item.bookId,
            segments = segments,
            source = sourceLabel
        )
        _progressMap.update { it - item.id }
    }

    private fun updateProgress(itemId: String, progress: TranscriptJobProgress) {
        _progressMap.update { it + (itemId to progress) }
    }
}
