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
    // Contagem total leve (sem carregar objetos em memória)
    @Query("""
        SELECT COUNT(*) FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND (:selectedServerId IS NULL OR m.serverId = :selectedServerId)
          AND (:type IS NULL OR m.type = :type)
    """)
    fun observeTotalCount(selectedServerId: Long?, type: MediaType?): Flow<Int>

    // Lista de categorias com contagem real direto do SQLite (zero consumo excessivo de RAM)
    @Query("""
        SELECT m.category AS category, COUNT(DISTINCT COALESCE(m.tmdbId, m.normalizedTitle || '_' || m.type)) AS itemCount
        FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND (:selectedServerId IS NULL OR m.serverId = :selectedServerId)
          AND (:type IS NULL OR m.type = :type)
        GROUP BY m.category
        ORDER BY m.category ASC
    """)
    fun observeCategoryCounts(selectedServerId: Long?, type: MediaType?): Flow<List<CategoryCountItem>>

    // Destaques leves para a Home (apenas os primeiros N itens, sem carregar o catálogo todo)
    @Query("""
        SELECT m.* FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND (:selectedServerId IS NULL OR m.serverId = :selectedServerId)
          AND (:type IS NULL OR m.type = :type)
        GROUP BY COALESCE(m.tmdbId, m.normalizedTitle || '_' || m.type)
        ORDER BY m.rowid DESC
        LIMIT :limit
    """)
    fun observeRecentItems(selectedServerId: Long?, type: MediaType?, limit: Int): Flow<List<MediaItemEntity>>

    // Preview sob demanda de cada categoria (carrega apenas 15 itens por carrossel)
    @Query("""
        SELECT m.* FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND m.category = :category
          AND (:selectedServerId IS NULL OR m.serverId = :selectedServerId)
          AND (:type IS NULL OR m.type = :type)
        GROUP BY COALESCE(m.tmdbId, m.normalizedTitle || '_' || m.type)
        ORDER BY m.title ASC
        LIMIT :limit
    """)
    suspend fun getCategoryPreview(
        category: String,
        selectedServerId: Long?,
        type: MediaType?,
        limit: Int = 15
    ): List<MediaItemEntity>

    // Paginação real no SQLite para a tela VER TODOS (40 itens por página, A-Z)
    @Query("""
        SELECT m.* FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND m.category = :category
          AND (:selectedServerId IS NULL OR m.serverId = :selectedServerId)
          AND (:type IS NULL OR m.type = :type)
          AND (:searchPattern = '' OR m.normalizedTitle LIKE :searchPattern)
        GROUP BY COALESCE(m.tmdbId, m.normalizedTitle || '_' || m.type)
        ORDER BY m.title ASC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun getCategoryPageAsc(
        category: String,
        selectedServerId: Long?,
        type: MediaType?,
        searchPattern: String,
        limit: Int,
        offset: Int
    ): List<MediaItemEntity>

    // Paginação real no SQLite para a tela VER TODOS (40 itens por página, Z-A)
    @Query("""
        SELECT m.* FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND m.category = :category
          AND (:selectedServerId IS NULL OR m.serverId = :selectedServerId)
          AND (:type IS NULL OR m.type = :type)
          AND (:searchPattern = '' OR m.normalizedTitle LIKE :searchPattern)
        GROUP BY COALESCE(m.tmdbId, m.normalizedTitle || '_' || m.type)
        ORDER BY m.title DESC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun getCategoryPageDesc(
        category: String,
        selectedServerId: Long?,
        type: MediaType?,
        searchPattern: String,
        limit: Int,
        offset: Int
    ): List<MediaItemEntity>

    // Paginação real no SQLite para a tela VER TODOS (Mais recentes / ordem de inclusão)
    @Query("""
        SELECT m.* FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND m.category = :category
          AND (:selectedServerId IS NULL OR m.serverId = :selectedServerId)
          AND (:type IS NULL OR m.type = :type)
          AND (:searchPattern = '' OR m.normalizedTitle LIKE :searchPattern)
        GROUP BY COALESCE(m.tmdbId, m.normalizedTitle || '_' || m.type)
        ORDER BY m.rowid DESC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun getCategoryPageRecent(
        category: String,
        selectedServerId: Long?,
        type: MediaType?,
        searchPattern: String,
        limit: Int,
        offset: Int
    ): List<MediaItemEntity>

    // Contagem exata da categoria com filtro de busca e servidor
    @Query("""
        SELECT COUNT(DISTINCT COALESCE(m.tmdbId, m.normalizedTitle || '_' || m.type))
        FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND m.category = :category
          AND (:selectedServerId IS NULL OR m.serverId = :selectedServerId)
          AND (:type IS NULL OR m.type = :type)
          AND (:searchPattern = '' OR m.normalizedTitle LIKE :searchPattern)
    """)
    suspend fun countCategoryItems(
        category: String,
        selectedServerId: Long?,
        type: MediaType?,
        searchPattern: String
    ): Int

    // Busca itens específicos por lista de IDs (usado por Minha Lista e Histórico sem carregar todo o banco)
    @Query("SELECT * FROM media_items WHERE compositeId IN (:ids)")
    suspend fun getItemsByIds(ids: List<String>): List<MediaItemEntity>

    // Canais paginados para TV ao Vivo
    @Query("""
        SELECT m.* FROM media_items m
        INNER JOIN servers s ON m.serverId = s.id
        WHERE s.isActive = 1
          AND m.type = 'LIVE_CHANNEL'
          AND (:selectedServerId IS NULL OR m.serverId = :selectedServerId)
          AND (:category IS NULL OR m.category = :category)
        GROUP BY COALESCE(m.tmdbId, m.normalizedTitle || '_' || m.type)
        ORDER BY m.title ASC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun getLiveChannelsPage(
        selectedServerId: Long?,
        category: String?,
        limit: Int,
        offset: Int
    ): List<MediaItemEntity>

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

    // Busca Global em 100% do banco sincronizado (com limite de exibição de 150 resultados mais relevantes para proteger a RAM)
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
        LIMIT 150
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
