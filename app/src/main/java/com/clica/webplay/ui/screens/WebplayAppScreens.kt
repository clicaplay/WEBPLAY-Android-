package com.clica.webplay.ui.screens

import android.app.Activity
import android.net.Uri
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.text.format.DateUtils
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.clica.webplay.data.util.DevicePerformanceProfile
import com.clica.webplay.data.util.PlaybackErrorCategory
import com.clica.webplay.data.util.WebplayPerfMonitor
import coil.request.ImageRequest
import com.clica.webplay.WebplayRemoteKeyDispatcher
import com.clica.webplay.data.local.*
import com.clica.webplay.data.remote.AppReleaseInfo
import com.clica.webplay.data.remote.AppUpdateManager
import com.clica.webplay.data.remote.SeriesEpisodeItem
import com.clica.webplay.data.remote.UpdateCheckResult
import com.clica.webplay.data.remote.SyncMediaPhase
import com.clica.webplay.data.repository.ChannelEpgNowNext
import com.clica.webplay.data.repository.EpgRepository
import com.clica.webplay.data.repository.GlobalSyncBannerState
import com.clica.webplay.data.repository.SyncProgressState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.paging.compose.collectAsLazyPagingItems
import com.clica.webplay.ui.components.WebplayDestination
import com.clica.webplay.ui.components.WebplayNavigationRail
import com.clica.webplay.ui.viewmodel.CategorySortOrder
import com.clica.webplay.ui.viewmodel.WebplayMainViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch



@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun WebplayRootApp(viewModel: WebplayMainViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by viewModel.uiState.collectAsState()
    val parentalState by viewModel.parentalState.collectAsState()
    val configuration = LocalConfiguration.current
    val isTvOrLargeScreen = configuration.screenWidthDp >= 600

    var currentSection by remember { mutableStateOf(NavSection.HOME) }
    var sectionFocusNonce by remember { mutableStateOf(0) }
    var homeTabFocusNonce by remember { mutableStateOf(1) }
    val homeNavFocusRequester = remember { FocusRequester() }
    var showSearchOverlay by remember { mutableStateOf(false) }
    var showMobileCategoriesDrawer by remember { mutableStateOf(false) }
    var activeCategoryName by remember { mutableStateOf<String?>(null) }
    var selectedLiveChannelCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var isLiveFavoritesFilterActive by rememberSaveable { mutableStateOf(false) }
    var selectedItem by remember { mutableStateOf<MediaItemEntity?>(null) }
    var activePlayback by remember { mutableStateOf<Triple<MediaItemEntity, ContentSourceUiModel, Long>?>(null) }
    var activePlaybackTitle by remember { mutableStateOf<String?>(null) }
    var pendingAdultItem by remember { mutableStateOf<MediaItemEntity?>(null) }
    var showExitDialog by remember { mutableStateOf(false) }
    var availableUpdate by remember { mutableStateOf<AppReleaseInfo?>(null) }
    var manualUpdateStatus by remember { mutableStateOf<String?>(null) }
    var isCheckingUpdate by remember { mutableStateOf(false) }

    // Verificação silenciosa de atualização após abertura (sem travar startup nem interromper player)
    LaunchedEffect(Unit) {
        delay(2_500L)
        if (activePlayback == null) {
            when (val res = AppUpdateManager.checkForUpdate(context, force = false)) {
                is UpdateCheckResult.Available -> {
                    if (activePlayback == null) availableUpdate = res.release
                }
                else -> Unit
            }
        }
    }
    val activity = remember(context) { context.findActivity() }

    BackHandler(enabled = true) {
        when {
            showExitDialog -> showExitDialog = false
            pendingAdultItem != null -> pendingAdultItem = null
            activePlayback != null -> {
                activePlayback = null
                activePlaybackTitle = null
            }
            selectedItem != null -> selectedItem = null
            showMobileCategoriesDrawer -> showMobileCategoriesDrawer = false
            showSearchOverlay -> showSearchOverlay = false
            activeCategoryName != null -> {
                activeCategoryName = null
                if (isTvOrLargeScreen && currentSection in setOf(NavSection.MOVIES, NavSection.SERIES)) {
                    sectionFocusNonce++
                }
            }
            currentSection == NavSection.CHANNELS && (selectedLiveChannelCategory != null || isLiveFavoritesFilterActive) -> {
                selectedLiveChannelCategory = null
                isLiveFavoritesFilterActive = false
            }
            currentSection != NavSection.HOME -> {
                currentSection = NavSection.HOME
                viewModel.selectMediaTypeFilter(null)
                homeTabFocusNonce++
            }
            else -> showExitDialog = true
        }
    }

    val uiPrefs = remember(context) {
        context.getSharedPreferences("webplay_ui_prefs", Context.MODE_PRIVATE)
    }
    var recentHistoryIds by remember {
        mutableStateOf(
            uiPrefs.getString("recent_history", "")
                ?.split("|")
                ?.filter { it.isNotBlank() }
                .orEmpty()
        )
    }

    LaunchedEffect(context) {
        viewModel.migrateLegacyFavoritesIfNeeded(context)
    }

    var autoPlayLastAttempted by rememberSaveable { mutableStateOf(false) }

    fun recordRecentHistory(compositeId: String) {
        val updated = (listOf(compositeId) + recentHistoryIds.filter { it != compositeId }).take(20)
        recentHistoryIds = updated
        uiPrefs.edit().putString("recent_history", updated.joinToString("|")).apply()
    }

    fun handleItemClick(item: MediaItemEntity) {
        if (viewModel.isItemAdultProtected(item)) {
            pendingAdultItem = item
            return
        }
        if (item.type == MediaType.LIVE_CHANNEL) {
            scope.launch {
                val bestSource = viewModel.resolveBestChannelSource(item)
                val displayTitle = item.logicalChannelName.ifBlank { item.title }
                recordRecentHistory(bestSource.compositeId)
                uiPrefs.edit().putString("last_live_channel_id", item.compositeId).apply()
                activePlaybackTitle = displayTitle
                activePlayback = Triple(item, bestSource, 0L)
            }
        } else {
            selectedItem = item
        }
    }

    // Abrir automaticamente o último canal ao vivo ao iniciar o app (quando ativado nos Ajustes)
    LaunchedEffect(autoPlayLastAttempted) {
        if (!autoPlayLastAttempted && activePlayback == null) {
            autoPlayLastAttempted = true
            val autoPlayEnabled = uiPrefs.getBoolean("auto_play_last_on_launch", false)
            val lastChannelId = uiPrefs.getString("last_live_channel_id", null)?.trim()
            if (autoPlayEnabled && !lastChannelId.isNullOrBlank()) {
                val lastChannel = viewModel.getMediaItemById(lastChannelId)
                if (lastChannel != null && lastChannel.type == MediaType.LIVE_CHANNEL) {
                    handleItemClick(lastChannel)
                }
            }
        }
    }

    when {
        activePlayback != null -> {
            val (item, initialSource, startMs) = activePlayback!!
            val compatibleSources by viewModel.observeChannelQualities(item).collectAsState(initial = emptyList())
            val favoriteKeys by viewModel.favoriteKeys.collectAsState()
            val seriesCache by viewModel.seriesInfoCache.collectAsState()
            val isFav = viewModel.contentGroupKey(item) in favoriteKeys

            val seriesInfoEntry = remember(item.compositeId, initialSource.serverId, item.remoteStreamId, seriesCache) {
                if (item.type != MediaType.SERIES) null
                else seriesCache["${initialSource.serverId}_${item.remoteStreamId}"]?.data
            }
            val orderedSeriesEpisodes = remember(seriesInfoEntry) {
                seriesInfoEntry?.seasons.orEmpty()
                    .sortedBy { it.seasonNumber }
                    .flatMap { season -> season.episodes.sortedBy { it.episodeNumber } }
            }
            var currentSeriesEpisode by remember(item.compositeId, initialSource.streamUrl, orderedSeriesEpisodes) {
                mutableStateOf(
                    orderedSeriesEpisodes.firstOrNull { it.streamUrl == initialSource.streamUrl }
                )
            }
            LaunchedEffect(orderedSeriesEpisodes, initialSource.streamUrl) {
                if (item.type == MediaType.SERIES && orderedSeriesEpisodes.isNotEmpty()) {
                    val matched = orderedSeriesEpisodes.firstOrNull { it.streamUrl == initialSource.streamUrl }
                    if (matched != null) {
                        currentSeriesEpisode = matched
                    }
                }
            }
            val nextSeriesEpisode = remember(item.type, orderedSeriesEpisodes, currentSeriesEpisode, initialSource.streamUrl) {
                if (item.type != MediaType.SERIES || orderedSeriesEpisodes.isEmpty()) null
                else {
                    val curEp = currentSeriesEpisode
                    val curIdx = if (curEp != null) {
                        orderedSeriesEpisodes.indexOfFirst {
                            it.seasonNumber == curEp.seasonNumber &&
                                it.episodeNumber == curEp.episodeNumber &&
                                it.streamUrl == curEp.streamUrl
                        }.takeIf { it >= 0 } ?: orderedSeriesEpisodes.indexOfFirst { it.streamUrl == curEp.streamUrl }
                    } else {
                        orderedSeriesEpisodes.indexOfFirst { it.streamUrl == initialSource.streamUrl }
                    }
                    if (curIdx >= 0) {
                        orderedSeriesEpisodes.drop(curIdx + 1).firstOrNull { nextCandidate ->
                            !(nextCandidate.seasonNumber == orderedSeriesEpisodes[curIdx].seasonNumber &&
                                nextCandidate.episodeNumber == orderedSeriesEpisodes[curIdx].episodeNumber)
                        }
                    } else {
                        null
                    }
                }
            }
            val nextEpLabel = nextSeriesEpisode?.let { ep ->
                val code = "T${ep.seasonNumber}E${ep.episodeNumber.toString().padStart(2, '0')}"
                if (ep.title.isNotBlank()) "$code • ${ep.title}" else code
            }

            WebplayPlayerScreen(
                viewModel = viewModel,
                servers = state.servers,
                selectedServerId = state.selectedServerId,
                mediaItem = item,
                displayTitle = activePlaybackTitle ?: item.logicalChannelName.ifBlank { item.title },
                initialSource = initialSource,
                compatibleSources = compatibleSources,
                startPositionMs = startMs,
                isFavorite = isFav,
                nextEpisodeLabel = nextEpLabel,
                onPlayNextEpisode = nextSeriesEpisode?.let { nextEp ->
                    {
                        currentSeriesEpisode = nextEp
                        viewModel.registerEpisodeContext(
                            item = item,
                            seasonNumber = nextEp.seasonNumber,
                            episodeNumber = nextEp.episodeNumber,
                            episodeId = nextEp.episodeId,
                            episodeTitle = nextEp.title,
                            streamUrl = nextEp.streamUrl
                        )
                        val epCode = "T${nextEp.seasonNumber}E${nextEp.episodeNumber.toString().padStart(2, '0')}"
                        activePlaybackTitle = "${item.title} • $epCode"
                        activePlayback = Triple(
                            item,
                            initialSource.copy(
                                streamUrl = nextEp.streamUrl,
                                qualityLabel = epCode
                            ),
                            0L
                        )
                    }
                },
                onSelectServer = viewModel::selectServerFilter,
                onSwitchChannel = { nextCh -> handleItemClick(nextCh) },
                onToggleFavorite = { viewModel.toggleFavorite(item) },
                onSaveProgress = { srvId, pos, dur -> viewModel.saveProgress(item, srvId, pos, dur) },
                onClose = {
                    activePlayback = null
                    activePlaybackTitle = null
                }
            )
        }
        selectedItem != null -> {
            val item = selectedItem!!
            val compatibleSources by viewModel.observeCompatibleSources(item).collectAsState(initial = emptyList())
            val history by viewModel.observeHistory(item).collectAsState(initial = null)
            val seriesCache by viewModel.seriesInfoCache.collectAsState()
            val vodCache by viewModel.vodInfoCache.collectAsState()
            val favoriteKeys by viewModel.favoriteKeys.collectAsState()
            val heroLogos by viewModel.heroClearLogos.collectAsState()
            val tmdbDetailsCache by viewModel.tmdbDetailsCache.collectAsState()
            val isFav = viewModel.contentGroupKey(item) in favoriteKeys
            MediaDetailsScreen(
                mediaItem = item,
                compatibleSources = compatibleSources,
                watchHistory = history,
                isInMyList = isFav,
                seriesInfoCache = seriesCache,
                vodInfoCache = vodCache,
                onLoadSeriesInfo = { srvId, serId, force -> viewModel.loadSeriesInfo(srvId, serId, force) },
                onLoadVodInfo = { srvId, vodId, force -> viewModel.loadVodInfo(srvId, vodId, force) },
                onToggleMyList = { viewModel.toggleFavorite(item) },
                onRegisterEpisode = { ep ->
                    viewModel.registerEpisodeContext(
                        item = item,
                        seasonNumber = ep.seasonNumber,
                        episodeNumber = ep.episodeNumber,
                        episodeId = ep.episodeId,
                        episodeTitle = ep.title,
                        streamUrl = ep.streamUrl
                    )
                },
                onPlayFromSource = { source, resumeMs, customTitle ->
                    if (activePlayback == null) {
                        if (viewModel.isItemAdultProtected(item)) {
                            pendingAdultItem = item
                        } else {
                            recordRecentHistory(item.compositeId)
                            activePlaybackTitle = customTitle ?: item.title
                            activePlayback = Triple(item, source, resumeMs)
                        }
                    }
                },
                onBack = { selectedItem = null },
                heroClearLogoUrl = heroLogos[item.compositeId],
                tmdbDetailsState = tmdbDetailsCache[item.compositeId],
                onLoadTmdbDetails = { viewModel.loadTmdbExtraDetails(item) },
                onToggleWatched = { srvId, watched -> viewModel.toggleWatched(item, srvId, watched) },
                onOpenSimilarItem = { similarMatch -> handleItemClick(similarMatch) }
            )
        }
        else -> {
            val mainContent: @Composable (Modifier) -> Unit = { contentModifier ->
                Box(modifier = contentModifier.background(BgDeepBlack)) {
                    if (showSearchOverlay) {
                        SmartSearchScreen(
                            viewModel = viewModel,
                            servers = state.servers,
                            onClose = { showSearchOverlay = false },
                            onSelectItem = { item ->
                                showSearchOverlay = false
                                handleItemClick(item)
                            }
                        )
                    } else {
                        when (currentSection) {
                            NavSection.GUIDE -> {
                                EpgGuideScreen(
                                    viewModel = viewModel,
                                    servers = state.servers,
                                    selectedServerId = state.selectedServerId,
                                    isOverlayMode = false,
                                    onSelectServer = viewModel::selectServerFilter,
                                    onPlayChannel = { ch -> handleItemClick(ch) },
                                    onBack = {
                                        currentSection = NavSection.HOME
                                        viewModel.selectMediaTypeFilter(null)
                                        homeTabFocusNonce++
                                    }
                                )
                            }
                            NavSection.SERVERS -> {
                                val syncMap by viewModel.syncProgressMap.collectAsState()
                                val sessionState by viewModel.sessionState.collectAsState()
                                val syncSettingsState by viewModel.syncSettingsState.collectAsState()
                                val epgSources by viewModel.epgSources.collectAsState()
                                val epgSyncState by viewModel.epgSyncState.collectAsState()
                                val epgTestResult by viewModel.epgTestResult.collectAsState()
                                ServersManagementScreen(
                                    servers = state.servers,
                                    syncProgressMap = syncMap,
                                    totalCatalogCount = state.totalCatalogCount,
                                    parentalState = parentalState,
                                    sessionState = sessionState,
                                    syncSettings = syncSettingsState,
                                    epgSources = epgSources,
                                    epgSyncState = epgSyncState,
                                    epgTestResult = epgTestResult,
                                    onSaveEpgSource = { id, name, url, srvId -> viewModel.saveEpgSource(id, name, url, srvId) },
                                    onDeleteEpgSource = viewModel::deleteEpgSource,
                                    onSyncEpgSource = viewModel::syncSingleEpgSource,
                                    onSyncAllEpg = viewModel::syncAllEpgSources,
                                    onTestEpgUrl = viewModel::testEpgSourceUrl,
                                    onClearEpgTest = viewModel::clearEpgTestResult,
                                    onAddAutoServerEpg = viewModel::registerServerAutoEpg,
                                    onSelectEpgFrequency = viewModel::updateEpgAutoSyncFrequency,
                                    onSelectSyncFrequency = viewModel::updateAutoSyncFrequency,
                                    onToggleSyncWifiOnly = viewModel::updateSyncWifiOnly,
                                    onTriggerManualSync = viewModel::triggerManualFullSync,
                                    onSyncCentralPanel = { viewModel.refreshCentralSessionAndServers(syncCatalog = true) },
                                    onLogoutAccount = { viewModel.logoutWebplay() },
                                    onAddServer = viewModel::addServer,
                                    onUpdateServer = viewModel::updateServer,
                                    onToggleActive = viewModel::toggleServerActive,
                                    onRefreshServer = viewModel::refreshServer,
                                    onRefreshAll = viewModel::refreshAllActiveServers,
                                    onDeleteServer = viewModel::deleteServer,
                                    onSetupParentalPin = viewModel::setupParentalPin,
                                    onSetParentalEnabled = viewModel::setParentalEnabled,
                                    onChangeParentalPin = viewModel::changeParentalPin,
                                    onResetParentalPin = viewModel::resetParentalPinWithRecovery,
                                    onUnlockParentalTemp = viewModel::unlockParentalTemporarily,
                                    onLockParentalNow = viewModel::lockParentalNow,
                                    isCheckingAppUpdate = isCheckingUpdate,
                                    appUpdateStatusMessage = manualUpdateStatus,
                                    onCheckAppUpdate = {
                                        if (!isCheckingUpdate) {
                                            isCheckingUpdate = true
                                            manualUpdateStatus = "Verificando atualizações..."
                                            scope.launch {
                                                when (val res = AppUpdateManager.checkForUpdate(context, force = true)) {
                                                    is UpdateCheckResult.Available -> {
                                                        manualUpdateStatus = "Nova versão v${res.release.versionName} disponível!"
                                                        availableUpdate = res.release
                                                    }
                                                    is UpdateCheckResult.UpToDate -> {
                                                        manualUpdateStatus = "WEBPLAY já está na versão mais recente (v${res.currentVersionName})."
                                                    }
                                                    is UpdateCheckResult.Error -> {
                                                        manualUpdateStatus = "Erro: ${res.message}"
                                                    }
                                                    UpdateCheckResult.Skipped -> {
                                                        manualUpdateStatus = null
                                                    }
                                                }
                                                isCheckingUpdate = false
                                            }
                                        }
                                    },
                                    onBack = {
                                        currentSection = NavSection.HOME
                                        viewModel.selectMediaTypeFilter(null)
                                        homeTabFocusNonce++
                                    }
                                )
                            }
                            NavSection.MY_LIST -> {
                                MyListScreen(
                                    viewModel = viewModel,
                                    onOpenItem = { item -> handleItemClick(item) },
                                    onBack = {
                                        currentSection = NavSection.HOME
                                        viewModel.selectMediaTypeFilter(null)
                                        homeTabFocusNonce++
                                    }
                                )
                            }
                            NavSection.CHANNELS -> {
                                val favoriteKeys by viewModel.favoriteKeys.collectAsState()
                                LiveChannelsScreen(
                                    viewModel = viewModel,
                                    servers = state.servers,
                                    selectedServerId = state.selectedServerId,
                                    favoriteKeys = favoriteKeys,
                                    selectedCategory = selectedLiveChannelCategory,
                                    isFavoritesFilterActive = isLiveFavoritesFilterActive,
                                    onSelectCategory = { selectedLiveChannelCategory = it },
                                    onSetFavoritesFilter = { isLiveFavoritesFilterActive = it },
                                    focusRequestNonce = sectionFocusNonce,
                                    onSelectServer = viewModel::selectServerFilter,
                                    onToggleFavorite = { viewModel.toggleFavorite(it) },
                                    onPlayChannel = { ch -> handleItemClick(ch) },
                                    onOpenGuide = {
                                        currentSection = NavSection.GUIDE
                                        viewModel.selectMediaTypeFilter(MediaType.LIVE_CHANNEL)
                                    },
                                    onOpenSearch = { showSearchOverlay = true },
                                    onBack = {
                                        currentSection = NavSection.HOME
                                        viewModel.selectMediaTypeFilter(null)
                                        homeTabFocusNonce++
                                    }
                                )
                            }
                            else -> {
                                val catPageState by viewModel.categoryPageState.collectAsState()
                                val categoryPagedItems = viewModel.categoryPagingFlow.collectAsLazyPagingItems()
                                if (activeCategoryName != null) {
                                    CategoryFullGridScreen(
                                        pageState = catPageState,
                                        servers = state.servers,
                                        onSearchChange = viewModel::updateCategorySearch,
                                        onSortChange = viewModel::updateCategorySort,
                                        onServerChange = viewModel::updateCategoryServerFilter,
                                        onLoadMore = { viewModel.loadNextCategoryPage(reset = false) },
                                        onSelectItem = { handleItemClick(it) },
                                        onBack = { activeCategoryName = null },
                                        pagedItems = categoryPagedItems
                                    )
                                } else {
                                    val continueWatchingItems by viewModel.continueWatchingItems.collectAsState()
                                    val continueWatchingCards by viewModel.continueWatchingCards.collectAsState()
                                    val heroClearLogos by viewModel.heroClearLogos.collectAsState()
                                    val previews by viewModel.categoryPreviews.collectAsState()
                                    val favoriteKeys by viewModel.favoriteKeys.collectAsState()
                                    val hasFixedSidebar = isTvOrLargeScreen &&
                                        currentSection in setOf(NavSection.MOVIES, NavSection.SERIES)
                                    StreamingHomeScreen(
                                        section = currentSection,
                                        focusRequestNonce = if (!hasFixedSidebar && currentSection in setOf(NavSection.MOVIES, NavSection.SERIES)) sectionFocusNonce else 0,
                                        servers = state.servers,
                                        selectedServerId = state.selectedServerId,
                                        selectedMediaType = state.selectedMediaType,
                                        categories = state.categories,
                                        categoryPreviews = previews,
                                        recentItems = state.recentItems,
                                        popularMovies = state.popularMovies,
                                        featuredSeries = state.featuredSeries,
                                        continueWatchingItems = continueWatchingItems,
                                        isItemFavorited = { viewModel.contentGroupKey(it) in favoriteKeys },
                                        hideAdult = parentalState.isLocked || currentSection == NavSection.HOME,
                                        onSelectServer = viewModel::selectServerFilter,
                                        onRequestCategoryPreview = { cat ->
                                            viewModel.loadCategoryPreviewIfNeeded(cat, state.selectedServerId, state.selectedMediaType)
                                        },
                                        onOpenCategoryAll = { catName ->
                                            activeCategoryName = catName
                                            viewModel.openCategoryFullScreen(catName, state.selectedServerId, state.selectedMediaType)
                                        },
                                        onToggleFavorite = { viewModel.toggleFavorite(it) },
                                        onContinueWatchingItem = { cw -> handleItemClick(cw.mediaItem) },
                                        onRestartWatchingItem = { item -> viewModel.restartProgress(item) },
                                        onRemoveContinueWatching = { key -> viewModel.removeFromContinueWatching(key) },
                                        onOpenItemDetails = { handleItemClick(it) },
                                        onOpenInfo = { selectedItem = it },
                                        onOpenSearch = { showSearchOverlay = true },
                                        onOpenServers = { currentSection = NavSection.SERVERS },
                                        onOpenGuide = {
                                            currentSection = NavSection.GUIDE
                                            viewModel.selectMediaTypeFilter(MediaType.LIVE_CHANNEL)
                                        },
                                        onOpenCategoriesDrawer = if (currentSection != NavSection.HOME && !isTvOrLargeScreen && state.categories.isNotEmpty()) {
                                            { showMobileCategoriesDrawer = true }
                                        } else null,
                                        onQuickPlay = { item -> handleItemClick(item) },
                                        continueWatchingCards = continueWatchingCards,
                                        heroClearLogos = heroClearLogos,
                                        onResolveHeroClearLogo = { item -> viewModel.resolveHeroClearLogo(item) },
                                        onContinueWatchingCardClick = { card ->
                                            viewModel.findContinueWatchingModelForCard(card)?.let { model ->
                                                handleItemClick(model.mediaItem)
                                            }
                                        },
                                        onRemoveContinueWatchingCard = { card ->
                                            viewModel.removeContinueWatchingCard(card)
                                        },
                                        showEmbeddedNavigationRail = false
                                    )
                                }
                            }
                        }
                    }

                    // Indicador visual isolado em subcomponente próprio (evita recompor a árvore inteira durante sync)
                    if (currentSection != NavSection.SERVERS) {
                        GlobalSyncBannerHost(
                            viewModel = viewModel,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 60.dp, start = 16.dp, end = 16.dp)
                        )
                    }
                }
            }

            val isCatalogSection = currentSection in setOf(NavSection.MOVIES, NavSection.SERIES)
            val expectedSectionMediaType = when (currentSection) {
                NavSection.MOVIES -> MediaType.MOVIE
                NavSection.SERIES -> MediaType.SERIES
                NavSection.CHANNELS, NavSection.GUIDE -> MediaType.LIVE_CHANNEL
                NavSection.HOME -> null
                else -> state.selectedMediaType
            }
            val isSectionDataSynced = !isCatalogSection || state.selectedMediaType == expectedSectionMediaType
            val sectionCategories = if (isSectionDataSynced) state.categories else emptyList()
            val showFixedCategorySidebar = isTvOrLargeScreen && isCatalogSection && !showSearchOverlay
            val sidebarDestaquesFocusRequester = remember { FocusRequester() }
            val railContentFocusRequester = remember { FocusRequester() }
            var lastHandledTvHomeFocusNonce by remember { mutableStateOf(0) }

            val categorySidebarTitle = when (currentSection) {
                NavSection.MOVIES -> "CATEGORIAS • FILMES"
                NavSection.SERIES -> "CATEGORIAS • SÉRIES"
                else -> "CATEGORIAS"
            }

            fun navigateToSection(sec: NavSection) {
                showSearchOverlay = false
                showMobileCategoriesDrawer = false
                activeCategoryName = null
                currentSection = sec
                if (isTvOrLargeScreen && sec in setOf(NavSection.MOVIES, NavSection.SERIES, NavSection.CHANNELS)) {
                    sectionFocusNonce++
                }
                when (sec) {
                    NavSection.MOVIES -> viewModel.selectMediaTypeFilter(MediaType.MOVIE)
                    NavSection.SERIES -> viewModel.selectMediaTypeFilter(MediaType.SERIES)
                    NavSection.CHANNELS, NavSection.GUIDE -> viewModel.selectMediaTypeFilter(MediaType.LIVE_CHANNEL)
                    NavSection.HOME -> viewModel.selectMediaTypeFilter(null)
                    else -> Unit
                }
            }

            LaunchedEffect(homeTabFocusNonce, currentSection, isTvOrLargeScreen) {
                if (isTvOrLargeScreen &&
                    homeTabFocusNonce > 0 &&
                    homeTabFocusNonce != lastHandledTvHomeFocusNonce &&
                    currentSection == NavSection.HOME
                ) {
                    delay(100L)
                    runCatching { homeNavFocusRequester.requestFocus() }
                    lastHandledTvHomeFocusNonce = homeTabFocusNonce
                }
            }

            if (isTvOrLargeScreen) {
                val railDestination = remember(currentSection) {
                    when (currentSection) {
                        NavSection.HOME -> WebplayDestination.HOME
                        NavSection.MOVIES -> WebplayDestination.MOVIES
                        NavSection.SERIES -> WebplayDestination.SERIES
                        NavSection.CHANNELS, NavSection.GUIDE -> WebplayDestination.LIVE_TV
                        NavSection.MY_LIST -> WebplayDestination.FAVORITES
                        NavSection.SERVERS -> WebplayDestination.SETTINGS
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(BgDeepBlack)
                ) {
                    if (!showSearchOverlay) {
                        WebplayNavigationRail(
                            currentDestination = railDestination,
                            onSelectDestination = { dest ->
                                when (dest) {
                                    WebplayDestination.SEARCH -> showSearchOverlay = true
                                    WebplayDestination.HOME -> navigateToSection(NavSection.HOME)
                                    WebplayDestination.LIVE_TV -> navigateToSection(NavSection.CHANNELS)
                                    WebplayDestination.MOVIES -> navigateToSection(NavSection.MOVIES)
                                    WebplayDestination.SERIES -> navigateToSection(NavSection.SERIES)
                                    WebplayDestination.FAVORITES -> navigateToSection(NavSection.MY_LIST)
                                    WebplayDestination.SETTINGS -> navigateToSection(NavSection.SERVERS)
                                }
                            },
                            contentFocusRequester = if (showFixedCategorySidebar) {
                                sidebarDestaquesFocusRequester
                            } else {
                                railContentFocusRequester
                            },
                            railFocusRequester = homeNavFocusRequester
                        )
                    }
                    if (showFixedCategorySidebar) {
                        LeftCategorySidebar(
                            sectionTitle = categorySidebarTitle,
                            categories = sectionCategories,
                            activeCategoryName = activeCategoryName,
                            onSelectAll = { activeCategoryName = null },
                            onSelectCategory = { catName ->
                                activeCategoryName = catName
                                viewModel.openCategoryFullScreen(catName, state.selectedServerId, state.selectedMediaType)
                            },
                            destaquesFocusRequester = sidebarDestaquesFocusRequester,
                            focusRequestNonce = sectionFocusNonce,
                            modifier = Modifier.width(214.dp)
                        )
                    }
                    mainContent(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .focusRequester(railContentFocusRequester)
                    )
                }
            } else {
                Scaffold(
                    containerColor = BgDeepBlack,
                    bottomBar = {
                        if (!showSearchOverlay) {
                            WebplayBottomBar(
                                currentSection = currentSection,
                                isLargeScreen = false,
                                homeNavFocusRequester = homeNavFocusRequester,
                                homeTabFocusNonce = homeTabFocusNonce,
                                onSelectSection = { navigateToSection(it) },
                                onOpenSearch = { showSearchOverlay = true }
                            )
                        }
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .background(BgDeepBlack)
                    ) {
                        mainContent(Modifier.fillMaxSize())

                        // Gaveta lateral esquerda recolhível para Categorias em celulares (modo retrato)
                        if (showMobileCategoriesDrawer && isCatalogSection && sectionCategories.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.65f))
                                    .clickable { showMobileCategoriesDrawer = false }
                            ) {
                                LeftCategorySidebar(
                                    sectionTitle = categorySidebarTitle,
                                    categories = sectionCategories,
                                    activeCategoryName = activeCategoryName,
                                    onSelectAll = {
                                        activeCategoryName = null
                                        showMobileCategoriesDrawer = false
                                    },
                                    onSelectCategory = { catName ->
                                        activeCategoryName = catName
                                        showMobileCategoriesDrawer = false
                                        viewModel.openCategoryFullScreen(catName, state.selectedServerId, state.selectedMediaType)
                                    },
                                    modifier = Modifier
                                        .width(250.dp)
                                        .align(Alignment.CenterStart)
                                        .clickable(enabled = false) {}
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (pendingAdultItem != null) {
        val targetAdult = pendingAdultItem!!
        AdultPinUnlockDialog(
            parentalState = parentalState,
            onDismiss = { pendingAdultItem = null },
            onUnlockSuccess = { pin ->
                if (viewModel.unlockParentalTemporarily(pin)) {
                    pendingAdultItem = null
                    if (targetAdult.type == MediaType.LIVE_CHANNEL) {
                        scope.launch {
                            val bestSource = viewModel.resolveBestChannelSource(targetAdult)
                            val displayTitle = targetAdult.logicalChannelName.ifBlank { targetAdult.title }
                            recordRecentHistory(bestSource.compositeId)
                            uiPrefs.edit().putString("last_live_channel_id", targetAdult.compositeId).apply()
                            activePlaybackTitle = displayTitle
                            activePlayback = Triple(targetAdult, bestSource, 0L)
                        }
                    } else {
                        selectedItem = targetAdult
                    }
                    true
                } else {
                    false
                }
            }
        )
    }

    if (availableUpdate != null && activePlayback == null) {
        AppUpdateDialog(
            release = availableUpdate!!,
            onDismiss = { availableUpdate = null }
        )
    }

    if (showExitDialog) {
        val cancelInteraction = remember { MutableInteractionSource() }
        val isCancelFocused by cancelInteraction.collectIsFocusedAsState()
        val cancelScale by animateFloatAsState(if (isCancelFocused) 1.08f else 1f, tween(130), label = "exitCancelScale")

        val exitInteraction = remember { MutableInteractionSource() }
        val isExitFocused by exitInteraction.collectIsFocusedAsState()
        val exitScale by animateFloatAsState(if (isExitFocused) 1.08f else 1f, tween(130), label = "exitConfirmScale")

        AlertDialog(
            onDismissRequest = { showExitDialog = false },
            containerColor = BgGraphite,
            title = {
                Text(
                    text = "Sair do WEBPLAY",
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Deseja encerrar o aplicativo agora?",
                    color = TextSecondary
                )
            },
            confirmButton = {
                Surface(
                    onClick = {
                        showExitDialog = false
                        activity?.finishAffinity()
                    },
                    interactionSource = exitInteraction,
                    color = if (isExitFocused) Color.White else AccentRed,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(
                        width = if (isExitFocused) 3.dp else 1.5.dp,
                        color = if (isExitFocused) AccentRed else Color.White.copy(alpha = 0.7f)
                    ),
                    modifier = Modifier.scale(exitScale)
                ) {
                    Text(
                        text = "Sair",
                        color = if (isExitFocused) AccentRed else Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                    )
                }
            },
            dismissButton = {
                Surface(
                    onClick = { showExitDialog = false },
                    interactionSource = cancelInteraction,
                    color = if (isCancelFocused) Color.White else BgGraphiteLight,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(
                        width = if (isCancelFocused) 3.dp else 1.dp,
                        color = if (isCancelFocused) AccentRed else BorderSubtle
                    ),
                    modifier = Modifier.scale(cancelScale)
                ) {
                    Text(
                        text = "Cancelar",
                        color = if (isCancelFocused) AccentRed else Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                    )
                }
            }
        )
    }
}

@Composable
private fun AdultPinUnlockDialog(
    parentalState: ParentalControlState,
    onDismiss: () -> Unit,
    onUnlockSuccess: (String) -> Boolean
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val initialFocusRequester = remember { FocusRequester() }
    var pinInput by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    fun closeDialog() {
        keyboardController?.hide()
        onDismiss()
    }

    BackHandler(enabled = true) { closeDialog() }

    LaunchedEffect(Unit) {
        delay(80L)
        runCatching { initialFocusRequester.requestFocus() }
    }

    DisposableEffect(Unit) {
        WebplayRemoteKeyDispatcher.setHandler { ev ->
            if (ev.keyCode == AndroidKeyEvent.KEYCODE_BACK || ev.keyCode == AndroidKeyEvent.KEYCODE_ESCAPE) {
                if (ev.action == AndroidKeyEvent.ACTION_DOWN && ev.repeatCount == 0) {
                    closeDialog()
                }
                true
            } else {
                false
            }
        }
        onDispose {
            WebplayRemoteKeyDispatcher.setHandler(null)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.85f))
            .pointerInput(Unit) {
                detectTapGestures(onTap = { closeDialog() })
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = BgGraphite,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.5.dp, BorderSubtle),
            shadowElevation = 16.dp,
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 460.dp)
                .pointerInput(Unit) {
                    detectTapGestures(onTap = {})
                }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Bloqueio Parental",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    ParentalFocusActionButton(
                        text = "Fechar",
                        isPrimary = false,
                        onClick = { closeDialog() }
                    )
                }

                Text(
                    text = if (parentalState.hasPin) {
                        "Digite o PIN parental para desbloquear o conteúdo."
                    } else {
                        "Conteúdo protegido. Configure um PIN na aba Servidores para gerenciar o bloqueio."
                    },
                    color = TextSecondary,
                    fontSize = 13.sp
                )

                OutlinedTextField(
                    value = pinInput,
                    onValueChange = {
                        pinInput = it
                        errorMsg = null
                    },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    label = { Text("PIN", color = TextSecondary) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentRed,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(initialFocusRequester)
                )

                if (errorMsg != null) {
                    Text(errorMsg!!, color = StatusOffline, fontSize = 12.sp)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ParentalFocusActionButton(
                        text = "Cancelar",
                        isPrimary = false,
                        onClick = { closeDialog() }
                    )
                    ParentalFocusActionButton(
                        text = "Desbloquear",
                        isPrimary = true,
                        onClick = {
                            keyboardController?.hide()
                            if (!onUnlockSuccess(pinInput.trim())) {
                                errorMsg = "PIN inválido."
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
internal fun ParentalControlSettingsDialog(
    parentalState: ParentalControlState,
    onDismiss: () -> Unit,
    onSetupPin: (String, String, String, String) -> Result<Unit>,
    onSetEnabled: (Boolean, String?) -> Result<Unit>,
    onChangePin: (String, String, String) -> Result<Unit>,
    onResetPin: (String, String, String) -> Result<Unit>,
    onUnlockTemp: (String) -> Boolean,
    onLockNow: () -> Unit
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val configuration = LocalConfiguration.current
    val isLargeScreen = configuration.screenWidthDp >= 600

    val pinFocus = remember { FocusRequester() }
    val confirmFocus = remember { FocusRequester() }
    val currentPinFocus = remember { FocusRequester() }
    val questionFocus = remember { FocusRequester() }
    val answerFocus = remember { FocusRequester() }
    val closeBtnFocus = remember { FocusRequester() }
    val primaryBtnFocus = remember { FocusRequester() }

    var mode by remember { mutableStateOf(if (parentalState.hasPin) "MANAGE" else "SETUP") }
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var currentPin by remember { mutableStateOf("") }
    var question by remember { mutableStateOf(parentalState.securityQuestion.orEmpty()) }
    var answer by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    fun closeDialog() {
        keyboardController?.hide()
        onDismiss()
    }

    fun submitPrimaryAction() {
        keyboardController?.hide()
        when (mode) {
            "SETUP" -> {
                val res = onSetupPin(pin.trim(), confirmPin.trim(), question.trim(), answer.trim())
                feedback = res.exceptionOrNull()?.message ?: "PIN configurado com sucesso."
                isError = res.isFailure
                if (res.isSuccess) mode = "MANAGE"
            }
            "CHANGE" -> {
                val res = onChangePin(currentPin.trim(), pin.trim(), confirmPin.trim())
                feedback = res.exceptionOrNull()?.message ?: "PIN alterado com sucesso."
                isError = res.isFailure
                if (res.isSuccess) {
                    currentPin = ""
                    pin = ""
                    confirmPin = ""
                    mode = "MANAGE"
                }
            }
            "RESET" -> {
                val res = onResetPin(answer.trim(), pin.trim(), confirmPin.trim())
                feedback = res.exceptionOrNull()?.message ?: "PIN redefinido com sucesso."
                isError = res.isFailure
                if (res.isSuccess) mode = "MANAGE"
            }
            else -> closeDialog()
        }
    }

    BackHandler(enabled = true) { closeDialog() }

    LaunchedEffect(mode) {
        delay(80L)
        runCatching {
            when (mode) {
                "SETUP" -> pinFocus.requestFocus()
                "CHANGE" -> currentPinFocus.requestFocus()
                "RESET" -> answerFocus.requestFocus()
                else -> if (parentalState.isLocked) pinFocus.requestFocus() else closeBtnFocus.requestFocus()
            }
        }
    }

    DisposableEffect(Unit) {
        WebplayRemoteKeyDispatcher.setHandler { ev ->
            if (ev.keyCode == AndroidKeyEvent.KEYCODE_BACK || ev.keyCode == AndroidKeyEvent.KEYCODE_ESCAPE) {
                if (ev.action == AndroidKeyEvent.ACTION_DOWN && ev.repeatCount == 0) {
                    closeDialog()
                }
                true
            } else {
                false
            }
        }
        onDispose {
            WebplayRemoteKeyDispatcher.setHandler(null)
        }
    }

    fun Modifier.dpadFieldNav(
        upTarget: FocusRequester? = null,
        downTarget: FocusRequester? = null
    ): Modifier = this.onPreviewKeyEvent { keyEvent ->
        if (keyEvent.type == KeyEventType.KeyDown) {
            when {
                keyEvent.key == Key.DirectionDown && downTarget != null -> {
                    keyboardController?.hide()
                    runCatching { downTarget.requestFocus() }
                    true
                }
                keyEvent.key == Key.DirectionUp && upTarget != null -> {
                    keyboardController?.hide()
                    runCatching { upTarget.requestFocus() }
                    true
                }
                else -> false
            }
        } else {
            false
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = AccentRed,
        unfocusedBorderColor = BorderSubtle,
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.85f))
            .pointerInput(Unit) {
                detectTapGestures(onTap = { closeDialog() })
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = BgGraphite,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.5.dp, BorderSubtle),
            shadowElevation = 16.dp,
            modifier = Modifier
                .fillMaxWidth(if (isLargeScreen) 0.88f else 0.94f)
                .widthIn(max = if (isLargeScreen) 640.dp else 460.dp)
                .pointerInput(Unit) {
                    detectTapGestures(onTap = {})
                }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Controle Parental",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )

                if (parentalState.hasPin) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PremiumFilterPill(
                            text = "Status",
                            selected = mode == "MANAGE",
                            onClick = { mode = "MANAGE"; feedback = null }
                        )
                        PremiumFilterPill(
                            text = "Alterar PIN",
                            selected = mode == "CHANGE",
                            onClick = { mode = "CHANGE"; feedback = null }
                        )
                        if (parentalState.securityQuestion.isNotBlank()) {
                            PremiumFilterPill(
                                text = "Recuperar",
                                selected = mode == "RESET",
                                onClick = { mode = "RESET"; feedback = null }
                            )
                        }
                    }
                }

                when (mode) {
                    "SETUP" -> {
                        if (isLargeScreen) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = pin,
                                    onValueChange = { pin = it; feedback = null },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.NumberPassword,
                                        imeAction = ImeAction.Next
                                    ),
                                    keyboardActions = KeyboardActions(onNext = {
                                        runCatching { confirmFocus.requestFocus() }
                                    }),
                                    label = { Text("Novo PIN (4+ dígitos)", color = TextSecondary, fontSize = 12.sp) },
                                    colors = fieldColors,
                                    modifier = Modifier
                                        .weight(1f)
                                        .focusRequester(pinFocus)
                                        .dpadFieldNav(downTarget = questionFocus)
                                )
                                OutlinedTextField(
                                    value = confirmPin,
                                    onValueChange = { confirmPin = it; feedback = null },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.NumberPassword,
                                        imeAction = ImeAction.Next
                                    ),
                                    keyboardActions = KeyboardActions(onNext = {
                                        runCatching { questionFocus.requestFocus() }
                                    }),
                                    label = { Text("Confirmar PIN", color = TextSecondary, fontSize = 12.sp) },
                                    colors = fieldColors,
                                    modifier = Modifier
                                        .weight(1f)
                                        .focusRequester(confirmFocus)
                                        .dpadFieldNav(downTarget = answerFocus)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = question,
                                    onValueChange = { question = it; feedback = null },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                    keyboardActions = KeyboardActions(onNext = {
                                        runCatching { answerFocus.requestFocus() }
                                    }),
                                    label = { Text("Pergunta de recuperação", color = TextSecondary, fontSize = 12.sp) },
                                    colors = fieldColors,
                                    modifier = Modifier
                                        .weight(1f)
                                        .focusRequester(questionFocus)
                                        .dpadFieldNav(upTarget = pinFocus, downTarget = closeBtnFocus)
                                )
                                OutlinedTextField(
                                    value = answer,
                                    onValueChange = { answer = it; feedback = null },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(onDone = {
                                        keyboardController?.hide()
                                        runCatching { primaryBtnFocus.requestFocus() }
                                    }),
                                    label = { Text("Resposta secreta", color = TextSecondary, fontSize = 12.sp) },
                                    colors = fieldColors,
                                    modifier = Modifier
                                        .weight(1f)
                                        .focusRequester(answerFocus)
                                        .dpadFieldNav(upTarget = confirmFocus, downTarget = primaryBtnFocus)
                                )
                            }
                        } else {
                            OutlinedTextField(
                                value = pin,
                                onValueChange = { pin = it; feedback = null },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.NumberPassword,
                                    imeAction = ImeAction.Next
                                ),
                                keyboardActions = KeyboardActions(onNext = {
                                    runCatching { confirmFocus.requestFocus() }
                                }),
                                label = { Text("Novo PIN (4+ dígitos)", color = TextSecondary) },
                                colors = fieldColors,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(pinFocus)
                                    .dpadFieldNav(downTarget = confirmFocus)
                            )
                            OutlinedTextField(
                                value = confirmPin,
                                onValueChange = { confirmPin = it; feedback = null },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.NumberPassword,
                                    imeAction = ImeAction.Next
                                ),
                                keyboardActions = KeyboardActions(onNext = {
                                    runCatching { questionFocus.requestFocus() }
                                }),
                                label = { Text("Confirmar PIN", color = TextSecondary) },
                                colors = fieldColors,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(confirmFocus)
                                    .dpadFieldNav(upTarget = pinFocus, downTarget = questionFocus)
                            )
                            OutlinedTextField(
                                value = question,
                                onValueChange = { question = it; feedback = null },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                keyboardActions = KeyboardActions(onNext = {
                                    runCatching { answerFocus.requestFocus() }
                                }),
                                label = { Text("Pergunta de recuperação", color = TextSecondary) },
                                colors = fieldColors,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(questionFocus)
                                    .dpadFieldNav(upTarget = confirmFocus, downTarget = answerFocus)
                            )
                            OutlinedTextField(
                                value = answer,
                                onValueChange = { answer = it; feedback = null },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = {
                                    keyboardController?.hide()
                                    runCatching { primaryBtnFocus.requestFocus() }
                                }),
                                label = { Text("Resposta secreta", color = TextSecondary) },
                                colors = fieldColors,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(answerFocus)
                                    .dpadFieldNav(upTarget = questionFocus, downTarget = primaryBtnFocus)
                            )
                        }
                    }
                    "CHANGE" -> {
                        if (parentalState.isUsingDefaultPin) {
                            Text(
                                text = "PIN atual padrão: 0000. Informe 0000 abaixo para definir sua nova senha (4 a 6 dígitos).",
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                        OutlinedTextField(
                            value = currentPin,
                            onValueChange = { currentPin = it; feedback = null },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.NumberPassword,
                                imeAction = ImeAction.Next
                            ),
                            keyboardActions = KeyboardActions(onNext = {
                                runCatching { pinFocus.requestFocus() }
                            }),
                            label = { Text("PIN atual", color = TextSecondary) },
                            colors = fieldColors,
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(currentPinFocus)
                                .dpadFieldNav(downTarget = pinFocus)
                        )
                        if (isLargeScreen) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = pin,
                                    onValueChange = { pin = it; feedback = null },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.NumberPassword,
                                        imeAction = ImeAction.Next
                                    ),
                                    keyboardActions = KeyboardActions(onNext = {
                                        runCatching { confirmFocus.requestFocus() }
                                    }),
                                    label = { Text("Novo PIN", color = TextSecondary) },
                                    colors = fieldColors,
                                    modifier = Modifier
                                        .weight(1f)
                                        .focusRequester(pinFocus)
                                        .dpadFieldNav(upTarget = currentPinFocus, downTarget = closeBtnFocus)
                                )
                                OutlinedTextField(
                                    value = confirmPin,
                                    onValueChange = { confirmPin = it; feedback = null },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.NumberPassword,
                                        imeAction = ImeAction.Done
                                    ),
                                    keyboardActions = KeyboardActions(onDone = {
                                        keyboardController?.hide()
                                        runCatching { primaryBtnFocus.requestFocus() }
                                    }),
                                    label = { Text("Confirmar novo PIN", color = TextSecondary) },
                                    colors = fieldColors,
                                    modifier = Modifier
                                        .weight(1f)
                                        .focusRequester(confirmFocus)
                                        .dpadFieldNav(upTarget = currentPinFocus, downTarget = primaryBtnFocus)
                                )
                            }
                        } else {
                            OutlinedTextField(
                                value = pin,
                                onValueChange = { pin = it; feedback = null },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.NumberPassword,
                                    imeAction = ImeAction.Next
                                ),
                                label = { Text("Novo PIN", color = TextSecondary) },
                                colors = fieldColors,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(pinFocus)
                                    .dpadFieldNav(upTarget = currentPinFocus, downTarget = confirmFocus)
                            )
                            OutlinedTextField(
                                value = confirmPin,
                                onValueChange = { confirmPin = it; feedback = null },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.NumberPassword,
                                    imeAction = ImeAction.Done
                                ),
                                label = { Text("Confirmar novo PIN", color = TextSecondary) },
                                colors = fieldColors,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(confirmFocus)
                                    .dpadFieldNav(upTarget = pinFocus, downTarget = primaryBtnFocus)
                            )
                        }
                    }
                    "RESET" -> {
                        if (!parentalState.securityQuestion.isNullOrBlank()) {
                            Text(
                                text = "Pergunta: ${parentalState.securityQuestion}",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        OutlinedTextField(
                            value = answer,
                            onValueChange = { answer = it; feedback = null },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            keyboardActions = KeyboardActions(onNext = {
                                runCatching { pinFocus.requestFocus() }
                            }),
                            label = { Text("Resposta secreta", color = TextSecondary) },
                            colors = fieldColors,
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(answerFocus)
                                .dpadFieldNav(downTarget = pinFocus)
                        )
                        if (isLargeScreen) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedTextField(
                                    value = pin,
                                    onValueChange = { pin = it; feedback = null },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.NumberPassword,
                                        imeAction = ImeAction.Next
                                    ),
                                    keyboardActions = KeyboardActions(onNext = {
                                        runCatching { confirmFocus.requestFocus() }
                                    }),
                                    label = { Text("Novo PIN", color = TextSecondary) },
                                    colors = fieldColors,
                                    modifier = Modifier
                                        .weight(1f)
                                        .focusRequester(pinFocus)
                                        .dpadFieldNav(upTarget = answerFocus, downTarget = closeBtnFocus)
                                )
                                OutlinedTextField(
                                    value = confirmPin,
                                    onValueChange = { confirmPin = it; feedback = null },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.NumberPassword,
                                        imeAction = ImeAction.Done
                                    ),
                                    keyboardActions = KeyboardActions(onDone = {
                                        keyboardController?.hide()
                                        runCatching { primaryBtnFocus.requestFocus() }
                                    }),
                                    label = { Text("Confirmar novo PIN", color = TextSecondary) },
                                    colors = fieldColors,
                                    modifier = Modifier
                                        .weight(1f)
                                        .focusRequester(confirmFocus)
                                        .dpadFieldNav(upTarget = answerFocus, downTarget = primaryBtnFocus)
                                )
                            }
                        } else {
                            OutlinedTextField(
                                value = pin,
                                onValueChange = { pin = it; feedback = null },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                label = { Text("Novo PIN", color = TextSecondary) },
                                colors = fieldColors,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(pinFocus)
                                    .dpadFieldNav(upTarget = answerFocus, downTarget = confirmFocus)
                            )
                            OutlinedTextField(
                                value = confirmPin,
                                onValueChange = { confirmPin = it; feedback = null },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                label = { Text("Confirmar novo PIN", color = TextSecondary) },
                                colors = fieldColors,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(confirmFocus)
                                    .dpadFieldNav(upTarget = pinFocus, downTarget = primaryBtnFocus)
                            )
                        }
                    }
                    else -> {
                        Text(
                            text = when {
                                !parentalState.isEnabled ->
                                    "Bloqueio parental desativado (conteúdo adulto liberado)."
                                parentalState.isLocked ->
                                    "Bloqueio parental ativo (conteúdo adulto oculto)."
                                else ->
                                    "Conteúdo adulto temporariamente desbloqueado nesta sessão."
                            },
                            color = TextSecondary,
                            fontSize = 13.sp
                        )
                        if (parentalState.isLocked && parentalState.isUsingDefaultPin) {
                            Text(
                                text = "PIN padrão inicial: 0000 (você pode liberar aqui ou trocar na aba Alterar PIN).",
                                color = RatingGold,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        when {
                            !parentalState.isEnabled -> {
                                ParentalFocusActionButton(
                                    text = "Ativar bloqueio",
                                    isPrimary = true,
                                    onClick = {
                                        val res = onSetEnabled(true, null)
                                        feedback = res.exceptionOrNull()?.message ?: "Bloqueio parental ativado."
                                        isError = res.isFailure
                                    }
                                )
                            }
                            parentalState.isLocked -> {
                                OutlinedTextField(
                                    value = pin,
                                    onValueChange = { pin = it; feedback = null },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                    label = { Text("PIN para desbloquear ou desativar", color = TextSecondary) },
                                    colors = fieldColors,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(pinFocus)
                                        .dpadFieldNav(downTarget = closeBtnFocus)
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ParentalFocusActionButton(
                                        text = "Desbloquear",
                                        isPrimary = true,
                                        onClick = {
                                            keyboardController?.hide()
                                            if (onUnlockTemp(pin.trim())) {
                                                pin = ""
                                                feedback = "Desbloqueado temporariamente."
                                                isError = false
                                            } else {
                                                feedback = "PIN incorreto."
                                                isError = true
                                            }
                                        }
                                    )
                                    ParentalFocusActionButton(
                                        text = "Desativar bloqueio",
                                        isPrimary = false,
                                        onClick = {
                                            keyboardController?.hide()
                                            val res = onSetEnabled(false, pin.trim())
                                            if (res.isSuccess) pin = ""
                                            feedback = res.exceptionOrNull()?.message ?: "Bloqueio parental desativado."
                                            isError = res.isFailure
                                        }
                                    )
                                }
                            }
                            else -> {
                                ParentalFocusActionButton(
                                    text = "Bloquear agora",
                                    isPrimary = true,
                                    onClick = {
                                        onLockNow()
                                        feedback = "Bloqueio reativado."
                                        isError = false
                                    }
                                )
                            }
                        }
                    }
                }

                if (feedback != null) {
                    Text(
                        text = feedback!!,
                        color = if (isError) StatusOffline else StatusOnline,
                        fontSize = 12.sp
                    )
                }

                HorizontalDivider(color = BorderSubtle.copy(alpha = 0.6f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ParentalFocusActionButton(
                        text = "Fechar",
                        isPrimary = false,
                        onClick = { closeDialog() },
                        modifier = Modifier.focusRequester(closeBtnFocus)
                    )
                    if (mode != "MANAGE") {
                        ParentalFocusActionButton(
                            text = when (mode) {
                                "SETUP" -> "Salvar PIN"
                                "CHANGE" -> "Alterar"
                                else -> "Redefinir"
                            },
                            isPrimary = true,
                            onClick = { submitPrimaryAction() },
                            modifier = Modifier.focusRequester(primaryBtnFocus)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ParentalFocusActionButton(
    text: String,
    isPrimary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.07f else 1f, tween(140), label = "pinBtnScale")

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        color = when {
            isFocused -> AccentRed
            isPrimary -> AccentRed
            else -> BgGraphiteLight
        },
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(
            width = if (isFocused) 2.5.dp else 1.dp,
            color = when {
                isFocused -> Color.White
                isPrimary -> AccentRed
                else -> BorderSubtle
            }
        ),
        modifier = modifier.scale(scale)
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
        )
    }
}

@Composable
private fun TvSideNavigationRail(
    currentSection: NavSection,
    onSelectSection: (NavSection) -> Unit,
    onOpenSearch: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(84.dp)
            .fillMaxHeight()
            .background(BgGraphite)
            .verticalScroll(rememberScrollState())
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(AccentRed),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.PlayArrow,
                contentDescription = "WEBPLAY",
                tint = Color.White,
                modifier = Modifier.size(26.dp)
            )
        }

        Spacer(Modifier.height(8.dp))

        TvRailActionButton(
            icon = Icons.Default.Search,
            label = "Buscar",
            selected = false,
            onClick = onOpenSearch
        )

        HorizontalDivider(
            color = BorderSubtle,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )

        NavSection.entries.forEach { sec ->
            TvRailActionButton(
                icon = sec.icon,
                label = sec.label,
                selected = currentSection == sec,
                onClick = { onSelectSection(sec) }
            )
        }
    }
}

@Composable
private fun TvRailActionButton(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.08f else 1f, animationSpec = tween(140), label = "tvRailScale")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .scale(scale)
            .clip(RoundedCornerShape(10.dp))
            .background(
                when {
                    isFocused -> AccentRed.copy(alpha = 0.25f)
                    selected -> Color.White.copy(alpha = 0.10f)
                    else -> Color.Transparent
                }
            )
            .border(
                width = if (isFocused) 1.5.dp else 0.dp,
                color = if (isFocused) AccentRed else Color.Transparent,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (isFocused || selected) AccentRed else TextSecondary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            color = if (isFocused || selected) Color.White else TextSecondary,
            fontSize = 10.sp,
            fontWeight = if (isFocused || selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun WebplayBottomBar(
    currentSection: NavSection,
    isLargeScreen: Boolean,
    homeNavFocusRequester: FocusRequester,
    homeTabFocusNonce: Int,
    onSelectSection: (NavSection) -> Unit,
    onOpenSearch: () -> Unit
) {
    var lastHandledHomeFocusNonce by remember { mutableStateOf(0) }

    LaunchedEffect(homeTabFocusNonce, currentSection) {
        if (homeTabFocusNonce > 0 &&
            homeTabFocusNonce != lastHandledHomeFocusNonce &&
            currentSection == NavSection.HOME
        ) {
            delay(100L)
            runCatching { homeNavFocusRequester.requestFocus() }
            lastHandledHomeFocusNonce = homeTabFocusNonce
        }
    }

    val visibleSections = remember(isLargeScreen) {
        if (isLargeScreen) {
            NavSection.entries
        } else {
            listOf(
                NavSection.HOME,
                NavSection.MOVIES,
                NavSection.SERIES,
                NavSection.CHANNELS,
                NavSection.MY_LIST
            )
        }
    }

    Surface(
        color = BgGraphite,
        shadowElevation = 10.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(width = 1.dp, color = BorderSubtle.copy(alpha = 0.7f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = if (isLargeScreen) 16.dp else 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            visibleSections.forEach { sec ->
                val selected = currentSection == sec
                val interactionSource = remember { MutableInteractionSource() }
                val isFocused by interactionSource.collectIsFocusedAsState()
                val scale by animateFloatAsState(
                    targetValue = if (isFocused) 1.07f else 1f,
                    animationSpec = tween(140),
                    label = "bottomNavScale"
                )
                val shortLabel = if (!isLargeScreen && sec == NavSection.MY_LIST) "Lista" else sec.label

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 3.dp)
                        .then(
                            if (sec == NavSection.HOME) {
                                Modifier.focusRequester(homeNavFocusRequester)
                            } else {
                                Modifier
                            }
                        )
                        .scale(scale)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            when {
                                isFocused -> AccentRed
                                selected -> AccentRed.copy(alpha = 0.18f)
                                else -> Color.Transparent
                            }
                        )
                        .border(
                            width = if (isFocused) 2.dp else if (selected) 1.dp else 0.dp,
                            color = when {
                                isFocused -> Color.White
                                selected -> AccentRed.copy(alpha = 0.7f)
                                else -> Color.Transparent
                            },
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable(interactionSource = interactionSource, indication = null) {
                            onSelectSection(sec)
                        }
                        .padding(vertical = 6.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = sec.icon,
                        contentDescription = sec.label,
                        tint = when {
                            isFocused -> Color.White
                            selected -> AccentRed
                            else -> TextSecondary
                        },
                        modifier = Modifier.size(if (isLargeScreen) 21.dp else 20.dp)
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = shortLabel,
                        color = if (isFocused || selected) Color.White else TextSecondary,
                        fontSize = if (isLargeScreen) 11.sp else 10.sp,
                        fontWeight = if (isFocused || selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (isLargeScreen) {
                val searchInteraction = remember { MutableInteractionSource() }
                val isSearchFocused by searchInteraction.collectIsFocusedAsState()
                val searchScale by animateFloatAsState(
                    targetValue = if (isSearchFocused) 1.07f else 1f,
                    animationSpec = tween(140),
                    label = "bottomSearchScale"
                )
                Column(
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .scale(searchScale)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSearchFocused) AccentRed else BgGraphiteLight)
                        .border(
                            width = if (isSearchFocused) 2.dp else 1.dp,
                            color = if (isSearchFocused) Color.White else BorderSubtle,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .clickable(interactionSource = searchInteraction, indication = null, onClick = onOpenSearch)
                        .padding(vertical = 6.dp, horizontal = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Buscar",
                        tint = Color.White,
                        modifier = Modifier.size(21.dp)
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Buscar",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
