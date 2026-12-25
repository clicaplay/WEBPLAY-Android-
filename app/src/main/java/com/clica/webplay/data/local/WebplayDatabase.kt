package com.clica.webplay.data.local

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

class Converters {
    @TypeConverter
    fun fromConnectionStatus(value: ConnectionStatus): String = value.name

    @TypeConverter
    fun toConnectionStatus(value: String): ConnectionStatus = ConnectionStatus.valueOf(value)

    @TypeConverter
    fun fromMediaType(value: MediaType): String = value.name

    @TypeConverter
    fun toMediaType(value: String): MediaType = MediaType.valueOf(value)
}

@Database(
    entities = [ServerEntity::class, MediaItemEntity::class, WatchHistoryEntity::class, FavoriteEntity::class],
    version = 6,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class WebplayDatabase : RoomDatabase() {
    abstract fun serverDao(): ServerDao
    abstract fun mediaDao(): MediaDao
    abstract fun watchHistoryDao(): WatchHistoryDao
    abstract fun favoriteDao(): FavoriteDao

    companion object {
        @Volatile
        private var INSTANCE: WebplayDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_media_items_category ON media_items(category)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_media_items_type ON media_items(type)")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_items ADD COLUMN isAdult INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE media_items ADD COLUMN logicalChannelKey TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE media_items ADD COLUMN logicalChannelName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE media_items ADD COLUMN qualityLabel TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE media_items ADD COLUMN qualityRank INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_media_items_isAdult ON media_items(isAdult)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_media_items_logicalChannelKey ON media_items(logicalChannelKey)")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS favorites (
                        contentGroupKey TEXT NOT NULL PRIMARY KEY,
                        representativeCompositeId TEXT NOT NULL,
                        title TEXT NOT NULL,
                        normalizedTitle TEXT NOT NULL,
                        type TEXT NOT NULL,
                        category TEXT NOT NULL,
                        posterUrl TEXT,
                        isAdult INTEGER NOT NULL DEFAULT 0,
                        logicalChannelKey TEXT NOT NULL DEFAULT '',
                        addedAt INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_favorites_type ON favorites(type)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_favorites_isAdult ON favorites(isAdult)")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE watch_history ADD COLUMN profileId TEXT NOT NULL DEFAULT 'default'")
                db.execSQL("ALTER TABLE watch_history ADD COLUMN mediaType TEXT NOT NULL DEFAULT 'MOVIE'")
                db.execSQL("ALTER TABLE watch_history ADD COLUMN title TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE watch_history ADD COLUMN posterUrl TEXT")
                db.execSQL("ALTER TABLE watch_history ADD COLUMN seasonNumber INTEGER")
                db.execSQL("ALTER TABLE watch_history ADD COLUMN episodeNumber INTEGER")
                db.execSQL("ALTER TABLE watch_history ADD COLUMN episodeId TEXT")
                db.execSQL("ALTER TABLE watch_history ADD COLUMN episodeTitle TEXT")
                db.execSQL("ALTER TABLE watch_history ADD COLUMN nextSeasonNumber INTEGER")
                db.execSQL("ALTER TABLE watch_history ADD COLUMN nextEpisodeNumber INTEGER")
                db.execSQL("ALTER TABLE watch_history ADD COLUMN nextEpisodeId TEXT")
                db.execSQL("ALTER TABLE watch_history ADD COLUMN nextEpisodeTitle TEXT")
                db.execSQL("ALTER TABLE watch_history ADD COLUMN nextEpisodeStreamUrl TEXT")
                db.execSQL("ALTER TABLE watch_history ADD COLUMN isCompleted INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_watch_history_profileId ON watch_history(profileId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_watch_history_isCompleted ON watch_history(isCompleted)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_watch_history_updatedAt ON watch_history(updatedAt)")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE media_items ADD COLUMN rating REAL NOT NULL DEFAULT 0.0")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_media_items_rating ON media_items(rating)")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_media_items_type_isAdult_serverId ON media_items(type, isAdult, serverId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_media_items_type_isAdult_rating ON media_items(type, isAdult, rating)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_media_items_category_type_isAdult ON media_items(category, type, isAdult)")
            }
        }

        fun getInstance(context: Context): WebplayDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    WebplayDatabase::class.java,
                    "webplay_sources.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                    .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                    .addCallback(object : RoomDatabase.Callback() {
                        override fun onOpen(db: SupportSQLiteDatabase) {
                            super.onOpen(db)
                            runCatching {
                                db.execSQL("PRAGMA synchronous = NORMAL")
                                db.execSQL("PRAGMA temp_store = MEMORY")
                                db.execSQL("PRAGMA cache_size = -8000")
                            }
                        }
                    })
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
