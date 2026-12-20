package com.windtree.app.data.bilibili

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.security.MessageDigest

class BilibiliWbiSigner(
    private val client: OkHttpClient,
    private val json: Json
) {
    private val mutex = Mutex()
    private var cachedMixinKey: String? = null
    private var keyFetchedAt: Long = 0L
    private var cachedCookieHash: Int = 0
    private var cachedBuvid3: String? = null

    fun invalidateCache() {
        cachedMixinKey = null
        keyFetchedAt = 0L
        cachedCookieHash = 0
    }

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        const val REFERER = "https://www.bilibili.com/"

        private val MIXIN_KEY_ENC_TAB = intArrayOf(
            46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35,
            27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13,
            37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4,
            22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52
        )

        fun getMixinKey(orig: String): String {
            val sb = StringBuilder(32)
            for (i in 0 until 32) {
                val idx = MIXIN_KEY_ENC_TAB[i]
                if (idx < orig.length) {
                    sb.append(orig[idx])
                }
            }
            return sb.toString()
        }

        fun signParamsWithKey(params: Map<String, String>, mixinKey: String, wtsSec: Long): String {
            val filtered = sortedMapOf<String, String>()
            for ((k, v) in params) {
                filtered[k] = v.replace(Regex("[!'()*]"), "")
            }
            filtered["wts"] = wtsSec.toString()

            val query = filtered.entries.joinToString("&") { (k, v) ->
                "${encodeComponent(k)}=${encodeComponent(v)}"
            }
            val wRid = md5Hex(query + mixinKey)
            return "$query&w_rid=$wRid"
        }

        private fun encodeComponent(value: String): String {
            return URLEncoder.encode(value, "UTF-8").replace("+", "%20")
        }

        private fun md5Hex(input: String): String {
            val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }

    suspend fun ensureBuvidCookie(userCookie: String): String = withContext(Dispatchers.IO) {
        val formattedUserCookie = normalizeCookie(userCookie)
        if (formattedUserCookie.contains("buvid3=")) {
            return@withContext formattedUserCookie
        }
        val b3 = mutex.withLock {
            cachedBuvid3 ?: fetchBuvid3().also { cachedBuvid3 = it }
        }
        if (formattedUserCookie.isBlank()) {
            "buvid3=$b3"
        } else {
            "$formattedUserCookie; buvid3=$b3"
        }
    }

    suspend fun signQuery(params: Map<String, String>, userCookie: String): String =
        withContext(Dispatchers.IO) {
            val mixinKey = getOrFetchMixinKey(userCookie)
            val wts = System.currentTimeMillis() / 1000L
            signParamsWithKey(params, mixinKey, wts)
        }

    private suspend fun getOrFetchMixinKey(userCookie: String): String = mutex.withLock {
        val now = System.currentTimeMillis()
        val cookieHash = userCookie.hashCode()
        val existing = cachedMixinKey
        if (existing != null && now - keyFetchedAt < 3600_000L && cachedCookieHash == cookieHash) {
            return existing
        }

        val reqBuilder = Request.Builder()
            .url("https://api.bilibili.com/x/web-interface/nav")
            .header("User-Agent", USER_AGENT)
            .header("Referer", REFERER)
        val normCookie = normalizeCookie(userCookie)
        if (normCookie.isNotBlank()) {
            reqBuilder.header("Cookie", normCookie)
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            val root = json.parseToJsonElement(body).jsonObject
            val wbiImg = root["data"]?.jsonObject?.get("wbi_img")?.jsonObject
            val imgUrl = wbiImg?.get("img_url")?.jsonPrimitive?.content.orEmpty()
            val subUrl = wbiImg?.get("sub_url")?.jsonPrimitive?.content.orEmpty()

            val imgKey = imgUrl.substringAfterLast('/').substringBefore('.')
            val subKey = subUrl.substringAfterLast('/').substringBefore('.')
            if (imgKey.isBlank() || subKey.isBlank()) {
                throw IllegalStateException("无法获取B站 WBI 签名密钥")
            }
            val mixin = getMixinKey(imgKey + subKey)
            cachedMixinKey = mixin
            keyFetchedAt = now
            cachedCookieHash = cookieHash
            return mixin
        }
    }

    private fun fetchBuvid3(): String {
        return runCatching {
            val req = Request.Builder()
                .url("https://api.bilibili.com/x/frontend/finger/spi")
                .header("User-Agent", USER_AGENT)
                .header("Referer", REFERER)
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val root = json.parseToJsonElement(body).jsonObject
                root["data"]?.jsonObject?.get("b_3")?.jsonPrimitive?.content
                    ?.takeIf { it.isNotBlank() }
            }
        }.getOrNull() ?: "WINDTREE-DEFAULT-BUVID3-INFOC"
    }

    fun normalizeCookie(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.contains("=")) trimmed else "SESSDATA=$trimmed"
    }
}
