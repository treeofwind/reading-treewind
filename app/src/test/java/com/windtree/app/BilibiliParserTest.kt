package com.windtree.app

import com.windtree.app.data.bilibili.BilibiliApiClient
import com.windtree.app.data.bilibili.BilibiliWbiSigner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BilibiliParserTest {

    @Test
    fun extractBvidAndAidFromVariousFormats() {
        assertEquals(
            "BV1xx411c7mD",
            BilibiliApiClient.extractBvid("【三体有声书全集】 https://www.bilibili.com/video/BV1xx411c7mD/?p=3")
        )
        assertEquals(
            "BV1GJ411x7h7",
            BilibiliApiClient.extractBvid("BV1GJ411x7h7")
        )
        assertNull(BilibiliApiClient.extractBvid("https://b23.tv/abc123"))
        assertEquals(170001L, BilibiliApiClient.extractAid("https://www.bilibili.com/video/av170001"))
    }

    @Test
    fun cleanHtmlTitleAndNormalizeCover() {
        assertEquals(
            "凡人修仙传 有声小说",
            BilibiliApiClient.cleanHtmlTitle("<em class=\"keyword\">凡人修仙传</em> 有声小说")
        )
        assertEquals(
            "https://i0.hdslb.com/bfs/archive/test.jpg",
            BilibiliApiClient.normalizeCoverUrl("//i0.hdslb.com/bfs/archive/test.jpg")
        )
        assertEquals(
            "https://i0.hdslb.com/bfs/archive/test.jpg",
            BilibiliApiClient.normalizeCoverUrl("http://i0.hdslb.com/bfs/archive/test.jpg")
        )
    }

    @Test
    fun wbiMixinKeyAndSignatureAreDeterministic() {
        val imgKey = "7cd084941338484aae1ad9425b84077c"
        val subKey = "4932caff0ff746eab6f01bf08b70ac45"
        val mixin = BilibiliWbiSigner.getMixinKey(imgKey + subKey)
        assertEquals("ea1db124af3c7062474693fa704f4ff8", mixin)

        val signed = BilibiliWbiSigner.signParamsWithKey(
            params = mapOf("foo" to "114", "bar" to "514", "baz" to "1919810"),
            mixinKey = mixin,
            wtsSec = 1702204169L
        )
        assertTrue(signed.contains("bar=514&baz=1919810&foo=114&wts=1702204169&w_rid="))
        assertEquals(32, signed.substringAfter("w_rid=").length)
    }
}
