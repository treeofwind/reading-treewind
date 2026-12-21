package com.windtree.app.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import com.windtree.app.data.local.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Microsoft Edge Neural TTS WebSocket client for natural human-like Chinese audiobook voices
 * (e.g., zh-CN-XiaoxiaoNeural, zh-CN-YunxiNeural, zh-CN-YunjianNeural).
 */
class EdgeTtsEngine(
    private val context: Context,
    private val okHttpClient: OkHttpClient
) : TtsEngine {

    companion object {
        private const val TRUSTED_CLIENT_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
        private const val CHROMIUM_FULL_VERSION = "130.0.2849.68"
        private const val WIN_EPOCH_OFFSET_SEC = 11644473600L

        fun generateSecMsGec(unixTimeSec: Long = System.currentTimeMillis() / 1000L): String {
            var ticks = unixTimeSec + WIN_EPOCH_OFFSET_SEC
            ticks -= ticks % 300L
            val ticks100ns = ticks * 10_000_000L
            val strToHash = "${ticks100ns}$TRUSTED_CLIENT_TOKEN"
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(strToHash.toByteArray(Charsets.US_ASCII))
            return digest.joinToString("") { "%02X".format(it) }
        }

        private fun escapeXml(input: String): String {
            return input
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;")
        }
    }

    @Volatile
    private var activePlayer: MediaPlayer? = null
    @Volatile
    private var activeSocket: WebSocket? = null

    override suspend fun speak(text: String, settings: AppSettings): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return true

        val mp3Bytes = synthesizeMp3(clean, settings)
        if (mp3Bytes.isEmpty()) return false

        val tempFile = withContext(Dispatchers.IO) {
            val f = File(context.cacheDir, "edge_tts_${System.currentTimeMillis()}.mp3")
            FileOutputStream(f).use { it.write(mp3Bytes) }
            f
        }

        return try {
            playAudioFile(tempFile)
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    private suspend fun synthesizeMp3(text: String, settings: AppSettings): ByteArray =
        suspendCancellableCoroutine { cont ->
            val connId = UUID.randomUUID().toString().replace("-", "")
            val gec = generateSecMsGec()
            val url =
                "wss://speech.platform.bing.com/consumer/speech/synthesize/readaloud/edge/v1" +
                    "?TrustedClientToken=$TRUSTED_CLIENT_TOKEN" +
                    "&ConnectionId=$connId" +
                    "&Sec-MS-GEC=$gec" +
                    "&Sec-MS-GEC-Version=1-$CHROMIUM_FULL_VERSION"

            val muid = UUID.randomUUID().toString().replace("-", "").uppercase(Locale.US)
            val req = Request.Builder()
                .url(url)
                .header("Pragma", "no-cache")
                .header("Cache-Control", "no-cache")
                .header("Origin", "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold")
                .header("Cookie", "muid=$muid;")
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36 Edg/130.0.0.0"
                )
                .build()

            val audioOut = ByteArrayOutputStream()
            val voice = settings.edgeTtsVoice.ifBlank { "zh-CN-XiaoxiaoNeural" }
            val ratePct = ((settings.ttsSpeed - 1.0f) * 100f).toInt().coerceIn(-50, 120)
            val rateStr = if (ratePct >= 0) "+$ratePct%" else "$ratePct%"
            val pitchHz = ((settings.ttsPitch - 1.0f) * 50f).toInt().coerceIn(-30, 30)
            val pitchStr = if (pitchHz >= 0) "+${pitchHz}Hz" else "${pitchHz}Hz"

            val ws = okHttpClient.newWebSocket(req, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val configMsg =
                        "Content-Type:application/json; charset=utf-8\r\n" +
                            "Path:speech.config\r\n\r\n" +
                            """{"context":{"synthesis":{"audio":{"metadataoptions":{"sentenceBoundaryEnabled":"false","wordBoundaryEnabled":"false"},"outputFormat":"audio-24khz-48kbitrate-mono-mp3"}}}}"""
                    webSocket.send(configMsg)

                    val reqId = UUID.randomUUID().toString().replace("-", "")
                    val ssml =
                        "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='zh-CN'>" +
                            "<voice name='$voice'>" +
                            "<prosody pitch='$pitchStr' rate='$rateStr' volume='+0%'>" +
                            escapeXml(text) +
                            "</prosody></voice></speak>"
                    val ssmlMsg =
                        "X-RequestId:$reqId\r\n" +
                            "Content-Type:application/ssml+xml\r\n" +
                            "Path:ssml\r\n\r\n$ssml"
                    webSocket.send(ssmlMsg)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    val arr = bytes.toByteArray()
                    if (arr.size < 2) return
                    val headerLen = ((arr[0].toInt() and 0xFF) shl 8) or (arr[1].toInt() and 0xFF)
                    val audioStart = 2 + headerLen
                    if (audioStart < arr.size) {
                        audioOut.write(arr, audioStart, arr.size - audioStart)
                    }
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (text.contains("Path:turn.end")) {
                        webSocket.close(1000, "done")
                        if (cont.isActive) {
                            cont.resume(audioOut.toByteArray())
                        }
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (cont.isActive) {
                        val code = response?.code?.let { " (HTTP $it)" } ?: ""
                        cont.resumeWithException(IllegalStateException("Edge-TTS 连接失败$code：${t.message}"))
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (cont.isActive) {
                        val data = audioOut.toByteArray()
                        if (data.isNotEmpty()) {
                            cont.resume(data)
                        } else {
                            cont.resumeWithException(IllegalStateException("Edge-TTS 未返回音频数据"))
                        }
                    }
                }
            })

            activeSocket = ws
            cont.invokeOnCancellation {
                runCatching { ws.cancel() }
                activeSocket = null
            }
        }

    private suspend fun playAudioFile(file: File): Boolean = suspendCancellableCoroutine { cont ->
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
        } catch (e: Exception) {
            activePlayer = null
            runCatching { mp.release() }
            if (cont.isActive) cont.resume(false)
        }
    }

    override fun stop() {
        runCatching { activeSocket?.cancel() }
        activeSocket = null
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
