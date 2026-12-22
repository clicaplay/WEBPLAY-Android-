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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.palette.graphics.Palette
import coil.Coil
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
import com.clica.webplay.data.remote.TmdbCastMember
import com.clica.webplay.data.remote.SyncMediaPhase
import com.clica.webplay.data.repository.ChannelEpgNowNext
import com.clica.webplay.data.repository.EpgRepository
import com.clica.webplay.data.repository.GlobalSyncBannerState
import com.clica.webplay.data.repository.SyncProgressState
import com.clica.webplay.ui.viewmodel.CategorySortOrder
import com.clica.webplay.ui.viewmodel.SimilarTitleUiItem
import com.clica.webplay.ui.viewmodel.TmdbDetailsUiState
import com.clica.webplay.ui.viewmodel.WebplayMainViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch



@Composable
internal fun MediaDetailsScreen(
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
    onBack: () -> Unit,
    heroClearLogoUrl: String? = null,
    tmdbDetailsState: TmdbDetailsUiState? = null,
    onLoadTmdbDetails: () -> Unit = {},
    onToggleWatched: (Long, Boolean) -> Unit = { _, _ -> },
    onOpenSimilarItem: (MediaItemEntity) -> Unit = {}
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isTvLayout = configuration.smallestScreenWidthDp >= 600
    var clearLogoFailed by remember(mediaItem.compositeId, heroClearLogoUrl, tmdbDetailsState?.clearLogoUrl) {
        mutableStateOf(false)
    }
    var unavailableSimilarNotice by remember(mediaItem.compositeId) { mutableStateOf<String?>(null) }

    LaunchedEffect(mediaItem.compositeId) {
        if (mediaItem.type != MediaType.LIVE_CHANNEL) {
            onLoadTmdbDetails()
        }
    }

    LaunchedEffect(unavailableSimilarNotice) {
        if (unavailableSimilarNotice != null) {
            delay(3_000L)
            unavailableSimilarNotice = null
        }
    }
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

    val cleanMediaTitle = remember(mediaItem.title) {
        PortugueseTextSanitizer.sanitize(mediaItem.title)
    }
    val cleanMediaCategory = remember(mediaItem.category) {
        PortugueseTextSanitizer.sanitize(mediaItem.category)
    }

    val synopsis = remember(mediaItem, seriesState, vodState) {
        when (mediaItem.type) {
            MediaType.SERIES -> seriesState?.data?.synopsis
            MediaType.MOVIE -> vodState?.data?.synopsis
            else -> null
        }?.takeIf { it.isNotBlank() }?.let { PortugueseTextSanitizer.sanitize(it) }
    }

    val bannerUrl = remember(mediaItem, seriesState, vodState) {
        when (mediaItem.type) {
            MediaType.SERIES -> seriesState?.data?.coverUrl ?: mediaItem.posterUrl
            MediaType.MOVIE -> vodState?.data?.backdropUrl ?: vodState?.data?.posterUrl ?: mediaItem.posterUrl
            else -> mediaItem.posterUrl
        }
    }

    val resolvedRating = remember(mediaItem, seriesState, vodState) {
        val remoteRating = when (mediaItem.type) {
            MediaType.MOVIE -> vodState?.data?.rating
            MediaType.SERIES -> seriesState?.data?.rating
            else -> null
        }?.trim()?.takeIf { it.isNotBlank() && it != "0" && it != "0.0" }
        remoteRating ?: if (mediaItem.type != MediaType.LIVE_CHANNEL) formatImdbRating(mediaItem.rating) else null
    }

    val metadataChips = remember(mediaItem, cleanMediaCategory, seriesState, vodState) {
        buildList {
            add(mediaItem.type.label)
            if (cleanMediaCategory.isNotBlank()) add(cleanMediaCategory)
            if (mediaItem.type == MediaType.MOVIE) {
                vodState?.data?.releaseYear?.takeIf { it.isNotBlank() }?.let { add(it) }
                vodState?.data?.duration?.takeIf { it.isNotBlank() }?.let { add(it) }
                vodState?.data?.ageRating?.takeIf { it.isNotBlank() }?.let { add(it) }
            } else if (mediaItem.type == MediaType.SERIES) {
                seriesState?.data?.releaseDate?.takeIf { it.isNotBlank() }?.let { add(it.take(4)) }
            }
        }
    }

    var extractedAmbientColor by remember(mediaItem.compositeId) { mutableStateOf(BgGraphite) }
    LaunchedEffect(bannerUrl) {
        val url = bannerUrl?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        val tinted = withContext(Dispatchers.IO) {
            runCatching {
                val req = ImageRequest.Builder(context)
                    .data(url)
                    .size(120, 120)
                    .allowHardware(false)
                    .build()
                val res = Coil.imageLoader(context).execute(req)
                val bmp = (res as? SuccessResult)?.drawable?.toBitmap() ?: return@runCatching null
                val palette = Palette.from(bmp).maximumColorCount(12).generate()
                val swatch = palette.darkVibrantSwatch
                    ?: palette.vibrantSwatch
                    ?: palette.darkMutedSwatch
                    ?: palette.mutedSwatch
                swatch?.rgb?.let { rgb ->
                    val raw = Color(rgb)
                    if (raw.luminance() > 0.35f) {
                        Color(
                            red = raw.red * 0.45f,
                            green = raw.green * 0.45f,
                            blue = raw.blue * 0.45f,
                            alpha = 1f
                        )
                    } else {
                        raw
                    }
                }
            }.getOrNull()
        }
        if (tinted != null) {
            extractedAmbientColor = tinted
        }
    }

    val animatedAmbientColor by animateColorAsState(
        targetValue = extractedAmbientColor,
        animationSpec = tween(450),
        label = "detailsAmbientTint"
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0.0f to animatedAmbientColor.copy(alpha = 0.34f),
                    0.42f to BgDeepBlack,
                    1.0f to BgDeepBlack
                )
            ),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        item {
            val resolvedClearLogo = tmdbDetailsState?.clearLogoUrl?.takeIf { it.isNotBlank() }
                ?: heroClearLogoUrl?.takeIf { it.isNotBlank() }
            val bannerHeight = if (isTvLayout) 360.dp else 270.dp

            Box(modifier = Modifier.fillMaxWidth().height(bannerHeight)) {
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
                        alignment = Alignment.TopCenter,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(modifier = Modifier.fillMaxSize().background(BgGraphite))
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                0.0f to BgDeepBlack.copy(alpha = 0.86f),
                                0.45f to BgDeepBlack.copy(alpha = 0.36f),
                                1.0f to Color.Transparent
                            )
                        )
                )

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to animatedAmbientColor.copy(alpha = 0.36f),
                                0.56f to Color.Black.copy(alpha = 0.50f),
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
                            .padding(if (isTvLayout) 18.dp else 12.dp)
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

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(
                            horizontal = if (isTvLayout) 28.dp else 16.dp,
                            vertical = 14.dp
                        )
                        .widthIn(max = if (isTvLayout) 540.dp else 340.dp)
                ) {
                    if (!resolvedClearLogo.isNullOrBlank() && !clearLogoFailed) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(resolvedClearLogo)
                                .crossfade(300)
                                .build(),
                            contentDescription = cleanMediaTitle,
                            contentScale = ContentScale.Fit,
                            alignment = Alignment.CenterStart,
                            onError = { clearLogoFailed = true },
                            modifier = Modifier
                                .height(if (isTvLayout) 96.dp else 72.dp)
                                .widthIn(max = if (isTvLayout) 360.dp else 250.dp)
                        )
                    } else {
                        Text(
                            text = cleanMediaTitle,
                            color = Color.White,
                            fontSize = if (isTvLayout) 30.sp else 24.sp,
                            lineHeight = if (isTvLayout) 35.sp else 28.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        item {
            Column(modifier = Modifier.padding(horizontal = if (isTvLayout) 28.dp else 16.dp)) {

                Spacer(Modifier.height(8.dp))

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (resolvedRating != null) {
                        item(key = "imdb_rating_chip") {
                            Surface(
                                color = RatingGold.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, RatingGold.copy(alpha = 0.85f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "IMDb",
                                        color = RatingGold,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                    Icon(
                                        imageVector = Icons.Default.Star,
                                        contentDescription = null,
                                        tint = RatingGold,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = resolvedRating,
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                        }
                    }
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
                    val isPortraitPhone = !isTvLayout && configuration.screenWidthDp < 600
                    val fallbackSource = selectedSource ?: compatibleSources.firstOrNull()
                    val canPlaySource = fallbackSource != null
                    val playCtaLabel = if (resumeMs > 0L) "CONTINUAR" else "ASSISTIR AGORA"

                    @Composable
                    fun PlayPrimaryButton(btnModifier: Modifier) {
                        Button(
                            onClick = { fallbackSource?.let { onPlayFromSource(it, resumeMs, mediaItem.title) } },
                            enabled = canPlaySource,
                            interactionSource = playBtnInteraction,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentRed,
                                disabledContainerColor = AccentRed.copy(alpha = 0.45f)
                            ),
                            border = if (isPlayBtnFocused) BorderStroke(2.5.dp, Color.White) else null,
                            shape = RoundedCornerShape(8.dp),
                            modifier = btnModifier.height(50.dp).scale(playBtnScale)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = playCtaLabel,
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    @Composable
                    fun MyListSecondaryButton(btnModifier: Modifier) {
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
                            modifier = btnModifier.height(50.dp).scale(listBtnScale)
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
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    @Composable
                    fun WatchedSecondaryButton(btnModifier: Modifier) {
                        val isWatched = watchHistory?.isCompleted == true
                        val watchedInteraction = remember { MutableInteractionSource() }
                        val isWatchedFocused by watchedInteraction.collectIsFocusedAsState()
                        val watchedScale by animateFloatAsState(
                            targetValue = if (isWatchedFocused) 1.04f else 1f,
                            animationSpec = tween(140),
                            label = "detWatchedScale"
                        )
                        OutlinedButton(
                            onClick = { onToggleWatched(activeServerId, !isWatched) },
                            interactionSource = watchedInteraction,
                            border = BorderStroke(
                                width = if (isWatchedFocused) 2.5.dp else 1.dp,
                                color = when {
                                    isWatchedFocused -> Color.White
                                    isWatched -> StatusOnline.copy(alpha = 0.85f)
                                    else -> BorderSubtle
                                }
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = when {
                                    isWatchedFocused -> AccentRed.copy(alpha = 0.25f)
                                    isWatched -> StatusOnline.copy(alpha = 0.16f)
                                    else -> BgGraphite
                                }
                            ),
                            shape = RoundedCornerShape(8.dp),
                            modifier = btnModifier.height(50.dp).scale(watchedScale)
                        ) {
                            Icon(
                                imageVector = if (isWatched) Icons.Default.CheckCircle else Icons.Default.Visibility,
                                contentDescription = null,
                                tint = if (isWatched) StatusOnline else Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (isWatched) "Assistido" else "Marcar assistido",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    if (isPortraitPhone) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            PlayPrimaryButton(Modifier.fillMaxWidth())
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                MyListSecondaryButton(Modifier.weight(1f))
                                if (mediaItem.type == MediaType.MOVIE) {
                                    WatchedSecondaryButton(Modifier.weight(1f))
                                }
                            }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                            PlayPrimaryButton(Modifier.weight(1f))
                            MyListSecondaryButton(Modifier)
                            if (mediaItem.type == MediaType.MOVIE) {
                                WatchedSecondaryButton(Modifier)
                            }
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

                val castMembers = tmdbDetailsState?.cast.orEmpty()
                if (castMembers.isNotEmpty()) {
                    Spacer(Modifier.height(22.dp))
                    Text(
                        text = "Elenco",
                        color = Color.White,
                        fontSize = if (isTvLayout) 17.sp else 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(10.dp))
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(castMembers, key = { "cast_${it.id}_${it.name}" }) { member ->
                            CastMemberCard(member = member, isTvLayout = isTvLayout)
                        }
                    }
                }

                val similarTitles = tmdbDetailsState?.similar.orEmpty()
                if (similarTitles.isNotEmpty()) {
                    Spacer(Modifier.height(22.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Títulos Semelhantes",
                            color = Color.White,
                            fontSize = if (isTvLayout) 17.sp else 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        val inCatalogCount = similarTitles.count { it.catalogMatch != null }
                        if (inCatalogCount > 0) {
                            Surface(
                                color = StatusOnline.copy(alpha = 0.18f),
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, StatusOnline.copy(alpha = 0.6f))
                            ) {
                                Text(
                                    text = "$inCatalogCount no catálogo",
                                    color = StatusOnline,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    if (!unavailableSimilarNotice.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = unavailableSimilarNotice!!,
                            color = RatingGold,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(similarTitles, key = { "sim_${it.tmdbId}" }) { sim ->
                            SimilarTitleCard(
                                item = sim,
                                isTvLayout = isTvLayout,
                                onClick = {
                                    val match = sim.catalogMatch
                                    if (match != null) {
                                        onOpenSimilarItem(match)
                                    } else {
                                        unavailableSimilarNotice = "\"${sim.title}\" não está disponível nos seus servidores ativos."
                                    }
                                }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(26.dp))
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
    val rowBg by animateColorAsState(
        targetValue = if (isFocused) AccentRed.copy(alpha = 0.24f) else BgGraphite,
        animationSpec = tween(140),
        label = "epRowBg"
    )
    val rowBorder by animateColorAsState(
        targetValue = if (isFocused) Color.White else BorderSubtle,
        animationSpec = tween(140),
        label = "epRowBorder"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(rowBg)
            .border(
                width = if (isFocused) 2.5.dp else 1.dp,
                color = rowBorder,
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
                    .background(if (isFocused) AccentRed else Color.Black.copy(alpha = 0.65f), CircleShape)
                    .border(
                        width = if (isFocused) 1.5.dp else 0.dp,
                        color = if (isFocused) Color.White else Color.Transparent,
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            val cleanEpTitle = remember(episode.title) { PortugueseTextSanitizer.sanitize(episode.title) }
            val cleanEpPlot = remember(episode.plot) { episode.plot?.let { PortugueseTextSanitizer.sanitize(it) } }
            Text(
                text = "E${episode.episodeNumber.toString().padStart(2, '0')} • $cleanEpTitle",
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
            if (!cleanEpPlot.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = cleanEpPlot,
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
private fun CastMemberCard(
    member: TmdbCastMember,
    isTvLayout: Boolean
) {
    val context = LocalContext.current
    val cardWidth = if (isTvLayout) 104.dp else 88.dp
    val avatarSize = if (isTvLayout) 74.dp else 64.dp

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(cardWidth)
    ) {
        Box(
            modifier = Modifier
                .size(avatarSize)
                .clip(CircleShape)
                .background(BgGraphiteLight)
                .border(1.dp, BorderSubtle, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (!member.profileUrl.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(member.profileUrl)
                        .size(185, 185)
                        .crossfade(true)
                        .build(),
                    contentDescription = member.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = member.name.firstOrNull()?.uppercase() ?: "?",
                    color = TextSecondary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = member.name,
            color = Color.White,
            fontSize = if (isTvLayout) 12.sp else 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (member.character.isNotBlank()) {
            Text(
                text = member.character,
                color = TextSecondary,
                fontSize = if (isTvLayout) 11.sp else 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SimilarTitleCard(
    item: SimilarTitleUiItem,
    isTvLayout: Boolean,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.06f else 1f,
        animationSpec = tween(140),
        label = "similarCardScale"
    )
    val inCatalog = item.catalogMatch != null
    val cardWidth = if (isTvLayout) 136.dp else 114.dp

    Column(
        modifier = Modifier
            .width(cardWidth)
            .scale(scale)
            .clip(RoundedCornerShape(10.dp))
            .background(BgGraphite)
            .border(
                width = if (isFocused) 2.5.dp else 1.dp,
                color = when {
                    isFocused -> Color.White
                    inCatalog -> StatusOnline.copy(alpha = 0.55f)
                    else -> BorderSubtle
                },
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .background(BgGraphiteLight)
        ) {
            if (!item.posterUrl.isNullOrBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(item.posterUrl)
                        .size(260, 390)
                        .crossfade(true)
                        .build(),
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Movie,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }

            if (inCatalog) {
                Surface(
                    color = StatusOnline.copy(alpha = 0.92f),
                    shape = RoundedCornerShape(5.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                ) {
                    Text(
                        text = "No catálogo",
                        color = Color.Black,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            formatImdbRating(item.rating)?.let { ratingTxt ->
                ImdbRatingBadge(
                    ratingText = ratingTxt,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                )
            }
        }

        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp)) {
            Text(
                text = item.title,
                color = Color.White,
                fontSize = if (isTvLayout) 13.sp else 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val subtitle = buildString {
                if (!item.year.isNullOrBlank()) append(item.year)
                if (!inCatalog) {
                    if (isNotEmpty()) append(" • ")
                    append("TMDB")
                }
            }
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
