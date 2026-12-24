package com.windtree.app

import com.windtree.app.asr.GeminiApiAsrEngine
import com.windtree.app.asr.RawTranscriptCue
import com.windtree.app.asr.TranscriptFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptFormatterTest {

    @Test
    fun parseSrtAndFindActiveSegment() {
        val srt = """
            1
            00:00:01,000 --> 00:00:04,500
            欢迎收听风树有声书。

            2
            00:00:06,200 --> 00:00:10,000
            今天我们继续讲第一章的故事。
        """.trimIndent()

        val cues = TranscriptFormatter.parseSrtOrLrcOrPlainText(srt, 60_000L)
        assertEquals(2, cues.size)
        assertEquals(1000L, cues[0].startMs)
        assertEquals(6200L, cues[1].startMs)

        val segments = TranscriptFormatter.formatToNovelSegments("b1", "i1", cues)
        assertEquals(2, segments.size)
        // Gap is 1700ms >= 1400ms so paragraphBreak should be true
        assertTrue(segments[1].paragraphBreak)

        assertEquals(0, TranscriptFormatter.findActiveSegmentIndex(segments, 2500L))
        assertEquals(1, TranscriptFormatter.findActiveSegmentIndex(segments, 7000L))

        val exported = TranscriptFormatter.exportAsNovelText("第1集", segments)
        assertTrue(exported.contains("欢迎收听风树有声书"))
        assertTrue(exported.contains("今天我们继续讲第一章的故事"))
    }

    @Test
    fun parseLrcFormat() {
        val lrc = """
            [00:05.50]夜色渐深。
            [00:12.00]风声掠过古树。
        """.trimIndent()

        val cues = TranscriptFormatter.parseSrtOrLrcOrPlainText(lrc, 30_000L)
        assertEquals(2, cues.size)
        assertEquals(5500L, cues[0].startMs)
        assertEquals(12000L, cues[1].startMs)
    }

    @Test
    fun splitPlainTextDistributesTimestamps() {
        val plain = "第一句话结束。第二句话开始！第三句话收尾？"
        val cues = TranscriptFormatter.splitPlainTextWithTimestamps(plain, 9000L)
        assertEquals(3, cues.size)
        assertTrue(cues[0].startMs == 0L)
        assertTrue(cues[2].endMs >= 8500L)
    }

    @Test
    fun parseGeminiTimestampedTranscript() {
        val output = """
            [00:02] 风吹过竹林，沙沙作响。
            [00:08] “你是何人？”少年喝道。
            [00:15] 雾气中走出一名白衣老者。
        """.trimIndent()
        val cues = GeminiApiAsrEngine.parseTimestampedOutput(output, offsetMs = 60_000L, chunkDurationMs = 30_000L)
        assertEquals(3, cues.size)
        assertEquals(62_000L, cues[0].startMs)
        assertEquals(68_000L, cues[1].startMs)
        assertEquals(75_000L, cues[2].startMs)
    }

    @Test
    fun activeSegmentHandlesOverlappingAndGapTimestamps() {
        val raw = listOf(
            RawTranscriptCue(5000L, 9000L, "第二句"),
            RawTranscriptCue(1000L, 6000L, "第一句（与第二句略重叠）"),
            RawTranscriptCue(12000L, 15000L, "第三句（中间有静音间隔）")
        )
        val segments = TranscriptFormatter.formatToNovelSegments("b1", "i1", raw)
        assertEquals("第一句（与第二句略重叠）", segments[0].text)
        assertEquals(0, TranscriptFormatter.findActiveSegmentIndex(segments, 500L))
        assertEquals(0, TranscriptFormatter.findActiveSegmentIndex(segments, 4500L))
        assertEquals(1, TranscriptFormatter.findActiveSegmentIndex(segments, 5500L))
        assertEquals(1, TranscriptFormatter.findActiveSegmentIndex(segments, 10_500L))
        assertEquals(2, TranscriptFormatter.findActiveSegmentIndex(segments, 13_000L))
    }
}
