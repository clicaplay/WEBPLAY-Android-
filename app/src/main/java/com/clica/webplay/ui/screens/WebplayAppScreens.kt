package com.clica.webplay.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.text.format.DateUtils
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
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
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.clica.webplay.R
import com.clica.webplay.data.local.*
import com.clica.webplay.data.remote.IptvApiService
import com.clica.webplay.data.remote.SeriesEpisodeItem
import com.clica.webplay.data.repository.SyncProgressState
import com.clica.webplay.ui.viewmodel.VodInfoUiState
import com.clica.webplay.ui.viewmodel.CategoryPageUiState
import com.clica.webplay.ui.viewmodel.CategorySortOrder
import com.clica.webplay.ui.viewmodel.FavoritesUiState
import com.clica.webplay.ui.viewmodel.WebplayMainViewModel
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

// Paleta Premium WEBPLAY (Inspirada em Netflix / Cinevo / Viaplay)
private val BgDeepBlack = Color(0xFF08080A)
private val BgGraphite = Color(0xFF141418)
private val BgGraphiteLight = Color(0xFF1F1F26)
private val AccentRed = Color(0xFFE50914)
private val AccentRedDark = Color(0xFFB20710)
private val TextSecondary = Color(0xFFA0A0AB)
private val BorderSubtle = Color(0xFF2A2A34)

private enum class NavSection(val label: String, val icon: ImageVector) {
    HOME("Início", Icons.Default.Home),
    LIVE_TV("TV ao Vivo", Icons.Default.LiveTv),
    MOVIES("Filmes", Icons.Default.Movie),
    SERIES("Séries", Icons.Default.Tv),
    MY_LIST("Minha Lista", Icons.Default.Bookmark),
    HISTORY("Histórico", Icons.Default.History),
    SERVERS("Servidores", Icons.Default.Dns),
    SETTINGS("Config.", Icons.Default.Settings)
}

@Composable
fun WebplayRootApp(viewModel: WebplayMainViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by viewModel.uiState.collectAsState()
    val parentalState by viewModel.parentalState.collectAsState()
    val favoriteKeys by viewModel.favoriteKeys.collectAsState()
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

    // Navegação de retorno (botão Voltar do celular e controle remoto Android TV)
    BackHandler(enabled = true) {
        when {
            showExitDialog -> showExitDialog = false
            pendingAdultItem != null -> pendingAdultItem = null
            activePlayback != null -> {
                activePlayback = null
                activePlaybackTitle = null
            }
            selectedItem != null -> selectedItem = null
            showSearchOverlay -> {
                viewModel.clearSearch()
                showSearchOverlay = false
            }
            activeCategoryName != null -> activeCategoryName = null
            currentSection != NavSection.HOME -> currentSection = NavSection.HOME
            else -> showExitDialog = true
        }
    }

    // Migração única de favoritos antigos para o Room
    LaunchedEffect(Unit) {
        viewModel.migrateLegacyFavoritesIfNeeded(context)
    }

    val prefs = remember { context.getSharedPreferences("webplay_ui_prefs", Context.MODE_PRIVATE) }
    var recentHistoryIds by remember {
        mutableStateOf(
            prefs.getString("recent_history", "")
                ?.split(",")
                ?.filter { it.isNotBlank() }
                ?: emptyList()
        )
    }

    fun recordRecentHistory(compositeId: String) {
        val updated = (listOf(compositeId) + recentHistoryIds.filter { it != compositeId }).take(40)
        recentHistoryIds = updated
        prefs.edit().putString("recent_history", updated.joinToString(",")).apply()
    }

    fun proceedOpenItem(item: MediaItemEntity) {
        if (activePlayback != null) return
        if (item.type == MediaType.LIVE_CHANNEL) {
            recordRecentHistory(item.compositeId)
            scope.launch {
                val bestSource = viewModel.resolveBestChannelSource(item)
                activePlaybackTitle = item.logicalChannelName.ifBlank { item.title }
                activePlayback = Triple(item, bestSource, 0L)
            }
        } else {
            selectedItem = item
        }
    }

    // Intercepta qualquer tentativa de abrir conteúdo adulto enquanto o Controle Parental estiver bloqueado
    fun handleItemClick(item: MediaItemEntity) {
        if (viewModel.isItemAdultProtected(item)) {
            pendingAdultItem = item
            return
        }
        proceedOpenItem(item)
    }

    // Sincroniza filtro de tipo do ViewModel conforme a aba selecionada
    LaunchedEffect(currentSection) {
        activeCategoryName = null
        when (currentSection) {
            NavSection.LIVE_TV -> viewModel.selectMediaTypeFilter(MediaType.LIVE_CHANNEL)
            NavSection.MOVIES -> viewModel.selectMediaTypeFilter(MediaType.MOVIE)
            NavSection.SERIES -> viewModel.selectMediaTypeFilter(MediaType.SERIES)
            else -> viewModel.selectMediaTypeFilter(null)
        }
    }

    when {
        activePlayback != null -> {
            val (item, initialSource, startMs) = activePlayback!!
            val compatibleSources by viewModel.observeChannelQualities(item).collectAsState(initial = emptyList())
            val isFav = viewModel.contentGroupKey(item) in favoriteKeys
            WebplayPlayerScreen(
                mediaItem = item,
                displayTitle = activePlaybackTitle ?: item.logicalChannelName.ifBlank { item.title },
                initialSource = initialSource,
                compatibleSources = compatibleSources,
                startPositionMs = startMs,
                isFavorite = isFav,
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
                    when (currentSection) {
                        NavSection.SERVERS -> {
                            ContentSourcesScreen(
                                servers = state.servers,
                                onRefreshServer = viewModel::refreshServer,
                                onToggleServer = viewModel::toggleServerActive,
                                onAddServer = viewModel::addServer,
                                onEditServer = viewModel::updateServer,
                                onDeleteServer = viewModel::deleteServer,
                                onBack = { currentSection = NavSection.HOME }
                            )
                        }
                        NavSection.SETTINGS -> {
                            val syncProgressMap by viewModel.syncProgressMap.collectAsState()
                            SettingsScreen(
                                servers = state.servers,
                                syncProgressMap = syncProgressMap,
                                totalItemsCount = state.totalCatalogCount,
                                parentalState = parentalState,
                                onSetupParentalPin = viewModel::setupParentalPin,
                                onToggleParentalEnabled = viewModel::setParentalEnabled,
                                onChangeParentalPin = viewModel::changeParentalPin,
                                onResetParentalPin = viewModel::resetParentalPinWithRecovery,
                                onUnlockParentalTemporarily = viewModel::unlockParentalTemporarily,
                                onLockParentalNow = viewModel::lockParentalNow,
                                onRefreshServer = viewModel::refreshServer,
                                onRefreshAll = viewModel::refreshAllActiveServers,
                                onOpenServers = { currentSection = NavSection.SERVERS }
                            )
                        }
                        NavSection.MY_LIST -> {
                            val favState by viewModel.favoritesUiState.collectAsState()
                            MyListScreen(
                                favoritesState = favState,
                                onSelectType = viewModel::setFavoriteTypeFilter,
                                onSearchChange = viewModel::setFavoriteSearchQuery,
                                onRemoveFavorite = viewModel::removeFavorite,
                                onOpenFavorite = { fav ->
                                    scope.launch {
                                        val resolved = viewModel.resolveFavoriteToMediaItem(fav)
                                        if (resolved != null) {
                                            handleItemClick(resolved)
                                        }
                                    }
                                }
                            )
                        }
                        NavSection.HISTORY -> {
                            var historyItems by remember { mutableStateOf<List<MediaItemEntity>>(emptyList()) }
                            LaunchedEffect(recentHistoryIds) {
                                val fetched = viewModel.loadItemsByIds(recentHistoryIds).associateBy { it.compositeId }
                                historyItems = recentHistoryIds.mapNotNull { fetched[it] }
                            }
                            SimpleCollectionScreen(
                                title = "Continuar Assistindo & Histórico",
                                subtitle = "Seus títulos reproduzidos recentemente",
                                items = historyItems,
                                emptyMessage = "Nenhum conteúdo assistido ainda.",
                                onOpenItem = { handleItemClick(it) }
                            )
                        }
                        NavSection.LIVE_TV -> {
                            LiveTvEpgScreen(
                                servers = state.servers,
                                selectedServerId = state.selectedServerId,
                                categories = state.categories,
                                onSelectServer = viewModel::selectServerFilter,
                                onLoadPage = { srvId, cat, offset -> viewModel.loadLiveChannelsPage(srvId, cat, offset) },
                                onOpenChannel = { handleItemClick(it) },
                                onOpenSearch = { showSearchOverlay = true }
                            )
                        }
                        else -> {
                            if (activeCategoryName != null) {
                                val catPageState by viewModel.categoryPageState.collectAsState()
                                CategoryFullScreen(
                                    pageState = catPageState,
                                    servers = state.servers,
                                    onSearchChange = viewModel::updateCategorySearch,
                                    onSortChange = viewModel::updateCategorySort,
                                    onSelectServer = viewModel::updateCategoryServerFilter,
                                    onLoadMore = { viewModel.loadNextCategoryPage(reset = false) },
                                    onOpenItem = { handleItemClick(it) },
                                    onBack = { activeCategoryName = null }
                                )
                            } else {
                                var historyItems by remember { mutableStateOf<List<MediaItemEntity>>(emptyList()) }
                                LaunchedEffect(recentHistoryIds) {
                                    val fetched = viewModel.loadItemsByIds(recentHistoryIds.take(15)).associateBy { it.compositeId }
                                    historyItems = recentHistoryIds.take(15).mapNotNull { fetched[it] }
                                }
                                val previews by viewModel.categoryPreviews.collectAsState()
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
                                    historyItems = historyItems,
                                    favoriteKeys = favoriteKeys,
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
                                    onOpenItemDetails = { handleItemClick(it) },
                                    onOpenInfo = { selectedItem = it },
                                    onOpenSearch = { showSearchOverlay = true },
                                    onOpenServers = { currentSection = NavSection.SERVERS },
                                    onQuickPlay = { item -> handleItemClick(item) }
                                )
                            }
                        }
                    }

                    // Overlay de Busca Global Inteligente (independente da aba ativa)
                    if (showSearchOverlay) {
                        val searchState by viewModel.searchUiState.collectAsState()
                        val rawQuery by viewModel.rawSearchQuery.collectAsState()
                        GlobalSearchOverlay(
                            query = rawQuery,
                            servers = state.servers,
                            selectedServerId = searchState.selectedServerId,
                            selectedMediaType = searchState.selectedMediaType,
                            results = searchState.results,
                            onQueryChange = viewModel::updateSearchQuery,
                            onSelectServer = viewModel::selectSearchServer,
                            onSelectMediaType = viewModel::selectSearchMediaType,
                            onOpenItem = {
                                showSearchOverlay = false
                                handleItemClick(it)
                            },
                            onClose = {
                                viewModel.clearSearch()
                                showSearchOverlay = false
                            }
                        )
                    }
                }
            }

            val navigateToSection: (NavSection) -> Unit = { target ->
                if (showSearchOverlay) {
                    viewModel.clearSearch()
                    showSearchOverlay = false
                }
                activeCategoryName = null
                currentSection = target
            }

            if (isTvOrLargeScreen) {
                // Layout Android TV / Tablet: Menu Lateral Elegante com Foco
                Row(modifier = Modifier.fillMaxSize().background(BgDeepBlack)) {
                    TvSideNavigationRail(
                        currentSection = currentSection,
                        onSelectSection = navigateToSection,
                        onOpenSearch = { showSearchOverlay = true }
                    )
                    mainContent(Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                // Layout Mobile: Barra de Navegação Inferior Moderna
                Scaffold(
                    containerColor = BgDeepBlack,
                    bottomBar = {
                        MobileBottomNavBar(
                            currentSection = currentSection,
                            onSelectSection = navigateToSection
                        )
                    }
                ) { padding ->
                    mainContent(Modifier.fillMaxSize().padding(padding))
                }
            }
        }
    }

    // Diálogo de PIN quando um conteúdo adulto é acionado com o Controle Parental ativo
    pendingAdultItem?.let { adultItem ->
        PinVerificationDialog(
            title = "Conteúdo Protegido (+18)",
            subtitle = "Informe o PIN do Controle Parental para desbloquear esta sessão.",
            onVerifyPin = { enteredPin ->
                val ok = viewModel.unlockParentalTemporarily(enteredPin)
                if (ok) {
                    val target = adultItem
                    pendingAdultItem = null
                    proceedOpenItem(target)
                }
                ok
            },
            onDismiss = { pendingAdultItem = null }
        )
    }

    // Diálogo de confirmação ao tentar sair na última tela (Início)
    if (showExitDialog) {
        AlertDialog(
            containerColor = BgGraphite,
            onDismissRequest = { showExitDialog = false },
            title = { Text("Sair do WEBPLAY", color = Color.White, fontWeight = FontWeight.Bold) },
            text = { Text("Deseja realmente sair do aplicativo?", color = TextSecondary) },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = AccentRed),
                    onClick = {
                        showExitDialog = false
                        activity?.finish()
                    }
                ) { Text("Sair", color = Color.White, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showExitDialog = false }) {
                    Text("Cancelar", color = TextSecondary)
                }
            }
        )
    }
}

// ============================================================================
// NAVEGAÇÃO ANDROID TV (MENU LATERAL) & MOBILE (BARRA INFERIOR)
// ============================================================================

@Composable
private fun TvSideNavigationRail(
    currentSection: NavSection,
    onSelectSection: (NavSection) -> Unit,
    onOpenSearch: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(80.dp)
            .fillMaxHeight()
            .background(Color(0xFF0B0B0E))
            .border(width = 1.dp, color = Color(0xFF18181F))
            .verticalScroll(rememberScrollState())
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Image(
            painter = painterResource(id = R.drawable.logo_clica),
            contentDescription = "WEBPLAY",
            modifier = Modifier.size(36.dp).clip(CircleShape)
        )
        Spacer(Modifier.height(4.dp))
        TvRailItem(
            icon = Icons.Default.Search,
            label = "Buscar",
            selected = false,
            onClick = onOpenSearch
        )
        NavSection.entries.forEach { section ->
            TvRailItem(
                icon = section.icon,
                label = section.label,
                selected = currentSection == section,
                onClick = { onSelectSection(section) }
            )
        }
    }
}

@Composable
private fun TvRailItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.12f else 1f, animationSpec = tween(150), label = "railScale")

    Box(
        modifier = Modifier
            .scale(scale)
            .size(width = 64.dp, height = 46.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(
                when {
                    isFocused -> AccentRed.copy(alpha = 0.25f)
                    selected -> Color(0xFF1C1C24)
                    else -> Color.Transparent
                }
            )
            .border(
                width = if (isFocused) 2.dp else 0.dp,
                color = if (isFocused) AccentRed else Color.Transparent,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(22.dp)
                        .background(AccentRed, RoundedCornerShape(2.dp))
                )
                Spacer(Modifier.width(8.dp))
            }
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected || isFocused) Color.White else TextSecondary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun MobileBottomNavBar(
    currentSection: NavSection,
    onSelectSection: (NavSection) -> Unit
) {
    var showMoreMenu by remember { mutableStateOf(false) }

    NavigationBar(
        containerColor = Color(0xFF0C0C10),
        tonalElevation = 0.dp
    ) {
        val primaryTabs = listOf(NavSection.HOME, NavSection.LIVE_TV, NavSection.MOVIES, NavSection.SERIES)
        primaryTabs.forEach { section ->
            val selected = currentSection == section
            NavigationBarItem(
                selected = selected,
                onClick = { onSelectSection(section) },
                icon = {
                    Icon(
                        imageVector = section.icon,
                        contentDescription = section.label,
                        tint = if (selected) AccentRed else TextSecondary
                    )
                },
                label = {
                    Text(
                        text = section.label,
                        color = if (selected) Color.White else TextSecondary,
                        fontSize = 11.sp,
                        maxLines = 1
                    )
                },
                colors = NavigationBarItemDefaults.colors(indicatorColor = Color(0xFF1C1C24))
            )
        }

        // Aba "Mais" para acessar Minha Lista, Histórico, Servidores e Configurações
        val isMoreSelected = currentSection in listOf(NavSection.MY_LIST, NavSection.HISTORY, NavSection.SERVERS, NavSection.SETTINGS)
        NavigationBarItem(
            selected = isMoreSelected,
            onClick = { showMoreMenu = true },
            icon = {
                Box {
                    Icon(
                        imageVector = Icons.Default.Menu,
                        contentDescription = "Mais",
                        tint = if (isMoreSelected) AccentRed else TextSecondary
                    )
                    DropdownMenu(
                        expanded = showMoreMenu,
                        onDismissRequest = { showMoreMenu = false },
                        modifier = Modifier.background(BgGraphite)
                    ) {
                        listOf(NavSection.MY_LIST, NavSection.HISTORY, NavSection.SERVERS, NavSection.SETTINGS).forEach { sec ->
                            DropdownMenuItem(
                                text = { Text(sec.label, color = Color.White) },
                                leadingIcon = { Icon(sec.icon, contentDescription = null, tint = AccentRed) },
                                onClick = {
                                    showMoreMenu = false
                                    onSelectSection(sec)
                                }
                            )
                        }
                    }
                }
            },
            label = {
                Text(
                    text = "Mais",
                    color = if (isMoreSelected) Color.White else TextSecondary,
                    fontSize = 11.sp
                )
            },
            colors = NavigationBarItemDefaults.colors(indicatorColor = Color(0xFF1C1C24))
        )
    }
}

// ============================================================================
// TELA INICIAL PREMIUM (HERO BANNER + CONTINUAR ASSISTINDO + TOP 10 + CARROSSÉIS)
// ============================================================================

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
    historyItems: List<MediaItemEntity>,
    favoriteKeys: Set<String>,
    isItemFavorited: (MediaItemEntity) -> Boolean,
    hideAdult: Boolean,
    onSelectServer: (Long?) -> Unit,
    onRequestCategoryPreview: (String) -> Unit,
    onOpenCategoryAll: (String) -> Unit,
    onToggleFavorite: (MediaItemEntity) -> Unit,
    onOpenItemDetails: (MediaItemEntity) -> Unit,
    onOpenInfo: (MediaItemEntity) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenServers: () -> Unit,
    onQuickPlay: (MediaItemEntity) -> Unit
) {
    val featuredItem = remember(recentItems, popularMovies) {
        recentItems.firstOrNull { !it.posterUrl.isNullOrBlank() && it.type != MediaType.LIVE_CHANNEL }
            ?: popularMovies.firstOrNull()
            ?: recentItems.firstOrNull()
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(BgDeepBlack),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        // 1. HERO BANNER CINEMATOGRÁFICO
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
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Image(
                                painter = painterResource(id = R.drawable.logo_clica),
                                contentDescription = "WEBPLAY",
                                modifier = Modifier.size(64.dp).clip(CircleShape)
                            )
                            Spacer(Modifier.height(12.dp))
                            Text("Carregue um servidor em Fontes", color = TextSecondary)
                        }
                    }
                }

                // Barra Superior Flutuante
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent)
                            )
                        )
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(id = R.drawable.logo_clica),
                            contentDescription = "WEBPLAY",
                            modifier = Modifier.size(34.dp).clip(CircleShape)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = if (section == NavSection.HOME) "WEBPLAY" else section.label.uppercase(),
                            color = Color.White,
                            fontWeight = FontWeight.Black,
                            fontSize = 18.sp,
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

        // 2. FILTRO DE SERVIDORES & ACESSO RÁPIDO ÀS CATEGORIAS
        item(key = "server_filter_bar") {
            Column(modifier = Modifier.padding(top = 8.dp)) {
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

        // 3. CONTINUAR ASSISTINDO
        if (historyItems.isNotEmpty()) {
            item(key = "continue_watching") {
                SectionCarousel(
                    title = "Continuar Assistindo",
                    items = historyItems,
                    isWideCard = true,
                    onOpenItem = onOpenItemDetails
                )
            }
        }

        // 4. TOP 10 POPULARES
        if (section == NavSection.HOME && popularMovies.size >= 3) {
            item(key = "top_10_section") {
                TopTenCarousel(
                    title = "TOP 10 EM ALTA HOJE",
                    items = popularMovies,
                    onOpenItem = onOpenItemDetails
                )
            }
        }

        // 5. ADICIONADOS RECENTEMENTE
        if (section == NavSection.HOME && recentItems.isNotEmpty()) {
            item(key = "recently_added") {
                SectionCarousel(
                    title = "Adicionados Recentemente",
                    items = recentItems,
                    onOpenItem = onOpenItemDetails
                )
            }
        }

        // 6. SÉRIES EM DESTAQUE
        if (section == NavSection.HOME && featuredSeries.isNotEmpty()) {
            item(key = "featured_series") {
                SectionCarousel(
                    title = "Séries em Destaque",
                    items = featuredSeries,
                    onOpenItem = onOpenItemDetails
                )
            }
        }

        // 7. CARROSSÉIS SOB DEMANDA POR CATEGORIA COM CONTADOR REAL E BOTÃO "VER TODOS ->"
        items(categories, key = { "cat_row_${it.category}" }) { catItem ->
            val previewKey = "${catItem.category}_${selectedServerId}_${selectedMediaType?.name}_$hideAdult"
            val previewList = categoryPreviews[previewKey]

            LaunchedEffect(previewKey) {
                onRequestCategoryPreview(catItem.category)
            }

            Column(modifier = Modifier.fillMaxWidth().padding(top = 20.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = catItem.category,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${catItem.itemCount} títulos",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                    TextButton(onClick = { onOpenCategoryAll(catItem.category) }) {
                        Text(
                            text = "VER TODOS →",
                            color = AccentRed,
                            fontWeight = FontWeight.Black,
                            fontSize = 12.sp
                        )
                    }
                }

                if (previewList == null) {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(120.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = AccentRed, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                    }
                } else {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(previewList, key = { "prev_${it.compositeId}" }) { item ->
                            PremiumPosterCard(item = item, onClick = { onOpenItemDetails(item) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryFullScreen(
    pageState: CategoryPageUiState,
    servers: List<ServerEntity>,
    onSearchChange: (String) -> Unit,
    onSortChange: (CategorySortOrder) -> Unit,
    onSelectServer: (Long?) -> Unit,
    onLoadMore: () -> Unit,
    onOpenItem: (MediaItemEntity) -> Unit,
    onBack: () -> Unit
) {
    val gridState = rememberLazyGridState()

    // Carregamento progressivo automático ao chegar próximo ao final da grade
    val shouldLoadMore by remember {
        derivedStateOf {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = gridState.layoutInfo.totalItemsCount
            total > 0 && lastVisible >= total - 8
        }
    }
    LaunchedEffect(shouldLoadMore, pageState.items.size, pageState.hasMore) {
        if (shouldLoadMore && pageState.hasMore && !pageState.isLoading) {
            onLoadMore()
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(BgDeepBlack)) {
        // Cabeçalho da Categoria
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Color.White)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = pageState.categoryName,
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${pageState.totalCount} títulos disponíveis",
                    color = AccentRed,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Busca dentro da categoria
        OutlinedTextField(
            value = pageState.searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text("Buscar nesta categoria...", color = TextSecondary, fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextSecondary) },
            trailingIcon = {
                if (pageState.searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(Icons.Default.Close, contentDescription = "Limpar", tint = TextSecondary)
                    }
                }
            },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedContainerColor = BgGraphite,
                unfocusedContainerColor = BgGraphite,
                focusedBorderColor = AccentRed,
                unfocusedBorderColor = BorderSubtle
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
        )

        Spacer(Modifier.height(10.dp))

        // Ordenação (A-Z, Z-A, Recentes) + Filtro por Servidor
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(CategorySortOrder.entries) { order ->
                PremiumFilterPill(
                    text = "Ordem: ${order.label}",
                    selected = pageState.sortOrder == order,
                    onClick = { onSortChange(order) }
                )
            }
            item {
                PremiumFilterPill(
                    text = "Todos Servidores",
                    selected = pageState.serverId == null,
                    onClick = { onSelectServer(null) }
                )
            }
            items(servers.filter { it.isActive }) { srv ->
                PremiumFilterPill(
                    text = srv.customName,
                    selected = pageState.serverId == srv.id,
                    statusOnline = srv.connectionStatus == ConnectionStatus.ONLINE,
                    onClick = { onSelectServer(srv.id) }
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        if (pageState.items.isEmpty() && !pageState.isLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Nenhum título encontrado nesta categoria.", color = TextSecondary)
            }
        } else {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(minSize = 128.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(pageState.items, key = { it.compositeId }) { item ->
                    PremiumPosterCard(item = item, onClick = { onOpenItem(item) })
                }
            }

            if (pageState.isLoading) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(color = AccentRed, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Carregando mais títulos...", color = TextSecondary, fontSize = 12.sp)
                }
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
            SubcomposeAsyncImage(
                model = ImageRequest.Builder(context)
                    .data(item.posterUrl)
                    .crossfade(true)
                    .build(),
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                error = { Box(Modifier.fillMaxSize().background(BgGraphite)) }
            )
        } else {
            Box(Modifier.fillMaxSize().background(BgGraphite))
        }

        // Gradiente cinematográfico escuro na base e laterais
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Black.copy(alpha = 0.45f),
                            0.45f to Color.Transparent,
                            0.78f to BgDeepBlack.copy(alpha = 0.85f),
                            1.0f to BgDeepBlack
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .background(AccentRed, RoundedCornerShape(4.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = item.type.label.uppercase(),
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.sp
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = item.category,
                    color = Color(0xFFD0D0DA),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(6.dp))
            Text(
                text = item.title,
                color = Color.White,
                fontSize = 28.sp,
                fontWeight = FontWeight.Black,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 32.sp
            )

            Spacer(Modifier.height(16.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Botão ASSISTIR (Vermelho Netflix)
                Button(
                    onClick = onPlay,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentRed),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 22.dp, vertical = 11.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White)
                    Spacer(Modifier.width(6.dp))
                    Text("ASSISTIR", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                }

                // Botão MINHA LISTA
                OutlinedButton(
                    onClick = onToggleMyList,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.45f)),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.Black.copy(alpha = 0.45f)),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 11.dp)
                ) {
                    Icon(
                        imageVector = if (isInMyList) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = "Favorito",
                        tint = if (isInMyList) AccentRed else Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (isInMyList) "NA LISTA" else "MINHA LISTA",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }

                // Botão Info
                IconButton(
                    onClick = onInfo,
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                        .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                ) {
                    Icon(Icons.Default.Info, contentDescription = "Detalhes", tint = Color.White)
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
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(20.dp),
        color = when {
            selected -> AccentRed
            isFocused -> BgGraphiteLight
            else -> BgGraphite
        },
        border = BorderStroke(
            width = if (isFocused) 1.5.dp else 1.dp,
            color = when {
                selected -> AccentRed
                isFocused -> Color.White
                else -> BorderSubtle
            }
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (statusOnline != null) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .background(if (statusOnline) Color(0xFF00E676) else Color(0xFFFF5252), CircleShape)
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = text,
                color = if (selected) Color.White else Color(0xFFD5D5DF),
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SectionCarousel(
    title: String,
    subtitle: String? = null,
    items: List<MediaItemEntity>,
    isWideCard: Boolean = false,
    onOpenItem: (MediaItemEntity) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = 20.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (!subtitle.isNullOrBlank()) {
                Text(text = subtitle, color = TextSecondary, fontSize = 12.sp)
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(items, key = { it.compositeId }) { item ->
                if (isWideCard) {
                    WideContinueWatchingCard(item = item, onClick = { onOpenItem(item) })
                } else {
                    PremiumPosterCard(item = item, onClick = { onOpenItem(item) })
                }
            }
        }
    }
}

@Composable
private fun TopTenCarousel(
    title: String,
    items: List<MediaItemEntity>,
    onOpenItem: (MediaItemEntity) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = 22.dp)) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "TOP 10",
                color = AccentRed,
                fontWeight = FontWeight.Black,
                fontSize = 20.sp,
                letterSpacing = 1.sp
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = title.removePrefix("TOP 10").trim(),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            itemsIndexed(items, key = { _, it -> "top_${it.compositeId}" }) { index, item ->
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = "${index + 1}",
                        color = AccentRed.copy(alpha = 0.85f),
                        fontSize = 54.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.offset(x = 6.dp, y = 6.dp)
                    )
                    PremiumPosterCard(item = item, onClick = { onOpenItem(item) })
                }
            }
        }
    }
}

@Composable
private fun PremiumPosterCard(
    item: MediaItemEntity,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.07f else 1f, animationSpec = tween(160), label = "cardScale")

    Column(
        modifier = modifier
            .width(136.dp)
            .scale(scale)
            .clip(RoundedCornerShape(10.dp))
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(BgGraphite)
                .border(
                    width = if (isFocused) 2.5.dp else 1.dp,
                    color = if (isFocused) AccentRed else BorderSubtle.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(10.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            if (!item.posterUrl.isNullOrBlank()) {
                SubcomposeAsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(item.posterUrl)
                        .size(260, 380)
                        .crossfade(true)
                        .build(),
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    loading = {
                        CircularProgressIndicator(
                            color = AccentRed,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(22.dp)
                        )
                    },
                    error = { MediaFallbackIcon(item.type) }
                )
            } else {
                MediaFallbackIcon(item.type)
            }

            // Gradiente sutil na base do pôster
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(55.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))
                        )
                    )
            )
        }

        Spacer(Modifier.height(6.dp))
        Text(
            text = item.title,
            color = if (isFocused) Color.White else Color(0xFFE2E2EA),
            fontSize = 13.sp,
            fontWeight = if (isFocused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
    }
}

@Composable
private fun WideContinueWatchingCard(
    item: MediaItemEntity,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.05f else 1f, animationSpec = tween(150), label = "wideScale")

    Column(
        modifier = Modifier
            .width(210.dp)
            .scale(scale)
            .clip(RoundedCornerShape(10.dp))
            .background(BgGraphite)
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = if (isFocused) AccentRed else BorderSubtle,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().height(118.dp).background(BgGraphiteLight),
            contentAlignment = Alignment.Center
        ) {
            if (!item.posterUrl.isNullOrBlank()) {
                SubcomposeAsyncImage(
                    model = ImageRequest.Builder(context).data(item.posterUrl).crossfade(true).build(),
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    error = { MediaFallbackIcon(item.type) }
                )
            } else {
                MediaFallbackIcon(item.type)
            }

            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(Color.Black.copy(alpha = 0.65f), CircleShape)
                    .border(1.5.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
            }

            // Barra de progresso vermelha na base
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color.White.copy(alpha = 0.25f))
            ) {
                Box(modifier = Modifier.fillMaxWidth(0.45f).fillMaxHeight().background(AccentRed))
            }
        }
        Text(
            text = item.title,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
        )
    }
}

// ============================================================================
// TELA DE TV AO VIVO (ESTILO GUIA MODERNO / EPG COM SELO LIVE)
// ============================================================================

@Composable
private fun LiveTvEpgScreen(
    servers: List<ServerEntity>,
    selectedServerId: Long?,
    categories: List<CategoryCountItem>,
    onSelectServer: (Long?) -> Unit,
    onLoadPage: suspend (Long?, String?, Int) -> List<MediaItemEntity>,
    onOpenChannel: (MediaItemEntity) -> Unit,
    onOpenSearch: () -> Unit
) {
    val context = LocalContext.current
    var selectedCategory by remember(selectedServerId) { mutableStateOf<String?>(null) }
    var channels by remember { mutableStateOf<List<MediaItemEntity>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var hasMore by remember { mutableStateOf(true) }

    LaunchedEffect(selectedServerId, selectedCategory, categories) {
        isLoading = true
        val firstPage = onLoadPage(selectedServerId, selectedCategory, 0)
        channels = firstPage
        hasMore = firstPage.size >= 40
        isLoading = false
    }

    Column(modifier = Modifier.fillMaxSize().background(BgDeepBlack)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .background(AccentRed, RoundedCornerShape(4.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text("• AO VIVO", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Black)
                }
                Spacer(Modifier.width(10.dp))
                Text("TV ao Vivo", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            IconButton(onClick = onOpenSearch) {
                Icon(Icons.Default.Search, contentDescription = "Buscar canal", tint = Color.White)
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item { PremiumFilterPill("Todos Servidores", selectedServerId == null) { onSelectServer(null) } }
            items(servers.filter { it.isActive }) { srv ->
                PremiumFilterPill(
                    text = srv.customName,
                    selected = selectedServerId == srv.id,
                    statusOnline = srv.connectionStatus == ConnectionStatus.ONLINE
                ) { onSelectServer(srv.id) }
            }
        }

        if (categories.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item { PremiumFilterPill("Todos Canais", selectedCategory == null) { selectedCategory = null } }
                items(categories, key = { "live_cat_${it.category}" }) { cat ->
                    PremiumFilterPill("${cat.category} (${cat.itemCount})", selectedCategory == cat.category) {
                        selectedCategory = cat.category
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        if (channels.isEmpty() && !isLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Nenhum canal disponível nesta categoria.", color = TextSecondary)
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(channels, key = { _, ch -> ch.compositeId }) { index, channel ->
                    if (index >= channels.size - 6 && hasMore && !isLoading) {
                        LaunchedEffect(channels.size) {
                            isLoading = true
                            val next = onLoadPage(selectedServerId, selectedCategory, channels.size)
                            val ids = channels.map { it.compositeId }.toHashSet()
                            channels = channels + next.filter { it.compositeId !in ids }
                            hasMore = next.size >= 40
                            isLoading = false
                        }
                    }

                    Surface(
                        onClick = { onOpenChannel(channel) },
                        shape = RoundedCornerShape(10.dp),
                        color = BgGraphite,
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(BgGraphiteLight),
                                contentAlignment = Alignment.Center
                            ) {
                                if (!channel.posterUrl.isNullOrBlank()) {
                                    SubcomposeAsyncImage(
                                        model = ImageRequest.Builder(context)
                                            .data(channel.posterUrl)
                                            .size(120, 120)
                                            .crossfade(true)
                                            .build(),
                                        contentDescription = channel.title,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize().padding(4.dp),
                                        error = { Icon(Icons.Default.LiveTv, contentDescription = null, tint = AccentRed) }
                                    )
                                } else {
                                    Icon(Icons.Default.LiveTv, contentDescription = null, tint = AccentRed)
                                }
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = channel.logicalChannelName.ifBlank { channel.title },
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(text = channel.category, color = TextSecondary, fontSize = 12.sp, maxLines = 1)
                            }
                            Box(
                                modifier = Modifier
                                    .background(AccentRed.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(if (channel.qualityLabel.isNotBlank() && channel.qualityLabel != "Padrão") channel.qualityLabel else "LIVE", color = AccentRed, fontSize = 10.sp, fontWeight = FontWeight.Black)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ============================================================================
// MINHA LISTA, HISTÓRICO, CONFIGURAÇÕES E BUSCA GLOBAL OVERLAY
// ============================================================================

@Composable
private fun SimpleCollectionScreen(
    title: String,
    subtitle: String,
    items: List<MediaItemEntity>,
    emptyMessage: String,
    onOpenItem: (MediaItemEntity) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().background(BgDeepBlack).padding(16.dp)) {
        Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
        Text(subtitle, color = TextSecondary, fontSize = 13.sp)
        Spacer(Modifier.height(16.dp))
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(emptyMessage, color = TextSecondary, fontSize = 14.sp)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 132.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(items, key = { it.compositeId }) { item ->
                    PremiumPosterCard(item = item, onClick = { onOpenItem(item) })
                }
            }
        }
    }
}

@Composable
private fun MyListScreen(
    favoritesState: FavoritesUiState,
    onSelectType: (MediaType?) -> Unit,
    onSearchChange: (String) -> Unit,
    onRemoveFavorite: (String) -> Unit,
    onOpenFavorite: (FavoriteEntity) -> Unit
) {
    val context = LocalContext.current

    Column(modifier = Modifier.fillMaxSize().background(BgDeepBlack).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Favorite, contentDescription = null, tint = AccentRed, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(10.dp))
            Column {
                Text("Minha Lista", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
                Text("Seus filmes, séries e canais favoritos", color = TextSecondary, fontSize = 12.sp)
            }
        }

        Spacer(Modifier.height(12.dp))

        // Busca interna na Minha Lista
        OutlinedTextField(
            value = favoritesState.searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text("Pesquisar na Minha Lista...", color = TextSecondary, fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextSecondary) },
            trailingIcon = {
                if (favoritesState.searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(Icons.Default.Close, contentDescription = "Limpar", tint = TextSecondary)
                    }
                }
            },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedContainerColor = BgGraphite,
                unfocusedContainerColor = BgGraphite,
                focusedBorderColor = AccentRed,
                unfocusedBorderColor = BorderSubtle
            ),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(10.dp))

        // Separação em Todos / Filmes / Séries / Canais de TV
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                PremiumFilterPill("Todos", favoritesState.selectedType == null) { onSelectType(null) }
            }
            item {
                PremiumFilterPill("Filmes", favoritesState.selectedType == MediaType.MOVIE) { onSelectType(MediaType.MOVIE) }
            }
            item {
                PremiumFilterPill("Séries", favoritesState.selectedType == MediaType.SERIES) { onSelectType(MediaType.SERIES) }
            }
            item {
                PremiumFilterPill("Canais de TV", favoritesState.selectedType == MediaType.LIVE_CHANNEL) { onSelectType(MediaType.LIVE_CHANNEL) }
            }
        }

        Spacer(Modifier.height(14.dp))

        if (favoritesState.items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (favoritesState.searchQuery.isNotBlank()) {
                        "Nenhum favorito encontrado para \"${favoritesState.searchQuery}\"."
                    } else {
                        "Sua lista está vazia. Toque no ícone de coração em filmes, séries ou canais para salvar aqui."
                    },
                    color = TextSecondary,
                    fontSize = 14.sp
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 136.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(favoritesState.items, key = { it.contentGroupKey }) { fav ->
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onOpenFavorite(fav) }
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(195.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(BgGraphite)
                                .border(1.dp, BorderSubtle, RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (!fav.posterUrl.isNullOrBlank()) {
                                SubcomposeAsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(fav.posterUrl)
                                        .size(260, 380)
                                        .crossfade(true)
                                        .build(),
                                    contentDescription = fav.title,
                                    contentScale = if (fav.type == MediaType.LIVE_CHANNEL) ContentScale.Fit else ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                    error = { MediaFallbackIcon(fav.type) }
                                )
                            } else {
                                MediaFallbackIcon(fav.type)
                            }

                            // Botão rápido de remover dos favoritos
                            IconButton(
                                onClick = { onRemoveFavorite(fav.contentGroupKey) },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .size(30.dp)
                                    .background(Color.Black.copy(alpha = 0.7f), CircleShape)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Favorite,
                                    contentDescription = "Remover dos favoritos",
                                    tint = AccentRed,
                                    modifier = Modifier.size(16.dp)
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(6.dp)
                                    .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(4.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(fav.type.label, color = AccentRed, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = fav.title,
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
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
private fun SettingsScreen(
    servers: List<ServerEntity>,
    syncProgressMap: Map<Long, SyncProgressState>,
    totalItemsCount: Int,
    parentalState: ParentalControlState,
    onSetupParentalPin: (String, String, String, String) -> Result<Unit>,
    onToggleParentalEnabled: (Boolean, String?) -> Result<Unit>,
    onChangeParentalPin: (String, String, String) -> Result<Unit>,
    onResetParentalPin: (String, String, String) -> Result<Unit>,
    onUnlockParentalTemporarily: (String) -> Boolean,
    onLockParentalNow: () -> Unit,
    onRefreshServer: (ServerEntity) -> Unit,
    onRefreshAll: () -> Unit,
    onOpenServers: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(BgDeepBlack),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(id = R.drawable.logo_clica),
                    contentDescription = "WEBPLAY",
                    modifier = Modifier.size(44.dp).clip(CircleShape)
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Configurações WEBPLAY", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black)
                    Text("Status da Sincronização • Catálogo Completo", color = TextSecondary, fontSize = 12.sp)
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = BgGraphite),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("RESUMO DO CATÁLOGO", color = AccentRed, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 1.sp)
                    Text(
                        text = "Servidores cadastrados: ${servers.size} (${servers.count { it.isActive }} ativos)",
                        color = Color.White,
                        fontSize = 14.sp
                    )
                    Text(
                        text = "Total unificado no catálogo: $totalItemsCount títulos",
                        color = Color.White,
                        fontSize = 14.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onRefreshAll,
                            colors = ButtonDefaults.buttonColors(containerColor = AccentRed),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Sincronizar Todos", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                        OutlinedButton(
                            onClick = onOpenServers,
                            border = BorderStroke(1.dp, BorderSubtle),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("Gerenciar Fontes", color = Color.White, fontSize = 13.sp)
                        }
                    }
                }
            }
        }

        item {
            ParentalControlSettingsSection(
                parentalState = parentalState,
                onSetupPin = onSetupParentalPin,
                onToggleEnabled = onToggleParentalEnabled,
                onChangePin = onChangeParentalPin,
                onResetPinWithRecovery = onResetParentalPin,
                onUnlockTemporarily = onUnlockParentalTemporarily,
                onLockNow = onLockParentalNow
            )
        }

        item {
            Text(
                text = "Status da Sincronização por Servidor",
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Black
            )
        }

        items(servers, key = { "sync_stat_${it.id}" }) { server ->
            val progress = syncProgressMap[server.id]
            val channels = progress?.takeIf { it.isSyncing }?.channelsReceived ?: server.channelsCount
            val movies = progress?.takeIf { it.isSyncing }?.moviesReceived ?: server.moviesCount
            val series = progress?.takeIf { it.isSyncing }?.seriesReceived ?: server.seriesCount
            val storedTotal = progress?.storedCount?.takeIf { it > 0 } ?: (channels + movies + series)
            val isSyncing = progress?.isSyncing == true || server.connectionStatus == ConnectionStatus.SYNCING

            Card(
                colors = CardDefaults.cardColors(containerColor = BgGraphite),
                border = BorderStroke(1.dp, BorderSubtle),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val dotColor = when {
                                isSyncing -> Color(0xFFFFAB00)
                                server.connectionStatus == ConnectionStatus.ONLINE -> Color(0xFF00E676)
                                else -> Color(0xFFFF1744)
                            }
                            Box(Modifier.size(10.dp).background(dotColor, CircleShape))
                            Spacer(Modifier.width(8.dp))
                            Text(server.customName, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        }
                        TextButton(onClick = { onRefreshServer(server) }, enabled = !isSyncing) {
                            Text(if (isSyncing) "Sincronizando..." else "Atualizar", color = AccentRed, fontWeight = FontWeight.Bold)
                        }
                    }

                    if (isSyncing) {
                        LinearProgressIndicator(
                            color = AccentRed,
                            trackColor = BgGraphiteLight,
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                        )
                        Text(
                            text = progress?.stage ?: "Sincronizando em blocos...",
                            color = Color(0xFFFFD54F),
                            fontSize = 12.sp
                        )
                    }

                    Text("TV ao vivo: $channels canais", color = Color(0xFFD5D5DF), fontSize = 13.sp)
                    Text("Filmes: $movies filmes", color = Color(0xFFD5D5DF), fontSize = 13.sp)
                    Text("Séries: $series séries", color = Color(0xFFD5D5DF), fontSize = 13.sp)
                    Text(
                        text = "Registros armazenados no banco: $storedTotal",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )

                    val syncText = if (server.lastSyncTimestamp > 0L) {
                        DateUtils.getRelativeTimeSpanString(server.lastSyncTimestamp).toString()
                    } else "Nunca"
                    Text("Última atualização: $syncText", color = TextSecondary, fontSize = 12.sp)

                    val err = progress?.errorMessage
                    if (!err.isNullOrBlank()) {
                        Text("Erro: $err", color = Color(0xFFFF5252), fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun GlobalSearchOverlay(
    query: String,
    servers: List<ServerEntity>,
    selectedServerId: Long?,
    selectedMediaType: MediaType?,
    results: List<MediaItemEntity>,
    onQueryChange: (String) -> Unit,
    onSelectServer: (Long?) -> Unit,
    onSelectMediaType: (MediaType?) -> Unit,
    onOpenItem: (MediaItemEntity) -> Unit,
    onClose: () -> Unit
) {
    val groupedByType = remember(results) {
        listOf(MediaType.MOVIE, MediaType.SERIES, MediaType.LIVE_CHANNEL)
            .mapNotNull { type ->
                val list = results.filter { it.type == type }
                if (list.isEmpty()) null else type to list
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeepBlack.copy(alpha = 0.99f))
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Fechar", tint = Color.White)
            }
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = { Text("Pesquisar filmes, séries ou canais...", color = TextSecondary) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Default.Close, contentDescription = "Limpar", tint = TextSecondary)
                        }
                    }
                },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedContainerColor = BgGraphite,
                    unfocusedContainerColor = BgGraphite,
                    focusedBorderColor = AccentRed,
                    unfocusedBorderColor = BorderSubtle
                ),
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(10.dp))

        // Filtro por tipo de conteúdo
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                PremiumFilterPill("Todos", selectedMediaType == null) { onSelectMediaType(null) }
            }
            items(MediaType.entries) { type ->
                PremiumFilterPill(type.label, selectedMediaType == type) { onSelectMediaType(type) }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Filtro por servidor
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                PremiumFilterPill("Todos Servidores", selectedServerId == null) { onSelectServer(null) }
            }
            items(servers.filter { it.isActive }) { srv ->
                PremiumFilterPill(
                    text = srv.customName,
                    selected = selectedServerId == srv.id,
                    statusOnline = srv.connectionStatus == ConnectionStatus.ONLINE
                ) { onSelectServer(srv.id) }
            }
        }

        Spacer(Modifier.height(14.dp))

        when {
            query.trim().isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "Digite o nome de um filme, série ou canal para pesquisar em todos os servidores.",
                        color = TextSecondary,
                        fontSize = 14.sp
                    )
                }
            }
            results.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Nenhum resultado encontrado para \"$query\".", color = TextSecondary)
                }
            }
            else -> {
                Text(
                    text = "${results.size} resultado(s) encontrado(s)",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    groupedByType.forEach { (type, itemsInType) ->
                        item(key = "search_group_${type.name}") {
                            Column {
                                Text(
                                    text = "${type.label} (${itemsInType.size})",
                                    color = AccentRed,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Black,
                                    modifier = Modifier.padding(bottom = 8.dp)
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    items(itemsInType.take(60), key = { "sr_${it.compositeId}" }) { item ->
                                        PremiumPosterCard(item = item, onClick = { onOpenItem(item) })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaFallbackIcon(type: MediaType) {
    Icon(
        imageVector = when (type) {
            MediaType.MOVIE -> Icons.Default.Movie
            MediaType.SERIES -> Icons.Default.Tv
            MediaType.LIVE_CHANNEL -> Icons.Default.LiveTv
        },
        contentDescription = null,
        tint = AccentRed,
        modifier = Modifier.size(38.dp)
    )
}

// ============================================================================
// TELA DE DETALHES CINEMATOGRÁFICA (PRESERVA MÚLTIPLAS FONTES E HISTÓRICO)
// ============================================================================

@Composable
fun MediaDetailsScreen(
    mediaItem: MediaItemEntity,
    compatibleSources: List<ContentSourceUiModel>,
    watchHistory: WatchHistoryEntity?,
    isInMyList: Boolean,
    seriesInfoCache: Map<String, com.clica.webplay.ui.viewmodel.SeriesInfoUiState>,
    vodInfoCache: Map<String, VodInfoUiState>,
    onLoadSeriesInfo: (Long, String, Boolean) -> Unit,
    onLoadVodInfo: (Long, String, Boolean) -> Unit,
    onToggleMyList: () -> Unit,
    onPlayFromSource: (ContentSourceUiModel, Long, String?) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var selectedSource by remember(compatibleSources, watchHistory) {
        mutableStateOf(
            compatibleSources.find { it.serverId == watchHistory?.lastPlayedServerId }
                ?: compatibleSources.firstOrNull()
        )
    }

    val activeServerId = selectedSource?.serverId ?: mediaItem.serverId
    val seriesKey = "${activeServerId}_${mediaItem.remoteStreamId}"
    val seriesState = seriesInfoCache[seriesKey]
    val vodState = vodInfoCache[seriesKey]

    // Carrega detalhes reais (get_series_info para Séries e get_vod_info para Filmes)
    LaunchedEffect(mediaItem.compositeId, activeServerId) {
        when (mediaItem.type) {
            MediaType.SERIES -> onLoadSeriesInfo(activeServerId, mediaItem.remoteStreamId, false)
            MediaType.MOVIE -> onLoadVodInfo(activeServerId, mediaItem.remoteStreamId, false)
            else -> Unit
        }
    }

    val seasons = seriesState?.data?.seasons.orEmpty()
    var selectedSeasonNumber by remember(seriesKey, seasons) {
        mutableStateOf(seasons.firstOrNull()?.seasonNumber)
    }
    LaunchedEffect(seasons) {
        if (selectedSeasonNumber == null || seasons.none { it.seasonNumber == selectedSeasonNumber }) {
            selectedSeasonNumber = seasons.firstOrNull()?.seasonNumber
        }
    }

    val bannerUrl = vodState?.data?.backdropUrl ?: seriesState?.data?.coverUrl ?: mediaItem.posterUrl

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeepBlack)
            .verticalScroll(rememberScrollState())
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(320.dp).background(BgGraphite)) {
            if (!bannerUrl.isNullOrBlank()) {
                SubcomposeAsyncImage(
                    model = ImageRequest.Builder(context).data(bannerUrl).crossfade(true).build(),
                    contentDescription = mediaItem.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    error = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { MediaFallbackIcon(mediaItem.type) } }
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { MediaFallbackIcon(mediaItem.type) }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent, BgDeepBlack)
                        )
                    )
            )

            Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.background(Color.Black.copy(alpha = 0.55f), CircleShape)
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Color.White)
                }
                Image(
                    painter = painterResource(id = R.drawable.logo_clica),
                    contentDescription = "WEBPLAY",
                    modifier = Modifier.size(34.dp).clip(CircleShape)
                )
            }
        }

        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text(mediaItem.title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.height(4.dp))
            val metaLine = buildList {
                add(mediaItem.type.label)
                (vodState?.data?.genre ?: seriesState?.data?.genre ?: mediaItem.category).let { add(it) }
                (vodState?.data?.releaseYear ?: seriesState?.data?.releaseDate?.take(4))?.let { add(it) }
                vodState?.data?.duration?.let { add(it) }
                vodState?.data?.ageRating?.let { add(it) }
                (vodState?.data?.rating ?: seriesState?.data?.rating)?.let { add("★ $it") }
            }.joinToString("  •  ")
            Text(metaLine, color = AccentRed, fontSize = 13.sp, fontWeight = FontWeight.Bold)

            // Sinopse real (get_vod_info para Filmes ou get_series_info para Séries)
            val realSynopsis = vodState?.data?.synopsis ?: seriesState?.data?.synopsis
            if (mediaItem.type == MediaType.MOVIE && vodState?.isLoading == true) {
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = AccentRed, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Carregando informações do filme...", color = TextSecondary, fontSize = 12.sp)
                }
            } else if (!realSynopsis.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = realSynopsis,
                    color = Color(0xFFD0D0DA),
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            }

            Spacer(Modifier.height(16.dp))

            // Para Filmes e Canais, exibe botão Assistir + Minha Lista. Para Séries, Minha Lista + seleção de episódios abaixo.
            if (mediaItem.type != MediaType.SERIES) {
                val resumeMs = watchHistory?.positionMs ?: 0L
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { selectedSource?.let { onPlayFromSource(it, resumeMs, mediaItem.title) } },
                        enabled = selectedSource?.isAvailable == true,
                        colors = ButtonDefaults.buttonColors(containerColor = AccentRed),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f).height(50.dp)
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
                        border = BorderStroke(1.dp, BorderSubtle),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = BgGraphite),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.height(50.dp)
                    ) {
                        Icon(
                            imageVector = if (isInMyList) Icons.Default.Check else Icons.Default.Add,
                            contentDescription = null,
                            tint = Color.White
                        )
                    }
                }
            } else {
                OutlinedButton(
                    onClick = onToggleMyList,
                    border = BorderStroke(1.dp, BorderSubtle),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = BgGraphite),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(
                        imageVector = if (isInMyList) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = "Favorito",
                        tint = if (isInMyList) AccentRed else Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (isInMyList) "NA MINHA LISTA" else "ADICIONAR À MINHA LISTA",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // =================================================================
            // TEMPORADAS E EPISÓDIOS REAIS (get_series_info)
            // =================================================================
            if (mediaItem.type == MediaType.SERIES) {
                Spacer(Modifier.height(22.dp))
                Text(
                    text = "Temporadas e Episódios",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black
                )
                Spacer(Modifier.height(10.dp))

                when {
                    seriesState == null || seriesState.isLoading -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 18.dp)
                        ) {
                            CircularProgressIndicator(color = AccentRed, strokeWidth = 2.5.dp, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(12.dp))
                            Text("Carregando temporadas e episódios...", color = TextSecondary, fontSize = 13.sp)
                        }
                    }
                    seriesState.errorMessage != null -> {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = BgGraphite),
                            border = BorderStroke(1.dp, AccentRed.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(
                                    text = seriesState.errorMessage,
                                    color = Color(0xFFFF8A80),
                                    fontSize = 13.sp
                                )
                                Spacer(Modifier.height(8.dp))
                                TextButton(onClick = { onLoadSeriesInfo(activeServerId, mediaItem.remoteStreamId, true) }) {
                                    Text("Tentar novamente", color = AccentRed, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    seasons.isEmpty() -> {
                        Text(
                            text = "Nenhuma temporada ou episódio disponível neste servidor.",
                            color = TextSecondary,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(vertical = 10.dp)
                        )
                    }
                    else -> {
                        // Seletor horizontal de temporadas
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(seasons, key = { it.seasonNumber }) { season ->
                                PremiumFilterPill(
                                    text = season.name,
                                    selected = season.seasonNumber == selectedSeasonNumber,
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
                                        val episodeSource = baseSource.copy(streamUrl = episode.streamUrl)
                                        val epLabel = "${mediaItem.title} • T${episode.seasonNumber}E${episode.episodeNumber.toString().padStart(2, '0')}"
                                        onPlayFromSource(episodeSource, 0L, epLabel)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(22.dp))

            // Identificação da Origem (Sem credenciais)
            selectedSource?.let { src ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = BgGraphite),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("FONTE SELECIONADA", color = AccentRed, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 1.sp)
                        Spacer(Modifier.height(6.dp))
                        Text("Servidor: ${src.serverName}", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "Status: ${if (src.connectionStatus == ConnectionStatus.ONLINE) "Conectado" else "Instável/Offline"}",
                            color = if (src.connectionStatus == ConnectionStatus.ONLINE) Color(0xFF00E676) else Color(0xFFFF5252),
                            fontSize = 13.sp
                        )
                        Text(
                            text = "Disponibilidade: ${if (src.isAvailable) "Disponível para reprodução" else "Indisponível"}",
                            color = TextSecondary,
                            fontSize = 13.sp
                        )
                    }
                }
            }

            if (compatibleSources.size > 1) {
                Spacer(Modifier.height(20.dp))
                Text(
                    text = "Outras Fontes Compatíveis (${compatibleSources.size} servidores)",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                Spacer(Modifier.height(8.dp))

                compatibleSources.forEach { source ->
                    val isSelected = source.compositeId == selectedSource?.compositeId
                    OutlinedCard(
                        onClick = { selectedSource = source },
                        border = BorderStroke(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) AccentRed else BorderSubtle
                        ),
                        colors = CardDefaults.cardColors(containerColor = BgGraphite),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(source.serverName, color = Color.White, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = if (source.isAvailable) "Pronto para reprodução" else "Indisponível",
                                    color = TextSecondary,
                                    fontSize = 12.sp
                                )
                            }
                            if (isSelected) {
                                Text("ATIVA", color = AccentRed, fontSize = 11.sp, fontWeight = FontWeight.Black)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(32.dp))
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

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(10.dp),
        color = if (isFocused) BgGraphiteLight else BgGraphite,
        border = BorderStroke(if (isFocused) 2.dp else 1.dp, if (isFocused) AccentRed else BorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(116.dp)
                    .height(68.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(BgGraphiteLight),
                contentAlignment = Alignment.Center
            ) {
                val thumb = episode.thumbnailUrl ?: fallbackCover
                if (!thumb.isNullOrBlank()) {
                    SubcomposeAsyncImage(
                        model = ImageRequest.Builder(context).data(thumb).crossfade(true).build(),
                        contentDescription = episode.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                        error = { Icon(Icons.Default.PlayArrow, contentDescription = null, tint = AccentRed) }
                    )
                }
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .background(Color.Black.copy(alpha = 0.65f), CircleShape)
                        .border(1.dp, Color.White, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Reproduzir", tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Episódio ${episode.episodeNumber.toString().padStart(2, '0')}",
                    color = AccentRed,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Black
                )
                Text(
                    text = episode.title,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!episode.duration.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(text = episode.duration, color = TextSecondary, fontSize = 11.sp)
                }
            }
        }
    }
}

// ============================================================================
// GERENCIAMENTO DE FONTES (VISUAL PREMIUM MANTENDO 100% DA LÓGICA)
// ============================================================================

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContentSourcesScreen(
    servers: List<ServerEntity>,
    onRefreshServer: (ServerEntity) -> Unit,
    onToggleServer: (ServerEntity, Boolean) -> Unit,
    onAddServer: (String, String, String, String) -> Unit,
    onEditServer: (ServerEntity, String, String, String, String) -> Unit,
    onDeleteServer: (ServerEntity) -> Unit,
    onBack: () -> Unit
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var serverToEdit by remember { mutableStateOf<ServerEntity?>(null) }
    var serverToDelete by remember { mutableStateOf<ServerEntity?>(null) }
    val errorMap by IptvApiService.errorMap.collectAsState()

    Scaffold(
        containerColor = BgDeepBlack,
        topBar = {
            TopAppBar(
                title = { Text("Fontes de Conteúdo", color = Color.White, fontWeight = FontWeight.Black) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Color.White)
                    }
                },
                actions = {
                    Image(
                        painter = painterResource(id = R.drawable.logo_clica),
                        contentDescription = "CLICA",
                        modifier = Modifier.padding(end = 12.dp).size(32.dp).clip(CircleShape)
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BgDeepBlack)
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = AccentRed
            ) {
                Icon(Icons.Default.Add, contentDescription = "Adicionar Servidor", tint = Color.White)
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 8.dp)
        ) {
            items(servers, key = { it.id }) { server ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = BgGraphite),
                    border = BorderStroke(1.dp, BorderSubtle),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val statusColor = when (server.connectionStatus) {
                                    ConnectionStatus.ONLINE -> Color(0xFF00E676)
                                    ConnectionStatus.SYNCING -> Color(0xFFFFAB00)
                                    else -> Color(0xFFFF1744)
                                }
                                Box(Modifier.size(10.dp).background(statusColor, CircleShape))
                                Spacer(Modifier.width(10.dp))
                                Text(server.customName, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            }
                            Switch(
                                checked = server.isActive,
                                onCheckedChange = { onToggleServer(server, it) },
                                colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = AccentRed)
                            )
                        }

                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Filmes: ${server.moviesCount}   •   Séries: ${server.seriesCount}   •   Canais: ${server.channelsCount}",
                            color = Color(0xFFD0D0DA),
                            fontSize = 13.sp
                        )

                        val errMsg = errorMap[server.id]
                        if (server.connectionStatus == ConnectionStatus.ERROR && !errMsg.isNullOrBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(text = "Erro: $errMsg", color = Color(0xFFFF5252), fontSize = 12.sp)
                        }

                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val syncText = if (server.lastSyncTimestamp > 0L) {
                                DateUtils.getRelativeTimeSpanString(server.lastSyncTimestamp).toString()
                            } else "Nunca"
                            Text("Última sincronização: $syncText", color = TextSecondary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                IconButton(onClick = { serverToEdit = server }) {
                                    Icon(Icons.Default.Edit, contentDescription = "Editar servidor", tint = Color.White, modifier = Modifier.size(20.dp))
                                }
                                IconButton(onClick = { serverToDelete = server }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Excluir servidor", tint = Color(0xFFFF5252), modifier = Modifier.size(20.dp))
                                }
                                FilledTonalButton(
                                    onClick = { onRefreshServer(server) },
                                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = BgGraphiteLight)
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, tint = AccentRed, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Atualizar", color = Color.White, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var name by remember { mutableStateOf("") }
        var host by remember { mutableStateOf("") }
        var user by remember { mutableStateOf("") }
        var pass by remember { mutableStateOf("") }

        AlertDialog(
            containerColor = BgGraphite,
            onDismissRequest = { showAddDialog = false },
            title = { Text("Adicionar Servidor IPTV", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nome (Ex: Servidor 03)") })
                    OutlinedTextField(value = host, onValueChange = { host = it }, label = { Text("URL do Servidor (http://...)") })
                    OutlinedTextField(value = user, onValueChange = { user = it }, label = { Text("Usuário") })
                    OutlinedTextField(value = pass, onValueChange = { pass = it }, label = { Text("Senha") })
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = AccentRed),
                    onClick = {
                        if (name.isNotBlank() && host.isNotBlank()) {
                            onAddServer(name, host, user, pass)
                            showAddDialog = false
                        }
                    }
                ) { Text("Salvar e Sincronizar", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("Cancelar", color = TextSecondary) }
            }
        )
    }

    // Diálogo para Editar Servidor existente
    serverToEdit?.let { srv ->
        var name by remember(srv.id) { mutableStateOf(srv.customName) }
        var host by remember(srv.id) { mutableStateOf(srv.hostUrl) }
        var user by remember(srv.id) { mutableStateOf(srv.username) }
        var pass by remember(srv.id) { mutableStateOf(srv.password) }

        AlertDialog(
            containerColor = BgGraphite,
            onDismissRequest = { serverToEdit = null },
            title = { Text("Editar Servidor IPTV", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nome") })
                    OutlinedTextField(value = host, onValueChange = { host = it }, label = { Text("URL do Servidor (http://...)") })
                    OutlinedTextField(value = user, onValueChange = { user = it }, label = { Text("Usuário") })
                    OutlinedTextField(value = pass, onValueChange = { pass = it }, label = { Text("Senha") })
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = AccentRed),
                    onClick = {
                        if (name.isNotBlank() && host.isNotBlank()) {
                            onEditServer(srv, name, host, user, pass)
                            serverToEdit = null
                        }
                    }
                ) { Text("Salvar e Sincronizar", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { serverToEdit = null }) { Text("Cancelar", color = TextSecondary) }
            }
        )
    }

    // Diálogo de confirmação para Excluir Servidor
    serverToDelete?.let { srv ->
        AlertDialog(
            containerColor = BgGraphite,
            onDismissRequest = { serverToDelete = null },
            title = { Text("Excluir Servidor", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "Deseja realmente excluir o servidor '${srv.customName}'? Todos os canais, filmes e séries vinculados a ele serão removidos do catálogo.",
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = AccentRed),
                    onClick = {
                        onDeleteServer(srv)
                        serverToDelete = null
                    }
                ) { Text("Excluir", color = Color.White, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { serverToDelete = null }) { Text("Cancelar", color = TextSecondary) }
            }
        )
    }
}

// ============================================================================
// PLAYER (PRESERVA 100% DA LÓGICA EXOPLAYER, LEGENDAS, ROTAÇÃO E FALLBACK)
// ============================================================================

private data class SubtitleTrackOption(
    val label: String,
    val group: Tracks.Group,
    val trackIndex: Int,
    val isSelected: Boolean
)

@OptIn(UnstableApi::class)
@Composable
fun WebplayPlayerScreen(
    mediaItem: MediaItemEntity,
    displayTitle: String,
    initialSource: ContentSourceUiModel,
    compatibleSources: List<ContentSourceUiModel>,
    startPositionMs: Long,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onSaveProgress: (Long, Long, Long) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    val isLiveChannel = mediaItem.type == MediaType.LIVE_CHANNEL

    // Monta lista ordenada de fontes reais disponíveis (sem duplicar URLs)
    val allAvailableSources = remember(compatibleSources, initialSource) {
        val list = if (compatibleSources.isNotEmpty()) compatibleSources else listOf(initialSource)
        list.distinctBy { it.streamUrl }
    }

    var currentSource by remember { mutableStateOf(initialSource) }
    var previousWorkingSource by remember { mutableStateOf<ContentSourceUiModel?>(null) }
    var isAutoQuality by remember { mutableStateOf(true) }
    var failedUrls by remember { mutableStateOf<Set<String>>(emptySet()) }
    var qualitySwitchBanner by remember { mutableStateOf<String?>(null) }
    var showQualityMenu by remember { mutableStateOf(false) }

    var playbackError by remember { mutableStateOf(false) }
    var playbackErrorMessage by remember { mutableStateOf<String?>(null) }
    var isBuffering by remember { mutableStateOf(true) }
    var retryToken by remember { mutableIntStateOf(0) }
    var lastPositionMs by remember { mutableLongStateOf(startPositionMs) }
    var showSubtitlesDialog by remember { mutableStateOf(false) }
    var subtitleOptions by remember { mutableStateOf<List<SubtitleTrackOption>>(emptyList()) }
    var subtitlesDisabled by remember { mutableStateOf(false) }
    var showTopControls by remember { mutableStateOf(true) }

    // Oculta aviso discreto de troca/recuperação de qualidade após 3 segundos
    LaunchedEffect(qualitySwitchBanner) {
        if (qualitySwitchBanner != null) {
            delay(3200)
            qualitySwitchBanner = null
        }
    }

    DisposableEffect(activity, isLandscape) {
        val window = activity?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (isLandscape) {
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    DisposableEffect(activity) {
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        }
    }

    // Cria uma única instância de ExoPlayer e troca apenas o MediaItem ao alternar qualidade
    val exoPlayer = remember(context) {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15000, 30000, 2500, 5000)
            .build()
        ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .build().apply {
                trackSelectionParameters = trackSelectionParameters
                    .buildUpon()
                    .setPreferredTextLanguages("pt", "pt-BR", "por")
                    .build()
            }
    }

    // Atualiza o fluxo de mídia no mesmo player (troca rápida sem fechar a tela nem recriar ExoPlayer)
    LaunchedEffect(currentSource.streamUrl, retryToken) {
        isBuffering = true
        playbackError = false
        exoPlayer.setMediaItem(MediaItem.fromUri(currentSource.streamUrl))
        if (!isLiveChannel && lastPositionMs > 0L) {
            exoPlayer.seekTo(lastPositionMs)
        }
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    // Marca a fonte atual como estável/funcionando para eventual retorno automático
                    previousWorkingSource = currentSource
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                lastPositionMs = exoPlayer.currentPosition.coerceAtLeast(lastPositionMs)
                val failedUrl = currentSource.streamUrl
                val updatedFailedUrls = failedUrls + failedUrl
                failedUrls = updatedFailedUrls

                // Busca automática em cascata ao encontrar erro ou falha de conexão:
                // Prioriza outras qualidades/servidores disponíveis para o conteúdo (canal ou VOD)
                val candidates = allAvailableSources.filter {
                    it.isAvailable && it.streamUrl !in updatedFailedUrls
                }
                val sameQualityOtherServer = candidates.firstOrNull {
                    it.qualityLabel.equals(currentSource.qualityLabel, ignoreCase = true) &&
                        it.serverId != currentSource.serverId
                }
                val nextFallback = sameQualityOtherServer
                    ?: candidates.firstOrNull()
                    ?: previousWorkingSource?.takeIf {
                        it.streamUrl != failedUrl && it.streamUrl !in updatedFailedUrls
                    }

                if (nextFallback != null) {
                    val qPart = nextFallback.qualityLabel.takeIf { it.isNotBlank() && it != "Padrão" }
                    val destLabel = listOfNotNull(qPart, nextFallback.serverName).joinToString(" • ")
                    qualitySwitchBanner = "Falha na conexão. Buscando outra opção: $destLabel..."
                    isBuffering = true
                    playbackError = false
                    currentSource = nextFallback
                    return
                }

                isBuffering = false
                playbackErrorMessage = error.localizedMessage ?: "Erro de conexão ou stream indisponível."
                playbackError = true
            }

            override fun onTracksChanged(tracks: Tracks) {
                val list = mutableListOf<SubtitleTrackOption>()
                for (group in tracks.groups) {
                    if (group.type == C.TRACK_TYPE_TEXT) {
                        for (i in 0 until group.length) {
                            val format = group.getTrackFormat(i)
                            val lang = format.language?.uppercase() ?: ""
                            val lbl = format.label?.takeIf { it.isNotBlank() }
                                ?: if (lang.isNotBlank()) "Legenda ($lang)" else "Faixa de Legenda ${list.size + 1}"
                            list.add(
                                SubtitleTrackOption(
                                    label = lbl,
                                    group = group,
                                    trackIndex = i,
                                    isSelected = group.isTrackSelected(i)
                                )
                            )
                        }
                    }
                }
                subtitleOptions = list
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            onSaveProgress(currentSource.serverId, exoPlayer.currentPosition, exoPlayer.duration.coerceAtLeast(0L))
            exoPlayer.removeListener(listener)
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
            exoPlayer.release()
        }
    }

    LaunchedEffect(exoPlayer, currentSource.serverId) {
        while (true) {
            delay(5000)
            if (exoPlayer.isPlaying) {
                lastPositionMs = exoPlayer.currentPosition
                onSaveProgress(currentSource.serverId, lastPositionMs, exoPlayer.duration.coerceAtLeast(0L))
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    setShowSubtitleButton(true)
                    controllerShowTimeoutMs = 4000
                    controllerHideOnTouch = true
                    setControllerVisibilityListener(
                        PlayerView.ControllerVisibilityListener { visibility ->
                            showTopControls = (visibility == View.VISIBLE)
                        }
                    )
                    keepScreenOn = true
                }
            },
            update = { view -> view.player = exoPlayer },
            modifier = Modifier.fillMaxSize()
        )

        if (isBuffering && !playbackError) {
            CircularProgressIndicator(
                color = AccentRed,
                modifier = Modifier.align(Alignment.Center).size(46.dp)
            )
        }

        // Aviso discreto durante troca ou recuperação de qualidade
        qualitySwitchBanner?.let { msg ->
            Surface(
                color = Color.Black.copy(alpha = 0.8f),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, AccentRed.copy(alpha = 0.6f)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 84.dp)
            ) {
                Text(
                    text = msg,
                    color = Color.White,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }

        // Barra Superior Minimalista do Player (oculta automaticamente após 4s e reaparece ao tocar/clicar)
        AnimatedVisibility(
            visible = showTopControls || showQualityMenu || showSubtitlesDialog || playbackError,
            enter = fadeIn(animationSpec = tween(220)),
            exit = fadeOut(animationSpec = tween(280)),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.82f), Color.Transparent))
                )
                .padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Fechar", tint = Color.White)
                }
                Column {
                    Text(
                        text = displayTitle,
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val qualityBadge = currentSource.qualityLabel.takeIf { it.isNotBlank() && it != "Padrão" }
                    val subInfo = buildList {
                        add(currentSource.serverName)
                        if (qualityBadge != null) add(if (isAutoQuality) "Auto ($qualityBadge)" else qualityBadge)
                    }.joinToString(" • ")
                    Text(
                        text = subInfo,
                        color = AccentRed,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                // Botão de Favorito (Coração) no Player (TV ao Vivo, Filmes e Séries)
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = "Favorito",
                        tint = if (isFavorite) AccentRed else Color.White
                    )
                }

                // Seletor de Qualidade para TV ao Vivo (aparece sempre que houver 1+ fontes de canal)
                if (isLiveChannel && allAvailableSources.isNotEmpty()) {
                    val activeLabel = if (isAutoQuality) {
                        "Auto"
                    } else {
                        currentSource.qualityLabel.ifBlank { "Qualidade" }
                    }
                    Surface(
                        onClick = { showQualityMenu = true },
                        shape = RoundedCornerShape(16.dp),
                        color = Color.Black.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, AccentRed.copy(alpha = 0.8f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.HighQuality,
                                contentDescription = "Qualidade",
                                tint = AccentRed,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = activeLabel,
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                }

                IconButton(onClick = { showSubtitlesDialog = true }) {
                    Icon(
                        imageVector = Icons.Default.Subtitles,
                        contentDescription = "Legendas",
                        tint = if (!subtitlesDisabled && subtitleOptions.any { it.isSelected }) AccentRed else Color.White
                    )
                }
                IconButton(onClick = {
                    activity?.requestedOrientation = if (isLandscape) {
                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                    } else {
                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    }
                }) {
                    Icon(Icons.Default.ScreenRotation, contentDescription = "Girar tela", tint = Color.White)
                }
            }
        }
        }

        // Menu Discreto de Troca de Qualidade e Servidor (Vertical + Horizontal + TV)
        if (showQualityMenu && isLiveChannel) {
            AlertDialog(
                containerColor = BgGraphite,
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
                modifier = Modifier
                    .fillMaxWidth(if (isLandscape) 0.56f else 0.90f)
                    .heightIn(max = if (isLandscape) 340.dp else 560.dp),
                onDismissRequest = { showQualityMenu = false },
                title = {
                    Column {
                        Text(displayTitle.uppercase(), color = AccentRed, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                        Text("Selecionar Qualidade / Servidor", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    }
                },
                text = {
                    val bestAuto = allAvailableSources.firstOrNull { it.isAvailable } ?: currentSource
                    val qualityCounts = allAvailableSources.groupingBy { it.qualityLabel.ifBlank { "Padrão" } }.eachCount()
                    val distinctServersCount = allAvailableSources.map { it.serverId }.distinct().size
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        item(key = "quality_auto") {
                            QualityOptionRow(
                                label = "Auto (${bestAuto.qualityLabel.ifBlank { "Melhor disponível" }})",
                                subtitle = "Seleciona automaticamente a melhor fonte • ${bestAuto.serverName}",
                                selected = isAutoQuality,
                                onClick = {
                                    isAutoQuality = true
                                    failedUrls = emptySet()
                                    if (currentSource.streamUrl != bestAuto.streamUrl) {
                                        qualitySwitchBanner = "Trocando para Auto (${bestAuto.qualityLabel.ifBlank { bestAuto.serverName }})..."
                                        currentSource = bestAuto
                                    }
                                    showQualityMenu = false
                                }
                            )
                        }
                        items(allAvailableSources, key = { it.streamUrl }) { src ->
                            val qLabel = src.qualityLabel.ifBlank { "Padrão" }
                            val isSelected = !isAutoQuality && currentSource.streamUrl == src.streamUrl
                            val showServerTag = (qualityCounts[qLabel] ?: 0) > 1 || distinctServersCount > 1
                            QualityOptionRow(
                                label = qLabel,
                                subtitle = if (showServerTag) src.serverName else null,
                                selected = isSelected,
                                onClick = {
                                    isAutoQuality = false
                                    failedUrls = failedUrls - src.streamUrl
                                    if (currentSource.streamUrl != src.streamUrl) {
                                        qualitySwitchBanner = "Trocando para $qLabel (${src.serverName})..."
                                        currentSource = src
                                    }
                                    showQualityMenu = false
                                }
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showQualityMenu = false }) { Text("Fechar", color = TextSecondary) }
                }
            )
        }

        if (showSubtitlesDialog) {
            AlertDialog(
                containerColor = BgGraphite,
                onDismissRequest = { showSubtitlesDialog = false },
                title = { Text("Legendas", color = Color.White, fontWeight = FontWeight.Bold) },
                text = {
                    if (subtitleOptions.isEmpty()) {
                        Text("Este vídeo não possui faixas de legenda embutidas.", color = TextSecondary)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton(
                                onClick = {
                                    subtitlesDisabled = true
                                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                        .buildUpon()
                                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                        .build()
                                    showSubtitlesDialog = false
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = if (subtitlesDisabled) "✓ Desativadas" else "Desativar legendas",
                                    color = if (subtitlesDisabled) AccentRed else Color.White
                                )
                            }
                            subtitleOptions.forEach { option ->
                                TextButton(
                                    onClick = {
                                        subtitlesDisabled = false
                                        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                            .buildUpon()
                                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                            .setOverrideForType(
                                                TrackSelectionOverride(option.group.mediaTrackGroup, option.trackIndex)
                                            )
                                            .build()
                                        showSubtitlesDialog = false
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = if (!subtitlesDisabled && option.isSelected) "✓ ${option.label}" else option.label,
                                        color = if (!subtitlesDisabled && option.isSelected) AccentRed else Color.White
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showSubtitlesDialog = false }) { Text("Fechar", color = TextSecondary) }
                }
            )
        }

        if (playbackError) {
            val alternatives = allAvailableSources.filter { it.streamUrl != currentSource.streamUrl && it.isAvailable }
            AlertDialog(
                containerColor = BgGraphite,
                onDismissRequest = { playbackError = false },
                title = { Text("Falha na fonte: ${currentSource.serverName}", color = Color.White) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = playbackErrorMessage ?: "Não foi possível reproduzir este conteúdo.",
                            color = TextSecondary,
                            fontSize = 13.sp
                        )
                        Button(
                            colors = ButtonDefaults.buttonColors(containerColor = AccentRed),
                            onClick = {
                                playbackError = false
                                failedUrls = failedUrls - currentSource.streamUrl
                                isBuffering = true
                                retryToken++
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Tentar Novamente", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                        if (alternatives.isNotEmpty()) {
                            Text("Ou escolha outra qualidade/fonte disponível:", color = Color.White, fontSize = 13.sp)
                            alternatives.take(5).forEach { alt ->
                                Button(
                                    colors = ButtonDefaults.buttonColors(containerColor = BgGraphiteLight),
                                    onClick = {
                                        playbackError = false
                                        isAutoQuality = false
                                        failedUrls = failedUrls - alt.streamUrl
                                        currentSource = alt
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    val qTag = alt.qualityLabel.takeIf { it.isNotBlank() && it != "Padrão" }?.let { " • $it" } ?: ""
                                    Text("${alt.serverName}$qTag", color = Color.White)
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = onClose) { Text("Sair do Player", color = TextSecondary) }
                }
            )
        }
    }
}

@Composable
private fun QualityOptionRow(
    label: String,
    subtitle: String?,
    selected: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(8.dp),
        color = when {
            isFocused -> AccentRed.copy(alpha = 0.28f)
            selected -> BgGraphiteLight
            else -> Color.Transparent
        },
        border = BorderStroke(
            width = if (isFocused || selected) 1.5.dp else 1.dp,
            color = when {
                isFocused -> Color.White
                selected -> AccentRed
                else -> BorderSubtle
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (selected) "✓  $label" else label,
                    color = if (selected) AccentRed else Color.White,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 14.sp
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(text = subtitle, color = TextSecondary, fontSize = 11.sp)
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
