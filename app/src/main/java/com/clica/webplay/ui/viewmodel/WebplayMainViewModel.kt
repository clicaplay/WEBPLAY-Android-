package com.clica.webplay.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.clica.webplay.data.local.*
import com.clica.webplay.data.remote.CentralApiException
import com.clica.webplay.data.remote.EpgTestResult
import com.clica.webplay.data.remote.IptvApiService
import com.clica.webplay.data.remote.SeriesEpisodeItem
import com.clica.webplay.data.remote.SeriesInfoResult
import com.clica.webplay.data.remote.TmdbCastMember
import com.clica.webplay.data.remote.TmdbLogoResolver
import com.clica.webplay.data.remote.VodInfoResult
import com.clica.webplay.data.remote.WebplayCentralApiService
import com.clica.webplay.data.repository.ChannelEpgNowNext
import com.clica.webplay.data.repository.EpgRepository
import com.clica.webplay.data.repository.EpgSyncUiState
import com.clica.webplay.data.repository.GlobalSyncBannerState
import com.clica.webplay.data.repository.SourceRepository
import com.clica.webplay.data.repository.WebplaySyncBus
import com.clica.webplay.data.util.ContentClassifier
import com.clica.webplay.data.util.DevicePerformanceProfile
import com.clica.webplay.domain.usecase.ContinueWatchingCardModel
import com.clica.webplay.domain.usecase.ContinueWatchingGrouper
import com.clica.webplay.domain.usecase.WatchProgressRecord
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class CategorySortOrder(val label: String) {
    ALPHA_ASC("A–Z"),
    ALPHA_DESC("Z–A"),
    RECENT("Recentes"),
    TOP_RATED("Melhor nota")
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
    val selectedCategory: String? = null,
    val results: List<MediaItemEntity> = emptyList(),
    val isSearching: Boolean = false
)

data class FavoritesUiState(
    val selectedType: MediaType? = null,
    val searchQuery: String = "",
    val items: List<FavoriteEntity> = emptyList()
)

data class SeriesInfoUiState(
    val isLoading: Boolean = false,
    val data: SeriesInfoResult? = null,
    val errorMessage: String? = null
)

data class AuthUiState(
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

data class ActivationUiState(
    val isLoading: Boolean = false,
    val code: String? = null,
    val status: String = "idle",
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

data class VodInfoUiState(
    val isLoading: Boolean = false,
    val data: VodInfoResult? = null,
    val errorMessage: String? = null
)

data class SimilarTitleUiItem(
    val tmdbId: Int,
    val title: String,
    val posterUrl: String?,
    val rating: Double,
    val year: String?,
    val catalogMatch: MediaItemEntity?
)

data class TmdbDetailsUiState(
    val isLoading: Boolean = false,
    val clearLogoUrl: String? = null,
    val cast: List<TmdbCastMember> = emptyList(),
    val similar: List<SimilarTitleUiItem> = emptyList()
)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class WebplayMainViewModel(
    private val repository: SourceRepository,
    private val parentalManager: ParentalControlManager,
    private val sessionManager: WebplaySessionManager,
    private val syncManager: CatalogSyncManager,
    private val epgRepository: EpgRepository,
    appContext: Context? = null
) : ViewModel() {

    private val deviceProfile = appContext?.let { DevicePerformanceProfile.get(it) }
    private val maxPreviewCacheSize get() = deviceProfile?.maxCategoryPreviewCache ?: 16
    private val maxDetailsCacheSize get() = deviceProfile?.maxDetailsCacheEntries ?: 24
    private val maxEpgCacheSize get() = deviceProfile?.maxEpgMemoryEntries ?: 260

    // Cofre criptografado hardware-backed (AndroidKeyStore AES-256-GCM)
    private val secureCredentialsStore: SecureCredentialsStore? =
        appContext?.applicationContext?.let { SecureCredentialsStore(it) }

    // Resolvedor dinâmico de ClearLogo PNG via TMDB (pt-BR -> en -> neutro) com fallback DoH nativo
    @Volatile
    private var tmdbLogoResolver: TmdbLogoResolver = TmdbLogoResolver(
        tmdbApiKey = resolveInitialTmdbApiKey(appContext, secureCredentialsStore)
    )

    private val _heroClearLogos = MutableStateFlow<Map<String, String?>>(emptyMap())
    val heroClearLogos: StateFlow<Map<String, String?>> = _heroClearLogos.asStateFlow()
    private val inFlightLogoKeys = ConcurrentHashMap.newKeySet<String>()

    private val _tmdbDetailsCache = MutableStateFlow<Map<String, TmdbDetailsUiState>>(emptyMap())
    val tmdbDetailsCache: StateFlow<Map<String, TmdbDetailsUiState>> = _tmdbDetailsCache.asStateFlow()
    private val inFlightTmdbDetailKeys = ConcurrentHashMap.newKeySet<String>()

    private val continueWatchingGrouper = ContinueWatchingGrouper()
    private val continueWatchingCardLookup = ConcurrentHashMap<String, ContinueWatchingUiModel>()

    @Volatile
    private var isPlaybackActive: Boolean = false

    fun setPlaybackActive(active: Boolean) {
        isPlaybackActive = active
    }

    fun setTmdbApiKey(apiKey: String) {
        val cleaned = apiKey.trim()
        secureCredentialsStore?.putSecret(KEY_TMDB_API_KEY, cleaned)
        tmdbLogoResolver = TmdbLogoResolver(
            tmdbApiKey = cleaned
        )
        _heroClearLogos.value = emptyMap()
        _tmdbDetailsCache.value = emptyMap()
    }

    fun saveSecureSecret(key: String, value: String?) {
        secureCredentialsStore?.putSecret(key, value)
    }

    fun getSecureSecret(key: String): String? {
        return secureCredentialsStore?.getSecret(key)
    }

    /**
     * Busca e armazena em cache a URL do ClearLogo transparente (TMDB) para o Hero Banner.
     */
    fun resolveHeroClearLogo(item: MediaItemEntity) {
        if (item.type == MediaType.LIVE_CHANNEL) return
        val tmdbInt = item.tmdbId?.trim()?.toIntOrNull() ?: return
        if (tmdbInt <= 0) return

        val compositeKey = item.compositeId
        if (_heroClearLogos.value.containsKey(compositeKey)) return
        if (!inFlightLogoKeys.add(compositeKey)) return

        val resolverMediaType = when (item.type) {
            MediaType.SERIES -> TmdbLogoResolver.MediaType.TV
            else -> TmdbLogoResolver.MediaType.MOVIE
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val logoUrl = tmdbLogoResolver.getClearLogoUrl(
                    tmdbId = tmdbInt,
                    mediaType = resolverMediaType
                )
                _heroClearLogos.update { current ->
                    current + (compositeKey to logoUrl)
                }
            } finally {
                inFlightLogoKeys.remove(compositeKey)
            }
        }
    }

    /**
     * Carrega em uma única chamada TMDB o ClearLogo, elenco e títulos semelhantes,
     * cruzando os títulos semelhantes com os servidores ativos do usuário no Room.
     */
    fun loadTmdbExtraDetails(item: MediaItemEntity) {
        if (item.type == MediaType.LIVE_CHANNEL) return
        val directTmdbInt = item.tmdbId?.trim()?.toIntOrNull()?.takeIf { it > 0 }
        if (directTmdbInt == null && item.title.isBlank()) return

        val compositeKey = item.compositeId
        val existing = _tmdbDetailsCache.value[compositeKey]
        if (existing != null && !existing.isLoading) return
        if (!inFlightTmdbDetailKeys.add(compositeKey)) return

        val resolverMediaType = when (item.type) {
            MediaType.SERIES -> TmdbLogoResolver.MediaType.TV
            else -> TmdbLogoResolver.MediaType.MOVIE
        }

        _tmdbDetailsCache.update { current ->
            current + (compositeKey to TmdbDetailsUiState(
                isLoading = true,
                clearLogoUrl = _heroClearLogos.value[compositeKey]
            ))
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val resolvedTmdbId = directTmdbInt ?: tmdbLogoResolver.searchTmdbIdByTitle(
                    rawTitle = item.title,
                    mediaType = resolverMediaType
                )
                val extra = if (resolvedTmdbId != null && resolvedTmdbId > 0) {
                    tmdbLogoResolver.getExtraDetails(
                        tmdbId = resolvedTmdbId,
                        mediaType = resolverMediaType
                    )
                } else {
                    null
                }
                if (extra != null) {
                    val similarIds = extra.similar.map { it.tmdbId.toString() }.distinct()
                    val hideAdult = parentalState.value.isLocked
                    val catalogMatches = if (similarIds.isNotEmpty()) {
                        repository.mediaDao.findCatalogMatchesByTmdbIds(
                            tmdbIds = similarIds,
                            type = item.type,
                            hideAdult = hideAdult
                        ).associateBy { it.tmdbId.orEmpty() }
                    } else {
                        emptyMap()
                    }

                    val mappedSimilar = extra.similar
                        .map { sim ->
                            SimilarTitleUiItem(
                                tmdbId = sim.tmdbId,
                                title = sim.title,
                                posterUrl = sim.posterUrl,
                                rating = sim.rating,
                                year = sim.year,
                                catalogMatch = catalogMatches[sim.tmdbId.toString()]
                            )
                        }
                        .sortedBy { if (it.catalogMatch != null) 0 else 1 }

                    if (!extra.clearLogoUrl.isNullOrBlank()) {
                        _heroClearLogos.update { cur -> cur + (compositeKey to extra.clearLogoUrl) }
                    }

                    _tmdbDetailsCache.update { current ->
                        val base = if (current.size >= maxDetailsCacheSize) {
                            current.entries.drop(4).associate { it.key to it.value }
                        } else {
                            current
                        }
                        base + (compositeKey to TmdbDetailsUiState(
                            isLoading = false,
                            clearLogoUrl = extra.clearLogoUrl ?: _heroClearLogos.value[compositeKey],
                            cast = extra.cast,
                            similar = mappedSimilar
                        ))
                    }
                } else {
                    _tmdbDetailsCache.update { current ->
                        current + (compositeKey to TmdbDetailsUiState(
                            isLoading = false,
                            clearLogoUrl = _heroClearLogos.value[compositeKey]
                        ))
                    }
                }
            } catch (_: Throwable) {
                _tmdbDetailsCache.update { current ->
                    current + (compositeKey to TmdbDetailsUiState(
                        isLoading = false,
                        clearLogoUrl = _heroClearLogos.value[compositeKey]
                    ))
                }
            } finally {
                inFlightTmdbDetailKeys.remove(compositeKey)
            }
        }
    }

    /**
     * Libera caches em memória sob pressão de RAM (chamado pelo onTrimMemory / onLowMemory).
     */
    fun trimMemoryCaches(aggressive: Boolean = false) {
        _categoryPreviews.value = emptyMap()
        _epgNowNextMap.value = emptyMap()
        epgRepository.clearMemoryCaches()
        if (aggressive) {
            _seriesInfoCache.value = emptyMap()
            _vodInfoCache.value = emptyMap()
            _heroClearLogos.value = emptyMap()
            _tmdbDetailsCache.value = emptyMap()
        } else {
            if (_seriesInfoCache.value.size > 6) {
                _seriesInfoCache.value = _seriesInfoCache.value.entries.toList().takeLast(6).associate { it.key to it.value }
            }
            if (_vodInfoCache.value.size > 6) {
                _vodInfoCache.value = _vodInfoCache.value.entries.toList().takeLast(6).associate { it.key to it.value }
            }
            if (_heroClearLogos.value.size > 20) {
                _heroClearLogos.value = _heroClearLogos.value.entries.toList().takeLast(20).associate { it.key to it.value }
            }
        }
    }

    val epgSources: StateFlow<List<EpgSourceEntity>> = epgRepository.sourcesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val epgSyncState: StateFlow<EpgSyncUiState> = epgRepository.epgSyncState

    private val _epgTestResult = MutableStateFlow<EpgTestResult?>(null)
    val epgTestResult: StateFlow<EpgTestResult?> = _epgTestResult.asStateFlow()

    private val _epgNowNextMap = MutableStateFlow<Map<String, ChannelEpgNowNext>>(emptyMap())
    val epgNowNextMap: StateFlow<Map<String, ChannelEpgNowNext>> = _epgNowNextMap.asStateFlow()

    val syncSettingsState: StateFlow<CatalogSyncSettingsState> = syncManager.state
    val globalSyncBanner: StateFlow<GlobalSyncBannerState> = repository.globalSyncBanner

    private val centralApi = WebplayCentralApiService()

    val sessionState: StateFlow<WebplaySessionState> = sessionManager.state

    private val _authUiState = MutableStateFlow(AuthUiState())
    val authUiState: StateFlow<AuthUiState> = _authUiState.asStateFlow()

    private val _activationUiState = MutableStateFlow(ActivationUiState())
    val activationUiState: StateFlow<ActivationUiState> = _activationUiState.asStateFlow()

    private val apiService = IptvApiService()

    val parentalState = parentalManager.state

    private val _selectedServerId = MutableStateFlow<Long?>(null)
    private val _selectedMediaType = MutableStateFlow<MediaType?>(null)

    private val _categoryPreviews = MutableStateFlow(emptyMap<String, List<MediaItemEntity>>())
    val categoryPreviews = _categoryPreviews.asStateFlow()

    private val _categoryPageState = MutableStateFlow(CategoryPageUiState())
    val categoryPageState = _categoryPageState.asStateFlow()
    private val pageSize = 40

    /**
     * Fluxo Paging 3 conectado diretamente ao Room para reciclar janelas de memória
     * em categorias extensas sem acumular listas gigantes na RAM.
     */
    val categoryPagingFlow: Flow<PagingData<MediaItemEntity>> = combine(
        _categoryPageState.map {
            CategoryPagingKey(
                categoryName = it.categoryName,
                mediaType = it.mediaType,
                serverId = it.serverId,
                searchQuery = it.searchQuery,
                sortOrder = it.sortOrder
            )
        }.distinctUntilChanged(),
        parentalState.map { it.isLocked }.distinctUntilChanged()
    ) { key, hideAdult ->
        key to hideAdult
    }.flatMapLatest { (key, hideAdult) ->
        if (key.categoryName.isBlank()) {
            flowOf(PagingData.empty())
        } else {
            val normalized = IptvApiService.normalize(key.searchQuery)
            val pattern = if (normalized.isBlank()) "" else "%${normalized.replace(" ", "%")}%"
            Pager(
                config = PagingConfig(
                    pageSize = pageSize,
                    prefetchDistance = 12,
                    initialLoadSize = 60,
                    enablePlaceholders = false
                ),
                pagingSourceFactory = {
                    when (key.sortOrder) {
                        CategorySortOrder.ALPHA_ASC -> repository.mediaDao.pagingCategoryAsc(
                            key.categoryName, key.serverId, key.mediaType, pattern, hideAdult
                        )
                        CategorySortOrder.ALPHA_DESC -> repository.mediaDao.pagingCategoryDesc(
                            key.categoryName, key.serverId, key.mediaType, pattern, hideAdult
                        )
                        CategorySortOrder.RECENT -> repository.mediaDao.pagingCategoryRecent(
                            key.categoryName, key.serverId, key.mediaType, pattern, hideAdult
                        )
                        CategorySortOrder.TOP_RATED -> repository.mediaDao.pagingCategoryTopRated(
                            key.categoryName, key.serverId, key.mediaType, pattern, hideAdult
                        )
                    }
                }
            ).flow
        }
    }.cachedIn(viewModelScope)

    private val _searchQuery = MutableStateFlow("")
    private val _searchServerId = MutableStateFlow<Long?>(null)
    private val _searchMediaType = MutableStateFlow<MediaType?>(null)
    private val _searchCategory = MutableStateFlow<String?>(null)

    private val _favTypeFilter = MutableStateFlow<MediaType?>(null)
    private val _favSearchQuery = MutableStateFlow("")

    private val _seriesInfoCache = MutableStateFlow(emptyMap<String, SeriesInfoUiState>())
    val seriesInfoCache = _seriesInfoCache.asStateFlow()

    private val _vodInfoCache = MutableStateFlow(emptyMap<String, VodInfoUiState>())
    val vodInfoCache = _vodInfoCache.asStateFlow()

    val syncProgressMap = repository.syncProgressMap

    init {
        viewModelScope.launch(Dispatchers.IO) {
            // Migração automática de credenciais legadas em texto puro para AndroidKeyStore AES-256-GCM
            appContext?.applicationContext?.let { ctx ->
                secureCredentialsStore?.let { vault ->
                    val legacyPrefs = ctx.getSharedPreferences("webplay_ui_prefs", Context.MODE_PRIVATE)
                    vault.migrateFromLegacyPlaintextPrefs(legacyPrefs)
                    syncPrimaryServerSecretsToVault(vault)
                }
            }

            syncManager.ensureScheduledIfNeeded()
            // Adia tarefas secundárias para não competir com a abertura imediata do menu principal
            delay(1200L)
            repository.backfillClassificationIfNeeded()
            if (sessionManager.getToken() != null) {
                refreshCentralSessionAndServers(syncCatalog = false)
            }
            delay(1500L)
            syncEpgInBackgroundIfStale()
        }
        viewModelScope.launch {
            parentalState.map { it.isLocked }.distinctUntilChanged().collect {
                _categoryPreviews.value = emptyMap()
            }
        }
    }

    private suspend fun syncPrimaryServerSecretsToVault(vault: SecureCredentialsStore) {
        runCatching {
            val servers = repository.serverDao.getActiveServersSync()
            val primary = servers.firstOrNull()
            if (primary != null) {
                vault.putSecret(SecureCredentialsStore.KEY_SERVER_URL, primary.hostUrl)
                vault.putSecret(SecureCredentialsStore.KEY_USERNAME, primary.username)
                vault.putSecret(SecureCredentialsStore.KEY_PASSWORD, primary.password)
            }
        }
    }

    private data class SectionSnapshot(
        val totalCount: Int,
        val categories: List<CategoryCountItem>,
        val recent: List<MediaItemEntity>,
        val movies: List<MediaItemEntity>,
        val series: List<MediaItemEntity>
    )

    @Volatile private var cachedHomeCacheKey: Pair<Long?, Boolean>? = null
    @Volatile private var cachedHomeRecent: List<MediaItemEntity> = emptyList()
    @Volatile private var cachedHomeMovies: List<MediaItemEntity> = emptyList()
    @Volatile private var cachedHomeSeries: List<MediaItemEntity> = emptyList()
    private val sectionSnapshotCache = ConcurrentHashMap<String, SectionSnapshot>()

    val uiState: StateFlow<WebplayUiState> = combine(
        repository.serverDao.observeAllServers(),
        _selectedServerId,
        _selectedMediaType,
        parentalState.map { it.isLocked }.distinctUntilChanged()
    ) { servers, serverId, mediaType, hideAdult ->
        HomeQueryParams(servers, serverId, mediaType, hideAdult)
    }.flatMapLatest { params ->
        // Na aba Início (mediaType == null), conteúdos adultos permanecem sempre ocultos mesmo com PIN desbloqueado
        val effectiveHideAdult = params.hideAdult || params.mediaType == null
        val isLiveOnly = params.mediaType == MediaType.LIVE_CHANNEL
        val cacheKey = params.serverId to effectiveHideAdult
        val hasValidCache = cachedHomeCacheKey == cacheKey

        val snapKey = "${params.serverId}_${params.mediaType?.name}_$effectiveHideAdult"
        val prevSnap = sectionSnapshotCache[snapKey]

        fun deduplicateItems(items: List<MediaItemEntity>, limit: Int, preferPoster: Boolean = false): List<MediaItemEntity> {
            if (items.isEmpty()) return emptyList()
            val ordered = if (preferPoster) {
                items.sortedBy { if (!it.posterUrl.isNullOrBlank()) 0 else 1 }
            } else {
                items
            }
            val seen = HashSet<String>(limit * 2)
            val result = ArrayList<MediaItemEntity>(limit)
            for (it in ordered) {
                if (seen.add(contentGroupKey(it))) {
                    result.add(it)
                    if (result.size >= limit) break
                }
            }
            return result
        }

        val recentFlow = when {
            isLiveOnly -> flowOf(if (hasValidCache) cachedHomeRecent else emptyList())
            params.mediaType == null -> combine(
                repository.mediaDao.observeRecentItems(params.serverId, MediaType.MOVIE, 45, effectiveHideAdult)
                    .onStart { emit(emptyList()) },
                repository.mediaDao.observeRecentItems(params.serverId, MediaType.SERIES, 45, effectiveHideAdult)
                    .onStart { emit(emptyList()) }
            ) { recentMovies, recentSeries ->
                val mixed = mutableListOf<MediaItemEntity>()
                val seenKeys = HashSet<String>()
                val maxLen = maxOf(recentMovies.size, recentSeries.size)
                for (i in 0 until maxLen) {
                    if (i < recentMovies.size) {
                        val m = recentMovies[i]
                        if (seenKeys.add(contentGroupKey(m))) mixed.add(m)
                    }
                    if (i < recentSeries.size) {
                        val s = recentSeries[i]
                        if (seenKeys.add(contentGroupKey(s))) mixed.add(s)
                    }
                    if (mixed.size >= 20) break
                }
                mixed
            }
            else -> repository.mediaDao.observeRecentItems(params.serverId, params.mediaType, 50, effectiveHideAdult)
                .map { deduplicateItems(it, 20) }
        }.onStart { emit(prevSnap?.recent ?: if (hasValidCache) cachedHomeRecent else emptyList()) }

        val moviesFlow = (if (isLiveOnly || params.mediaType == MediaType.SERIES) {
            flowOf(if (hasValidCache) cachedHomeMovies else emptyList())
        } else {
            repository.mediaDao.observeFeaturedItems(params.serverId, MediaType.MOVIE, 60, effectiveHideAdult)
                .map { deduplicateItems(it, 20, preferPoster = true) }
        }).onStart { emit(prevSnap?.movies ?: if (hasValidCache) cachedHomeMovies else emptyList()) }

        val seriesFlow = (if (isLiveOnly || params.mediaType == MediaType.MOVIE) {
            flowOf(if (hasValidCache) cachedHomeSeries else emptyList())
        } else {
            repository.mediaDao.observeFeaturedItems(params.serverId, MediaType.SERIES, 80, effectiveHideAdult)
                .map { deduplicateItems(it, 40, preferPoster = true) }
        }).onStart { emit(prevSnap?.series ?: if (hasValidCache) cachedHomeSeries else emptyList()) }

        // Desacopla contagens pesadas do combine inicial: Home renderiza assim que Recentes/Destaques chegarem
        val totalCountFlow = repository.mediaDao
            .observeTotalCount(params.serverId, params.mediaType, effectiveHideAdult)
            .onStart { emit(prevSnap?.totalCount ?: 0) }
        val categoryCountsFlow = repository.mediaDao
            .observeCategoryCounts(params.serverId, params.mediaType, effectiveHideAdult)
            .onStart { emit(prevSnap?.categories ?: emptyList()) }

        combine(
            totalCountFlow,
            categoryCountsFlow,
            recentFlow,
            moviesFlow,
            seriesFlow
        ) { totalCount, categories, recent, movies, series ->
            val effectiveRecent = recent

            val recentGroupKeys = effectiveRecent.mapTo(HashSet()) { contentGroupKey(it) }
            val distinctFeaturedSeries = series
                .filter { contentGroupKey(it) !in recentGroupKeys }
                .take(20)
                .ifEmpty { series.take(20) }

            if (!isLiveOnly) {
                cachedHomeCacheKey = cacheKey
                if (params.mediaType == null) {
                    cachedHomeRecent = effectiveRecent
                }
                if (params.mediaType != MediaType.SERIES) {
                    cachedHomeMovies = movies
                }
                if (params.mediaType != MediaType.MOVIE) {
                    cachedHomeSeries = distinctFeaturedSeries
                }
            }
            if (categories.isNotEmpty() || effectiveRecent.isNotEmpty() || movies.isNotEmpty() || distinctFeaturedSeries.isNotEmpty()) {
                sectionSnapshotCache[snapKey] = SectionSnapshot(
                    totalCount = totalCount,
                    categories = categories,
                    recent = effectiveRecent,
                    movies = movies,
                    series = distinctFeaturedSeries
                )
            }
            WebplayUiState(
                servers = params.servers,
                selectedServerId = params.serverId,
                selectedMediaType = params.mediaType,
                totalCatalogCount = totalCount,
                categories = categories,
                recentItems = effectiveRecent,
                popularMovies = movies,
                featuredSeries = distinctFeaturedSeries
            )
        }.let { flow ->
            if (prevSnap != null) {
                flow.onStart {
                    emit(
                        WebplayUiState(
                            servers = uiState.value.servers,
                            selectedServerId = params.serverId,
                            selectedMediaType = params.mediaType,
                            totalCatalogCount = prevSnap.totalCount,
                            categories = prevSnap.categories,
                            recentItems = prevSnap.recent,
                            popularMovies = prevSnap.movies,
                            featuredSeries = prevSnap.series
                        )
                    )
                }
            } else {
                flow
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), WebplayUiState())

    val continueWatchingItems: StateFlow<List<ContinueWatchingUiModel>> = combine(
        repository.watchHistoryDao.observeContinueWatching(profileId = "default", limit = 25),
        repository.serverDao.observeAllServers(),
        parentalState
    ) { entries, allServers, _ ->
        val activeServerIds = allServers.filter { it.isActive }.map { it.id }.toSet()
        entries.mapNotNull { hist ->
            if (hist.isCompleted || hist.positionMs <= 0L) return@mapNotNull null
            if (hist.lastPlayedServerId !in activeServerIds) return@mapNotNull null
            resolveContinueWatchingModel(hist)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * Cards 16:9 agrupados por série com promoção automática para o próximo episódio
     * quando o episódio atual atinge >= 92% de conclusão.
     */
    val continueWatchingCards: StateFlow<List<ContinueWatchingCardModel>> = combine(
        repository.watchHistoryDao.observeAllHistory(profileId = "default", limit = 60),
        repository.serverDao.observeAllServers(),
        parentalState
    ) { entries, allServers, _ ->
        val activeServerIds = allServers.filter { it.isActive }.map { it.id }.toSet()
        val resolvedModels = entries.mapNotNull { hist ->
            if (hist.lastPlayedServerId !in activeServerIds) return@mapNotNull null
            resolveContinueWatchingModel(hist)
        }

        val records = resolvedModels.map { model ->
            val hist = model.history
            val media = model.mediaItem
            val isSeries = hist.mediaType == MediaType.SERIES ||
                (hist.seasonNumber != null && hist.episodeNumber != null)
            val thumb = media.posterUrl ?: hist.posterUrl

            WatchProgressRecord(
                streamId = hist.episodeId?.takeIf { it.isNotBlank() } ?: hist.contentGroupKey,
                title = media.title.ifBlank { hist.title.ifBlank { "Conteúdo" } },
                seriesId = if (isSeries) hist.contentGroupKey else null,
                seriesTitle = if (isSeries) (media.title.ifBlank { hist.title }) else null,
                seasonNumber = hist.seasonNumber,
                episodeNumber = hist.episodeNumber,
                episodeTitle = hist.episodeTitle,
                backdropUrl = thumb,
                posterUrl = thumb,
                positionMs = hist.positionMs,
                durationMs = hist.durationMs,
                updatedAtEpochMs = hist.updatedAt,
                nextEpisodeStreamId = hist.nextEpisodeId?.takeIf { it.isNotBlank() }
                    ?: hist.nextEpisodeStreamUrl?.takeIf { it.isNotBlank() },
                nextEpisodeSeason = hist.nextSeasonNumber,
                nextEpisodeNumber = hist.nextEpisodeNumber,
                nextEpisodeTitle = hist.nextEpisodeTitle,
                nextEpisodeBackdropUrl = thumb
            )
        }

        val cards = continueWatchingGrouper.buildCards(records, maxItems = 15)

        continueWatchingCardLookup.clear()
        resolvedModels.forEach { model ->
            val hist = model.history
            val isSeries = hist.mediaType == MediaType.SERIES ||
                (hist.seasonNumber != null && hist.episodeNumber != null)
            if (isSeries) {
                continueWatchingCardLookup["series_${hist.contentGroupKey.trim()}"] = model
            }
            val streamKey = hist.episodeId?.takeIf { it.isNotBlank() } ?: hist.contentGroupKey
            continueWatchingCardLookup["movie_$streamKey"] = model
        }

        cards
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun findContinueWatchingModelForCard(card: ContinueWatchingCardModel): ContinueWatchingUiModel? {
        return continueWatchingCardLookup[card.groupKey]
            ?: continueWatchingItems.value.firstOrNull {
                card.groupKey == "series_${it.history.contentGroupKey}" ||
                    card.groupKey == "movie_${it.history.contentGroupKey}" ||
                    card.targetStreamId == it.history.episodeId ||
                    card.targetStreamId == it.history.nextEpisodeId
            }
    }

    fun removeContinueWatchingCard(card: ContinueWatchingCardModel) {
        val matched = findContinueWatchingModelForCard(card)
        val keyToDelete = matched?.history?.contentGroupKey
            ?: card.groupKey.removePrefix("series_").removePrefix("movie_")
        removeFromContinueWatching(keyToDelete)
    }

    private suspend fun resolveContinueWatchingModel(hist: WatchHistoryEntity): ContinueWatchingUiModel? {
        val normalizedHistTitle = IptvApiService.normalize(hist.title)
        val parsedTmdbId = if (hist.contentGroupKey.startsWith("tmdb_")) {
            hist.contentGroupKey.substringAfterLast("_").takeIf { it.isNotBlank() }
        } else {
            null
        }
        val matchedCompositeId = repository.mediaDao.getItemByCompositeId(hist.contentGroupKey)?.compositeId
            ?: repository.mediaDao.getCompatibleSources(
                tmdbId = parsedTmdbId,
                normalizedTitle = normalizedHistTitle,
                type = hist.mediaType,
                preferredServerId = hist.lastPlayedServerId
            ).firstOrNull()?.firstOrNull()?.compositeId

        val resolvedMedia = (matchedCompositeId?.let { repository.mediaDao.getItemByCompositeId(it) })
            ?: MediaItemEntity(
                compositeId = hist.contentGroupKey,
                serverId = hist.lastPlayedServerId,
                remoteStreamId = hist.episodeId ?: hist.contentGroupKey.substringAfterLast("_"),
                title = hist.title.ifBlank { "Conteúdo" },
                normalizedTitle = normalizedHistTitle,
                tmdbId = parsedTmdbId,
                type = hist.mediaType,
                category = "",
                posterUrl = hist.posterUrl,
                streamUrl = hist.nextEpisodeStreamUrl ?: "",
                isAvailable = true,
                isAdult = ContentClassifier.isAdultContent(hist.title, "")
            )

        val isAdultEntry = resolvedMedia.isAdult || ContentClassifier.isAdultContent(resolvedMedia.title, resolvedMedia.category)
        if (isAdultEntry) return null
        return ContinueWatchingUiModel(history = hist, mediaItem = resolvedMedia)
    }

    val searchUiState: StateFlow<SearchUiState> = combine(
        _searchQuery.debounce(260),
        _searchServerId,
        _searchMediaType,
        _searchCategory,
        parentalState.map { it.isLocked }.distinctUntilChanged()
    ) { query, serverId, mediaType, category, hideAdult ->
        SearchQueryParams(query, serverId, mediaType, category, hideAdult)
    }.flatMapLatest { params ->
        val normalized = IptvApiService.normalize(params.query)
        val normalizedCat = params.category?.trim().orEmpty().lowercase(java.util.Locale.ROOT)
        if (normalized.isBlank() && normalizedCat.isBlank()) {
            flowOf(
                SearchUiState(
                    query = params.query,
                    selectedServerId = params.serverId,
                    selectedMediaType = params.mediaType,
                    selectedCategory = params.category,
                    results = emptyList(),
                    isSearching = false
                )
            )
        } else {
            val likePattern = if (normalized.isBlank()) "" else "%${normalized.replace(" ", "%")}%"
            val startsWithPattern = if (normalized.isBlank()) "" else "$normalized%"
            val categoryPattern = if (normalizedCat.isBlank()) "" else "%${normalizedCat.replace(" ", "%")}%"
            repository.mediaDao.globalSmartSearch(
                likePattern = likePattern,
                startsWithPattern = startsWithPattern,
                categoryPattern = categoryPattern,
                type = params.mediaType,
                serverId = params.serverId,
                hideAdult = params.hideAdult
            ).map { list ->
                SearchUiState(
                    query = params.query,
                    selectedServerId = params.serverId,
                    selectedMediaType = params.mediaType,
                    selectedCategory = params.category,
                    results = list,
                    isSearching = false
                )
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SearchUiState())

    val rawSearchQuery = _searchQuery.asStateFlow()

    val favoriteKeys: StateFlow<Set<String>> = repository.favoriteDao.observeAllFavoriteKeys()
        .map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val favoriteLiveChannels: StateFlow<List<FavoriteEntity>> =
        parentalState.map { it.isLocked }.distinctUntilChanged()
            .flatMapLatest { hideAdult ->
                repository.favoriteDao.observeFavorites(
                    hideAdult = hideAdult,
                    type = MediaType.LIVE_CHANNEL,
                    searchPattern = ""
                )
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favoritesUiState: StateFlow<FavoritesUiState> = combine(
        parentalState.map { it.isLocked }.distinctUntilChanged(),
        _favTypeFilter,
        _favSearchQuery.debounce(200)
    ) { hideAdult, type, query ->
        Triple(hideAdult, type, query)
    }.flatMapLatest { (hideAdult, type, query) ->
        val norm = IptvApiService.normalize(query)
        val pattern = if (norm.isBlank()) "" else "%${norm.replace(" ", "%")}%"
        repository.favoriteDao.observeFavorites(hideAdult, type, pattern).map { list ->
            FavoritesUiState(
                selectedType = type,
                searchQuery = query,
                items = list
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), FavoritesUiState())

    fun loginWithWebplay(login: String, password: String) {
        if (_authUiState.value.isLoading) return
        _authUiState.value = AuthUiState(isLoading = true, errorMessage = null)
        sessionManager.clearRevokedMessage()

        viewModelScope.launch {
            try {
                val res = centralApi.login(
                    login = login,
                    password = password,
                    deviceUid = sessionManager.getOrCreateDeviceUid(),
                    deviceName = sessionManager.getDeviceName(),
                    deviceType = sessionManager.getDeviceType(),
                    appVersion = sessionManager.getAppVersion()
                )
                sessionManager.saveSession(
                    token = res.token,
                    tokenExpiresAt = res.expiresAt,
                    deviceId = res.deviceId,
                    clientId = res.client.id,
                    clientName = res.client.name,
                    clientLogin = res.client.login,
                    clientStatus = res.client.status,
                    clientExpiresAt = res.client.expiresAt
                )
                secureCredentialsStore?.putSecret(SecureCredentialsStore.KEY_USERNAME, login)
                secureCredentialsStore?.putSecret(SecureCredentialsStore.KEY_PASSWORD, password)

                _authUiState.value = AuthUiState(isLoading = false, errorMessage = null)
                val count = repository.syncManagedServersFromCentral(res.servers, sessionManager, triggerCatalogSync = true, syncManager = syncManager)
                secureCredentialsStore?.let { syncPrimaryServerSecretsToVault(it) }
                sessionManager.setLastSyncMessage("$count servidor(es) sincronizado(s) com o painel.")
                syncEpgInBackgroundIfStale()
                _categoryPreviews.value = emptyMap()
            } catch (e: CentralApiException) {
                _authUiState.value = AuthUiState(isLoading = false, errorMessage = e.message)
            } catch (e: Throwable) {
                _authUiState.value = AuthUiState(isLoading = false, errorMessage = e.message ?: "Erro ao autenticar.")
            }
        }
    }

    fun requestActivationCode() {
        if (_activationUiState.value.isLoading) return
        _activationUiState.value = ActivationUiState(isLoading = true, status = "loading")
        sessionManager.clearRevokedMessage()

        viewModelScope.launch {
            try {
                val res = centralApi.requestActivationCode(
                    deviceUid = sessionManager.getOrCreateDeviceUid(),
                    deviceName = sessionManager.getDeviceName(),
                    deviceType = sessionManager.getDeviceType(),
                    appVersion = sessionManager.getAppVersion()
                )
                _activationUiState.value = ActivationUiState(
                    isLoading = false,
                    code = res.code,
                    status = res.status,
                    statusMessage = null,
                    errorMessage = null
                )
            } catch (e: CentralApiException) {
                _activationUiState.value = ActivationUiState(
                    isLoading = false,
                    status = "error",
                    errorMessage = e.message
                )
            } catch (e: Throwable) {
                _activationUiState.value = ActivationUiState(
                    isLoading = false,
                    status = "error",
                    errorMessage = e.message ?: "Não foi possível gerar código."
                )
            }
        }
    }

    fun pollActivationStatus() {
        val code = _activationUiState.value.code?.takeIf { it.isNotBlank() } ?: return
        viewModelScope.launch {
            try {
                val res = centralApi.checkActivationStatus(
                    code = code,
                    deviceUid = sessionManager.getOrCreateDeviceUid()
                )
                if (res.status == "activated" && res.auth != null) {
                    val auth = res.auth
                    sessionManager.saveSession(
                        token = auth.token,
                        tokenExpiresAt = auth.expiresAt,
                        deviceId = auth.deviceId,
                        clientId = auth.client.id,
                        clientName = auth.client.name,
                        clientLogin = auth.client.login,
                        clientStatus = auth.client.status,
                        clientExpiresAt = auth.client.expiresAt
                    )
                    _activationUiState.value = ActivationUiState()
                    val count = repository.syncManagedServersFromCentral(auth.servers, sessionManager, triggerCatalogSync = true, syncManager = syncManager)
                    secureCredentialsStore?.let { syncPrimaryServerSecretsToVault(it) }
                    sessionManager.setLastSyncMessage("$count servidor(es) ativado(s) pelo painel.")
                    syncEpgInBackgroundIfStale()
                    _categoryPreviews.value = emptyMap()
                } else if (res.status in setOf("expired", "cancelled", "used")) {
                    _activationUiState.update {
                        it.copy(
                            status = res.status,
                            statusMessage = res.message ?: "Código expirado ou cancelado. Gere um novo código."
                        )
                    }
                }
            } catch (e: CentralApiException) {
                if (e.httpCode == 404 || e.httpCode == 403) {
                    _activationUiState.update {
                        it.copy(status = "error", errorMessage = e.message)
                    }
                }
            } catch (_: Throwable) {
                // Erro temporário de rede durante polling
            }
        }
    }

    fun refreshCentralSessionAndServers(syncCatalog: Boolean = true) {
        val token = sessionManager.getToken() ?: return
        viewModelScope.launch {
            try {
                sessionManager.setLastSyncMessage("Sincronizando configurações com o painel...")
                val profile = centralApi.fetchClientProfile(token)
                sessionManager.updateClientProfile(
                    clientName = profile.name,
                    clientLogin = profile.login,
                    clientStatus = profile.status,
                    clientExpiresAt = profile.expiresAt
                )
                runCatching {
                    centralApi.registerDevice(
                        token = token,
                        deviceName = sessionManager.getDeviceName(),
                        deviceType = sessionManager.getDeviceType(),
                        appVersion = sessionManager.getAppVersion()
                    )
                }
                val remoteServers = centralApi.fetchClientServers(token)
                val count = repository.syncManagedServersFromCentral(
                    remoteServers = remoteServers,
                    sessionManager = sessionManager,
                    triggerCatalogSync = syncCatalog,
                    syncManager = syncManager
                )
                secureCredentialsStore?.let { syncPrimaryServerSecretsToVault(it) }
                sessionManager.setLastSyncMessage("Painel sincronizado ($count servidor(es) ativo(s)).")
                _categoryPreviews.value = emptyMap()
            } catch (e: CentralApiException) {
                if (e.isSessionInvalid) {
                    sessionManager.clearSession(revokedReason = e.message)
                } else {
                    sessionManager.setLastSyncMessage(e.message)
                }
            } catch (_: Throwable) {
                sessionManager.setLastSyncMessage("Modo offline — usando servidores locais salvos.")
            }
        }
    }

    fun logoutWebplay() {
        val token = sessionManager.getToken()
        viewModelScope.launch {
            if (!token.isNullOrBlank()) {
                centralApi.logout(token)
            }
            sessionManager.clearSession(revokedReason = null)
            secureCredentialsStore?.clearAll()
            _authUiState.value = AuthUiState()
            _activationUiState.value = ActivationUiState()
        }
    }

    fun setupParentalPin(
        pin: String,
        confirmPin: String,
        question: String,
        answer: String
    ): Result<Unit> {
        val result = parentalManager.setupPin(pin, confirmPin, question, answer)
        if (result.isSuccess) {
            secureCredentialsStore?.putSecret(SecureCredentialsStore.KEY_PARENTAL_PIN, pin)
        }
        return result
    }

    fun setParentalEnabled(enabled: Boolean, currentPin: String? = null): Result<Unit> =
        parentalManager.setEnabled(enabled, currentPin)

    fun changeParentalPin(currentPin: String, newPin: String, confirmNewPin: String): Result<Unit> {
        val result = parentalManager.changePin(currentPin, newPin, confirmNewPin)
        if (result.isSuccess) {
            secureCredentialsStore?.putSecret(SecureCredentialsStore.KEY_PARENTAL_PIN, newPin)
        }
        return result
    }

    fun resetParentalPinWithRecovery(answer: String, newPin: String, confirmNewPin: String): Result<Unit> {
        val result = parentalManager.resetPinWithRecovery(answer, newPin, confirmNewPin)
        if (result.isSuccess) {
            secureCredentialsStore?.putSecret(SecureCredentialsStore.KEY_PARENTAL_PIN, newPin)
        }
        return result
    }

    fun unlockParentalTemporarily(pin: String): Boolean = parentalManager.unlockTemporarily(pin)

    fun lockParentalNow() = parentalManager.lockNow()

    fun isItemAdultProtected(item: MediaItemEntity): Boolean {
        if (!parentalState.value.isLocked) return false
        if (item.type == MediaType.LIVE_CHANNEL && parentalManager.isChannelLocked(contentGroupKey(item))) {
            return true
        }
        return item.isAdult || ContentClassifier.isAdultContent(item.title, item.category)
    }

    fun isChannelIndividuallyLocked(item: MediaItemEntity): Boolean {
        return item.type == MediaType.LIVE_CHANNEL && parentalManager.isChannelLocked(contentGroupKey(item))
    }

    fun toggleChannelLock(item: MediaItemEntity): Boolean {
        if (item.type != MediaType.LIVE_CHANNEL) return false
        return parentalManager.toggleChannelLocked(contentGroupKey(item))
    }

    fun clearAllLockedChannels() {
        parentalManager.unlockAllChannels()
    }

    suspend fun getMediaItemById(compositeId: String): MediaItemEntity? {
        return repository.mediaDao.getItemByCompositeId(compositeId)
    }

    fun contentGroupKey(item: MediaItemEntity): String {
        return when {
            item.type == MediaType.LIVE_CHANNEL && item.logicalChannelKey.isNotBlank() ->
                "live_${item.logicalChannelKey}"
            !item.tmdbId.isNullOrBlank() ->
                "tmdb_${item.type.name}_${item.tmdbId}"
            else ->
                "title_${item.type.name}_${item.normalizedTitle}"
        }
    }

    fun toggleFavorite(item: MediaItemEntity) {
        viewModelScope.launch {
            val key = contentGroupKey(item)
            val existing = repository.favoriteDao.getFavoriteByKey(key)
            if (existing != null) {
                repository.favoriteDao.deleteByKey(key)
            } else {
                val displayTitle = if (item.type == MediaType.LIVE_CHANNEL && item.logicalChannelName.isNotBlank()) {
                    item.logicalChannelName
                } else {
                    item.title
                }
                val isAdult = item.isAdult || ContentClassifier.isAdultContent(item.title, item.category)
                repository.favoriteDao.upsertFavorite(
                    FavoriteEntity(
                        contentGroupKey = key,
                        representativeCompositeId = item.compositeId,
                        title = displayTitle,
                        normalizedTitle = IptvApiService.normalize(displayTitle),
                        type = item.type,
                        category = item.category,
                        posterUrl = item.posterUrl,
                        isAdult = isAdult,
                        logicalChannelKey = item.logicalChannelKey,
                        addedAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    fun removeFavorite(contentGroupKey: String) {
        viewModelScope.launch {
            repository.favoriteDao.deleteByKey(contentGroupKey)
        }
    }

    fun setFavoriteTypeFilter(type: MediaType?) {
        _favTypeFilter.value = type
    }

    fun setFavoriteSearchQuery(query: String) {
        _favSearchQuery.value = query
    }

    suspend fun resolveFavoriteToMediaItem(fav: FavoriteEntity): MediaItemEntity? {
        if (fav.type == MediaType.LIVE_CHANNEL && fav.logicalChannelKey.isNotBlank()) {
            val best = repository.mediaDao.getBestRepresentativeForChannel(fav.logicalChannelKey)
            if (best != null) return best
        }
        return repository.mediaDao.getItemByCompositeId(fav.representativeCompositeId)
    }

    /**
     * Resolve canais favoritos para seus melhores representantes ativos (com qualidade e EPG).
     * Quando serverIdFilter é informado, prioriza a variante daquele servidor se existir.
     */
    suspend fun resolveFavoriteChannelsToMediaItems(
        favorites: List<FavoriteEntity>,
        serverIdFilter: Long? = null
    ): List<MediaItemEntity> = withContext(Dispatchers.IO) {
        if (favorites.isEmpty()) return@withContext emptyList()
        val liveFavs = favorites.filter { it.type == MediaType.LIVE_CHANNEL }
        if (liveFavs.isEmpty()) return@withContext emptyList()

        liveFavs.mapNotNull { fav ->
            val best = if (fav.logicalChannelKey.isNotBlank()) {
                repository.mediaDao.getBestRepresentativeForChannel(fav.logicalChannelKey)
            } else {
                null
            }
            if (serverIdFilter == null) {
                best ?: repository.mediaDao.getItemByCompositeId(fav.representativeCompositeId)
            } else {
                when {
                    best != null && best.serverId == serverIdFilter -> best
                    fav.logicalChannelKey.isNotBlank() -> {
                        val serverSourceId = repository.mediaDao
                            .getChannelQualitySourcesSync(fav.logicalChannelKey)
                            .firstOrNull { it.serverId == serverIdFilter }
                            ?.compositeId
                        serverSourceId?.let { repository.mediaDao.getItemByCompositeId(it) }
                    }
                    else -> {
                        repository.mediaDao.getItemByCompositeId(fav.representativeCompositeId)
                            ?.takeIf { it.serverId == serverIdFilter }
                    }
                }
            }
        }.distinctBy { it.logicalChannelKey.ifBlank { it.compositeId } }
    }

    fun migrateLegacyFavoritesIfNeeded(context: Context) {
        viewModelScope.launch {
            val prefs = context.getSharedPreferences("webplay_ui_prefs", Context.MODE_PRIVATE)
            if (prefs.getBoolean("favorites_migrated_v3", false)) return@launch
            val legacyIds = prefs.getStringSet("my_list", emptySet())?.toList().orEmpty()
            if (legacyIds.isNotEmpty()) {
                val items = repository.mediaDao.getItemsByIds(legacyIds)
                items.forEach { toggleFavorite(it) }
            }
            prefs.edit().putBoolean("favorites_migrated_v3", true).apply()
        }
    }

    fun observeChannelQualities(item: MediaItemEntity): Flow<List<ContentSourceUiModel>> {
        if (item.type != MediaType.LIVE_CHANNEL || item.logicalChannelKey.isBlank()) {
            return observeCompatibleSources(item)
        }
        return repository.mediaDao.observeChannelQualitySources(item.logicalChannelKey)
    }

    suspend fun resolveBestChannelSource(item: MediaItemEntity): ContentSourceUiModel {
        if (item.type == MediaType.LIVE_CHANNEL && item.logicalChannelKey.isNotBlank()) {
            val sources = repository.mediaDao.getChannelQualitySourcesSync(item.logicalChannelKey)
            val best = sources.firstOrNull { it.isAvailable && it.connectionStatus == ConnectionStatus.ONLINE }
                ?: sources.firstOrNull { it.isAvailable }
                ?: sources.firstOrNull()
            if (best != null) return best
        }
        return buildDirectSource(item)
    }

    fun selectServerFilter(serverId: Long?) {
        _selectedServerId.value = serverId
        _categoryPreviews.value = emptyMap()
    }

    fun selectMediaTypeFilter(type: MediaType?) {
        if (_selectedMediaType.value == type) return
        _selectedMediaType.value = type
        _categoryPreviews.value = emptyMap()
    }

    private val categoryPreviewTimestamps = ConcurrentHashMap<String, Long>()
    private val categoryPreviewTtlMs = 10 * 60 * 1000L

    fun loadCategoryPreviewIfNeeded(category: String, serverId: Long?, type: MediaType?) {
        val hideAdult = parentalState.value.isLocked || type == null
        val key = "${category}_${serverId}_${type?.name}_$hideAdult"
        val now = System.currentTimeMillis()
        val cachedAt = categoryPreviewTimestamps[key]
        if (_categoryPreviews.value.containsKey(key) && cachedAt != null && (now - cachedAt) < categoryPreviewTtlMs) {
            return
        }
        viewModelScope.launch {
            val items = repository.mediaDao.getCategoryPreview(category, serverId, type, hideAdult, 20)
            categoryPreviewTimestamps[key] = System.currentTimeMillis()
            val current = _categoryPreviews.value
            val limit = maxOf(maxPreviewCacheSize, 24)
            val trimmed = if (current.size >= limit) {
                current.entries.drop((current.size - limit + 6).coerceAtLeast(1)).associate { it.key to it.value }
            } else {
                current
            }
            _categoryPreviews.value = trimmed + (key to items)
        }
    }

    fun openCategoryFullScreen(categoryName: String, serverId: Long?, mediaType: MediaType?) {
        _categoryPageState.value = CategoryPageUiState(
            categoryName = categoryName,
            mediaType = mediaType,
            serverId = serverId,
            searchQuery = "",
            sortOrder = CategorySortOrder.ALPHA_ASC,
            totalCount = 0,
            items = emptyList(),
            isLoading = true,
            hasMore = true
        )
        loadNextCategoryPage(reset = true)
    }

    fun updateCategorySearch(query: String) {
        _categoryPageState.update { it.copy(searchQuery = query) }
        loadNextCategoryPage(reset = true)
    }

    fun updateCategorySort(order: CategorySortOrder) {
        _categoryPageState.update { it.copy(sortOrder = order) }
        loadNextCategoryPage(reset = true)
    }

    fun updateCategoryServerFilter(serverId: Long?) {
        _categoryPageState.update { it.copy(serverId = serverId) }
        loadNextCategoryPage(reset = true)
    }

    fun loadNextCategoryPage(reset: Boolean = false) {
        val st = _categoryPageState.value
        if (st.categoryName.isBlank()) return
        if (!reset && (st.isLoading || !st.hasMore)) return

        val hideAdult = parentalState.value.isLocked
        val offset = if (reset) 0 else st.items.size
        _categoryPageState.update {
            it.copy(
                isLoading = true,
                items = if (reset) emptyList() else it.items
            )
        }

        viewModelScope.launch {
            val normalized = IptvApiService.normalize(st.searchQuery)
            val pattern = if (normalized.isBlank()) "" else "%${normalized.replace(" ", "%")}%"
            val total = if (reset) {
                repository.mediaDao.countCategoryItems(st.categoryName, st.serverId, st.mediaType, pattern, hideAdult)
            } else {
                st.totalCount
            }

            val page = when (st.sortOrder) {
                CategorySortOrder.ALPHA_ASC -> repository.mediaDao.getCategoryPageAsc(
                    st.categoryName, st.serverId, st.mediaType, pattern, hideAdult, pageSize, offset
                )
                CategorySortOrder.ALPHA_DESC -> repository.mediaDao.getCategoryPageDesc(
                    st.categoryName, st.serverId, st.mediaType, pattern, hideAdult, pageSize, offset
                )
                CategorySortOrder.RECENT -> repository.mediaDao.getCategoryPageRecent(
                    st.categoryName, st.serverId, st.mediaType, pattern, hideAdult, pageSize, offset
                )
                CategorySortOrder.TOP_RATED -> repository.mediaDao.getCategoryPageTopRated(
                    st.categoryName, st.serverId, st.mediaType, pattern, hideAdult, pageSize, offset
                )
            }

            val existing = if (reset) emptyList() else _categoryPageState.value.items
            val existingIds = existing.map { it.compositeId }.toHashSet()
            val merged = existing + page.filter { it.compositeId !in existingIds }

            _categoryPageState.update {
                it.copy(
                    totalCount = total,
                    items = merged,
                    isLoading = false,
                    hasMore = page.size >= pageSize && merged.size < total
                )
            }
        }
    }

    suspend fun loadLiveChannelsPage(serverId: Long?, category: String?, offset: Int, limit: Int = 40): List<MediaItemEntity> {
        val hideAdult = parentalState.value.isLocked
        return repository.mediaDao.getLiveChannelsPage(serverId, category, hideAdult, limit, offset)
    }

    suspend fun loadItemsByIds(ids: List<String>): List<MediaItemEntity> {
        if (ids.isEmpty()) return emptyList()
        val items = repository.mediaDao.getItemsByIds(ids)
        return if (parentalState.value.isLocked) {
            items.filterNot { it.isAdult || ContentClassifier.isAdultContent(it.title, it.category) }
        } else {
            items
        }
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

    fun selectSearchCategory(category: String?) {
        _searchCategory.value = category?.takeIf { it.isNotBlank() }
    }

    fun clearSearch() {
        _searchQuery.value = ""
        _searchCategory.value = null
    }

    fun loadVodInfo(serverId: Long, vodId: String, forceRefresh: Boolean = false) {
        val key = "${serverId}_${vodId}"
        val current = _vodInfoCache.value[key]
        if (!forceRefresh && (current?.isLoading == true || current?.data != null)) return

        val server = uiState.value.servers.find { it.id == serverId } ?: return
        _vodInfoCache.value = _vodInfoCache.value + (key to VodInfoUiState(isLoading = true))

        viewModelScope.launch {
            try {
                val rawResult = apiService.fetchVodInfo(server, vodId)
                val result = if (rawResult.synopsis.isNullOrBlank() || rawResult.hasCorruptedSynopsis) {
                    val tmdbInt = repository.mediaDao.getItemByCompositeId("${serverId}_vod_${vodId.trim()}")
                        ?.tmdbId
                        ?.trim()
                        ?.toIntOrNull()
                    val tmdbOverview = if (tmdbInt != null && tmdbInt > 0) {
                        tmdbLogoResolver.getOverviewPtBr(tmdbInt, TmdbLogoResolver.MediaType.MOVIE)
                    } else {
                        null
                    }
                    if (!tmdbOverview.isNullOrBlank()) {
                        rawResult.copy(synopsis = tmdbOverview, hasCorruptedSynopsis = false)
                    } else {
                        rawResult
                    }
                } else {
                    rawResult
                }
                val base = _vodInfoCache.value.let { m -> if (m.size >= maxDetailsCacheSize) m.entries.drop(4).associate { it.key to it.value } else m }
                _vodInfoCache.value = base + (
                    key to VodInfoUiState(isLoading = false, data = result, errorMessage = null)
                )
            } catch (e: Throwable) {
                _vodInfoCache.value = _vodInfoCache.value + (
                    key to VodInfoUiState(isLoading = false, data = null, errorMessage = e.message)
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
                val rawResult = apiService.fetchSeriesInfo(server, seriesId)
                val result = if (rawResult.synopsis.isNullOrBlank() || rawResult.hasCorruptedSynopsis) {
                    val tmdbInt = repository.mediaDao.getItemByCompositeId("${serverId}_ser_${seriesId.trim()}")
                        ?.tmdbId
                        ?.trim()
                        ?.toIntOrNull()
                    val tmdbOverview = if (tmdbInt != null && tmdbInt > 0) {
                        tmdbLogoResolver.getOverviewPtBr(tmdbInt, TmdbLogoResolver.MediaType.TV)
                    } else {
                        null
                    }
                    if (!tmdbOverview.isNullOrBlank()) {
                        rawResult.copy(synopsis = tmdbOverview, hasCorruptedSynopsis = false)
                    } else {
                        rawResult
                    }
                } else {
                    rawResult
                }
                val base = _seriesInfoCache.value.let { m -> if (m.size >= maxDetailsCacheSize) m.entries.drop(4).associate { it.key to it.value } else m }
                _seriesInfoCache.value = base + (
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
            streamUrl = item.streamUrl,
            qualityLabel = item.qualityLabel,
            qualityRank = item.qualityRank
        )
    }

    fun observeCompatibleSources(item: MediaItemEntity): Flow<List<ContentSourceUiModel>> {
        return repository.mediaDao.getCompatibleSources(
            tmdbId = item.tmdbId,
            normalizedTitle = item.normalizedTitle,
            type = item.type,
            preferredServerId = item.serverId
        ).map { sources ->
            val byServer = LinkedHashMap<Long, ContentSourceUiModel>()
            for (src in sources) {
                val existing = byServer[src.serverId]
                if (existing == null || src.compositeId == item.compositeId) {
                    byServer[src.serverId] = src
                }
            }
            byServer.values.toList()
        }
    }

    fun observeHistory(item: MediaItemEntity): Flow<WatchHistoryEntity?> {
        return repository.watchHistoryDao.observeHistory(contentGroupKey(item))
    }

    fun registerEpisodeContext(
        item: MediaItemEntity,
        seasonNumber: Int,
        episodeNumber: Int,
        episodeId: String,
        episodeTitle: String,
        streamUrl: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val key = contentGroupKey(item)
            val existing = repository.watchHistoryDao.getHistorySync(key)
            val nextEp = resolveNextEpisode(item, seasonNumber, episodeNumber)
            val isSameEpisode = existing?.seasonNumber == seasonNumber && existing.episodeNumber == episodeNumber

            repository.watchHistoryDao.upsertHistory(
                WatchHistoryEntity(
                    contentGroupKey = key,
                    profileId = existing?.profileId ?: "default",
                    mediaType = item.type,
                    title = item.title,
                    posterUrl = item.posterUrl ?: existing?.posterUrl,
                    lastPlayedServerId = item.serverId,
                    seasonNumber = seasonNumber,
                    episodeNumber = episodeNumber,
                    episodeId = episodeId,
                    episodeTitle = episodeTitle,
                    nextSeasonNumber = nextEp?.seasonNumber,
                    nextEpisodeNumber = nextEp?.episodeNumber,
                    nextEpisodeId = nextEp?.episodeId,
                    nextEpisodeTitle = nextEp?.title,
                    nextEpisodeStreamUrl = nextEp?.streamUrl ?: streamUrl,
                    positionMs = if (isSameEpisode && existing?.isCompleted != true) (existing?.positionMs ?: 0L) else 0L,
                    durationMs = if (isSameEpisode) (existing?.durationMs ?: 0L) else 0L,
                    isCompleted = false,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    fun saveProgress(item: MediaItemEntity, serverId: Long, positionMs: Long, durationMs: Long) {
        if (item.type == MediaType.LIVE_CHANNEL) return
        viewModelScope.launch(Dispatchers.IO) {
            val key = contentGroupKey(item)
            val safePos = positionMs.coerceAtLeast(0L)
            val safeDur = durationMs.coerceAtLeast(0L)
            val ratio = if (safeDur > 0L) safePos.toDouble() / safeDur.toDouble() else 0.0
            val completed = safeDur > 0L && ratio >= 0.95

            val existing = repository.watchHistoryDao.getHistorySync(key)
            val nextEp = if (
                item.type == MediaType.SERIES &&
                existing?.seasonNumber != null &&
                existing.episodeNumber != null
            ) {
                resolveNextEpisode(item, existing.seasonNumber, existing.episodeNumber)
            } else {
                null
            }

            repository.watchHistoryDao.upsertHistory(
                WatchHistoryEntity(
                    contentGroupKey = key,
                    profileId = existing?.profileId ?: "default",
                    mediaType = item.type,
                    title = item.title.ifBlank { existing?.title.orEmpty() },
                    posterUrl = item.posterUrl ?: existing?.posterUrl,
                    lastPlayedServerId = serverId,
                    seasonNumber = existing?.seasonNumber,
                    episodeNumber = existing?.episodeNumber,
                    episodeId = existing?.episodeId,
                    episodeTitle = existing?.episodeTitle,
                    nextSeasonNumber = nextEp?.seasonNumber ?: existing?.nextSeasonNumber,
                    nextEpisodeNumber = nextEp?.episodeNumber ?: existing?.nextEpisodeNumber,
                    nextEpisodeId = nextEp?.episodeId ?: existing?.nextEpisodeId,
                    nextEpisodeTitle = nextEp?.title ?: existing?.nextEpisodeTitle,
                    nextEpisodeStreamUrl = nextEp?.streamUrl ?: existing?.nextEpisodeStreamUrl,
                    positionMs = if (completed) safeDur else safePos,
                    durationMs = safeDur,
                    isCompleted = completed,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    private suspend fun resolveNextEpisode(
        item: MediaItemEntity,
        currentSeason: Int,
        currentEpisode: Int
    ): SeriesEpisodeItem? {
        val cacheKey = "${item.serverId}_${item.remoteStreamId}"
        val cached = _seriesInfoCache.value[cacheKey]?.data
            ?: runCatching {
                val server = repository.serverDao.getActiveServersSync().firstOrNull { it.id == item.serverId }
                if (server != null) apiService.fetchSeriesInfo(server, item.remoteStreamId) else null
            }.getOrNull()

        val seasons = cached?.seasons.orEmpty().sortedBy { it.seasonNumber }
        val sameSeasonNext = seasons.firstOrNull { it.seasonNumber == currentSeason }
            ?.episodes
            ?.sortedBy { it.episodeNumber }
            ?.firstOrNull { it.episodeNumber > currentEpisode }

        if (sameSeasonNext != null) return sameSeasonNext

        return seasons.firstOrNull { it.seasonNumber > currentSeason }
            ?.episodes
            ?.sortedBy { it.episodeNumber }
            ?.firstOrNull()
    }

    fun restartProgress(item: MediaItemEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.watchHistoryDao.restartHistoryItem(contentGroupKey(item))
        }
    }

    fun toggleWatched(item: MediaItemEntity, serverId: Long, markAsWatched: Boolean) {
        if (item.type == MediaType.LIVE_CHANNEL) return
        viewModelScope.launch(Dispatchers.IO) {
            val key = contentGroupKey(item)
            if (!markAsWatched) {
                repository.watchHistoryDao.deleteHistoryByKey(key)
            } else {
                val existing = repository.watchHistoryDao.getHistorySync(key)
                val safeDur = (existing?.durationMs ?: 0L).coerceAtLeast(1_000L)
                repository.watchHistoryDao.upsertHistory(
                    WatchHistoryEntity(
                        contentGroupKey = key,
                        profileId = existing?.profileId ?: "default",
                        mediaType = item.type,
                        title = item.title.ifBlank { existing?.title.orEmpty() },
                        posterUrl = item.posterUrl ?: existing?.posterUrl,
                        lastPlayedServerId = serverId,
                        seasonNumber = existing?.seasonNumber,
                        episodeNumber = existing?.episodeNumber,
                        episodeId = existing?.episodeId,
                        episodeTitle = existing?.episodeTitle,
                        nextSeasonNumber = existing?.nextSeasonNumber,
                        nextEpisodeNumber = existing?.nextEpisodeNumber,
                        nextEpisodeId = existing?.nextEpisodeId,
                        nextEpisodeTitle = existing?.nextEpisodeTitle,
                        nextEpisodeStreamUrl = existing?.nextEpisodeStreamUrl,
                        positionMs = safeDur,
                        durationMs = safeDur,
                        isCompleted = true,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    fun removeFromContinueWatching(contentGroupKey: String) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.watchHistoryDao.deleteHistoryByKey(contentGroupKey)
        }
    }

    // --- Métodos de EPG (Guia Eletrônico de Programação) ---

    fun testEpgSourceUrl(url: String) {
        viewModelScope.launch {
            _epgTestResult.value = EpgTestResult(false, "Testando conexão XMLTV...", 0L)
            _epgTestResult.value = epgRepository.testSourceUrl(url)
        }
    }

    fun clearEpgTestResult() {
        _epgTestResult.value = null
    }

    fun saveEpgSource(
        id: Long = 0L,
        name: String,
        url: String,
        serverId: Long?,
        syncAfterSave: Boolean = true
    ) {
        viewModelScope.launch {
            val savedId = epgRepository.addOrUpdateSource(
                id = id,
                name = name,
                url = url,
                serverId = serverId
            )
            if (syncAfterSave) {
                epgRepository.syncSingleSource(savedId)
            }
        }
    }

    fun deleteEpgSource(sourceId: Long) {
        viewModelScope.launch {
            epgRepository.deleteSource(sourceId)
            _epgNowNextMap.value = emptyMap()
        }
    }

    fun updateEpgAutoSyncFrequency(frequency: EpgSyncFrequency) {
        syncManager.setEpgFrequency(frequency)
    }

    fun syncEpgInBackgroundIfStale() {
        if (isPlaybackActive) return
        val epgFreq = syncManager.state.value.epgFrequency
        if (epgFreq == EpgSyncFrequency.MANUAL) return
        val intervalMs = (epgFreq.intervalHours ?: 12L) * 3600_000L

        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val activeServers = repository.serverDao.getActiveServersSync()
                for (srv in activeServers) {
                    runCatching { epgRepository.ensureServerAutoEpgSource(srv) }
                }
                val updated = epgRepository.syncAllEnabledSources(minIntervalMs = intervalMs)
                if (updated > 0) {
                    syncManager.recordEpgSyncCompleted()
                    _epgNowNextMap.value = emptyMap()
                }
            }
        }
    }

    fun syncSingleEpgSource(sourceId: Long) {
        viewModelScope.launch {
            if (epgRepository.syncSingleSource(sourceId)) {
                syncManager.recordEpgSyncCompleted()
            }
            _epgNowNextMap.value = emptyMap()
        }
    }

    fun syncAllEpgSources() {
        viewModelScope.launch {
            val updated = epgRepository.syncAllEnabledSources(minIntervalMs = 0L)
            if (updated > 0) {
                syncManager.recordEpgSyncCompleted()
            }
            _epgNowNextMap.value = emptyMap()
        }
    }

    fun registerServerAutoEpg(server: ServerEntity) {
        viewModelScope.launch {
            val id = epgRepository.ensureServerAutoEpgSource(server)
            if (id != null) {
                epgRepository.syncSingleSource(id)
                _epgNowNextMap.value = emptyMap()
            }
        }
    }

    fun loadEpgForChannels(channels: List<MediaItemEntity>) {
        if (channels.isEmpty()) return
        viewModelScope.launch {
            val resolved = epgRepository.getNowAndNextBatch(channels)
            val merged = _epgNowNextMap.value + resolved
            _epgNowNextMap.value = if (merged.size > maxEpgCacheSize) {
                merged.entries.toList().takeLast(maxEpgCacheSize).associate { it.key to it.value }
            } else {
                merged
            }
        }
    }

    suspend fun getChannelEpgNowNext(channel: MediaItemEntity): ChannelEpgNowNext {
        val result = epgRepository.getNowAndNext(channel)
        _epgNowNextMap.value = _epgNowNextMap.value + (channel.compositeId to result)
        return result
    }

    suspend fun loadGuideProgramsForChannels(
        channels: List<MediaItemEntity>,
        windowStartMs: Long,
        windowEndMs: Long
    ): Map<String, List<EpgProgramEntity>> {
        return epgRepository.getGuideProgramsForChannels(channels, windowStartMs, windowEndMs)
    }

    suspend fun getAvailableGuideDays(): Int {
        return epgRepository.getAvailableGuideHorizonDays()
    }

    fun updateAutoSyncFrequency(frequency: SyncFrequency) {
        syncManager.setFrequency(frequency)
    }

    fun updateSyncWifiOnly(wifiOnly: Boolean) {
        syncManager.setWifiOnly(wifiOnly)
    }

    fun dismissSyncBanner() {
        WebplaySyncBus.dismissBanner()
    }

    fun triggerManualFullSync() {
        if (WebplaySyncBus.hasAnyActiveSync()) return
        if (sessionManager.getToken() != null) {
            refreshCentralSessionAndServers(syncCatalog = true)
        } else {
            refreshAllActiveServers()
        }
    }

    fun refreshServer(server: ServerEntity) {
        if (WebplaySyncBus.isServerSyncing(server.id)) return
        viewModelScope.launch {
            repository.syncSingleServer(server, syncManager = syncManager)
            _categoryPreviews.value = emptyMap()
        }
    }

    fun refreshAllActiveServers() {
        if (WebplaySyncBus.hasAnyActiveSync()) return
        viewModelScope.launch {
            repository.syncAllActiveServers(syncManager = syncManager)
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
            secureCredentialsStore?.putSecret(SecureCredentialsStore.KEY_SERVER_URL, hostUrl)
            secureCredentialsStore?.putSecret(SecureCredentialsStore.KEY_USERNAME, username)
            secureCredentialsStore?.putSecret(SecureCredentialsStore.KEY_PASSWORD, password)
            repository.addServerAndSync(customName, hostUrl, username, password)
            _categoryPreviews.value = emptyMap()
        }
    }

    fun updateServer(
        server: ServerEntity,
        customName: String,
        hostUrl: String,
        username: String,
        password: String
    ) {
        viewModelScope.launch {
            secureCredentialsStore?.putSecret(SecureCredentialsStore.KEY_SERVER_URL, hostUrl)
            secureCredentialsStore?.putSecret(SecureCredentialsStore.KEY_USERNAME, username)
            secureCredentialsStore?.putSecret(SecureCredentialsStore.KEY_PASSWORD, password)
            repository.updateServerAndSync(server, customName, hostUrl, username, password)
            _categoryPreviews.value = emptyMap()
        }
    }

    fun deleteServer(server: ServerEntity) {
        viewModelScope.launch {
            repository.deleteServer(server.id)
            if (_selectedServerId.value == server.id) {
                _selectedServerId.value = null
            }
            if (_searchServerId.value == server.id) {
                _searchServerId.value = null
            }
            _categoryPreviews.value = emptyMap()
        }
    }

    private data class HomeQueryParams(
        val servers: List<ServerEntity>,
        val serverId: Long?,
        val mediaType: MediaType?,
        val hideAdult: Boolean
    )

    private data class SearchQueryParams(
        val query: String,
        val serverId: Long?,
        val mediaType: MediaType?,
        val category: String?,
        val hideAdult: Boolean
    )

    private data class CategoryPagingKey(
        val categoryName: String,
        val mediaType: MediaType?,
        val serverId: Long?,
        val searchQuery: String,
        val sortOrder: CategorySortOrder
    )

    companion object {
        const val KEY_TMDB_API_KEY = "tmdb_api_key"

        private fun resolveInitialTmdbApiKey(
            context: Context?,
            vault: SecureCredentialsStore?
        ): String {
            vault?.getSecret(KEY_TMDB_API_KEY)?.takeIf { it.isNotBlank() }?.let { return it }

            if (context != null) {
                // 1. Tenta BuildConfig.TMDB_API_KEY caso configurado no Gradle
                runCatching {
                    val buildConfigClass = Class.forName("${context.packageName}.BuildConfig")
                    val field = buildConfigClass.getField("TMDB_API_KEY")
                    (field.get(null) as? String)?.takeIf { it.isNotBlank() }
                }.getOrNull()?.let { return it }

                // 2. Leitura direta de R.string.tmdb_api_key (imune ao R8/ProGuard minify)
                runCatching {
                    context.getString(com.clica.webplay.R.string.tmdb_api_key).trim().takeIf { it.isNotBlank() }
                }.getOrNull()?.let { return it }
            }
            return ""
        }
    }
}

class WebplayViewModelFactory(
    private val repository: SourceRepository,
    private val parentalManager: ParentalControlManager,
    private val sessionManager: WebplaySessionManager,
    private val syncManager: CatalogSyncManager,
    private val epgRepository: EpgRepository,
    private val appContext: Context? = null
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        @Suppress("UNCHECKED_CAST")
        return WebplayMainViewModel(repository, parentalManager, sessionManager, syncManager, epgRepository, appContext) as T
    }
}
