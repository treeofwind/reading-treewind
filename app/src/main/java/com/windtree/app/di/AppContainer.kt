package com.windtree.app.di

import android.content.Context
import com.windtree.app.asr.GeminiApiAsrEngine
import com.windtree.app.asr.TranscriptManager
import com.windtree.app.asr.WhisperApiAsrEngine
import com.windtree.app.data.bilibili.BilibiliApiClient
import com.windtree.app.data.bilibili.BilibiliAuthManager
import com.windtree.app.data.bilibili.BilibiliWbiSigner
import com.windtree.app.data.local.SettingsRepository
import com.windtree.app.data.local.WindTreeDatabase
import com.windtree.app.data.repository.LibraryRepository
import com.windtree.app.ebook.LocalBookImporter
import com.windtree.app.player.AudioCacheManager
import com.windtree.app.player.AudioPlayerController
import com.windtree.app.tts.TtsPlaybackController
import com.windtree.app.updater.AppUpdater
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext

    val json: Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
    }

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    val database: WindTreeDatabase = WindTreeDatabase.getInstance(appContext)
    val settingsRepository: SettingsRepository = SettingsRepository(appContext)
    val libraryRepository: LibraryRepository = LibraryRepository(database)

    val bilibiliWbiSigner: BilibiliWbiSigner = BilibiliWbiSigner(okHttpClient, json)
    val bilibiliAuthManager: BilibiliAuthManager = BilibiliAuthManager(okHttpClient, json, bilibiliWbiSigner)
    val bilibiliApiClient: BilibiliApiClient = BilibiliApiClient(
        client = okHttpClient,
        json = json,
        wbiSigner = bilibiliWbiSigner,
        settingsRepository = settingsRepository
    )

    val audioCacheManager: AudioCacheManager = AudioCacheManager(
        context = appContext,
        okHttpClient = okHttpClient,
        bilibiliApiClient = bilibiliApiClient,
        libraryRepository = libraryRepository
    )

    val audioPlayerController: AudioPlayerController = AudioPlayerController(
        context = appContext,
        libraryRepository = libraryRepository,
        bilibiliApiClient = bilibiliApiClient,
        settingsRepository = settingsRepository
    )

    val whisperApiAsrEngine: WhisperApiAsrEngine = WhisperApiAsrEngine(okHttpClient, json)
    val geminiApiAsrEngine: GeminiApiAsrEngine = GeminiApiAsrEngine(okHttpClient, json)
    val transcriptManager: TranscriptManager = TranscriptManager(
        context = appContext,
        bilibiliApiClient = bilibiliApiClient,
        bilibiliAuthManager = bilibiliAuthManager,
        audioCacheManager = audioCacheManager,
        whisperApiAsrEngine = whisperApiAsrEngine,
        geminiApiAsrEngine = geminiApiAsrEngine,
        libraryRepository = libraryRepository,
        settingsRepository = settingsRepository
    )

    val localBookImporter: LocalBookImporter = LocalBookImporter(
        context = appContext,
        libraryRepository = libraryRepository
    )

    val ttsPlaybackController: TtsPlaybackController = TtsPlaybackController(
        context = appContext,
        okHttpClient = okHttpClient,
        libraryRepository = libraryRepository,
        settingsRepository = settingsRepository,
        audioPlayerController = audioPlayerController
    )

    val appUpdater: AppUpdater = AppUpdater(
        context = appContext,
        okHttpClient = okHttpClient,
        json = json,
        settingsRepository = settingsRepository
    )

    init {
        audioPlayerController.onBeforeStartAudio = {
            if (ttsPlaybackController.state.value.isActive) {
                ttsPlaybackController.stop()
            }
        }
    }
}
