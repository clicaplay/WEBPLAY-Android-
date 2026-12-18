package com.clica.webplay.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.clica.webplay.data.local.CategoryCountItem
import com.clica.webplay.data.local.ConnectionStatus
import com.clica.webplay.data.local.ContinueWatchingUiModel
import com.clica.webplay.data.local.MediaItemEntity
import com.clica.webplay.data.local.MediaType
import com.clica.webplay.data.local.ServerEntity
import com.clica.webplay.data.util.ContentClassifier
import com.clica.webplay.data.util.DevicePerformanceProfile
import com.clica.webplay.domain.usecase.ContinueWatchingCardModel
import com.clica.webplay.domain.usecase.ContinueWatchingGrouper
import com.clica.webplay.domain.usecase.WatchProgressRecord
import com.clica.webplay.ui.components.ContinueWatchingSection
import com.clica.webplay.ui.components.HeroBannerItem
import com.clica.webplay.ui.components.HeroBannerSection
import com.clica.webplay.ui.components.HeroBannerSkeleton
import com.clica.webplay.ui.components.PosterGridSkeleton
import com.clica.webplay.ui.components.PosterRowSkeleton
import com.clica.webplay.ui.components.WebplayBottomBar
import com.clica.webplay.ui.components.WebplayDestination
import com.clica.webplay.ui.components.WebplayNavigationRail
import com.clica.webplay.ui.theme.webplayTvFocusable
import com.clica.webplay.ui.viewmodel.CategoryPageUiState
import com.clica.webplay.ui.viewmodel.CategorySortOrder
import kotlinx.coroutines.delay

@OptIn(ExperimentalComposeUiApi::class)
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
    onQuickPlay: (MediaItemEntity) -> Unit,
    // Novos parâmetros opcionais (Prioridade Alta: Itens 1 a 7)
    continueWatchingCards: List<ContinueWatchingCardModel> = emptyList(),
    heroClearLogos: Map<String, String?> = emptyMap(),
    onResolveHeroClearLogo: (MediaItemEntity) -> Unit = {},
    onContinueWatchingCardClick: ((ContinueWatchingCardModel) -> Unit)? = null,
    onRemoveContinueWatchingCard: ((ContinueWatchingCardModel) -> Unit)? = null,
    onNavigateSection: ((NavSection) -> Unit)? = null,
    showEmbeddedNavigationRail: Boolean = true
) {
    val configuration = LocalConfiguration.current
    val isTvOrLargeScreen = configuration.screenWidthDp >= 600
    val heroPlayFocusRequester = remember { FocusRequester() }
    val railFocusRequester = remember { FocusRequester() }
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

    // Constrói automaticamente os cards 16:9 agrupados caso o ViewModel ainda não passe continueWatchingCards
    val effectiveContinueWatchingCards = remember(continueWatchingCards, safeContinueWatching) {
        if (continueWatchingCards.isNotEmpty()) {
            continueWatchingCards
        } else {
            val grouper = ContinueWatchingGrouper()
            val records = safeContinueWatching.map { uiModel ->
                val hist = uiModel.history
                val media = uiModel.mediaItem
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
            grouper.buildCards(records, maxItems = 15)
        }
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

    // Solicita resolução dinâmica do ClearLogo via TMDB para o item em destaque
    LaunchedEffect(featuredItem?.compositeId) {
        featuredItem?.let { onResolveHeroClearLogo(it) }
    }

    LaunchedEffect(focusRequestNonce, featuredItem != null) {
        if (isTvOrLargeScreen && focusRequestNonce > 0 && focusRequestNonce != lastHandledFocusNonce) {
            delay(90L)
            val target = if (featuredItem != null) heroPlayFocusRequester else emptyServersFocusRequester
            runCatching { target.requestFocus() }
            lastHandledFocusNonce = focusRequestNonce
        }
    }

    val currentDestination = remember(section) {
        when (section) {
            NavSection.HOME -> WebplayDestination.HOME
            NavSection.MOVIES -> WebplayDestination.MOVIES
            NavSection.SERIES -> WebplayDestination.SERIES
            NavSection.CHANNELS, NavSection.GUIDE -> WebplayDestination.LIVE_TV
            NavSection.MY_LIST -> WebplayDestination.FAVORITES
            NavSection.SERVERS -> WebplayDestination.SETTINGS
        }
    }

    val handleDestinationSelect: (WebplayDestination) -> Unit = { dest ->
        when (dest) {
            WebplayDestination.SEARCH -> onOpenSearch()
            WebplayDestination.HOME -> onNavigateSection?.invoke(NavSection.HOME)
            WebplayDestination.LIVE_TV -> onNavigateSection?.invoke(NavSection.CHANNELS)
            WebplayDestination.MOVIES -> onNavigateSection?.invoke(NavSection.MOVIES)
            WebplayDestination.SERIES -> onNavigateSection?.invoke(NavSection.SERIES)
            WebplayDestination.FAVORITES -> onNavigateSection?.invoke(NavSection.MY_LIST)
            WebplayDestination.SETTINGS -> {
                if (onNavigateSection != null) onNavigateSection(NavSection.SERVERS) else onOpenServers()
            }
        }
    }

    val hasNavigationHandler = showEmbeddedNavigationRail && onNavigateSection != null

    val mainCatalogFeed: @Composable (Modifier) -> Unit = { feedModifier ->
        LazyColumn(
            modifier = feedModifier
                .fillMaxSize()
                .background(BgDeepBlack),
            contentPadding = PaddingValues(bottom = 32.dp)
        ) {
            item(key = "hero_banner") {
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

                Box(modifier = Modifier.fillMaxWidth()) {
                    if (featuredItem != null) {
                        val heroModel = remember(featuredItem, heroClearLogos[featuredItem.compositeId]) {
                            HeroBannerItem(
                                id = featuredItem.compositeId,
                                title = featuredItem.title,
                                backdropUrl = featuredItem.posterUrl,
                                clearLogoUrl = heroClearLogos[featuredItem.compositeId],
                                overview = featuredItem.category,
                                imdbRating = featuredItem.rating.takeIf {
                                    it > 0.0 && featuredItem.type != MediaType.LIVE_CHANNEL
                                },
                                qualityBadge = featuredItem.qualityLabel.ifBlank { "FHD" },
                                categoryTag = featuredItem.type.label
                            )
                        }

                        HeroBannerSection(
                            item = heroModel,
                            onPlayClick = { onQuickPlay(featuredItem) },
                            onDetailsClick = { onOpenInfo(featuredItem) },
                            primaryPlayFocusRequester = heroPlayFocusRequester,
                            railFocusRequester = if (hasNavigationHandler && isTvOrLargeScreen) railFocusRequester else null,
                            isTvLayout = isTvOrLargeScreen
                        )
                    } else if (hasAnyActiveServer) {
                        HeroBannerSkeleton(isTvLayout = isTvOrLargeScreen)
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (isTvOrLargeScreen) 380.dp else 320.dp)
                                .background(BgGraphite),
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

                    // Barra superior flutuante discreta para ações rápidas (Minha Lista, Categorias, Guia, Busca)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)
                                )
                            )
                            .padding(
                                horizontal = if (isTvOrLargeScreen) 28.dp else 16.dp,
                                vertical = 12.dp
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!hasNavigationHandler || !isTvOrLargeScreen) {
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
                            }
                            Text(
                                text = when (section) {
                                    NavSection.MOVIES -> "FILMES"
                                    NavSection.SERIES -> "SÉRIES"
                                    else -> "WEBPLAY"
                                },
                                color = Color.White,
                                fontWeight = FontWeight.Black,
                                fontSize = 15.sp,
                                letterSpacing = 1.sp
                            )
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (featuredItem != null) {
                                val inList = isItemFavorited(featuredItem)
                                TopBarFocusIconButton(
                                    icon = if (inList) Icons.Default.Check else Icons.Default.Add,
                                    contentDescription = if (inList) "Na Minha Lista" else "Adicionar à Minha Lista",
                                    tint = if (inList) AccentRed else Color.White,
                                    onClick = { onToggleFavorite(featuredItem) }
                                )
                            }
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
                            if (!hasNavigationHandler) {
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
            }

            // Nova seção de Cards 16:9 de Continuar Assistindo (com agrupamento por série)
            if (section == NavSection.HOME && effectiveContinueWatchingCards.isNotEmpty()) {
                item(key = "continue_watching_16x9") {
                    ContinueWatchingSection(
                        items = effectiveContinueWatchingCards,
                        onCardClick = { card ->
                            if (onContinueWatchingCardClick != null) {
                                onContinueWatchingCardClick(card)
                            } else {
                                val matched = safeContinueWatching.firstOrNull {
                                    card.groupKey == "series_${it.history.contentGroupKey}" ||
                                        card.groupKey == "movie_${it.history.contentGroupKey}" ||
                                        card.targetStreamId == it.history.episodeId ||
                                        card.targetStreamId == it.history.nextEpisodeId
                                }
                                if (matched != null) {
                                    onContinueWatchingItem(matched)
                                }
                            }
                        },
                        onRemoveCard = { card ->
                            if (onRemoveContinueWatchingCard != null) {
                                onRemoveContinueWatchingCard(card)
                            } else {
                                val matched = safeContinueWatching.firstOrNull {
                                    card.groupKey == "series_${it.history.contentGroupKey}" ||
                                        card.groupKey == "movie_${it.history.contentGroupKey}"
                                }
                                val keyToDelete = matched?.history?.contentGroupKey
                                    ?: card.groupKey.removePrefix("series_").removePrefix("movie_")
                                onRemoveContinueWatching(keyToDelete)
                            }
                        },
                        isTvLayout = isTvOrLargeScreen,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }

            val activeServers = servers.filter { it.isActive }
            if (activeServers.size >= 2) {
                item(key = "server_filter_bar") {
                    LazyRow(
                        modifier = Modifier.padding(top = 14.dp),
                        contentPadding = PaddingValues(horizontal = if (isTvOrLargeScreen) 28.dp else 16.dp),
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
                        horizontalPadding = if (isTvOrLargeScreen) 28.dp else 16.dp,
                        onOpenItem = onOpenItemDetails
                    )
                }
            }

            if (safeRecentItems.isEmpty() && safeFeaturedSeries.isEmpty() && servers.any { it.isActive }) {
                item(key = "skeleton_row_1") {
                    PosterRowSkeleton(isTvLayout = isTvOrLargeScreen)
                }
                item(key = "skeleton_row_2") {
                    PosterRowSkeleton(isTvLayout = isTvOrLargeScreen)
                }
            }

            if (safeRecentItems.isNotEmpty()) {
                item(key = "recent_section") {
                    SectionCarousel(
                        title = if (selectedMediaType != null) "Recentes em ${selectedMediaType.label}" else "Adicionados Recentemente",
                        items = safeRecentItems,
                        horizontalPadding = if (isTvOrLargeScreen) 28.dp else 16.dp,
                        onOpenItem = onOpenItemDetails
                    )
                }
            }

            if (section != NavSection.MOVIES && safeFeaturedSeries.isNotEmpty()) {
                item(key = "series_section") {
                    SectionCarousel(
                        title = "Séries em Destaque",
                        items = safeFeaturedSeries,
                        horizontalPadding = if (isTvOrLargeScreen) 28.dp else 16.dp,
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
                            horizontalPadding = if (isTvOrLargeScreen) 28.dp else 16.dp,
                            onOpenItem = onOpenItemDetails,
                            onSeeAll = { onOpenCategoryAll(catItem.category) }
                        )
                    }
                }
            }
        }
    }

    if (hasNavigationHandler && isTvOrLargeScreen) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(BgDeepBlack)
        ) {
            WebplayNavigationRail(
                currentDestination = currentDestination,
                onSelectDestination = handleDestinationSelect,
                contentFocusRequester = heroPlayFocusRequester,
                railFocusRequester = railFocusRequester
            )
            mainCatalogFeed(
                Modifier
                    .weight(1f)
                    .focusProperties { left = railFocusRequester }
            )
        }
    } else if (hasNavigationHandler) {
        Scaffold(
            containerColor = BgDeepBlack,
            bottomBar = {
                WebplayBottomBar(
                    currentDestination = currentDestination,
                    onSelectDestination = handleDestinationSelect
                )
            }
        ) { innerPadding ->
            mainCatalogFeed(Modifier.padding(innerPadding))
        }
    } else {
        mainCatalogFeed(Modifier)
    }
}

@Composable
private fun TopTenCarousel(
    title: String,
    items: List<MediaItemEntity>,
    horizontalPadding: Dp = 16.dp,
    onOpenItem: (MediaItemEntity) -> Unit
) {
    Column(modifier = Modifier.padding(top = 20.dp)) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.5.sp,
            modifier = Modifier.padding(horizontal = horizontalPadding)
        )
        Spacer(Modifier.height(10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = horizontalPadding),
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
            modifier = Modifier
                .align(Alignment.BottomStart)
                .offset(x = (-2).dp, y = 10.dp)
        )

        Box(
            modifier = Modifier
                .width(114.dp)
                .height(168.dp)
                .align(Alignment.CenterEnd)
                .clip(RoundedCornerShape(10.dp))
                .background(BgGraphite)
                .webplayTvFocusable(
                    onClick = onClick,
                    shape = RoundedCornerShape(10.dp),
                    focusedScale = 1.04f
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
    horizontalPadding: Dp = 16.dp,
    onOpenItem: (MediaItemEntity) -> Unit
) {
    Column(modifier = Modifier.padding(top = 20.dp)) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = horizontalPadding)
        )
        Spacer(Modifier.height(10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = horizontalPadding),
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
    horizontalPadding: Dp = 16.dp,
    onOpenItem: (MediaItemEntity) -> Unit,
    onSeeAll: () -> Unit
) {
    Column(modifier = Modifier.padding(top = 20.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding),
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
            contentPadding = PaddingValues(horizontal = horizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(items.take(20), key = { "prev_${categoryName}_${it.compositeId}" }) { item ->
                PosterMediaCard(item = item, onClick = { onOpenItem(item) })
            }
        }
    }
}

@Composable
internal fun CategoryFullGridScreen(
    pageState: CategoryPageUiState,
    servers: List<ServerEntity>,
    onSearchChange: (String) -> Unit,
    onSortChange: (CategorySortOrder) -> Unit,
    onServerChange: (Long?) -> Unit,
    onLoadMore: () -> Unit,
    onSelectItem: (MediaItemEntity) -> Unit,
    onBack: () -> Unit,
    pagedItems: LazyPagingItems<MediaItemEntity>? = null
) {
    val gridState = rememberLazyGridState()
    val usePaging3 = pagedItems != null
    val shouldLoadMore by remember(usePaging3) {
        derivedStateOf {
            if (usePaging3) return@derivedStateOf false
            val layoutInfo = gridState.layoutInfo
            val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val totalItems = layoutInfo.totalItemsCount
            totalItems > 0 && lastVisibleIndex >= totalItems - 8 && pageState.hasMore && !pageState.isLoading
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) onLoadMore()
    }

    val loadedCount = pagedItems?.itemCount ?: pageState.items.size
    val totalCountDisplay = maxOf(pageState.totalCount, loadedCount)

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
                    text = if (totalCountDisplay > 0) {
                        "$loadedCount de $totalCountDisplay itens"
                    } else {
                        "Carregando catálogo..."
                    },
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

        val isPagingInitialLoading = pagedItems?.loadState?.refresh is LoadState.Loading
        val isEmptyResult = if (pagedItems != null) {
            pagedItems.itemCount == 0 && !isPagingInitialLoading
        } else {
            pageState.items.isEmpty() && !pageState.isLoading
        }

        val isInitialGridLoading = (pagedItems != null && isPagingInitialLoading && pagedItems.itemCount == 0) ||
            (pagedItems == null && pageState.isLoading && pageState.items.isEmpty())

        if (isInitialGridLoading) {
            PosterGridSkeleton()
        } else if (isEmptyResult) {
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
                if (pagedItems != null) {
                    items(
                        count = pagedItems.itemCount,
                        key = pagedItems.itemKey { it.compositeId }
                    ) { index ->
                        val item = pagedItems[index]
                        if (item != null) {
                            PosterMediaCard(
                                item = item,
                                onClick = { onSelectItem(item) }
                            )
                        }
                    }

                    if (isPagingInitialLoading || pagedItems.loadState.append is LoadState.Loading) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(180.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(color = AccentRed, modifier = Modifier.size(28.dp))
                            }
                        }
                    }
                } else {
                    items(pageState.items, key = { it.compositeId }) { item ->
                        PosterMediaCard(
                            item = item,
                            onClick = { onSelectItem(item) }
                        )
                    }

                    if (pageState.isLoading) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(180.dp),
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
