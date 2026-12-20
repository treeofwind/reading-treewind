package com.windtree.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.windtree.app.data.local.dao.BookDao
import com.windtree.app.data.local.dao.BookItemDao
import com.windtree.app.data.local.dao.BookmarkDao
import com.windtree.app.data.local.dao.ChapterContentDao
import com.windtree.app.data.local.dao.HistoryDao
import com.windtree.app.data.local.dao.TranscriptDao
import com.windtree.app.data.local.entity.BookEntity
import com.windtree.app.data.local.entity.BookItemEntity
import com.windtree.app.data.local.entity.BookmarkEntity
import com.windtree.app.data.local.entity.ChapterContentEntity
import com.windtree.app.data.local.entity.PlayHistoryEntity
import com.windtree.app.data.local.entity.TranscriptSegmentEntity

@Database(
    entities = [
        BookEntity::class,
        BookItemEntity::class,
        ChapterContentEntity::class,
        TranscriptSegmentEntity::class,
        BookmarkEntity::class,
        PlayHistoryEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class WindTreeDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun bookItemDao(): BookItemDao
    abstract fun chapterContentDao(): ChapterContentDao
    abstract fun transcriptDao(): TranscriptDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun historyDao(): HistoryDao

    companion object {
        @Volatile
        private var INSTANCE: WindTreeDatabase? = null

        fun getInstance(context: Context): WindTreeDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    WindTreeDatabase::class.java,
                    "windtree.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}
