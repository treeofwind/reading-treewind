package com.windtree.app.asr

import android.util.Base64
import com.windtree.app.data.local.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Transcribes audiobook audio chunks directly using Google Gemini API (e.g., gemini-2.5-flash)
 * with timestamped output `[MM:SS] text`, supporting free Google AI Studio API keys.
 */
class GeminiApiAsrEngine(
    private val baseClient: OkHttpClient,
    private val json: Json
) {
    private val geminiClient: OkHttpClient by lazy {
        baseClient.newBuilder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .readTimeout(240, TimeUnit.SECONDS)
            .build()
    }

    companion object {
        private val TIMESTAMP_LINE_REGEX = Regex("^\\[?(?:(\\d{1,2}):)?(\\d{1,2}):(\\d{2})(?:\\.\\d+)?]?\\s*(.+)$")

        fun parseTimestampedOutput(
            rawText: String,
            offsetMs: Long,
            chunkDurationMs: Long
        ): List<RawTranscriptCue> {
            val lines = rawText.replace("\r\n", "\n")
                .lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("```") }

            val parsed = mutableListOf<Pair<Long, String>>()
            for (line in lines) {
                val m = TIMESTAMP_LINE_REGEX.find(line) ?: continue
                val h = m.groupValues[1].toLongOrNull() ?: 0L
                val min = m.groupValues[2].toLongOrNull() ?: continue
                val sec = m.groupValues[3].toLongOrNull() ?: continue
                val content = m.groupValues[4].trim()
                if (content.isNotEmpty()) {
                    val localMs = ((h * 3600L) + (min * 60L) + sec) * 1000L
                    parsed.add(localMs to content)
                }
            }

            if (parsed.size >= 2) {
                return parsed.mapIndexed { idx, (startLocal, content) ->
                    val nextLocal = parsed.getOrNull(idx + 1)?.first
                        ?: (startLocal + 5000L).coerceAtMost(chunkDurationMs.coerceAtLeast(startLocal + 2000L))
                    val endLocal = nextLocal.coerceAtLeast(startLocal + 500L)
                    RawTranscriptCue(
                        startMs = offsetMs + startLocal,
                        endMs = offsetMs + endLocal,
                        text = content
                    )
                }
            }

            // Fallback if Gemini returned plain text without timestamps
            val cleaned = lines.joinToString("\n")
            return TranscriptFormatter.splitPlainTextWithTimestamps(
                text = cleaned,
                totalDurationMs = chunkDurationMs,
                offsetMs = offsetMs
            )
        }
    }

    suspend fun transcribeChunk(
        audioFile: File,
        offsetMs: Long,
        chunkDurationMs: Long,
        settings: AppSettings
    ): List<RawTranscriptCue> = withContext(Dispatchers.IO) {
        if (settings.geminiApiKey.isBlank()) {
            throw IllegalStateException("尚未配置 Google Gemini API Key，请前往「设置」页填入（可在 aistudio.google.com 免费获取）")
        }

        val model = settings.geminiModel.ifBlank { "gemini-2.5-flash" }
        val audioBase64 = Base64.encodeToString(audioFile.readBytes(), Base64.NO_WRAP)

        val prompt = """
            请将这段中文有声书音频逐句准确转写为简体中文小说文字。
            要求：
            1. 每句占一行，行首严格按 `[MM:SS] 文本` 格式标出该句在当前音频片段中的开始时间（例如 `[00:05] 山谷中雾气弥漫。`）。
            2. 自动补全合理的中文标点符号，忠实还原旁白与人物对话，不要总结、不要省略、不要输出任何额外说明或 Markdown 代码块。
        """.trimIndent()

        val payload = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("parts", buildJsonArray {
                        add(buildJsonObject {
                            put("text", prompt)
                        })
                        add(buildJsonObject {
                            put("inline_data", buildJsonObject {
                                put("mime_type", "audio/mp4")
                                put("data", audioBase64)
                            })
                        })
                    })
                })
            })
            put("generationConfig", buildJsonObject {
                put("temperature", 0.1)
            })
        }.toString()

        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=${settings.geminiApiKey}"
        val req = Request.Builder()
            .url(url)
            .post(payload.toRequestBody("application/json".toMediaType()))
            .build()

        geminiClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Gemini 转写失败 HTTP ${resp.code}：${body.take(220)}")
            }
            val root = json.parseToJsonElement(body).jsonObject
            val parts = root["candidates"]?.jsonArray
                ?.firstOrNull()?.jsonObject
                ?.get("content")?.jsonObject
                ?.get("parts")?.jsonArray
                ?: throw IllegalStateException("Gemini 未返回转写内容")

            val fullText = parts.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
                .joinToString("\n")
                .trim()

            if (fullText.isEmpty()) {
                throw IllegalStateException("Gemini 返回文本为空")
            }

            parseTimestampedOutput(fullText, offsetMs, chunkDurationMs)
        }
    }
}
