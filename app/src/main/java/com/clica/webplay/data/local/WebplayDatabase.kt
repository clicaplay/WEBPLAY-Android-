package com.clica.webplay.data.local

import android.content.Context
import androidx.room.*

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
    version = 1,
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

        fun getInstance(context: Context): WebplayDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    WebplayDatabase::class.java,
                    "webplay_sources.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
