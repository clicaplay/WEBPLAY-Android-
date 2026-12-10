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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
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
import com.clica.webplay.data.remote.SeriesEpisodeItem
import com.clica.webplay.data.remote.SyncMediaPhase
import com.clica.webplay.data.repository.ChannelEpgNowNext
import com.clica.webplay.data.repository.EpgRepository
import com.clica.webplay.data.repository.GlobalSyncBannerState
import com.clica.webplay.data.repository.SyncProgressState
import com.clica.webplay.ui.viewmodel.CategorySortOrder
import com.clica.webplay.ui.viewmodel.WebplayMainViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val BgDeepBlack = Color(0xFF08080A)
private val BgGraphite = Color(0xFF141418)
private val BgGraphiteLight = Color(0xFF1E1E24)
private val AccentRed = Color(0xFFE50914)
private val TextSecondary = Color(0xFFB3B3BC)
private val BorderSubtle = Color(0xFF2A2A34)
private val StatusOnline = Color(0xFF22C55E)
private val StatusOffline = Color(0xFFEF4444)

enum class NavSection(val label: String, val icon: ImageVector) {
    HOME("Início", Icons.Default.Home),
    MOVIES("Filmes", Icons.Default.Movie),
    SERIES("Séries", Icons.Default.Tv),
    CHANNELS("Canais", Icons.Default.LiveTv),
    GUIDE("Guia TV", Icons.Default.CalendarMonth),
    MY_LIST("Minha Lista", Icons.Default.Bookmark),
    SERVERS("Servidores", Icons.Default.Dns)
}

@Composable
fun WebplayRootApp(viewModel: WebplayMainViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by viewModel.uiState.collectAsState()
    val parentalState by viewModel.parentalState.collectAsState()
    val configuration = LocalConfiguration.current
    val isTvOrLargeScreen = configuration.screenWidthDp >= 600

    var currentSection by remember { mutableStateOf(NavSection.HOME) }
    var showSearchOverlay by remember { mutableStateOf(false) }
    var activeCategoryName by remember { mutableStateOf<String?>(null) }
    var selectedItem by remember { mutableStateOf<MediaItemEntity?>(null) }
    var activePlayback by remember { mutableStateOf<Triple<MediaItemEntity, ContentSourceUiModel, Long>?>(null) }
    var activePlaybackTitle by remember { mutableStateOf<String?>(null) }
    var pendingAdultItem by remember { mutableStateOf<MediaItemEntity?>(null) }
    var showExitDialog by remember { mutableStateOf(false) }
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
            showSearchOverlay -> showSearchOverlay = false
            activeCategoryName != null -> activeCategoryName = null
            currentSection != NavSection.HOME -> {
                currentSection = NavSection.HOME
                viewModel.selectMediaTypeFilter(null)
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
                activePlaybackTitle = displayTitle
                activePlayback = Triple(item, bestSource, 0L)
            }
        } else {
            selectedItem = item
        }
    }

    when {
        activePlayback != null -> {
            val (item, initialSource, startMs) = activePlayback!!
            val compatibleSources by viewModel.observeChannelQualities(item).collectAsState(initial = emptyList())
            val favoriteKeys by viewModel.favoriteKeys.collectAsState()
            val isFav = viewModel.contentGroupKey(item) in favoriteKeys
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
                onBack = { selectedItem = null }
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
                                    onBack = {
                                        currentSection = NavSection.HOME
                                        viewModel.selectMediaTypeFilter(null)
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
                                    }
                                )
                            }
                            else -> {
                                val catPageState by viewModel.categoryPageState.collectAsState()
                                if (activeCategoryName != null) {
                                    CategoryFullGridScreen(
                                        pageState = catPageState,
                                        servers = state.servers,
                                        onSearchChange = viewModel::updateCategorySearch,
                                        onSortChange = viewModel::updateCategorySort,
                                        onServerChange = viewModel::updateCategoryServerFilter,
                                        onLoadMore = { viewModel.loadNextCategoryPage(reset = false) },
                                        onSelectItem = { handleItemClick(it) },
                                        onBack = { activeCategoryName = null }
                                    )
                                } else {
                                    val continueWatchingItems by viewModel.continueWatchingItems.collectAsState()
                                    val previews by viewModel.categoryPreviews.collectAsState()
                                    val favoriteKeys by viewModel.favoriteKeys.collectAsState()
                                    StreamingHomeScreen(
                                        section = currentSection,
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
                                        hideAdult = parentalState.isLocked,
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
                                        onQuickPlay = { item -> handleItemClick(item) }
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

            if (isTvOrLargeScreen) {
                Row(modifier = Modifier.fillMaxSize().background(BgDeepBlack)) {
                    TvSideNavigationRail(
                        currentSection = currentSection,
                        onSelectSection = { sec ->
                            showSearchOverlay = false
                            activeCategoryName = null
                            currentSection = sec
                            when (sec) {
                                NavSection.MOVIES -> viewModel.selectMediaTypeFilter(MediaType.MOVIE)
                                NavSection.SERIES -> viewModel.selectMediaTypeFilter(MediaType.SERIES)
                                NavSection.CHANNELS, NavSection.GUIDE -> viewModel.selectMediaTypeFilter(MediaType.LIVE_CHANNEL)
                                NavSection.HOME -> viewModel.selectMediaTypeFilter(null)
                                else -> Unit
                            }
                        },
                        onOpenSearch = { showSearchOverlay = true }
                    )
                    mainContent(Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                Scaffold(
                    containerColor = BgDeepBlack,
                    bottomBar = {
                        if (!showSearchOverlay) {
                            WebplayBottomBar(
                                currentSection = currentSection,
                                onSelectSection = { sec ->
                                    activeCategoryName = null
                                    currentSection = sec
                                    when (sec) {
                                        NavSection.MOVIES -> viewModel.selectMediaTypeFilter(MediaType.MOVIE)
                                        NavSection.SERIES -> viewModel.selectMediaTypeFilter(MediaType.SERIES)
                                        NavSection.CHANNELS, NavSection.GUIDE -> viewModel.selectMediaTypeFilter(MediaType.LIVE_CHANNEL)
                                        NavSection.HOME -> viewModel.selectMediaTypeFilter(null)
                                        else -> Unit
                                    }
                                }
                            )
                        }
                    }
                ) { innerPadding ->
                    mainContent(Modifier.padding(innerPadding))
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

    if (showExitDialog) {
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
                Button(
                    onClick = {
                        showExitDialog = false
                        activity?.finishAffinity()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentRed)
                ) {
                    Text("Sair", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showExitDialog = false }) {
                    Text("Cancelar", color = TextSecondary)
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
    var pinInput by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BgGraphite,
        title = {
            Text(
                text = "Bloqueio Parental",
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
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
                    )
                )
                if (errorMsg != null) {
                    Text(errorMsg!!, color = StatusOffline, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (!onUnlockSuccess(pinInput.trim())) {
                        errorMsg = "PIN inválido."
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = AccentRed)
            ) {
                Text("Desbloquear", color = Color.White, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = TextSecondary)
            }
        }
    )
}

@Composable
private fun ParentalControlSettingsDialog(
    parentalState: ParentalControlState,
    onDismiss: () -> Unit,
    onSetupPin: (String, String, String, String) -> Result<Unit>,
    onSetEnabled: (Boolean, String?) -> Result<Unit>,
    onChangePin: (String, String, String) -> Result<Unit>,
    onResetPin: (String, String, String) -> Result<Unit>,
    onUnlockTemp: (String) -> Boolean,
    onLockNow: () -> Unit
) {
    var mode by remember { mutableStateOf(if (parentalState.hasPin) "MANAGE" else "SETUP") }
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var currentPin by remember { mutableStateOf("") }
    var question by remember { mutableStateOf(parentalState.securityQuestion.orEmpty()) }
    var answer by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BgGraphite,
        title = {
            Text("Controle Parental", color = Color.White, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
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
                        PremiumFilterPill(
                            text = "Recuperar",
                            selected = mode == "RESET",
                            onClick = { mode = "RESET"; feedback = null }
                        )
                    }
                }

                when (mode) {
                    "SETUP" -> {
                        OutlinedTextField(
                            value = pin,
                            onValueChange = { pin = it; feedback = null },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            label = { Text("Novo PIN (4+ dígitos)", color = TextSecondary) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AccentRed,
                                unfocusedBorderColor = BorderSubtle,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )
                        OutlinedTextField(
                            value = confirmPin,
                            onValueChange = { confirmPin = it; feedback = null },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            label = { Text("Confirmar PIN", color = TextSecondary) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AccentRed,
                                unfocusedBorderColor = BorderSubtle,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )
                        OutlinedTextField(
                            value = question,
                            onValueChange = { question = it; feedback = null },
                            singleLine = true,
                            label = { Text("Pergunta de recuperação", color = TextSecondary) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AccentRed,
                                unfocusedBorderColor = BorderSubtle,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )
                        OutlinedTextField(
                            value = answer,
                            onValueChange = { answer = it; feedback = null },
                            singleLine = true,
                            label = { Text("Resposta secreta", color = TextSecondary) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AccentRed,
                                unfocusedBorderColor = BorderSubtle,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )
                    }
                    "CHANGE" -> {
                        OutlinedTextField(
                            value = currentPin,
                            onValueChange = { currentPin = it; feedback = null },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            label = { Text("PIN atual", color = TextSecondary) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AccentRed,
                                unfocusedBorderColor = BorderSubtle,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )
                        OutlinedTextField(
                            value = pin,
                            onValueChange = { pin = it; feedback = null },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            label = { Text("Novo PIN", color = TextSecondary) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AccentRed,
                                unfocusedBorderColor = BorderSubtle,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )
                        OutlinedTextField(
                            value = confirmPin,
                            onValueChange = { confirmPin = it; feedback = null },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            label = { Text("Confirmar novo PIN", color = TextSecondary) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AccentRed,
                                unfocusedBorderColor = BorderSubtle,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )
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
                            label = { Text("Resposta secreta", color = TextSecondary) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AccentRed,
                                unfocusedBorderColor = BorderSubtle,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )
                        OutlinedTextField(
                            value = pin,
                            onValueChange = { pin = it; feedback = null },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            label = { Text("Novo PIN", color = TextSecondary) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AccentRed,
                                unfocusedBorderColor = BorderSubtle,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )
                        OutlinedTextField(
                            value = confirmPin,
                            onValueChange = { confirmPin = it; feedback = null },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            label = { Text("Confirmar novo PIN", color = TextSecondary) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AccentRed,
                                unfocusedBorderColor = BorderSubtle,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            )
                        )
                    }
                    else -> {
                        Text(
                            text = if (parentalState.isLocked) {
                                "Bloqueio parental ativo (conteúdo adulto oculto)."
                            } else {
                                "Conteúdo adulto temporariamente desbloqueado."
                            },
                            color = TextSecondary,
                            fontSize = 13.sp
                        )
                        if (parentalState.isLocked) {
                            OutlinedTextField(
                                value = pin,
                                onValueChange = { pin = it; feedback = null },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                label = { Text("PIN para desbloquear temporariamente", color = TextSecondary) },
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = AccentRed,
                                    unfocusedBorderColor = BorderSubtle,
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                )
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        if (onUnlockTemp(pin.trim())) {
                                            feedback = "Desbloqueado temporariamente."
                                            isError = false
                                        } else {
                                            feedback = "PIN incorreto."
                                            isError = true
                                        }
                                    },
                                    border = BorderStroke(1.dp, BorderSubtle)
                                ) {
                                    Text("Desbloquear", color = Color.White, fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = {
                                        val res = onSetEnabled(false, pin.trim())
                                        feedback = res.exceptionOrNull()?.message ?: "Bloqueio parental desativado."
                                        isError = res.isFailure
                                    },
                                    border = BorderStroke(1.dp, BorderSubtle)
                                ) {
                                    Text("Desativar PIN", color = TextSecondary, fontSize = 12.sp)
                                }
                            }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    onLockNow()
                                    feedback = "Bloqueio reativado."
                                    isError = false
                                },
                                border = BorderStroke(1.dp, BorderSubtle)
                            ) {
                                Text("Bloquear agora", color = Color.White, fontSize = 12.sp)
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
            }
        },
        confirmButton = {
            when (mode) {
                "SETUP" -> Button(
                    onClick = {
                        val res = onSetupPin(pin.trim(), confirmPin.trim(), question.trim(), answer.trim())
                        feedback = res.exceptionOrNull()?.message ?: "PIN configurado com sucesso."
                        isError = res.isFailure
                        if (res.isSuccess) mode = "MANAGE"
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentRed)
                ) {
                    Text("Salvar PIN", color = Color.White, fontWeight = FontWeight.Bold)
                }
                "CHANGE" -> Button(
                    onClick = {
                        val res = onChangePin(currentPin.trim(), pin.trim(), confirmPin.trim())
                        feedback = res.exceptionOrNull()?.message ?: "PIN alterado com sucesso."
                        isError = res.isFailure
                        if (res.isSuccess) mode = "MANAGE"
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentRed)
                ) {
                    Text("Alterar", color = Color.White, fontWeight = FontWeight.Bold)
                }
                "RESET" -> Button(
                    onClick = {
                        val res = onResetPin(answer.trim(), pin.trim(), confirmPin.trim())
                        feedback = res.exceptionOrNull()?.message ?: "PIN redefinido com sucesso."
                        isError = res.isFailure
                        if (res.isSuccess) mode = "MANAGE"
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentRed)
                ) {
                    Text("Redefinir", color = Color.White, fontWeight = FontWeight.Bold)
                }
                else -> TextButton(onClick = onDismiss) {
                    Text("Fechar", color = Color.White)
                }
            }
        },
        dismissButton = {
            if (mode != "MANAGE") {
                TextButton(onClick = onDismiss) {
                    Text("Fechar", color = TextSecondary)
                }
            }
        }
    )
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
    onSelectSection: (NavSection) -> Unit
) {
    NavigationBar(
        containerColor = BgGraphite,
        tonalElevation = 0.dp
    ) {
        NavSection.entries.forEach { sec ->
            val selected = currentSection == sec
            NavigationBarItem(
                selected = selected,
                onClick = { onSelectSection(sec) },
                icon = {
                    Icon(
                        imageVector = sec.icon,
                        contentDescription = sec.label
                    )
                },
                label = {
                    Text(
                        text = sec.label,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = AccentRed,
                    selectedTextColor = Color.White,
                    unselectedIconColor = TextSecondary,
                    unselectedTextColor = TextSecondary,
                    indicatorColor = AccentRed.copy(alpha = 0.16f)
                )
            )
        }
    }
}

@Composable
private fun StreamingHomeScreen(
    section: NavSection,
    servers: List<ServerEntity>,
    selectedServerId: Long?,
    selectedMediaType: MediaType?,
    categories: List<CategoryCountItem>,
    categoryPreviews: Map<String, List<MediaItemEntity>>,
    recentItems: List<MediaItemEntity>,
    popularMovies: List<MediaItemEntity>,
    featuredSeries: List<MediaItemEntity>,
    continueWatchingItems: List<ContinueWatchingUiModel>,
    isItemFavorited: (MediaItemEntity) -> Boolean,
    hideAdult: Boolean,
    onSelectServer: (Long?) -> Unit,
    onRequestCategoryPreview: (String) -> Unit,
    onOpenCategoryAll: (String) -> Unit,
    onToggleFavorite: (MediaItemEntity) -> Unit,
    onContinueWatchingItem: (ContinueWatchingUiModel) -> Unit,
    onRestartWatchingItem: (MediaItemEntity) -> Unit,
    onRemoveContinueWatching: (String) -> Unit,
    onOpenItemDetails: (MediaItemEntity) -> Unit,
    onOpenInfo: (MediaItemEntity) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenServers: () -> Unit,
    onQuickPlay: (MediaItemEntity) -> Unit
) {
    val heroSeed = remember(section) { (System.currentTimeMillis() / 1000L).toInt() }
    val featuredItem = remember(section, recentItems, popularMovies, featuredSeries, heroSeed) {
        val candidates = when (section) {
            NavSection.SERIES -> {
                featuredSeries.filter { !it.posterUrl.isNullOrBlank() }
                    .ifEmpty { recentItems.filter { !it.posterUrl.isNullOrBlank() && it.type == MediaType.SERIES } }
            }
            else -> {
                popularMovies.filter { !it.posterUrl.isNullOrBlank() }
                    .ifEmpty { recentItems.filter { !it.posterUrl.isNullOrBlank() && it.type == MediaType.MOVIE } }
                    .ifEmpty { recentItems.filter { !it.posterUrl.isNullOrBlank() && it.type != MediaType.LIVE_CHANNEL } }
            }
        }
        if (candidates.isNotEmpty()) {
            val pool = candidates.take(10)
            pool[kotlin.math.abs(heroSeed) % pool.size]
        } else {
            popularMovies.firstOrNull() ?: recentItems.firstOrNull()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(BgDeepBlack),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        item(key = "hero_banner") {
            Box(modifier = Modifier.fillMaxWidth().height(430.dp)) {
                if (featuredItem != null) {
                    HeroBannerContent(
                        item = featuredItem,
                        isInMyList = isItemFavorited(featuredItem),
                        onPlay = { onQuickPlay(featuredItem) },
                        onToggleMyList = { onToggleFavorite(featuredItem) },
                        onInfo = { onOpenInfo(featuredItem) }
                    )
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize().background(BgGraphite),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(24.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(AccentRed),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = "WEBPLAY",
                                    tint = Color.White,
                                    modifier = Modifier.size(36.dp)
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = "WEBPLAY",
                                color = Color.White,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Black
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Adicione ou sincronize um servidor Xtream / M3U para carregar o catálogo.",
                                color = TextSecondary,
                                fontSize = 13.sp
                            )
                            Spacer(Modifier.height(16.dp))
                            Button(
                                onClick = onOpenServers,
                                colors = ButtonDefaults.buttonColors(containerColor = AccentRed),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Default.Dns, contentDescription = null, tint = Color.White)
                                Spacer(Modifier.width(8.dp))
                                Text("Gerenciar Servidores", color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent)
                            )
                        )
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(AccentRed),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = "WEBPLAY",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = when (section) {
                                NavSection.MOVIES -> "FILMES"
                                NavSection.SERIES -> "SÉRIES"
                                else -> "WEBPLAY"
                            },
                            color = Color.White,
                            fontWeight = FontWeight.Black,
                            fontSize = 16.sp,
                            letterSpacing = 1.sp
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        IconButton(onClick = onOpenSearch) {
                            Icon(Icons.Default.Search, contentDescription = "Buscar", tint = Color.White)
                        }
                        IconButton(onClick = onOpenServers) {
                            Icon(Icons.Default.Dns, contentDescription = "Servidores", tint = AccentRed)
                        }
                    }
                }
            }
        }

        if (section == NavSection.HOME && continueWatchingItems.isNotEmpty()) {
            item(key = "continue_watching") {
                Column(modifier = Modifier.padding(top = 14.dp)) {
                    Text(
                        text = "Continuar Assistindo",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(
                            items = continueWatchingItems,
                            key = { "cw_${it.history.contentGroupKey}" }
                        ) { cwItem ->
                            ContinueWatchingCard(
                                uiModel = cwItem,
                                onContinue = { onContinueWatchingItem(cwItem) },
                                onRestart = { onRestartWatchingItem(cwItem.mediaItem) },
                                onRemove = { onRemoveContinueWatching(cwItem.history.contentGroupKey) }
                            )
                        }
                    }
                }
            }
        }

        item(key = "server_filter_bar") {
            Column(modifier = Modifier.padding(top = 10.dp)) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        PremiumFilterPill(
                            text = "Todos Servidores",
                            selected = selectedServerId == null,
                            onClick = { onSelectServer(null) }
                        )
                    }
                    items(servers.filter { it.isActive }) { server ->
                        PremiumFilterPill(
                            text = server.customName,
                            selected = selectedServerId == server.id,
                            statusOnline = server.connectionStatus == ConnectionStatus.ONLINE,
                            onClick = { onSelectServer(server.id) }
                        )
                    }
                }

                if (categories.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(categories, key = { "pill_${it.category}" }) { catItem ->
                            PremiumFilterPill(
                                text = "${catItem.category} (${catItem.itemCount})",
                                selected = false,
                                onClick = { onOpenCategoryAll(catItem.category) }
                            )
                        }
                    }
                }
            }
        }

        if (section == NavSection.HOME && popularMovies.size >= 3) {
            item(key = "top_10_section") {
                TopTenCarousel(
                    title = "TOP 10 EM ALTA HOJE",
                    items = popularMovies,
                    onOpenItem = onOpenItemDetails
                )
            }
        }

        if (recentItems.isNotEmpty()) {
            item(key = "recent_section") {
                SectionCarousel(
                    title = if (selectedMediaType != null) "Recentes em ${selectedMediaType.label}" else "Adicionados Recentemente",
                    items = recentItems,
                    onOpenItem = onOpenItemDetails
                )
            }
        }

        if (section != NavSection.MOVIES && featuredSeries.isNotEmpty()) {
            item(key = "series_section") {
                SectionCarousel(
                    title = "Séries em Destaque",
                    items = featuredSeries,
                    onOpenItem = onOpenItemDetails
                )
            }
        }

        items(categories, key = { "cat_row_${it.category}" }) { catItem ->
            val previewKey = "${catItem.category}_${selectedServerId}_${selectedMediaType?.name}_$hideAdult"
            val previewItems = categoryPreviews[previewKey].orEmpty()

            LaunchedEffect(previewKey) {
                onRequestCategoryPreview(catItem.category)
            }

            if (previewItems.isNotEmpty()) {
                CategoryPreviewRow(
                    categoryName = catItem.category,
                    totalCount = catItem.itemCount,
                    items = previewItems,
                    onOpenItem = onOpenItemDetails,
                    onSeeAll = { onOpenCategoryAll(catItem.category) }
                )
            }
        }
    }
}

@Composable
private fun HeroBannerContent(
    item: MediaItemEntity,
    isInMyList: Boolean,
    onPlay: () -> Unit,
    onToggleMyList: () -> Unit,
    onInfo: () -> Unit
) {
    val context = LocalContext.current

    Box(modifier = Modifier.fillMaxSize()) {
        if (!item.posterUrl.isNullOrBlank()) {
            val perf = remember(context) { DevicePerformanceProfile.get(context) }
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(item.posterUrl)
                    .size(perf.bannerWidthPx, perf.bannerHeightPx)
                    .crossfade(perf.enableCrossfade)
                    .build(),
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(modifier = Modifier.fillMaxSize().background(BgGraphite))
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.25f),
                        0.45f to Color.Black.copy(alpha = 0.35f),
                        1.0f to BgDeepBlack
                    )
                )
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    color = AccentRed,
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Text(
                        text = item.type.label.uppercase(),
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
                Text(
                    text = item.category,
                    color = TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(6.dp))

            Text(
                text = item.title,
                color = Color.White,
                fontSize = 26.sp,
                lineHeight = 30.sp,
                fontWeight = FontWeight.Black,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(12.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onPlay,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White),
                    shape = RoundedCornerShape(6.dp),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = Color.Black,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Assistir",
                        color = Color.Black,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp
                    )
                }

                OutlinedButton(
                    onClick = onToggleMyList,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.45f)),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = BgGraphite.copy(alpha = 0.75f)),
                    shape = RoundedCornerShape(6.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = if (isInMyList) Icons.Default.Check else Icons.Default.Add,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (isInMyList) "Na Lista" else "Minha Lista",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                }

                IconButton(
                    onClick = onInfo,
                    modifier = Modifier
                        .size(40.dp)
                        .background(BgGraphite.copy(alpha = 0.75f), CircleShape)
                        .border(1.dp, BorderSubtle, CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = "Detalhes",
                        tint = Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun PremiumFilterPill(
    text: String,
    selected: Boolean,
    statusOnline: Boolean? = null,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = when {
                    isFocused -> AccentRed
                    selected -> AccentRed.copy(alpha = 0.8f)
                    else -> BorderSubtle
                },
                shape = RoundedCornerShape(20.dp)
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        color = if (selected) AccentRed else BgGraphite,
        shape = RoundedCornerShape(20.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (statusOnline != null) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .background(
                            color = if (statusOnline) StatusOnline else StatusOffline,
                            shape = CircleShape
                        )
                )
            }
            Text(
                text = text,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = if (selected || isFocused) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TopTenCarousel(
    title: String,
    items: List<MediaItemEntity>,
    onOpenItem: (MediaItemEntity) -> Unit
) {
    Column(modifier = Modifier.padding(top = 20.dp)) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.5.sp,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        Spacer(Modifier.height(10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsIndexed(items.take(10), key = { _, item -> "top10_${item.compositeId}" }) { idx, item ->
                TopTenPosterCard(
                    rank = idx + 1,
                    item = item,
                    onClick = { onOpenItem(item) }
                )
            }
        }
    }
}

@Composable
private fun TopTenPosterCard(
    rank: Int,
    item: MediaItemEntity,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.06f else 1f, animationSpec = tween(150), label = "top10Scale")

    Box(
        modifier = Modifier
            .width(156.dp)
            .height(186.dp)
            .scale(scale)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
    ) {
        Text(
            text = "$rank",
            color = if (isFocused) AccentRed else Color.White.copy(alpha = 0.22f),
            fontSize = 72.sp,
            fontWeight = FontWeight.Black,
            modifier = Modifier.align(Alignment.BottomStart).offset(x = (-2).dp, y = 10.dp)
        )

        Box(
            modifier = Modifier
                .width(114.dp)
                .height(168.dp)
                .align(Alignment.CenterEnd)
                .clip(RoundedCornerShape(10.dp))
                .background(BgGraphite)
                .border(
                    width = if (isFocused) 2.dp else 1.dp,
                    color = if (isFocused) AccentRed else BorderSubtle,
                    shape = RoundedCornerShape(10.dp)
                )
        ) {
            if (!item.posterUrl.isNullOrBlank()) {
                val perf = remember(context) { DevicePerformanceProfile.get(context) }
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(item.posterUrl)
                        .size(perf.posterThumbWidthPx, perf.posterThumbHeightPx)
                        .crossfade(perf.enableCrossfade)
                        .build(),
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                MediaFallbackIcon(item.type)
            }
        }
    }
}

@Composable
private fun SectionCarousel(
    title: String,
    items: List<MediaItemEntity>,
    onOpenItem: (MediaItemEntity) -> Unit
) {
    Column(modifier = Modifier.padding(top = 20.dp)) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        Spacer(Modifier.height(10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(items, key = { "${title}_${it.compositeId}" }) { item ->
                PosterMediaCard(item = item, onClick = { onOpenItem(item) })
            }
        }
    }
}

@Composable
private fun CategoryPreviewRow(
    categoryName: String,
    totalCount: Int,
    items: List<MediaItemEntity>,
    onOpenItem: (MediaItemEntity) -> Unit,
    onSeeAll: () -> Unit
) {
    Column(modifier = Modifier.padding(top = 20.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = categoryName,
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onSeeAll) {
                Text(
                    text = "Ver tudo ($totalCount)",
                    color = AccentRed,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(items, key = { "prev_${categoryName}_${it.compositeId}" }) { item ->
                PosterMediaCard(item = item, onClick = { onOpenItem(item) })
            }
        }
    }
}

@Composable
private fun PosterMediaCard(
    item: MediaItemEntity,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.06f else 1f, animationSpec = tween(150), label = "posterScale")

    Column(
        modifier = Modifier
            .width(124.dp)
            .scale(scale)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(182.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(BgGraphite)
                .border(
                    width = if (isFocused) 2.dp else 1.dp,
                    color = if (isFocused) AccentRed else BorderSubtle,
                    shape = RoundedCornerShape(10.dp)
                )
        ) {
            if (!item.posterUrl.isNullOrBlank()) {
                val perf = remember(context) { DevicePerformanceProfile.get(context) }
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(item.posterUrl)
                        .size(perf.posterThumbWidthPx, perf.posterThumbHeightPx)
                        .crossfade(perf.enableCrossfade)
                        .build(),
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                MediaFallbackIcon(item.type)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = item.title,
            color = if (isFocused) Color.White else TextSecondary,
            fontSize = 12.sp,
            fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ContinueWatchingCard(
    uiModel: ContinueWatchingUiModel,
    onContinue: () -> Unit,
    onRestart: () -> Unit,
    onRemove: () -> Unit
) {
    val context = LocalContext.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.04f else 1f,
        animationSpec = tween(140),
        label = "cwFocusScale"
    )

    val hist = uiModel.history
    val item = uiModel.mediaItem
    val progressFraction = if (hist.durationMs > 0L) {
        (hist.positionMs.toFloat() / hist.durationMs.toFloat()).coerceIn(0.02f, 1f)
    } else 0.15f

    val badgeText = remember(hist) {
        when {
            hist.isCompleted && hist.nextSeasonNumber != null && hist.nextEpisodeNumber != null ->
                "Próximo: T${hist.nextSeasonNumber}E${hist.nextEpisodeNumber.toString().padStart(2, '0')}"
            hist.seasonNumber != null && hist.episodeNumber != null ->
                "T${hist.seasonNumber}E${hist.episodeNumber.toString().padStart(2, '0')}"
            else -> null
        }
    }

    Column(
        modifier = Modifier
            .width(220.dp)
            .scale(scale)
            .clip(RoundedCornerShape(10.dp))
            .background(BgGraphite)
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = if (isFocused) AccentRed else BorderSubtle,
                shape = RoundedCornerShape(10.dp)
            )
            .focusable(interactionSource = interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onContinue
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(122.dp)
                .background(BgGraphiteLight),
            contentAlignment = Alignment.Center
        ) {
            if (!item.posterUrl.isNullOrBlank()) {
                val perf = remember(context) { DevicePerformanceProfile.get(context) }
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(item.posterUrl)
                        .size(perf.posterThumbWidthPx * 2, perf.posterThumbHeightPx)
                        .crossfade(perf.enableCrossfade)
                        .build(),
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                MediaFallbackIcon(item.type)
            }

            if (badgeText != null) {
                Surface(
                    color = Color.Black.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                ) {
                    Text(
                        text = badgeText,
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(Color.Black.copy(alpha = 0.65f), CircleShape)
                    .border(1.5.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Continuar",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(Color.White.copy(alpha = 0.22f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progressFraction)
                        .fillMaxHeight()
                        .background(AccentRed)
                )
            }
        }

        Text(
            text = item.title,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp)
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = onRestart,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
            ) {
                Text(
                    text = "Reiniciar",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            IconButton(
                onClick = onRemove,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Remover",
                    tint = TextSecondary,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

@Composable
private fun CategoryFullGridScreen(
    pageState: com.clica.webplay.ui.viewmodel.CategoryPageUiState,
    servers: List<ServerEntity>,
    onSearchChange: (String) -> Unit,
    onSortChange: (CategorySortOrder) -> Unit,
    onServerChange: (Long?) -> Unit,
    onLoadMore: () -> Unit,
    onSelectItem: (MediaItemEntity) -> Unit,
    onBack: () -> Unit
) {
    val gridState = rememberLazyGridState()
    val shouldLoadMore by remember {
        derivedStateOf {
            val layoutInfo = gridState.layoutInfo
            val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val totalItems = layoutInfo.totalItemsCount
            totalItems > 0 && lastVisibleIndex >= totalItems - 8 && pageState.hasMore && !pageState.isLoading
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) onLoadMore()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeepBlack)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Color.White)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = pageState.categoryName,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${pageState.items.size} de ${pageState.totalCount} itens carregados",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }
        }

        OutlinedTextField(
            value = pageState.searchQuery,
            onValueChange = onSearchChange,
            singleLine = true,
            placeholder = { Text("Filtrar nesta categoria...", color = TextSecondary, fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextSecondary) },
            trailingIcon = {
                if (pageState.searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(Icons.Default.Close, contentDescription = "Limpar", tint = TextSecondary)
                    }
                }
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = BgGraphite,
                unfocusedContainerColor = BgGraphite,
                focusedBorderColor = AccentRed,
                unfocusedBorderColor = BorderSubtle,
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White
            ),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        )

        Spacer(Modifier.height(8.dp))

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(CategorySortOrder.entries) { order ->
                PremiumFilterPill(
                    text = order.label,
                    selected = pageState.sortOrder == order,
                    onClick = { onSortChange(order) }
                )
            }
        }

        if (servers.size > 1) {
            Spacer(Modifier.height(6.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    PremiumFilterPill(
                        text = "Todos Servidores",
                        selected = pageState.serverId == null,
                        onClick = { onServerChange(null) }
                    )
                }
                items(servers.filter { it.isActive }) { srv ->
                    PremiumFilterPill(
                        text = srv.customName,
                        selected = pageState.serverId == srv.id,
                        onClick = { onServerChange(srv.id) }
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        if (pageState.items.isEmpty() && !pageState.isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Nenhum conteúdo encontrado nesta categoria.", color = TextSecondary)
            }
        } else {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(minSize = 118.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(pageState.items, key = { it.compositeId }) { item ->
                    PosterMediaCard(
                        item = item,
                        onClick = { onSelectItem(item) }
                    )
                }

                if (pageState.isLoading) {
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth().height(180.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = AccentRed, modifier = Modifier.size(28.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaDetailsScreen(
    mediaItem: MediaItemEntity,
    compatibleSources: List<ContentSourceUiModel>,
    watchHistory: WatchHistoryEntity?,
    isInMyList: Boolean,
    seriesInfoCache: Map<String, com.clica.webplay.ui.viewmodel.SeriesInfoUiState>,
    vodInfoCache: Map<String, com.clica.webplay.ui.viewmodel.VodInfoUiState>,
    onLoadSeriesInfo: (Long, String, Boolean) -> Unit,
    onLoadVodInfo: (Long, String, Boolean) -> Unit,
    onToggleMyList: () -> Unit,
    onRegisterEpisode: (SeriesEpisodeItem) -> Unit = {},
    onPlayFromSource: (ContentSourceUiModel, Long, String?) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var selectedSource by remember(mediaItem, compatibleSources) {
        mutableStateOf(
            compatibleSources.firstOrNull { it.serverId == mediaItem.serverId }
                ?: compatibleSources.firstOrNull()
                ?: ContentSourceUiModel(
                    compositeId = mediaItem.compositeId,
                    serverId = mediaItem.serverId,
                    serverName = "Servidor #${mediaItem.serverId}",
                    connectionStatus = ConnectionStatus.ONLINE,
                    isAvailable = mediaItem.isAvailable,
                    streamUrl = mediaItem.streamUrl
                )
        )
    }

    val activeServerId = selectedSource?.serverId ?: mediaItem.serverId
    val seriesKey = "${activeServerId}_${mediaItem.remoteStreamId}"
    val vodKey = "${activeServerId}_${mediaItem.remoteStreamId}"

    val seriesState = seriesInfoCache[seriesKey]
    val vodState = vodInfoCache[vodKey]

    LaunchedEffect(mediaItem.compositeId, activeServerId) {
        when (mediaItem.type) {
            MediaType.SERIES -> onLoadSeriesInfo(activeServerId, mediaItem.remoteStreamId, false)
            MediaType.MOVIE -> onLoadVodInfo(activeServerId, mediaItem.remoteStreamId, false)
            else -> Unit
        }
    }

    val synopsis = remember(mediaItem, seriesState, vodState) {
        when (mediaItem.type) {
            MediaType.SERIES -> seriesState?.data?.synopsis
            MediaType.MOVIE -> vodState?.data?.synopsis
            else -> null
        }?.takeIf { it.isNotBlank() }
    }

    val bannerUrl = remember(mediaItem, seriesState, vodState) {
        when (mediaItem.type) {
            MediaType.SERIES -> seriesState?.data?.coverUrl ?: mediaItem.posterUrl
            MediaType.MOVIE -> vodState?.data?.backdropUrl ?: vodState?.data?.posterUrl ?: mediaItem.posterUrl
            else -> mediaItem.posterUrl
        }
    }

    val metadataChips = remember(mediaItem, seriesState, vodState) {
        buildList {
            add(mediaItem.type.label)
            if (mediaItem.category.isNotBlank()) add(mediaItem.category)
            if (mediaItem.type == MediaType.MOVIE) {
                vodState?.data?.releaseYear?.takeIf { it.isNotBlank() }?.let { add(it) }
                vodState?.data?.duration?.takeIf { it.isNotBlank() }?.let { add(it) }
                vodState?.data?.ageRating?.takeIf { it.isNotBlank() }?.let { add(it) }
                vodState?.data?.rating?.takeIf { it.isNotBlank() && it != "0" }?.let { add("★ $it") }
            } else if (mediaItem.type == MediaType.SERIES) {
                seriesState?.data?.releaseDate?.takeIf { it.isNotBlank() }?.let { add(it.take(4)) }
                seriesState?.data?.rating?.takeIf { it.isNotBlank() && it != "0" }?.let { add("★ $it") }
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(BgDeepBlack),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        item {
            Box(modifier = Modifier.fillMaxWidth().height(270.dp)) {
                if (!bannerUrl.isNullOrBlank()) {
                    val perf = remember(context) { DevicePerformanceProfile.get(context) }
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(bannerUrl)
                            .size(perf.bannerWidthPx, perf.bannerHeightPx)
                            .crossfade(perf.enableCrossfade)
                            .build(),
                        contentDescription = mediaItem.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(modifier = Modifier.fillMaxSize().background(BgGraphite))
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Black.copy(alpha = 0.45f),
                                0.65f to Color.Black.copy(alpha = 0.55f),
                                1.0f to BgDeepBlack
                            )
                        )
                )

                run {
                    val backInteraction = remember { MutableInteractionSource() }
                    val isBackFocused by backInteraction.collectIsFocusedAsState()
                    val backScale by animateFloatAsState(if (isBackFocused) 1.12f else 1f, tween(140), label = "detBackScale")
                    IconButton(
                        onClick = onBack,
                        interactionSource = backInteraction,
                        modifier = Modifier
                            .padding(12.dp)
                            .align(Alignment.TopStart)
                            .scale(backScale)
                            .background(
                                if (isBackFocused) AccentRed else Color.Black.copy(alpha = 0.65f),
                                CircleShape
                            )
                            .border(
                                width = if (isBackFocused) 2.5.dp else 1.dp,
                                color = if (isBackFocused) Color.White else BorderSubtle,
                                shape = CircleShape
                            )
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Color.White)
                    }
                }
            }
        }

        item {
            Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                Text(
                    text = mediaItem.title,
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Black
                )

                Spacer(Modifier.height(8.dp))

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(metadataChips) { chip ->
                        Surface(
                            color = BgGraphite,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, BorderSubtle)
                        ) {
                            Text(
                                text = chip,
                                color = TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                val playBtnInteraction = remember { MutableInteractionSource() }
                val isPlayBtnFocused by playBtnInteraction.collectIsFocusedAsState()
                val playBtnScale by animateFloatAsState(if (isPlayBtnFocused) 1.04f else 1f, tween(140), label = "detPlayScale")

                val listBtnInteraction = remember { MutableInteractionSource() }
                val isListBtnFocused by listBtnInteraction.collectIsFocusedAsState()
                val listBtnScale by animateFloatAsState(if (isListBtnFocused) 1.04f else 1f, tween(140), label = "detListScale")

                if (mediaItem.type != MediaType.SERIES) {
                    val resumeMs = watchHistory?.positionMs ?: 0L
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { selectedSource?.let { onPlayFromSource(it, resumeMs, mediaItem.title) } },
                            enabled = selectedSource?.isAvailable == true,
                            interactionSource = playBtnInteraction,
                            colors = ButtonDefaults.buttonColors(containerColor = AccentRed),
                            border = if (isPlayBtnFocused) BorderStroke(2.5.dp, Color.White) else null,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f).height(50.dp).scale(playBtnScale)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (resumeMs > 0L) "CONTINUAR" else "ASSISTIR AGORA",
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }

                        OutlinedButton(
                            onClick = onToggleMyList,
                            interactionSource = listBtnInteraction,
                            border = BorderStroke(
                                width = if (isListBtnFocused) 2.5.dp else 1.dp,
                                color = if (isListBtnFocused) Color.White else BorderSubtle
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (isListBtnFocused) AccentRed.copy(alpha = 0.25f) else BgGraphite
                            ),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.height(50.dp).scale(listBtnScale)
                        ) {
                            Icon(
                                imageVector = if (isInMyList) Icons.Default.Check else Icons.Default.Add,
                                contentDescription = null,
                                tint = if (isInMyList || isListBtnFocused) AccentRed else Color.White
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (isInMyList) "Na Lista" else "Minha Lista",
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (resumeMs > 0L && watchHistory != null && watchHistory.durationMs > 0L) {
                        Spacer(Modifier.height(8.dp))
                        val minsLeft = ((watchHistory.durationMs - resumeMs) / 60000L).coerceAtLeast(1L)
                        Text(
                            text = "Parou em ${DateUtils.formatElapsedTime(resumeMs / 1000L)} • ~${minsLeft} min restantes",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                } else {
                    val allEpisodes = remember(seriesState?.data) {
                        seriesState?.data?.seasons.orEmpty().flatMap { it.episodes }
                    }
                    val targetSeriesEpisode = remember(watchHistory, allEpisodes) {
                        when {
                            watchHistory != null && !watchHistory.isCompleted &&
                                watchHistory.seasonNumber != null && watchHistory.episodeNumber != null -> {
                                allEpisodes.firstOrNull {
                                    it.seasonNumber == watchHistory.seasonNumber &&
                                        it.episodeNumber == watchHistory.episodeNumber
                                }
                            }
                            watchHistory != null && watchHistory.isCompleted &&
                                watchHistory.nextSeasonNumber != null && watchHistory.nextEpisodeNumber != null -> {
                                allEpisodes.firstOrNull {
                                    it.seasonNumber == watchHistory.nextSeasonNumber &&
                                        it.episodeNumber == watchHistory.nextEpisodeNumber
                                }
                            }
                            else -> allEpisodes.firstOrNull()
                        }
                    }
                    val hasSavedResume = watchHistory != null &&
                        !watchHistory.isCompleted &&
                        watchHistory.seasonNumber != null &&
                        watchHistory.episodeNumber != null
                    val seriesActionLabel = when {
                        hasSavedResume -> "CONTINUAR T${watchHistory!!.seasonNumber}E${watchHistory.episodeNumber.toString().padStart(2, '0')}"
                        watchHistory?.isCompleted == true &&
                            watchHistory.nextSeasonNumber != null &&
                            watchHistory.nextEpisodeNumber != null ->
                            "PRÓXIMO T${watchHistory.nextSeasonNumber}E${watchHistory.nextEpisodeNumber.toString().padStart(2, '0')}"
                        targetSeriesEpisode != null ->
                            "ASSISTIR T${targetSeriesEpisode.seasonNumber}E${targetSeriesEpisode.episodeNumber.toString().padStart(2, '0')}"
                        else -> null
                    }
                    val fallbackStreamUrl = watchHistory?.nextEpisodeStreamUrl?.takeIf { it.isNotBlank() }
                    val canQuickResumeSeries = targetSeriesEpisode != null || (hasSavedResume && fallbackStreamUrl != null)

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        if (seriesActionLabel != null && canQuickResumeSeries) {
                            Button(
                                onClick = {
                                    val baseSource = selectedSource ?: ContentSourceUiModel(
                                        compositeId = mediaItem.compositeId,
                                        serverId = mediaItem.serverId,
                                        serverName = "Servidor #${mediaItem.serverId}",
                                        connectionStatus = ConnectionStatus.ONLINE,
                                        isAvailable = true,
                                        streamUrl = targetSeriesEpisode?.streamUrl ?: fallbackStreamUrl.orEmpty()
                                    )
                                    val ep = targetSeriesEpisode
                                    if (ep != null) {
                                        onRegisterEpisode(ep)
                                        val isSameSaved = watchHistory?.seasonNumber == ep.seasonNumber &&
                                            watchHistory.episodeNumber == ep.episodeNumber &&
                                            !watchHistory.isCompleted
                                        val resumeEpMs = if (isSameSaved) (watchHistory?.positionMs ?: 0L) else 0L
                                        val epLabel = "${mediaItem.title} • T${ep.seasonNumber}E${ep.episodeNumber.toString().padStart(2, '0')}"
                                        onPlayFromSource(baseSource.copy(streamUrl = ep.streamUrl), resumeEpMs, epLabel)
                                    } else if (fallbackStreamUrl != null && watchHistory != null) {
                                        val epLabel = "${mediaItem.title} • T${watchHistory.seasonNumber}E${watchHistory.episodeNumber.toString().padStart(2, '0')}"
                                        onPlayFromSource(baseSource.copy(streamUrl = fallbackStreamUrl), watchHistory.positionMs, epLabel)
                                    }
                                },
                                interactionSource = playBtnInteraction,
                                colors = ButtonDefaults.buttonColors(containerColor = AccentRed),
                                border = if (isPlayBtnFocused) BorderStroke(2.5.dp, Color.White) else null,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.weight(1f).height(50.dp).scale(playBtnScale)
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = seriesActionLabel,
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = onToggleMyList,
                            interactionSource = listBtnInteraction,
                            border = BorderStroke(
                                width = if (isListBtnFocused) 2.5.dp else 1.dp,
                                color = if (isListBtnFocused) Color.White else BorderSubtle
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (isListBtnFocused) AccentRed.copy(alpha = 0.25f) else BgGraphite
                            ),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.height(50.dp).scale(listBtnScale)
                        ) {
                            Icon(
                                imageVector = if (isInMyList) Icons.Default.Check else Icons.Default.Add,
                                contentDescription = null,
                                tint = if (isInMyList || isListBtnFocused) AccentRed else Color.White
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (isInMyList) "Na Lista" else "Minha Lista",
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (hasSavedResume && watchHistory != null && watchHistory.durationMs > 0L && watchHistory.positionMs > 0L) {
                        Spacer(Modifier.height(8.dp))
                        val minsLeft = ((watchHistory.durationMs - watchHistory.positionMs) / 60000L).coerceAtLeast(1L)
                        Text(
                            text = "Parou em T${watchHistory.seasonNumber}E${watchHistory.episodeNumber.toString().padStart(2, '0')} (${DateUtils.formatElapsedTime(watchHistory.positionMs / 1000L)}) • ~${minsLeft} min restantes",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                if (compatibleSources.isNotEmpty()) {
                    Text(
                        text = "Fonte / Servidor (${compatibleSources.size})",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(compatibleSources, key = { it.compositeId }) { src ->
                            val isSelected = selectedSource?.compositeId == src.compositeId
                            val srcInteraction = remember { MutableInteractionSource() }
                            val isSrcFocused by srcInteraction.collectIsFocusedAsState()
                            val srcScale by animateFloatAsState(if (isSrcFocused) 1.06f else 1f, tween(140), label = "detSrcScale")
                            Surface(
                                modifier = Modifier
                                    .scale(srcScale)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(interactionSource = srcInteraction, indication = null) { selectedSource = src },
                                color = when {
                                    isSrcFocused -> AccentRed
                                    isSelected -> AccentRed.copy(alpha = 0.22f)
                                    else -> BgGraphite
                                },
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(
                                    width = if (isSrcFocused) 2.5.dp else if (isSelected) 1.5.dp else 1.dp,
                                    color = when {
                                        isSrcFocused -> Color.White
                                        isSelected -> AccentRed
                                        else -> BorderSubtle
                                    }
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .background(
                                                if (src.connectionStatus == ConnectionStatus.ONLINE && src.isAvailable)
                                                    StatusOnline else StatusOffline,
                                                CircleShape
                                            )
                                    )
                                    Text(
                                        text = src.serverName,
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }

                if (synopsis != null) {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = "Sinopse",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = synopsis,
                        color = TextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                }

                if (mediaItem.type == MediaType.SERIES) {
                    Spacer(Modifier.height(20.dp))
                    Text(
                        text = "Temporadas e Episódios",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Black
                    )
                    Spacer(Modifier.height(10.dp))

                    if (seriesState?.isLoading == true && seriesState.data == null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(vertical = 12.dp)
                        ) {
                            CircularProgressIndicator(color = AccentRed, modifier = Modifier.size(22.dp))
                            Text("Carregando temporadas e episódios...", color = TextSecondary, fontSize = 13.sp)
                        }
                    } else if (seriesState?.data == null || seriesState.data.seasons.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(BgGraphite)
                                .padding(14.dp)
                        ) {
                            Text(
                                text = seriesState?.errorMessage ?: "Nenhum episódio retornado pelo servidor para esta série.",
                                color = TextSecondary,
                                fontSize = 13.sp
                            )
                            Spacer(Modifier.height(10.dp))
                            run {
                                val retryInteraction = remember { MutableInteractionSource() }
                                val isRetryFocused by retryInteraction.collectIsFocusedAsState()
                                OutlinedButton(
                                    onClick = { onLoadSeriesInfo(activeServerId, mediaItem.remoteStreamId, true) },
                                    interactionSource = retryInteraction,
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = if (isRetryFocused) AccentRed else Color.Transparent
                                    ),
                                    border = BorderStroke(
                                        width = if (isRetryFocused) 2.5.dp else 1.dp,
                                        color = if (isRetryFocused) Color.White else BorderSubtle
                                    )
                                ) {
                                    Text("Tentar novamente", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    } else {
                        val seasons = seriesState.data.seasons
                        var selectedSeasonNumber by remember(seriesKey, seasons) {
                            mutableStateOf(seasons.firstOrNull()?.seasonNumber)
                        }
                        LaunchedEffect(seasons) {
                            if (selectedSeasonNumber == null || seasons.none { it.seasonNumber == selectedSeasonNumber }) {
                                selectedSeasonNumber = seasons.firstOrNull()?.seasonNumber
                            }
                        }

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(seasons, key = { it.seasonNumber }) { season ->
                                val isSel = season.seasonNumber == selectedSeasonNumber
                                PremiumFilterPill(
                                    text = "${season.name} (${season.episodes.size})",
                                    selected = isSel,
                                    onClick = { selectedSeasonNumber = season.seasonNumber }
                                )
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        val activeSeason = seasons.find { it.seasonNumber == selectedSeasonNumber } ?: seasons.first()
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            activeSeason.episodes.forEach { episode ->
                                EpisodeRowCard(
                                    episode = episode,
                                    fallbackCover = bannerUrl,
                                    onClick = {
                                        val baseSource = selectedSource ?: ContentSourceUiModel(
                                            compositeId = mediaItem.compositeId,
                                            serverId = mediaItem.serverId,
                                            serverName = "Servidor #${mediaItem.serverId}",
                                            connectionStatus = ConnectionStatus.ONLINE,
                                            isAvailable = true,
                                            streamUrl = episode.streamUrl
                                        )
                                        onRegisterEpisode(episode)
                                        val episodeSource = baseSource.copy(streamUrl = episode.streamUrl)
                                        val isSameSavedEp = watchHistory?.seasonNumber == episode.seasonNumber &&
                                            watchHistory.episodeNumber == episode.episodeNumber &&
                                            !watchHistory.isCompleted
                                        val resumeEpMs = if (isSameSavedEp) (watchHistory?.positionMs ?: 0L) else 0L
                                        val epLabel = "${mediaItem.title} • T${episode.seasonNumber}E${episode.episodeNumber.toString().padStart(2, '0')}"
                                        onPlayFromSource(episodeSource, resumeEpMs, epLabel)
                                    }
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(22.dp))
            }
        }
    }
}

@Composable
private fun EpisodeRowCard(
    episode: SeriesEpisodeItem,
    fallbackCover: String?,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val thumb = episode.thumbnailUrl?.takeIf { it.isNotBlank() } ?: fallbackCover

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(BgGraphite)
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = if (isFocused) AccentRed else BorderSubtle,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .width(106.dp)
                .height(62.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(BgGraphiteLight),
            contentAlignment = Alignment.Center
        ) {
            if (!thumb.isNullOrBlank()) {
                val perf = remember(context) { DevicePerformanceProfile.get(context) }
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(thumb)
                        .size(perf.posterThumbWidthPx, perf.logoSizePx)
                        .crossfade(perf.enableCrossfade)
                        .build(),
                    contentDescription = episode.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .background(Color.Black.copy(alpha = 0.65f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "E${episode.episodeNumber.toString().padStart(2, '0')} • ${episode.title}",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!episode.duration.isNullOrBlank()) {
                Text(
                    text = episode.duration,
                    color = TextSecondary,
                    fontSize = 11.sp
                )
            }
            if (!episode.plot.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = episode.plot,
                    color = TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SmartSearchScreen(
    viewModel: WebplayMainViewModel,
    servers: List<ServerEntity>,
    onClose: () -> Unit,
    onSelectItem: (MediaItemEntity) -> Unit
) {
    val rawQuery by viewModel.rawSearchQuery.collectAsState()
    val searchState by viewModel.searchUiState.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeepBlack)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Color.White)
            }
            OutlinedTextField(
                value = rawQuery,
                onValueChange = viewModel::updateSearchQuery,
                singleLine = true,
                placeholder = { Text("Buscar filmes, séries ou canais...", color = TextSecondary, fontSize = 14.sp) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = AccentRed) },
                trailingIcon = {
                    if (rawQuery.isNotEmpty()) {
                        IconButton(onClick = viewModel::clearSearch) {
                            Icon(Icons.Default.Close, contentDescription = "Limpar", tint = TextSecondary)
                        }
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = BgGraphite,
                    unfocusedContainerColor = BgGraphite,
                    focusedBorderColor = AccentRed,
                    unfocusedBorderColor = BorderSubtle,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            )
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                PremiumFilterPill(
                    text = "Tudo",
                    selected = searchState.selectedMediaType == null,
                    onClick = { viewModel.selectSearchMediaType(null) }
                )
            }
            items(MediaType.entries) { mType ->
                PremiumFilterPill(
                    text = mType.label,
                    selected = searchState.selectedMediaType == mType,
                    onClick = { viewModel.selectSearchMediaType(mType) }
                )
            }
        }

        if (servers.size > 1) {
            Spacer(Modifier.height(6.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    PremiumFilterPill(
                        text = "Todos Servidores",
                        selected = searchState.selectedServerId == null,
                        onClick = { viewModel.selectSearchServer(null) }
                    )
                }
                items(servers.filter { it.isActive }) { srv ->
                    PremiumFilterPill(
                        text = srv.customName,
                        selected = searchState.selectedServerId == srv.id,
                        onClick = { viewModel.selectSearchServer(srv.id) }
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        if (rawQuery.isBlank()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Digite o nome de um filme, série ou canal ao vivo.",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
            }
        } else if (searchState.results.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Nenhum resultado encontrado para \"${rawQuery.trim()}\".",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 118.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(searchState.results, key = { it.compositeId }) { item ->
                    PosterMediaCard(
                        item = item,
                        onClick = { onSelectItem(item) }
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveChannelsScreen(
    viewModel: WebplayMainViewModel,
    servers: List<ServerEntity>,
    selectedServerId: Long?,
    favoriteKeys: Set<String>,
    onSelectServer: (Long?) -> Unit,
    onToggleFavorite: (MediaItemEntity) -> Unit,
    onPlayChannel: (MediaItemEntity) -> Unit,
    onOpenGuide: () -> Unit,
    onOpenSearch: () -> Unit,
    onBack: () -> Unit
) {
    val homeState by viewModel.uiState.collectAsState()
    val epgNowNextMap by viewModel.epgNowNextMap.collectAsState()
    var epgClockMs by remember { mutableStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            epgClockMs = System.currentTimeMillis()
        }
    }
    var selectedCategory by remember { mutableStateOf<String?>(null) }
    var channels by remember { mutableStateOf<List<MediaItemEntity>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var hasMore by remember { mutableStateOf(true) }

    val channelCategories = remember(homeState.categories) {
        homeState.categories.map { it.category }.distinct()
    }

    suspend fun loadPage(reset: Boolean) {
        if (!reset && (isLoading || !hasMore)) return
        isLoading = true
        val offset = if (reset) 0 else channels.size
        val page = viewModel.loadLiveChannelsPage(
            serverId = selectedServerId,
            category = selectedCategory,
            offset = offset,
            limit = 40
        )
        channels = if (reset) page else (channels + page).distinctBy {
            it.logicalChannelKey.ifBlank { it.compositeId }
        }
        hasMore = page.size >= 40
        isLoading = false
        viewModel.loadEpgForChannels(page)
    }

    LaunchedEffect(selectedServerId, selectedCategory, homeState.totalCatalogCount) {
        loadPage(reset = true)
    }

    Column(modifier = Modifier.fillMaxSize().background(BgDeepBlack)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Color.White)
                }
                Text(
                    text = "Canais ao Vivo",
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Black
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = onOpenGuide,
                    border = BorderStroke(1.dp, AccentRed.copy(alpha = 0.7f)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Default.CalendarMonth, contentDescription = null, tint = AccentRed, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Guia TV", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                IconButton(onClick = onOpenSearch) {
                    Icon(Icons.Default.Search, contentDescription = "Buscar canal", tint = Color.White)
                }
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                PremiumFilterPill(
                    text = "Todos Servidores",
                    selected = selectedServerId == null,
                    onClick = { onSelectServer(null) }
                )
            }
            items(servers.filter { it.isActive }) { srv ->
                PremiumFilterPill(
                    text = srv.customName,
                    selected = selectedServerId == srv.id,
                    statusOnline = srv.connectionStatus == ConnectionStatus.ONLINE,
                    onClick = { onSelectServer(srv.id) }
                )
            }
        }

        if (channelCategories.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    PremiumFilterPill(
                        text = "Todas Categorias",
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null }
                    )
                }
                items(channelCategories) { cat ->
                    PremiumFilterPill(
                        text = cat,
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat }
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        if (channels.isEmpty() && !isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Nenhum canal ao vivo encontrado.", color = TextSecondary)
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(channels, key = { _, ch -> ch.compositeId }) { idx, ch ->
                    if (idx >= channels.size - 6 && hasMore && !isLoading) {
                        LaunchedEffect(channels.size) { loadPage(reset = false) }
                    }
                    val isFav = viewModel.contentGroupKey(ch) in favoriteKeys
                    LiveChannelRowCard(
                        channel = ch,
                        epgInfo = epgNowNextMap[ch.compositeId],
                        nowMs = epgClockMs,
                        isFavorite = isFav,
                        onToggleFavorite = { onToggleFavorite(ch) },
                        onClick = { onPlayChannel(ch) }
                    )
                }
            }
        }
    }
}

@Composable
private fun LiveChannelRowCard(
    channel: MediaItemEntity,
    epgInfo: ChannelEpgNowNext?,
    nowMs: Long,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val channelFocusRequester = remember { FocusRequester() }
    val favFocusRequester = remember { FocusRequester() }
    val channelInteraction = remember { MutableInteractionSource() }
    val isChannelFocused by channelInteraction.collectIsFocusedAsState()
    val favInteraction = remember { MutableInteractionSource() }
    val isFavFocused by favInteraction.collectIsFocusedAsState()
    val displayName = channel.logicalChannelName.ifBlank { channel.title }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(BgGraphite)
            .border(
                width = if (isChannelFocused || isFavFocused) 2.dp else 1.dp,
                color = when {
                    isChannelFocused -> AccentRed
                    isFavFocused -> Color.White
                    else -> BorderSubtle
                },
                shape = RoundedCornerShape(10.dp)
            )
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Área principal focável para sintonizar o canal (seta direita vai para Favoritar, OK/ENTER abre o canal)
        Row(
            modifier = Modifier
                .weight(1f)
                .focusRequester(channelFocusRequester)
                .focusProperties { right = favFocusRequester }
                .onPreviewKeyEvent { keyEvent ->
                    val isConfirm = keyEvent.key == Key.Enter ||
                        keyEvent.key == Key.DirectionCenter ||
                        keyEvent.key == Key.NumPadEnter
                    when {
                        keyEvent.type == KeyEventType.KeyDown && keyEvent.key == Key.DirectionRight -> {
                            runCatching { favFocusRequester.requestFocus() }
                            true
                        }
                        isConfirm && keyEvent.type == KeyEventType.KeyDown && keyEvent.nativeKeyEvent.repeatCount == 0 -> {
                            onClick()
                            true
                        }
                        isConfirm -> true
                        else -> false
                    }
                }
                .clip(RoundedCornerShape(8.dp))
                .background(if (isChannelFocused) AccentRed.copy(alpha = 0.22f) else Color.Transparent)
                .border(
                    width = if (isChannelFocused) 1.5.dp else 0.dp,
                    color = if (isChannelFocused) Color.White else Color.Transparent,
                    shape = RoundedCornerShape(8.dp)
                )
                .clickable(interactionSource = channelInteraction, indication = null, onClick = onClick)
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(BgGraphiteLight),
                contentAlignment = Alignment.Center
            ) {
                if (!channel.posterUrl.isNullOrBlank()) {
                    val perf = remember(context) { DevicePerformanceProfile.get(context) }
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(channel.posterUrl)
                            .size(perf.logoSizePx, perf.logoSizePx)
                            .crossfade(perf.enableCrossfade)
                            .build(),
                        contentDescription = displayName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(4.dp)
                    )
                } else {
                    Icon(Icons.Default.LiveTv, contentDescription = null, tint = AccentRed)
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = displayName,
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (channel.qualityLabel.isNotBlank()) {
                        Surface(
                            color = AccentRed.copy(alpha = 0.22f),
                            shape = RoundedCornerShape(4.dp),
                            border = BorderStroke(1.dp, AccentRed.copy(alpha = 0.6f))
                        ) {
                            Text(
                                text = channel.qualityLabel,
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                val currentProg = epgInfo?.current
                val nextProg = epgInfo?.next
                if (currentProg != null) {
                    Spacer(Modifier.height(3.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = currentProg.title,
                            color = Color.White.copy(alpha = 0.92f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Text(
                            text = "${EpgRepository.formatTimeLocal(currentProg.startTimeMs)}–${EpgRepository.formatTimeLocal(currentProg.endTimeMs)}",
                            color = TextSecondary,
                            fontSize = 10.sp
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color.White.copy(alpha = 0.16f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(epgInfo.progressFraction(nowMs))
                                .fillMaxHeight()
                                .background(AccentRed)
                        )
                    }
                    if (nextProg != null) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "A seguir: ${EpgRepository.formatTimeLocal(nextProg.startTimeMs)} ${nextProg.title}",
                            color = TextSecondary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Programação indisponível",
                        color = TextSecondary.copy(alpha = 0.78f),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Botão Favoritar independente e navegável por D-pad (seta esquerda volta para o canal, OK/ENTER favorita)
        Box(
            modifier = Modifier
                .size(44.dp)
                .scale(if (isFavFocused) 1.12f else 1f)
                .focusRequester(favFocusRequester)
                .focusProperties { left = channelFocusRequester }
                .onPreviewKeyEvent { keyEvent ->
                    val isConfirm = keyEvent.key == Key.Enter ||
                        keyEvent.key == Key.DirectionCenter ||
                        keyEvent.key == Key.NumPadEnter
                    when {
                        keyEvent.type == KeyEventType.KeyDown && keyEvent.key == Key.DirectionLeft -> {
                            runCatching { channelFocusRequester.requestFocus() }
                            true
                        }
                        isConfirm && keyEvent.type == KeyEventType.KeyDown && keyEvent.nativeKeyEvent.repeatCount == 0 -> {
                            onToggleFavorite()
                            true
                        }
                        isConfirm -> true
                        else -> false
                    }
                }
                .clip(CircleShape)
                .background(
                    when {
                        isFavFocused -> AccentRed
                        isFavorite -> AccentRed.copy(alpha = 0.24f)
                        else -> BgGraphiteLight
                    }
                )
                .border(
                    width = if (isFavFocused) 2.5.dp else 1.dp,
                    color = when {
                        isFavFocused -> Color.White
                        isFavorite -> AccentRed
                        else -> BorderSubtle
                    },
                    shape = CircleShape
                )
                .clickable(interactionSource = favInteraction, indication = null, onClick = onToggleFavorite),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isFavorite) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                contentDescription = "Favoritar",
                tint = if (isFavorite || isFavFocused) Color.White else TextSecondary,
                modifier = Modifier.size(21.dp)
            )
        }
    }
}

@Composable
private fun MyListScreen(
    viewModel: WebplayMainViewModel,
    onOpenItem: (MediaItemEntity) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val favState by viewModel.favoritesUiState.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeepBlack)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Color.White)
            }
            Text(
                text = "Minha Lista (${favState.items.size})",
                color = Color.White,
                fontSize = 19.sp,
                fontWeight = FontWeight.Black
            )
        }

        OutlinedTextField(
            value = favState.searchQuery,
            onValueChange = viewModel::setFavoriteSearchQuery,
            singleLine = true,
            placeholder = { Text("Filtrar favoritos...", color = TextSecondary, fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextSecondary) },
            trailingIcon = {
                if (favState.searchQuery.isNotEmpty()) {
                    IconButton(onClick = { viewModel.setFavoriteSearchQuery("") }) {
                        Icon(Icons.Default.Close, contentDescription = "Limpar", tint = TextSecondary)
                    }
                }
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = BgGraphite,
                unfocusedContainerColor = BgGraphite,
                focusedBorderColor = AccentRed,
                unfocusedBorderColor = BorderSubtle,
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White
            ),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        )

        Spacer(Modifier.height(8.dp))

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                PremiumFilterPill(
                    text = "Todos",
                    selected = favState.selectedType == null,
                    onClick = { viewModel.setFavoriteTypeFilter(null) }
                )
            }
            items(MediaType.entries) { mType ->
                PremiumFilterPill(
                    text = mType.label,
                    selected = favState.selectedType == mType,
                    onClick = { viewModel.setFavoriteTypeFilter(mType) }
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        if (favState.items.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    text = "Nenhum item salvo na sua lista.",
                    color = TextSecondary,
                    fontSize = 14.sp
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 122.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(favState.items, key = { it.contentGroupKey }) { fav ->
                    val context = LocalContext.current
                    Column(
                        modifier = Modifier
                            .clickable {
                                scope.launch {
                                    val resolved = viewModel.resolveFavoriteToMediaItem(fav)
                                    if (resolved != null) onOpenItem(resolved)
                                }
                            }
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(178.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(BgGraphite)
                                .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp))
                        ) {
                            if (!fav.posterUrl.isNullOrBlank()) {
                                val perf = remember(context) { DevicePerformanceProfile.get(context) }
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(fav.posterUrl)
                                        .size(perf.posterThumbWidthPx, perf.posterThumbHeightPx)
                                        .crossfade(perf.enableCrossfade)
                                        .build(),
                                    contentDescription = fav.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                MediaFallbackIcon(fav.type)
                            }
                            IconButton(
                                onClick = { viewModel.removeFavorite(fav.contentGroupKey) },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                                    .size(30.dp)
                                    .background(Color.Black.copy(alpha = 0.65f), CircleShape)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Remover",
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(5.dp))
                        Text(
                            text = fav.title,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ServersManagementScreen(
    servers: List<ServerEntity>,
    syncProgressMap: Map<Long, SyncProgressState>,
    totalCatalogCount: Int,
    parentalState: ParentalControlState,
    sessionState: WebplaySessionState,
    syncSettings: CatalogSyncSettingsState,
    epgSources: List<EpgSourceEntity>,
    epgSyncState: com.clica.webplay.data.repository.EpgSyncUiState,
    epgTestResult: com.clica.webplay.data.remote.EpgTestResult?,
    onSaveEpgSource: (Long, String, String, Long?) -> Unit,
    onDeleteEpgSource: (Long) -> Unit,
    onSyncEpgSource: (Long) -> Unit,
    onSyncAllEpg: () -> Unit,
    onTestEpgUrl: (String) -> Unit,
    onClearEpgTest: () -> Unit,
    onAddAutoServerEpg: (ServerEntity) -> Unit,
    onSelectEpgFrequency: (EpgSyncFrequency) -> Unit,
    onSelectSyncFrequency: (SyncFrequency) -> Unit,
    onToggleSyncWifiOnly: (Boolean) -> Unit,
    onTriggerManualSync: () -> Unit,
    onSyncCentralPanel: () -> Unit,
    onLogoutAccount: () -> Unit,
    onAddServer: (String, String, String, String) -> Unit,
    onUpdateServer: (ServerEntity, String, String, String, String) -> Unit,
    onToggleActive: (ServerEntity, Boolean) -> Unit,
    onRefreshServer: (ServerEntity) -> Unit,
    onRefreshAll: () -> Unit,
    onDeleteServer: (ServerEntity) -> Unit,
    onSetupParentalPin: (String, String, String, String) -> Result<Unit>,
    onSetParentalEnabled: (Boolean, String?) -> Result<Unit>,
    onChangeParentalPin: (String, String, String) -> Result<Unit>,
    onResetParentalPin: (String, String, String) -> Result<Unit>,
    onUnlockParentalTemp: (String) -> Boolean,
    onLockParentalNow: () -> Unit,
    onBack: () -> Unit
) {
    var showFormDialog by remember { mutableStateOf(false) }
    var editingServer by remember { mutableStateOf<ServerEntity?>(null) }
    var serverToDelete by remember { mutableStateOf<ServerEntity?>(null) }
    var showParentalDialog by remember { mutableStateOf(false) }
    var pendingNewServerName by remember { mutableStateOf<String?>(null) }

    val activeSyncEntries = remember(syncProgressMap, servers) {
        syncProgressMap.entries.filter { it.value.isSyncing }
    }
    val hasAnySyncing = activeSyncEntries.isNotEmpty() || servers.any { it.connectionStatus == ConnectionStatus.SYNCING }

    LaunchedEffect(hasAnySyncing, servers.size) {
        if (hasAnySyncing) {
            pendingNewServerName = null
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeepBlack),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Color.White)
                    }
                    Column {
                        Text(
                            text = "Servidores",
                            color = Color.White,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = "$totalCatalogCount itens indexados",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = onRefreshAll,
                        border = BorderStroke(1.dp, BorderSubtle),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Sincronizar", color = Color.White, fontSize = 12.sp)
                    }

                    Button(
                        onClick = {
                            editingServer = null
                            showFormDialog = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentRed),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Novo", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (sessionState.isAuthenticated) {
            item(key = "central_account_card") {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    color = BgGraphite,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, AccentRed.copy(alpha = 0.55f))
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Conta WEBPLAY: ${sessionState.clientName.ifBlank { sessionState.clientLogin }}",
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Login: ${sessionState.clientLogin} • ${sessionState.deviceName}",
                                    color = TextSecondary,
                                    fontSize = 12.sp
                                )
                                if (!sessionState.clientExpiresAt.isNullOrBlank()) {
                                    Text(
                                        text = "Vencimento: ${sessionState.clientExpiresAt}",
                                        color = TextSecondary,
                                        fontSize = 11.sp
                                    )
                                }
                                if (!sessionState.lastSyncMessage.isNullOrBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = sessionState.lastSyncMessage!!,
                                        color = StatusOnline,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onSyncCentralPanel,
                                colors = ButtonDefaults.buttonColors(containerColor = AccentRed),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Default.CloudSync, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Sincronizar Painel", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = onLogoutAccount,
                                border = BorderStroke(1.dp, BorderSubtle),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text("Sair da Conta", color = StatusOffline, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        if (pendingNewServerName != null || hasAnySyncing) {
            item(key = "global_sync_banner") {
                val activeSync = activeSyncEntries.firstOrNull()?.value
                val bannerTitle = when {
                    pendingNewServerName != null -> "Adicionando servidor \"${pendingNewServerName}\"..."
                    activeSync != null -> activeSync.stage.ifBlank { "Carregando lista do servidor..." }
                    else -> "Sincronizando catálogo do servidor..."
                }
                val bannerDetail = if (activeSync != null) {
                    "Canais: ${activeSync.channelsReceived} • Filmes: ${activeSync.moviesReceived} • Séries: ${activeSync.seriesReceived}"
                } else {
                    "Aguarde, conectando e baixando a lista..."
                }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    color = AccentRed.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, AccentRed.copy(alpha = 0.65f))
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                color = AccentRed,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = bannerTitle,
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = bannerDetail,
                                    color = TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            color = AccentRed,
                            trackColor = BgGraphiteLight,
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                        )
                    }
                }
            }
        }

        items(servers, key = { it.id }) { srv ->
            val syncState = syncProgressMap[srv.id]
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                color = BgGraphite,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, BorderSubtle)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .background(
                                        when (srv.connectionStatus) {
                                            ConnectionStatus.ONLINE -> StatusOnline
                                            ConnectionStatus.SYNCING -> Color(0xFFF59E0B)
                                            else -> StatusOffline
                                        },
                                        CircleShape
                                    )
                            )
                            Text(
                                text = srv.customName,
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Switch(
                            checked = srv.isActive,
                            onCheckedChange = { onToggleActive(srv, it) },
                            colors = SwitchDefaults.colors(checkedTrackColor = AccentRed)
                        )
                    }

                    Text(
                        text = srv.hostUrl,
                        color = TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(Modifier.height(6.dp))

                    Text(
                        text = "Filmes: ${srv.moviesCount} • Séries: ${srv.seriesCount} • Canais: ${srv.channelsCount}",
                        color = TextSecondary,
                        fontSize = 11.sp
                    )

                    if ((syncState != null && syncState.isSyncing) || srv.connectionStatus == ConnectionStatus.SYNCING) {
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            color = AccentRed,
                            trackColor = BgGraphiteLight,
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = syncState?.stage ?: "Carregando lista do servidor...",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (syncState != null && (syncState.channelsReceived > 0 || syncState.moviesReceived > 0 || syncState.seriesReceived > 0)) {
                            Text(
                                text = "Carregados: ${syncState.channelsReceived} canais • ${syncState.moviesReceived} filmes • ${syncState.seriesReceived} séries",
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    } else if (syncState?.errorMessage != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = syncState.errorMessage,
                            color = StatusOffline,
                            fontSize = 11.sp
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onRefreshServer(srv) },
                            border = BorderStroke(1.dp, BorderSubtle),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Atualizar", color = Color.White, fontSize = 12.sp)
                        }

                        OutlinedButton(
                            onClick = {
                                editingServer = srv
                                showFormDialog = true
                            },
                            border = BorderStroke(1.dp, BorderSubtle),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Editar", color = Color.White, fontSize = 12.sp)
                        }

                        IconButton(onClick = { serverToDelete = srv }) {
                            Icon(Icons.Default.Delete, contentDescription = "Excluir", tint = StatusOffline)
                        }
                    }
                }
            }
        }

        item(key = "epg_settings_section") {
            Spacer(Modifier.height(12.dp))
            EpgSettingsSection(
                epgSources = epgSources,
                epgSyncState = epgSyncState,
                epgTestResult = epgTestResult,
                servers = servers,
                epgFrequency = syncSettings.epgFrequency,
                nextEpgSyncTimestamp = syncSettings.nextEpgScheduledSyncTimestamp,
                onSelectEpgFrequency = onSelectEpgFrequency,
                onSaveSource = onSaveEpgSource,
                onDeleteSource = onDeleteEpgSource,
                onSyncSource = onSyncEpgSource,
                onSyncAllEpg = onSyncAllEpg,
                onTestUrl = onTestEpgUrl,
                onClearTestResult = onClearEpgTest,
                onAddAutoServerEpg = onAddAutoServerEpg
            )
        }

        item(key = "auto_sync_settings_card") {
            Spacer(Modifier.height(12.dp))
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                color = BgGraphite,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, BorderSubtle)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Schedule,
                                contentDescription = null,
                                tint = AccentRed,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "Atualização automática da lista",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Button(
                            onClick = onTriggerManualSync,
                            enabled = !hasAnySyncing,
                            colors = ButtonDefaults.buttonColors(containerColor = AccentRed),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = if (hasAnySyncing) "Atualizando..." else "Atualizar agora",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(SyncFrequency.entries, key = { it.key }) { freq ->
                            PremiumFilterPill(
                                text = freq.label,
                                selected = syncSettings.frequency == freq,
                                onClick = { onSelectSyncFrequency(freq) }
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Atualizar somente via Wi-Fi",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Economiza dados móveis em atualizações automáticas",
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = syncSettings.wifiOnly,
                            onCheckedChange = onToggleSyncWifiOnly,
                            colors = SwitchDefaults.colors(checkedTrackColor = AccentRed)
                        )
                    }

                    HorizontalDivider(
                        color = BorderSubtle,
                        modifier = Modifier.padding(vertical = 10.dp)
                    )

                    Text(
                        text = "Última atualização: ${CatalogSyncManager.formatTimestamp(syncSettings.lastSyncTimestamp)}",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (syncSettings.frequency == SyncFrequency.MANUAL) {
                            "Próxima atualização prevista: Desativada (somente manual)"
                        } else {
                            "Próxima atualização prevista: ${CatalogSyncManager.formatTimestamp(syncSettings.nextScheduledSyncTimestamp)}"
                        },
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }

        item {
            Spacer(Modifier.height(12.dp))
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                color = BgGraphite,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, BorderSubtle)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Controle Parental (PIN)",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = when {
                                !parentalState.hasPin -> "Não configurado — toque para definir PIN e recuperação"
                                parentalState.isLocked -> "Bloqueio ativo — conteúdo adulto oculto"
                                else -> "Configurado e desbloqueado temporariamente"
                            },
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { showParentalDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = BgGraphiteLight),
                        border = BorderStroke(1.dp, BorderSubtle)
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null, tint = AccentRed, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Configurar", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    if (showFormDialog) {
        ServerFormDialog(
            initialServer = editingServer,
            onDismiss = {
                showFormDialog = false
                editingServer = null
            },
            onSave = { name, host, user, pass ->
                val currentEdit = editingServer
                pendingNewServerName = name
                if (currentEdit != null) {
                    onUpdateServer(currentEdit, name, host, user, pass)
                } else {
                    onAddServer(name, host, user, pass)
                }
                showFormDialog = false
                editingServer = null
            }
        )
    }

    if (serverToDelete != null) {
        val target = serverToDelete!!
        AlertDialog(
            onDismissRequest = { serverToDelete = null },
            containerColor = BgGraphite,
            title = { Text("Remover servidor?", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Deseja excluir \"${target.customName}\" e todos os itens sincronizados dele?",
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteServer(target)
                        serverToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusOffline)
                ) {
                    Text("Excluir", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { serverToDelete = null }) {
                    Text("Cancelar", color = TextSecondary)
                }
            }
        )
    }

    if (showParentalDialog) {
        ParentalControlSettingsDialog(
            parentalState = parentalState,
            onDismiss = { showParentalDialog = false },
            onSetupPin = onSetupParentalPin,
            onSetEnabled = onSetParentalEnabled,
            onChangePin = onChangeParentalPin,
            onResetPin = onResetParentalPin,
            onUnlockTemp = onUnlockParentalTemp,
            onLockNow = onLockParentalNow
        )
    }
}

@Composable
private fun ServerFormDialog(
    initialServer: ServerEntity?,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String) -> Unit
) {
    var name by remember(initialServer) { mutableStateOf(initialServer?.customName ?: "") }
    var host by remember(initialServer) { mutableStateOf(initialServer?.hostUrl ?: "") }
    var user by remember(initialServer) { mutableStateOf(initialServer?.username ?: "") }
    var pass by remember(initialServer) { mutableStateOf(initialServer?.password ?: "") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BgGraphite,
        title = {
            Text(
                text = if (initialServer != null) "Editar Servidor" else "Adicionar Servidor",
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; errorMsg = null },
                    singleLine = true,
                    label = { Text("Nome do Servidor", color = TextSecondary) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentRed,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    )
                )
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it; errorMsg = null },
                    singleLine = true,
                    label = { Text("URL / Host ou link M3U", color = TextSecondary) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentRed,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    )
                )
                OutlinedTextField(
                    value = user,
                    onValueChange = { user = it; errorMsg = null },
                    singleLine = true,
                    label = { Text("Usuário (opcional p/ M3U direto)", color = TextSecondary) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentRed,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    )
                )
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it; errorMsg = null },
                    singleLine = true,
                    label = { Text("Senha (opcional p/ M3U direto)", color = TextSecondary) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentRed,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    )
                )
                if (errorMsg != null) {
                    Text(errorMsg!!, color = StatusOffline, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isBlank() || host.isBlank()) {
                        errorMsg = "Informe pelo menos o nome e a URL do servidor."
                    } else {
                        onSave(name.trim(), host.trim(), user.trim(), pass.trim())
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = AccentRed)
            ) {
                Text("Salvar", color = Color.White, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = TextSecondary)
            }
        }
    )
}

@OptIn(UnstableApi::class)
@Composable
private fun WebplayPlayerScreen(
    viewModel: WebplayMainViewModel,
    servers: List<ServerEntity>,
    selectedServerId: Long?,
    mediaItem: MediaItemEntity,
    displayTitle: String,
    initialSource: ContentSourceUiModel,
    compatibleSources: List<ContentSourceUiModel>,
    startPositionMs: Long,
    isFavorite: Boolean,
    onSelectServer: (Long?) -> Unit,
    onSwitchChannel: (MediaItemEntity) -> Unit,
    onToggleFavorite: () -> Unit,
    onSaveProgress: (Long, Long, Long) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val isLiveChannel = mediaItem.type == MediaType.LIVE_CHANNEL

    var currentSource by remember(mediaItem.compositeId, initialSource.compositeId) {
        mutableStateOf(initialSource)
    }
    var previousWorkingSource by remember(mediaItem.compositeId) {
        mutableStateOf<ContentSourceUiModel?>(null)
    }
    var failedUrls by remember(mediaItem.compositeId) {
        mutableStateOf(setOf<String>())
    }
    var failedCompositeIds by remember(mediaItem.compositeId) {
        mutableStateOf(setOf<String>())
    }
    var statusNotice by remember(mediaItem.compositeId) {
        mutableStateOf<String?>(null)
    }
    var isBuffering by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(true) }
    var showControls by remember { mutableStateOf(true) }
    var showQualitySheet by remember { mutableStateOf(false) }
    var showAudioSheet by remember { mutableStateOf(false) }
    var showEpgOverlay by remember { mutableStateOf(false) }
    var liveEpgInfo by remember(mediaItem.compositeId) { mutableStateOf<ChannelEpgNowNext?>(null) }
    var liveEpgNowMs by remember { mutableStateOf(System.currentTimeMillis()) }

    LaunchedEffect(mediaItem.compositeId, isLiveChannel) {
        if (isLiveChannel) {
            while (true) {
                liveEpgNowMs = System.currentTimeMillis()
                liveEpgInfo = viewModel.getChannelEpgNowNext(mediaItem)
                delay(30_000L)
            }
        }
    }
    var currentPositionMs by remember { mutableStateOf(startPositionMs) }
    var lastPositionMs by remember { mutableStateOf(startPositionMs) }
    var durationMs by remember { mutableStateOf(0L) }
    var hasAppliedInitialSeek by remember(mediaItem.compositeId, currentSource.streamUrl) {
        mutableStateOf(false)
    }
    var audioTracks by remember { mutableStateOf<List<Pair<String, TrackSelectionOverride>>>(emptyList()) }
    var selectedAudioLabel by remember { mutableStateOf("Padrão") }

    val availableQualitySources = remember(compatibleSources, initialSource) {
        if (compatibleSources.isNotEmpty()) compatibleSources else listOf(initialSource)
    }
    val latestQualitySources by rememberUpdatedState(availableQualitySources)
    val latestIsLiveChannel by rememberUpdatedState(isLiveChannel)
    val latestDisplayTitle by rememberUpdatedState(displayTitle)
    val latestInitialSource by rememberUpdatedState(initialSource)

    DisposableEffect(activity) {
        val prevOrientation = activity?.requestedOrientation
        val window = activity?.window
        if (activity != null) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
            if (activity != null && prevOrientation != null) {
                activity.requestedOrientation = prevOrientation
            }
        }
    }

    val deviceProfile = remember(context) { DevicePerformanceProfile.get(context) }

    DisposableEffect(Unit) {
        viewModel.setPlaybackActive(true)
        onDispose {
            viewModel.setPlaybackActive(false)
        }
    }

    val exoPlayer = remember(isLiveChannel) {
        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("IPTVSmartersPro")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(12_000)
            .setReadTimeoutMs(25_000)
            .setDefaultRequestProperties(
                mapOf(
                    "Accept" to "*/*",
                    "Connection" to "keep-alive"
                )
            )
        val mediaSourceFactory = DefaultMediaSourceFactory(context)
            .setDataSourceFactory(httpDataSourceFactory)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                if (isLiveChannel) deviceProfile.liveMinBufferMs else deviceProfile.vodMinBufferMs,
                if (isLiveChannel) deviceProfile.liveMaxBufferMs else deviceProfile.vodMaxBufferMs,
                if (isLiveChannel) deviceProfile.liveBufferForPlaybackMs else deviceProfile.vodBufferForPlaybackMs,
                if (isLiveChannel) deviceProfile.liveBufferAfterRebufferMs else deviceProfile.vodBufferAfterRebufferMs
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .build()
            .apply {
                playWhenReady = true
            }
    }

    fun closePlayerAndSave() {
        val finalPos = exoPlayer.currentPosition.coerceAtLeast(lastPositionMs)
        val finalDur = exoPlayer.duration.coerceAtLeast(0L)
        if (!isLiveChannel) {
            onSaveProgress(currentSource.serverId, finalPos, finalDur)
        }
        onClose()
    }

    BackHandler(enabled = true) {
        when {
            showEpgOverlay -> showEpgOverlay = false
            showQualitySheet -> showQualitySheet = false
            showAudioSheet -> showAudioSheet = false
            else -> closePlayerAndSave()
        }
    }

    var reloadTrigger by remember(mediaItem.compositeId) { mutableStateOf(0) }
    var sameUrlRetryCount by remember(mediaItem.compositeId, currentSource.streamUrl) { mutableStateOf(0) }
    var pendingQuickRetryNonce by remember(mediaItem.compositeId) { mutableStateOf(0) }
    var isPlaybackExhausted by remember(mediaItem.compositeId) { mutableStateOf(false) }
    var autoRecoveryAttempted by remember(mediaItem.compositeId) { mutableStateOf(false) }

    fun retryFromBeginning(isAuto: Boolean = false) {
        isPlaybackExhausted = false
        failedUrls = emptySet()
        failedCompositeIds = emptySet()
        sameUrlRetryCount = 0
        statusNotice = if (isAuto) "Tentando reconectar automaticamente..." else "Reconectando transmissão..."
        currentSource = latestInitialSource
        reloadTrigger++
    }

    fun tryFallbackToNextQuality(
        reasonDetail: String? = null,
        category: PlaybackErrorCategory = PlaybackErrorCategory.UNKNOWN
    ) {
        val failedUrl = currentSource.streamUrl.trim()

        // 0. Reconexão curta (1 tentativa após 2s) na mesma URL para micro-oscilações de rede/servidor
        val canQuickRetry = latestIsLiveChannel &&
            sameUrlRetryCount < 1 &&
            category !in setOf(PlaybackErrorCategory.CODEC, PlaybackErrorCategory.HTTP_AUTH)

        if (canQuickRetry) {
            sameUrlRetryCount++
            val curLabel = currentSource.qualityLabel.ifBlank { currentSource.serverName }
            statusNotice = "Oscilação no sinal — reconectando $curLabel..."
            pendingQuickRetryNonce++
            return
        }

        val updatedFailedUrls = failedUrls + failedUrl
        failedUrls = updatedFailedUrls

        // 1. Para TV ao vivo, alterna o formato (.m3u8 <-> .ts) via Uri.path preservando query params (?token=...)
        val altLiveUrl = if (latestIsLiveChannel) {
            toggleLiveStreamFormatPreservingQuery(failedUrl)?.takeIf { it !in updatedFailedUrls }
        } else null

        if (altLiveUrl != null) {
            val curLabel = currentSource.qualityLabel.ifBlank { currentSource.serverName }
            statusNotice = "Testando formato alternativo em $curLabel..."
            currentSource = currentSource.copy(streamUrl = altLiveUrl)
            return
        }

        // 2. Marca esta qualidade/fonte como esgotada e avança sucessivamente para a próxima qualidade
        val updatedFailedIds = failedCompositeIds + currentSource.compositeId
        failedCompositeIds = updatedFailedIds

        val nextFallback = latestQualitySources.firstOrNull { candidate ->
            val candidateUrl = candidate.streamUrl.trim()
            candidate.isAvailable &&
                candidateUrl.isNotBlank() &&
                candidate.compositeId !in updatedFailedIds &&
                candidateUrl !in updatedFailedUrls &&
                candidateUrl != failedUrl
        }

        if (nextFallback != null) {
            val label = nextFallback.qualityLabel.ifBlank { nextFallback.serverName }
            statusNotice = "Sem sinal — alternando automaticamente para $label (${nextFallback.serverName})..."
            currentSource = nextFallback
        } else {
            isBuffering = false
            isPlaybackExhausted = true
            val suffix = if (!reasonDetail.isNullOrBlank()) " (${category.label}: $reasonDetail)" else " (${category.label})"
            statusNotice = "Transmissão indisponível no momento$suffix."
        }
    }

    LaunchedEffect(pendingQuickRetryNonce) {
        if (pendingQuickRetryNonce > 0) {
            delay(2_000L)
            reloadTrigger++
        }
    }

    val latestIsExhausted by rememberUpdatedState(isPlaybackExhausted)

    // Observa o retorno da conexão de rede (Wi-Fi / Ethernet / Dados) para retomar automaticamente após queda
    DisposableEffect(context) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val mainHandler = Handler(Looper.getMainLooper())
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                mainHandler.post {
                    if (latestIsExhausted) {
                        autoRecoveryAttempted = false
                        retryFromBeginning(isAuto = true)
                    }
                }
            }
        }
        val registered = runCatching {
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm?.registerNetworkCallback(req, callback)
            true
        }.getOrDefault(false)

        onDispose {
            if (registered) {
                runCatching { cm?.unregisterNetworkCallback(callback) }
            }
        }
    }

    // Recuperação automática única após 15s caso todas as qualidades tenham ficado indisponíveis temporariamente
    LaunchedEffect(isPlaybackExhausted) {
        if (isPlaybackExhausted && !autoRecoveryAttempted) {
            delay(15_000L)
            if (isPlaybackExhausted) {
                autoRecoveryAttempted = true
                retryFromBeginning(isAuto = true)
            }
        }
    }

    LaunchedEffect(currentSource.streamUrl, reloadTrigger) {
        val url = currentSource.streamUrl.trim()
        if (url.isNotEmpty()) {
            isBuffering = true
            isPlaybackExhausted = false
            hasAppliedInitialSeek = false
            WebplayPerfMonitor.markChannelTuneStart(latestDisplayTitle)
            val mediaSourceItem = MediaItem.fromUri(url)
            exoPlayer.setMediaItem(mediaSourceItem, /* resetPosition = */ true)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        }
    }

    // Timeout de segurança para TV ao vivo: se ficar travado carregando por 12s sem abrir, tenta reconectar/alternar
    LaunchedEffect(currentSource.streamUrl, reloadTrigger, isBuffering, isLiveChannel) {
        if (isLiveChannel && isBuffering && currentSource.streamUrl.isNotBlank()) {
            delay(12_000L)
            if (isBuffering && exoPlayer.playbackState != Player.STATE_READY) {
                WebplayPerfMonitor.logPlaybackError(latestDisplayTitle, "Timeout 12s", PlaybackErrorCategory.TIMEOUT)
                tryFallbackToNextQuality("12s sem resposta", PlaybackErrorCategory.TIMEOUT)
            }
        }
    }

    // Oculta automaticamente o aviso de troca bem-sucedida após o canal estabilizar
    LaunchedEffect(statusNotice, isBuffering, isPlaying, isPlaybackExhausted) {
        if (statusNotice != null && !isBuffering && isPlaying && !isPlaybackExhausted) {
            delay(3500L)
            statusNotice = null
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    WebplayPerfMonitor.markChannelReady(latestDisplayTitle)
                    isPlaybackExhausted = false
                    autoRecoveryAttempted = false
                    sameUrlRetryCount = 0
                    previousWorkingSource = currentSource
                    if (!latestIsLiveChannel && !hasAppliedInitialSeek) {
                        hasAppliedInitialSeek = true
                        val targetSeek = if (lastPositionMs > 0L) lastPositionMs else startPositionMs
                        if (targetSeek > 0L) {
                            exoPlayer.seekTo(targetSeek)
                        }
                    }
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                }
                if (!latestIsLiveChannel && (playbackState == Player.STATE_ENDED || playbackState == Player.STATE_IDLE)) {
                    val pos = exoPlayer.currentPosition.coerceAtLeast(lastPositionMs)
                    val dur = exoPlayer.duration.coerceAtLeast(0L)
                    lastPositionMs = pos
                    onSaveProgress(currentSource.serverId, pos, dur)
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onTracksChanged(tracks: Tracks) {
                val extracted = mutableListOf<Pair<String, TrackSelectionOverride>>()
                tracks.groups.forEachIndexed { idx, group ->
                    if (group.type == C.TRACK_TYPE_AUDIO) {
                        for (i in 0 until group.length) {
                            val fmt = group.getTrackFormat(i)
                            val lang = fmt.language?.takeIf { it.isNotBlank() }?.uppercase()
                            val labelName = fmt.label?.takeIf { it.isNotBlank() }
                            val title = when {
                                labelName != null && lang != null -> "$labelName ($lang)"
                                labelName != null -> labelName
                                lang != null -> "Áudio $lang #${idx + 1}"
                                else -> "Faixa de Áudio #${idx + 1}"
                            }
                            extracted.add(title to TrackSelectionOverride(group.mediaTrackGroup, i))
                        }
                    }
                }
                audioTracks = extracted
            }

            override fun onPlayerError(error: PlaybackException) {
                lastPositionMs = exoPlayer.currentPosition.coerceAtLeast(lastPositionMs)
                val (category, detail) = classifyPlaybackError(error)
                WebplayPerfMonitor.logPlaybackError(latestDisplayTitle, detail, category)
                tryFallbackToNextQuality(detail, category)
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
        }
    }

    LaunchedEffect(exoPlayer, isLiveChannel, currentSource.serverId) {
        var ticksSinceSave = 0
        while (true) {
            delay(1000L)
            if (!isLiveChannel) {
                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                val dur = exoPlayer.duration.coerceAtLeast(0L)
                currentPositionMs = pos
                if (dur > 0L) durationMs = dur
                if (pos > 0L) lastPositionMs = pos
                ticksSinceSave++
                if (ticksSinceSave >= 10 && pos > 0L) {
                    ticksSinceSave = 0
                    onSaveProgress(currentSource.serverId, pos, dur)
                }
            }
        }
    }

    val playerRootFocusRequester = remember { FocusRequester() }
    var lastControlInteractionTick by remember { mutableStateOf(0) }

    // Lista ordenada de controles navegáveis por ESQUERDA / DIREITA / CIMA / BAIXO / OK no Player
    val controlIds = remember(isLiveChannel, availableQualitySources.size, audioTracks.size) {
        buildList {
            add("BACK")
            if (isLiveChannel) add("GUIDE")
            if (availableQualitySources.size > 1 || isLiveChannel) add("QUALITY")
            if (audioTracks.size > 1) add("AUDIO")
            add("FAVORITE")
            if (!isLiveChannel) add("REWIND")
            add("PLAY_PAUSE")
            if (!isLiveChannel) add("FORWARD")
        }
    }

    var focusedControlId by remember(mediaItem.compositeId, isLiveChannel) {
        mutableStateOf(
            if (isLiveChannel || availableQualitySources.size > 1) "QUALITY" else "PLAY_PAUSE"
        )
    }
    LaunchedEffect(controlIds) {
        if (focusedControlId !in controlIds) {
            focusedControlId = controlIds.firstOrNull { it == "QUALITY" }
                ?: controlIds.firstOrNull { it == "PLAY_PAUSE" }
                ?: controlIds.first()
        }
    }

    var selectedQualityIndex by remember(mediaItem.compositeId) { mutableStateOf(0) }
    var selectedAudioIndex by remember(mediaItem.compositeId) { mutableStateOf(0) }

    fun openQualityOverlay() {
        val activeIdx = availableQualitySources.indexOfFirst { it.streamUrl == currentSource.streamUrl }
        selectedQualityIndex = if (activeIdx >= 0) activeIdx else 0
        showQualitySheet = true
        showAudioSheet = false
        lastControlInteractionTick++
    }

    fun openAudioOverlay() {
        val activeIdx = audioTracks.indexOfFirst { it.first == selectedAudioLabel }
        selectedAudioIndex = if (activeIdx >= 0) activeIdx else 0
        showAudioSheet = true
        showQualitySheet = false
        lastControlInteractionTick++
    }

    fun applyQualityByIndex(idx: Int) {
        val src = availableQualitySources.getOrNull(idx) ?: return
        lastPositionMs = exoPlayer.currentPosition.coerceAtLeast(lastPositionMs)
        statusNotice = null
        failedUrls = failedUrls - src.streamUrl.trim()
        failedCompositeIds = failedCompositeIds - src.compositeId
        currentSource = src
        showQualitySheet = false
        lastControlInteractionTick++
    }

    fun applyAudioByIndex(idx: Int) {
        val pair = audioTracks.getOrNull(idx) ?: return
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
            .buildUpon()
            .setOverrideForType(pair.second)
            .build()
        selectedAudioLabel = pair.first
        showAudioSheet = false
        lastControlInteractionTick++
    }

    fun executeControlAction(controlId: String) {
        lastControlInteractionTick++
        when (controlId) {
            "BACK" -> closePlayerAndSave()
            "GUIDE" -> showEpgOverlay = true
            "QUALITY" -> openQualityOverlay()
            "AUDIO" -> if (audioTracks.isNotEmpty()) openAudioOverlay()
            "FAVORITE" -> onToggleFavorite()
            "REWIND" -> {
                val next = (exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)
                exoPlayer.seekTo(next)
                currentPositionMs = next
                lastPositionMs = next
            }
            "PLAY_PAUSE" -> {
                if (isPlaybackExhausted) {
                    retryFromBeginning(isAuto = false)
                } else if (exoPlayer.isPlaying) {
                    exoPlayer.pause()
                    if (!isLiveChannel) {
                        onSaveProgress(
                            currentSource.serverId,
                            exoPlayer.currentPosition.coerceAtLeast(0L),
                            exoPlayer.duration.coerceAtLeast(0L)
                        )
                    }
                } else {
                    exoPlayer.play()
                }
            }
            "FORWARD" -> {
                val maxDur = exoPlayer.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
                val next = (exoPlayer.currentPosition + 10_000L).coerceAtMost(maxDur)
                exoPlayer.seekTo(next)
                currentPositionMs = next
                lastPositionMs = next
            }
        }
    }

    val qualityRowState = rememberLazyListState()
    val audioRowState = rememberLazyListState()

    LaunchedEffect(showQualitySheet, selectedQualityIndex) {
        if (showQualitySheet && selectedQualityIndex in availableQualitySources.indices) {
            runCatching { qualityRowState.animateScrollToItem(selectedQualityIndex) }
        }
    }

    LaunchedEffect(showAudioSheet, selectedAudioIndex) {
        if (showAudioSheet && selectedAudioIndex in audioTracks.indices) {
            runCatching { audioRowState.animateScrollToItem(selectedAudioIndex) }
        }
    }

    fun handleHardwareRemoteKeyEvent(event: AndroidKeyEvent): Boolean {
        if (showEpgOverlay) return false

        val code = event.keyCode
        val isConfirm = code == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
            code == AndroidKeyEvent.KEYCODE_ENTER ||
            code == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER ||
            code == AndroidKeyEvent.KEYCODE_BUTTON_A ||
            code == AndroidKeyEvent.KEYCODE_SPACE
        val isLeft = code == AndroidKeyEvent.KEYCODE_DPAD_LEFT
        val isRight = code == AndroidKeyEvent.KEYCODE_DPAD_RIGHT
        val isUp = code == AndroidKeyEvent.KEYCODE_DPAD_UP
        val isDown = code == AndroidKeyEvent.KEYCODE_DPAD_DOWN
        val isPlayPauseKey = code == AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        val isHandledKey = isConfirm || isLeft || isRight || isUp || isDown || isPlayPauseKey

        if (!isHandledKey) return false

        // Consome ACTION_UP para evitar disparo duplicado ou perda de foco na TV Box
        if (event.action != AndroidKeyEvent.ACTION_DOWN) {
            return true
        }

        lastControlInteractionTick++

        if (isPlayPauseKey && event.repeatCount == 0) {
            executeControlAction("PLAY_PAUSE")
            return true
        }

        // 1. Navegação dentro do seletor de QUALIDADE (ESQUERDA / DIREITA / CIMA / BAIXO + OK / ENTER)
        if (showQualitySheet) {
            val total = availableQualitySources.size
            if (total > 0) {
                when {
                    isLeft || isUp -> {
                        selectedQualityIndex = (selectedQualityIndex - 1 + total) % total
                    }
                    isRight || isDown -> {
                        selectedQualityIndex = (selectedQualityIndex + 1) % total
                    }
                    isConfirm && event.repeatCount == 0 -> {
                        applyQualityByIndex(selectedQualityIndex)
                    }
                }
            }
            return true
        }

        // 2. Navegação dentro do seletor de ÁUDIO (ESQUERDA / DIREITA / CIMA / BAIXO + OK / ENTER)
        if (showAudioSheet) {
            val total = audioTracks.size
            if (total > 0) {
                when {
                    isLeft || isUp -> {
                        selectedAudioIndex = (selectedAudioIndex - 1 + total) % total
                    }
                    isRight || isDown -> {
                        selectedAudioIndex = (selectedAudioIndex + 1) % total
                    }
                    isConfirm && event.repeatCount == 0 -> {
                        applyAudioByIndex(selectedAudioIndex)
                    }
                }
            }
            return true
        }

        // 3. Se os controles estiverem ocultos, qualquer seta ou OK reabre já destacando Qualidade/Play
        if (!showControls) {
            showControls = true
            if (focusedControlId !in controlIds) {
                focusedControlId = if ("QUALITY" in controlIds) "QUALITY" else "PLAY_PAUSE"
            }
            return true
        }

        // 4. Navegação pelos controles visíveis do Player (ESQUERDA / DIREITA / CIMA / BAIXO / OK)
        val currentIdx = controlIds.indexOf(focusedControlId).coerceAtLeast(0)
        when {
            isLeft -> {
                val nextIdx = (currentIdx - 1 + controlIds.size) % controlIds.size
                focusedControlId = controlIds[nextIdx]
            }
            isRight -> {
                val nextIdx = (currentIdx + 1) % controlIds.size
                focusedControlId = controlIds[nextIdx]
            }
            isDown -> {
                if (focusedControlId in setOf("BACK", "GUIDE", "QUALITY", "AUDIO", "FAVORITE")) {
                    focusedControlId = "PLAY_PAUSE"
                }
            }
            isUp -> {
                if (focusedControlId in setOf("REWIND", "PLAY_PAUSE", "FORWARD")) {
                    focusedControlId = when {
                        "QUALITY" in controlIds -> "QUALITY"
                        "FAVORITE" in controlIds -> "FAVORITE"
                        else -> "BACK"
                    }
                }
            }
            isConfirm && event.repeatCount == 0 -> {
                executeControlAction(focusedControlId)
            }
        }
        return true
    }

    val latestKeyHandler by rememberUpdatedState<(AndroidKeyEvent) -> Boolean> { event ->
        handleHardwareRemoteKeyEvent(event)
    }

    // Registra o interceptador nativo diretamente na MainActivity.dispatchKeyEvent
    DisposableEffect(Unit) {
        WebplayRemoteKeyDispatcher.setHandler { ev -> latestKeyHandler(ev) }
        onDispose {
            WebplayRemoteKeyDispatcher.setHandler(null)
        }
    }

    // Garante foco também na árvore Compose quando o EPG overlay não estiver aberto
    LaunchedEffect(showEpgOverlay, showQualitySheet, showAudioSheet, showControls) {
        if (!showEpgOverlay) {
            delay(50L)
            runCatching { playerRootFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(showControls, isPlaying, showQualitySheet, showAudioSheet, showEpgOverlay, lastControlInteractionTick) {
        if (showControls && isPlaying && !showQualitySheet && !showAudioSheet && !showEpgOverlay) {
            delay(7000L)
            showControls = false
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose {
            val pos = exoPlayer.currentPosition.coerceAtLeast(lastPositionMs)
            val dur = exoPlayer.duration.coerceAtLeast(0L)
            if (!isLiveChannel) {
                onSaveProgress(currentSource.serverId, pos, dur)
            }
            exoPlayer.release()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { keyEvent ->
                handleHardwareRemoteKeyEvent(keyEvent.nativeKeyEvent)
            }
            .focusRequester(playerRootFocusRequester)
            .focusable(enabled = !showEpgOverlay)
            .pointerInput(showQualitySheet, showAudioSheet, showEpgOverlay) {
                detectTapGestures(onTap = {
                    if (!showQualitySheet && !showAudioSheet && !showEpgOverlay) {
                        showControls = !showControls
                        if (showControls) lastControlInteractionTick++
                    }
                })
            }
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    keepScreenOn = true
                    isFocusable = false
                    isFocusableInTouchMode = false
                    descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                }
            },
            update = { view ->
                if (view.player !== exoPlayer) view.player = exoPlayer
            },
            modifier = Modifier.fillMaxSize()
        )

        if (isBuffering) {
            CircularProgressIndicator(
                color = AccentRed,
                modifier = Modifier.align(Alignment.Center).size(44.dp)
            )
        }

        if (statusNotice != null) {
            Surface(
                color = Color.Black.copy(alpha = 0.84f),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 66.dp, start = 24.dp, end = 24.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = statusNotice!!,
                        color = Color.White,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isPlaybackExhausted) {
                        TextButton(
                            onClick = { retryFromBeginning(isAuto = false) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                        ) {
                            Text("Tentar novamente", color = AccentRed, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (previousWorkingSource != null && previousWorkingSource?.streamUrl != currentSource.streamUrl) {
                        TextButton(
                            onClick = {
                                statusNotice = null
                                isPlaybackExhausted = false
                                currentSource = previousWorkingSource!!
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) {
                            Text("Voltar anterior", color = AccentRed, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    IconButton(
                        onClick = { statusNotice = null },
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showControls && !showQualitySheet && !showAudioSheet && !showEpgOverlay,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.42f))) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.88f), Color.Transparent)))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvPlayerCircleButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Voltar",
                        highlighted = focusedControlId == "BACK",
                        onClick = {
                            focusedControlId = "BACK"
                            executeControlAction("BACK")
                        }
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = displayTitle,
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val qualityBadge = currentSource.qualityLabel.ifBlank { currentSource.serverName }
                        Text(
                            text = if (isLiveChannel) "AO VIVO • $qualityBadge" else currentSource.serverName,
                            color = if (isLiveChannel) AccentRed else TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    if (isLiveChannel) {
                        TvPlayerPillButton(
                            icon = Icons.Default.CalendarMonth,
                            label = "Guia TV",
                            accentIcon = true,
                            highlighted = focusedControlId == "GUIDE",
                            onClick = {
                                focusedControlId = "GUIDE"
                                executeControlAction("GUIDE")
                            }
                        )
                        Spacer(Modifier.width(8.dp))
                    }

                    if (availableQualitySources.size > 1 || isLiveChannel) {
                        TvPlayerPillButton(
                            icon = Icons.Default.HighQuality,
                            label = currentSource.qualityLabel.ifBlank { "Qualidade" },
                            accentIcon = false,
                            highlighted = focusedControlId == "QUALITY",
                            onClick = {
                                focusedControlId = "QUALITY"
                                executeControlAction("QUALITY")
                            }
                        )
                        Spacer(Modifier.width(8.dp))
                    }

                    if (audioTracks.size > 1) {
                        TvPlayerCircleButton(
                            icon = Icons.Default.Audiotrack,
                            contentDescription = "Faixa de áudio",
                            highlighted = focusedControlId == "AUDIO",
                            onClick = {
                                focusedControlId = "AUDIO"
                                executeControlAction("AUDIO")
                            }
                        )
                        Spacer(Modifier.width(8.dp))
                    }

                    TvPlayerPillButton(
                        icon = if (isFavorite) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                        label = if (isFavorite) "Favoritado" else "Favoritar",
                        accentIcon = isFavorite,
                        highlighted = focusedControlId == "FAVORITE",
                        onClick = {
                            focusedControlId = "FAVORITE"
                            executeControlAction("FAVORITE")
                        }
                    )
                }

                Row(
                    modifier = Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(26.dp)
                ) {
                    if (!isLiveChannel) {
                        TvPlayerCircleButton(
                            icon = Icons.Default.Replay10,
                            contentDescription = "-10s",
                            highlighted = focusedControlId == "REWIND",
                            onClick = {
                                focusedControlId = "REWIND"
                                executeControlAction("REWIND")
                            },
                            modifier = Modifier.size(50.dp)
                        )
                    }

                    val isPlayHighlighted = focusedControlId == "PLAY_PAUSE"
                    Surface(
                        onClick = {
                            focusedControlId = "PLAY_PAUSE"
                            executeControlAction("PLAY_PAUSE")
                        },
                        color = AccentRed.copy(alpha = if (isPlayHighlighted) 1f else 0.88f),
                        shape = CircleShape,
                        border = BorderStroke(
                            width = if (isPlayHighlighted) 3.dp else 1.dp,
                            color = if (isPlayHighlighted) Color.White else AccentRed
                        ),
                        modifier = Modifier
                            .size(66.dp)
                            .scale(if (isPlayHighlighted) 1.08f else 1f)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isPlaying) "Pausar" else "Reproduzir",
                                tint = Color.White,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }

                    if (!isLiveChannel) {
                        TvPlayerCircleButton(
                            icon = Icons.Default.Forward10,
                            contentDescription = "+10s",
                            highlighted = focusedControlId == "FORWARD",
                            onClick = {
                                focusedControlId = "FORWARD"
                                executeControlAction("FORWARD")
                            },
                            modifier = Modifier.size(50.dp)
                        )
                    }
                }

                if (isLiveChannel) {
                    val curProg = liveEpgInfo?.current
                    val nxtProg = liveEpgInfo?.next
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.90f))))
                            .padding(horizontal = 18.dp, vertical = 14.dp)
                    ) {
                        if (curProg != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "AGORA: ${curProg.title}",
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "${EpgRepository.formatTimeLocal(curProg.startTimeMs)} – ${EpgRepository.formatTimeLocal(curProg.endTimeMs)}",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(Color.White.copy(alpha = 0.25f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(liveEpgInfo?.progressFraction(liveEpgNowMs) ?: 0f)
                                        .fillMaxHeight()
                                        .background(AccentRed)
                                )
                            }
                            if (nxtProg != null) {
                                Spacer(Modifier.height(5.dp))
                                Text(
                                    text = "PRÓXIMO (${EpgRepository.formatTimeLocal(nxtProg.startTimeMs)}): ${nxtProg.title}",
                                    color = TextSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            Text(
                                text = "Programação indisponível",
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }
                }

                if (!isLiveChannel && durationMs > 0L) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))))
                            .padding(horizontal = 18.dp, vertical = 14.dp)
                    ) {
                        Slider(
                            value = (currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f),
                            onValueChange = { frac ->
                                val target = (frac * durationMs).toLong()
                                currentPositionMs = target
                                lastPositionMs = target
                                exoPlayer.seekTo(target)
                            },
                            colors = SliderDefaults.colors(
                                thumbColor = AccentRed,
                                activeTrackColor = AccentRed,
                                inactiveTrackColor = Color.White.copy(alpha = 0.28f)
                            )
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = DateUtils.formatElapsedTime(currentPositionMs / 1000L),
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = DateUtils.formatElapsedTime(durationMs / 1000L),
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }

        // Overlay de seleção de QUALIDADE dentro do próprio Player (navegável por ESQUERDA/DIREITA/CIMA/BAIXO + OK/ENTER)
        if (showQualitySheet) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.72f))
                    .pointerInput(Unit) {
                        detectTapGestures(onTap = { showQualitySheet = false })
                    },
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    color = BgGraphite,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.5.dp, BorderSubtle),
                    modifier = Modifier
                        .fillMaxWidth(0.86f)
                        .widthIn(max = 560.dp)
                        .pointerInput(Unit) { detectTapGestures(onTap = {}) }
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    text = "Qualidade e Servidores",
                                    color = Color.White,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Black
                                )
                                Text(
                                    text = "Use ESQUERDA / DIREITA para escolher e OK / ENTER para confirmar",
                                    color = TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                            IconButton(onClick = { showQualitySheet = false }) {
                                Icon(Icons.Default.Close, contentDescription = "Fechar", tint = TextSecondary)
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        LazyRow(
                            state = qualityRowState,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            itemsIndexed(availableQualitySources) { idx, src ->
                                val isCurrentPlaying = src.streamUrl == currentSource.streamUrl
                                val isHighlighted = idx == selectedQualityIndex
                                val qLabel = src.qualityLabel.ifBlank { "Padrão" }

                                Surface(
                                    onClick = { applyQualityByIndex(idx) },
                                    color = when {
                                        isHighlighted -> AccentRed
                                        isCurrentPlaying -> AccentRed.copy(alpha = 0.25f)
                                        else -> BgGraphiteLight
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(
                                        width = if (isHighlighted) 2.5.dp else 1.dp,
                                        color = when {
                                            isHighlighted -> Color.White
                                            isCurrentPlaying -> AccentRed
                                            else -> BorderSubtle
                                        }
                                    ),
                                    modifier = Modifier
                                        .widthIn(min = 132.dp)
                                        .scale(if (isHighlighted) 1.04f else 1f)
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                        horizontalAlignment = Alignment.Start
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = qLabel,
                                                color = Color.White,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.Black
                                            )
                                            if (isCurrentPlaying) {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = "Ativa",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(3.dp))
                                        Text(
                                            text = src.serverName,
                                            color = if (isHighlighted) Color.White.copy(alpha = 0.92f) else TextSecondary,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = if (isCurrentPlaying) "Em reprodução" else "Pressione OK",
                                            color = if (isHighlighted) Color.White else TextSecondary.copy(alpha = 0.8f),
                                            fontSize = 10.sp,
                                            fontWeight = if (isHighlighted) FontWeight.Bold else FontWeight.Normal
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Overlay de seleção de ÁUDIO dentro do próprio Player (ESQUERDA/DIREITA/CIMA/BAIXO + OK/ENTER)
        if (showAudioSheet && audioTracks.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.72f))
                    .pointerInput(Unit) {
                        detectTapGestures(onTap = { showAudioSheet = false })
                    },
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    color = BgGraphite,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.5.dp, BorderSubtle),
                    modifier = Modifier
                        .fillMaxWidth(0.84f)
                        .widthIn(max = 520.dp)
                        .pointerInput(Unit) { detectTapGestures(onTap = {}) }
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(
                            text = "Faixa de Áudio",
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = "Use ESQUERDA / DIREITA e OK / ENTER para selecionar",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                        Spacer(Modifier.height(12.dp))
                        LazyRow(
                            state = audioRowState,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            itemsIndexed(audioTracks) { idx, (label, _) ->
                                val isSel = label == selectedAudioLabel
                                val isHighlighted = idx == selectedAudioIndex
                                Surface(
                                    onClick = { applyAudioByIndex(idx) },
                                    color = when {
                                        isHighlighted -> AccentRed
                                        isSel -> AccentRed.copy(alpha = 0.25f)
                                        else -> BgGraphiteLight
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(
                                        width = if (isHighlighted) 2.5.dp else 1.dp,
                                        color = if (isHighlighted) Color.White else if (isSel) AccentRed else BorderSubtle
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = label,
                                            color = Color.White,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        if (isSel) {
                                            Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showEpgOverlay && isLiveChannel) {
            Box(modifier = Modifier.fillMaxSize()) {
                EpgGuideScreen(
                    viewModel = viewModel,
                    servers = servers,
                    selectedServerId = selectedServerId,
                    isOverlayMode = true,
                    onSelectServer = onSelectServer,
                    onPlayChannel = { nextCh ->
                        showEpgOverlay = false
                        onSwitchChannel(nextCh)
                    },
                    onBack = { showEpgOverlay = false }
                )
            }
        }
    }
}

@Composable
private fun GlobalSyncBannerHost(
    viewModel: WebplayMainViewModel,
    modifier: Modifier = Modifier
) {
    val banner by viewModel.globalSyncBanner.collectAsState()

    LaunchedEffect(banner.isSuccess, banner.updatedAt) {
        if (banner.isVisible && banner.isSuccess && !banner.isSyncing) {
            delay(4500L)
            viewModel.dismissSyncBanner()
        }
    }

    SmartCatalogSyncBanner(
        banner = banner,
        onDismiss = viewModel::dismissSyncBanner,
        modifier = modifier
    )
}

@Composable
private fun SmartCatalogSyncBanner(
    banner: GlobalSyncBannerState,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = banner.isVisible,
        enter = fadeIn(tween(220)),
        exit = fadeOut(tween(220)),
        modifier = modifier
    ) {
        val borderColor = when {
            banner.isSuccess -> StatusOnline.copy(alpha = 0.7f)
            banner.isError -> StatusOffline.copy(alpha = 0.7f)
            else -> AccentRed.copy(alpha = 0.7f)
        }
        Surface(
            color = BgGraphite.copy(alpha = 0.94f),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, borderColor),
            shadowElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when {
                        banner.isSyncing -> {
                            val pct = banner.progressPercent
                            if (pct != null) {
                                CircularProgressIndicator(
                                    progress = { pct },
                                    color = AccentRed,
                                    trackColor = BgGraphiteLight,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(20.dp)
                                )
                            } else {
                                CircularProgressIndicator(
                                    color = AccentRed,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        banner.isSuccess -> {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = StatusOnline,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        else -> {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = StatusOffline,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = banner.headline,
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            val pct = banner.progressPercent
                            if (banner.isSyncing && pct != null) {
                                Text(
                                    text = "${(pct * 100).toInt().coerceIn(0, 100)}%",
                                    color = AccentRed,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                        if (banner.detail.isNotBlank()) {
                            Text(
                                text = banner.detail,
                                color = TextSecondary,
                                fontSize = 11.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (!banner.isSyncing) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.size(26.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Fechar",
                                tint = TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                if (banner.isSyncing) {
                    Spacer(Modifier.height(7.dp))
                    val pct = banner.progressPercent
                    if (pct != null) {
                        LinearProgressIndicator(
                            progress = { pct },
                            color = AccentRed,
                            trackColor = BgGraphiteLight,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.5.dp)
                                .clip(RoundedCornerShape(2.dp))
                        )
                    } else {
                        LinearProgressIndicator(
                            color = AccentRed,
                            trackColor = BgGraphiteLight,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.5.dp)
                                .clip(RoundedCornerShape(2.dp))
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SyncPhaseChip(
                            label = "Canais",
                            count = banner.channelsCount,
                            active = banner.activePhase == SyncMediaPhase.LIVE_CHANNELS,
                            modifier = Modifier.weight(1f)
                        )
                        SyncPhaseChip(
                            label = "Filmes",
                            count = banner.moviesCount,
                            active = banner.activePhase == SyncMediaPhase.MOVIES,
                            modifier = Modifier.weight(1f)
                        )
                        SyncPhaseChip(
                            label = "Séries",
                            count = banner.seriesCount,
                            active = banner.activePhase == SyncMediaPhase.SERIES,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncPhaseChip(
    label: String,
    count: Int,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        color = if (active) AccentRed.copy(alpha = 0.22f) else BgGraphiteLight,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, if (active) AccentRed else BorderSubtle),
        modifier = modifier
    ) {
        Text(
            text = if (count > 0) "$label: $count" else label,
            color = if (active) Color.White else TextSecondary,
            fontSize = 10.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}


@Composable
private fun TvPlayerPillButton(
    icon: ImageVector,
    label: String,
    accentIcon: Boolean,
    highlighted: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val activeHighlight = highlighted || isFocused

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        color = if (activeHighlight) AccentRed else BgGraphite.copy(alpha = 0.85f),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(
            width = if (activeHighlight) 2.5.dp else 1.dp,
            color = when {
                activeHighlight -> Color.White
                accentIcon -> AccentRed.copy(alpha = 0.8f)
                else -> Color.White.copy(alpha = 0.45f)
            }
        ),
        modifier = modifier.scale(if (activeHighlight) 1.06f else 1f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (activeHighlight || !accentIcon) Color.White else AccentRed,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun TvPlayerCircleButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color = Color.White,
    highlighted: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val activeHighlight = highlighted || isFocused

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        color = if (activeHighlight) AccentRed else BgGraphite.copy(alpha = 0.78f),
        shape = CircleShape,
        border = BorderStroke(
            width = if (activeHighlight) 2.5.dp else 1.dp,
            color = if (activeHighlight) Color.White else BorderSubtle
        ),
        modifier = modifier
            .size(40.dp)
            .scale(if (activeHighlight) 1.08f else 1f)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (activeHighlight) Color.White else tint,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun MediaFallbackIcon(type: MediaType) {
    val icon = when (type) {
        MediaType.MOVIE -> Icons.Default.Movie
        MediaType.SERIES -> Icons.Default.Tv
        MediaType.LIVE_CHANNEL -> Icons.Default.LiveTv
    }
    Box(
        modifier = Modifier.fillMaxSize().background(BgGraphiteLight),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = TextSecondary.copy(alpha = 0.65f),
            modifier = Modifier.size(34.dp)
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun toggleLiveStreamFormatPreservingQuery(rawUrl: String): String? {
    return runCatching {
        val uri = Uri.parse(rawUrl)
        val path = uri.path ?: return null
        val newPath = when {
            path.endsWith(".m3u8", ignoreCase = true) -> path.dropLast(5) + ".ts"
            path.endsWith(".ts", ignoreCase = true) -> path.dropLast(3) + ".m3u8"
            else -> return null
        }
        uri.buildUpon().path(newPath).build().toString()
    }.getOrNull()
}

private fun classifyPlaybackError(error: PlaybackException): Pair<PlaybackErrorCategory, String> {
    val cause = error.cause
    val httpEx = cause as? HttpDataSource.InvalidResponseCodeException
    if (httpEx != null) {
        val code = httpEx.responseCode
        val cat = when (code) {
            401, 403 -> PlaybackErrorCategory.HTTP_AUTH
            else -> PlaybackErrorCategory.HTTP_SERVER
        }
        return cat to "HTTP $code • ${error.errorCodeName}"
    }

    val errorName = error.errorCodeName
    val causeName = cause?.javaClass?.simpleName.orEmpty()
    val category = when {
        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
            causeName.contains("Timeout", ignoreCase = true) ->
            PlaybackErrorCategory.TIMEOUT
        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            causeName.contains("UnknownHost", ignoreCase = true) ||
            causeName.contains("ConnectException", ignoreCase = true) ->
            PlaybackErrorCategory.NETWORK
        error.errorCode in setOf(
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES
        ) || errorName.contains("DECOD", ignoreCase = true) ->
            PlaybackErrorCategory.CODEC
        else -> PlaybackErrorCategory.UNKNOWN
    }
    return category to errorName
}
