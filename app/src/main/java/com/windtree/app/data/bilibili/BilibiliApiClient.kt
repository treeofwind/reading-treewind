package com.windtree.app.data.bilibili

import com.windtree.app.data.local.SettingsRepository
import com.windtree.app.data.local.entity.BookEntity
import com.windtree.app.data.local.entity.BookItemEntity
import com.windtree.app.data.model.BookType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

data class BilibiliSearchResult(
    val bvid: String,
    val aid: Long,
    val title: String,
    val author: String,
    val coverUrl: String,
    val durationText: String,
    val playCount: Long,
    val description: String
)

data class BilibiliParsedBook(
    val book: BookEntity,
    val items: List<BookItemEntity>
)

data class AudioStreamInfo(
    val primaryUrl: String,
    val backupUrls: List<String>,
    val mimeType: String,
    val bandwidth: Long
)

data class BilibiliSubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

data class BilibiliSubtitleResult(
    val languageLabel: String,
    val cues: List<BilibiliSubtitleCue>
)

class BilibiliApiClient(
    private val client: OkHttpClient,
    private val json: Json,
    private val wbiSigner: BilibiliWbiSigner,
    private val settingsRepository: SettingsRepository
) {
    companion object {
        private val BV_REGEX = Regex("BV[1-9A-HJ-NP-Za-km-z]{10}")
        private val AV_REGEX = Regex("(?i)\\bav(\\d+)\\b")
        private val URL_REGEX = Regex("https?://[^\\s\\u3000\"'<>]+")
        private val HTML_TAG_REGEX = Regex("<[^>]+>")

        fun extractBvid(input: String): String? = BV_REGEX.find(input)?.value
        fun extractAid(input: String): Long? = AV_REGEX.find(input)?.groupValues?.getOrNull(1)?.toLongOrNull()

        fun normalizeCoverUrl(raw: String?): String {
            if (raw.isNullOrBlank()) return ""
            return when {
                raw.startsWith("//") -> "https:$raw"
                raw.startsWith("http://") -> raw.replaceFirst("http://", "https://")
                else -> raw
            }
        }

        fun cleanHtmlTitle(raw: String): String {
            return raw.replace(HTML_TAG_REGEX, "")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .trim()
        }
    }

    suspend fun resolveInputToBook(rawInput: String): BilibiliParsedBook = withContext(Dispatchers.IO) {
        val text = rawInput.trim()
        if (text.isEmpty()) throw IllegalArgumentException("请输入B站链接、分享口令或 BV 号")

        var bvid = extractBvid(text)
        var aid = extractAid(text)

        if (bvid == null && aid == null) {
            val shortUrl = URL_REGEX.find(text)?.value
                ?: throw IllegalArgumentException("未识别到有效的 B站 BV号或链接")
            val resolvedUrl = resolveRedirectUrl(shortUrl)
            bvid = extractBvid(resolvedUrl)
            aid = extractAid(resolvedUrl)
        }

        if (bvid == null && aid == null) {
            throw IllegalArgumentException("无法从链接中解析出 BV 号或 AV 号")
        }

        fetchVideoDetails(bvid = bvid, aid = aid)
    }

    private fun resolveRedirectUrl(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", BilibiliWbiSigner.USER_AGENT)
            .build()
        client.newCall(req).execute().use { resp ->
            return resp.request.url.toString()
        }
    }

    suspend fun fetchVideoDetails(bvid: String? = null, aid: Long? = null): BilibiliParsedBook =
        withContext(Dispatchers.IO) {
            val query = when {
                !bvid.isNullOrBlank() -> "bvid=$bvid"
                aid != null -> "aid=$aid"
                else -> throw IllegalArgumentException("缺少 bvid 或 aid")
            }
            val cookie = wbiSigner.ensureBuvidCookie(settingsRepository.getSettings().bilibiliCookie)
            val req = Request.Builder()
                .url("https://api.bilibili.com/x/web-interface/view?$query")
                .header("User-Agent", BilibiliWbiSigner.USER_AGENT)
                .header("Referer", BilibiliWbiSigner.REFERER)
                .header("Cookie", cookie)
                .build()

            val root = executeJson(req)
            val code = root["code"]?.jsonPrimitive?.intOrNull ?: -1
            if (code != 0) {
                val msg = root["message"]?.jsonPrimitive?.contentOrNull ?: "请求失败($code)"
                throw IllegalStateException("B站接口返回错误：$msg")
            }

            val data = root["data"]?.jsonObject
                ?: throw IllegalStateException("视频详情数据为空")

            val videoBvid = data["bvid"]?.jsonPrimitive?.contentOrNull ?: bvid.orEmpty()
            val videoAid = data["aid"]?.jsonPrimitive?.longOrNull ?: aid ?: 0L
            val videoTitle = data["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val author = data["owner"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty()
            val cover = normalizeCoverUrl(data["pic"]?.jsonPrimitive?.contentOrNull)
            val desc = data["desc"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val videoDurationSec = data["duration"]?.jsonPrimitive?.longOrNull ?: 0L

            val pages = data["pages"]?.jsonArray.orEmpty()
            val ugcSeason = data["ugc_season"]?.jsonObject

            // Decide whether this is a multi-P video or a UGC Season (合集)
            val seasonEpisodes = extractSeasonEpisodes(ugcSeason)
            val useSeason = pages.size <= 1 && seasonEpisodes.size > 1

            val bookId: String
            val bookTitle: String
            val bookCover: String
            val seasonId: Long?
            val items: List<BookItemEntity>

            if (useSeason) {
                seasonId = ugcSeason?.get("id")?.jsonPrimitive?.longOrNull
                bookId = "bili_season_${seasonId ?: videoBvid}"
                bookTitle = ugcSeason?.get("title")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    ?: videoTitle
                bookCover = normalizeCoverUrl(ugcSeason?.get("cover")?.jsonPrimitive?.contentOrNull)
                    .ifBlank { cover }
                items = seasonEpisodes.mapIndexed { idx, ep ->
                    BookItemEntity(
                        id = "${bookId}_$idx",
                        bookId = bookId,
                        itemIndex = idx,
                        title = ep.title.ifBlank { "第${idx + 1}集" },
                        bvid = ep.bvid,
                        cid = ep.cid,
                        durationMs = ep.durationSec * 1000L
                    )
                }
            } else if (pages.isNotEmpty()) {
                seasonId = null
                bookId = "bili_$videoBvid"
                bookTitle = videoTitle
                bookCover = cover
                items = pages.mapIndexed { idx, elem ->
                    val obj = elem.jsonObject
                    val cid = obj["cid"]?.jsonPrimitive?.longOrNull ?: 0L
                    val part = obj["part"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val dur = obj["duration"]?.jsonPrimitive?.longOrNull ?: videoDurationSec
                    BookItemEntity(
                        id = "${bookId}_$idx",
                        bookId = bookId,
                        itemIndex = idx,
                        title = part.ifBlank { if (pages.size == 1) videoTitle else "P${idx + 1}" },
                        bvid = videoBvid,
                        cid = cid,
                        durationMs = dur * 1000L
                    )
                }
            } else {
                seasonId = null
                bookId = "bili_$videoBvid"
                bookTitle = videoTitle
                bookCover = cover
                val cid = data["cid"]?.jsonPrimitive?.longOrNull ?: 0L
                items = listOf(
                    BookItemEntity(
                        id = "${bookId}_0",
                        bookId = bookId,
                        itemIndex = 0,
                        title = videoTitle.ifBlank { "第1集" },
                        bvid = videoBvid,
                        cid = cid,
                        durationMs = videoDurationSec * 1000L
                    )
                )
            }

            val book = BookEntity(
                id = bookId,
                type = BookType.BILIBILI_AUDIO.name,
                title = bookTitle.ifBlank { videoBvid },
                author = author,
                coverUrl = bookCover,
                description = desc,
                sourceUrl = "https://www.bilibili.com/video/$videoBvid",
                bvid = videoBvid,
                aid = videoAid,
                seasonId = seasonId,
                totalItems = items.size,
                currentItemIndex = 0,
                currentPositionMs = 0L,
                currentDurationMs = items.firstOrNull()?.durationMs ?: 0L,
                currentItemTitle = items.firstOrNull()?.title.orEmpty()
            )

            BilibiliParsedBook(book = book, items = items)
        }

    private data class SeasonEp(val bvid: String, val cid: Long, val title: String, val durationSec: Long)

    private fun extractSeasonEpisodes(ugcSeason: JsonObject?): List<SeasonEp> {
        if (ugcSeason == null) return emptyList()
        val sections = ugcSeason["sections"]?.jsonArray ?: return emptyList()
        val list = mutableListOf<SeasonEp>()
        for (sec in sections) {
            val eps = sec.jsonObject["episodes"]?.jsonArray ?: continue
            for (ep in eps) {
                val obj = ep.jsonObject
                val bvid = obj["bvid"]?.jsonPrimitive?.contentOrNull ?: continue
                val cid = obj["cid"]?.jsonPrimitive?.longOrNull ?: continue
                val title = obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val arcDur = obj["arc"]?.jsonObject?.get("duration")?.jsonPrimitive?.longOrNull
                    ?: obj["page"]?.jsonObject?.get("duration")?.jsonPrimitive?.longOrNull
                    ?: 0L
                list.add(SeasonEp(bvid = bvid, cid = cid, title = title, durationSec = arcDur))
            }
        }
        return list
    }

    suspend fun fetchAudioStreamUrl(bvid: String, cid: Long): AudioStreamInfo =
        withContext(Dispatchers.IO) {
            val userCookie = settingsRepository.getSettings().bilibiliCookie
            val cookie = wbiSigner.ensureBuvidCookie(userCookie)

            // Try WBI playurl DASH audio first (only pulls audio track, saves huge data!)
            val params = mapOf(
                "bvid" to bvid,
                "cid" to cid.toString(),
                "fnval" to "16",
                "fnver" to "0",
                "fourk" to "1"
            )
            val signedQuery = runCatching { wbiSigner.signQuery(params, userCookie) }.getOrNull()
            val url = if (signedQuery != null) {
                "https://api.bilibili.com/x/player/wbi/playurl?$signedQuery"
            } else {
                "https://api.bilibili.com/x/player/playurl?bvid=$bvid&cid=$cid&fnval=16&fnver=0"
            }

            val req = Request.Builder()
                .url(url)
                .header("User-Agent", BilibiliWbiSigner.USER_AGENT)
                .header("Referer", "https://www.bilibili.com/video/$bvid")
                .header("Cookie", cookie)
                .build()

            val root = executeJson(req)
            val code = root["code"]?.jsonPrimitive?.intOrNull ?: -1
            if (code != 0) {
                val msg = root["message"]?.jsonPrimitive?.contentOrNull ?: "错误码 $code"
                throw IllegalStateException("获取音频流失败：$msg")
            }

            val data = root["data"]?.jsonObject
                ?: throw IllegalStateException("音频流数据为空")

            // Prefer DASH audio streams
            val dashAudio = data["dash"]?.jsonObject?.get("audio")?.jsonArray
            if (dashAudio != null && dashAudio.isNotEmpty()) {
                val best = dashAudio
                    .map { it.jsonObject }
                    .sortedByDescending { it["bandwidth"]?.jsonPrimitive?.longOrNull ?: 0L }
                    .first()

                val baseUrl = best["baseUrl"]?.jsonPrimitive?.contentOrNull
                    ?: best["base_url"]?.jsonPrimitive?.contentOrNull
                    ?: throw IllegalStateException("DASH 音频地址为空")

                val backups = (best["backupUrl"]?.jsonArray ?: best["backup_url"]?.jsonArray)
                    ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                    .orEmpty()

                val mimeType = best["mimeType"]?.jsonPrimitive?.contentOrNull
                    ?: best["mime_type"]?.jsonPrimitive?.contentOrNull
                    ?: "audio/mp4"

                val bandwidth = best["bandwidth"]?.jsonPrimitive?.longOrNull ?: 0L

                return@withContext AudioStreamInfo(
                    primaryUrl = baseUrl,
                    backupUrls = backups,
                    mimeType = mimeType,
                    bandwidth = bandwidth
                )
            }

            // Fallback to durl (MP4/FLV progressive stream)
            val durl = data["durl"]?.jsonArray?.firstOrNull()?.jsonObject
            val durlUrl = durl?.get("url")?.jsonPrimitive?.contentOrNull
                ?: throw IllegalStateException("未找到可用的音频流地址")
            val backups = durl["backup_url"]?.jsonArray
                ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                .orEmpty()

            AudioStreamInfo(
                primaryUrl = durlUrl,
                backupUrls = backups,
                mimeType = "video/mp4",
                bandwidth = 0L
            )
        }

    suspend fun searchAudiobooks(
        keyword: String,
        order: String = "totalrank", // totalrank, click, pubdate, dm
        page: Int = 1
    ): List<BilibiliSearchResult> = withContext(Dispatchers.IO) {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        val userCookie = settingsRepository.getSettings().bilibiliCookie
        val cookie = wbiSigner.ensureBuvidCookie(userCookie)
        val params = mapOf(
            "search_type" to "video",
            "keyword" to trimmed,
            "order" to order,
            "page" to page.toString(),
            "page_size" to "20"
        )
        val signedQuery = wbiSigner.signQuery(params, userCookie)
        val req = Request.Builder()
            .url("https://api.bilibili.com/x/web-interface/wbi/search/type?$signedQuery")
            .header("User-Agent", BilibiliWbiSigner.USER_AGENT)
            .header("Referer", "https://search.bilibili.com/")
            .header("Cookie", cookie)
            .build()

        val root = executeJson(req)
        val code = root["code"]?.jsonPrimitive?.intOrNull ?: -1
        if (code != 0) {
            val msg = root["message"]?.jsonPrimitive?.contentOrNull ?: "搜索错误($code)"
            throw IllegalStateException("搜索失败：$msg")
        }

        val results = root["data"]?.jsonObject?.get("result")?.jsonArray ?: JsonArray(emptyList())
        results.mapNotNull { elem ->
            val obj = elem.jsonObject
            val bvid = obj["bvid"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            if (bvid.isBlank()) return@mapNotNull null
            BilibiliSearchResult(
                bvid = bvid,
                aid = obj["aid"]?.jsonPrimitive?.longOrNull ?: 0L,
                title = cleanHtmlTitle(obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty()),
                author = obj["author"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                coverUrl = normalizeCoverUrl(obj["pic"]?.jsonPrimitive?.contentOrNull),
                durationText = obj["duration"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                playCount = obj["play"]?.jsonPrimitive?.longOrNull ?: 0L,
                description = obj["description"]?.jsonPrimitive?.contentOrNull.orEmpty()
            )
        }
    }

    suspend fun fetchSubtitles(bvid: String, cid: Long): BilibiliSubtitleResult? =
        withContext(Dispatchers.IO) {
            val userCookie = settingsRepository.getSettings().bilibiliCookie
            val cookie = wbiSigner.ensureBuvidCookie(userCookie)
            val params = mapOf("bvid" to bvid, "cid" to cid.toString())
            val signedQuery = runCatching { wbiSigner.signQuery(params, userCookie) }.getOrNull()
            val url = if (signedQuery != null) {
                "https://api.bilibili.com/x/player/wbi/v2?$signedQuery"
            } else {
                "https://api.bilibili.com/x/player/v2?bvid=$bvid&cid=$cid"
            }

            val req = Request.Builder()
                .url(url)
                .header("User-Agent", BilibiliWbiSigner.USER_AGENT)
                .header("Referer", "https://www.bilibili.com/video/$bvid")
                .header("Cookie", cookie)
                .build()

            val root = executeJson(req)
            val subtitles = root["data"]?.jsonObject
                ?.get("subtitle")?.jsonObject
                ?.get("subtitles")?.jsonArray
                ?: return@withContext null

            if (subtitles.isEmpty()) return@withContext null

            // Prefer Chinese subtitles (zh-CN / ai-zh / zh-Hans / any zh)
            val chosen = subtitles
                .map { it.jsonObject }
                .sortedBy { obj ->
                    val lan = obj["lan"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase()
                    when {
                        lan == "zh-cn" || lan == "zh-hans" -> 0
                        lan == "ai-zh" -> 1
                        lan.contains("zh") -> 2
                        else -> 3
                    }
                }
                .firstOrNull() ?: return@withContext null

            val subUrl = normalizeCoverUrl(chosen["subtitle_url"]?.jsonPrimitive?.contentOrNull)
            if (subUrl.isBlank()) return@withContext null
            val lanDoc = chosen["lan_doc"]?.jsonPrimitive?.contentOrNull ?: "B站字幕"

            val subReq = Request.Builder()
                .url(subUrl)
                .header("User-Agent", BilibiliWbiSigner.USER_AGENT)
                .build()
            val subRoot = executeJson(subReq)
            val body = subRoot["body"]?.jsonArray ?: return@withContext null

            val cues = body.mapNotNull { elem ->
                val obj = elem.jsonObject
                val fromSec = obj["from"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val toSec = obj["to"]?.jsonPrimitive?.doubleOrNull ?: fromSec
                val content = obj["content"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (content.isEmpty()) return@mapNotNull null
                BilibiliSubtitleCue(
                    startMs = (fromSec * 1000.0).toLong(),
                    endMs = (toSec * 1000.0).toLong(),
                    text = content
                )
            }
            if (cues.isEmpty()) null else BilibiliSubtitleResult(lanDoc, cues)
        }

    private fun executeJson(request: Request): JsonObject {
        client.newCall(request).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("网络请求失败 HTTP ${resp.code}")
            }
            return json.parseToJsonElement(body).jsonObject
        }
    }
}
