package com.windtree.app.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey
    val id: String,
    val type: String, // BookType.name
    val title: String,
    val author: String = "",
    val coverUrl: String = "",
    val description: String = "",
    val sourceUrl: String = "",
    val bvid: String? = null,
    val aid: Long? = null,
    val seasonId: Long? = null,
    val totalItems: Int = 0,
    val currentItemIndex: Int = 0,
    val currentPositionMs: Long = 0L, // Audio ms OR Ebook character/scroll offset
    val currentDurationMs: Long = 0L, // Episode duration ms OR Ebook chapter length
    val currentItemTitle: String = "",
    val playbackSpeed: Float = 1.0f,
    val skipIntroSec: Int = 0,
    val skipOutroSec: Int = 0,
    val isPinned: Boolean = false,
    val category: String = "",
    val addedAt: Long = System.currentTimeMillis(),
    val lastOpenedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "book_items",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("bookId"), Index(value = ["bookId", "itemIndex"])]
)
data class BookItemEntity(
    @PrimaryKey
    val id: String,
    val bookId: String,
    val itemIndex: Int,
    val title: String,
    val bvid: String? = null,
    val cid: Long? = null,
    val durationMs: Long = 0L,
    val lastPositionMs: Long = 0L,
    val isFinished: Boolean = false,
    val localAudioPath: String? = null,
    val cacheStatus: String = "NONE", // CacheStatus.name
    val transcriptStatus: String = "NONE", // TranscriptStatus.name
    val transcriptSource: String? = null
)

@Entity(
    tableName = "chapter_contents",
    foreignKeys = [
        ForeignKey(
            entity = BookItemEntity::class,
            parentColumns = ["id"],
            childColumns = ["itemId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("bookId")]
)
data class ChapterContentEntity(
    @PrimaryKey
    val itemId: String,
    val bookId: String,
    val content: String
)

@Entity(
    tableName = "transcript_segments",
    foreignKeys = [
        ForeignKey(
            entity = BookItemEntity::class,
            parentColumns = ["id"],
            childColumns = ["itemId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("itemId"), Index("bookId")]
)
data class TranscriptSegmentEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val itemId: String,
    val bookId: String,
    val segmentIndex: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val paragraphBreak: Boolean = false
)

@Entity(
    tableName = "bookmarks",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("bookId")]
)
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val bookId: String,
    val itemId: String,
    val itemIndex: Int,
    val itemTitle: String,
    val positionMs: Long,
    val excerpt: String = "",
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "play_history",
    indices = [Index("bookId"), Index("timestamp")]
)
data class PlayHistoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val bookId: String,
    val bookTitle: String,
    val bookType: String,
    val coverUrl: String,
    val itemId: String,
    val itemIndex: Int,
    val itemTitle: String,
    val positionMs: Long,
    val durationMs: Long,
    val timestamp: Long = System.currentTimeMillis()
)
