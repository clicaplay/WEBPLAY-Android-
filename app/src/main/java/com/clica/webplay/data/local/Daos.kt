package com.clica.webplay.data.local

import androidx.paging.PagingSource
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

    @Update
    suspend fun updateServer(server: ServerEntity)

    @Query("DELETE FROM servers WHERE id = :serverId")
    suspend fun deleteServerById(serverId: Long)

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
interface FavoriteDao {
    @Query("""
        SELECT * FROM favorites
        WHERE (:hideAdult = 0 OR isAdult = 0)
          AND (:type IS NULL OR type = :type)
          AND (:searchPattern = '' OR normalizedTitle LIKE :searchPattern OR LOWER(category) LIKE :searchPattern)
        ORDER BY addedAt DESC
    """)
    fun observeFavorites(
        hideAdult: Boolean,
        type: MediaType?,
        searchPattern: String
    ): Flow<List<FavoriteEntity>>

    @Query("SELECT contentGroupKey FROM favorites")
    fun observeAllFavoriteKeys(): Flow<List<String>>

    @Query("SELECT * FROM favorites WHERE contentGroupKey = :key LIMIT 1")
    suspend fun getFavoriteByKey(key: String): FavoriteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFavorite(favorite: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE contentGroupKey = :key")
    suspend fun deleteByKey(key: String)
}

@Dao
interface MediaDao {
    @Query("""
        SELECT COUNT(*) FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND (:hideAdult = 0 OR m.isAdult = 0)
          AND (:selectedServerId IS NULL OR m.serverId = :selectedServerId)
          AND (:type IS NULL OR m.type = :type)
    """)
    fun observeTotalCount(selectedServerId: Long?, type: MediaType?, hideAdult: Boolean): Flow<Int>

    @Query("""
        SELECT m.category AS category,
               COUNT(DISTINCT CASE
                   WHEN m.type = 'LIVE_CHANNEL' AND m.logicalChannelKey != '' THEN 'live_' || m.logicalChannelKey
                   ELSE COALESCE(m.tmdbId, m.normalizedTitle || '_' || m.type)
               END) AS itemCount
        FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND (:hideAdult = 0 OR m.isAdult = 0)
          AND (:selectedServerId IS NULL OR m.serverId = :selectedServerId)
          AND (:type IS NULL OR m.type = :type)
        GROUP BY m.category
        ORDER BY m.category ASC
    """)
    fun observeCategoryCounts(selectedServerId: Long?, type: MediaType?, hideAdult: Boolean): Flow<List<CategoryCountItem>>

    @Query("""
        SELECT m.* FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND (:hideAdult = 0 OR m.isAdult = 0)
          AND (:selectedServerId IS NULL OR m.serverId = :selectedServerId)
          AND (:type IS NULL OR m.type = :type)
        GROUP BY CASE
            WHEN m.type = 'LIVE_CHANNEL' AND m.logicalChannelKey != '' THEN 'live_' || m.logicalChannelKey
            ELSE COALESCE(m.tmdbId, m.normalizedTitle || '_' || m.type)
        END
        ORDER BY m.rowid DESC
        LIMIT :limit
    """)
    fun observeRecentItems(selectedServerId: Long?, type: MediaType?, limit: Int, hideAdult: Boolean): Flow<List<MediaItemEntity>>

    @Query("""
        SELECT m.* FROM media_items m
        INNER JOIN (
            SELECT m2.compositeId AS bestId,
                   MAX((CASE WHEN m2.posterUrl IS NOT NULL AND m2.posterUrl != '' THEN 1000.0 ELSE 0.0 END)
                       + m2.rating) AS bestScore
            FROM media_items m2
            INNER JOIN servers s2 ON m2.serverId = s2.id
            WHERE s2.isActive = 1
              AND (:hideAdult = 0 OR m2.isAdult = 0)
              AND (:selectedServerId IS NULL OR m2.serverId = :selectedServerId)
              AND m2.type = :type
            GROUP BY CASE
                WHEN m2.type = 'LIVE_CHANNEL' AND m2.logicalChannelKey != '' THEN 'live_' || m2.logicalChannelKey
                ELSE COALESCE(m2.tmdbId, m2.normalizedTitle || '_' || m2.type)
            END
        ) best ON m.compositeId = best.bestId
        ORDER BY
            CASE WHEN m.posterUrl IS NOT NULL AND m.posterUrl != '' THEN 0 ELSE 1 END,
            CASE WHEN m.rating > 0 THEN 0 ELSE 1 END,
            m.rating DESC,
            CASE WHEN m.tmdbId IS NOT NULL AND m.tmdbId != '' THEN 0 ELSE 1 END,
            m.rowid ASC
        LIMIT :limit
    """)
    fun observeFeaturedItems(selectedServerId: Long?, type: MediaType, limit: Int, hideAdult: Boolean): Flow<List<MediaItemEntity>>

    @Query("""
        SELECT m.* FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND (:hideAdult = 0 OR m.isAdult = 0)
          AND m.category = :category
          AND (:selectedServerId IS NULL OR m.serverId = :selectedServerId)
          AND (:type IS NULL OR m.type = :type)
        GROUP BY CASE
            WHEN m.type = 'LIVE_CHANNEL' AND m.logicalChannelKey != '' THEN 'live_' || m.logicalChannelKey
            ELSE COALESCE(m.tmdbId, m.normalizedTitle || '_' || m.type)
        END
        ORDER BY m.title ASC
        LIMIT :limit
    """)
    suspend fun getCategoryPreview(
        category: String,
        selectedServerId: Long?,
        type: MediaType?,
        hideAdult: Boolean,
        limit: Int = 15
    ): List<MediaItemEntity>

    @Query("""
        SELECT m.* FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND (:hideAdult = 0 OR m.isAdult = 0)
          AND m.category = :category
          AND (:selectedServerId IS NULL OR m.serverId = :selectedServerId)
          AND (:type IS NULL OR m.type = :type)
          AND (:searchPattern = '' OR m.normalizedTitle LIKE :searchPattern)
        GROUP BY CASE
            WHEN m.type = 'LIVE_CHANNEL' AND m.logicalChannelKey != '' THEN 'live_' || m.logicalChannelKey
            ELSE COALESCE(m.tmdbId, m.normalizedTitle || '_' || m.type)
        END
        ORDER BY m.title ASC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun getCategoryPageAsc(
        category: String,
        selectedServerId: Long?,
        type: MediaType?,
        searchPattern: String,
        hideAdult: Boolean,
        limit: Int,
        offset: Int
    ): List<MediaItemEntity>

    @Query("""
        SELECT m.* FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND (:hideAdult = 0 OR m.isAdult = 0)
          AND m.category = :category
          AND (:selectedServerId IS NULL OR m.serverId = :selectedServerId)
          AND (:type IS NULL OR m.type = :type)
          AND (:searchPattern = '' OR m.normalizedTitle LIKE :searchPattern)
        GROUP BY CASE
            WHEN m.type = 'LIVE_CHANNEL' AND m.logicalChannelKey != '' THEN 'live_' || m.logicalChannelKey
            ELSE COALESCE(m.tmdbId, m.normalizedTitle || '_' || m.type)
        END
        ORDER BY m.title DESC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun getCategoryPageDesc(
        category: String,
        selectedServerId: Long?,
        type: MediaType?,
        searchPattern: String,
        hideAdult: Boolean,
        limit: Int,
        offset: Int
    ): List<MediaItemEntity>

    @Query("""
        SELECT m.* FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND (:hideAdult = 0 OR m.isAdult = 0)
          AND m.category = :category
          AND (:selectedServerId IS NULL OR m.serverId = :selectedServerId)
          AND (:type IS NULL OR m.type = :type)
          AND (:searchPattern = '' OR m.normalizedTitle LIKE :searchPattern)
        GROUP BY CASE
            WHEN m.type = 'LIVE_CHANNEL' AND m.logicalChannelKey != '' THEN 'live_' || m.logicalChannelKey
            ELSE COALESCE(m.tmdbId, m.normalizedTitle || '_' || m.type)
        END
        ORDER BY m.rowid DESC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun getCategoryPageRecent(
        category: String,
        selectedServerId: Long?,
        type: MediaType?,
        searchPattern: String,
        hideAdult: Boolean,
        limit: Int,
        offset: Int
    ): List<MediaItemEntity>

    @Query("""
        SELECT m.* FROM media_items m
        INNER JOIN (
            SELECT m2.compositeId AS bestId,
                   MAX(m2.rating) AS bestRating
            FROM media_items m2
            INNER JOIN servers s2 ON m2.serverId = s2.id
            WHERE s2.isActive = 1
              AND (:hideAdult = 0 OR m2.isAdult = 0)
              AND m2.category = :category
              AND (:selectedServerId IS NULL OR m2.serverId = :selectedServerId)
              AND (:type IS NULL OR m2.type = :type)
              AND (:searchPattern = '' OR m2.normalizedTitle LIKE :searchPattern)
            GROUP BY CASE
                WHEN m2.type = 'LIVE_CHANNEL' AND m2.logicalChannelKey != '' THEN 'live_' || m2.logicalChannelKey
                ELSE COALESCE(m2.tmdbId, m2.normalizedTitle || '_' || m2.type)
            END
        ) best ON m.compositeId = best.bestId
        ORDER BY
            CASE WHEN m.rating > 0 THEN 0 ELSE 1 END,
            m.rating DESC,
            m.title ASC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun getCategoryPageTopRated(
        category: String,
        selectedServerId: Long?,
        type: MediaType?,
        searchPattern: String,
        hideAdult: Boolean,
        limit: Int,
        offset: Int
    ): List<MediaItemEntity>

    @Query("""
        SELECT COUNT(DISTINCT CASE
            WHEN m.type = 'LIVE_CHANNEL' AND m.logicalChannelKey != '' THEN 'live_' || m.logicalChannelKey
            ELSE COALESCE(m.tmdbId, m.normalizedTitle || '_' || m.type)
        END)
        FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND (:hideAdult = 0 OR m.isAdult = 0)
          AND m.category = :category
          AND (:selectedServerId IS NULL OR m.serverId = :selectedServerId)
          AND (:type IS NULL OR m.type = :type)
          AND (:searchPattern = '' OR m.normalizedTitle LIKE :searchPattern)
    """)
    suspend fun countCategoryItems(
        category: String,
        selectedServerId: Long?,
        type: MediaType?,
        searchPattern: String,
        hideAdult: Boolean
    ): Int

    @Query("""
        SELECT m.* FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND (:hideAdult = 0 OR m.isAdult = 0)
          AND m.category = :category
          AND (:selectedServerId IS NULL OR m.serverId = :selectedServerId)
          AND (:type IS NULL OR m.type = :type)
          AND (:searchPattern = '' OR m.normalizedTitle LIKE :searchPattern)
        GROUP BY CASE
            WHEN m.type = 'LIVE_CHANNEL' AND m.logicalChannelKey != '' THEN 'live_' || m.logicalChannelKey
            ELSE COALESCE(m.tmdbId, m.normalizedTitle || '_' || m.type)
        END
        ORDER BY m.title ASC
    """)
    fun pagingCategoryAsc(
        category: String,
        selectedServerId: Long?,
        type: MediaType?,
        searchPattern: String,
        hideAdult: Boolean
    ): PagingSource<Int, MediaItemEntity>

    @Query("""
        SELECT m.* FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND (:hideAdult = 0 OR m.isAdult = 0)
          AND m.category = :category
          AND (:selectedServerId IS NULL OR m.serverId = :selectedServerId)
          AND (:type IS NULL OR m.type = :type)
          AND (:searchPattern = '' OR m.normalizedTitle LIKE :searchPattern)
        GROUP BY CASE
            WHEN m.type = 'LIVE_CHANNEL' AND m.logicalChannelKey != '' THEN 'live_' || m.logicalChannelKey
            ELSE COALESCE(m.tmdbId, m.normalizedTitle || '_' || m.type)
        END
        ORDER BY m.title DESC
    """)
    fun pagingCategoryDesc(
        category: String,
        selectedServerId: Long?,
        type: MediaType?,
        searchPattern: String,
        hideAdult: Boolean
    ): PagingSource<Int, MediaItemEntity>

    @Query("""
        SELECT m.* FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND (:hideAdult = 0 OR m.isAdult = 0)
          AND m.category = :category
          AND (:selectedServerId IS NULL OR m.serverId = :selectedServerId)
          AND (:type IS NULL OR m.type = :type)
          AND (:searchPattern = '' OR m.normalizedTitle LIKE :searchPattern)
        GROUP BY CASE
            WHEN m.type = 'LIVE_CHANNEL' AND m.logicalChannelKey != '' THEN 'live_' || m.logicalChannelKey
            ELSE COALESCE(m.tmdbId, m.normalizedTitle || '_' || m.type)
        END
        ORDER BY m.rowid DESC
    """)
    fun pagingCategoryRecent(
        category: String,
        selectedServerId: Long?,
        type: MediaType?,
        searchPattern: String,
        hideAdult: Boolean
    ): PagingSource<Int, MediaItemEntity>

    @Query("""
        SELECT m.* FROM media_items m
        INNER JOIN (
            SELECT m2.compositeId AS bestId,
                   MAX(m2.rating) AS bestRating
            FROM media_items m2
            INNER JOIN servers s2 ON m2.serverId = s2.id
            WHERE s2.isActive = 1
              AND (:hideAdult = 0 OR m2.isAdult = 0)
              AND m2.category = :category
              AND (:selectedServerId IS NULL OR m2.serverId = :selectedServerId)
              AND (:type IS NULL OR m2.type = :type)
              AND (:searchPattern = '' OR m2.normalizedTitle LIKE :searchPattern)
            GROUP BY CASE
                WHEN m2.type = 'LIVE_CHANNEL' AND m2.logicalChannelKey != '' THEN 'live_' || m2.logicalChannelKey
                ELSE COALESCE(m2.tmdbId, m2.normalizedTitle || '_' || m2.type)
            END
        ) best ON m.compositeId = best.bestId
        ORDER BY
            CASE WHEN m.rating > 0 THEN 0 ELSE 1 END,
            m.rating DESC,
            m.title ASC
    """)
    fun pagingCategoryTopRated(
        category: String,
        selectedServerId: Long?,
        type: MediaType?,
        searchPattern: String,
        hideAdult: Boolean
    ): PagingSource<Int, MediaItemEntity>

    @Query("""
        SELECT DISTINCT CASE WHEN m.logicalChannelName != '' THEN m.logicalChannelName ELSE m.title END
        FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND m.type = 'LIVE_CHANNEL'
          AND (:serverId IS NULL OR m.serverId = :serverId)
    """)
    suspend fun getActiveLiveChannelNames(serverId: Long?): List<String>

    @Query("SELECT * FROM media_items WHERE compositeId IN (:ids)")
    suspend fun getItemsByIds(ids: List<String>): List<MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE compositeId = :compositeId LIMIT 1")
    suspend fun getItemByCompositeId(compositeId: String): MediaItemEntity?

    @Query("""
        SELECT m.* FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND m.type = 'LIVE_CHANNEL'
          AND m.logicalChannelKey = :logicalKey
        ORDER BY m.isAvailable DESC,
                 CASE WHEN s.connectionStatus = 'ONLINE' THEN 0 ELSE 1 END,
                 m.qualityRank DESC
        LIMIT 1
    """)
    suspend fun getBestRepresentativeForChannel(logicalKey: String): MediaItemEntity?

    @Query("""
        SELECT m.* FROM media_items m
        INNER JOIN (
            SELECT m2.compositeId AS bestId,
                   MAX((CASE WHEN m2.isAvailable = 1 THEN 1000 ELSE 0 END)
                       + (CASE WHEN s2.connectionStatus = 'ONLINE' THEN 100 ELSE 0 END)
                       + m2.qualityRank) AS bestScore
            FROM media_items m2
            INNER JOIN servers s2 ON m2.serverId = s2.id
            WHERE s2.isActive = 1
              AND m2.type = 'LIVE_CHANNEL'
              AND (:hideAdult = 0 OR m2.isAdult = 0)
              AND (:selectedServerId IS NULL OR m2.serverId = :selectedServerId)
              AND (:category IS NULL OR m2.category = :category)
            GROUP BY CASE WHEN m2.logicalChannelKey != '' THEN m2.logicalChannelKey ELSE m2.normalizedTitle END
        ) best ON m.compositeId = best.bestId
        ORDER BY CASE WHEN m.logicalChannelName != '' THEN m.logicalChannelName ELSE m.title END ASC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun getLiveChannelsPage(
        selectedServerId: Long?,
        category: String?,
        hideAdult: Boolean,
        limit: Int,
        offset: Int
    ): List<MediaItemEntity>

    @Query("""
        SELECT m.compositeId, m.serverId, s.customName AS serverName,
               s.connectionStatus, m.isAvailable, m.streamUrl,
               m.qualityLabel, m.qualityRank
        FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND m.type = 'LIVE_CHANNEL'
          AND m.logicalChannelKey = :logicalChannelKey
        ORDER BY m.isAvailable DESC,
                 CASE WHEN s.connectionStatus = 'ONLINE' THEN 0 ELSE 1 END,
                 m.qualityRank DESC,
                 s.id ASC
    """)
    fun observeChannelQualitySources(logicalChannelKey: String): Flow<List<ContentSourceUiModel>>

    @Query("""
        SELECT m.compositeId, m.serverId, s.customName AS serverName,
               s.connectionStatus, m.isAvailable, m.streamUrl,
               m.qualityLabel, m.qualityRank
        FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND m.type = 'LIVE_CHANNEL'
          AND m.logicalChannelKey = :logicalChannelKey
        ORDER BY m.isAvailable DESC,
                 CASE WHEN s.connectionStatus = 'ONLINE' THEN 0 ELSE 1 END,
                 m.qualityRank DESC,
                 s.id ASC
    """)
    suspend fun getChannelQualitySourcesSync(logicalChannelKey: String): List<ContentSourceUiModel>

    @Query("""
        SELECT m.compositeId, m.serverId, s.customName AS serverName,
               s.connectionStatus, m.isAvailable, m.streamUrl,
               m.qualityLabel, m.qualityRank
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

    @Query("""
        SELECT m.* FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND (:hideAdult = 0 OR m.isAdult = 0)
          AND (:serverId IS NULL OR m.serverId = :serverId)
          AND (:type IS NULL OR m.type = :type)
          AND (:categoryPattern = '' OR LOWER(m.category) LIKE :categoryPattern OR m.normalizedTitle LIKE :categoryPattern)
          AND (:likePattern = ''
               OR m.normalizedTitle LIKE :likePattern
               OR LOWER(m.logicalChannelName) LIKE :likePattern
               OR LOWER(m.category) LIKE :likePattern)
        GROUP BY CASE
            WHEN m.type = 'LIVE_CHANNEL' AND m.logicalChannelKey != '' THEN 'live_' || m.logicalChannelKey
            ELSE COALESCE(m.tmdbId, m.normalizedTitle || '_' || m.type)
        END
        ORDER BY
          CASE WHEN :startsWithPattern != '' AND m.normalizedTitle LIKE :startsWithPattern THEN 0 ELSE 1 END,
          CASE WHEN m.rating > 0 THEN 0 ELSE 1 END,
          m.rating DESC,
          m.title ASC
        LIMIT 160
    """)
    fun globalSmartSearch(
        likePattern: String,
        startsWithPattern: String,
        categoryPattern: String = "",
        type: MediaType?,
        serverId: Long?,
        hideAdult: Boolean
    ): Flow<List<MediaItemEntity>>

    @Query("""
        SELECT m.* FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND m.type = :type
          AND (:hideAdult = 0 OR m.isAdult = 0)
          AND m.tmdbId IN (:tmdbIds)
        GROUP BY m.tmdbId
    """)
    suspend fun findCatalogMatchesByTmdbIds(
        tmdbIds: List<String>,
        type: MediaType,
        hideAdult: Boolean
    ): List<MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE type = 'LIVE_CHANNEL' AND logicalChannelKey = '' LIMIT :limit")
    suspend fun getUnclassifiedLiveChannels(limit: Int = 500): List<MediaItemEntity>

    @Query("SELECT * FROM media_items WHERE isAdult = 0 LIMIT :limit OFFSET :offset")
    suspend fun getMediaPageForAdultScan(limit: Int, offset: Int): List<MediaItemEntity>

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
    @Query("SELECT * FROM watch_history WHERE contentGroupKey = :key AND profileId = :profileId LIMIT 1")
    fun observeHistory(key: String, profileId: String = "default"): Flow<WatchHistoryEntity?>

    @Query("SELECT * FROM watch_history WHERE contentGroupKey = :key AND profileId = :profileId LIMIT 1")
    suspend fun getHistorySync(key: String, profileId: String = "default"): WatchHistoryEntity?

    @Query("""
        SELECT * FROM watch_history
        WHERE profileId = :profileId
          AND isCompleted = 0
          AND positionMs > 0
        ORDER BY updatedAt DESC
        LIMIT :limit
    """)
    fun observeContinueWatching(profileId: String = "default", limit: Int = 25): Flow<List<WatchHistoryEntity>>

    @Query("""
        SELECT * FROM watch_history
        WHERE profileId = :profileId
        ORDER BY updatedAt DESC
        LIMIT :limit
    """)
    fun observeAllHistory(profileId: String = "default", limit: Int = 60): Flow<List<WatchHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHistory(history: WatchHistoryEntity)

    @Query("""
        UPDATE watch_history
        SET positionMs = 0,
            isCompleted = 0,
            updatedAt = :updatedAt
        WHERE contentGroupKey = :key AND profileId = :profileId
    """)
    suspend fun restartHistoryItem(
        key: String,
        profileId: String = "default",
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM watch_history WHERE contentGroupKey = :key AND profileId = :profileId")
    suspend fun deleteHistoryByKey(key: String, profileId: String = "default")
}
