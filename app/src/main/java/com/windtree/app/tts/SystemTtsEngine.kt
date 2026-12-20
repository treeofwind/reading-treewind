package com.windtree.app.tts

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.windtree.app.data.local.AppSettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume

class SystemTtsEngine(private val context: Context) : TtsEngine {

    private var tts: TextToSpeech? = null
    private var initDeferred: CompletableDeferred<Boolean>? = null

    @Volatile
    private var activeCallback: ((Boolean) -> Unit)? = null

    private suspend fun ensureInitialized(): TextToSpeech {
        tts?.let { existing ->
            if (initDeferred?.await() == true) return existing
        }

        val deferred = CompletableDeferred<Boolean>()
        initDeferred = deferred

        val engine = TextToSpeech(context.applicationContext) { status ->
            deferred.complete(status == TextToSpeech.SUCCESS)
        }
        tts = engine

        val ok = deferred.await()
        if (!ok) {
            throw IllegalStateException("系统 TTS 初始化失败，请在手机系统设置中检查「文字转语音」引擎")
        }

        val zhResult = engine.setLanguage(Locale.CHINA)
        if (zhResult == TextToSpeech.LANG_MISSING_DATA || zhResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            engine.setLanguage(Locale.getDefault())
        }

        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit

            override fun onDone(utteranceId: String?) {
                val cb = activeCallback
                activeCallback = null
                cb?.invoke(true)
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                val cb = activeCallback
                activeCallback = null
                cb?.invoke(false)
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                val cb = activeCallback
                activeCallback = null
                cb?.invoke(false)
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                val cb = activeCallback
                activeCallback = null
                cb?.invoke(false)
            }
        })

        return engine
    }

    override suspend fun speak(text: String, settings: AppSettings): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return true
        val engine = ensureInitialized()

        engine.setSpeechRate(settings.ttsSpeed.coerceIn(0.5f, 2.5f))
        engine.setPitch(settings.ttsPitch.coerceIn(0.5f, 2.0f))

        if (settings.systemTtsVoice.isNotBlank()) {
            engine.voices?.firstOrNull { it.name == settings.systemTtsVoice }?.let {
                engine.voice = it
            }
        }

        // Split overly long paragraphs cleanly for Android TextToSpeech input length limit
        val maxLen = TextToSpeech.getMaxSpeechInputLength().coerceAtMost(1500)
        val chunks = if (clean.length <= maxLen) {
            listOf(clean)
        } else {
            clean.chunked(maxLen)
        }

        for (chunk in chunks) {
            val done = speakSingleChunk(engine, chunk)
            if (!done) return false
        }
        return true
    }

    private suspend fun speakSingleChunk(engine: TextToSpeech, chunk: String): Boolean =
        suspendCancellableCoroutine { cont ->
            val utteranceId = UUID.randomUUID().toString()
            activeCallback = { success ->
                if (cont.isActive) cont.resume(success)
            }
            cont.invokeOnCancellation {
                activeCallback = null
                runCatching { engine.stop() }
            }
            val params = Bundle()
            val ret = engine.speak(chunk, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
            if (ret != TextToSpeech.SUCCESS) {
                activeCallback = null
                if (cont.isActive) cont.resume(false)
            }
        }

    override fun stop() {
        val cb = activeCallback
        activeCallback = null
        cb?.invoke(false)
        runCatching { tts?.stop() }
    }

    override fun release() {
        stop()
        runCatching { tts?.shutdown() }
        tts = null
        initDeferred = null
    }
}
