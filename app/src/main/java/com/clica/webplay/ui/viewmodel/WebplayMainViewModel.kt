package com.clica.webplay.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.clica.webplay.data.local.*
import com.clica.webplay.data.remote.IptvApiService
import com.clica.webplay.data.repository.SourceRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class WebplayUiState(
    val servers: List<ServerEntity> = emptyList(),
    val selectedServerId: Long? = null,
    val selectedMediaType: MediaType? = null,
    val searchQuery: String = "",
    val catalogItems: List<MediaItemEntity> = emptyList()
)

@OptIn(ExperimentalCoroutinesApi::class)
class WebplayMainViewModel(
    private val repository: SourceRepository
) : ViewModel() {

    private val _selectedServerId = MutableStateFlow<Long?>(null)
    private val _selectedMediaType = MutableStateFlow<MediaType?>(null)
    private val _searchQuery = MutableStateFlow("")

    init {
        viewModelScope.launch {
            repository.seedDemoDataIfEmpty()
        }
    }

    val uiState: StateFlow<WebplayUiState> = combine(
        repository.serverDao.observeAllServers(),
        _selectedServerId,
        _selectedMediaType,
        _searchQuery
    ) { servers, serverId, mediaType, query ->
        FilterParams(servers, serverId, mediaType, query.trim())
    }.flatMapLatest { params ->
        val flow = if (params.query.isNotEmpty()) {
            repository.mediaDao.globalSmartSearch(
                query = IptvApiService.normalize(params.query),
                type = params.mediaType,
                serverId = params.serverId
            )
        } else {
            repository.mediaDao.getUnifiedCatalog(
                selectedServerId = params.serverId,
                type = params.mediaType
            )
        }
        flow.map { items ->
            WebplayUiState(
                servers = params.servers,
                selectedServerId = params.serverId,
                selectedMediaType = params.mediaType,
                searchQuery = params.query,
                catalogItems = items
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), WebplayUiState())

    fun selectServerFilter(serverId: Long?) {
        _selectedServerId.value = serverId
    }

    fun selectMediaTypeFilter(type: MediaType?) {
        _selectedMediaType.value = type
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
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

    private data class FilterParams(
        val servers: List<ServerEntity>,
        val serverId: Long?,
        val mediaType: MediaType?,
        val query: String
    )
}

class WebplayViewModelFactory(private val repository: SourceRepository) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        @Suppress("UNCHECKED_CAST")
        return WebplayMainViewModel(repository) as T
    }
}
