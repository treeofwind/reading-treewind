package com.windtree.app.asr

import com.windtree.app.data.local.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

class WhisperApiAsrEngine(
    private val baseClient: OkHttpClient,
    private val json: Json
) {
    private val asrClient: OkHttpClient by lazy {
        baseClient.newBuilder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .readTimeout(240, TimeUnit.SECONDS)
            .build()
    }

    suspend fun transcribeChunk(
        audioFile: File,
        offsetMs: Long,
        chunkDurationMs: Long,
        settings: AppSettings
    ): List<RawTranscriptCue> = withContext(Dispatchers.IO) {
        if (settings.whisperApiKey.isBlank()) {
            throw IllegalStateException("尚未配置语音转文字 API Key，请前往「设置」页填写（支持 OpenAI / Groq / 硅基流动 / 自建 Whisper）")
        }

        val endpoint = buildEndpoint(settings.whisperBaseUrl)
        val mediaType = "audio/mp4".toMediaType()
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", audioFile.name, audioFile.asRequestBody(mediaType))
            .addFormDataPart("model", settings.whisperModel.ifBlank { "whisper-1" })
            .addFormDataPart("response_format", "verbose_json")
            .apply {
                if (settings.whisperLanguage.isNotBlank()) {
                    addFormDataPart("language", settings.whisperLanguage)
                }
            }
            .build()

        val req = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer ${settings.whisperApiKey}")
            .post(multipart)
            .build()

        asrClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("转写接口错误 HTTP ${resp.code}：${body.take(180)}")
            }

            val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                ?: return@withContext TranscriptFormatter.splitPlainTextWithTimestamps(
                    text = body,
                    totalDurationMs = chunkDurationMs,
                    offsetMs = offsetMs
                )

            val segments = root["segments"]?.jsonArray
            if (segments != null && segments.isNotEmpty()) {
                val cues = segments.mapNotNull { elem ->
                    val obj = elem.jsonObject
                    val startSec = obj["start"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                    val endSec = obj["end"]?.jsonPrimitive?.doubleOrNull ?: startSec
                    val text = obj["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (text.isEmpty()) return@mapNotNull null
                    RawTranscriptCue(
                        startMs = offsetMs + (startSec * 1000.0).toLong(),
                        endMs = offsetMs + (endSec * 1000.0).toLong(),
                        text = text
                    )
                }
                if (cues.isNotEmpty()) return@withContext cues
            }

            val plainText = root["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
            TranscriptFormatter.splitPlainTextWithTimestamps(
                text = plainText,
                totalDurationMs = chunkDurationMs,
                offsetMs = offsetMs
            )
        }
    }

    private fun buildEndpoint(baseUrl: String): String {
        val clean = baseUrl.trim().trimEnd('/')
        return when {
            clean.endsWith("/audio/transcriptions") -> clean
            clean.endsWith("/v1") -> "$clean/audio/transcriptions"
            else -> "$clean/audio/transcriptions"
        }
    }
}
