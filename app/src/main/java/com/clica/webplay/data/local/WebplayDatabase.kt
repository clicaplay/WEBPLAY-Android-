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
    entities = [ServerEntity::class, MediaItemEntity::class, WatchHistoryEntity::class],
    version = 2,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class WebplayDatabase : RoomDatabase() {
    abstract fun serverDao(): ServerDao
    abstract fun mediaDao(): MediaDao
    abstract fun watchHistoryDao(): WatchHistoryDao

    companion object {
        @Volatile
        private var INSTANCE: WebplayDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_media_items_category ON media_items(category)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_media_items_type ON media_items(type)")
            }
        }

        fun getInstance(context: Context): WebplayDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    WebplayDatabase::class.java,
                    "webplay_sources.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
