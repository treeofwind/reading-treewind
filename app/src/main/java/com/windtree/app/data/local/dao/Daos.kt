package com.windtree.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.windtree.app.data.local.entity.BookEntity
import com.windtree.app.data.local.entity.BookItemEntity
import com.windtree.app.data.local.entity.BookmarkEntity
import com.windtree.app.data.local.entity.ChapterContentEntity
import com.windtree.app.data.local.entity.PlayHistoryEntity
import com.windtree.app.data.local.entity.TranscriptSegmentEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    @Query("SELECT * FROM books ORDER BY isPinned DESC, lastOpenedAt DESC")
    fun observeAllBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE id = :bookId")
    fun observeBook(bookId: String): Flow<BookEntity?>

    @Query("SELECT * FROM books WHERE id = :bookId")
    suspend fun getBook(bookId: String): BookEntity?

    @Query("SELECT * FROM books ORDER BY lastOpenedAt DESC LIMIT 1")
    fun observeLastOpenedBook(): Flow<BookEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBook(book: BookEntity)

    @Update
    suspend fun updateBook(book: BookEntity)

    @Query(
        """
        UPDATE books SET 
            currentItemIndex = :itemIndex,
            currentPositionMs = :positionMs,
            currentDurationMs = :durationMs,
            currentItemTitle = :itemTitle,
            lastOpenedAt = :timestamp
        WHERE id = :bookId
        """
    )
    suspend fun updateProgress(
        bookId: String,
        itemIndex: Int,
        positionMs: Long,
        durationMs: Long,
        itemTitle: String,
        timestamp: Long = System.currentTimeMillis()
    )

    @Query("UPDATE books SET playbackSpeed = :speed WHERE id = :bookId")
    suspend fun updatePlaybackSpeed(bookId: String, speed: Float)

    @Query("UPDATE books SET skipIntroSec = :introSec, skipOutroSec = :outroSec WHERE id = :bookId")
    suspend fun updateSkipSettings(bookId: String, introSec: Int, outroSec: Int)

    @Query("UPDATE books SET isPinned = :pinned WHERE id = :bookId")
    suspend fun setPinned(bookId: String, pinned: Boolean)

    @Query("DELETE FROM books WHERE id = :bookId")
    suspend fun deleteBook(bookId: String)
}

@Dao
interface BookItemDao {
    @Query("SELECT * FROM book_items WHERE bookId = :bookId ORDER BY itemIndex ASC")
    fun observeItems(bookId: String): Flow<List<BookItemEntity>>

    @Query("SELECT * FROM book_items WHERE bookId = :bookId ORDER BY itemIndex ASC")
    suspend fun getItems(bookId: String): List<BookItemEntity>

    @Query("SELECT * FROM book_items WHERE id = :itemId")
    suspend fun getItem(itemId: String): BookItemEntity?

    @Query("SELECT * FROM book_items WHERE id = :itemId")
    fun observeItem(itemId: String): Flow<BookItemEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItems(items: List<BookItemEntity>)

    @Query("UPDATE book_items SET lastPositionMs = :positionMs, isFinished = :isFinished WHERE id = :itemId")
    suspend fun updateItemProgress(itemId: String, positionMs: Long, isFinished: Boolean)

    @Query("UPDATE book_items SET durationMs = :durationMs WHERE id = :itemId")
    suspend fun updateItemDuration(itemId: String, durationMs: Long)

    @Query("UPDATE book_items SET localAudioPath = :localPath, cacheStatus = :status WHERE id = :itemId")
    suspend fun updateCacheStatus(itemId: String, localPath: String?, status: String)

    @Query("UPDATE book_items SET transcriptStatus = :status, transcriptSource = :source WHERE id = :itemId")
    suspend fun updateTranscriptStatus(itemId: String, status: String, source: String?)

    @Query("SELECT * FROM book_items WHERE cacheStatus = 'CACHED'")
    suspend fun getAllCachedItems(): List<BookItemEntity>

    @Query("SELECT * FROM book_items WHERE cacheStatus IN ('CACHED', 'DOWNLOADING', 'FAILED') ORDER BY bookId ASC, itemIndex ASC")
    fun observeManagedCacheItems(): Flow<List<BookItemEntity>>
}

@Dao
interface ChapterContentDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertContents(contents: List<ChapterContentEntity>)

    @Query("SELECT content FROM chapter_contents WHERE itemId = :itemId")
    suspend fun getContent(itemId: String): String?

    @Query(
        """
        SELECT cc.itemId, bi.itemIndex, bi.title, cc.content 
        FROM chapter_contents cc 
        INNER JOIN book_items bi ON cc.itemId = bi.id 
        WHERE cc.bookId = :bookId AND cc.content LIKE '%' || :keyword || '%'
        ORDER BY bi.itemIndex ASC
        LIMIT 80
        """
    )
    suspend fun searchInBook(bookId: String, keyword: String): List<ChapterSearchHit>
}

data class ChapterSearchHit(
    val itemId: String,
    val itemIndex: Int,
    val title: String,
    val content: String
)

@Dao
interface TranscriptDao {
    @Query("SELECT * FROM transcript_segments WHERE itemId = :itemId ORDER BY segmentIndex ASC")
    fun observeSegments(itemId: String): Flow<List<TranscriptSegmentEntity>>

    @Query("SELECT * FROM transcript_segments WHERE itemId = :itemId ORDER BY segmentIndex ASC")
    suspend fun getSegments(itemId: String): List<TranscriptSegmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSegments(segments: List<TranscriptSegmentEntity>)

    @Query("DELETE FROM transcript_segments WHERE itemId = :itemId")
    suspend fun deleteSegmentsForItem(itemId: String)

    @Query("SELECT COUNT(*) FROM transcript_segments WHERE itemId = :itemId")
    suspend fun countSegments(itemId: String): Int
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId ORDER BY createdAt DESC")
    fun observeBookmarks(bookId: String): Flow<List<BookmarkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBookmark(bookmark: BookmarkEntity): Long

    @Query("DELETE FROM bookmarks WHERE id = :bookmarkId")
    suspend fun deleteBookmark(bookmarkId: Long)
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM play_history ORDER BY timestamp DESC LIMIT 200")
    fun observeHistory(): Flow<List<PlayHistoryEntity>>

    @Query("DELETE FROM play_history WHERE bookId = :bookId AND itemId = :itemId")
    suspend fun deleteDuplicateEntry(bookId: String, itemId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistory(entry: PlayHistoryEntity)

    @Query("DELETE FROM play_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM play_history")
    suspend fun clearAll()
}
