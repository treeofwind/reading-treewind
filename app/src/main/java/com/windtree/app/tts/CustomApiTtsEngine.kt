package com.windtree.app.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import com.windtree.app.data.local.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume

class CustomApiTtsEngine(
    private val context: Context,
    private val okHttpClient: OkHttpClient
) : TtsEngine {

    @Volatile
    private var activePlayer: MediaPlayer? = null

    override suspend fun speak(text: String, settings: AppSettings): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return true
        if (settings.customTtsUrl.isBlank()) {
            throw IllegalStateException("请先在「设置」中配置自定义 TTS 接口地址")
        }

        val audioFile = withContext(Dispatchers.IO) {
            val payload = buildJsonObject {
                put("model", settings.customTtsModel.ifBlank { "tts-1" })
                put("voice", settings.customTtsVoice.ifBlank { "alloy" })
                put("input", clean)
                put("speed", settings.ttsSpeed.toDouble())
                put("response_format", "mp3")
            }.toString()

            val reqBuilder = Request.Builder()
                .url(settings.customTtsUrl)
                .post(payload.toRequestBody("application/json".toMediaType()))
            if (settings.customTtsApiKey.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer ${settings.customTtsApiKey}")
            }

            okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    val err = resp.body?.string().orEmpty().take(120)
                    throw IllegalStateException("TTS 接口返回 HTTP ${resp.code}：$err")
                }
                val bytes = resp.body?.bytes() ?: throw IllegalStateException("TTS 返回空音频")
                val f = File(context.cacheDir, "custom_tts_${System.currentTimeMillis()}.mp3")
                FileOutputStream(f).use { it.write(bytes) }
                f
            }
        }

        return try {
            playFile(audioFile)
        } finally {
            runCatching { audioFile.delete() }
        }
    }

    private suspend fun playFile(file: File): Boolean = suspendCancellableCoroutine { cont ->
        val mp = MediaPlayer()
        activePlayer = mp
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            mp.setDataSource(file.absolutePath)
            mp.setOnCompletionListener {
                activePlayer = null
                runCatching { mp.release() }
                if (cont.isActive) cont.resume(true)
            }
            mp.setOnErrorListener { _, _, _ ->
                activePlayer = null
                runCatching { mp.release() }
                if (cont.isActive) cont.resume(false)
                true
            }
            cont.invokeOnCancellation {
                activePlayer = null
                runCatching {
                    if (mp.isPlaying) mp.stop()
                    mp.release()
                }
            }
            mp.prepare()
            mp.start()
        } catch (_: Exception) {
            activePlayer = null
            runCatching { mp.release() }
            if (cont.isActive) cont.resume(false)
        }
    }

    override fun stop() {
        activePlayer?.let { mp ->
            runCatching {
                if (mp.isPlaying) mp.stop()
                mp.release()
            }
        }
        activePlayer = null
    }

    override fun release() = stop()
}
