package com.clica.webplay.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.clica.webplay.data.local.*
import com.clica.webplay.data.remote.IptvApiService
import com.clica.webplay.data.remote.SeriesInfoResult
import com.clica.webplay.data.remote.VodInfoResult
import com.clica.webplay.data.repository.SourceRepository
import com.clica.webplay.data.repository.SyncProgressState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class WebplayUiState(
    val servers: List<ServerEntity> = emptyList(),
    val selectedServerId: Long? = null,
    val selectedMediaType: MediaType? = null,
    val catalogItems: List<MediaItemEntity> = emptyList()
)

data class SearchUiState(
    val query: String = "",
    val selectedServerId: Long? = null,
    val selectedMediaType: MediaType? = null,
    val results: List<MediaItemEntity> = emptyList(),
    val isSearching: Boolean = false
)

data class SeriesInfoUiState(
    val isLoading: Boolean = false,
    val data: SeriesInfoResult? = null,
    val errorMessage: String? = null
)

data class VodInfoUiState(
    val isLoading: Boolean = false,
    val data: VodInfoResult? = null,
    val errorMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class WebplayMainViewModel(
    private val repository: SourceRepository
) : ViewModel() {

    private val apiService = IptvApiService()

    private val _selectedServerId = MutableStateFlow<Long?>(null)
    private val _selectedMediaType = MutableStateFlow<MediaType?>(null)

    // Estado dedicado e independente para a Busca Global (não é contaminado pelo filtro da aba atual)
    private val _searchQuery = MutableStateFlow("")
    private val _searchServerId = MutableStateFlow<Long?>(null)
    private val _searchMediaType = MutableStateFlow<MediaType?>(null)

    private val _seriesInfoCache = MutableStateFlow<Map<String, SeriesInfoUiState>>(emptyMap())
    val seriesInfoCache: StateFlow<Map<String, SeriesInfoUiState>> = _seriesInfoCache.asStateFlow()

    private val _vodInfoCache = MutableStateFlow<Map<String, VodInfoUiState>>(emptyMap())
    val vodInfoCache: StateFlow<Map<String, VodInfoUiState>> = _vodInfoCache.asStateFlow()

    val syncProgressMap: StateFlow<Map<Long, SyncProgressState>> = repository.syncProgressMap

    init {
        viewModelScope.launch {
            repository.seedDemoDataIfEmpty()
        }
    }

    val uiState: StateFlow<WebplayUiState> = combine(
        repository.serverDao.observeAllServers(),
        _selectedServerId,
        _selectedMediaType
    ) { servers, serverId, mediaType ->
        CatalogFilterParams(servers, serverId, mediaType)
    }.flatMapLatest { params ->
        repository.mediaDao.getUnifiedCatalog(
            selectedServerId = params.serverId,
            type = params.mediaType
        ).map { items ->
            WebplayUiState(
                servers = params.servers,
                selectedServerId = params.serverId,
                selectedMediaType = params.mediaType,
                catalogItems = items
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), WebplayUiState())

    // Busca Global com debounce de 250ms, normalização sem acentos e suporte a múltiplas palavras
    val searchUiState: StateFlow<SearchUiState> = combine(
        _searchQuery.debounce(250L),
        _searchServerId,
        _searchMediaType
    ) { query, serverId, mediaType ->
        Triple(query, serverId, mediaType)
    }.flatMapLatest { (rawQuery, serverId, mediaType) ->
        val normalized = IptvApiService.normalize(rawQuery)
        if (normalized.isBlank()) {
            flowOf(
                SearchUiState(
                    query = rawQuery,
                    selectedServerId = serverId,
                    selectedMediaType = mediaType,
                    results = emptyList(),
                    isSearching = false
                )
            )
        } else {
            val likePattern = "%${normalized.replace(" ", "%")}%"
            val startsWithPattern = "$normalized%"
            repository.mediaDao.globalSmartSearch(
                likePattern = likePattern,
                startsWithPattern = startsWithPattern,
                type = mediaType,
                serverId = serverId
            ).map { results ->
                SearchUiState(
                    query = rawQuery,
                    selectedServerId = serverId,
                    selectedMediaType = mediaType,
                    results = results,
                    isSearching = false
                )
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SearchUiState())

    val rawSearchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    fun selectServerFilter(serverId: Long?) {
        _selectedServerId.value = serverId
    }

    fun selectMediaTypeFilter(type: MediaType?) {
        _selectedMediaType.value = type
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectSearchServer(serverId: Long?) {
        _searchServerId.value = serverId
    }

    fun selectSearchMediaType(type: MediaType?) {
        _searchMediaType.value = type
    }

    fun clearSearch() {
        _searchQuery.value = ""
        _searchServerId.value = null
        _searchMediaType.value = null
    }

    fun loadVodInfo(serverId: Long, vodId: String, forceRefresh: Boolean = false) {
        val key = "${serverId}_${vodId}"
        val current = _vodInfoCache.value[key]
        if (!forceRefresh && (current?.isLoading == true || current?.data != null)) return

        val server = uiState.value.servers.find { it.id == serverId } ?: return
        _vodInfoCache.value = _vodInfoCache.value + (key to VodInfoUiState(isLoading = true))

        viewModelScope.launch {
            try {
                val result = apiService.fetchVodInfo(server, vodId)
                _vodInfoCache.value = _vodInfoCache.value + (key to VodInfoUiState(isLoading = false, data = result))
            } catch (e: Throwable) {
                _vodInfoCache.value = _vodInfoCache.value + (
                    key to VodInfoUiState(isLoading = false, errorMessage = e.message)
                )
            }
        }
    }

    fun loadSeriesInfo(serverId: Long, seriesId: String, forceRefresh: Boolean = false) {
        val key = "${serverId}_${seriesId}"
        val current = _seriesInfoCache.value[key]
        if (!forceRefresh && (current?.isLoading == true || current?.data != null)) return

        val server = uiState.value.servers.find { it.id == serverId }
        if (server == null) {
            _seriesInfoCache.value = _seriesInfoCache.value + (
                key to SeriesInfoUiState(errorMessage = "Servidor de origem não encontrado.")
            )
            return
        }

        _seriesInfoCache.value = _seriesInfoCache.value + (key to SeriesInfoUiState(isLoading = true))

        viewModelScope.launch {
            try {
                val result = apiService.fetchSeriesInfo(server, seriesId)
                _seriesInfoCache.value = _seriesInfoCache.value + (
                    key to SeriesInfoUiState(isLoading = false, data = result, errorMessage = null)
                )
            } catch (e: Throwable) {
                _seriesInfoCache.value = _seriesInfoCache.value + (
                    key to SeriesInfoUiState(
                        isLoading = false,
                        data = null,
                        errorMessage = e.message ?: "Não foi possível carregar as temporadas desta série."
                    )
                )
            }
        }
    }

    fun buildDirectSource(item: MediaItemEntity): ContentSourceUiModel {
        val srv = uiState.value.servers.find { it.id == item.serverId }
        return ContentSourceUiModel(
            compositeId = item.compositeId,
            serverId = item.serverId,
            serverName = srv?.customName ?: "Servidor #${item.serverId}",
            connectionStatus = srv?.connectionStatus ?: ConnectionStatus.ONLINE,
            isAvailable = item.isAvailable,
            streamUrl = item.streamUrl
        )
    }

    fun observeCompatibleSources(item: MediaItemEntity): Flow<List<ContentSourceUiModel>> {
        return repository.mediaDao.getCompatibleSources(
            tmdbId = item.tmdbId,
            normalizedTitle = item.normalizedTitle,
            type = item.type,
            preferredServerId = item.serverId
        )
    }

    fun contentGroupKey(item: MediaItemEntity): String {
        return item.tmdbId ?: "${item.normalizedTitle}_${item.type.name}"
    }

    fun observeHistory(item: MediaItemEntity): Flow<WatchHistoryEntity?> {
        return repository.watchHistoryDao.observeHistory(contentGroupKey(item))
    }

    fun saveProgress(item: MediaItemEntity, serverId: Long, positionMs: Long, durationMs: Long) {
        viewModelScope.launch {
            repository.watchHistoryDao.upsertHistory(
                WatchHistoryEntity(
                    contentGroupKey = contentGroupKey(item),
                    lastPlayedServerId = serverId,
                    positionMs = positionMs,
                    durationMs = durationMs
                )
            )
        }
    }

    fun refreshServer(server: ServerEntity) {
        viewModelScope.launch { repository.syncSingleServer(server) }
    }

    fun refreshAllActiveServers() {
        viewModelScope.launch { repository.syncAllActiveServers() }
    }

    fun toggleServerActive(server: ServerEntity, isActive: Boolean) {
        viewModelScope.launch {
            repository.serverDao.setServerActive(server.id, isActive)
            if (!isActive && _selectedServerId.value == server.id) {
                _selectedServerId.value = null
            }
        }
    }

    fun addServer(customName: String, hostUrl: String, username: String, password: String) {
        viewModelScope.launch {
            repository.addServerAndSync(customName, hostUrl, username, password)
        }
    }

    private data class CatalogFilterParams(
        val servers: List<ServerEntity>,
        val serverId: Long?,
        val mediaType: MediaType?
    )
}

class WebplayViewModelFactory(private val repository: SourceRepository) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        @Suppress("UNCHECKED_CAST")
        return WebplayMainViewModel(repository) as T
    }
}
