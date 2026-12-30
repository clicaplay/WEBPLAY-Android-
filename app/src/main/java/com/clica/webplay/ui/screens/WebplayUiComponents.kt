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
import com.clica.webplay.data.remote.PortugueseTextSanitizer
import com.clica.webplay.data.remote.SeriesEpisodeItem
import com.clica.webplay.data.remote.SyncMediaPhase
import com.clica.webplay.data.repository.ChannelEpgNowNext
import com.clica.webplay.data.repository.EpgRepository
import com.clica.webplay.data.repository.GlobalSyncBannerState
import com.clica.webplay.data.repository.SyncProgressState
import com.clica.webplay.ui.viewmodel.CategorySortOrder
import com.clica.webplay.ui.theme.*
import com.clica.webplay.ui.viewmodel.WebplayMainViewModel
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch



internal val BgDeepBlack = WebplayBgDeep

internal val BgGraphite = WebplayBgSurface

internal val BgGraphiteLight = WebplayBgElevated

internal val AccentRed = WebplayAccentRed

internal val TextSecondary = WebplayTextSecondary

internal val BorderSubtle = WebplayBorderSubtle

internal val StatusOnline = WebplayStatusOnline

internal val StatusOffline = WebplayStatusOffline

internal val RatingGold = WebplayRatingGold

internal fun formatImdbRating(rating: Double): String? {
    if (!rating.isFinite() || rating <= 0.0) return null
    return String.format(Locale.US, "%.1f", rating.coerceAtMost(10.0))
}

@Composable
internal fun ImdbRatingBadge(
    ratingText: String,
    modifier: Modifier = Modifier,
    showImdbLabel: Boolean = false
) {
    Surface(
        color = Color.Black.copy(alpha = 0.82f),
        shape = RoundedCornerShape(5.dp),
        border = BorderStroke(1.dp, RatingGold.copy(alpha = 0.85f)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            if (showImdbLabel) {
                Text(
                    text = "IMDb",
                    color = RatingGold,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.3.sp
                )
            }
            Icon(
                imageVector = Icons.Default.Star,
                contentDescription = null,
                tint = RatingGold,
                modifier = Modifier.size(11.dp)
            )
            Text(
                text = ratingText,
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1
            )
        }
    }
}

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
internal fun PremiumFilterPill(
    text: String,
    selected: Boolean,
    statusOnline: Boolean? = null,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    val scale by animateFloatAsState(if (isFocused) 1.07f else 1f, tween(140), label = "pillScale")
    Surface(
        modifier = Modifier
            .scale(scale)
            .clip(RoundedCornerShape(20.dp))
            .border(
                width = if (isFocused) 2.5.dp else 1.dp,
                color = when {
                    isFocused -> Color.White
                    selected -> AccentRed.copy(alpha = 0.85f)
                    else -> BorderSubtle
                },
                shape = RoundedCornerShape(20.dp)
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        color = when {
            isFocused -> Color(0xFFB71C1C)
            selected -> Color(0xFFC62828)
            else -> BgGraphite
        },
        shape = RoundedCornerShape(20.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 15.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (statusOnline != null) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(
                            color = if (statusOnline) StatusOnline else StatusOffline,
                            shape = CircleShape
                        )
                )
            }
            Text(
                text = text,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = if (selected || isFocused) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun PosterMediaCard(
    item: MediaItemEntity,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isLargeScreen = configuration.screenWidthDp >= 600
    val cardWidth = if (isLargeScreen) 138.dp else 114.dp
    val cardHeight = if (isLargeScreen) 202.dp else 168.dp
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.06f else 1f, animationSpec = tween(140), label = "posterScale")
    val cardBg by animateColorAsState(
        targetValue = if (isFocused) AccentRed.copy(alpha = 0.22f) else Color.Transparent,
        animationSpec = tween(140),
        label = "posterBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isFocused) Color.White else BorderSubtle,
        animationSpec = tween(140),
        label = "posterBorder"
    )

    Column(
        modifier = modifier
            .width(cardWidth)
            .scale(scale)
            .clip(RoundedCornerShape(12.dp))
            .background(cardBg)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(3.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(cardHeight)
                .clip(RoundedCornerShape(10.dp))
                .background(BgGraphite)
                .border(
                    width = if (isFocused) 3.dp else 1.dp,
                    color = borderColor,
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

            val ratingLabel = remember(item.type, item.rating) {
                if (item.type == MediaType.LIVE_CHANNEL) null else formatImdbRating(item.rating)
            }
            if (ratingLabel != null) {
                ImdbRatingBadge(
                    ratingText = ratingLabel,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        val cleanTitle = remember(item.title) { PortugueseTextSanitizer.sanitize(item.title) }
        Text(
            text = cleanTitle,
            color = if (isFocused) Color.White else TextSecondary,
            fontSize = 12.sp,
            fontWeight = if (isFocused) FontWeight.ExtraBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
    }
}

@Composable
internal fun MediaFallbackIcon(type: MediaType) {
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

@Composable
internal fun GlobalSyncBannerHost(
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

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}


@Composable
internal fun LeftCategorySidebar(
    sectionTitle: String,
    categories: List<CategoryCountItem>,
    activeCategoryName: String?,
    onSelectAll: () -> Unit,
    onSelectCategory: (String) -> Unit,
    modifier: Modifier = Modifier,
    destaquesFocusRequester: FocusRequester? = null,
    focusRequestNonce: Int = 0,
    pinnedFavoritesCount: Int? = null,
    isFavoritesSelected: Boolean = false,
    onSelectFavorites: (() -> Unit)? = null
) {
    val listState = rememberLazyListState()
    val activeCategoryFocusRequester = remember { FocusRequester() }
    var hasRestoredActiveCategoryFocus by remember { mutableStateOf(false) }

    LaunchedEffect(focusRequestNonce) {
        if (focusRequestNonce > 0 && destaquesFocusRequester != null) {
            if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
                runCatching { listState.scrollToItem(0) }
            }
            withFrameNanos { }
            runCatching { destaquesFocusRequester.requestFocus() }
        }
    }

    // Ao remontar a tela (ex.: voltar do player), rola até a categoria ativa e restaura o foco/marcação nela
    LaunchedEffect(activeCategoryName, isFavoritesSelected, categories.size) {
        if (hasRestoredActiveCategoryFocus) return@LaunchedEffect
        val headerOffset = if (onSelectFavorites != null) 2 else 1
        when {
            isFavoritesSelected && onSelectFavorites != null -> {
                hasRestoredActiveCategoryFocus = true
                runCatching { listState.scrollToItem(0) }
                withFrameNanos { }
                runCatching { activeCategoryFocusRequester.requestFocus() }
            }
            !activeCategoryName.isNullOrBlank() && categories.isNotEmpty() -> {
                val catIdx = categories.indexOfFirst { it.category == activeCategoryName }
                if (catIdx >= 0) {
                    hasRestoredActiveCategoryFocus = true
                    val targetListIdx = headerOffset + catIdx
                    runCatching { listState.scrollToItem((targetListIdx - 2).coerceAtLeast(0)) }
                    withFrameNanos { }
                    runCatching { activeCategoryFocusRequester.requestFocus() }
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(BgGraphite)
            .border(width = 1.dp, color = BorderSubtle.copy(alpha = 0.6f))
            .padding(vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(AccentRed),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Category,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(15.dp)
                )
            }
            Text(
                text = sectionTitle,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.6.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        HorizontalDivider(
            color = BorderSubtle,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
        )

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (onSelectFavorites != null) {
                item(key = "cat_sidebar_favorites") {
                    CategorySidebarRow(
                        label = "Favoritos",
                        count = pinnedFavoritesCount,
                        selected = isFavoritesSelected,
                        onClick = onSelectFavorites,
                        modifier = if (isFavoritesSelected) {
                            Modifier.focusRequester(activeCategoryFocusRequester)
                        } else {
                            Modifier
                        },
                        leadingIcon = Icons.Default.Star,
                        leadingIconTint = RatingGold
                    )
                }
            }
            item(key = "cat_sidebar_all") {
                CategorySidebarRow(
                    label = "Destaques",
                    count = null,
                    selected = activeCategoryName == null && !isFavoritesSelected,
                    onClick = onSelectAll,
                    modifier = if (destaquesFocusRequester != null) {
                        Modifier.focusRequester(destaquesFocusRequester)
                    } else {
                        Modifier
                    }
                )
            }
            items(categories, key = { "cat_side_${it.category}" }) { cat ->
                val isSelectedCat = activeCategoryName == cat.category
                CategorySidebarRow(
                    label = formatCategoryDisplayLabel(cat.category),
                    count = cat.itemCount,
                    selected = isSelectedCat,
                    onClick = { onSelectCategory(cat.category) },
                    modifier = if (isSelectedCat) {
                        Modifier.focusRequester(activeCategoryFocusRequester)
                    } else {
                        Modifier
                    }
                )
            }
        }
    }
}

private val redundantCategoryPrefixRegex = Regex(
    """^(?:canais|filmes|s[eé]ries|tv|ao\s*vivo)\s*[|\-–:]\s*""",
    RegexOption.IGNORE_CASE
)

private fun formatCategoryDisplayLabel(rawCategory: String): String {
    val stripped = rawCategory.trim().replace(redundantCategoryPrefixRegex, "").trim()
    return if (stripped.length >= 2) stripped else rawCategory.trim()
}

@Composable
private fun CategorySidebarRow(
    label: String,
    count: Int?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    leadingIconTint: Color = AccentRed
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(
                when {
                    isFocused -> Color(0xFFB71C1C)
                    selected -> AccentRed.copy(alpha = 0.28f)
                    else -> Color.Transparent
                }
            )
            .border(
                width = if (isFocused) 2.5.dp else if (selected) 1.5.dp else 0.dp,
                color = when {
                    isFocused -> Color.White
                    selected -> AccentRed
                    else -> Color.Transparent
                },
                shape = RoundedCornerShape(8.dp)
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = if (isFocused) Color.White else leadingIconTint,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = label,
            color = if (isFocused || selected) Color.White else Color.White.copy(alpha = 0.84f),
            fontSize = 14.sp,
            fontWeight = if (isFocused || selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (count != null) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = count.toString(),
                color = if (isFocused) Color.White else TextSecondary.copy(alpha = 0.88f),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}


@Composable
internal fun WebplayFocusButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconTint: Color = Color.White,
    containerColor: Color = AccentRed,
    textColor: Color = Color.White,
    enabled: Boolean = true
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused && enabled) 1.05f else 1f, tween(140), label = "wpBtnScale")
    val bgColor by animateColorAsState(
        targetValue = when {
            !enabled -> BgGraphiteLight.copy(alpha = 0.5f)
            isFocused -> AccentRed
            else -> containerColor
        },
        animationSpec = tween(140),
        label = "wpBtnBg"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            !enabled -> BorderSubtle.copy(alpha = 0.4f)
            isFocused -> Color.White
            else -> containerColor
        },
        animationSpec = tween(140),
        label = "wpBtnBorder"
    )

    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        color = bgColor,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(if (isFocused) 2.5.dp else 1.dp, borderColor),
        modifier = modifier.scale(scale)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isFocused) Color.White else iconTint,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(5.dp))
            }
            Text(
                text = text,
                color = if (isFocused) Color.White else if (enabled) textColor else TextSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun WebplayFocusOutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconTint: Color = Color.White,
    textColor: Color = Color.White,
    borderColorIdle: Color = BorderSubtle,
    containerColorIdle: Color = BgGraphiteLight,
    enabled: Boolean = true
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused && enabled) 1.05f else 1f, tween(140), label = "wpOutBtnScale")
    val bgColor by animateColorAsState(
        targetValue = when {
            !enabled -> BgGraphite.copy(alpha = 0.5f)
            isFocused -> AccentRed
            else -> containerColorIdle
        },
        animationSpec = tween(140),
        label = "wpOutBtnBg"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            !enabled -> BorderSubtle.copy(alpha = 0.4f)
            isFocused -> Color.White
            else -> borderColorIdle
        },
        animationSpec = tween(140),
        label = "wpOutBtnBorder"
    )

    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        color = bgColor,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(if (isFocused) 2.5.dp else 1.dp, borderColor),
        modifier = modifier.scale(scale)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isFocused) Color.White else iconTint,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(5.dp))
            }
            Text(
                text = text,
                color = if (isFocused) Color.White else if (enabled) textColor else TextSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun WebplayFocusIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Color.White,
    idleBackground: Color = Color.Transparent
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.12f else 1f, tween(140), label = "wpIconBtnScale")
    val bgColor by animateColorAsState(
        targetValue = if (isFocused) AccentRed else idleBackground,
        animationSpec = tween(140),
        label = "wpIconBtnBg"
    )

    IconButton(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = modifier
            .size(40.dp)
            .scale(scale)
            .background(bgColor, CircleShape)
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
