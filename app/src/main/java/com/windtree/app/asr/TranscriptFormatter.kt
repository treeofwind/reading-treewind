package com.windtree.app.asr

import com.windtree.app.data.local.entity.TranscriptSegmentEntity

data class RawTranscriptCue(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

object TranscriptFormatter {

    private val SENTENCE_END_REGEX = Regex("[。！？!?…]+$")
    private val SRT_TIME_REGEX = Regex("(\\d{2}):(\\d{2}):(\\d{2})[,.](\\d{3})\\s*-->\\s*(\\d{2}):(\\d{2}):(\\d{2})[,.](\\d{3})")
    private val LRC_LINE_REGEX = Regex("\\[(\\d{1,2}):(\\d{2})(?:\\.(\\d{1,3}))?](.*)")

    fun formatToNovelSegments(
        bookId: String,
        itemId: String,
        rawCues: List<RawTranscriptCue>
    ): List<TranscriptSegmentEntity> {
        val cleaned = rawCues
            .map { it.copy(text = it.text.replace(Regex("\\s+"), " ").trim()) }
            .filter { it.text.isNotEmpty() }
            .sortedBy { it.startMs }

        if (cleaned.isEmpty()) return emptyList()

        val result = mutableListOf<TranscriptSegmentEntity>()
        var charsSinceBreak = 0

        for (i in cleaned.indices) {
            val cue = cleaned[i]
            val prev = cleaned.getOrNull(i - 1)
            val gapMs = if (prev != null) (cue.startMs - prev.endMs).coerceAtLeast(0L) else 0L

            val prevEndedSentence = prev?.text?.let { SENTENCE_END_REGEX.containsMatchIn(it) } == true
            val startsDialogue = cue.text.startsWith("“") || cue.text.startsWith("「") || cue.text.startsWith("\"")

            val shouldBreakBefore = i > 0 && (
                gapMs >= 1400L ||
                    (startsDialogue && charsSinceBreak >= 20) ||
                    (prevEndedSentence && charsSinceBreak >= 85) ||
                    charsSinceBreak >= 150
                )

            if (shouldBreakBefore) {
                charsSinceBreak = 0
            }

            result.add(
                TranscriptSegmentEntity(
                    itemId = itemId,
                    bookId = bookId,
                    segmentIndex = i,
                    startMs = cue.startMs.coerceAtLeast(0L),
                    endMs = cue.endMs.coerceAtLeast(cue.startMs),
                    text = cue.text,
                    paragraphBreak = shouldBreakBefore
                )
            )
            charsSinceBreak += cue.text.length
        }

        return result
    }

    fun splitPlainTextWithTimestamps(
        text: String,
        totalDurationMs: Long,
        offsetMs: Long = 0L
    ): List<RawTranscriptCue> {
        val sentences = text
            .replace("\r\n", "\n")
            .split(Regex("(?<=[。！？!?\\n])"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        if (sentences.isEmpty()) return emptyList()
        val totalChars = sentences.sumOf { it.length }.coerceAtLeast(1)
        val effectiveDur = totalDurationMs.coerceAtLeast(sentences.size * 1500L)

        val cues = mutableListOf<RawTranscriptCue>()
        var cursorMs = offsetMs
        for (sentence in sentences) {
            val shareMs = (effectiveDur.toDouble() * sentence.length / totalChars).toLong().coerceAtLeast(500L)
            val endMs = cursorMs + shareMs
            cues.add(RawTranscriptCue(startMs = cursorMs, endMs = endMs, text = sentence))
            cursorMs = endMs
        }
        return cues
    }

    fun parseSrtOrLrcOrPlainText(rawText: String, fallbackDurationMs: Long): List<RawTranscriptCue> {
        val text = rawText.trim()
        if (text.isEmpty()) return emptyList()

        // 1. Try SRT
        if (SRT_TIME_REGEX.containsMatchIn(text)) {
            val cues = mutableListOf<RawTranscriptCue>()
            val blocks = text.replace("\r\n", "\n").split(Regex("\n{2,}"))
            for (block in blocks) {
                val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
                val timeIdx = lines.indexOfFirst { SRT_TIME_REGEX.containsMatchIn(it) }
                if (timeIdx == -1) continue
                val m = SRT_TIME_REGEX.find(lines[timeIdx]) ?: continue
                val startMs = toMs(
                    m.groupValues[1].toLong(),
                    m.groupValues[2].toLong(),
                    m.groupValues[3].toLong(),
                    m.groupValues[4].toLong()
                )
                val endMs = toMs(
                    m.groupValues[5].toLong(),
                    m.groupValues[6].toLong(),
                    m.groupValues[7].toLong(),
                    m.groupValues[8].toLong()
                )
                val content = lines.drop(timeIdx + 1).joinToString(" ").trim()
                if (content.isNotEmpty()) {
                    cues.add(RawTranscriptCue(startMs, endMs, content))
                }
            }
            if (cues.isNotEmpty()) return cues
        }

        // 2. Try LRC
        val lrcMatches = text.lines().mapNotNull { line ->
            val m = LRC_LINE_REGEX.find(line.trim()) ?: return@mapNotNull null
            val min = m.groupValues[1].toLongOrNull() ?: return@mapNotNull null
            val sec = m.groupValues[2].toLongOrNull() ?: return@mapNotNull null
            val fracStr = m.groupValues[3]
            val ms = when (fracStr.length) {
                0 -> 0L
                1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                else -> fracStr.take(3).toLongOrNull() ?: 0L
            }
            val content = m.groupValues[4].trim()
            if (content.isEmpty()) return@mapNotNull null
            (min * 60_000L + sec * 1000L + ms) to content
        }.sortedBy { it.first }

        if (lrcMatches.size >= 2) {
            return lrcMatches.mapIndexed { idx, (start, content) ->
                val nextStart = lrcMatches.getOrNull(idx + 1)?.first ?: (start + 4000L)
                RawTranscriptCue(startMs = start, endMs = nextStart, text = content)
            }
        }

        // 3. Fallback: plain text distributed evenly
        return splitPlainTextWithTimestamps(text, fallbackDurationMs)
    }

    fun findActiveSegmentIndex(segments: List<TranscriptSegmentEntity>, positionMs: Long): Int {
        if (segments.isEmpty()) return -1
        if (positionMs < segments.first().startMs) return 0
        // Upper-bound binary search: find the last segment whose startMs <= positionMs
        var low = 0
        var high = segments.lastIndex
        var result = 0
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (segments[mid].startMs <= positionMs) {
                result = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return result
    }

    fun exportAsNovelText(title: String, segments: List<TranscriptSegmentEntity>): String {
        val sb = StringBuilder()
        sb.append(title).append("\n\n")
        var currentPara = StringBuilder()
        for (seg in segments) {
            if (seg.paragraphBreak && currentPara.isNotEmpty()) {
                sb.append("　　").append(currentPara.toString().trim()).append("\n\n")
                currentPara = StringBuilder()
            }
            currentPara.append(seg.text)
            if (!SENTENCE_END_REGEX.containsMatchIn(seg.text)) {
                currentPara.append(" ")
            }
        }
        if (currentPara.isNotEmpty()) {
            sb.append("　　").append(currentPara.toString().trim()).append("\n")
        }
        return sb.toString()
    }

    private fun toMs(h: Long, m: Long, s: Long, ms: Long): Long =
        ((h * 3600L) + (m * 60L) + s) * 1000L + ms
}
