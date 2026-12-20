package com.windtree.app.ebook

import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile

data class ParsedEpubBook(
    val title: String,
    val author: String,
    val description: String,
    val coverLocalPath: String,
    val chapters: List<ParsedChapter>
)

object EpubBookParser {

    fun parse(epubFile: File, coverOutputDir: File, bookId: String): ParsedEpubBook {
        ZipFile(epubFile).use { zip ->
            val containerXml = readZipEntryText(zip, "META-INF/container.xml")
                ?: throw IllegalStateException("无效的 EPUB 文件：缺少 container.xml")

            val containerDoc = Jsoup.parse(containerXml, "", Parser.xmlParser())
            val opfPath = containerDoc.selectFirst("rootfile")?.attr("full-path")
                ?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("无法定位 EPUB OPF 清单路径")

            val opfDir = opfPath.substringBeforeLast('/', missingDelimiterValue = "")
            val opfXml = readZipEntryText(zip, opfPath)
                ?: throw IllegalStateException("无法读取 EPUB 元数据 ($opfPath)")
            val opfDoc = Jsoup.parse(opfXml, "", Parser.xmlParser())

            val title = opfDoc.selectFirst("dc|title, title")?.text()?.trim().orEmpty()
                .ifBlank { epubFile.nameWithoutExtension }
            val author = opfDoc.selectFirst("dc|creator, creator")?.text()?.trim().orEmpty()
            val description = opfDoc.selectFirst("dc|description, description")?.text()?.trim().orEmpty()

            // Manifest map: id -> href & media-type
            val manifestHref = mutableMapOf<String, String>()
            val manifestMedia = mutableMapOf<String, String>()
            var ncxPath: String? = null
            var navPath: String? = null
            var coverId: String? = opfDoc.selectFirst("meta[name=cover]")?.attr("content")

            for (item in opfDoc.select("manifest > item")) {
                val id = item.attr("id")
                val href = item.attr("href")
                val mediaType = item.attr("media-type")
                val props = item.attr("properties")
                if (id.isNotBlank() && href.isNotBlank()) {
                    manifestHref[id] = href
                    manifestMedia[id] = mediaType
                    if (mediaType == "application/x-dtbncx+xml") {
                        ncxPath = resolvePath(opfDir, href)
                    }
                    if (props.contains("nav")) {
                        navPath = resolvePath(opfDir, href)
                    }
                    if (props.contains("cover-image") && coverId == null) {
                        coverId = id
                    }
                }
            }

            // Extract cover image if present
            val coverLocalPath = extractCover(zip, opfDir, coverId, manifestHref, manifestMedia, coverOutputDir, bookId)

            // Extract TOC labels (href -> label)
            val tocLabels = mutableMapOf<String, String>()
            navPath?.let { path ->
                readZipEntryText(zip, path)?.let { html ->
                    val navDir = path.substringBeforeLast('/', "")
                    val navDoc = Jsoup.parse(html)
                    for (a in navDoc.select("nav a[href]")) {
                        val href = resolvePath(navDir, a.attr("href").substringBefore('#'))
                        val label = a.text().trim()
                        if (label.isNotEmpty() && !tocLabels.containsKey(href)) {
                            tocLabels[href] = label
                        }
                    }
                }
            }
            ncxPath?.let { path ->
                readZipEntryText(zip, path)?.let { xml ->
                    val ncxDir = path.substringBeforeLast('/', "")
                    val ncxDoc = Jsoup.parse(xml, "", Parser.xmlParser())
                    for (point in ncxDoc.select("navPoint")) {
                        val label = point.selectFirst("navLabel > text")?.text()?.trim().orEmpty()
                        val src = point.selectFirst("content")?.attr("src")?.substringBefore('#').orEmpty()
                        if (label.isNotEmpty() && src.isNotEmpty()) {
                            val full = resolvePath(ncxDir, src)
                            if (!tocLabels.containsKey(full)) {
                                tocLabels[full] = label
                            }
                        }
                    }
                }
            }

            // Walk spine for chapters in reading order
            val chapters = mutableListOf<ParsedChapter>()
            val spineRefs = opfDoc.select("spine > itemref")
            var index = 1

            for (ref in spineRefs) {
                val idref = ref.attr("idref")
                val href = manifestHref[idref] ?: continue
                val fullPath = resolvePath(opfDir, href.substringBefore('#'))
                val html = readZipEntryText(zip, fullPath) ?: continue
                val doc = Jsoup.parse(html)
                doc.select("script, style").remove()

                val extractedText = extractFormattedText(doc)
                if (extractedText.length < 10) continue

                val heading = tocLabels[fullPath]
                    ?: doc.selectFirst("h1, h2, h3, title")?.text()?.trim()?.takeIf { it.isNotBlank() }
                    ?: "第${index}章"

                chapters.add(ParsedChapter(title = heading, content = extractedText))
                index++
            }

            if (chapters.isEmpty()) {
                throw IllegalStateException("未在 EPUB 中提取到可读章节正文")
            }

            return ParsedEpubBook(
                title = title,
                author = author,
                description = description,
                coverLocalPath = coverLocalPath,
                chapters = chapters
            )
        }
    }

    private fun extractFormattedText(doc: org.jsoup.nodes.Document): String {
        val body = doc.body() ?: return ""
        val blocks = body.select("p, h1, h2, h3, h4, blockquote, li, div")
        val sb = StringBuilder()
        if (blocks.isNotEmpty()) {
            for (el in blocks) {
                // Skip container divs that wrap other block elements to prevent duplication
                if (el.tagName() == "div" && el.select("p, div, h1, h2, h3").size > 1) continue
                val text = el.text().trim()
                if (text.isNotEmpty()) {
                    sb.append(text).append("\n\n")
                }
            }
        }
        val result = sb.toString().trim()
        return if (result.isNotEmpty()) result else body.text().trim()
    }

    private fun extractCover(
        zip: ZipFile,
        opfDir: String,
        coverId: String?,
        manifestHref: Map<String, String>,
        manifestMedia: Map<String, String>,
        coverOutputDir: File,
        bookId: String
    ): String {
        val targetId = coverId ?: manifestMedia.entries
            .firstOrNull { it.key.contains("cover", ignoreCase = true) && it.value.startsWith("image/") }
            ?.key ?: return ""
        val href = manifestHref[targetId] ?: return ""
        val fullPath = resolvePath(opfDir, href)
        val entry = zip.getEntry(fullPath) ?: return ""

        coverOutputDir.mkdirs()
        val ext = href.substringAfterLast('.', "jpg").take(5)
        val outFile = File(coverOutputDir, "${bookId}_cover.$ext")
        runCatching {
            zip.getInputStream(entry).use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output)
                }
            }
        }
        return if (outFile.exists() && outFile.length() > 0L) outFile.absolutePath else ""
    }

    private fun readZipEntryText(zip: ZipFile, path: String): String? {
        val entry = zip.getEntry(path)
            ?: zip.getEntry(path.removePrefix("/"))
            ?: return null
        return zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private fun resolvePath(baseDir: String, relative: String): String {
        val cleanRel = relative.removePrefix("/")
        if (baseDir.isBlank()) return cleanRel
        val combined = "$baseDir/$cleanRel"
        val parts = ArrayDeque<String>()
        for (segment in combined.split('/')) {
            when (segment) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeLast()
                else -> parts.addLast(segment)
            }
        }
        return parts.joinToString("/")
    }
}
