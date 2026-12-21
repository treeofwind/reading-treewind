package com.windtree.app.data.repository

import com.windtree.app.data.local.WindTreeDatabase
import com.windtree.app.data.local.dao.ChapterSearchHit
import com.windtree.app.data.local.entity.BookEntity
import com.windtree.app.data.local.entity.BookItemEntity
import com.windtree.app.data.local.entity.BookmarkEntity
import com.windtree.app.data.local.entity.ChapterContentEntity
import com.windtree.app.data.local.entity.PlayHistoryEntity
import com.windtree.app.data.local.entity.TranscriptSegmentEntity
import com.windtree.app.data.model.CacheStatus
import com.windtree.app.data.model.TranscriptStatus
import kotlinx.coroutines.flow.Flow
import java.io.File

class LibraryRepository(private val db: WindTreeDatabase) {

    private val bookDao = db.bookDao()
    private val itemDao = db.bookItemDao()
    private val contentDao = db.chapterContentDao()
    private val transcriptDao = db.transcriptDao()
    private val bookmarkDao = db.bookmarkDao()
    private val historyDao = db.historyDao()

    fun observeAllBooks(): Flow<List<BookEntity>> = bookDao.observeAllBooks()
    fun observeBook(bookId: String): Flow<BookEntity?> = bookDao.observeBook(bookId)
    fun observeLastOpenedBook(): Flow<BookEntity?> = bookDao.observeLastOpenedBook()
    fun observeBookItems(bookId: String): Flow<List<BookItemEntity>> = itemDao.observeItems(bookId)
    fun observeBookItem(itemId: String): Flow<BookItemEntity?> = itemDao.observeItem(itemId)
    fun observeManagedCacheItems(): Flow<List<BookItemEntity>> = itemDao.observeManagedCacheItems()
    fun observeTranscript(itemId: String): Flow<List<TranscriptSegmentEntity>> =
        transcriptDao.observeSegments(itemId)
    fun observeBookmarks(bookId: String): Flow<List<BookmarkEntity>> =
        bookmarkDao.observeBookmarks(bookId)
    fun observeHistory(): Flow<List<PlayHistoryEntity>> = historyDao.observeHistory()

    suspend fun getBook(bookId: String): BookEntity? = bookDao.getBook(bookId)
    suspend fun getBookItems(bookId: String): List<BookItemEntity> = itemDao.getItems(bookId)
    suspend fun getBookItem(itemId: String): BookItemEntity? = itemDao.getItem(itemId)
    suspend fun getChapterContent(itemId: String): String? = contentDao.getContent(itemId)
    suspend fun getTranscript(itemId: String): List<TranscriptSegmentEntity> =
        transcriptDao.getSegments(itemId)

    suspend fun searchInBook(bookId: String, keyword: String): List<ChapterSearchHit> {
        if (keyword.isBlank()) return emptyList()
        return contentDao.searchInBook(bookId, keyword.trim())
    }

    suspend fun saveBookWithItems(
        book: BookEntity,
        items: List<BookItemEntity>,
        chapterContents: List<ChapterContentEntity> = emptyList()
    ) {
        val existing = bookDao.getBook(book.id)
        val mergedBook = if (existing != null) {
            book.copy(
                currentItemIndex = existing.currentItemIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)),
                currentPositionMs = existing.currentPositionMs,
                currentDurationMs = existing.currentDurationMs,
                currentItemTitle = existing.currentItemTitle.ifEmpty { items.firstOrNull()?.title.orEmpty() },
                playbackSpeed = existing.playbackSpeed,
                skipIntroSec = existing.skipIntroSec,
                skipOutroSec = existing.skipOutroSec,
                isPinned = existing.isPinned,
                addedAt = existing.addedAt
            )
        } else {
            book.copy(
                currentItemTitle = book.currentItemTitle.ifEmpty { items.firstOrNull()?.title.orEmpty() }
            )
        }

        val existingItems = if (existing != null) {
            itemDao.getItems(book.id).associateBy { it.id }
        } else {
            emptyMap()
        }

        val mergedItems = items.map { item ->
            val old = existingItems[item.id]
            if (old != null) {
                item.copy(
                    lastPositionMs = old.lastPositionMs,
                    isFinished = old.isFinished,
                    localAudioPath = old.localAudioPath,
                    cacheStatus = old.cacheStatus,
                    transcriptStatus = old.transcriptStatus,
                    transcriptSource = old.transcriptSource
                )
            } else {
                item
            }
        }

        bookDao.upsertBook(mergedBook)
        itemDao.upsertItems(mergedItems)
        if (chapterContents.isNotEmpty()) {
            contentDao.upsertContents(chapterContents)
        }
    }

    suspend fun saveProgress(
        bookId: String,
        itemId: String,
        itemIndex: Int,
        itemTitle: String,
        positionMs: Long,
        durationMs: Long,
        recordHistory: Boolean = true
    ) {
        val now = System.currentTimeMillis()
        val isFinished = durationMs > 0L && positionMs >= (durationMs * 0.96).toLong()
        bookDao.updateProgress(
            bookId = bookId,
            itemIndex = itemIndex,
            positionMs = positionMs,
            durationMs = durationMs,
            itemTitle = itemTitle,
            timestamp = now
        )
        itemDao.updateItemProgress(itemId, positionMs, isFinished)
        if (durationMs > 0L) {
            itemDao.updateItemDuration(itemId, durationMs)
        }
        if (recordHistory) {
            val book = bookDao.getBook(bookId) ?: return
            historyDao.deleteDuplicateEntry(bookId, itemId)
            historyDao.insertHistory(
                PlayHistoryEntity(
                    bookId = book.id,
                    bookTitle = book.title,
                    bookType = book.type,
                    coverUrl = book.coverUrl,
                    itemId = itemId,
                    itemIndex = itemIndex,
                    itemTitle = itemTitle,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    timestamp = now
                )
            )
        }
    }

    suspend fun updatePlaybackSpeed(bookId: String, speed: Float) {
        bookDao.updatePlaybackSpeed(bookId, speed.coerceIn(0.5f, 3.0f))
    }

    suspend fun updateSkipSettings(bookId: String, introSec: Int, outroSec: Int) {
        bookDao.updateSkipSettings(bookId, introSec.coerceIn(0, 300), outroSec.coerceIn(0, 300))
    }

    suspend fun setPinned(bookId: String, pinned: Boolean) {
        bookDao.setPinned(bookId, pinned)
    }

    suspend fun deleteBook(bookId: String) {
        // Delete cached audio files before deleting DB records
        val items = itemDao.getItems(bookId)
        items.forEach { item ->
            item.localAudioPath?.let { path ->
                runCatching { File(path).delete() }
            }
        }
        bookDao.deleteBook(bookId)
    }

    suspend fun updateCacheStatus(itemId: String, localPath: String?, status: CacheStatus) {
        itemDao.updateCacheStatus(itemId, localPath, status.name)
    }

    suspend fun updateTranscriptStatus(itemId: String, status: TranscriptStatus, source: String? = null) {
        itemDao.updateTranscriptStatus(itemId, status.name, source)
    }

    suspend fun saveTranscript(
        itemId: String,
        bookId: String,
        segments: List<TranscriptSegmentEntity>,
        source: String
    ) {
        transcriptDao.deleteSegmentsForItem(itemId)
        transcriptDao.insertSegments(segments)
        itemDao.updateTranscriptStatus(itemId, TranscriptStatus.COMPLETED.name, source)
    }

    suspend fun addBookmark(
        bookId: String,
        itemId: String,
        itemIndex: Int,
        itemTitle: String,
        positionMs: Long,
        excerpt: String,
        note: String = ""
    ) {
        bookmarkDao.insertBookmark(
            BookmarkEntity(
                bookId = bookId,
                itemId = itemId,
                itemIndex = itemIndex,
                itemTitle = itemTitle,
                positionMs = positionMs,
                excerpt = excerpt,
                note = note
            )
        )
    }

    suspend fun deleteBookmark(bookmarkId: Long) = bookmarkDao.deleteBookmark(bookmarkId)
    suspend fun deleteHistoryEntry(id: Long) = historyDao.deleteById(id)
    suspend fun clearHistory() = historyDao.clearAll()

    suspend fun getTotalCachedBytes(): Long {
        return itemDao.getAllCachedItems().sumOf { item ->
            item.localAudioPath?.let { File(it).takeIf { f -> f.exists() }?.length() } ?: 0L
        }
    }

    suspend fun clearAllCachedAudio() {
        val items = itemDao.getAllCachedItems()
        items.forEach { item ->
            item.localAudioPath?.let { runCatching { File(it).delete() } }
            itemDao.updateCacheStatus(item.id, null, CacheStatus.NONE.name)
        }
    }

    suspend fun clearBookCachedAudio(bookId: String) {
        val items = itemDao.getItems(bookId)
        items.forEach { item ->
            if (!item.localAudioPath.isNullOrBlank() || item.cacheStatus != CacheStatus.NONE.name) {
                item.localAudioPath?.let { runCatching { File(it).delete() } }
                itemDao.updateCacheStatus(item.id, null, CacheStatus.NONE.name)
            }
        }
    }
}
