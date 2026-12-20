package com.windtree.app.tts

import com.windtree.app.data.local.AppSettings

interface TtsEngine {
    suspend fun speak(text: String, settings: AppSettings): Boolean
    fun stop()
    fun release()
}
