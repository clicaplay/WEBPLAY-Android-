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
import com.clica.webplay.data.util.ContentClassifier
import com.clica.webplay.data.util.DevicePerformanceProfile
import com.clica.webplay.data.util.PlaybackErrorCategory
import com.clica.webplay.data.util.WebplayPerfMonitor
import coil.memory.MemoryCache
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
internal fun StreamingHomeScreen(
    section: NavSection,
    focusRequestNonce: Int = 0,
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
    onOpenGuide: () -> Unit = {},
    onOpenCategoriesDrawer: (() -> Unit)? = null,
    onQuickPlay: (MediaItemEntity) -> Unit
) {
    val configuration = LocalConfiguration.current
    val isTvOrLargeScreen = configuration.screenWidthDp >= 600
    val heroPlayFocusRequester = remember { FocusRequester() }
    val emptyServersFocusRequester = remember { FocusRequester() }
    var lastHandledFocusNonce by remember { mutableStateOf(0) }
    val effectiveHideAdult = hideAdult || section == NavSection.HOME
    fun isAdultMedia(item: MediaItemEntity): Boolean =
        item.isAdult || ContentClassifier.isAdultContent(item.title, item.category)

    val expectedTypeForSection = when (section) {
        NavSection.MOVIES -> MediaType.MOVIE
        NavSection.SERIES -> MediaType.SERIES
        else -> null
    }
    val isSyncedForSection = when (section) {
        NavSection.HOME -> selectedMediaType == null
        NavSection.MOVIES -> selectedMediaType == MediaType.MOVIE
        NavSection.SERIES -> selectedMediaType == MediaType.SERIES
        else -> true
    }
    val alignedRecent = remember(recentItems, section, isSyncedForSection, expectedTypeForSection) {
        if (!isSyncedForSection) emptyList()
        else if (expectedTypeForSection != null) recentItems.filter { it.type == expectedTypeForSection }
        else recentItems
    }
    val alignedMovies = remember(popularMovies, isSyncedForSection) {
        if (!isSyncedForSection) emptyList()
        else popularMovies.filter { it.type == MediaType.MOVIE }
    }
    val alignedSeries = remember(featuredSeries, isSyncedForSection) {
        if (!isSyncedForSection) emptyList()
        else featuredSeries.filter { it.type == MediaType.SERIES }
    }
    val alignedCategories = if (isSyncedForSection) categories else emptyList()

    val safeRecentItems = remember(alignedRecent, effectiveHideAdult) {
        if (effectiveHideAdult) alignedRecent.filterNot(::isAdultMedia) else alignedRecent
    }
    val safePopularMovies = remember(alignedMovies, effectiveHideAdult) {
        if (effectiveHideAdult) alignedMovies.filterNot(::isAdultMedia) else alignedMovies
    }
    val safeFeaturedSeries = remember(alignedSeries, effectiveHideAdult) {
        if (effectiveHideAdult) alignedSeries.filterNot(::isAdultMedia) else alignedSeries
    }
    val safeContinueWatching = remember(continueWatchingItems, effectiveHideAdult) {
        if (effectiveHideAdult) continueWatchingItems.filterNot { isAdultMedia(it.mediaItem) } else continueWatchingItems
    }
    val safeCategories = remember(alignedCategories, effectiveHideAdult) {
        if (effectiveHideAdult) alignedCategories.filterNot { ContentClassifier.isAdultContent(it.category, it.category) } else alignedCategories
    }

    val sessionHeroCache = remember { mutableStateMapOf<NavSection, MediaItemEntity>() }
    val baseHeroSeed = remember { (System.currentTimeMillis() / 1000L).toInt() }
    val candidateFeatured = remember(section, safeRecentItems, safePopularMovies, safeFeaturedSeries, baseHeroSeed) {
        val candidates = when (section) {
            NavSection.MOVIES -> {
                safePopularMovies.filter { !it.posterUrl.isNullOrBlank() && it.type == MediaType.MOVIE }
                    .ifEmpty { safeRecentItems.filter { !it.posterUrl.isNullOrBlank() && it.type == MediaType.MOVIE } }
            }
            NavSection.SERIES -> {
                safeFeaturedSeries.filter { !it.posterUrl.isNullOrBlank() && it.type == MediaType.SERIES }
                    .ifEmpty { safeRecentItems.filter { !it.posterUrl.isNullOrBlank() && it.type == MediaType.SERIES } }
            }
            else -> {
                safePopularMovies.filter { !it.posterUrl.isNullOrBlank() && it.type != MediaType.LIVE_CHANNEL }
                    .ifEmpty { safeFeaturedSeries.filter { !it.posterUrl.isNullOrBlank() && it.type != MediaType.LIVE_CHANNEL } }
                    .ifEmpty { safeRecentItems.filter { !it.posterUrl.isNullOrBlank() && it.type != MediaType.LIVE_CHANNEL } }
            }
        }
        if (candidates.isNotEmpty()) {
            val pool = candidates.take(20)
            pool[kotlin.math.abs(baseHeroSeed + section.ordinal) % pool.size]
        } else {
            when (section) {
                NavSection.MOVIES -> safePopularMovies.firstOrNull()
                NavSection.SERIES -> safeFeaturedSeries.firstOrNull()
                else -> safePopularMovies.firstOrNull() ?: safeFeaturedSeries.firstOrNull() ?: safeRecentItems.firstOrNull()
            }
        }
    }
    LaunchedEffect(section, candidateFeatured?.compositeId) {
        val chosen = candidateFeatured
        if (chosen != null) {
            val existing = sessionHeroCache[section]
            if (existing == null || safeRecentItems.none { it.compositeId == existing.compositeId } &&
                safePopularMovies.none { it.compositeId == existing.compositeId } &&
                safeFeaturedSeries.none { it.compositeId == existing.compositeId }
            ) {
                sessionHeroCache[section] = chosen
            }
        }
    }
    val featuredItem = sessionHeroCache[section] ?: candidateFeatured

    LaunchedEffect(focusRequestNonce, featuredItem != null) {
        if (isTvOrLargeScreen && focusRequestNonce > 0 && focusRequestNonce != lastHandledFocusNonce) {
            delay(90L)
            val target = if (featuredItem != null) heroPlayFocusRequester else emptyServersFocusRequester
            runCatching { target.requestFocus() }
            lastHandledFocusNonce = focusRequestNonce
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(BgDeepBlack),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        item(key = "hero_banner") {
            val cfg = LocalConfiguration.current
            val heroHeight = when {
                cfg.screenWidthDp >= 900 -> 300.dp
                cfg.screenWidthDp >= 600 -> 280.dp
                else -> 360.dp
            }
            Box(modifier = Modifier.fillMaxWidth().height(heroHeight)) {
                val hasAnyActiveServer = remember(servers) { servers.any { it.isActive } }
                val bannerContext = LocalContext.current
                LaunchedEffect(featuredItem?.posterUrl) {
                    val url = featuredItem?.posterUrl
                    if (!url.isNullOrBlank()) {
                        val perf = DevicePerformanceProfile.get(bannerContext)
                        val loader = coil.Coil.imageLoader(bannerContext)
                        loader.enqueue(
                            ImageRequest.Builder(bannerContext)
                                .data(url)
                                .size(perf.bannerWidthPx, perf.bannerHeightPx)
                                .build()
                        )
                    }
                }
                if (featuredItem != null) {
                    HeroBannerContent(
                        item = featuredItem,
                        isInMyList = isItemFavorited(featuredItem),
                        playFocusRequester = heroPlayFocusRequester,
                        onPlay = { onQuickPlay(featuredItem) },
                        onToggleMyList = { onToggleFavorite(featuredItem) },
                        onInfo = { onOpenInfo(featuredItem) }
                    )
                } else if (hasAnyActiveServer) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(BgGraphite, BgDeepBlack)
                                )
                            )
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
                            WebplayFocusButton(
                                text = "Gerenciar Servidores",
                                icon = Icons.Default.Dns,
                                onClick = onOpenServers,
                                modifier = Modifier.focusRequester(emptyServersFocusRequester)
                            )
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
                        if (onOpenCategoriesDrawer != null) {
                            TopBarFocusIconButton(
                                icon = Icons.Default.Menu,
                                contentDescription = "Categorias",
                                tint = Color.White,
                                onClick = onOpenCategoriesDrawer
                            )
                        }
                        TopBarFocusIconButton(
                            icon = Icons.Default.CalendarMonth,
                            contentDescription = "Guia TV",
                            tint = Color.White,
                            onClick = onOpenGuide
                        )
                        TopBarFocusIconButton(
                            icon = Icons.Default.Search,
                            contentDescription = "Buscar",
                            tint = Color.White,
                            onClick = onOpenSearch
                        )
                        TopBarFocusIconButton(
                            icon = Icons.Default.Dns,
                            contentDescription = "Servidores",
                            tint = AccentRed,
                            onClick = onOpenServers
                        )
                    }
                }
            }
        }

        if (section == NavSection.HOME && safeContinueWatching.isNotEmpty()) {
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
                            items = safeContinueWatching,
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

        val activeServers = servers.filter { it.isActive }
        if (activeServers.size >= 2) {
            item(key = "server_filter_bar") {
                LazyRow(
                    modifier = Modifier.padding(top = 10.dp),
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
                    items(activeServers) { server ->
                        PremiumFilterPill(
                            text = server.customName,
                            selected = selectedServerId == server.id,
                            statusOnline = server.connectionStatus == ConnectionStatus.ONLINE,
                            onClick = { onSelectServer(server.id) }
                        )
                    }
                }
            }
        }

        if (section == NavSection.HOME && safePopularMovies.size >= 3) {
            item(key = "top_10_section") {
                TopTenCarousel(
                    title = "TOP 10 EM ALTA HOJE",
                    items = safePopularMovies,
                    onOpenItem = onOpenItemDetails
                )
            }
        }

        if (safeRecentItems.isNotEmpty()) {
            item(key = "recent_section") {
                SectionCarousel(
                    title = if (selectedMediaType != null) "Recentes em ${selectedMediaType.label}" else "Adicionados Recentemente",
                    items = safeRecentItems,
                    onOpenItem = onOpenItemDetails
                )
            }
        }

        if (section != NavSection.MOVIES && safeFeaturedSeries.isNotEmpty()) {
            item(key = "series_section") {
                SectionCarousel(
                    title = "Séries em Destaque",
                    items = safeFeaturedSeries,
                    onOpenItem = onOpenItemDetails
                )
            }
        }

        if (section != NavSection.HOME) {
            items(safeCategories, key = { "cat_row_${it.category}" }) { catItem ->
                val previewKey = "${catItem.category}_${selectedServerId}_${selectedMediaType?.name}_$effectiveHideAdult"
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
}

@Composable
private fun HeroBannerContent(
    item: MediaItemEntity,
    isInMyList: Boolean,
    playFocusRequester: FocusRequester? = null,
    onPlay: () -> Unit,
    onToggleMyList: () -> Unit,
    onInfo: () -> Unit
) {
    val context = LocalContext.current

    Box(modifier = Modifier.fillMaxSize()) {
        if (!item.posterUrl.isNullOrBlank()) {
            val perf = remember(context) { DevicePerformanceProfile.get(context) }
            val cacheKey = remember(item.posterUrl) { MemoryCache.Key(item.posterUrl!!) }
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(item.posterUrl)
                    .size(perf.bannerWidthPx, perf.bannerHeightPx)
                    .placeholderMemoryCacheKey(cacheKey)
                    .memoryCacheKey(cacheKey)
                    .diskCacheKey(cacheKey.key)
                    .crossfade(false)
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
                val heroRating = remember(item.type, item.rating) {
                    if (item.type == MediaType.LIVE_CHANNEL) null else formatImdbRating(item.rating)
                }
                if (heroRating != null) {
                    ImdbRatingBadge(
                        ratingText = heroRating,
                        showImdbLabel = true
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

            val playInteraction = remember { MutableInteractionSource() }
            val isPlayFocused by playInteraction.collectIsFocusedAsState()
            val playScale by animateFloatAsState(if (isPlayFocused) 1.08f else 1f, tween(140), label = "heroPlayScale")

            val listInteraction = remember { MutableInteractionSource() }
            val isListFocused by listInteraction.collectIsFocusedAsState()
            val listScale by animateFloatAsState(if (isListFocused) 1.08f else 1f, tween(140), label = "heroListScale")

            val infoInteraction = remember { MutableInteractionSource() }
            val isInfoFocused by infoInteraction.collectIsFocusedAsState()
            val infoScale by animateFloatAsState(if (isInfoFocused) 1.14f else 1f, tween(140), label = "heroInfoScale")

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onPlay,
                    interactionSource = playInteraction,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isPlayFocused) AccentRed else Color.White
                    ),
                    border = if (isPlayFocused) BorderStroke(3.dp, Color.White) else null,
                    shape = RoundedCornerShape(6.dp),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                    modifier = Modifier
                        .then(if (playFocusRequester != null) Modifier.focusRequester(playFocusRequester) else Modifier)
                        .scale(playScale)
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = if (isPlayFocused) Color.White else Color.Black,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Assistir",
                        color = if (isPlayFocused) Color.White else Color.Black,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp
                    )
                }

                OutlinedButton(
                    onClick = onToggleMyList,
                    interactionSource = listInteraction,
                    border = BorderStroke(
                        width = if (isListFocused) 3.dp else 1.dp,
                        color = if (isListFocused) Color.White else Color.White.copy(alpha = 0.45f)
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = if (isListFocused) AccentRed else BgGraphite.copy(alpha = 0.75f)
                    ),
                    shape = RoundedCornerShape(6.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier.scale(listScale)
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
                        fontWeight = if (isListFocused) FontWeight.ExtraBold else FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                }

                IconButton(
                    onClick = onInfo,
                    interactionSource = infoInteraction,
                    modifier = Modifier
                        .size(42.dp)
                        .scale(infoScale)
                        .background(
                            if (isInfoFocused) AccentRed else BgGraphite.copy(alpha = 0.75f),
                            CircleShape
                        )
                        .border(
                            width = if (isInfoFocused) 3.dp else 1.dp,
                            color = if (isInfoFocused) Color.White else BorderSubtle,
                            shape = CircleShape
                        )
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
    val scale by animateFloatAsState(if (isFocused) 1.06f else 1f, animationSpec = tween(140), label = "top10Scale")
    val cardHalo by animateColorAsState(
        targetValue = if (isFocused) AccentRed.copy(alpha = 0.18f) else Color.Transparent,
        animationSpec = tween(140),
        label = "top10Halo"
    )

    Box(
        modifier = Modifier
            .width(156.dp)
            .height(186.dp)
            .scale(scale)
            .clip(RoundedCornerShape(12.dp))
            .background(cardHalo)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(end = 3.dp)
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
                    width = if (isFocused) 3.dp else 1.dp,
                    color = if (isFocused) Color.White else BorderSubtle,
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

            val topRating = remember(item.type, item.rating) {
                if (item.type == MediaType.LIVE_CHANNEL) null else formatImdbRating(item.rating)
            }
            if (topRating != null) {
                ImdbRatingBadge(
                    ratingText = topRating,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                )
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
            items(items.take(20), key = { "${title}_${it.compositeId}" }) { item ->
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
            WebplayFocusOutlinedButton(
                text = "Ver tudo ($totalCount)",
                textColor = AccentRed,
                borderColorIdle = AccentRed.copy(alpha = 0.45f),
                containerColorIdle = BgGraphite,
                onClick = onSeeAll
            )
        }
        Spacer(Modifier.height(6.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(items.take(20), key = { "prev_${categoryName}_${it.compositeId}" }) { item ->
                PosterMediaCard(item = item, onClick = { onOpenItem(item) })
            }
        }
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

    val cwBg by animateColorAsState(
        targetValue = if (isFocused) AccentRed.copy(alpha = 0.22f) else BgGraphite,
        animationSpec = tween(140),
        label = "cwBg"
    )
    Column(
        modifier = Modifier
            .width(220.dp)
            .scale(scale)
            .clip(RoundedCornerShape(10.dp))
            .background(cwBg)
            .border(
                width = if (isFocused) 3.dp else 1.dp,
                color = if (isFocused) Color.White else BorderSubtle,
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
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            WebplayFocusOutlinedButton(
                text = "Reiniciar",
                textColor = TextSecondary,
                containerColorIdle = BgGraphiteLight,
                onClick = onRestart
            )
            WebplayFocusIconButton(
                icon = Icons.Default.Close,
                contentDescription = "Remover",
                tint = TextSecondary,
                onClick = onRemove,
                modifier = Modifier.size(32.dp)
            )
        }
    }
}

@Composable
internal fun CategoryFullGridScreen(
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
            WebplayFocusIconButton(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Voltar",
                onClick = onBack
            )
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
private fun TopBarFocusIconButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.14f else 1f, tween(140), label = "topBarIconScale")

    IconButton(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = Modifier
            .size(40.dp)
            .scale(scale)
            .background(
                if (isFocused) AccentRed else Color.Black.copy(alpha = 0.35f),
                CircleShape
            )
            .border(
                width = if (isFocused) 2.5.dp else 0.dp,
                color = if (isFocused) Color.White else Color.Transparent,
                shape = CircleShape
            )
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (isFocused) Color.White else tint
        )
    }
}
