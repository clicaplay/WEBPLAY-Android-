package com.clica.webplay.data.local

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "epg_sources")
data class EpgSourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val url: String,
    val serverId: Long? = null, // null = fonte global compartilhada entre servidores
    val isAutoServerEpg: Boolean = false,
    val isEnabled: Boolean = true,
    val lastUpdatedAt: Long = 0L,
    val lastStatus: String = "IDLE", // IDLE, SYNCING, OK, ERROR
    val lastMessage: String = "Aguardando atualização",
    val channelsCount: Int = 0,
    val programsCount: Int = 0
)

@Entity(
    tableName = "epg_channel_links",
    indices = [
        Index(value = ["serverId"]),
        Index(value = ["epgChannelId"])
    ]
)
data class EpgChannelLinkEntity(
    @PrimaryKey val compositeId: String,
    val serverId: Long,
    val epgChannelId: String, // epg_channel_id (Xtream) ou tvg-id (M3U), lowercase trimmed
    val tvgName: String,      // tvg-name ou nome normalizado
    val tvgChno: String       // num (Xtream) ou tvg-chno (M3U)
)

@Entity(
    tableName = "epg_channel_meta",
    primaryKeys = ["sourceId", "xmltvChannelId"],
    indices = [
        Index(value = ["sourceId", "normalizedId"]),
        Index(value = ["sourceId", "normalizedName"]),
        Index(value = ["sourceId", "channelNumber"])
    ]
)
data class EpgChannelMetaEntity(
    val sourceId: Long,
    val xmltvChannelId: String,
    val normalizedId: String,
    val displayName: String,
    val normalizedName: String,
    val channelNumber: String,
    val iconUrl: String?,
    val syncRunId: Long
)

@Entity(
    tableName = "epg_programs",
    indices = [
        Index(value = ["sourceId", "normalizedChannelId", "startTimeMs"]),
        Index(value = ["sourceId", "syncRunId"]),
        Index(value = ["endTimeMs"])
    ]
)
data class EpgProgramEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val sourceId: Long,
    val xmltvChannelId: String,
    val normalizedChannelId: String,
    val title: String,
    val description: String?,
    val category: String?,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val syncRunId: Long
)

@Dao
interface EpgDao {
    // --- Fontes EPG ---
    @Query("SELECT * FROM epg_sources ORDER BY serverId IS NOT NULL, name ASC")
    fun observeAllSources(): Flow<List<EpgSourceEntity>>

    @Query("SELECT * FROM epg_sources ORDER BY serverId IS NOT NULL, name ASC")
    suspend fun getAllSourcesSync(): List<EpgSourceEntity>

    @Query("SELECT * FROM epg_sources WHERE isEnabled = 1 ORDER BY serverId IS NOT NULL, id ASC")
    suspend fun getEnabledSourcesSync(): List<EpgSourceEntity>

    @Query("SELECT * FROM epg_sources WHERE id = :id LIMIT 1")
    suspend fun getSourceById(id: Long): EpgSourceEntity?

    @Query("SELECT * FROM epg_sources WHERE serverId = :serverId AND isAutoServerEpg = 1 LIMIT 1")
    suspend fun getAutoSourceForServer(serverId: Long): EpgSourceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSource(source: EpgSourceEntity): Long

    @Update
    suspend fun updateSource(source: EpgSourceEntity)

    @Query("DELETE FROM epg_sources WHERE id = :sourceId")
    suspend fun deleteSourceById(sourceId: Long)

    @Query(
        """
        UPDATE epg_sources
        SET lastStatus = :status, lastMessage = :message, lastUpdatedAt = :updatedAt,
            channelsCount = :channelsCount, programsCount = :programsCount
        WHERE id = :sourceId
        """
    )
    suspend fun updateSourceSyncStatus(
        sourceId: Long,
        status: String,
        message: String,
        updatedAt: Long,
        channelsCount: Int,
        programsCount: Int
    )

    @Query("UPDATE epg_sources SET lastStatus = :status, lastMessage = :message WHERE id = :sourceId")
    suspend fun updateSourceStateOnly(sourceId: Long, status: String, message: String)

    // --- Vínculos de canais (Xtream / M3U) ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChannelLinks(links: List<EpgChannelLinkEntity>)

    @Query("SELECT * FROM epg_channel_links WHERE compositeId = :compositeId LIMIT 1")
    suspend fun getChannelLink(compositeId: String): EpgChannelLinkEntity?

    @Query("SELECT * FROM epg_channel_links WHERE compositeId IN (:compositeIds)")
    suspend fun getChannelLinksByIds(compositeIds: List<String>): List<EpgChannelLinkEntity>

    @Query("DELETE FROM epg_channel_links WHERE serverId = :serverId")
    suspend fun deleteChannelLinksForServer(serverId: Long)

    @Query("SELECT DISTINCT epgChannelId FROM epg_channel_links WHERE (:serverId IS NULL OR serverId = :serverId) AND epgChannelId != ''")
    suspend fun getActiveLinkedChannelIds(serverId: Long?): List<String>

    @Query("SELECT DISTINCT tvgName FROM epg_channel_links WHERE (:serverId IS NULL OR serverId = :serverId) AND tvgName != ''")
    suspend fun getActiveLinkedTvgNames(serverId: Long?): List<String>

    @Query("SELECT DISTINCT tvgChno FROM epg_channel_links WHERE (:serverId IS NULL OR serverId = :serverId) AND tvgChno != ''")
    suspend fun getActiveLinkedChannelNumbers(serverId: Long?): List<String>

    // --- Metadados de canais XMLTV ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertChannelMeta(items: List<EpgChannelMetaEntity>)

    @Query("DELETE FROM epg_channel_meta WHERE sourceId = :sourceId AND syncRunId != :keepRunId")
    suspend fun deleteOldChannelMeta(sourceId: Long, keepRunId: Long)

    @Query("DELETE FROM epg_channel_meta WHERE sourceId = :sourceId AND syncRunId = :failedRunId")
    suspend fun deleteFailedChannelMeta(sourceId: Long, failedRunId: Long)

    @Query("DELETE FROM epg_channel_meta WHERE sourceId = :sourceId")
    suspend fun deleteAllChannelMetaForSource(sourceId: Long)

    @Query("SELECT * FROM epg_channel_meta WHERE sourceId IN (:sourceIds) AND normalizedId = :normalizedId LIMIT 1")
    suspend fun findMetaByNormalizedId(sourceIds: List<Long>, normalizedId: String): EpgChannelMetaEntity?

    @Query("SELECT * FROM epg_channel_meta WHERE sourceId IN (:sourceIds) AND normalizedName = :normalizedName LIMIT 1")
    suspend fun findMetaByNormalizedName(sourceIds: List<Long>, normalizedName: String): EpgChannelMetaEntity?

    @Query("SELECT * FROM epg_channel_meta WHERE sourceId IN (:sourceIds) AND channelNumber = :chno AND channelNumber != '' LIMIT 1")
    suspend fun findMetaByChannelNumber(sourceIds: List<Long>, chno: String): EpgChannelMetaEntity?

    // --- Programas XMLTV ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPrograms(programs: List<EpgProgramEntity>)

    @Query("DELETE FROM epg_programs WHERE sourceId = :sourceId AND syncRunId != :keepRunId")
    suspend fun deleteOldPrograms(sourceId: Long, keepRunId: Long)

    @Query("DELETE FROM epg_programs WHERE sourceId = :sourceId AND syncRunId = :failedRunId")
    suspend fun deleteFailedPrograms(sourceId: Long, failedRunId: Long)

    @Query("DELETE FROM epg_programs WHERE sourceId = :sourceId")
    suspend fun deleteAllProgramsForSource(sourceId: Long)

    @Query("DELETE FROM epg_programs WHERE endTimeMs < :cutoffMs")
    suspend fun deleteExpiredPrograms(cutoffMs: Long)

    @Query(
        """
        SELECT * FROM epg_programs
        WHERE sourceId = :sourceId
          AND normalizedChannelId = :normalizedChannelId
          AND endTimeMs > :nowMs
        ORDER BY startTimeMs ASC
        LIMIT 3
        """
    )
    suspend fun getNowAndNextPrograms(
        sourceId: Long,
        normalizedChannelId: String,
        nowMs: Long
    ): List<EpgProgramEntity>

    @Query(
        """
        SELECT * FROM epg_programs
        WHERE sourceId = :sourceId
          AND normalizedChannelId = :normalizedChannelId
          AND endTimeMs > :windowStartMs
          AND startTimeMs < :windowEndMs
        ORDER BY startTimeMs ASC
        """
    )
    suspend fun getProgramsForChannelInWindow(
        sourceId: Long,
        normalizedChannelId: String,
        windowStartMs: Long,
        windowEndMs: Long
    ): List<EpgProgramEntity>

    @Query("SELECT MIN(startTimeMs) FROM epg_programs WHERE endTimeMs > :nowMs")
    suspend fun getEarliestProgramStart(nowMs: Long): Long?

    @Query("SELECT MAX(endTimeMs) FROM epg_programs WHERE endTimeMs > :nowMs")
    suspend fun getLatestProgramEnd(nowMs: Long): Long?
}

@Database(
    entities = [
        EpgSourceEntity::class,
        EpgChannelLinkEntity::class,
        EpgChannelMetaEntity::class,
        EpgProgramEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class WebplayEpgDatabase : RoomDatabase() {
    abstract fun epgDao(): EpgDao

    companion object {
        @Volatile
        private var INSTANCE: WebplayEpgDatabase? = null

        fun getInstance(context: Context): WebplayEpgDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    WebplayEpgDatabase::class.java,
                    "webplay_epg.db"
                )
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
