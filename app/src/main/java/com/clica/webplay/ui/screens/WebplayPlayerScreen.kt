package com.clica.webplay.ui.screens

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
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
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.clica.webplay.WebplayPipController
import com.clica.webplay.WebplayRemoteKeyDispatcher
import com.clica.webplay.data.local.ContentSourceUiModel
import com.clica.webplay.data.local.MediaItemEntity
import com.clica.webplay.data.local.MediaType
import com.clica.webplay.data.local.ServerEntity
import com.clica.webplay.data.repository.ChannelEpgNowNext
import com.clica.webplay.data.repository.EpgRepository
import com.clica.webplay.data.util.DevicePerformanceProfile
import com.clica.webplay.data.util.PlaybackErrorCategory
import com.clica.webplay.data.util.WebplayPerfMonitor
import com.clica.webplay.ui.viewmodel.WebplayMainViewModel
import java.util.Locale
import kotlinx.coroutines.delay

private fun formatPlayerTimeMs(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.getDefault(), "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds)
    }
}

private fun toggleLiveStreamFormatPreservingQuery(rawUrl: String): String? {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return null
    val parsed = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null
    val path = parsed.encodedPath ?: return null
    val swappedPath = when {
        path.endsWith(".m3u8", ignoreCase = true) -> path.dropLast(5) + ".ts"
        path.endsWith(".ts", ignoreCase = true) -> path.dropLast(3) + ".m3u8"
        else -> return null
    }
    return parsed.buildUpon().encodedPath(swappedPath).build().toString()
}

private fun findHttpResponseCode(error: Throwable?): Int? {
    var cur = error
    var depth = 0
    while (cur != null && depth < 6) {
        if (cur is HttpDataSource.InvalidResponseCodeException) {
            return cur.responseCode
        }
        cur = cur.cause
        depth++
    }
    return null
}

private fun categorizePlaybackException(error: PlaybackException): PlaybackErrorCategory {
    val msg = buildString {
        append(error.message.orEmpty())
        append(' ')
        append(error.cause?.message.orEmpty())
    }.lowercase(Locale.getDefault())
    val httpCode = findHttpResponseCode(error)
    return when {
        httpCode in setOf(401, 403, 456, 458) -> PlaybackErrorCategory.HTTP_AUTH
        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> PlaybackErrorCategory.TIMEOUT
        error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> {
            if ("401" in msg || "403" in msg || "456" in msg || "458" in msg) {
                PlaybackErrorCategory.HTTP_AUTH
            } else {
                PlaybackErrorCategory.UNKNOWN
            }
        }
        error.errorCode in setOf(
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED
        ) -> PlaybackErrorCategory.CODEC
        else -> PlaybackErrorCategory.UNKNOWN
    }
}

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

    var currentSource by remember(mediaItem.compositeId, initialSource.compositeId, initialSource.streamUrl) {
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
    var failedServerIds by remember(mediaItem.compositeId) {
        mutableStateOf(setOf<Long>())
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
    var liveEpgNowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(mediaItem.compositeId, isLiveChannel) {
        if (isLiveChannel) {
            while (true) {
                liveEpgNowMs = System.currentTimeMillis()
                liveEpgInfo = viewModel.getChannelEpgNowNext(mediaItem)
                delay(30_000L)
            }
        }
    }

    var currentPositionMs by remember(mediaItem.compositeId, currentSource.streamUrl) {
        mutableLongStateOf(startPositionMs)
    }
    var lastPositionMs by remember(mediaItem.compositeId, currentSource.streamUrl) {
        mutableLongStateOf(startPositionMs)
    }
    var durationMs by remember(mediaItem.compositeId, currentSource.streamUrl) {
        mutableLongStateOf(0L)
    }
    var isScrubbingTimeline by remember(mediaItem.compositeId, currentSource.streamUrl) {
        mutableStateOf(false)
    }
    var scrubTargetPositionMs by remember(mediaItem.compositeId, currentSource.streamUrl) {
        mutableLongStateOf(startPositionMs)
    }
    var hasAppliedInitialSeek by remember(mediaItem.compositeId, currentSource.streamUrl) {
        mutableStateOf(false)
    }
    var audioTracks by remember { mutableStateOf<List<Pair<String, TrackSelectionOverride>>>(emptyList()) }
    var selectedAudioLabel by remember { mutableStateOf("Padrão") }
    var subtitleTracks by remember { mutableStateOf<List<Pair<String, TrackSelectionOverride>>>(emptyList()) }
    var selectedSubtitleLabel by remember { mutableStateOf("Desativada") }

    val playerPrefs = remember(context) {
        context.getSharedPreferences("webplay_player_prefs", Context.MODE_PRIVATE)
    }
    var selectedResizeMode by remember {
        mutableIntStateOf(
            playerPrefs.getInt("resize_mode", AspectRatioFrameLayout.RESIZE_MODE_FIT)
        )
    }
    var preferSoftwareDecoder by remember {
        mutableStateOf(
            playerPrefs.getBoolean("prefer_software_decoder", false)
        )
    }
    var playbackSpeed by remember(mediaItem.compositeId, isLiveChannel) {
        mutableFloatStateOf(1.0f)
    }
    var showOptionsSheet by remember { mutableStateOf(false) }

    val isInPipMode by WebplayPipController.isInPipMode.collectAsState()
    val canEnterPip = remember(context) {
        WebplayPipController.supportsPip(context) && !WebplayPipController.isTvDevice(context)
    }

    LaunchedEffect(initialSource.compositeId, initialSource.streamUrl) {
        currentSource = initialSource
        failedUrls = emptySet()
        failedCompositeIds = emptySet()
        failedServerIds = emptySet()
        statusNotice = null
        dismissedNextEpisodePrompt = false
        currentPositionMs = startPositionMs
        lastPositionMs = startPositionMs
        scrubTargetPositionMs = startPositionMs
        hasAppliedInitialSeek = false
    }

    val timelineFocusRequester = remember { FocusRequester() }
    val playPauseFocusRequester = remember { FocusRequester() }
    val qualitySheetFocusRequester = remember { FocusRequester() }
    val audioSheetFocusRequester = remember { FocusRequester() }

    val availableQualitySources = remember(compatibleSources, initialSource) {
        if (compatibleSources.isNotEmpty()) compatibleSources else listOf(initialSource)
    }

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
        WebplayPipController.setPlaybackEligible(true)
        onDispose {
            WebplayPipController.setPlaybackEligible(false)
            viewModel.setPlaybackActive(false)
        }
    }

    val exoPlayer = remember(isLiveChannel, preferSoftwareDecoder) {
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
        val renderersFactory = DefaultRenderersFactory(context).apply {
            setEnableDecoderFallback(true)
            setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
            if (preferSoftwareDecoder) {
                setMediaCodecSelector(
                    MediaCodecSelector { mimeType, requiresSecure, requiresTunneling ->
                        val base = MediaCodecSelector.DEFAULT.getDecoderInfos(
                            mimeType,
                            requiresSecure,
                            requiresTunneling
                        )
                        base.sortedBy { info ->
                            val isSw = info.softwareOnly ||
                                info.name.startsWith("OMX.google.", ignoreCase = true) ||
                                info.name.startsWith("c2.android.", ignoreCase = true)
                            if (isSw) 0 else 1
                        }
                    }
                )
            }
        }
        ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .apply {
                playWhenReady = true
            }
    }

    LaunchedEffect(exoPlayer, playbackSpeed, isLiveChannel) {
        val targetSpeed = if (isLiveChannel) 1.0f else playbackSpeed
        runCatching { exoPlayer.setPlaybackSpeed(targetSpeed) }
    }

    DisposableEffect(exoPlayer) {
        onDispose {
            exoPlayer.release()
        }
    }

    fun closePlayerAndSave() {
        val finalPos = if (isScrubbingTimeline) {
            scrubTargetPositionMs
        } else {
            exoPlayer.currentPosition.coerceAtLeast(lastPositionMs)
        }
        val finalDur = exoPlayer.duration.coerceAtLeast(durationMs)
        if (!isLiveChannel) {
            onSaveProgress(currentSource.serverId, finalPos, finalDur)
        }
        onClose()
    }

    fun applyScrubPosition(targetMs: Long) {
        if (isLiveChannel) return
        val maxDur = exoPlayer.duration.takeIf { it > 0L } ?: durationMs
        val clamped = if (maxDur > 0L) targetMs.coerceIn(0L, maxDur) else targetMs.coerceAtLeast(0L)
        isScrubbingTimeline = false
        scrubTargetPositionMs = clamped
        currentPositionMs = clamped
        lastPositionMs = clamped
        hasAppliedInitialSeek = true
        exoPlayer.seekTo(clamped)
        onSaveProgress(currentSource.serverId, clamped, maxDur)
        showControls = true
    }

    fun stepTimelineBy(deltaMs: Long) {
        if (isLiveChannel) return
        val basePos = if (isScrubbingTimeline) {
            scrubTargetPositionMs
        } else {
            exoPlayer.currentPosition.coerceAtLeast(currentPositionMs)
        }
        val maxDur = exoPlayer.duration.takeIf { it > 0L } ?: durationMs
        val nextPos = if (maxDur > 0L) {
            (basePos + deltaMs).coerceIn(0L, maxDur)
        } else {
            (basePos + deltaMs).coerceAtLeast(0L)
        }
        isScrubbingTimeline = true
        scrubTargetPositionMs = nextPos
        showControls = true
    }

    fun seekImmediateBy(deltaMs: Long) {
        if (isLiveChannel) return
        val basePos = if (isScrubbingTimeline) {
            scrubTargetPositionMs
        } else {
            exoPlayer.currentPosition.coerceAtLeast(currentPositionMs)
        }
        applyScrubPosition(basePos + deltaMs)
    }

    // Atualiza posição e duração periodicamente durante reprodução VOD e salva progresso a cada ~15s
    LaunchedEffect(exoPlayer, isLiveChannel, isPlaying, isScrubbingTimeline) {
        if (isLiveChannel) return@LaunchedEffect
        var ticksSinceSave = 0
        while (true) {
            delay(500L)
            val dur = exoPlayer.duration.coerceAtLeast(0L)
            if (dur > 0L) durationMs = dur
            if (!isScrubbingTimeline) {
                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                currentPositionMs = pos
                if (pos > 0L) lastPositionMs = pos
                ticksSinceSave++
                if (isPlaying && ticksSinceSave >= 30) {
                    ticksSinceSave = 0
                    onSaveProgress(currentSource.serverId, pos, dur)
                }
            }
        }
    }

    LaunchedEffect(isInPipMode) {
        if (isInPipMode) {
            showControls = false
            showQualitySheet = false
            showAudioSheet = false
            showOptionsSheet = false
            showEpgOverlay = false
        }
    }

    // Auto-ocultar controles após inatividade (exceto quando estiver ajustando a linha do tempo ou em modais)
    LaunchedEffect(showControls, isPlaying, isScrubbingTimeline, showQualitySheet, showAudioSheet, showOptionsSheet, showEpgOverlay) {
        if (showControls && isPlaying && !isScrubbingTimeline && !showQualitySheet && !showAudioSheet && !showOptionsSheet && !showEpgOverlay) {
            delay(5_500L)
            showControls = false
        }
    }

    BackHandler(enabled = true) {
        when {
            showEpgOverlay -> showEpgOverlay = false
            showOptionsSheet -> showOptionsSheet = false
            showQualitySheet -> showQualitySheet = false
            showAudioSheet -> showAudioSheet = false
            isScrubbingTimeline -> {
                isScrubbingTimeline = false
                scrubTargetPositionMs = currentPositionMs
            }
            else -> closePlayerAndSave()
        }
    }

    var reloadTrigger by remember(mediaItem.compositeId) { mutableStateOf(0) }
    var sameUrlRetryCount by remember(mediaItem.compositeId) { mutableStateOf(0) }
    var pendingQuickRetryNonce by remember(mediaItem.compositeId) { mutableStateOf(0) }
    var isPlaybackExhausted by remember(mediaItem.compositeId) { mutableStateOf(false) }
    var autoRecoveryAttempted by remember(mediaItem.compositeId) { mutableStateOf(false) }
    var isReadyForCurrentSource by remember(mediaItem.compositeId, currentSource.streamUrl, reloadTrigger) {
        mutableStateOf(false)
    }

    fun retryFromBeginning(isAuto: Boolean = false) {
        isPlaybackExhausted = false
        failedUrls = emptySet()
        failedCompositeIds = emptySet()
        failedServerIds = emptySet()
        sameUrlRetryCount = 0
        statusNotice = if (isAuto) "Tentando reconectar automaticamente..." else "Reconectando transmissão..."
        currentSource = initialSource
        reloadTrigger++
    }

    fun tryFallbackToNextQuality(
        reasonDetail: String? = null,
        category: PlaybackErrorCategory = PlaybackErrorCategory.UNKNOWN,
        skipQuickRetry: Boolean = false
    ) {
        val failedUrl = currentSource.streamUrl.trim()
        val isAuthFailure = category == PlaybackErrorCategory.HTTP_AUTH

        val canQuickRetry = isLiveChannel &&
            !skipQuickRetry &&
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

        val altLiveUrl = if (isLiveChannel && !isAuthFailure && !skipQuickRetry) {
            toggleLiveStreamFormatPreservingQuery(failedUrl)?.takeIf { it !in updatedFailedUrls }
        } else null

        if (altLiveUrl != null) {
            val curLabel = currentSource.qualityLabel.ifBlank { currentSource.serverName }
            statusNotice = "Testando formato alternativo em $curLabel..."
            currentSource = currentSource.copy(streamUrl = altLiveUrl)
            return
        }

        val updatedFailedIds = failedCompositeIds + currentSource.compositeId
        failedCompositeIds = updatedFailedIds

        val updatedFailedServerIds = if (isAuthFailure) {
            failedServerIds + currentSource.serverId
        } else {
            failedServerIds
        }
        failedServerIds = updatedFailedServerIds

        val validCandidates = availableQualitySources.filter { candidate ->
            val candidateUrl = candidate.streamUrl.trim()
            candidate.isAvailable &&
                candidateUrl.isNotBlank() &&
                candidate.compositeId !in updatedFailedIds &&
                candidateUrl !in updatedFailedUrls &&
                candidateUrl != failedUrl
        }

        val nextFallback = validCandidates.firstOrNull {
            it.serverId != currentSource.serverId && it.serverId !in updatedFailedServerIds
        }
            ?: validCandidates.firstOrNull { it.serverId !in updatedFailedServerIds }
            ?: validCandidates.firstOrNull()

        if (nextFallback != null) {
            val label = nextFallback.qualityLabel.ifBlank { nextFallback.serverName }
            sameUrlRetryCount = 0
            statusNotice = "Sem sinal — alternando automaticamente para $label (${nextFallback.serverName})..."
            currentSource = nextFallback
        } else {
            isBuffering = false
            isPlaybackExhausted = true
            val suffix = if (!reasonDetail.isNullOrBlank()) " (${category.label}: $reasonDetail)" else " (${category.label})"
            statusNotice = "Transmissão indisponível no momento$suffix."
        }
    }

    // Se as qualidades/servidores do Room chegarem logo após um erro rápido inicial, alterna imediatamente
    LaunchedEffect(availableQualitySources, isPlaybackExhausted) {
        if (isPlaybackExhausted && availableQualitySources.size > 1) {
            val lateCandidate = availableQualitySources.firstOrNull { candidate ->
                val candidateUrl = candidate.streamUrl.trim()
                candidate.isAvailable &&
                    candidateUrl.isNotBlank() &&
                    candidate.compositeId !in failedCompositeIds &&
                    candidateUrl !in failedUrls &&
                    candidate.serverId !in failedServerIds
            } ?: availableQualitySources.firstOrNull { candidate ->
                val candidateUrl = candidate.streamUrl.trim()
                candidate.isAvailable &&
                    candidateUrl.isNotBlank() &&
                    candidate.compositeId !in failedCompositeIds &&
                    candidateUrl !in failedUrls
            }
            if (lateCandidate != null) {
                val label = lateCandidate.qualityLabel.ifBlank { lateCandidate.serverName }
                isPlaybackExhausted = false
                sameUrlRetryCount = 0
                statusNotice = "Sem sinal — alternando automaticamente para $label (${lateCandidate.serverName})..."
                currentSource = lateCandidate
            }
        }
    }

    LaunchedEffect(pendingQuickRetryNonce) {
        if (pendingQuickRetryNonce > 0) {
            delay(1_500L)
            reloadTrigger++
        }
    }

    DisposableEffect(context, isPlaybackExhausted) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val mainHandler = Handler(Looper.getMainLooper())
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                mainHandler.post {
                    if (isPlaybackExhausted) {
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

    LaunchedEffect(isPlaybackExhausted) {
        if (isPlaybackExhausted && !autoRecoveryAttempted) {
            delay(15_000L)
            if (isPlaybackExhausted) {
                autoRecoveryAttempted = true
                retryFromBeginning(isAuto = true)
            }
        }
    }

    LaunchedEffect(exoPlayer, currentSource.streamUrl, reloadTrigger) {
        val url = currentSource.streamUrl.trim()
        if (url.isNotEmpty()) {
            isBuffering = true
            isPlaybackExhausted = false
            isReadyForCurrentSource = false
            hasAppliedInitialSeek = false
            WebplayPerfMonitor.markChannelTuneStart(displayTitle)
            val mediaSourceItem = MediaItem.fromUri(url)
            exoPlayer.setMediaItem(mediaSourceItem, true)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        }
    }

    // Watchdog de sintonia inicial: não é cancelado se o player sair de buffering para IDLE/ENDED sem abrir vídeo
    LaunchedEffect(currentSource.streamUrl, reloadTrigger, pendingQuickRetryNonce, isLiveChannel, isPlaybackExhausted) {
        if (isLiveChannel && !isPlaybackExhausted && currentSource.streamUrl.isNotBlank()) {
            delay(10_000L)
            if (!isReadyForCurrentSource && !isPlaybackExhausted && exoPlayer.playbackState != Player.STATE_READY) {
                WebplayPerfMonitor.logPlaybackError(displayTitle, "Timeout 10s", PlaybackErrorCategory.TIMEOUT)
                tryFallbackToNextQuality("10s sem resposta", PlaybackErrorCategory.TIMEOUT, false)
            }
        }
    }

    // Watchdog de travamento em buffer durante reprodução ao vivo já iniciada
    LaunchedEffect(currentSource.streamUrl, reloadTrigger, isBuffering, isReadyForCurrentSource, isLiveChannel, isPlaybackExhausted) {
        if (isLiveChannel && isBuffering && isReadyForCurrentSource && !isPlaybackExhausted && currentSource.streamUrl.isNotBlank()) {
            delay(10_000L)
            if (isBuffering && !isPlaybackExhausted && exoPlayer.playbackState != Player.STATE_READY) {
                WebplayPerfMonitor.logPlaybackError(displayTitle, "Buffer 10s", PlaybackErrorCategory.TIMEOUT)
                tryFallbackToNextQuality("Travado no buffer", PlaybackErrorCategory.TIMEOUT, false)
            }
        }
    }

    LaunchedEffect(statusNotice, isBuffering, isPlaying, isPlaybackExhausted) {
        if (statusNotice != null && !isBuffering && isPlaying && !isPlaybackExhausted) {
            delay(3500L)
            statusNotice = null
        }
    }

    val latestDisplayTitle by rememberUpdatedState(displayTitle)
    val latestIsLiveChannel by rememberUpdatedState(isLiveChannel)
    val latestCurrentSource by rememberUpdatedState(currentSource)
    val latestStartPositionMs by rememberUpdatedState(startPositionMs)
    val latestOnSaveProgress by rememberUpdatedState(onSaveProgress)
    val latestTryFallback by rememberUpdatedState<(String?, PlaybackErrorCategory, Boolean) -> Unit> { reason, cat, skipQuick ->
        tryFallbackToNextQuality(reason, cat, skipQuick)
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    WebplayPerfMonitor.markChannelReady(latestDisplayTitle)
                    isReadyForCurrentSource = true
                    isPlaybackExhausted = false
                    autoRecoveryAttempted = false
                    sameUrlRetryCount = 0
                    previousWorkingSource = latestCurrentSource
                    if (!latestIsLiveChannel && !hasAppliedInitialSeek) {
                        hasAppliedInitialSeek = true
                        val targetSeek = if (lastPositionMs > 0L) lastPositionMs else latestStartPositionMs
                        if (targetSeek > 0L) {
                            exoPlayer.seekTo(targetSeek)
                        }
                    }
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                }
                if (latestIsLiveChannel && playbackState == Player.STATE_ENDED && !isPlaybackExhausted) {
                    WebplayPerfMonitor.logPlaybackError(latestDisplayTitle, "STATE_ENDED", PlaybackErrorCategory.UNKNOWN)
                    latestTryFallback("Sinal encerrado", PlaybackErrorCategory.UNKNOWN, !isReadyForCurrentSource)
                }
                if (!latestIsLiveChannel && (playbackState == Player.STATE_ENDED || playbackState == Player.STATE_IDLE)) {
                    val pos = exoPlayer.currentPosition.coerceAtLeast(lastPositionMs)
                    val dur = exoPlayer.duration.coerceAtLeast(durationMs)
                    lastPositionMs = pos
                    latestOnSaveProgress(latestCurrentSource.serverId, pos, dur)
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onTracksChanged(tracks: Tracks) {
                val extractedAudio = mutableListOf<Pair<String, TrackSelectionOverride>>()
                val extractedSubtitles = mutableListOf<Pair<String, TrackSelectionOverride>>()
                tracks.groups.forEachIndexed { idx, group ->
                    when (group.type) {
                        C.TRACK_TYPE_AUDIO -> {
                            for (i in 0 until group.length) {
                                val fmt = group.getTrackFormat(i)
                                val lang = fmt.language?.takeIf { it.isNotBlank() && it != "und" }?.uppercase(Locale.getDefault())
                                val label = fmt.label?.takeIf { it.isNotBlank() }
                                    ?: lang
                                    ?: "Áudio ${idx + 1}.${i + 1}"
                                extractedAudio.add(label to TrackSelectionOverride(group.mediaTrackGroup, i))
                            }
                        }
                        C.TRACK_TYPE_TEXT -> {
                            for (i in 0 until group.length) {
                                val fmt = group.getTrackFormat(i)
                                val lang = fmt.language?.takeIf { it.isNotBlank() && it != "und" }?.uppercase(Locale.getDefault())
                                val label = fmt.label?.takeIf { it.isNotBlank() }
                                    ?: lang
                                    ?: "Legenda ${extractedSubtitles.size + 1}"
                                extractedSubtitles.add(label to TrackSelectionOverride(group.mediaTrackGroup, i))
                            }
                        }
                    }
                }
                audioTracks = extractedAudio
                subtitleTracks = extractedSubtitles
            }

            override fun onPlayerError(error: PlaybackException) {
                val cat = categorizePlaybackException(error)
                WebplayPerfMonitor.logPlaybackError(
                    latestDisplayTitle,
                    error.errorCodeName,
                    cat
                )
                latestTryFallback(error.errorCodeName, cat, false)
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
        }
    }

    val showNextEpisodeBanner = !isLiveChannel &&
        onPlayNextEpisode != null &&
        !dismissedNextEpisodePrompt &&
        durationMs > 15_000L &&
        (durationMs - currentPositionMs) in 1L..25_000L

    val nextEpisodeFocusRequester = remember { FocusRequester() }

    LaunchedEffect(showNextEpisodeBanner) {
        if (showNextEpisodeBanner) {
            delay(80L)
            runCatching { nextEpisodeFocusRequester.requestFocus() }
        }
    }

    // Intercepta teclas de avanço/retrocesso e D-pad quando os controles estão ocultos em VOD
    DisposableEffect(isLiveChannel, isScrubbingTimeline, showControls, showNextEpisodeBanner) {
        WebplayRemoteKeyDispatcher.setHandler { ev ->
            if (ev.action != AndroidKeyEvent.ACTION_DOWN) return@setHandler false
            when (ev.keyCode) {
                AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                AndroidKeyEvent.KEYCODE_CHANNEL_UP -> {
                    if (!isLiveChannel) {
                        stepTimelineBy(10_000L)
                        true
                    } else false
                }
                AndroidKeyEvent.KEYCODE_MEDIA_REWIND,
                AndroidKeyEvent.KEYCODE_CHANNEL_DOWN -> {
                    if (!isLiveChannel) {
                        stepTimelineBy(-10_000L)
                        true
                    } else false
                }
                AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (!isLiveChannel && !showControls && !showNextEpisodeBanner) {
                        stepTimelineBy(10_000L)
                        true
                    } else false
                }
                AndroidKeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (!isLiveChannel && !showControls && !showNextEpisodeBanner) {
                        stepTimelineBy(-10_000L)
                        true
                    } else false
                }
                AndroidKeyEvent.KEYCODE_DPAD_CENTER,
                AndroidKeyEvent.KEYCODE_ENTER -> {
                    if (isScrubbingTimeline) {
                        applyScrubPosition(scrubTargetPositionMs)
                        true
                    } else if (showNextEpisodeBanner) {
                        false
                    } else if (!showControls) {
                        showControls = true
                        true
                    } else false
                }
                else -> false
            }
        }
        onDispose {
            WebplayRemoteKeyDispatcher.setHandler(null)
        }
    }

    val effectivePosMs = if (isScrubbingTimeline) scrubTargetPositionMs else currentPositionMs
    val progressFraction = if (durationMs > 0L) {
        (effectivePosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeepBlack)
            .pointerInput(Unit) {
                detectTapGestures(onTap = {
                    if (isScrubbingTimeline) {
                        applyScrubPosition(scrubTargetPositionMs)
                    } else {
                        showControls = !showControls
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
                    resizeMode = selectedResizeMode
                    subtitleView?.apply {
                        setStyle(
                            CaptionStyleCompat(
                                android.graphics.Color.WHITE,
                                android.graphics.Color.TRANSPARENT,
                                android.graphics.Color.TRANSPARENT,
                                CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                                android.graphics.Color.BLACK,
                                null
                            )
                        )
                        setFractionalTextSize(0.056f)
                    }
                }
            },
            update = { pv ->
                if (pv.player !== exoPlayer) pv.player = exoPlayer
                if (pv.resizeMode != selectedResizeMode) pv.resizeMode = selectedResizeMode
            },
            modifier = Modifier.fillMaxSize()
        )

        if (isBuffering && !isInPipMode) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = AccentRed, modifier = Modifier.size(44.dp))
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = if (isLiveChannel) "Sintonizando canal..." else "Carregando mídia...",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        if (statusNotice != null && !isInPipMode) {
            Surface(
                color = BgGraphite.copy(alpha = 0.92f),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, if (isPlaybackExhausted) StatusOffline else AccentRed.copy(alpha = 0.7f)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 64.dp, start = 20.dp, end = 20.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = statusNotice!!,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isPlaybackExhausted) {
                        WebplayFocusButton(
                            text = "Tentar novamente",
                            icon = Icons.Default.Refresh,
                            onClick = { retryFromBeginning(isAuto = false) }
                        )
                    }
                }
            }
        }

        if (!isInPipMode && showNextEpisodeBanner && nextEpisodeLabel != null && onPlayNextEpisode != null) {
            Surface(
                color = BgGraphite.copy(alpha = 0.95f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.5.dp, AccentRed),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(bottom = if (showControls) 110.dp else 24.dp, end = 20.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column {
                        Text(
                            text = "Próximo episódio",
                            color = AccentRed,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = nextEpisodeLabel,
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    WebplayFocusButton(
                        text = "Assistir agora",
                        icon = Icons.Default.SkipNext,
                        onClick = onPlayNextEpisode,
                        modifier = Modifier.focusRequester(nextEpisodeFocusRequester)
                    )
                    WebplayFocusOutlinedButton(
                        text = "Fechar",
                        onClick = { dismissedNextEpisodePrompt = true }
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = !isInPipMode && (showControls || isScrubbingTimeline),
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(160)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Barra superior
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent)
                            )
                        )
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        WebplayFocusIconButton(
                            icon = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Voltar",
                            onClick = { closePlayerAndSave() }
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
                            val qualLabel = currentSource.qualityLabel.ifBlank { currentSource.serverName }
                            val decoderTag = if (preferSoftwareDecoder) "SW" else "HW"
                            val speedTag = if (!isLiveChannel && playbackSpeed != 1.0f) " • ${playbackSpeed}x" else ""
                            Text(
                                text = "${currentSource.serverName} • $qualLabel • $decoderTag$speedTag",
                                color = TextSecondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isLiveChannel) {
                            WebplayFocusOutlinedButton(
                                text = "Guia TV",
                                icon = Icons.Default.CalendarMonth,
                                onClick = { showEpgOverlay = !showEpgOverlay }
                            )
                        }
                        if (availableQualitySources.size > 1 || isLiveChannel) {
                            WebplayFocusOutlinedButton(
                                text = "Qualidade",
                                icon = Icons.Default.HighQuality,
                                onClick = { showQualitySheet = !showQualitySheet }
                            )
                        }
                        if (audioTracks.size > 1) {
                            WebplayFocusOutlinedButton(
                                text = "Áudio",
                                icon = Icons.Default.VolumeUp,
                                onClick = { showAudioSheet = !showAudioSheet }
                            )
                        }
                        WebplayFocusOutlinedButton(
                            text = "Opções",
                            icon = Icons.Default.Tune,
                            onClick = { showOptionsSheet = !showOptionsSheet }
                        )
                        if (canEnterPip) {
                            WebplayFocusIconButton(
                                icon = Icons.Default.PictureInPictureAlt,
                                contentDescription = "Picture-in-Picture",
                                onClick = { WebplayPipController.requestEnterPip(activity) }
                            )
                        }
                        WebplayFocusIconButton(
                            icon = if (isFavorite) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                            contentDescription = "Favoritar",
                            tint = if (isFavorite) AccentRed else Color.White,
                            onClick = onToggleFavorite
                        )
                    }
                }

                // Painel inferior: Linha do tempo interativa pelo controle (VOD) ou EPG ao vivo
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.90f))
                            )
                        )
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isLiveChannel) {
                        val curProg = liveEpgInfo?.current
                        if (curProg != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Agora: ${curProg.title}",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = "${EpgRepository.formatTimeLocal(curProg.startTimeMs)}–${EpgRepository.formatTimeLocal(curProg.endTimeMs)}",
                                    color = TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(Color.White.copy(alpha = 0.2f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(liveEpgInfo!!.progressFraction(liveEpgNowMs))
                                        .fillMaxHeight()
                                        .background(AccentRed)
                                )
                            }
                        }
                    } else {
                        // Linha do tempo navegável pelo controle remoto (Esquerda/Direita para retroceder/avançar, OK para confirmar)
                        val timelineInteraction = remember { MutableInteractionSource() }
                        val isTimelineFocused by timelineInteraction.collectIsFocusedAsState()
                        val barBg by animateColorAsState(
                            targetValue = if (isTimelineFocused || isScrubbingTimeline) {
                                BgGraphite.copy(alpha = 0.92f)
                            } else {
                                Color.Transparent
                            },
                            animationSpec = tween(130),
                            label = "timelineBoxBg"
                        )
                        val barBorder by animateColorAsState(
                            targetValue = if (isTimelineFocused || isScrubbingTimeline) Color.White else Color.Transparent,
                            animationSpec = tween(130),
                            label = "timelineBoxBorder"
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(barBg)
                                .border(
                                    width = if (isTimelineFocused || isScrubbingTimeline) 2.dp else 0.dp,
                                    color = barBorder,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .focusRequester(timelineFocusRequester)
                                .focusable(interactionSource = timelineInteraction)
                                .onPreviewKeyEvent { keyEvent ->
                                    if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    when (keyEvent.key) {
                                        Key.DirectionLeft -> {
                                            stepTimelineBy(-10_000L)
                                            true
                                        }
                                        Key.DirectionRight -> {
                                            stepTimelineBy(10_000L)
                                            true
                                        }
                                        Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> {
                                            if (isScrubbingTimeline) {
                                                applyScrubPosition(scrubTargetPositionMs)
                                            } else {
                                                exoPlayer.playWhenReady = !exoPlayer.playWhenReady
                                            }
                                            true
                                        }
                                        else -> false
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = formatPlayerTimeMs(effectivePosMs),
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (isScrubbingTimeline) {
                                        "◀ / ▶ linha do tempo • OK para avançar/retroceder"
                                    } else {
                                        "Selecione a linha do tempo: ◀ -10s  |  ▶ +10s"
                                    },
                                    color = if (isScrubbingTimeline || isTimelineFocused) AccentRed else TextSecondary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (durationMs > 0L) formatPlayerTimeMs(durationMs) else "--:--",
                                    color = TextSecondary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            var timelineWidthPx by remember { mutableLongStateOf(1L) }

                            fun seekFractionToMs(fraction: Float): Long {
                                val maxDur = exoPlayer.duration.takeIf { it > 0L } ?: durationMs
                                if (maxDur <= 0L) return 0L
                                return (maxDur.toFloat() * fraction.coerceIn(0f, 1f)).toLong().coerceIn(0L, maxDur)
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(28.dp)
                                    .onSizeChanged { size ->
                                        timelineWidthPx = size.width.coerceAtLeast(1).toLong()
                                    }
                                    .pointerInput(durationMs, exoPlayer.duration) {
                                        detectTapGestures { offset ->
                                            val maxDur = exoPlayer.duration.takeIf { it > 0L } ?: durationMs
                                            if (maxDur > 0L) {
                                                val frac = (offset.x / timelineWidthPx.toFloat()).coerceIn(0f, 1f)
                                                applyScrubPosition(seekFractionToMs(frac))
                                            }
                                        }
                                    }
                                    .pointerInput(durationMs, exoPlayer.duration) {
                                        detectHorizontalDragGestures(
                                            onDragStart = { offset ->
                                                val maxDur = exoPlayer.duration.takeIf { it > 0L } ?: durationMs
                                                if (maxDur > 0L) {
                                                    val frac = (offset.x / timelineWidthPx.toFloat()).coerceIn(0f, 1f)
                                                    isScrubbingTimeline = true
                                                    scrubTargetPositionMs = seekFractionToMs(frac)
                                                    showControls = true
                                                }
                                            },
                                            onHorizontalDrag = { change, _ ->
                                                change.consume()
                                                val maxDur = exoPlayer.duration.takeIf { it > 0L } ?: durationMs
                                                if (maxDur > 0L) {
                                                    val frac = (change.position.x / timelineWidthPx.toFloat()).coerceIn(0f, 1f)
                                                    isScrubbingTimeline = true
                                                    scrubTargetPositionMs = seekFractionToMs(frac)
                                                    showControls = true
                                                }
                                            },
                                            onDragEnd = {
                                                if (isScrubbingTimeline) {
                                                    applyScrubPosition(scrubTargetPositionMs)
                                                }
                                            },
                                            onDragCancel = {
                                                isScrubbingTimeline = false
                                                scrubTargetPositionMs = currentPositionMs
                                            }
                                        )
                                    },
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(if (isTimelineFocused || isScrubbingTimeline) 9.dp else 6.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color.White.copy(alpha = 0.24f))
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(progressFraction)
                                            .fillMaxHeight()
                                            .background(AccentRed)
                                    )
                                }
                            }
                        }

                        // Botões de retrocesso, play/pause, avanço e confirmação da linha do tempo
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            WebplayFocusOutlinedButton(
                                text = "-10s",
                                icon = Icons.Default.FastRewind,
                                onClick = { seekImmediateBy(-10_000L) }
                            )
                            WebplayFocusButton(
                                text = if (isPlaying) "Pausar" else "Reproduzir",
                                icon = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                onClick = { exoPlayer.playWhenReady = !exoPlayer.playWhenReady },
                                modifier = Modifier.focusRequester(playPauseFocusRequester)
                            )
                            WebplayFocusOutlinedButton(
                                text = "+10s",
                                icon = Icons.Default.FastForward,
                                onClick = { seekImmediateBy(10_000L) }
                            )
                            if (isScrubbingTimeline) {
                                WebplayFocusButton(
                                    text = "Ir para ${formatPlayerTimeMs(scrubTargetPositionMs)}",
                                    icon = Icons.Default.PlayArrow,
                                    onClick = { applyScrubPosition(scrubTargetPositionMs) }
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showQualitySheet) {
            val qCount = availableQualitySources.size + 1
            val qRequesters = remember(qCount) { List(qCount) { FocusRequester() } }
            var focusedQIdx by remember(showQualitySheet) { mutableStateOf(0) }

            LaunchedEffect(showQualitySheet) {
                delay(80L)
                runCatching { qRequesters.firstOrNull()?.requestFocus() }
            }

            Dialog(
                onDismissRequest = { showQualitySheet = false },
                properties = DialogProperties(
                    usePlatformDefaultWidth = false,
                    decorFitsSystemWindows = false
                )
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) { detectTapGestures(onTap = { showQualitySheet = false }) }
                        .padding(end = 24.dp, top = 64.dp),
                    contentAlignment = Alignment.TopEnd
                ) {
                    Surface(
                        color = BgGraphite.copy(alpha = 0.96f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.5.dp, BorderSubtle),
                        shadowElevation = 14.dp,
                        modifier = Modifier
                            .widthIn(min = 240.dp, max = 320.dp)
                            .pointerInput(Unit) { detectTapGestures(onTap = {}) }
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.HighQuality,
                                        contentDescription = null,
                                        tint = AccentRed,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Qualidade",
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                                Text(
                                    text = "${availableQualitySources.size} opções",
                                    color = TextSecondary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            HorizontalDivider(color = BorderSubtle.copy(alpha = 0.7f))

                            availableQualitySources.forEachIndexed { idx, src ->
                                val isSelected = src.compositeId == currentSource.compositeId && src.streamUrl == currentSource.streamUrl
                                val label = buildString {
                                    append(src.serverName)
                                    if (src.qualityLabel.isNotBlank()) append(" • ").append(src.qualityLabel)
                                }
                                val selectQuality = {
                                    failedUrls = emptySet()
                                    failedCompositeIds = emptySet()
                                    failedServerIds = emptySet()
                                    isPlaybackExhausted = false
                                    sameUrlRetryCount = 0
                                    statusNotice = "Alternando para $label..."
                                    currentSource = src
                                    showQualitySheet = false
                                }
                                val itemInteraction = remember { MutableInteractionSource() }
                                val isItemFocused by itemInteraction.collectIsFocusedAsState()
                                val itemScale by animateFloatAsState(
                                    if (isItemFocused) 1.03f else 1f,
                                    tween(120),
                                    label = "qItemScale"
                                )

                                Surface(
                                    onClick = selectQuality,
                                    interactionSource = itemInteraction,
                                    color = when {
                                        isItemFocused -> AccentRed
                                        isSelected -> AccentRed.copy(alpha = 0.24f)
                                        else -> BgGraphiteLight.copy(alpha = 0.85f)
                                    },
                                    shape = RoundedCornerShape(9.dp),
                                    border = BorderStroke(
                                        width = if (isItemFocused) 2.dp else if (isSelected) 1.2.dp else 1.dp,
                                        color = when {
                                            isItemFocused -> Color.White
                                            isSelected -> AccentRed
                                            else -> BorderSubtle
                                        }
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .scale(itemScale)
                                        .focusRequester(qRequesters[idx])
                                        .onPreviewKeyEvent { keyEvent ->
                                            if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                            when (keyEvent.key) {
                                                Key.DirectionDown -> {
                                                    val next = (idx + 1).coerceAtMost(qCount - 1)
                                                    focusedQIdx = next
                                                    runCatching { qRequesters[next].requestFocus() }
                                                    true
                                                }
                                                Key.DirectionUp -> {
                                                    val prev = (idx - 1).coerceAtLeast(0)
                                                    focusedQIdx = prev
                                                    runCatching { qRequesters[prev].requestFocus() }
                                                    true
                                                }
                                                Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> {
                                                    if (keyEvent.nativeKeyEvent.repeatCount == 0) {
                                                        selectQuality()
                                                    }
                                                    true
                                                }
                                                else -> false
                                            }
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 11.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = label,
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = if (isSelected || isItemFocused) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (isSelected) {
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = "ATIVA",
                                                color = Color.White,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Black,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .background(if (isItemFocused) Color.Black.copy(alpha = 0.28f) else AccentRed)
                                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            val closeIdx = availableQualitySources.size
                            val closeInteraction = remember { MutableInteractionSource() }
                            val isCloseFocused by closeInteraction.collectIsFocusedAsState()

                            Surface(
                                onClick = { showQualitySheet = false },
                                interactionSource = closeInteraction,
                                color = if (isCloseFocused) AccentRed else BgGraphiteLight.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(9.dp),
                                border = BorderStroke(
                                    width = if (isCloseFocused) 2.dp else 1.dp,
                                    color = if (isCloseFocused) Color.White else BorderSubtle
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(qRequesters[closeIdx])
                                    .onPreviewKeyEvent { keyEvent ->
                                        if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                        when (keyEvent.key) {
                                            Key.DirectionUp -> {
                                                val prev = (closeIdx - 1).coerceAtLeast(0)
                                                focusedQIdx = prev
                                                runCatching { qRequesters[prev].requestFocus() }
                                                true
                                            }
                                            Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> {
                                                if (keyEvent.nativeKeyEvent.repeatCount == 0) {
                                                    showQualitySheet = false
                                                }
                                                true
                                            }
                                            else -> false
                                        }
                                    }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Fechar",
                                        color = if (isCloseFocused) Color.White else TextSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showAudioSheet) {
            val aCount = audioTracks.size + 1
            val aRequesters = remember(aCount) { List(aCount) { FocusRequester() } }
            var focusedAIdx by remember(showAudioSheet) { mutableStateOf(0) }

            LaunchedEffect(showAudioSheet) {
                delay(80L)
                runCatching { aRequesters.firstOrNull()?.requestFocus() }
            }

            Dialog(
                onDismissRequest = { showAudioSheet = false },
                properties = DialogProperties(
                    usePlatformDefaultWidth = false,
                    decorFitsSystemWindows = false
                )
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) { detectTapGestures(onTap = { showAudioSheet = false }) }
                        .padding(end = 24.dp, top = 64.dp),
                    contentAlignment = Alignment.TopEnd
                ) {
                    Surface(
                        color = BgGraphite.copy(alpha = 0.96f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.5.dp, BorderSubtle),
                        shadowElevation = 14.dp,
                        modifier = Modifier
                            .widthIn(min = 240.dp, max = 320.dp)
                            .pointerInput(Unit) { detectTapGestures(onTap = {}) }
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.VolumeUp,
                                    contentDescription = null,
                                    tint = AccentRed,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Áudio",
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }

                            HorizontalDivider(color = BorderSubtle.copy(alpha = 0.7f))

                            audioTracks.forEachIndexed { idx, (trackLabel, override) ->
                                val isSelected = selectedAudioLabel == trackLabel
                                val applyAudioTrack = {
                                    selectedAudioLabel = trackLabel
                                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                        .buildUpon()
                                        .setOverrideForType(override)
                                        .build()
                                    showAudioSheet = false
                                }
                                val itemInteraction = remember { MutableInteractionSource() }
                                val isItemFocused by itemInteraction.collectIsFocusedAsState()

                                Surface(
                                    onClick = applyAudioTrack,
                                    interactionSource = itemInteraction,
                                    color = when {
                                        isItemFocused -> AccentRed
                                        isSelected -> AccentRed.copy(alpha = 0.24f)
                                        else -> BgGraphiteLight.copy(alpha = 0.85f)
                                    },
                                    shape = RoundedCornerShape(9.dp),
                                    border = BorderStroke(
                                        width = if (isItemFocused) 2.dp else if (isSelected) 1.2.dp else 1.dp,
                                        color = when {
                                            isItemFocused -> Color.White
                                            isSelected -> AccentRed
                                            else -> BorderSubtle
                                        }
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(aRequesters[idx])
                                        .onPreviewKeyEvent { keyEvent ->
                                            if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                            when (keyEvent.key) {
                                                Key.DirectionDown -> {
                                                    val next = (idx + 1).coerceAtMost(aCount - 1)
                                                    focusedAIdx = next
                                                    runCatching { aRequesters[next].requestFocus() }
                                                    true
                                                }
                                                Key.DirectionUp -> {
                                                    val prev = (idx - 1).coerceAtLeast(0)
                                                    focusedAIdx = prev
                                                    runCatching { aRequesters[prev].requestFocus() }
                                                    true
                                                }
                                                Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> {
                                                    if (keyEvent.nativeKeyEvent.repeatCount == 0) {
                                                        applyAudioTrack()
                                                    }
                                                    true
                                                }
                                                else -> false
                                            }
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 11.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = trackLabel,
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = if (isSelected || isItemFocused) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (isSelected) {
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = "ATIVO",
                                                color = Color.White,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Black,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .background(if (isItemFocused) Color.Black.copy(alpha = 0.28f) else AccentRed)
                                                    .padding(horizontal = 5.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            val closeAudioIdx = audioTracks.size
                            val closeInteraction = remember { MutableInteractionSource() }
                            val isCloseFocused by closeInteraction.collectIsFocusedAsState()

                            Surface(
                                onClick = { showAudioSheet = false },
                                interactionSource = closeInteraction,
                                color = if (isCloseFocused) AccentRed else BgGraphiteLight.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(9.dp),
                                border = BorderStroke(
                                    width = if (isCloseFocused) 2.dp else 1.dp,
                                    color = if (isCloseFocused) Color.White else BorderSubtle
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(aRequesters[closeAudioIdx])
                                    .onPreviewKeyEvent { keyEvent ->
                                        if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                        when (keyEvent.key) {
                                            Key.DirectionUp -> {
                                                val prev = (closeAudioIdx - 1).coerceAtLeast(0)
                                                focusedAIdx = prev
                                                runCatching { aRequesters[prev].requestFocus() }
                                                true
                                            }
                                            Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> {
                                                if (keyEvent.nativeKeyEvent.repeatCount == 0) {
                                                    showAudioSheet = false
                                                }
                                                true
                                            }
                                            else -> false
                                        }
                                    }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Fechar",
                                        color = if (isCloseFocused) Color.White else TextSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showOptionsSheet && !isInPipMode) {
            val aspectOptions = listOf(
                AspectRatioFrameLayout.RESIZE_MODE_FIT to "Ajustar",
                AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "Zoom",
                AspectRatioFrameLayout.RESIZE_MODE_FILL to "Esticar"
            )
            val speedOptions = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
            val firstOptFocusRequester = remember { FocusRequester() }

            LaunchedEffect(showOptionsSheet) {
                delay(80L)
                runCatching { firstOptFocusRequester.requestFocus() }
            }

            Dialog(
                onDismissRequest = { showOptionsSheet = false },
                properties = DialogProperties(
                    usePlatformDefaultWidth = false,
                    decorFitsSystemWindows = false
                )
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) { detectTapGestures(onTap = { showOptionsSheet = false }) }
                        .padding(end = 24.dp, top = 56.dp, bottom = 24.dp),
                    contentAlignment = Alignment.TopEnd
                ) {
                    Surface(
                        color = BgGraphite.copy(alpha = 0.97f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.5.dp, BorderSubtle),
                        shadowElevation = 16.dp,
                        modifier = Modifier
                            .widthIn(min = 290.dp, max = 380.dp)
                            .pointerInput(Unit) { detectTapGestures(onTap = {}) }
                    ) {
                        Column(
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = null,
                                    tint = AccentRed,
                                    modifier = Modifier.size(17.dp)
                                )
                                Text(
                                    text = "Opções de Reprodução",
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }

                            HorizontalDivider(color = BorderSubtle.copy(alpha = 0.7f))

                            // 1. Proporção de tela
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.AspectRatio, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(15.dp))
                                Text("Proporção de tela", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                aspectOptions.forEachIndexed { idx, (mode, label) ->
                                    PlayerOptionPill(
                                        label = label,
                                        selected = selectedResizeMode == mode,
                                        onClick = {
                                            selectedResizeMode = mode
                                            playerPrefs.edit().putInt("resize_mode", mode).apply()
                                            statusNotice = "Proporção: $label"
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .then(if (idx == 0) Modifier.focusRequester(firstOptFocusRequester) else Modifier)
                                    )
                                }
                            }

                            // 2. Legendas (C.TRACK_TYPE_TEXT)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.ClosedCaption, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(15.dp))
                                Text("Legendas", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                PlayerOptionPill(
                                    label = "Desativada",
                                    selected = selectedSubtitleLabel == "Desativada",
                                    onClick = {
                                        selectedSubtitleLabel = "Desativada"
                                        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                            .buildUpon()
                                            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                            .build()
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (subtitleTracks.isEmpty()) {
                                    Text(
                                        text = "Nenhuma faixa de legenda detectada neste vídeo.",
                                        color = TextSecondary.copy(alpha = 0.78f),
                                        fontSize = 11.sp
                                    )
                                } else {
                                    subtitleTracks.forEach { (subLabel, subOverride) ->
                                        PlayerOptionPill(
                                            label = subLabel,
                                            selected = selectedSubtitleLabel == subLabel,
                                            onClick = {
                                                selectedSubtitleLabel = subLabel
                                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                                    .buildUpon()
                                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                                    .setOverrideForType(subOverride)
                                                    .build()
                                                statusNotice = "Legenda: $subLabel"
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }

                            // 3. Velocidade de reprodução (apenas VOD)
                            if (!isLiveChannel) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Default.Speed, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(15.dp))
                                    Text("Velocidade", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    speedOptions.forEach { spd ->
                                        val spdLabel = if (spd == 1.0f) "1x" else "${spd}x"
                                        PlayerOptionPill(
                                            label = spdLabel,
                                            selected = playbackSpeed == spd,
                                            onClick = {
                                                playbackSpeed = spd
                                                statusNotice = "Velocidade: $spdLabel"
                                            },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }

                            // 4. Decodificador de vídeo (Hardware vs Software)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.Memory, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(15.dp))
                                Text("Decodificador de vídeo", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                PlayerOptionPill(
                                    label = "Hardware",
                                    selected = !preferSoftwareDecoder,
                                    onClick = {
                                        if (preferSoftwareDecoder) {
                                            val curPos = exoPlayer.currentPosition.coerceAtLeast(lastPositionMs)
                                            if (!isLiveChannel && curPos > 0L) lastPositionMs = curPos
                                            preferSoftwareDecoder = false
                                            playerPrefs.edit().putBoolean("prefer_software_decoder", false).apply()
                                            statusNotice = "Decodificador: Hardware (Padrão)"
                                            showOptionsSheet = false
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                PlayerOptionPill(
                                    label = "Software",
                                    selected = preferSoftwareDecoder,
                                    onClick = {
                                        if (!preferSoftwareDecoder) {
                                            val curPos = exoPlayer.currentPosition.coerceAtLeast(lastPositionMs)
                                            if (!isLiveChannel && curPos > 0L) lastPositionMs = curPos
                                            preferSoftwareDecoder = true
                                            playerPrefs.edit().putBoolean("prefer_software_decoder", true).apply()
                                            statusNotice = "Decodificador: Software (Compatibilidade)"
                                            showOptionsSheet = false
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            // Bloqueio individual do canal atual (PIN parental)
                            if (isLiveChannel) {
                                val isIndividuallyLocked = viewModel.isChannelIndividuallyLocked(mediaItem)
                                PlayerOptionPill(
                                    label = if (isIndividuallyLocked) "Desbloquear este canal" else "Bloquear este canal (PIN)",
                                    selected = isIndividuallyLocked,
                                    onClick = {
                                        val nowLocked = viewModel.toggleChannelLock(mediaItem)
                                        statusNotice = if (nowLocked) {
                                            "Canal bloqueado com PIN parental"
                                        } else {
                                            "Bloqueio individual removido deste canal"
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            // Atalho rápido para seleção de áudio se disponível
                            if (audioTracks.isNotEmpty()) {
                                PlayerOptionPill(
                                    label = "Faixa de áudio: $selectedAudioLabel",
                                    selected = false,
                                    onClick = {
                                        showOptionsSheet = false
                                        showAudioSheet = true
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            HorizontalDivider(color = BorderSubtle.copy(alpha = 0.5f))

                            PlayerOptionPill(
                                label = "Fechar",
                                selected = false,
                                onClick = { showOptionsSheet = false },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }

        if (showEpgOverlay && isLiveChannel) {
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


@Composable
private fun PlayerOptionPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isFocused) 1.04f else 1f,
        animationSpec = tween(120),
        label = "playerOptScale"
    )

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        color = when {
            isFocused -> AccentRed
            selected -> AccentRed.copy(alpha = 0.28f)
            else -> BgGraphiteLight.copy(alpha = 0.82f)
        },
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(
            width = if (isFocused) 2.dp else if (selected) 1.4.dp else 1.dp,
            color = when {
                isFocused -> Color.White
                selected -> AccentRed
                else -> BorderSubtle
            }
        ),
        modifier = modifier
            .scale(scale)
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyDown &&
                    (keyEvent.key == Key.Enter || keyEvent.key == Key.DirectionCenter || keyEvent.key == Key.NumPadEnter)
                ) {
                    if (keyEvent.nativeKeyEvent.repeatCount == 0) {
                        onClick()
                    }
                    true
                } else {
                    false
                }
            }
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = if (selected || isFocused) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
