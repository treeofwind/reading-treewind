package com.windtree.app.ebook

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.windtree.app.data.local.entity.BookEntity
import com.windtree.app.data.local.entity.BookItemEntity
import com.windtree.app.data.local.entity.ChapterContentEntity
import com.windtree.app.data.model.BookType
import com.windtree.app.data.repository.LibraryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

class LocalBookImporter(
    private val context: Context,
    private val libraryRepository: LibraryRepository
) {
    private val booksDir: File
        get() = File(context.filesDir, "local_books").apply { mkdirs() }

    private val coversDir: File
        get() = File(context.filesDir, "book_covers").apply { mkdirs() }

    suspend fun importFromUri(uri: Uri): BookEntity = withContext(Dispatchers.IO) {
        val displayName = resolveFileName(uri) ?: "未命名书籍.txt"
        val bookId = "local_${UUID.randomUUID().toString().take(12)}"
        val ext = displayName.substringAfterLast('.', "").lowercase()

        val copiedFile = File(booksDir, "${bookId}.${ext.ifBlank { "txt" }}")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(copiedFile).use { output ->
                input.copyTo(output)
            }
        } ?: throw IllegalStateException("无法读取所选文件，请检查存储权限")

        val isZipHeader = copiedFile.inputStream().use { stream ->
            val hdr = ByteArray(4)
            stream.read(hdr) >= 2 && hdr[0] == 0x50.toByte() && hdr[1] == 0x4B.toByte()
        }

        val isEpub = ext == "epub" || isZipHeader

        val bookTitle: String
        val author: String
        val description: String
        val coverPath: String
        val bookType: BookType
        val chapters: List<ParsedChapter>

        if (isEpub) {
            val parsed = EpubBookParser.parse(copiedFile, coversDir, bookId)
            bookTitle = parsed.title
            author = parsed.author
            description = parsed.description
            coverPath = parsed.coverLocalPath
            bookType = BookType.LOCAL_EPUB
            chapters = parsed.chapters
        } else {
            val rawBytes = copiedFile.readBytes()
            val fullText = TxtBookParser.detectAndDecode(rawBytes)
            if (fullText.isBlank()) {
                copiedFile.delete()
                throw IllegalStateException("TXT 文件内容为空")
            }
            bookTitle = displayName.substringBeforeLast('.').ifBlank { "本地TXT小说" }
            author = "本地导入"
            description = fullText.take(120).replace("\n", " ")
            coverPath = ""
            bookType = BookType.LOCAL_TXT
            chapters = TxtBookParser.splitChapters(fullText, bookTitle)
        }

        val items = chapters.mapIndexed { idx, ch ->
            BookItemEntity(
                id = "${bookId}_ch_$idx",
                bookId = bookId,
                itemIndex = idx,
                title = ch.title,
                durationMs = ch.content.length.toLong()
            )
        }

        val contents = chapters.mapIndexed { idx, ch ->
            ChapterContentEntity(
                itemId = "${bookId}_ch_$idx",
                bookId = bookId,
                content = ch.content
            )
        }

        val book = BookEntity(
            id = bookId,
            type = bookType.name,
            title = bookTitle,
            author = author,
            coverUrl = coverPath,
            description = description,
            sourceUrl = copiedFile.absolutePath,
            totalItems = items.size,
            currentItemIndex = 0,
            currentPositionMs = 0L,
            currentDurationMs = items.firstOrNull()?.durationMs ?: 0L,
            currentItemTitle = items.firstOrNull()?.title.orEmpty()
        )

        libraryRepository.saveBookWithItems(book, items, contents)
        book
    }

    private fun resolveFileName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
    }
}
