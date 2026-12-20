package com.windtree.app.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.windtree.app.data.model.AsrEngineMode
import com.windtree.app.data.model.PageTurnMode
import com.windtree.app.data.model.ReaderTheme
import com.windtree.app.data.model.TtsEngineType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "windtree_settings")

data class AppSettings(
    // Bilibili
    val bilibiliCookie: String = "",
    // Audio defaults
    val defaultPlaybackSpeed: Float = 1.0f,
    val seekForwardSec: Int = 15,
    val seekBackwardSec: Int = 15,
    // ASR
    val asrEngineMode: AsrEngineMode = AsrEngineMode.AUTO_SUBTITLE_FIRST,
    val whisperBaseUrl: String = "https://api.siliconflow.cn/v1",
    val whisperApiKey: String = "",
    val whisperModel: String = "FunAudioLLM/SenseVoiceSmall",
    val whisperLanguage: String = "zh",
    val geminiApiKey: String = "",
    val geminiModel: String = "gemini-2.5-flash",
    // TTS
    val ttsEngineType: TtsEngineType = TtsEngineType.SYSTEM,
    val systemTtsVoice: String = "",
    val edgeTtsVoice: String = "zh-CN-XiaoxiaoNeural",
    val customTtsUrl: String = "https://api.openai.com/v1/audio/speech",
    val customTtsApiKey: String = "",
    val customTtsModel: String = "tts-1",
    val customTtsVoice: String = "alloy",
    val ttsSpeed: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    // Ebook Reader
    val readerFontSizeSp: Float = 19f,
    val readerLineHeightMultiplier: Float = 1.65f,
    val readerParagraphSpacingDp: Float = 14f,
    val readerHorizontalPaddingDp: Float = 20f,
    val readerTheme: ReaderTheme = ReaderTheme.PARCHMENT,
    val pageTurnMode: PageTurnMode = PageTurnMode.SCROLL,
    val readerBrightness: Float = -1f, // -1 means follow system
    val volumeKeyPageTurn: Boolean = true,
    // App Theme
    val darkModeFollowSystem: Boolean = true,
    val forceDarkMode: Boolean = false,
    // In-App Update (GitHub Releases)
    val githubUpdateRepo: String = "treeofwind/reading-treewind",
    val githubDownloadProxy: String = "",
    val githubToken: String = "",
    val autoCheckUpdateOnLaunch: Boolean = true
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val BILI_COOKIE = stringPreferencesKey("bili_cookie")
        val DEFAULT_SPEED = floatPreferencesKey("default_speed")
        val SEEK_FORWARD_SEC = intPreferencesKey("seek_forward_sec")
        val SEEK_BACKWARD_SEC = intPreferencesKey("seek_backward_sec")

        val ASR_MODE = stringPreferencesKey("asr_mode")
        val WHISPER_BASE_URL = stringPreferencesKey("whisper_base_url")
        val WHISPER_API_KEY = stringPreferencesKey("whisper_api_key")
        val WHISPER_MODEL = stringPreferencesKey("whisper_model")
        val WHISPER_LANGUAGE = stringPreferencesKey("whisper_language")
        val GEMINI_API_KEY = stringPreferencesKey("gemini_api_key")
        val GEMINI_MODEL = stringPreferencesKey("gemini_model")

        val TTS_ENGINE = stringPreferencesKey("tts_engine")
        val SYSTEM_TTS_VOICE = stringPreferencesKey("system_tts_voice")
        val EDGE_TTS_VOICE = stringPreferencesKey("edge_tts_voice")
        val CUSTOM_TTS_URL = stringPreferencesKey("custom_tts_url")
        val CUSTOM_TTS_API_KEY = stringPreferencesKey("custom_tts_api_key")
        val CUSTOM_TTS_MODEL = stringPreferencesKey("custom_tts_model")
        val CUSTOM_TTS_VOICE = stringPreferencesKey("custom_tts_voice")
        val TTS_SPEED = floatPreferencesKey("tts_speed")
        val TTS_PITCH = floatPreferencesKey("tts_pitch")

        val READER_FONT_SIZE = floatPreferencesKey("reader_font_size")
        val READER_LINE_HEIGHT = floatPreferencesKey("reader_line_height")
        val READER_PARA_SPACING = floatPreferencesKey("reader_para_spacing")
        val READER_PADDING_H = floatPreferencesKey("reader_padding_h")
        val READER_THEME = stringPreferencesKey("reader_theme")
        val PAGE_TURN_MODE = stringPreferencesKey("page_turn_mode")
        val READER_BRIGHTNESS = floatPreferencesKey("reader_brightness")
        val VOLUME_KEY_TURN = booleanPreferencesKey("volume_key_turn")

        val DARK_FOLLOW_SYSTEM = booleanPreferencesKey("dark_follow_system")
        val FORCE_DARK = booleanPreferencesKey("force_dark")

        val GITHUB_REPO = stringPreferencesKey("github_update_repo")
        val GITHUB_PROXY = stringPreferencesKey("github_download_proxy")
        val GITHUB_TOKEN = stringPreferencesKey("github_token")
        val AUTO_CHECK_UPDATE = booleanPreferencesKey("auto_check_update")
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            bilibiliCookie = prefs[Keys.BILI_COOKIE] ?: "",
            defaultPlaybackSpeed = prefs[Keys.DEFAULT_SPEED] ?: 1.0f,
            seekForwardSec = prefs[Keys.SEEK_FORWARD_SEC] ?: 15,
            seekBackwardSec = prefs[Keys.SEEK_BACKWARD_SEC] ?: 15,
            asrEngineMode = AsrEngineMode.fromString(prefs[Keys.ASR_MODE] ?: ""),
            whisperBaseUrl = prefs[Keys.WHISPER_BASE_URL] ?: "https://api.siliconflow.cn/v1",
            whisperApiKey = prefs[Keys.WHISPER_API_KEY] ?: "",
            whisperModel = prefs[Keys.WHISPER_MODEL] ?: "FunAudioLLM/SenseVoiceSmall",
            whisperLanguage = prefs[Keys.WHISPER_LANGUAGE] ?: "zh",
            geminiApiKey = prefs[Keys.GEMINI_API_KEY] ?: "",
            geminiModel = prefs[Keys.GEMINI_MODEL] ?: "gemini-2.5-flash",
            ttsEngineType = TtsEngineType.fromString(prefs[Keys.TTS_ENGINE] ?: ""),
            systemTtsVoice = prefs[Keys.SYSTEM_TTS_VOICE] ?: "",
            edgeTtsVoice = prefs[Keys.EDGE_TTS_VOICE] ?: "zh-CN-XiaoxiaoNeural",
            customTtsUrl = prefs[Keys.CUSTOM_TTS_URL] ?: "https://api.openai.com/v1/audio/speech",
            customTtsApiKey = prefs[Keys.CUSTOM_TTS_API_KEY] ?: "",
            customTtsModel = prefs[Keys.CUSTOM_TTS_MODEL] ?: "tts-1",
            customTtsVoice = prefs[Keys.CUSTOM_TTS_VOICE] ?: "alloy",
            ttsSpeed = prefs[Keys.TTS_SPEED] ?: 1.0f,
            ttsPitch = prefs[Keys.TTS_PITCH] ?: 1.0f,
            readerFontSizeSp = prefs[Keys.READER_FONT_SIZE] ?: 19f,
            readerLineHeightMultiplier = prefs[Keys.READER_LINE_HEIGHT] ?: 1.65f,
            readerParagraphSpacingDp = prefs[Keys.READER_PARA_SPACING] ?: 14f,
            readerHorizontalPaddingDp = prefs[Keys.READER_PADDING_H] ?: 20f,
            readerTheme = ReaderTheme.fromString(prefs[Keys.READER_THEME] ?: ""),
            pageTurnMode = PageTurnMode.fromString(prefs[Keys.PAGE_TURN_MODE] ?: ""),
            readerBrightness = prefs[Keys.READER_BRIGHTNESS] ?: -1f,
            volumeKeyPageTurn = prefs[Keys.VOLUME_KEY_TURN] ?: true,
            darkModeFollowSystem = prefs[Keys.DARK_FOLLOW_SYSTEM] ?: true,
            forceDarkMode = prefs[Keys.FORCE_DARK] ?: false,
            githubUpdateRepo = prefs[Keys.GITHUB_REPO] ?: "treeofwind/reading-treewind",
            githubDownloadProxy = prefs[Keys.GITHUB_PROXY] ?: "",
            githubToken = prefs[Keys.GITHUB_TOKEN] ?: "",
            autoCheckUpdateOnLaunch = prefs[Keys.AUTO_CHECK_UPDATE] ?: true
        )
    }

    suspend fun getSettings(): AppSettings = settingsFlow.first()

    suspend fun updateBilibiliCookie(cookie: String) {
        context.dataStore.edit { it[Keys.BILI_COOKIE] = cookie.trim() }
    }

    suspend fun updateAsrConfig(
        mode: AsrEngineMode,
        baseUrl: String,
        apiKey: String,
        model: String,
        geminiApiKey: String = "",
        geminiModel: String = "gemini-2.5-flash"
    ) {
        context.dataStore.edit {
            it[Keys.ASR_MODE] = mode.name
            it[Keys.WHISPER_BASE_URL] = baseUrl.trim().trimEnd('/')
            it[Keys.WHISPER_API_KEY] = apiKey.trim()
            it[Keys.WHISPER_MODEL] = model.trim().ifEmpty { "FunAudioLLM/SenseVoiceSmall" }
            it[Keys.GEMINI_API_KEY] = geminiApiKey.trim()
            it[Keys.GEMINI_MODEL] = geminiModel.trim().ifEmpty { "gemini-2.5-flash" }
        }
    }

    suspend fun updateTtsConfig(
        engineType: TtsEngineType,
        edgeVoice: String,
        systemVoice: String,
        speed: Float,
        pitch: Float,
        customUrl: String,
        customApiKey: String,
        customModel: String,
        customVoice: String
    ) {
        context.dataStore.edit {
            it[Keys.TTS_ENGINE] = engineType.name
            it[Keys.EDGE_TTS_VOICE] = edgeVoice
            it[Keys.SYSTEM_TTS_VOICE] = systemVoice
            it[Keys.TTS_SPEED] = speed.coerceIn(0.5f, 2.5f)
            it[Keys.TTS_PITCH] = pitch.coerceIn(0.5f, 2.0f)
            it[Keys.CUSTOM_TTS_URL] = customUrl.trim()
            it[Keys.CUSTOM_TTS_API_KEY] = customApiKey.trim()
            it[Keys.CUSTOM_TTS_MODEL] = customModel.trim().ifEmpty { "tts-1" }
            it[Keys.CUSTOM_TTS_VOICE] = customVoice.trim().ifEmpty { "alloy" }
        }
    }

    suspend fun updateTtsSpeedAndPitch(speed: Float, pitch: Float) {
        context.dataStore.edit {
            it[Keys.TTS_SPEED] = speed.coerceIn(0.5f, 2.5f)
            it[Keys.TTS_PITCH] = pitch.coerceIn(0.5f, 2.0f)
        }
    }

    suspend fun updateTtsEngine(engineType: TtsEngineType) {
        context.dataStore.edit { it[Keys.TTS_ENGINE] = engineType.name }
    }

    suspend fun updateEdgeTtsVoice(voice: String) {
        context.dataStore.edit { it[Keys.EDGE_TTS_VOICE] = voice }
    }

    suspend fun updateReaderStyle(
        fontSizeSp: Float? = null,
        lineHeight: Float? = null,
        paraSpacing: Float? = null,
        horizontalPadding: Float? = null,
        theme: ReaderTheme? = null,
        pageTurnMode: PageTurnMode? = null,
        brightness: Float? = null,
        volumeKeyTurn: Boolean? = null
    ) {
        context.dataStore.edit { prefs ->
            fontSizeSp?.let { prefs[Keys.READER_FONT_SIZE] = it.coerceIn(13f, 32f) }
            lineHeight?.let { prefs[Keys.READER_LINE_HEIGHT] = it.coerceIn(1.2f, 2.4f) }
            paraSpacing?.let { prefs[Keys.READER_PARA_SPACING] = it.coerceIn(4f, 32f) }
            horizontalPadding?.let { prefs[Keys.READER_PADDING_H] = it.coerceIn(8f, 40f) }
            theme?.let { prefs[Keys.READER_THEME] = it.name }
            pageTurnMode?.let { prefs[Keys.PAGE_TURN_MODE] = it.name }
            brightness?.let { prefs[Keys.READER_BRIGHTNESS] = it }
            volumeKeyTurn?.let { prefs[Keys.VOLUME_KEY_TURN] = it }
        }
    }

    suspend fun updateAudioSeekSteps(forwardSec: Int, backwardSec: Int) {
        context.dataStore.edit {
            it[Keys.SEEK_FORWARD_SEC] = forwardSec.coerceIn(5, 60)
            it[Keys.SEEK_BACKWARD_SEC] = backwardSec.coerceIn(5, 60)
        }
    }

    suspend fun updateAppTheme(followSystem: Boolean, forceDark: Boolean) {
        context.dataStore.edit {
            it[Keys.DARK_FOLLOW_SYSTEM] = followSystem
            it[Keys.FORCE_DARK] = forceDark
        }
    }

    suspend fun updateGithubUpdateConfig(
        repo: String,
        proxy: String,
        token: String,
        autoCheck: Boolean
    ) {
        context.dataStore.edit {
            it[Keys.GITHUB_REPO] = repo.trim().ifBlank { "treeofwind/reading-treewind" }
            it[Keys.GITHUB_PROXY] = proxy.trim()
            it[Keys.GITHUB_TOKEN] = token.trim()
            it[Keys.AUTO_CHECK_UPDATE] = autoCheck
        }
    }
}
