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



@OptIn(UnstableApi::class)
@Composable
internal fun WebplayPlayerScreen(
    viewModel: WebplayMainViewModel,
    servers: List<ServerEntity>,
    selectedServerId: Long?,
    mediaItem: MediaItemEntity,
    displayTitle: String,
    initialSource: ContentSourceUiModel,
    compatibleSources: List<ContentSourceUiModel>,
    startPositionMs: Long,
    isFavorite: Boolean,
    nextEpisodeLabel: String? = null,
    onPlayNextEpisode: (() -> Unit)? = null,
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
    var dismissedNextEpisodePrompt by remember(currentSource.streamUrl) { mutableStateOf(false) }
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

    val showNextEpisodePrompt = !isLiveChannel &&
        onPlayNextEpisode != null &&
        !dismissedNextEpisodePrompt &&
        durationMs > 60_000L &&
        currentPositionMs > 0L &&
        (durationMs - currentPositionMs) <= 30_000L

    // Lista ordenada de controles navegáveis por ESQUERDA / DIREITA / CIMA / BAIXO / OK no Player
    val controlIds = remember(isLiveChannel, availableQualitySources.size, audioTracks.size, showNextEpisodePrompt) {
        buildList {
            add("BACK")
            if (isLiveChannel) add("GUIDE")
            if (availableQualitySources.size > 1 || isLiveChannel) add("QUALITY")
            if (audioTracks.size > 1) add("AUDIO")
            add("FAVORITE")
            if (!isLiveChannel) add("REWIND")
            add("PLAY_PAUSE")
            if (!isLiveChannel) add("FORWARD")
            if (showNextEpisodePrompt) add("NEXT_EPISODE")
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
            "NEXT_EPISODE" -> {
                onSaveProgress(currentSource.serverId, durationMs, durationMs)
                onPlayNextEpisode?.invoke()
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

        // Cartão flutuante de "Próximo Episódio" nos últimos 30s de séries
        AnimatedVisibility(
            visible = showNextEpisodePrompt && !showQualitySheet && !showAudioSheet && !showEpgOverlay,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = 78.dp)
        ) {
            val isNextFocused = focusedControlId == "NEXT_EPISODE"
            Surface(
                color = BgGraphite.copy(alpha = 0.94f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(
                    width = if (isNextFocused) 2.5.dp else 1.dp,
                    color = if (isNextFocused) Color.White else AccentRed
                ),
                shadowElevation = 10.dp,
                modifier = Modifier.widthIn(min = 240.dp, max = 340.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "PRÓXIMO EPISÓDIO",
                            color = AccentRed,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.6.sp
                        )
                        IconButton(
                            onClick = { dismissedNextEpisodePrompt = true },
                            modifier = Modifier.size(22.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Dispensar",
                                tint = TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = nextEpisodeLabel ?: "Avançar para o próximo episódio",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            focusedControlId = "NEXT_EPISODE"
                            executeControlAction("NEXT_EPISODE")
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentRed),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth().height(40.dp)
                    ) {
                        Icon(Icons.Default.SkipNext, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Assistir agora", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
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
