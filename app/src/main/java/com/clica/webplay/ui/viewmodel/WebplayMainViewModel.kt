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

enum class CategorySortOrder(val label: String) {
    ALPHA_ASC("A–Z"),
    ALPHA_DESC("Z–A"),
    RECENT("Recentes")
}

data class WebplayUiState(
    val servers: List<ServerEntity> = emptyList(),
    val selectedServerId: Long? = null,
    val selectedMediaType: MediaType? = null,
    val totalCatalogCount: Int = 0,
    val categories: List<CategoryCountItem> = emptyList(),
    val recentItems: List<MediaItemEntity> = emptyList(),
    val popularMovies: List<MediaItemEntity> = emptyList(),
    val featuredSeries: List<MediaItemEntity> = emptyList()
)

data class CategoryPageUiState(
    val categoryName: String = "",
    val mediaType: MediaType? = null,
    val serverId: Long? = null,
    val searchQuery: String = "",
    val sortOrder: CategorySortOrder = CategorySortOrder.ALPHA_ASC,
    val totalCount: Int = 0,
    val items: List<MediaItemEntity> = emptyList(),
    val isLoading: Boolean = false,
    val hasMore: Boolean = true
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

    // Cache leve de previews (apenas 15 itens por categoria visível)
    private val _categoryPreviews = MutableStateFlow<Map<String, List<MediaItemEntity>>>(emptyMap())
    val categoryPreviews: StateFlow<Map<String, List<MediaItemEntity>>> = _categoryPreviews.asStateFlow()

    // Estado da tela completa da categoria (VER TODOS) com paginação de 40 itens
    private val _categoryPageState = MutableStateFlow(CategoryPageUiState())
    val categoryPageState: StateFlow<CategoryPageUiState> = _categoryPageState.asStateFlow()
    private val pageSize = 40

    // Estado dedicado para Busca Global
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

    // Home leve: carrega apenas contagens de categorias e pequenos destaques (nunca 20.000 objetos na RAM)
    val uiState: StateFlow<WebplayUiState> = combine(
        repository.serverDao.observeAllServers(),
        _selectedServerId,
        _selectedMediaType
    ) { servers, serverId, mediaType ->
        Triple(servers, serverId, mediaType)
    }.flatMapLatest { (servers, serverId, mediaType) ->
        combine(
            repository.mediaDao.observeTotalCount(serverId, mediaType),
            repository.mediaDao.observeCategoryCounts(serverId, mediaType),
            repository.mediaDao.observeRecentItems(serverId, mediaType, 15),
            repository.mediaDao.observeRecentItems(serverId, MediaType.MOVIE, 10),
            repository.mediaDao.observeRecentItems(serverId, MediaType.SERIES, 15)
        ) { totalCount, categories, recent, movies, series ->
            WebplayUiState(
                servers = servers,
                selectedServerId = serverId,
                selectedMediaType = mediaType,
                totalCatalogCount = totalCount,
                categories = categories,
                recentItems = recent,
                popularMovies = movies,
                featuredSeries = series
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), WebplayUiState())

    // Busca Global com debounce de 250ms em 100% do banco SQLite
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
        _categoryPreviews.value = emptyMap()
    }

    fun selectMediaTypeFilter(type: MediaType?) {
        _selectedMediaType.value = type
        _categoryPreviews.value = emptyMap()
    }

    // Carrega apenas 15 itens sob demanda quando o carrossel da categoria aparece na tela
    fun loadCategoryPreviewIfNeeded(category: String, serverId: Long?, type: MediaType?) {
        val key = "${category}_${serverId}_${type?.name}"
        if (_categoryPreviews.value.containsKey(key)) return
        viewModelScope.launch {
            val items = repository.mediaDao.getCategoryPreview(category, serverId, type, 15)
            // Mantém no máximo 25 categorias em cache de preview para economizar RAM
            val current = _categoryPreviews.value
            val trimmed = if (current.size > 25) current.entries.drop(10).associate { it.key to it.value } else current
            _categoryPreviews.value = trimmed + (key to items)
        }
    }

    // =========================================================================
    // TELA COMPLETA DA CATEGORIA (VER TODOS) COM PAGINAÇÃO SQLITE DE 40 ITENS
    // =========================================================================
    fun openCategoryFullScreen(categoryName: String, serverId: Long?, mediaType: MediaType?) {
        _categoryPageState.value = CategoryPageUiState(
            categoryName = categoryName,
            mediaType = mediaType,
            serverId = serverId,
            searchQuery = "",
            sortOrder = CategorySortOrder.ALPHA_ASC,
            items = emptyList(),
            isLoading = false,
            hasMore = true
        )
        loadNextCategoryPage(reset = true)
    }

    fun updateCategorySearch(query: String) {
        _categoryPageState.value = _categoryPageState.value.copy(searchQuery = query)
        loadNextCategoryPage(reset = true)
    }

    fun updateCategorySort(order: CategorySortOrder) {
        _categoryPageState.value = _categoryPageState.value.copy(sortOrder = order)
        loadNextCategoryPage(reset = true)
    }

    fun updateCategoryServerFilter(serverId: Long?) {
        _categoryPageState.value = _categoryPageState.value.copy(serverId = serverId)
        loadNextCategoryPage(reset = true)
    }

    fun loadNextCategoryPage(reset: Boolean = false) {
        val st = _categoryPageState.value
        if (st.isLoading) return
        if (!reset && !st.hasMore) return

        val offset = if (reset) 0 else st.items.size
        _categoryPageState.value = st.copy(
            isLoading = true,
            items = if (reset) emptyList() else st.items
        )

        viewModelScope.launch {
            val normalized = IptvApiService.normalize(st.searchQuery)
            val pattern = if (normalized.isBlank()) "" else "%${normalized.replace(" ", "%")}%"
            val total = if (reset) {
                repository.mediaDao.countCategoryItems(st.categoryName, st.serverId, st.mediaType, pattern)
            } else {
                st.totalCount
            }

            val page = when (st.sortOrder) {
                CategorySortOrder.ALPHA_ASC -> repository.mediaDao.getCategoryPageAsc(
                    st.categoryName, st.serverId, st.mediaType, pattern, pageSize, offset
                )
                CategorySortOrder.ALPHA_DESC -> repository.mediaDao.getCategoryPageDesc(
                    st.categoryName, st.serverId, st.mediaType, pattern, pageSize, offset
                )
                CategorySortOrder.RECENT -> repository.mediaDao.getCategoryPageRecent(
                    st.categoryName, st.serverId, st.mediaType, pattern, pageSize, offset
                )
            }

            val existing = if (reset) emptyList() else _categoryPageState.value.items
            val existingIds = existing.map { it.compositeId }.toHashSet()
            val merged = existing + page.filter { it.compositeId !in existingIds }

            _categoryPageState.value = _categoryPageState.value.copy(
                totalCount = total,
                items = merged,
                isLoading = false,
                hasMore = page.size >= pageSize && merged.size < total
            )
        }
    }

    suspend fun loadLiveChannelsPage(serverId: Long?, category: String?, offset: Int, limit: Int = 40): List<MediaItemEntity> {
        return repository.mediaDao.getLiveChannelsPage(serverId, category, limit, offset)
    }

    suspend fun loadItemsByIds(ids: List<String>): List<MediaItemEntity> {
        if (ids.isEmpty()) return emptyList()
        return repository.mediaDao.getItemsByIds(ids)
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
        viewModelScope.launch {
            repository.syncSingleServer(server)
            _categoryPreviews.value = emptyMap()
        }
    }

    fun refreshAllActiveServers() {
        viewModelScope.launch {
            repository.syncAllActiveServers()
            _categoryPreviews.value = emptyMap()
        }
    }

    fun toggleServerActive(server: ServerEntity, isActive: Boolean) {
        viewModelScope.launch {
            repository.serverDao.setServerActive(server.id, isActive)
            if (!isActive && _selectedServerId.value == server.id) {
                _selectedServerId.value = null
            }
            _categoryPreviews.value = emptyMap()
        }
    }

    fun addServer(customName: String, hostUrl: String, username: String, password: String) {
        viewModelScope.launch {
            repository.addServerAndSync(customName, hostUrl, username, password)
            _categoryPreviews.value = emptyMap()
        }
    }
}

class WebplayViewModelFactory(private val repository: SourceRepository) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        @Suppress("UNCHECKED_CAST")
        return WebplayMainViewModel(repository) as T
    }
}
