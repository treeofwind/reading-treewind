package com.windtree.app.data.model

enum class BookType(val label: String) {
    BILIBILI_AUDIO("B站有声书"),
    LOCAL_TXT("TXT电子书"),
    LOCAL_EPUB("EPUB电子书");

    val isAudio: Boolean get() = this == BILIBILI_AUDIO
    val isEbook: Boolean get() = this == LOCAL_TXT || this == LOCAL_EPUB

    companion object {
        fun fromString(value: String): BookType =
            entries.find { it.name == value } ?: BILIBILI_AUDIO
    }
}

enum class CacheStatus(val label: String) {
    NONE("未缓存"),
    DOWNLOADING("缓存中"),
    CACHED("已缓存"),
    FAILED("缓存失败");

    companion object {
        fun fromString(value: String): CacheStatus =
            entries.find { it.name == value } ?: NONE
    }
}

enum class TranscriptStatus(val label: String) {
    NONE("未转写"),
    FETCHING("获取字幕中"),
    TRANSCRIBING("语音转写中"),
    COMPLETED("已有文字稿"),
    FAILED("转写失败");

    companion object {
        fun fromString(value: String): TranscriptStatus =
            entries.find { it.name == value } ?: NONE
    }
}

enum class AsrEngineMode(val label: String, val description: String) {
    AUTO_SUBTITLE_FIRST("智能优先（字幕 → 转写）", "优先提取B站原生/AI字幕，无字幕时自动使用已配置的AI转写引擎"),
    WHISPER_API("Whisper 兼容接口 (硅基流动/Groq)", "支持硅基流动 SenseVoice / Groq / OpenAI / 自建 Faster-Whisper"),
    GEMINI_API("Google Gemini 音频转写", "使用 Google AI Studio 免费 Gemini API Key 直接转写并打时间轴");

    companion object {
        fun fromString(value: String): AsrEngineMode =
            entries.find { it.name == value } ?: AUTO_SUBTITLE_FIRST
    }
}

enum class TtsEngineType(val label: String, val description: String) {
    SYSTEM("系统 TTS", "使用手机内置或已安装的离线语音引擎（如讯飞/MultiTTS）"),
    EDGE_TTS("在线自然人声 (Edge-TTS)", "高自然度神经网络中文语音，支持多主播音色"),
    CUSTOM_API("自定义 TTS 接口", "兼容 OpenAI `/v1/audio/speech` 的任意语音服务");

    companion object {
        fun fromString(value: String): TtsEngineType =
            entries.find { it.name == value } ?: SYSTEM
    }
}

enum class ReaderTheme(
    val label: String,
    val backgroundHex: Long,
    val textHex: Long,
    val secondaryTextHex: Long,
    val highlightHex: Long
) {
    PAPER_WHITE("洁白", 0xFFFAFBF8, 0xFF1E221F, 0xFF6B736E, 0xFFD8F3DC),
    EYE_GREEN("护眼绿", 0xFFE3EDCD, 0xFF202B1E, 0xFF5A6B57, 0xFFC5E1A5),
    PARCHMENT("羊皮纸", 0xFFF4ECD8, 0xFF3B2F20, 0xFF7B6B56, 0xFFE6D3A7),
    DARK_NIGHT("深邃夜", 0xFF161B18, 0xFFD2DAD4, 0xFF839188, 0xFF274235),
    OLED_BLACK("纯黑", 0xFF000000, 0xFFC4CCC6, 0xFF758079, 0xFF1F382C);

    companion object {
        fun fromString(value: String): ReaderTheme =
            entries.find { it.name == value } ?: PARCHMENT
    }
}

enum class PageTurnMode(val label: String) {
    SCROLL("上下滚动"),
    PAGED("左右翻页");

    companion object {
        fun fromString(value: String): PageTurnMode =
            entries.find { it.name == value } ?: SCROLL
    }
}
