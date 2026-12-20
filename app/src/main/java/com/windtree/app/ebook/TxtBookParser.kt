package com.windtree.app.ebook

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

data class ParsedChapter(
    val title: String,
    val content: String
)

object TxtBookParser {

    private val CHAPTER_HEADING_REGEX = Regex(
        pattern = "^[\\s\\u3000]*(" +
            "(?:第[零一二三四五六七八九十百千万两0-9]{1,9}[章回节卷集部篇幕][^\\n]{0,36})" +
            "|(?:(?:序章|序言|楔子|引子|前言|尾声|终章|后记|番外)[^\\n]{0,30})" +
            "|(?:(?:Chapter|CHAPTER|Section|PART)\\s+[0-9IVXLCDM]+[^\\n]{0,40})" +
            ")[\\s\\u3000]*$"
    )

    private val NUMERIC_HEADING_REGEX = Regex(
        pattern = "^[\\s\\u3000]*([0-9]{1,4}[\\.、\\s]+[^\\n]{1,28})[\\s\\u3000]*$"
    )

    fun detectAndDecode(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""

        // BOM checks
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }

        // Validate UTF-8 strictly on sample (up to 128KB for speed)
        val sampleLen = bytes.size.coerceAtMost(128 * 1024)
        val isValidUtf8 = try {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes, 0, sampleLen))
            true
        } catch (_: Exception) {
            false
        }

        val charset = if (isValidUtf8) {
            Charsets.UTF_8
        } else {
            runCatching { Charset.forName("GB18030") }.getOrElse {
                runCatching { Charset.forName("GBK") }.getOrElse { Charsets.UTF_8 }
            }
        }
        return String(bytes, charset)
    }

    fun splitChapters(rawText: String, fallbackBookTitle: String): List<ParsedChapter> {
        val normalized = rawText.replace("\r\n", "\n").replace('\r', '\n')
        val lines = normalized.lines()

        val chapters = splitByRegex(lines, CHAPTER_HEADING_REGEX)
        if (chapters.size >= 2) return chapters

        val numericChapters = splitByRegex(lines, NUMERIC_HEADING_REGEX)
        if (numericChapters.size >= 3) return numericChapters

        // Fallback: chunk long unformatted text cleanly at paragraph boundaries (~5000 chars each)
        val cleaned = normalized.trim()
        if (cleaned.length <= 6000) {
            return listOf(ParsedChapter(title = fallbackBookTitle.ifBlank { "正文" }, content = cleaned))
        }

        val chunks = mutableListOf<ParsedChapter>()
        val paragraphs = cleaned.split(Regex("\n+")).map { it.trim() }.filter { it.isNotEmpty() }
        val buf = StringBuilder()
        var partNum = 1
        for (para in paragraphs) {
            if (buf.length + para.length > 5000 && buf.isNotEmpty()) {
                chunks.add(ParsedChapter("第${partNum}节", buf.toString().trim()))
                buf.clear()
                partNum++
            }
            buf.append(para).append("\n\n")
        }
        if (buf.isNotEmpty()) {
            chunks.add(ParsedChapter("第${partNum}节", buf.toString().trim()))
        }
        return chunks
    }

    private fun splitByRegex(lines: List<String>, regex: Regex): List<ParsedChapter> {
        val chapters = mutableListOf<ParsedChapter>()
        var currentTitle: String? = null
        val currentBody = StringBuilder()

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isNotEmpty() && trimmed.length <= 48 && regex.matches(trimmed)) {
                val bodyText = currentBody.toString().trim()
                if (currentTitle != null) {
                    if (bodyText.isNotEmpty()) {
                        chapters.add(ParsedChapter(currentTitle, bodyText))
                    }
                } else if (bodyText.length >= 30) {
                    chapters.add(ParsedChapter("前言 / 简介", bodyText))
                }
                currentTitle = trimmed
                currentBody.clear()
            } else {
                if (trimmed.isNotEmpty()) {
                    currentBody.append(trimmed).append("\n\n")
                }
            }
        }

        val tail = currentBody.toString().trim()
        if (currentTitle != null && tail.isNotEmpty()) {
            chapters.add(ParsedChapter(currentTitle, tail))
        }

        return chapters
    }
}
