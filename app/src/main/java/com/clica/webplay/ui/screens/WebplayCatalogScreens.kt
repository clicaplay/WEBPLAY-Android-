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
import androidx.compose.animation.animateColorAsState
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



@Composable
internal fun SmartSearchScreen(
    viewModel: WebplayMainViewModel,
    servers: List<ServerEntity>,
    onClose: () -> Unit,
    onSelectItem: (MediaItemEntity) -> Unit
) {
    val context = LocalContext.current
    val rawQuery by viewModel.rawSearchQuery.collectAsState()
    val searchState by viewModel.searchUiState.collectAsState()
    val homeState by viewModel.uiState.collectAsState()
    val quickGenres = remember(homeState.categories) {
        val curated = listOf(
            "Ação", "Comédia", "Terror", "Suspense", "Animação",
            "Infantil", "Drama", "Ficção", "Documentário", "Esportes",
            "4K", "Dublado", "Legendado"
        )
        val dynamicCats = homeState.categories
            .map { it.category.trim() }
            .filter { it.length in 3..26 }
            .take(10)
        (curated + dynamicCats).distinctBy { it.lowercase() }
    }
    val uiPrefs = remember(context) {
        context.getSharedPreferences("webplay_ui_prefs", Context.MODE_PRIVATE)
    }
    var recentSearches by remember {
        mutableStateOf(
            uiPrefs.getString("recent_searches", "")
                ?.split("|")
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                .orEmpty()
        )
    }

    fun saveSearchTerm(term: String) {
        val clean = term.trim()
        if (clean.length < 2) return
        val updated = (listOf(clean) + recentSearches.filterNot { it.equals(clean, ignoreCase = true) }).take(8)
        recentSearches = updated
        uiPrefs.edit().putString("recent_searches", updated.joinToString("|")).apply()
    }

    fun clearSearchHistory() {
        recentSearches = emptyList()
        uiPrefs.edit().remove("recent_searches").apply()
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
            WebplayFocusIconButton(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Voltar",
                onClick = onClose
            )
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

        Spacer(Modifier.height(6.dp))

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "genre_all") {
                PremiumFilterPill(
                    text = "Todos Gêneros",
                    selected = searchState.selectedCategory == null,
                    onClick = { viewModel.selectSearchCategory(null) }
                )
            }
            items(quickGenres, key = { "genre_$it" }) { genre ->
                val isSelected = searchState.selectedCategory.equals(genre, ignoreCase = true)
                PremiumFilterPill(
                    text = genre,
                    selected = isSelected,
                    onClick = {
                        viewModel.selectSearchCategory(if (isSelected) null else genre)
                    }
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

        val hasActiveSearchFilter = rawQuery.isNotBlank() || !searchState.selectedCategory.isNullOrBlank()

        if (!hasActiveSearchFilter) {
            if (recentSearches.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Buscas recentes",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        TextButton(onClick = { clearSearchHistory() }) {
                            Text("Limpar", color = AccentRed, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(recentSearches, key = { "hist_$it" }) { term ->
                            PremiumFilterPill(
                                text = term,
                                selected = false,
                                onClick = { viewModel.updateSearchQuery(term) }
                            )
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                    Text(
                        text = "Toque em uma busca recente ou digite o nome de um filme, série ou canal ao vivo.",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
            } else {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "Digite o nome de um filme, série ou canal ao vivo.",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                }
            }
        } else if (searchState.results.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val filterDesc = buildString {
                    if (rawQuery.isNotBlank()) append("\"${rawQuery.trim()}\"")
                    if (!searchState.selectedCategory.isNullOrBlank()) {
                        if (isNotEmpty()) append(" • ")
                        append("gênero ${searchState.selectedCategory}")
                    }
                }
                Text(
                    text = "Nenhum resultado encontrado para $filterDesc.",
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
                        onClick = {
                            saveSearchTerm(rawQuery)
                            onSelectItem(item)
                        }
                    )
                }
            }
        }
    }
}

@Composable
internal fun LiveChannelsScreen(
    viewModel: WebplayMainViewModel,
    servers: List<ServerEntity>,
    selectedServerId: Long?,
    favoriteKeys: Set<String>,
    selectedCategory: String? = null,
    isFavoritesFilterActive: Boolean = false,
    onSelectCategory: (String?) -> Unit = {},
    onSetFavoritesFilter: (Boolean) -> Unit = {},
    focusRequestNonce: Int = 0,
    onSelectServer: (Long?) -> Unit,
    onToggleFavorite: (MediaItemEntity) -> Unit,
    onPlayChannel: (MediaItemEntity) -> Unit,
    onOpenGuide: () -> Unit,
    onOpenSearch: () -> Unit,
    onBack: () -> Unit
) {
    val homeState by viewModel.uiState.collectAsState()
    val parentalState by viewModel.parentalState.collectAsState()
    val epgNowNextMap by viewModel.epgNowNextMap.collectAsState()
    val favoriteLiveChannels by viewModel.favoriteLiveChannels.collectAsState()
    var epgClockMs by remember { mutableStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            epgClockMs = System.currentTimeMillis()
        }
    }
    val configuration = LocalConfiguration.current
    val isTvOrLargeScreen = configuration.screenWidthDp >= 600
    val listState = rememberLazyListState()

    var showMobileCategoriesDrawer by remember { mutableStateOf(false) }
    var channels by remember { mutableStateOf<List<MediaItemEntity>>(emptyList()) }
    var nextOffset by remember { mutableStateOf(0) }
    var loadGeneration by remember { mutableStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var hasMore by remember { mutableStateOf(true) }
    val pageSize = 60
    val firstChannelFocusRequester = remember { FocusRequester() }
    val guideButtonFocusRequester = remember { FocusRequester() }
    val destaquesFocusRequester = remember { FocusRequester() }
    var lastHandledFocusNonce by remember { mutableStateOf(focusRequestNonce) }

    val channelCategories = remember(homeState.categories) {
        homeState.categories.distinctBy { it.category }
    }

    BackHandler(enabled = showMobileCategoriesDrawer) {
        showMobileCategoriesDrawer = false
    }

    suspend fun loadPage(reset: Boolean) {
        if (isFavoritesFilterActive) {
            val myGen = if (reset) {
                loadGeneration += 1
                loadGeneration
            } else {
                loadGeneration
            }
            isLoading = true
            try {
                val resolvedFavorites = viewModel.resolveFavoriteChannelsToMediaItems(
                    favorites = favoriteLiveChannels,
                    serverIdFilter = selectedServerId
                )
                if (myGen != loadGeneration) return
                channels = resolvedFavorites
                nextOffset = resolvedFavorites.size
                hasMore = false
                if (resolvedFavorites.isNotEmpty()) {
                    viewModel.loadEpgForChannels(resolvedFavorites)
                }
            } finally {
                if (myGen == loadGeneration) {
                    isLoading = false
                }
            }
            return
        }

        if (!reset && (isLoading || !hasMore)) return
        val myGen = if (reset) {
            loadGeneration += 1
            loadGeneration
        } else {
            loadGeneration
        }
        isLoading = true
        val offset = if (reset) 0 else nextOffset
        try {
            val page = viewModel.loadLiveChannelsPage(
                serverId = selectedServerId,
                category = selectedCategory,
                offset = offset,
                limit = pageSize
            )
            if (myGen != loadGeneration) return
            channels = if (reset) {
                page.distinctBy { it.logicalChannelKey.ifBlank { it.compositeId } }
            } else {
                (channels + page).distinctBy { it.logicalChannelKey.ifBlank { it.compositeId } }
            }
            nextOffset = offset + page.size
            hasMore = page.size >= pageSize
            if (page.isNotEmpty()) {
                viewModel.loadEpgForChannels(page)
            }
        } finally {
            if (myGen == loadGeneration) {
                isLoading = false
            }
        }
    }

    var hasLoadedOnce by remember { mutableStateOf(false) }
    LaunchedEffect(selectedServerId, selectedCategory, isFavoritesFilterActive, parentalState.isLocked) {
        channels = emptyList()
        nextOffset = 0
        hasMore = !isFavoritesFilterActive
        isLoading = true
        loadPage(reset = true)
        hasLoadedOnce = true
        if (channels.isNotEmpty() && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) {
            runCatching { listState.scrollToItem(0) }
        }
    }
    LaunchedEffect(favoriteLiveChannels, isFavoritesFilterActive, selectedServerId, parentalState.isLocked) {
        if (isFavoritesFilterActive && hasLoadedOnce) {
            loadPage(reset = true)
        }
    }
    LaunchedEffect(homeState.totalCatalogCount) {
        if (hasLoadedOnce && !isFavoritesFilterActive && channels.isEmpty() && !isLoading && homeState.totalCatalogCount > 0) {
            loadPage(reset = true)
        }
    }

    val shouldLoadMore by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val totalItems = layoutInfo.totalItemsCount
            !isFavoritesFilterActive && totalItems > 0 && lastVisibleIndex >= totalItems - 10 && hasMore && !isLoading
        }
    }
    LaunchedEffect(shouldLoadMore, nextOffset, selectedServerId, selectedCategory, isFavoritesFilterActive) {
        if (shouldLoadMore) {
            loadPage(reset = false)
        }
    }

    LaunchedEffect(focusRequestNonce) {
        if (isTvOrLargeScreen &&
            focusRequestNonce > 0 &&
            focusRequestNonce != lastHandledFocusNonce
        ) {
            onSetFavoritesFilter(false)
            onSelectCategory(null)
            lastHandledFocusNonce = focusRequestNonce
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(BgDeepBlack)) {
        Row(modifier = Modifier.fillMaxSize()) {
            if (isTvOrLargeScreen) {
                LeftCategorySidebar(
                    sectionTitle = "CATEGORIAS • CANAIS",
                    categories = channelCategories,
                    activeCategoryName = selectedCategory,
                    onSelectAll = {
                        onSetFavoritesFilter(false)
                        onSelectCategory(null)
                    },
                    onSelectCategory = { cat ->
                        onSetFavoritesFilter(false)
                        onSelectCategory(cat)
                    },
                    destaquesFocusRequester = destaquesFocusRequester,
                    focusRequestNonce = if (selectedCategory == null && !isFavoritesFilterActive) focusRequestNonce else 0,
                    pinnedFavoritesCount = favoriteLiveChannels.size,
                    isFavoritesSelected = isFavoritesFilterActive,
                    onSelectFavorites = {
                        onSetFavoritesFilter(true)
                        onSelectCategory(null)
                    },
                    modifier = Modifier.width(232.dp)
                )
            }

            Column(modifier = Modifier.weight(1f).fillMaxHeight().background(BgDeepBlack)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        WebplayFocusIconButton(
                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Voltar",
                            onClick = onBack
                        )
                        Spacer(Modifier.width(4.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Canais ao Vivo",
                                color = Color.White,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (isFavoritesFilterActive) {
                                Text(
                                    text = "★ Favoritos (${favoriteLiveChannels.size})",
                                    color = RatingGold,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else if (selectedCategory != null) {
                                Text(
                                    text = selectedCategory!!,
                                    color = AccentRed,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (!isTvOrLargeScreen && (channelCategories.isNotEmpty() || favoriteLiveChannels.isNotEmpty())) {
                            WebplayFocusIconButton(
                                icon = Icons.Default.Menu,
                                contentDescription = "Categorias",
                                onClick = { showMobileCategoriesDrawer = true }
                            )
                        }
                        WebplayFocusOutlinedButton(
                            text = "Guia TV",
                            icon = Icons.Default.CalendarMonth,
                            iconTint = AccentRed,
                            borderColorIdle = AccentRed.copy(alpha = 0.7f),
                            containerColorIdle = BgGraphite,
                            onClick = onOpenGuide,
                            modifier = Modifier.focusRequester(guideButtonFocusRequester)
                        )
                        WebplayFocusIconButton(
                            icon = Icons.Default.Search,
                            contentDescription = "Buscar canal",
                            onClick = onOpenSearch
                        )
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

                Spacer(Modifier.height(10.dp))

                if (channels.isEmpty() && !isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val emptyText = when {
                            isFavoritesFilterActive && favoriteLiveChannels.isEmpty() ->
                                "Nenhum canal favorito ainda. Use o marcador ao lado de um canal para adicioná-lo aqui."
                            isFavoritesFilterActive && selectedServerId != null ->
                                "Nenhum dos seus canais favoritos está disponível neste servidor."
                            isFavoritesFilterActive ->
                                "Os canais favoritos não estão disponíveis nos servidores ativos."
                            else -> "Nenhum canal ao vivo encontrado."
                        }
                        Text(
                            text = emptyText,
                            color = TextSecondary,
                            fontSize = 13.sp
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        itemsIndexed(channels, key = { _, ch -> ch.compositeId }) { idx, ch ->
                            val isFav = viewModel.contentGroupKey(ch) in favoriteKeys
                            LiveChannelRowCard(
                                channel = ch,
                                epgInfo = epgNowNextMap[ch.compositeId],
                                nowMs = epgClockMs,
                                isFavorite = isFav,
                                externalFocusRequester = if (idx == 0) firstChannelFocusRequester else null,
                                onToggleFavorite = { onToggleFavorite(ch) },
                                onClick = { onPlayChannel(ch) }
                            )
                        }
                        if (isLoading) {
                            item(key = "channels_loading_footer") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(
                                        color = AccentRed,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (!isTvOrLargeScreen && showMobileCategoriesDrawer) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.65f))
                    .clickable { showMobileCategoriesDrawer = false }
            ) {
                LeftCategorySidebar(
                    sectionTitle = "CATEGORIAS • CANAIS",
                    categories = channelCategories,
                    activeCategoryName = selectedCategory,
                    onSelectAll = {
                        onSetFavoritesFilter(false)
                        onSelectCategory(null)
                        showMobileCategoriesDrawer = false
                    },
                    onSelectCategory = { cat ->
                        onSetFavoritesFilter(false)
                        onSelectCategory(cat)
                        showMobileCategoriesDrawer = false
                    },
                    pinnedFavoritesCount = favoriteLiveChannels.size,
                    isFavoritesSelected = isFavoritesFilterActive,
                    onSelectFavorites = {
                        onSetFavoritesFilter(true)
                        onSelectCategory(null)
                        showMobileCategoriesDrawer = false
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

@Composable
private fun LiveChannelRowCard(
    channel: MediaItemEntity,
    epgInfo: ChannelEpgNowNext?,
    nowMs: Long,
    isFavorite: Boolean,
    externalFocusRequester: FocusRequester? = null,
    onToggleFavorite: () -> Unit,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val internalFocusRequester = remember { FocusRequester() }
    val channelFocusRequester = externalFocusRequester ?: internalFocusRequester
    val favFocusRequester = remember { FocusRequester() }
    val channelInteraction = remember { MutableInteractionSource() }
    val isChannelFocused by channelInteraction.collectIsFocusedAsState()
    val favInteraction = remember { MutableInteractionSource() }
    val isFavFocused by favInteraction.collectIsFocusedAsState()
    val displayName = channel.logicalChannelName.ifBlank { channel.title }
    val rowBg by animateColorAsState(
        targetValue = when {
            isChannelFocused -> AccentRed.copy(alpha = 0.26f)
            isFavFocused -> BgGraphiteLight
            else -> BgGraphite
        },
        animationSpec = tween(140),
        label = "chRowBg"
    )
    val rowBorderColor by animateColorAsState(
        targetValue = if (isChannelFocused || isFavFocused) Color.White else BorderSubtle,
        animationSpec = tween(140),
        label = "chRowBorder"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(rowBg)
            .border(
                width = if (isChannelFocused || isFavFocused) 2.5.dp else 1.dp,
                color = rowBorderColor,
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
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (channel.qualityLabel.isNotBlank()) {
                        Surface(
                            color = AccentRed.copy(alpha = 0.28f),
                            shape = RoundedCornerShape(4.dp),
                            border = BorderStroke(1.dp, AccentRed.copy(alpha = 0.75f))
                        ) {
                            Text(
                                text = channel.qualityLabel,
                                color = Color.White,
                                fontSize = 11.sp,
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
                            color = Color.White.copy(alpha = 0.94f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Text(
                            text = "${EpgRepository.formatTimeLocal(currentProg.startTimeMs)}–${EpgRepository.formatTimeLocal(currentProg.endTimeMs)}",
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 11.sp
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
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Programação indisponível",
                        color = Color.White.copy(alpha = 0.68f),
                        fontSize = 12.sp,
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
internal fun MyListScreen(
    viewModel: WebplayMainViewModel,
    onOpenItem: (MediaItemEntity) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val favState by viewModel.favoritesUiState.collectAsState()
    val epgNowNextMap by viewModel.epgNowNextMap.collectAsState()
    var epgClockMs by remember { mutableStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            epgClockMs = System.currentTimeMillis()
        }
    }

    val favoriteMoviesAndSeries = remember(favState.items) {
        favState.items.filter { it.type != MediaType.LIVE_CHANNEL }
    }
    val favoriteChannelEntities = remember(favState.items) {
        favState.items.filter { it.type == MediaType.LIVE_CHANNEL }
    }

    var resolvedChannelsMap by remember { mutableStateOf<Map<String, MediaItemEntity>>(emptyMap()) }
    var resolvedChannelKeysLoaded by remember { mutableStateOf<Set<String>>(emptySet()) }

    LaunchedEffect(favoriteChannelEntities) {
        if (favoriteChannelEntities.isEmpty()) {
            resolvedChannelsMap = emptyMap()
            resolvedChannelKeysLoaded = emptySet()
            return@LaunchedEffect
        }
        val nextMap = LinkedHashMap<String, MediaItemEntity>(favoriteChannelEntities.size)
        val loadedKeys = HashSet<String>(favoriteChannelEntities.size)
        val toPrefetchEpg = ArrayList<MediaItemEntity>(favoriteChannelEntities.size)
        for (fav in favoriteChannelEntities) {
            val resolved = viewModel.resolveFavoriteToMediaItem(fav)
            loadedKeys.add(fav.contentGroupKey)
            if (resolved != null) {
                nextMap[fav.contentGroupKey] = resolved
                toPrefetchEpg.add(resolved)
            }
        }
        resolvedChannelsMap = nextMap
        resolvedChannelKeysLoaded = loadedKeys
        if (toPrefetchEpg.isNotEmpty()) {
            viewModel.loadEpgForChannels(toPrefetchEpg)
        }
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
            WebplayFocusIconButton(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Voltar",
                onClick = onBack
            )
            Spacer(Modifier.width(4.dp))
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
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Nenhum item salvo na sua lista.",
                    color = TextSecondary,
                    fontSize = 14.sp
                )
            }
        } else {
            when (favState.selectedType) {
                MediaType.LIVE_CHANNEL -> {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(favoriteChannelEntities, key = { it.contentGroupKey }) { fav ->
                            val resolved = resolvedChannelsMap[fav.contentGroupKey]
                            if (resolved != null) {
                                LiveChannelRowCard(
                                    channel = resolved,
                                    epgInfo = epgNowNextMap[resolved.compositeId],
                                    nowMs = epgClockMs,
                                    isFavorite = true,
                                    onToggleFavorite = { viewModel.removeFavorite(fav.contentGroupKey) },
                                    onClick = { onOpenItem(resolved) }
                                )
                            } else {
                                FavoriteChannelPlaceholderRow(
                                    fav = fav,
                                    isStillLoading = fav.contentGroupKey !in resolvedChannelKeysLoaded,
                                    onRemove = { viewModel.removeFavorite(fav.contentGroupKey) },
                                    onClick = {
                                        scope.launch {
                                            val item = viewModel.resolveFavoriteToMediaItem(fav)
                                            if (item != null) onOpenItem(item)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                MediaType.MOVIE, MediaType.SERIES -> {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 122.dp),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(favoriteMoviesAndSeries, key = { it.contentGroupKey }) { fav ->
                            MyListPosterCard(
                                fav = fav,
                                onOpen = {
                                    scope.launch {
                                        val resolved = viewModel.resolveFavoriteToMediaItem(fav)
                                        if (resolved != null) onOpenItem(resolved)
                                    }
                                },
                                onRemove = { viewModel.removeFavorite(fav.contentGroupKey) }
                            )
                        }
                    }
                }

                null -> {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if (favoriteMoviesAndSeries.isNotEmpty()) {
                            item(key = "mylist_section_vod_header") {
                                Text(
                                    text = "Filmes e Séries (${favoriteMoviesAndSeries.size})",
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier.padding(top = 2.dp, bottom = 4.dp)
                                )
                            }
                            item(key = "mylist_section_vod_row") {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    contentPadding = PaddingValues(bottom = 10.dp)
                                ) {
                                    items(favoriteMoviesAndSeries, key = { it.contentGroupKey }) { fav ->
                                        MyListPosterCard(
                                            fav = fav,
                                            onOpen = {
                                                scope.launch {
                                                    val resolved = viewModel.resolveFavoriteToMediaItem(fav)
                                                    if (resolved != null) onOpenItem(resolved)
                                                }
                                            },
                                            onRemove = { viewModel.removeFavorite(fav.contentGroupKey) },
                                            modifier = Modifier.width(126.dp)
                                        )
                                    }
                                }
                            }
                        }

                        if (favoriteChannelEntities.isNotEmpty()) {
                            item(key = "mylist_section_live_header") {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.LiveTv,
                                        contentDescription = null,
                                        tint = AccentRed,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Canais ao Vivo (${favoriteChannelEntities.size})",
                                        color = Color.White,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                            items(favoriteChannelEntities, key = { it.contentGroupKey }) { fav ->
                                val resolved = resolvedChannelsMap[fav.contentGroupKey]
                                if (resolved != null) {
                                    LiveChannelRowCard(
                                        channel = resolved,
                                        epgInfo = epgNowNextMap[resolved.compositeId],
                                        nowMs = epgClockMs,
                                        isFavorite = true,
                                        onToggleFavorite = { viewModel.removeFavorite(fav.contentGroupKey) },
                                        onClick = { onOpenItem(resolved) }
                                    )
                                } else {
                                    FavoriteChannelPlaceholderRow(
                                        fav = fav,
                                        isStillLoading = fav.contentGroupKey !in resolvedChannelKeysLoaded,
                                        onRemove = { viewModel.removeFavorite(fav.contentGroupKey) },
                                        onClick = {
                                            scope.launch {
                                                val item = viewModel.resolveFavoriteToMediaItem(fav)
                                                if (item != null) onOpenItem(item)
                                            }
                                        }
                                    )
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
private fun MyListPosterCard(
    fav: FavoriteEntity,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val favCardInteraction = remember { MutableInteractionSource() }
    val isFavCardFocused by favCardInteraction.collectIsFocusedAsState()
    val cardScale by animateFloatAsState(
        targetValue = if (isFavCardFocused) 1.06f else 1f,
        animationSpec = tween(140),
        label = "myListScale"
    )
    val cardBg by animateColorAsState(
        targetValue = if (isFavCardFocused) AccentRed.copy(alpha = 0.22f) else Color.Transparent,
        animationSpec = tween(140),
        label = "myListBg"
    )
    val cardBorder by animateColorAsState(
        targetValue = if (isFavCardFocused) Color.White else BorderSubtle,
        animationSpec = tween(140),
        label = "myListBorder"
    )

    Column(
        modifier = modifier
            .scale(cardScale)
            .clip(RoundedCornerShape(12.dp))
            .background(cardBg)
            .clickable(interactionSource = favCardInteraction, indication = null, onClick = onOpen)
            .padding(3.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(178.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(BgGraphite)
                .border(
                    width = if (isFavCardFocused) 3.dp else 1.dp,
                    color = cardBorder,
                    shape = RoundedCornerShape(10.dp)
                )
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
            WebplayFocusIconButton(
                icon = Icons.Default.Close,
                contentDescription = "Remover",
                tint = Color.White,
                idleBackground = Color.Black.copy(alpha = 0.65f),
                onClick = onRemove,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(30.dp)
            )
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = fav.title,
            color = if (isFavCardFocused) Color.White else TextSecondary,
            fontSize = 12.sp,
            fontWeight = if (isFavCardFocused) FontWeight.ExtraBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
    }
}

@Composable
private fun FavoriteChannelPlaceholderRow(
    fav: FavoriteEntity,
    isStillLoading: Boolean,
    onRemove: () -> Unit,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val rowInteraction = remember { MutableInteractionSource() }
    val isRowFocused by rowInteraction.collectIsFocusedAsState()
    val favInteraction = remember { MutableInteractionSource() }
    val isFavFocused by favInteraction.collectIsFocusedAsState()
    val channelFocusRequester = remember { FocusRequester() }
    val removeFocusRequester = remember { FocusRequester() }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                when {
                    isRowFocused -> AccentRed.copy(alpha = 0.26f)
                    isFavFocused -> BgGraphiteLight
                    else -> BgGraphite
                }
            )
            .border(
                width = if (isRowFocused || isFavFocused) 2.5.dp else 1.dp,
                color = if (isRowFocused || isFavFocused) Color.White else BorderSubtle,
                shape = RoundedCornerShape(10.dp)
            )
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .focusRequester(channelFocusRequester)
                .focusProperties { right = removeFocusRequester }
                .onPreviewKeyEvent { keyEvent ->
                    val isConfirm = keyEvent.key == Key.Enter ||
                        keyEvent.key == Key.DirectionCenter ||
                        keyEvent.key == Key.NumPadEnter
                    when {
                        keyEvent.type == KeyEventType.KeyDown && keyEvent.key == Key.DirectionRight -> {
                            runCatching { removeFocusRequester.requestFocus() }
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
                .clickable(interactionSource = rowInteraction, indication = null, onClick = onClick)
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
                if (!fav.posterUrl.isNullOrBlank()) {
                    val perf = remember(context) { DevicePerformanceProfile.get(context) }
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(fav.posterUrl)
                            .size(perf.logoSizePx, perf.logoSizePx)
                            .crossfade(perf.enableCrossfade)
                            .build(),
                        contentDescription = fav.title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(4.dp)
                    )
                } else {
                    Icon(Icons.Default.LiveTv, contentDescription = null, tint = AccentRed)
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = fav.title,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (isStillLoading) "Carregando programação..." else "Canal indisponível no servidor ativo",
                    color = TextSecondary.copy(alpha = 0.78f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Box(
            modifier = Modifier
                .size(44.dp)
                .scale(if (isFavFocused) 1.12f else 1f)
                .focusRequester(removeFocusRequester)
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
                            onRemove()
                            true
                        }
                        isConfirm -> true
                        else -> false
                    }
                }
                .clip(CircleShape)
                .background(if (isFavFocused) AccentRed else AccentRed.copy(alpha = 0.24f))
                .border(
                    width = if (isFavFocused) 2.5.dp else 1.dp,
                    color = if (isFavFocused) Color.White else AccentRed,
                    shape = CircleShape
                )
                .clickable(interactionSource = favInteraction, indication = null, onClick = onRemove),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Bookmark,
                contentDescription = "Remover dos favoritos",
                tint = Color.White,
                modifier = Modifier.size(21.dp)
            )
        }
    }
}
