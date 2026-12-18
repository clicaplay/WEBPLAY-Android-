package com.clica.webplay.data.repository

import com.clica.webplay.data.local.*
import com.clica.webplay.data.remote.ActiveEpgChannelFilter
import com.clica.webplay.data.remote.EpgTestResult
import com.clica.webplay.data.remote.XmltvEpgService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

data class ChannelEpgNowNext(
    val current: EpgProgramEntity? = null,
    val next: EpgProgramEntity? = null,
    val hasProgram: Boolean = false
) {
    fun progressFraction(nowMs: Long = System.currentTimeMillis()): Float {
        val cur = current ?: return 0f
        val total = (cur.endTimeMs - cur.startTimeMs).coerceAtLeast(1L)
        return ((nowMs - cur.startTimeMs).toFloat() / total.toFloat()).coerceIn(0f, 1f)
    }
}

data class EpgSyncUiState(
    val isSyncing: Boolean = false,
    val activeSourceName: String = "",
    val stageMessage: String = "",
    val lastError: String? = null
)

/**
 * Gerencia fontes EPG (globais e por servidor), correspondência rigorosa sem falsos positivos,
 * cache em memória leve e atualização segura (nunca apaga dados válidos em caso de erro).
 */
class EpgRepository(
    private val epgDao: EpgDao,
    private val xmltvService: XmltvEpgService = XmltvEpgService(),
    private val activeLiveChannelNamesProvider: (suspend (Long?) -> List<String>)? = null,
    private val serverLookupProvider: (suspend (Long) -> ServerEntity?)? = null
) {
    val sourcesFlow: Flow<List<EpgSourceEntity>> = epgDao.observeAllSources()

    private val _epgSyncState = MutableStateFlow(EpgSyncUiState())
    val epgSyncState: StateFlow<EpgSyncUiState> = _epgSyncState.asStateFlow()

    private val syncingSourceLocks = ConcurrentHashMap<Long, Boolean>()

    // Cache leve em memória (chave: compositeId -> Pair(expiresAtMs, ChannelEpgNowNext))
    private val nowNextCache = ConcurrentHashMap<String, Pair<Long, ChannelEpgNowNext>>()
    private data class CachedChannelResolution(val mapping: Pair<Long, String>?)

    // Cache de resolução de canal (ConcurrentHashMap não aceita valores nulos; usa wrapper não-nulo)
    private val channelResolutionCache = ConcurrentHashMap<String, CachedChannelResolution>()

    fun clearMemoryCaches() {
        nowNextCache.clear()
        channelResolutionCache.clear()
    }

    suspend fun saveChannelLinks(links: List<EpgChannelLinkEntity>) {
        if (links.isEmpty()) return
        epgDao.upsertChannelLinks(links)
        links.forEach { channelResolutionCache.remove(it.compositeId) }
    }

    suspend fun testSourceUrl(url: String): EpgTestResult = xmltvService.testConnection(url)

    suspend fun addOrUpdateSource(
        id: Long = 0L,
        name: String,
        url: String,
        serverId: Long?,
        isAutoServerEpg: Boolean = false,
        isEnabled: Boolean = true
    ): Long {
        val cleanName = name.trim().ifBlank { "Fonte EPG" }
        val cleanUrl = url.trim()
        val savedId = if (id > 0L) {
            val existing = epgDao.getSourceById(id)
            if (existing != null) {
                epgDao.updateSource(
                    existing.copy(
                        name = cleanName,
                        url = cleanUrl,
                        serverId = serverId,
                        isEnabled = isEnabled
                    )
                )
                id
            } else {
                epgDao.insertSource(
                    EpgSourceEntity(
                        name = cleanName,
                        url = cleanUrl,
                        serverId = serverId,
                        isAutoServerEpg = isAutoServerEpg,
                        isEnabled = isEnabled
                    )
                )
            }
        } else {
            epgDao.insertSource(
                EpgSourceEntity(
                    name = cleanName,
                    url = cleanUrl,
                    serverId = serverId,
                    isAutoServerEpg = isAutoServerEpg,
                    isEnabled = isEnabled
                )
            )
        }
        clearMemoryCaches()
        return savedId
    }

    suspend fun ensureServerAutoEpgSource(server: ServerEntity): Long? {
        if (server.username.isBlank() || server.password.isBlank()) return null
        val url = buildXtreamEpgUrl(server) ?: return null
        val existing = epgDao.getAutoSourceForServer(server.id)
        return if (existing != null) {
            if (existing.url != url || existing.name != "EPG ${server.customName}") {
                epgDao.updateSource(existing.copy(name = "EPG ${server.customName}", url = url))
            }
            existing.id
        } else {
            epgDao.insertSource(
                EpgSourceEntity(
                    name = "EPG ${server.customName}",
                    url = url,
                    serverId = server.id,
                    isAutoServerEpg = true,
                    isEnabled = true
                )
            )
        }
    }

    suspend fun deleteSource(sourceId: Long) {
        epgDao.deleteAllProgramsForSource(sourceId)
        epgDao.deleteAllChannelMetaForSource(sourceId)
        epgDao.deleteSourceById(sourceId)
        clearMemoryCaches()
    }

    suspend fun syncAllEnabledSources(minIntervalMs: Long = 0L): Int = withContext(Dispatchers.IO) {
        val sources = epgDao.getEnabledSourcesSync()
        if (sources.isEmpty()) return@withContext 0
        var updatedCount = 0
        val now = System.currentTimeMillis()
        for (src in sources) {
            if (minIntervalMs > 0L && src.lastStatus == "OK" && (now - src.lastUpdatedAt) < minIntervalMs) {
                continue
            }
            if (syncSingleSource(src.id)) {
                updatedCount++
            }
        }
        updatedCount
    }

    /**
     * Atualiza uma fonte EPG sem apagar os dados válidos anteriores em caso de falha.
     * Só substitui os registros antigos após confirmar o download e parse válidos do XMLTV.
     */
    suspend fun syncSingleSource(sourceId: Long): Boolean = withContext(Dispatchers.IO) {
        if (syncingSourceLocks.putIfAbsent(sourceId, true) != null) {
            return@withContext true
        }
        val source = epgDao.getSourceById(sourceId) ?: run {
            syncingSourceLocks.remove(sourceId)
            return@withContext false
        }

        val syncRunId = System.currentTimeMillis()
        epgDao.updateSourceStateOnly(sourceId, "SYNCING", "Baixando guia XMLTV...")
        _epgSyncState.value = EpgSyncUiState(
            isSyncing = true,
            activeSourceName = source.name,
            stageMessage = "Atualizando EPG (${source.name})...",
            lastError = null
        )

        return@withContext try {
            val incrementalFilter = buildActiveChannelFilter(source.serverId)
            var summary = xmltvService.streamParseXmltv(
                sourceId = sourceId,
                rawUrl = source.url,
                syncRunId = syncRunId,
                activeChannelFilter = incrementalFilter,
                onChannelBatch = { batch -> epgDao.upsertChannelMeta(batch) },
                onProgramBatch = { batch -> epgDao.insertPrograms(batch) },
                onProgress = { ch, pr ->
                    _epgSyncState.value = EpgSyncUiState(
                        isSyncing = true,
                        activeSourceName = source.name,
                        stageMessage = "EPG ${source.name}: $ch canais • $pr programas...",
                        lastError = null
                    )
                }
            )

            // Fallback automático: se o filtro incremental descartou tudo apesar do XMLTV ter dados, reprocessa sem filtro
            if (summary.channelsCount == 0 && summary.programsCount == 0 &&
                incrementalFilter != null &&
                (summary.rawChannelsSeen > 0 || summary.rawProgramsSeen > 0)
            ) {
                runCatching {
                    epgDao.deleteFailedPrograms(sourceId, syncRunId)
                    epgDao.deleteFailedChannelMeta(sourceId, syncRunId)
                }
                _epgSyncState.value = EpgSyncUiState(
                    isSyncing = true,
                    activeSourceName = source.name,
                    stageMessage = "EPG ${source.name}: reprocessando grade completa...",
                    lastError = null
                )
                summary = xmltvService.streamParseXmltv(
                    sourceId = sourceId,
                    rawUrl = source.url,
                    syncRunId = syncRunId,
                    activeChannelFilter = null,
                    onChannelBatch = { batch -> epgDao.upsertChannelMeta(batch) },
                    onProgramBatch = { batch -> epgDao.insertPrograms(batch) },
                    onProgress = { ch, pr ->
                        _epgSyncState.value = EpgSyncUiState(
                            isSyncing = true,
                            activeSourceName = source.name,
                            stageMessage = "EPG ${source.name}: $ch canais • $pr programas...",
                            lastError = null
                        )
                    }
                )
            }

            if (summary.channelsCount == 0 && summary.programsCount == 0) {
                val diagnosticMsg = when {
                    !summary.foundTvRoot ->
                        "A resposta do servidor não contém uma tag <tv> XMLTV válida."
                    summary.rawChannelsSeen == 0 && summary.rawProgramsSeen == 0 ->
                        "O servidor retornou XMLTV vazio (<tv> sem canais nem programas). O EPG rápido por canal será usado automaticamente."
                    summary.rawProgramsSeen > 0 && summary.filteredOutByWindow > 0 ->
                        "XMLTV retornou ${summary.rawChannelsSeen} canais e ${summary.rawProgramsSeen} programas, mas todos fora da data/hora atual do aparelho."
                    summary.rawProgramsSeen > 0 && summary.invalidTimestampPrograms > 0 ->
                        "XMLTV retornou ${summary.rawProgramsSeen} programas com formato de data/hora incompatível."
                    else ->
                        "XMLTV lido (${summary.rawChannelsSeen} canais / ${summary.rawProgramsSeen} programas), mas nenhum programa válido pôde ser importado."
                }
                throw IllegalStateException(diagnosticMsg)
            }

            // Validação concluída: remove apenas os registros antigos desta fonte e expirados
            epgDao.deleteOldPrograms(sourceId, syncRunId)
            epgDao.deleteOldChannelMeta(sourceId, syncRunId)
            epgDao.deleteExpiredPrograms(System.currentTimeMillis() - 30L * 60_000L)

            val incrementalTag = if (summary.isIncrementalFiltered) " • incremental" else ""
            epgDao.updateSourceSyncStatus(
                sourceId = sourceId,
                status = "OK",
                message = "${summary.channelsCount} canais • ${summary.programsCount} programas$incrementalTag",
                updatedAt = System.currentTimeMillis(),
                channelsCount = summary.channelsCount,
                programsCount = summary.programsCount
            )
            clearMemoryCaches()
            _epgSyncState.value = EpgSyncUiState(
                isSyncing = false,
                activeSourceName = source.name,
                stageMessage = "EPG atualizado com sucesso",
                lastError = null
            )
            true
        } catch (e: Throwable) {
            // Preserva os últimos dados válidos apagando apenas os parciais desta execução com erro
            runCatching {
                epgDao.deleteFailedPrograms(sourceId, syncRunId)
                epgDao.deleteFailedChannelMeta(sourceId, syncRunId)
            }
            val msg = e.message ?: "Fonte EPG indisponível no momento"
            epgDao.updateSourceStateOnly(sourceId, "ERROR", "Erro: $msg (dados anteriores mantidos)")
            _epgSyncState.value = EpgSyncUiState(
                isSyncing = false,
                activeSourceName = source.name,
                stageMessage = "",
                lastError = msg
            )
            false
        } finally {
            syncingSourceLocks.remove(sourceId)
        }
    }

    private suspend fun buildActiveChannelFilter(serverId: Long?): ActiveEpgChannelFilter? {
        return runCatching {
            val linkedIds = epgDao.getActiveLinkedChannelIds(serverId)
                .map { XmltvEpgService.normalizeId(it) }
                .filter { it.isNotBlank() }
                .toHashSet()
            val linkedNames = epgDao.getActiveLinkedTvgNames(serverId)
                .map { XmltvEpgService.normalizeName(it) }
                .filter { it.length >= 2 }
                .toHashSet()
            val catalogNames = activeLiveChannelNamesProvider?.invoke(serverId).orEmpty()
                .map { XmltvEpgService.normalizeName(it) }
                .filter { it.length >= 2 }
                .toHashSet()
            val linkedNumbers = if (serverId != null) {
                epgDao.getActiveLinkedChannelNumbers(serverId)
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .toHashSet()
            } else {
                emptySet()
            }

            val allNames = linkedNames + catalogNames
            if (linkedIds.isEmpty() && allNames.isEmpty() && linkedNumbers.isEmpty()) {
                null
            } else {
                ActiveEpgChannelFilter(
                    allowedNormalizedIds = linkedIds,
                    allowedNormalizedNames = allNames,
                    allowedChannelNumbers = linkedNumbers
                )
            }
        }.getOrNull()
    }

    /**
     * Resolve o par (sourceId, normalizedXmltvChannelId) para um canal de forma estrita,
     * respeitando o servidor de origem (fonte específica do servidor > fonte global).
     * Nunca chuta por similaridade aproximada.
     */
    private suspend fun resolveChannelMapping(channel: MediaItemEntity): Pair<Long, String>? {
        channelResolutionCache[channel.compositeId]?.let { cached ->
            return cached.mapping
        }

        val allEnabled = epgDao.getEnabledSourcesSync()
        if (allEnabled.isEmpty()) return null

        val serverSpecificIds = allEnabled.filter { it.serverId == channel.serverId }.map { it.id }
        val globalIds = allEnabled.filter { it.serverId == null }.map { it.id }
        val candidateGroups = listOf(serverSpecificIds, globalIds).filter { it.isNotEmpty() }
        if (candidateGroups.isEmpty()) return null

        val link = epgDao.getChannelLink(channel.compositeId)
        val epgIdCandidate = link?.epgChannelId?.takeIf { it.isNotBlank() }
        val tvgNameCandidate = link?.tvgName?.takeIf { it.isNotBlank() }
        val logicalNameCandidate = channel.logicalChannelName
            .takeIf { it.isNotBlank() }
            ?.let { XmltvEpgService.normalizeName(it) }
            ?.takeIf { it.length >= 2 }
        val chnoCandidate = link?.tvgChno?.takeIf { it.isNotBlank() }

        for (sourceIds in candidateGroups) {
            // 1. Correspondência exata por epg_channel_id / tvg-id
            if (epgIdCandidate != null) {
                val meta = epgDao.findMetaByNormalizedId(sourceIds, epgIdCandidate)
                if (meta != null) {
                    val resolved = meta.sourceId to meta.normalizedId
                    channelResolutionCache[channel.compositeId] = CachedChannelResolution(resolved)
                    return resolved
                }
            }
            // 2. Correspondência exata por tvg-name normalizado
            if (tvgNameCandidate != null) {
                val meta = epgDao.findMetaByNormalizedName(sourceIds, tvgNameCandidate)
                if (meta != null) {
                    val resolved = meta.sourceId to meta.normalizedId
                    channelResolutionCache[channel.compositeId] = CachedChannelResolution(resolved)
                    return resolved
                }
            }
            // 3. Correspondência exata por nome limpo do canal (sem HD/FHD/4K)
            if (logicalNameCandidate != null && logicalNameCandidate != tvgNameCandidate) {
                val meta = epgDao.findMetaByNormalizedName(sourceIds, logicalNameCandidate)
                if (meta != null) {
                    val resolved = meta.sourceId to meta.normalizedId
                    channelResolutionCache[channel.compositeId] = CachedChannelResolution(resolved)
                    return resolved
                }
            }
            // 4. Correspondência exata por número do canal (tvg-chno) apenas quando há fonte dedicada do servidor
            if (chnoCandidate != null && sourceIds == serverSpecificIds) {
                val meta = epgDao.findMetaByChannelNumber(sourceIds, chnoCandidate)
                if (meta != null) {
                    val resolved = meta.sourceId to meta.normalizedId
                    channelResolutionCache[channel.compositeId] = CachedChannelResolution(resolved)
                    return resolved
                }
            }
        }

        channelResolutionCache[channel.compositeId] = CachedChannelResolution(null)
        return null
    }

    suspend fun getNowAndNext(channel: MediaItemEntity, nowMs: Long = System.currentTimeMillis()): ChannelEpgNowNext =
        withContext(Dispatchers.IO) {
            val cached = nowNextCache[channel.compositeId]
            if (cached != null && cached.first > nowMs) {
                val cur = cached.second.current
                if (cur == null || cur.endTimeMs > nowMs) {
                    return@withContext cached.second
                }
            }

            val mapping = resolveChannelMapping(channel)
            var programs = if (mapping != null) {
                epgDao.getNowAndNextPrograms(mapping.first, mapping.second, nowMs)
            } else {
                emptyList()
            }

            // Fallback sob demanda via Xtream get_short_epg quando o XMLTV não possui grade para este canal
            if (programs.isEmpty() && channel.type == MediaType.LIVE_CHANNEL && serverLookupProvider != null) {
                val server = runCatching { serverLookupProvider.invoke(channel.serverId) }.getOrNull()
                if (server != null && server.username.isNotBlank() && server.password.isNotBlank()) {
                    programs = xmltvService.fetchXtreamShortEpg(server, channel.remoteStreamId, limit = 4)
                }
            }

            val current = programs.firstOrNull { it.startTimeMs <= nowMs && it.endTimeMs > nowMs }
            val next = if (current != null) {
                programs.firstOrNull { it.startTimeMs >= current.endTimeMs }
            } else {
                programs.firstOrNull { it.startTimeMs > nowMs }
            }

            val result = ChannelEpgNowNext(
                current = current,
                next = next,
                hasProgram = current != null || next != null
            )
            val cacheTtlMs = if (result.hasProgram) 180_000L else 300_000L
            val expireAt = minOf(nowMs + cacheTtlMs, current?.endTimeMs ?: (nowMs + cacheTtlMs))
            nowNextCache[channel.compositeId] = expireAt to result
            result
        }

    suspend fun getNowAndNextBatch(
        channels: List<MediaItemEntity>,
        nowMs: Long = System.currentTimeMillis()
    ): Map<String, ChannelEpgNowNext> = withContext(Dispatchers.IO) {
        val map = LinkedHashMap<String, ChannelEpgNowNext>(channels.size)
        for (ch in channels) {
            map[ch.compositeId] = getNowAndNext(ch, nowMs)
        }
        map
    }

    suspend fun getGuideProgramsForChannels(
        channels: List<MediaItemEntity>,
        windowStartMs: Long,
        windowEndMs: Long
    ): Map<String, List<EpgProgramEntity>> = withContext(Dispatchers.IO) {
        val map = LinkedHashMap<String, List<EpgProgramEntity>>(channels.size)
        for (ch in channels) {
            val mapping = resolveChannelMapping(ch)
            map[ch.compositeId] = if (mapping != null) {
                epgDao.getProgramsForChannelInWindow(mapping.first, mapping.second, windowStartMs, windowEndMs)
            } else {
                emptyList()
            }
        }
        map
    }

    suspend fun getAvailableGuideHorizonDays(nowMs: Long = System.currentTimeMillis()): Int = withContext(Dispatchers.IO) {
        val maxEnd = epgDao.getLatestProgramEnd(nowMs) ?: return@withContext 1
        val diffDays = ((maxEnd - nowMs) / (24L * 3600_000L)).toInt() + 1
        diffDays.coerceIn(1, 7)
    }

    companion object {
        fun buildXtreamEpgUrl(server: ServerEntity): String? {
            if (server.username.isBlank() || server.password.isBlank()) return null
            val cleanHost = XmltvEpgService.sanitizeBaseHost(server.hostUrl) ?: return null
            val u = URLEncoder.encode(server.username.trim(), "UTF-8")
            val p = URLEncoder.encode(server.password.trim(), "UTF-8")
            return "$cleanHost/xmltv.php?username=$u&password=$p"
        }

        fun formatTimeLocal(epochMs: Long): String {
            return try {
                SimpleDateFormat("HH:mm", Locale.getDefault()).apply {
                    timeZone = TimeZone.getDefault()
                }.format(Date(epochMs))
            } catch (_: Throwable) {
                "--:--"
            }
        }
    }
}
