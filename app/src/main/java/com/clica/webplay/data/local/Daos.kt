package com.clica.webplay.data.local

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface ServerDao {
    @Query("SELECT * FROM servers ORDER BY id ASC")
    fun observeAllServers(): Flow<List<ServerEntity>>

    @Query("SELECT * FROM servers WHERE isActive = 1")
    suspend fun getActiveServersSync(): List<ServerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertServer(server: ServerEntity): Long

    @Query("UPDATE servers SET isActive = :isActive WHERE id = :serverId")
    suspend fun setServerActive(serverId: Long, isActive: Boolean)

    @Query("UPDATE servers SET connectionStatus = :status WHERE id = :serverId")
    suspend fun updateStatus(serverId: Long, status: ConnectionStatus)

    @Query("""
        UPDATE servers
        SET connectionStatus = :status,
            lastSyncTimestamp = :timestamp,
            moviesCount = :movies,
            seriesCount = :series,
            channelsCount = :channels
        WHERE id = :serverId
    """)
    suspend fun updateSyncSuccess(
        serverId: Long,
        status: ConnectionStatus,
        timestamp: Long,
        movies: Int,
        series: Int,
        channels: Int
    )

    @Query("SELECT COUNT(*) FROM servers")
    suspend fun getServerCount(): Int
}

@Dao
interface MediaDao {
    @Query("""
        SELECT m.* FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND (:selectedServerId IS NULL OR m.serverId = :selectedServerId)
          AND (:type IS NULL OR m.type = :type)
        GROUP BY COALESCE(m.tmdbId, m.normalizedTitle || '_' || m.type)
        ORDER BY m.title ASC
    """)
    fun getUnifiedCatalog(
        selectedServerId: Long?,
        type: MediaType?
    ): Flow<List<MediaItemEntity>>

    @Query("""
        SELECT m.compositeId, m.serverId, s.customName AS serverName,
               s.connectionStatus, m.isAvailable, m.streamUrl
        FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND ((:tmdbId IS NOT NULL AND m.tmdbId = :tmdbId)
               OR (m.normalizedTitle = :normalizedTitle AND m.type = :type))
        ORDER BY CASE WHEN m.serverId = :preferredServerId THEN 0 ELSE 1 END
    """)
    fun getCompatibleSources(
        tmdbId: String?,
        normalizedTitle: String,
        type: MediaType,
        preferredServerId: Long?
    ): Flow<List<ContentSourceUiModel>>

    // Busca Global em 100% do banco sincronizado (sem LIMIT artificial, suporta multi-palavras com % e sem acentos)
    @Query("""
        SELECT m.* FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND (:serverId IS NULL OR m.serverId = :serverId)
          AND (:type IS NULL OR m.type = :type)
          AND (m.normalizedTitle LIKE :likePattern OR LOWER(m.category) LIKE :likePattern)
        GROUP BY COALESCE(m.tmdbId, m.normalizedTitle || '_' || m.type)
        ORDER BY
          CASE WHEN m.normalizedTitle LIKE :startsWithPattern THEN 0 ELSE 1 END,
          m.title ASC
    """)
    fun globalSmartSearch(
        likePattern: String,
        startsWithPattern: String,
        type: MediaType?,
        serverId: Long?
    ): Flow<List<MediaItemEntity>>

    @Query("DELETE FROM media_items WHERE serverId = :serverId")
    suspend fun deleteByServer(serverId: Long)

    @Query("DELETE FROM media_items WHERE serverId = :serverId AND type = :type")
    suspend fun deleteByServerAndType(serverId: Long, type: MediaType)

    @Query("SELECT COUNT(*) FROM media_items WHERE serverId = :serverId")
    suspend fun countByServer(serverId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<MediaItemEntity>)

    @Transaction
    suspend fun replaceServerMedia(serverId: Long, items: List<MediaItemEntity>) {
        deleteByServer(serverId)
        insertAll(items)
    }
}

@Dao
interface WatchHistoryDao {
    @Query("SELECT * FROM watch_history WHERE contentGroupKey = :key LIMIT 1")
    fun observeHistory(key: String): Flow<WatchHistoryEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHistory(history: WatchHistoryEntity)
}
