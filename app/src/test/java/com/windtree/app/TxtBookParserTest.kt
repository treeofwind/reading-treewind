package com.windtree.app

import com.windtree.app.ebook.TxtBookParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class TxtBookParserTest {

    @Test
    fun detectAndDecodeUtf8AndGb18030() {
        val sample = "第一章 山边小村\n韩立走出屋子，望着远处的青牛镇。"
        val utf8Bytes = sample.toByteArray(Charsets.UTF_8)
        assertEquals(sample, TxtBookParser.detectAndDecode(utf8Bytes))

        val gbBytes = sample.toByteArray(Charset.forName("GB18030"))
        assertEquals(sample, TxtBookParser.detectAndDecode(gbBytes))
    }

    @Test
    fun splitChineseChaptersCorrectly() {
        val novel = """
            序章 风起青萍
            这是一个关于少年修仙的故事。

            第一章 七玄门
            山路崎岖，马车缓缓前行。
            韩立紧了紧衣领。

            第二章 墨大夫
            神手谷中雾气缭绕。
        """.trimIndent()

        val chapters = TxtBookParser.splitChapters(novel, "测试小说")
        assertEquals(3, chapters.size)
        assertEquals("序章 风起青萍", chapters[0].title)
        assertEquals("第一章 七玄门", chapters[1].title)
        assertTrue(chapters[1].content.contains("韩立紧了紧衣领"))
        assertEquals("第二章 墨大夫", chapters[2].title)
    }

    @Test
    fun fallbackChunksLongUnformattedText() {
        val bigParagraph = "风吹过树梢，落叶随风飘舞，远处传来悠扬的笛声。".repeat(300)
        val raw = "$bigParagraph\n\n$bigParagraph"
        val chapters = TxtBookParser.splitChapters(raw, "无目录长文")
        assertTrue(chapters.size >= 2)
    }
}
