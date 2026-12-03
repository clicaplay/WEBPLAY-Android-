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
    version = 3,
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

        fun getInstance(context: Context): WebplayDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    WebplayDatabase::class.java,
                    "webplay_sources.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
