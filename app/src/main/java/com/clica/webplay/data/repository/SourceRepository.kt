package com.clica.webplay.data.repository

import com.clica.webplay.data.local.*
import com.clica.webplay.data.remote.IptvApiService
import com.clica.webplay.data.remote.RemoteClientServer
import kotlinx.coroutines.flow.first
import com.clica.webplay.data.util.ContentClassifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope

data class SyncProgressState(
    val isSyncing: Boolean = false,
    val stage: String = "Aguardando",
    val channelsReceived: Int = 0,
    val moviesReceived: Int = 0,
    val seriesReceived: Int = 0,
    val storedCount: Int = 0,
    val errorMessage: String? = null
)

class SourceRepository(
    val serverDao: ServerDao,
    val mediaDao: MediaDao,
    val watchHistoryDao: WatchHistoryDao,
    val favoriteDao: FavoriteDao,
    private val apiService: IptvApiService = IptvApiService()
) {
    private val _syncProgressMap = MutableStateFlow<Map<Long, SyncProgressState>>(emptyMap())
    val syncProgressMap: StateFlow<Map<Long, SyncProgressState>> = _syncProgressMap.asStateFlow()

    private fun updateProgress(serverId: Long, state: SyncProgressState) {
        _syncProgressMap.value = _syncProgressMap.value + (serverId to state)
    }

    suspend fun syncAllActiveServers() = supervisorScope {
        val activeServers = serverDao.getActiveServersSync()
        activeServers.forEach { server ->
            launch { syncSingleServer(server) }
        }
    }

    suspend fun syncSingleServer(server: ServerEntity) {
        serverDao.updateStatus(server.id, ConnectionStatus.SYNCING)
        updateProgress(
            server.id,
            SyncProgressState(isSyncing = true, stage = "Conectando...")
        )
        try {
            val summary = apiService.syncCatalogInBatches(
                server = server,
                onClearType = { type ->
                    mediaDao.deleteByServerAndType(server.id, type)
                },
                onBatch = { batch ->
                    mediaDao.insertAll(batch)
                },
                onProgress = { stage, ch, mv, sr ->
                    updateProgress(
                        server.id,
                        SyncProgressState(
                            isSyncing = true,
                            stage = stage,
                            channelsReceived = ch,
                            moviesReceived = mv,
                            seriesReceived = sr,
                            storedCount = ch + mv + sr,
                            errorMessage = null
                        )
                    )
                }
            )

            val stored = mediaDao.countByServer(server.id)
            serverDao.updateSyncSuccess(
                serverId = server.id,
                status = ConnectionStatus.ONLINE,
                timestamp = System.currentTimeMillis(),
                movies = summary.moviesCount,
                series = summary.seriesCount,
                channels = summary.channelsCount
            )
            updateProgress(
                server.id,
                SyncProgressState(
                    isSyncing = false,
                    stage = "Sincronizado",
                    channelsReceived = summary.channelsCount,
                    moviesReceived = summary.moviesCount,
                    seriesReceived = summary.seriesCount,
                    storedCount = stored,
                    errorMessage = null
                )
            )
        } catch (e: Throwable) {
            serverDao.updateStatus(server.id, ConnectionStatus.ERROR)
            val stored = try { mediaDao.countByServer(server.id) } catch (_: Throwable) { 0 }
            updateProgress(
                server.id,
                SyncProgressState(
                    isSyncing = false,
                    stage = "Erro na sincronização",
                    storedCount = stored,
                    errorMessage = e.message ?: "Falha de conexão"
                )
            )
        }
    }

    suspend fun addServerAndSync(customName: String, hostUrl: String, username: String, password: String) {
        val newId = serverDao.insertServer(
            ServerEntity(
                customName = customName.trim(),
                hostUrl = hostUrl.trim(),
                username = username.trim(),
                password = password.trim()
            )
        )
        syncSingleServer(
            ServerEntity(
                id = newId,
                customName = customName.trim(),
                hostUrl = hostUrl.trim(),
                username = username.trim(),
                password = password.trim()
            )
        )
    }

    suspend fun updateServerAndSync(
        existing: ServerEntity,
        customName: String,
        hostUrl: String,
        username: String,
        password: String
    ) {
        val updated = existing.copy(
            customName = customName.trim(),
            hostUrl = hostUrl.trim(),
            username = username.trim(),
            password = password.trim()
        )
        serverDao.updateServer(updated)
        syncSingleServer(updated)
    }

    suspend fun deleteServer(serverId: Long) {
        serverDao.deleteServerById(serverId)
        IptvApiService.clearError(serverId)
        _syncProgressMap.value = _syncProgressMap.value - serverId
    }

    suspend fun backfillClassificationIfNeeded() = withContext(Dispatchers.IO) {
        try {
            while (true) {
                val batch = mediaDao.getUnclassifiedLiveChannels(500)
                if (batch.isEmpty()) break
                val updated = batch.map { item ->
                    val analysis = ContentClassifier.analyzeLiveChannel(item.title)
                    val adult = item.isAdult || ContentClassifier.isAdultContent(item.title, item.category)
                    item.copy(
                        isAdult = adult,
                        logicalChannelKey = analysis.logicalKey,
                        logicalChannelName = analysis.displayName,
                        qualityLabel = analysis.qualityLabel,
                        qualityRank = analysis.qualityRank
                    )
                }
                mediaDao.insertAll(updated)
            }

            var offset = 0
            val pageSize = 500
            while (true) {
                val page = mediaDao.getMediaPageForAdultScan(pageSize, offset)
                if (page.isEmpty()) break
                val flagged = page.filter { ContentClassifier.isAdultContent(it.title, it.category) }
                    .map { it.copy(isAdult = true) }
                if (flagged.isNotEmpty()) {
                    mediaDao.insertAll(flagged)
                }
                if (page.size < pageSize) break
                offset += pageSize
            }
        } catch (_: Throwable) {
        }
    }


    /**
     * Sincroniza os servidores associados à conta WEBPLAY vindos do painel central com o Room local.
     * - Atualiza credenciais/URL preservando o mesmo localServerId (mantendo histórico, favoritos e catálogo).
     * - Quando um servidor é desassociado no painel, apenas desativa (isActive = false) sem apagar dados locais.
     * - Desativa servidores de demonstração antigos ao autenticar uma conta real.
     */
    suspend fun syncManagedServersFromCentral(
        remoteServers: List<RemoteClientServer>,
        sessionManager: WebplaySessionManager,
        triggerCatalogSync: Boolean = true
    ): Int {
        val existingServers = serverDao.observeAllServers().first()
        val existingById = existingServers.associateBy { it.id }

        // Desativa servidores demo antigos se existirem
        existingServers.filter {
            it.hostUrl.contains("demo1.webplay.local", ignoreCase = true) ||
                it.hostUrl.contains("demo2.webplay.local", ignoreCase = true)
        }.forEach { demo ->
            if (demo.isActive) {
                serverDao.setServerActive(demo.id, false)
            }
        }

        val previousMap = sessionManager.getAssociationMap()
        val newMap = mutableMapOf<Long, Long>()
        val activeLocalIds = mutableSetOf<Long>()

        for (remote in remoteServers) {
            val mappedLocalId = previousMap[remote.associationId]
            val existing = mappedLocalId?.let { existingById[it] }
                ?: existingServers.firstOrNull {
                    it.hostUrl.trimEnd('/').equals(remote.baseUrl.trimEnd('/'), ignoreCase = true) &&
                        it.username.trim().equals(remote.username.trim(), ignoreCase = true)
                }

            val localId = if (existing != null) {
                val updated = existing.copy(
                    customName = remote.name,
                    hostUrl = remote.baseUrl,
                    username = remote.username,
                    password = remote.password,
                    isActive = true
                )
                serverDao.updateServer(updated)
                existing.id
            } else {
                serverDao.insertServer(
                    ServerEntity(
                        customName = remote.name,
                        hostUrl = remote.baseUrl,
                        username = remote.username,
                        password = remote.password,
                        isActive = true,
                        connectionStatus = ConnectionStatus.SYNCING
                    )
                )
            }

            if (remote.associationId > 0L) {
                newMap[remote.associationId] = localId
            }
            activeLocalIds.add(localId)
        }

        // Servidores anteriormente gerenciados que foram desassociados no painel:
        // apenas desativa sem apagar conteúdos locais, histórico ou favoritos.
        previousMap.values.forEach { oldLocalId ->
            if (oldLocalId !in activeLocalIds && existingById.containsKey(oldLocalId)) {
                serverDao.setServerActive(oldLocalId, false)
            }
        }

        sessionManager.saveAssociationMap(newMap)

        if (triggerCatalogSync && activeLocalIds.isNotEmpty()) {
            syncAllActiveServers()
        }
        return activeLocalIds.size
    }

    suspend fun seedDemoDataIfEmpty() {
        if (serverDao.getServerCount() > 0) return

        val s1 = serverDao.insertServer(
            ServerEntity(
                customName = "Servidor Principal",
                hostUrl = "http://demo1.webplay.local",
                username = "demo1",
                password = "***",
                isActive = true,
                connectionStatus = ConnectionStatus.ONLINE,
                lastSyncTimestamp = System.currentTimeMillis(),
                moviesCount = 2,
                seriesCount = 1,
                channelsCount = 1
            )
        )
        val s2 = serverDao.insertServer(
            ServerEntity(
                customName = "Servidor 02",
                hostUrl = "http://demo2.webplay.local",
                username = "demo2",
                password = "***",
                isActive = true,
                connectionStatus = ConnectionStatus.ONLINE,
                lastSyncTimestamp = System.currentTimeMillis() - 3600_000L,
                moviesCount = 1,
                seriesCount = 1,
                channelsCount = 0
            )
        )

        val demoItems = listOf(
            MediaItemEntity(
                compositeId = "${s1}_m1",
                serverId = s1,
                remoteStreamId = "101",
                title = "Interestelar (4K)",
                normalizedTitle = "interestelar (4k)",
                tmdbId = "157336",
                type = MediaType.MOVIE,
                category = "Ficção Científica",
                posterUrl = null,
                streamUrl = "https://storage.googleapis.com/exoplayer-test-media-0/BigBuckBunny_320x180.mp4"
            ),
            MediaItemEntity(
                compositeId = "${s2}_m1",
                serverId = s2,
                remoteStreamId = "505",
                title = "Interestelar (Dublado)",
                normalizedTitle = "interestelar (dublado)",
                tmdbId = "157336",
                type = MediaType.MOVIE,
                category = "Ficção Científica",
                posterUrl = null,
                streamUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ElephantsDream.mp4"
            ),
            MediaItemEntity(
                compositeId = "${s1}_m2",
                serverId = s1,
                remoteStreamId = "102",
                title = "O Cavaleiro das Trevas",
                normalizedTitle = "o cavaleiro das trevas",
                tmdbId = "155",
                type = MediaType.MOVIE,
                category = "Ação",
                posterUrl = null,
                streamUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4"
            ),
            MediaItemEntity(
                compositeId = "${s1}_s1",
                serverId = s1,
                remoteStreamId = "201",
                title = "Breaking Bad",
                normalizedTitle = "breaking bad",
                tmdbId = "1396",
                type = MediaType.SERIES,
                category = "Drama",
                posterUrl = null,
                streamUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerEscapes.mp4"
            ),
            MediaItemEntity(
                compositeId = "${s2}_s1",
                serverId = s2,
                remoteStreamId = "601",
                title = "Breaking Bad",
                normalizedTitle = "breaking bad",
                tmdbId = "1396",
                type = MediaType.SERIES,
                category = "Drama",
                posterUrl = null,
                streamUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerFun.mp4"
            ),
            MediaItemEntity(
                compositeId = "${s1}_c1",
                serverId = s1,
                remoteStreamId = "301",
                title = "Esportes HD Ao Vivo",
                normalizedTitle = "esportes hd ao vivo",
                tmdbId = null,
                type = MediaType.LIVE_CHANNEL,
                category = "Esportes",
                posterUrl = null,
                streamUrl = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8",
                logicalChannelKey = "esportes_ao_vivo",
                logicalChannelName = "Esportes Ao Vivo",
                qualityLabel = "HD",
                qualityRank = 200
            )
        )
        mediaDao.insertAll(demoItems)
    }
}
