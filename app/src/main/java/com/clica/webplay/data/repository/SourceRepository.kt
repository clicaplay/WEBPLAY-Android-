package com.clica.webplay.data.repository

import com.clica.webplay.data.local.*
import com.clica.webplay.data.remote.IptvApiService
import com.clica.webplay.data.remote.RemoteClientServer
import com.clica.webplay.data.remote.SyncMediaPhase
import com.clica.webplay.data.util.ContentClassifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class SyncProgressState(
    val isSyncing: Boolean = false,
    val stage: String = "Aguardando",
    val channelsReceived: Int = 0,
    val moviesReceived: Int = 0,
    val seriesReceived: Int = 0,
    val storedCount: Int = 0,
    val errorMessage: String? = null,
    val serverName: String = "",
    val phase: SyncMediaPhase = SyncMediaPhase.IDLE,
    val progressPercent: Float? = null,
    val completedSuccessfully: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

data class GlobalSyncBannerState(
    val isVisible: Boolean = false,
    val isSyncing: Boolean = false,
    val isSuccess: Boolean = false,
    val isError: Boolean = false,
    val headline: String = "",
    val detail: String = "",
    val activePhase: SyncMediaPhase = SyncMediaPhase.IDLE,
    val channelsCount: Int = 0,
    val moviesCount: Int = 0,
    val seriesCount: Int = 0,
    val progressPercent: Float? = null,
    val activeServerNames: List<String> = emptyList(),
    val updatedAt: Long = 0L
)

data class SyncBatchOutcome(
    val totalAttempted: Int,
    val succeededServers: Int,
    val failedServers: Int
)

/**
 * Coordenador global em processo compartilhado entre a UI e o WorkManager (CatalogSyncWorker).
 * - Impede sincronizações simultâneas duplicadas no mesmo servidor.
 * - Mantém status independente por servidor para múltiplos servidores.
 * - Alimenta o indicador discreto do menu principal sem bloquear a navegação.
 */
object WebplaySyncBus {
    private val activeServerLocks = ConcurrentHashMap<Long, Boolean>()

    private val _syncProgressMap = MutableStateFlow<Map<Long, SyncProgressState>>(emptyMap())
    val syncProgressMap: StateFlow<Map<Long, SyncProgressState>> = _syncProgressMap.asStateFlow()

    private val _bannerState = MutableStateFlow(GlobalSyncBannerState())
    val bannerState: StateFlow<GlobalSyncBannerState> = _bannerState.asStateFlow()

    fun tryAcquireServer(serverId: Long): Boolean = activeServerLocks.putIfAbsent(serverId, true) == null

    fun releaseServer(serverId: Long) {
        activeServerLocks.remove(serverId)
    }

    fun isServerSyncing(serverId: Long): Boolean = activeServerLocks.containsKey(serverId)

    fun hasAnyActiveSync(): Boolean = activeServerLocks.isNotEmpty()

    fun updateServerState(serverId: Long, state: SyncProgressState) {
        val updatedMap = _syncProgressMap.value + (serverId to state)
        _syncProgressMap.value = updatedMap
        recomputeBanner(updatedMap)
    }

    fun removeServerState(serverId: Long) {
        activeServerLocks.remove(serverId)
        val updatedMap = _syncProgressMap.value - serverId
        _syncProgressMap.value = updatedMap
        recomputeBanner(updatedMap)
    }

    fun dismissBanner() {
        val current = _bannerState.value
        if (!current.isSyncing) {
            _bannerState.value = GlobalSyncBannerState(isVisible = false)
        }
    }

    private fun recomputeBanner(map: Map<Long, SyncProgressState>) {
        val syncing = map.values.filter { it.isSyncing }
        if (syncing.isNotEmpty()) {
            val totalCh = syncing.sumOf { it.channelsReceived }
            val totalMv = syncing.sumOf { it.moviesReceived }
            val totalSr = syncing.sumOf { it.seriesReceived }
            val validPcts = syncing.mapNotNull { it.progressPercent }
            val avgPct = if (validPcts.size == syncing.size && validPcts.isNotEmpty()) {
                validPcts.average().toFloat().coerceIn(0f, 1f)
            } else {
                null
            }
            val primaryPhase = syncing.firstOrNull {
                it.phase in setOf(SyncMediaPhase.LIVE_CHANNELS, SyncMediaPhase.MOVIES, SyncMediaPhase.SERIES)
            }?.phase ?: syncing.first().phase
            val names = syncing.map { it.serverName }.filter { it.isNotBlank() }
            val detailText = when {
                names.size > 1 -> "Servidores: ${names.joinToString(", ")}"
                names.size == 1 -> "${names.first()} • ${syncing.first().stage}"
                else -> syncing.first().stage
            }
            _bannerState.value = GlobalSyncBannerState(
                isVisible = true,
                isSyncing = true,
                isSuccess = false,
                isError = false,
                headline = "Atualizando sua programação...",
                detail = detailText,
                activePhase = primaryPhase,
                channelsCount = totalCh,
                moviesCount = totalMv,
                seriesCount = totalSr,
                progressPercent = avgPct,
                activeServerNames = names,
                updatedAt = System.currentTimeMillis()
            )
            return
        }

        val latest = map.values.maxByOrNull { it.updatedAt } ?: return
        if (latest.completedSuccessfully) {
            _bannerState.value = GlobalSyncBannerState(
                isVisible = true,
                isSyncing = false,
                isSuccess = true,
                isError = false,
                headline = "Lista atualizada com sucesso",
                detail = "${latest.channelsReceived} canais • ${latest.moviesReceived} filmes • ${latest.seriesReceived} séries",
                activePhase = SyncMediaPhase.COMPLETED,
                channelsCount = latest.channelsReceived,
                moviesCount = latest.moviesReceived,
                seriesCount = latest.seriesReceived,
                progressPercent = 1f,
                activeServerNames = listOfNotNull(latest.serverName.takeIf { it.isNotBlank() }),
                updatedAt = System.currentTimeMillis()
            )
        } else if (!latest.errorMessage.isNullOrBlank()) {
            _bannerState.value = GlobalSyncBannerState(
                isVisible = true,
                isSyncing = false,
                isSuccess = false,
                isError = true,
                headline = "Não foi possível atualizar agora",
                detail = "Mantivemos sua última lista válida. (${latest.errorMessage})",
                activePhase = SyncMediaPhase.ERROR,
                channelsCount = latest.channelsReceived,
                moviesCount = latest.moviesReceived,
                seriesCount = latest.seriesReceived,
                progressPercent = null,
                activeServerNames = listOfNotNull(latest.serverName.takeIf { it.isNotBlank() }),
                updatedAt = System.currentTimeMillis()
            )
        }
    }
}

class SourceRepository(
    val serverDao: ServerDao,
    val mediaDao: MediaDao,
    val watchHistoryDao: WatchHistoryDao,
    val favoriteDao: FavoriteDao,
    private val apiService: IptvApiService = IptvApiService(),
    private val epgRepository: EpgRepository? = null
) {
    val syncProgressMap: StateFlow<Map<Long, SyncProgressState>> = WebplaySyncBus.syncProgressMap
    val globalSyncBanner: StateFlow<GlobalSyncBannerState> = WebplaySyncBus.bannerState

    private fun updateProgress(serverId: Long, state: SyncProgressState) {
        WebplaySyncBus.updateServerState(serverId, state)
    }

    suspend fun syncAllActiveServers(syncManager: CatalogSyncManager? = null): SyncBatchOutcome {
        val activeServers = serverDao.getActiveServersSync()
        if (activeServers.isEmpty()) {
            return SyncBatchOutcome(0, 0, 0)
        }

        val succeeded = AtomicInteger(0)
        val failed = AtomicInteger(0)

        supervisorScope {
            activeServers.forEach { server ->
                launch {
                    val ok = syncSingleServer(server, syncManager = null)
                    if (ok) succeeded.incrementAndGet() else failed.incrementAndGet()
                }
            }
        }

        val okCount = succeeded.get()
        val failCount = failed.get()
        if (okCount > 0) {
            syncManager?.recordSyncCompleted(
                timestampMs = System.currentTimeMillis(),
                message = if (failCount == 0) {
                    "Lista atualizada com sucesso ($okCount servidor(es))"
                } else {
                    "$okCount servidor(es) atualizado(s), $failCount indisponível(is)"
                }
            )
        }
        return SyncBatchOutcome(activeServers.size, okCount, failCount)
    }

    /**
     * Sincroniza um único servidor com controle atômico anti-duplicidade e preservação dos dados anteriores.
     * Retorna true se concluiu com sucesso ou já estava em andamento sem falha.
     */
    suspend fun syncSingleServer(
        server: ServerEntity,
        syncManager: CatalogSyncManager? = null
    ): Boolean {
        // Evita atualizações simultâneas duplicadas no mesmo servidor
        if (!WebplaySyncBus.tryAcquireServer(server.id)) {
            return true
        }

        serverDao.updateStatus(server.id, ConnectionStatus.SYNCING)
        updateProgress(
            server.id,
            SyncProgressState(
                isSyncing = true,
                stage = "Conectando...",
                serverName = server.customName,
                phase = SyncMediaPhase.AUTHENTICATING,
                progressPercent = null,
                completedSuccessfully = false,
                updatedAt = System.currentTimeMillis()
            )
        )

        return try {
            val summary = apiService.syncCatalogInBatches(
                server = server,
                onClearType = { type ->
                    mediaDao.deleteByServerAndType(server.id, type)
                },
                onBatch = { batch ->
                    mediaDao.insertAll(batch)
                },
                onProgress = { _, _, _, _ -> },
                onDetailedProgress = { detail ->
                    updateProgress(
                        server.id,
                        SyncProgressState(
                            isSyncing = true,
                            stage = detail.stage,
                            channelsReceived = detail.channelsCount,
                            moviesReceived = detail.moviesCount,
                            seriesReceived = detail.seriesCount,
                            storedCount = detail.channelsCount + detail.moviesCount + detail.seriesCount,
                            errorMessage = null,
                            serverName = server.customName,
                            phase = detail.phase,
                            progressPercent = detail.progressPercent,
                            completedSuccessfully = false,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                },
                // Atualização incremental segura: não apaga os itens antigos antes de validar e gravar os novos
                clearBeforeWrite = false,
                onEpgChannelLinks = { links ->
                    epgRepository?.saveChannelLinks(links)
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
                    stage = "Lista atualizada com sucesso",
                    channelsReceived = summary.channelsCount,
                    moviesReceived = summary.moviesCount,
                    seriesReceived = summary.seriesCount,
                    storedCount = stored,
                    errorMessage = null,
                    serverName = server.customName,
                    phase = SyncMediaPhase.COMPLETED,
                    progressPercent = 1f,
                    completedSuccessfully = true,
                    updatedAt = System.currentTimeMillis()
                )
            )
            runCatching { epgRepository?.ensureServerAutoEpgSource(server) }
            syncManager?.recordSyncCompleted(
                timestampMs = System.currentTimeMillis(),
                message = "Servidor ${server.customName} atualizado"
            )
            true
        } catch (e: Throwable) {
            serverDao.updateStatus(server.id, ConnectionStatus.ERROR)
            val stored = try { mediaDao.countByServer(server.id) } catch (_: Throwable) { 0 }
            val friendlyMsg = when {
                e.message?.contains("Unable to resolve host", ignoreCase = true) == true ||
                    e.message?.contains("Failed to connect", ignoreCase = true) == true ||
                    e.message?.contains("timeout", ignoreCase = true) == true ->
                    "Sem resposta do servidor. Verifique sua conexão."
                else -> e.message ?: "Servidor temporariamente indisponível"
            }
            updateProgress(
                server.id,
                SyncProgressState(
                    isSyncing = false,
                    stage = "Falha na atualização",
                    storedCount = stored,
                    errorMessage = friendlyMsg,
                    serverName = server.customName,
                    phase = SyncMediaPhase.ERROR,
                    progressPercent = null,
                    completedSuccessfully = false,
                    updatedAt = System.currentTimeMillis()
                )
            )
            false
        } finally {
            WebplaySyncBus.releaseServer(server.id)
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
        WebplaySyncBus.removeServerState(serverId)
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
        triggerCatalogSync: Boolean = true,
        syncManager: CatalogSyncManager? = null
    ): Int {
        val existingServers = serverDao.observeAllServers().first()
        val existingById = existingServers.associateBy { it.id }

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

        previousMap.values.forEach { oldLocalId ->
            if (oldLocalId !in activeLocalIds && existingById.containsKey(oldLocalId)) {
                serverDao.setServerActive(oldLocalId, false)
            }
        }

        sessionManager.saveAssociationMap(newMap)

        if (triggerCatalogSync && activeLocalIds.isNotEmpty()) {
            syncAllActiveServers(syncManager = syncManager)
        }
        return activeLocalIds.size
    }

    suspend fun seedDemoDataIfEmpty() {
        if (serverDao.getServerCount() > 0) return
        // Mantido apenas para compatibilidade caso seja invocado manualmente
    }
}
