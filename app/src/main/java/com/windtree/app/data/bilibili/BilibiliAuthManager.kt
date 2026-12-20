package com.windtree.app.data.bilibili

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

data class BilibiliQrSession(
    val url: String,
    val qrcodeKey: String
)

sealed class QrPollResult {
    data object WaitingScan : QrPollResult()
    data object ScannedWaitingConfirm : QrPollResult()
    data object Expired : QrPollResult()
    data class Success(val fullCookie: String) : QrPollResult()
    data class Error(val message: String) : QrPollResult()
}

data class BilibiliAccountStatus(
    val isLoggedIn: Boolean,
    val username: String = "",
    val mid: Long = 0L,
    val isVip: Boolean = false,
    val message: String = ""
)

class BilibiliAuthManager(
    private val client: OkHttpClient,
    private val json: Json,
    private val wbiSigner: BilibiliWbiSigner
) {
    suspend fun generateQrCode(): BilibiliQrSession = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://passport.bilibili.com/x/passport-login/web/qrcode/generate")
            .header("User-Agent", BilibiliWbiSigner.USER_AGENT)
            .header("Referer", "https://passport.bilibili.com/login")
            .build()

        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("获取二维码失败 HTTP ${resp.code}")
            val root = json.parseToJsonElement(body).jsonObject
            val code = root["code"]?.jsonPrimitive?.intOrNull ?: -1
            if (code != 0) {
                throw IllegalStateException(root["message"]?.jsonPrimitive?.contentOrNull ?: "生成二维码失败($code)")
            }
            val data = root["data"]?.jsonObject ?: throw IllegalStateException("二维码数据为空")
            val url = data["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val key = data["qrcode_key"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (url.isBlank() || key.isBlank()) throw IllegalStateException("二维码内容缺失")
            BilibiliQrSession(url = url, qrcodeKey = key)
        }
    }

    suspend fun pollQrCode(qrcodeKey: String): QrPollResult = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://passport.bilibili.com/x/passport-login/web/qrcode/poll?qrcode_key=$qrcodeKey")
            .header("User-Agent", BilibiliWbiSigner.USER_AGENT)
            .header("Referer", "https://passport.bilibili.com/login")
            .build()

        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) return@withContext QrPollResult.Error("网络错误 HTTP ${resp.code}")
            val root = json.parseToJsonElement(body).jsonObject
            val data = root["data"]?.jsonObject ?: return@withContext QrPollResult.Error("响应数据为空")
            val statusCode = data["code"]?.jsonPrimitive?.intOrNull ?: -1

            when (statusCode) {
                86101 -> QrPollResult.WaitingScan
                86090 -> QrPollResult.ScannedWaitingConfirm
                86038 -> QrPollResult.Expired
                0 -> {
                    val cookieMap = linkedMapOf<String, String>()
                    // 1. Collect cookies from Set-Cookie headers
                    for (rawSetCookie in resp.headers("Set-Cookie")) {
                        val pair = rawSetCookie.substringBefore(';').trim()
                        val eqIdx = pair.indexOf('=')
                        if (eqIdx > 0) {
                            val k = pair.substring(0, eqIdx).trim()
                            val v = pair.substring(eqIdx + 1).trim()
                            if (v.isNotEmpty()) cookieMap[k] = v
                        }
                    }
                    // 2. Also collect fallback query parameters from callback url
                    val callbackUrl = data["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    callbackUrl.toHttpUrlOrNull()?.let { httpUrl ->
                        listOf("SESSDATA", "bili_jct", "DedeUserID", "DedeUserID__ckMd5").forEach { key ->
                            val value = httpUrl.queryParameter(key)
                            if (!value.isNullOrBlank() && !cookieMap.containsKey(key)) {
                                cookieMap[key] = value
                            }
                        }
                    }

                    val fullCookie = cookieMap.entries.joinToString("; ") { "${it.key}=${it.value}" }
                    if (fullCookie.isBlank()) {
                        QrPollResult.Error("扫码成功但未能提取 Cookie，请重试")
                    } else {
                        wbiSigner.invalidateCache()
                        QrPollResult.Success(fullCookie)
                    }
                }
                else -> {
                    val msg = data["message"]?.jsonPrimitive?.contentOrNull ?: "未知状态($statusCode)"
                    QrPollResult.Error(msg)
                }
            }
        }
    }

    suspend fun checkLoginStatus(rawCookie: String): BilibiliAccountStatus = withContext(Dispatchers.IO) {
        val norm = wbiSigner.normalizeCookie(rawCookie)
        if (norm.isBlank()) {
            return@withContext BilibiliAccountStatus(isLoggedIn = false, message = "未配置 Cookie")
        }
        val cookie = wbiSigner.ensureBuvidCookie(norm)
        val req = Request.Builder()
            .url("https://api.bilibili.com/x/web-interface/nav")
            .header("User-Agent", BilibiliWbiSigner.USER_AGENT)
            .header("Referer", BilibiliWbiSigner.REFERER)
            .header("Cookie", cookie)
            .build()

        runCatching {
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val root = json.parseToJsonElement(body).jsonObject
                val data = root["data"]?.jsonObject
                val isLogin = data?.get("isLogin")?.jsonPrimitive?.booleanOrNull == true
                if (isLogin) {
                    val uname = data?.get("uname")?.jsonPrimitive?.contentOrNull.orEmpty()
                    val mid = data?.get("mid")?.jsonPrimitive?.longOrNull ?: 0L
                    val vipStatus = data?.get("vipStatus")?.jsonPrimitive?.intOrNull ?: 0
                    BilibiliAccountStatus(
                        isLoggedIn = true,
                        username = uname,
                        mid = mid,
                        isVip = vipStatus == 1,
                        message = "登录有效：$uname (UID $mid)"
                    )
                } else {
                    BilibiliAccountStatus(
                        isLoggedIn = false,
                        message = "Cookie 无效或已过期，请使用扫码登录重新获取"
                    )
                }
            }
        }.getOrElse { err ->
            BilibiliAccountStatus(isLoggedIn = false, message = "验证失败：${err.message}")
        }
    }
}
