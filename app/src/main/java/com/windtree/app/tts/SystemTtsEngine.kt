package com.windtree.app.tts

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.windtree.app.data.local.AppSettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume

class SystemTtsEngine(private val context: Context) : TtsEngine {

    private var tts: TextToSpeech? = null
    private var initDeferred: CompletableDeferred<Boolean>? = null

    @Volatile
    private var activeCallback: ((Boolean) -> Unit)? = null

    private suspend fun ensureInitialized(): TextToSpeech {
        val existing = tts
        val existingDeferred = initDeferred
        if (existing != null && existingDeferred != null) {
            if (existingDeferred.await()) return existing
        }

        // First try default system TTS engine
        val defaultEngine = tryInitEngine(enginePackage = null)
        if (defaultEngine != null) return defaultEngine

        // Fallback: query all installed TTS services (needs <queries> TTS_SERVICE in Manifest on Android 11+)
        val candidates = queryInstalledTtsPackages()
        for (pkg in candidates) {
            val engine = tryInitEngine(enginePackage = pkg)
            if (engine != null) return engine
        }

        val hint = if (candidates.isEmpty()) {
            "手机未检测到可用的系统文字转语音(TTS)引擎，可点击下方「Edge人声」在线朗读，或安装 MultiTTS / 讯飞语记 后在系统设置→无障碍→文字转语音中启用"
        } else {
            "系统 TTS 初始化失败（已发现 ${candidates.size} 个引擎但均未就绪），建议先切换到「Edge人声」或在手机系统设置→文字转语音中检查默认引擎"
        }
        throw IllegalStateException(hint)
    }

    private suspend fun tryInitEngine(enginePackage: String?): TextToSpeech? =
        withContext(Dispatchers.Main.immediate) {
            val deferred = CompletableDeferred<Boolean>()
            val engine = if (enginePackage == null) {
                TextToSpeech(context.applicationContext) { status ->
                    deferred.complete(status == TextToSpeech.SUCCESS)
                }
            } else {
                TextToSpeech(context.applicationContext, { status ->
                    deferred.complete(status == TextToSpeech.SUCCESS)
                }, enginePackage)
            }

            val ok = deferred.await()
            if (!ok) {
                runCatching { engine.shutdown() }
                return@withContext null
            }

            val zhResult = engine.setLanguage(Locale.CHINA)
            if (zhResult == TextToSpeech.LANG_MISSING_DATA || zhResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                val scResult = engine.setLanguage(Locale.SIMPLIFIED_CHINESE)
                if (scResult == TextToSpeech.LANG_MISSING_DATA || scResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                    engine.setLanguage(Locale.getDefault())
                }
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

            tts = engine
            initDeferred = deferred
            engine
        }

    private fun queryInstalledTtsPackages(): List<String> {
        return runCatching {
            val intent = Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE)
            @Suppress("DEPRECATION")
            val services = context.packageManager.queryIntentServices(intent, 0)
            services.mapNotNull { it.serviceInfo?.packageName }.distinct()
        }.getOrDefault(emptyList())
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
