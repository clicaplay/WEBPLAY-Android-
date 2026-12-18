package com.clica.webplay.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.clica.webplay.data.util.DevicePerformanceProfile
import coil.request.ImageRequest
import com.clica.webplay.data.local.*
import com.clica.webplay.data.remote.EpgTestResult
import com.clica.webplay.data.repository.EpgRepository
import com.clica.webplay.data.repository.EpgSyncUiState
import com.clica.webplay.ui.theme.*
import com.clica.webplay.ui.viewmodel.WebplayMainViewModel
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private val EpgBgDeep = WebplayBgDeep
private val EpgBgSurface = WebplayBgSurface
private val EpgBgElevated = WebplayBgElevated
private val EpgAccentRed = WebplayAccentRed
private val EpgTextSecondary = WebplayTextSecondary
private val EpgBorder = WebplayBorderSubtle
private val EpgOnline = WebplayStatusOnline
private val EpgOffline = WebplayStatusOffline

@Composable
private fun EpgFocusActionButton(
    text: String,
    isPrimary: Boolean,
    primaryColor: Color = EpgAccentRed,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused && enabled) 1.06f else 1f, tween(130), label = "epgBtnScale")

    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        color = when {
            !enabled -> EpgBgElevated.copy(alpha = 0.5f)
            isFocused -> primaryColor
            isPrimary -> primaryColor
            else -> EpgBgElevated
        },
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(
            width = if (isFocused) 2.5.dp else 1.dp,
            color = when {
                !enabled -> EpgBorder.copy(alpha = 0.4f)
                isFocused -> Color.White
                isPrimary -> primaryColor
                else -> EpgBorder
            }
        ),
        modifier = modifier.scale(scale)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(4.dp))
            }
            Text(
                text = text,
                color = if (enabled) Color.White else EpgTextSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun EpgFocusIconButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.12f else 1f, tween(130), label = "epgIconScale")

    IconButton(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = modifier
            .size(34.dp)
            .scale(scale)
            .background(
                if (isFocused) EpgAccentRed else Color.Transparent,
                CircleShape
            )
            .border(
                width = if (isFocused) 2.dp else 0.dp,
                color = if (isFocused) Color.White else Color.Transparent,
                shape = CircleShape
            )
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (isFocused) Color.White else tint,
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * Tela completa "GUIA TV" (EPG) com lista vertical de canais e grade horizontal por horário.
 * - Linha vertical vermelha indicando o horário atual.
 * - Programa atual destacado + próximos programas.
 * - Navegação entre dias disponíveis no XMLTV e faixas de horário.
 * - Reutilizável tanto na aba principal quanto como overlay dentro do Player sem pausar o vídeo.
 */
@Composable
fun EpgGuideScreen(
    viewModel: WebplayMainViewModel,
    servers: List<ServerEntity>,
    selectedServerId: Long?,
    isOverlayMode: Boolean = false,
    onSelectServer: (Long?) -> Unit,
    onPlayChannel: (MediaItemEntity) -> Unit,
    onBack: () -> Unit
) {
    val homeState by viewModel.uiState.collectAsState()
    val parentalState by viewModel.parentalState.collectAsState()
    val epgSyncState by viewModel.epgSyncState.collectAsState()

    var selectedDayOffset by remember { mutableStateOf(0) }
    var availableDays by remember { mutableStateOf(3) }
    var windowStartMs by remember { mutableStateOf(floorToHalfHour(System.currentTimeMillis())) }
    var nowMs by remember { mutableStateOf(System.currentTimeMillis()) }

    val listState = rememberLazyListState()
    var channels by remember { mutableStateOf<List<MediaItemEntity>>(emptyList()) }
    var programsByChannel by remember { mutableStateOf<Map<String, List<EpgProgramEntity>>>(emptyMap()) }
    var nextOffset by remember { mutableStateOf(0) }
    var loadGeneration by remember { mutableStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var hasMore by remember { mutableStateOf(true) }
    val pageSize = 50
    var selectedProgramDetail by remember { mutableStateOf<Pair<MediaItemEntity, EpgProgramEntity>?>(null) }

    // Janela visível horizontal de 4 horas (8 blocos de 30 minutos)
    val windowDurationMs = 4L * 3600_000L
    val windowEndMs = windowStartMs + windowDurationMs
    val timelineScrollState = rememberScrollState()
    val halfHourWidthDp = 128.dp
    val totalTimelineWidthDp = halfHourWidthDp * 8

    // Atualiza o relógio local a cada 30 segundos para mover a linha do tempo e destacar o programa atual
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    LaunchedEffect(epgSyncState.isSyncing) {
        availableDays = viewModel.getAvailableGuideDays().coerceAtLeast(1)
    }

    suspend fun loadChannelsAndPrograms(reset: Boolean) {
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
                category = null,
                offset = offset,
                limit = pageSize
            )
            if (myGen != loadGeneration) return
            val merged = if (reset) {
                page.distinctBy { it.logicalChannelKey.ifBlank { it.compositeId } }
            } else {
                (channels + page).distinctBy { it.logicalChannelKey.ifBlank { it.compositeId } }
            }
            channels = merged
            nextOffset = offset + page.size
            hasMore = page.size >= pageSize
            val targetForProgs = if (reset) merged else page
            val newProgs = if (targetForProgs.isNotEmpty()) {
                viewModel.loadGuideProgramsForChannels(
                    channels = targetForProgs,
                    windowStartMs = windowStartMs,
                    windowEndMs = windowEndMs
                )
            } else {
                emptyMap()
            }
            if (myGen != loadGeneration) return
            programsByChannel = if (reset) newProgs else (programsByChannel + newProgs)
        } finally {
            if (myGen == loadGeneration) {
                isLoading = false
            }
        }
    }

    var hasLoadedOnce by remember { mutableStateOf(false) }
    LaunchedEffect(selectedServerId, parentalState.isLocked) {
        channels = emptyList()
        programsByChannel = emptyMap()
        nextOffset = 0
        hasMore = true
        isLoading = true
        loadChannelsAndPrograms(reset = true)
        hasLoadedOnce = true
        if (channels.isNotEmpty() && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) {
            runCatching { listState.scrollToItem(0) }
        }
    }

    LaunchedEffect(homeState.totalCatalogCount) {
        if (hasLoadedOnce && channels.isEmpty() && !isLoading && homeState.totalCatalogCount > 0) {
            loadChannelsAndPrograms(reset = true)
        }
    }

    val shouldLoadMore by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val totalItems = layoutInfo.totalItemsCount
            totalItems > 0 && lastVisibleIndex >= totalItems - 10 && hasMore && !isLoading
        }
    }
    LaunchedEffect(shouldLoadMore, nextOffset, selectedServerId) {
        if (shouldLoadMore) {
            loadChannelsAndPrograms(reset = false)
        }
    }

    LaunchedEffect(windowStartMs, epgSyncState.isSyncing) {
        if (channels.isNotEmpty()) {
            programsByChannel = viewModel.loadGuideProgramsForChannels(
                channels = channels,
                windowStartMs = windowStartMs,
                windowEndMs = windowEndMs
            )
        }
    }

    val containerBg = if (isOverlayMode) EpgBgDeep.copy(alpha = 0.92f) else EpgBgDeep

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(containerBg)
    ) {
        // Cabeçalho do Guia TV
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(EpgBgSurface)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                EpgFocusIconButton(
                    icon = if (isOverlayMode) Icons.Default.Close else Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Voltar",
                    tint = Color.White,
                    onClick = onBack
                )
                Spacer(Modifier.width(6.dp))
                Column {
                    Text(
                        text = if (isOverlayMode) "GUIA TV (AO VIVO)" else "GUIA DE PROGRAMAÇÃO",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Black
                    )
                    Text(
                        text = formatDayFullLabel(windowStartMs) + " • Horário local",
                        color = EpgTextSecondary,
                        fontSize = 11.sp
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                EpgFocusActionButton(
                    text = if (epgSyncState.isSyncing) "Atualizando..." else "Atualizar EPG",
                    isPrimary = false,
                    icon = Icons.Default.Refresh,
                    enabled = !epgSyncState.isSyncing,
                    onClick = { viewModel.syncAllEpgSources() }
                )
            }
        }

        // Filtro por servidor (quando houver mais de 1)
        if (servers.count { it.isActive } > 1) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    EpgPillButton(
                        text = "Todos Servidores",
                        selected = selectedServerId == null,
                        onClick = { onSelectServer(null) }
                    )
                }
                items(servers.filter { it.isActive }) { srv ->
                    EpgPillButton(
                        text = srv.customName,
                        selected = selectedServerId == srv.id,
                        onClick = { onSelectServer(srv.id) }
                    )
                }
            }
        }

        // Navegação por dias + faixas de horário
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                items((0 until availableDays).toList()) { dayOffset ->
                    val label = when (dayOffset) {
                        0 -> "Hoje"
                        1 -> "Amanhã"
                        else -> formatShortDayOffset(dayOffset)
                    }
                    EpgPillButton(
                        text = label,
                        selected = selectedDayOffset == dayOffset,
                        onClick = {
                            selectedDayOffset = dayOffset
                            windowStartMs = if (dayOffset == 0) {
                                floorToHalfHour(System.currentTimeMillis())
                            } else {
                                startOfDayPlusHours(dayOffset, 8)
                            }
                        }
                    )
                }
            }

            Spacer(Modifier.width(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                EpgPillButton(
                    text = "-2h",
                    selected = false,
                    onClick = { windowStartMs -= 2L * 3600_000L }
                )
                EpgPillButton(
                    text = "Agora",
                    selected = selectedDayOffset == 0 && nowMs in windowStartMs..windowEndMs,
                    onClick = {
                        selectedDayOffset = 0
                        windowStartMs = floorToHalfHour(System.currentTimeMillis())
                    }
                )
                EpgPillButton(
                    text = "+2h",
                    selected = false,
                    onClick = { windowStartMs += 2L * 3600_000L }
                )
            }
        }

        // Régua de horários (sincronizada horizontalmente com as linhas de canais)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(EpgBgSurface)
                .border(BorderStroke(0.5.dp, EpgBorder))
        ) {
            Box(
                modifier = Modifier
                    .width(136.dp)
                    .height(34.dp)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = "CANAL",
                    color = EpgTextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(timelineScrollState)
            ) {
                Row(modifier = Modifier.width(totalTimelineWidthDp)) {
                    for (slot in 0 until 8) {
                        val slotMs = windowStartMs + slot * 30L * 60_000L
                        Box(
                            modifier = Modifier
                                .width(halfHourWidthDp)
                                .height(34.dp)
                                .border(BorderStroke(0.5.dp, EpgBorder.copy(alpha = 0.5f)))
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text(
                                text = EpgRepository.formatTimeLocal(slotMs),
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // Lista vertical de canais + timeline horizontal
        if (channels.isEmpty() && !isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Nenhum canal ao vivo encontrado.", color = EpgTextSecondary)
            }
        } else {
            val nowFraction = if (nowMs in windowStartMs..windowEndMs) {
                ((nowMs - windowStartMs).toFloat() / windowDurationMs.toFloat()).coerceIn(0f, 1f)
            } else null

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                itemsIndexed(channels, key = { _, ch -> "epg_${ch.compositeId}" }) { _, channel ->

                    val channelPrograms = programsByChannel[channel.compositeId].orEmpty()
                    EpgChannelTimelineRow(
                        channel = channel,
                        programs = channelPrograms,
                        windowStartMs = windowStartMs,
                        windowEndMs = windowEndMs,
                        nowMs = nowMs,
                        nowFraction = nowFraction,
                        timelineScrollState = timelineScrollState,
                        totalTimelineWidthDp = totalTimelineWidthDp,
                        onChannelClick = { onPlayChannel(channel) },
                        onProgramClick = { prog -> selectedProgramDetail = channel to prog }
                    )
                }

                if (isLoading) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = EpgAccentRed, modifier = Modifier.size(26.dp))
                        }
                    }
                }
            }
        }
    }

    // Modal de detalhes do programa selecionado no Guia TV
    if (selectedProgramDetail != null) {
        val (ch, prog) = selectedProgramDetail!!
        val isNow = nowMs in prog.startTimeMs until prog.endTimeMs
        AlertDialog(
            onDismissRequest = { selectedProgramDetail = null },
            containerColor = EpgBgSurface,
            title = {
                Column {
                    Text(
                        text = prog.title,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${ch.logicalChannelName.ifBlank { ch.title }} • ${EpgRepository.formatTimeLocal(prog.startTimeMs)} - ${EpgRepository.formatTimeLocal(prog.endTimeMs)}" +
                            if (isNow) " • NO AR AGORA" else "",
                        color = if (isNow) EpgAccentRed else EpgTextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!prog.category.isNullOrBlank()) {
                        Surface(
                            color = EpgBgElevated,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(1.dp, EpgBorder)
                        ) {
                            Text(
                                text = prog.category,
                                color = Color.White,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    Text(
                        text = prog.description?.takeIf { it.isNotBlank() }
                            ?: "Sem descrição adicional informada pela fonte EPG.",
                        color = EpgTextSecondary,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                }
            },
            confirmButton = {
                EpgFocusActionButton(
                    text = "Assistir Canal",
                    isPrimary = true,
                    icon = Icons.Default.PlayArrow,
                    onClick = {
                        selectedProgramDetail = null
                        onPlayChannel(ch)
                    }
                )
            },
            dismissButton = {
                EpgFocusActionButton(
                    text = "Fechar",
                    isPrimary = false,
                    onClick = { selectedProgramDetail = null }
                )
            }
        )
    }
}

@Composable
private fun EpgChannelTimelineRow(
    channel: MediaItemEntity,
    programs: List<EpgProgramEntity>,
    windowStartMs: Long,
    windowEndMs: Long,
    nowMs: Long,
    nowFraction: Float?,
    timelineScrollState: androidx.compose.foundation.ScrollState,
    totalTimelineWidthDp: androidx.compose.ui.unit.Dp,
    onChannelClick: () -> Unit,
    onProgramClick: (EpgProgramEntity) -> Unit
) {
    val context = LocalContext.current
    val chInteraction = remember { MutableInteractionSource() }
    val chFocused by chInteraction.collectIsFocusedAsState()
    val displayName = channel.logicalChannelName.ifBlank { channel.title }
    val rowHeight = 64.dp
    val totalWindowMs = (windowEndMs - windowStartMs).coerceAtLeast(1L)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(rowHeight)
            .border(BorderStroke(0.5.dp, EpgBorder.copy(alpha = 0.6f)))
    ) {
        // Coluna fixa do canal (logo + nome)
        Row(
            modifier = Modifier
                .width(136.dp)
                .fillMaxHeight()
                .background(if (chFocused) EpgAccentRed.copy(alpha = 0.28f) else EpgBgSurface)
                .border(
                    width = if (chFocused) 2.dp else 0.5.dp,
                    color = if (chFocused) Color.White else EpgBorder
                )
                .clickable(interactionSource = chInteraction, indication = null, onClick = onChannelClick)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(EpgBgElevated),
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
                        modifier = Modifier.fillMaxSize().padding(3.dp)
                    )
                } else {
                    Icon(Icons.Default.LiveTv, contentDescription = null, tint = EpgAccentRed, modifier = Modifier.size(18.dp))
                }
            }
            Text(
                text = displayName,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }

        // Grade horizontal de programas
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .horizontalScroll(timelineScrollState)
        ) {
            Box(
                modifier = Modifier
                    .width(totalTimelineWidthDp)
                    .fillMaxHeight()
                    .background(EpgBgDeep)
            ) {
                if (programs.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(onClick = onChannelClick)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = "Programação indisponível",
                            color = EpgTextSecondary.copy(alpha = 0.7f),
                            fontSize = 12.sp
                        )
                    }
                } else {
                    programs.forEach { prog ->
                        val clampedStart = prog.startTimeMs.coerceIn(windowStartMs, windowEndMs)
                        val clampedEnd = prog.endTimeMs.coerceIn(windowStartMs, windowEndMs)
                        if (clampedEnd > clampedStart) {
                            val startFrac = (clampedStart - windowStartMs).toFloat() / totalWindowMs.toFloat()
                            val widthFrac = (clampedEnd - clampedStart).toFloat() / totalWindowMs.toFloat()
                            val offsetX = totalTimelineWidthDp * startFrac
                            val blockWidth = (totalTimelineWidthDp * widthFrac).coerceAtLeast(42.dp)
                            val isCurrent = nowMs in prog.startTimeMs until prog.endTimeMs

                            val pInteraction = remember { MutableInteractionSource() }
                            val pFocused by pInteraction.collectIsFocusedAsState()

                            Box(
                                modifier = Modifier
                                    .offset(x = offsetX)
                                    .width(blockWidth)
                                    .fillMaxHeight()
                                    .padding(horizontal = 1.dp, vertical = 3.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(
                                        when {
                                            pFocused -> EpgAccentRed.copy(alpha = 0.42f)
                                            isCurrent -> EpgAccentRed.copy(alpha = 0.22f)
                                            else -> EpgBgElevated
                                        }
                                    )
                                    .border(
                                        width = if (pFocused) 2.dp else if (isCurrent) 1.5.dp else 0.7.dp,
                                        color = when {
                                            pFocused -> Color.White
                                            isCurrent -> EpgAccentRed
                                            else -> EpgBorder
                                        },
                                        shape = RoundedCornerShape(6.dp)
                                    )
                                    .clickable(interactionSource = pInteraction, indication = null) {
                                        onProgramClick(prog)
                                    }
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.Center, modifier = Modifier.fillMaxSize()) {
                                    Text(
                                        text = prog.title,
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${EpgRepository.formatTimeLocal(prog.startTimeMs)} - ${EpgRepository.formatTimeLocal(prog.endTimeMs)}",
                                        color = if (isCurrent) Color.White.copy(alpha = 0.9f) else EpgTextSecondary,
                                        fontSize = 10.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                // Linha vertical vermelha indicadora do horário atual
                if (nowFraction != null) {
                    Box(
                        modifier = Modifier
                            .offset(x = totalTimelineWidthDp * nowFraction)
                            .width(2.dp)
                            .fillMaxHeight()
                            .background(EpgAccentRed)
                    )
                }
            }
        }
    }
}

/**
 * Seção de Configurações de EPG integrada à tela de Servidores / Configurações.
 */
@Composable
fun EpgSettingsSection(
    epgSources: List<EpgSourceEntity>,
    epgSyncState: EpgSyncUiState,
    epgTestResult: EpgTestResult?,
    servers: List<ServerEntity>,
    epgFrequency: EpgSyncFrequency,
    nextEpgSyncTimestamp: Long?,
    onSelectEpgFrequency: (EpgSyncFrequency) -> Unit,
    onSaveSource: (Long, String, String, Long?) -> Unit,
    onDeleteSource: (Long) -> Unit,
    onSyncSource: (Long) -> Unit,
    onSyncAllEpg: () -> Unit,
    onTestUrl: (String) -> Unit,
    onClearTestResult: () -> Unit,
    onAddAutoServerEpg: (ServerEntity) -> Unit
) {
    var showFormDialog by remember { mutableStateOf(false) }
    var editingSource by remember { mutableStateOf<EpgSourceEntity?>(null) }
    var sourceToDelete by remember { mutableStateOf<EpgSourceEntity?>(null) }

    val serverNameMap = remember(servers) { servers.associate { it.id to it.customName } }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        color = EpgBgSurface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, EpgBorder)
    ) {
        val isCompactScreen = LocalConfiguration.current.screenWidthDp < 540
        Column(modifier = Modifier.padding(14.dp)) {
            val headerTitle: @Composable (Modifier) -> Unit = { titleMod ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = titleMod
                ) {
                    Icon(
                        imageVector = Icons.Default.CalendarMonth,
                        contentDescription = null,
                        tint = EpgAccentRed,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "EPG — Guia de Programação",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${epgSources.size} fonte(s) XMLTV (.xml / .xml.gz)",
                            color = EpgTextSecondary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            val headerActions: @Composable () -> Unit = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EpgFocusActionButton(
                        text = if (epgSyncState.isSyncing) "Atualizando..." else "Atualizar EPG",
                        isPrimary = false,
                        enabled = !epgSyncState.isSyncing && epgSources.isNotEmpty(),
                        onClick = onSyncAllEpg
                    )
                    EpgFocusActionButton(
                        text = "Nova URL",
                        isPrimary = true,
                        icon = Icons.Default.Add,
                        onClick = {
                            editingSource = null
                            onClearTestResult()
                            showFormDialog = true
                        }
                    )
                }
            }

            if (isCompactScreen) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    headerTitle(Modifier.fillMaxWidth())
                    headerActions()
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    headerTitle(Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    headerActions()
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                text = "Atualização automática do EPG em segundo plano:",
                color = EpgTextSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(EpgSyncFrequency.entries, key = { it.key }) { freq ->
                    EpgPillButton(
                        text = freq.label,
                        selected = epgFrequency == freq,
                        onClick = { onSelectEpgFrequency(freq) }
                    )
                }
            }
            Spacer(Modifier.height(5.dp))
            Text(
                text = if (epgFrequency == EpgSyncFrequency.MANUAL) {
                    "Próxima atualização automática do EPG: Desativada"
                } else {
                    "Próxima atualização automática do EPG: ${CatalogSyncManager.formatTimestamp(nextEpgSyncTimestamp)}"
                },
                color = EpgTextSecondary,
                fontSize = 11.sp
            )

            if (epgSyncState.isSyncing) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    color = EpgAccentRed,
                    trackColor = EpgBgElevated,
                    modifier = Modifier.fillMaxWidth().height(3.5.dp).clip(RoundedCornerShape(2.dp))
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = epgSyncState.stageMessage,
                    color = Color.White,
                    fontSize = 11.sp
                )
            } else if (!epgSyncState.lastError.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Último erro EPG: ${epgSyncState.lastError}",
                    color = EpgOffline,
                    fontSize = 11.sp
                )
            }

            // Botões rápidos para ativar o EPG nativo (xmltv.php) de servidores Xtream ainda sem EPG automático
            val serversWithoutAutoEpg = remember(servers, epgSources) {
                servers.filter { srv ->
                    srv.isActive &&
                        srv.username.isNotBlank() &&
                        srv.password.isNotBlank() &&
                        epgSources.none { it.serverId == srv.id && it.isAutoServerEpg }
                }
            }
            if (serversWithoutAutoEpg.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(serversWithoutAutoEpg, key = { "auto_epg_${it.id}" }) { srv ->
                        EpgFocusActionButton(
                            text = "Usar EPG do servidor ${srv.customName}",
                            isPrimary = false,
                            icon = Icons.Default.AutoFixHigh,
                            onClick = { onAddAutoServerEpg(srv) }
                        )
                    }
                }
            }

            if (epgSources.isEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Nenhuma fonte EPG cadastrada. Adicione uma URL XMLTV (.xml ou .xml.gz) ou ative o EPG automático do seu servidor.",
                    color = EpgTextSecondary,
                    fontSize = 12.sp
                )
            } else {
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    epgSources.forEach { src ->
                        val scopeLabel = if (src.serverId == null) {
                            "Global (todos servidores)"
                        } else {
                            "Servidor: ${serverNameMap[src.serverId] ?: "#${src.serverId}"}"
                        }
                        val statusColor = when (src.lastStatus) {
                            "OK" -> EpgOnline
                            "SYNCING" -> WebplayStatusWarning
                            "ERROR" -> EpgOffline
                            else -> EpgTextSecondary
                        }

                        Surface(
                            color = EpgBgElevated,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, EpgBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .background(statusColor, CircleShape)
                                        )
                                        Text(
                                            text = src.name,
                                            color = Color.White,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = scopeLabel,
                                        color = EpgTextSecondary,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }

                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = src.url,
                                    color = EpgTextSecondary,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Última atualização: ${CatalogSyncManager.formatTimestamp(src.lastUpdatedAt.takeIf { it > 0L })} • ${src.lastMessage}",
                                    color = statusColor,
                                    fontSize = 11.sp
                                )

                                Spacer(Modifier.height(8.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    EpgFocusActionButton(
                                        text = "Atualizar",
                                        isPrimary = false,
                                        onClick = { onSyncSource(src.id) }
                                    )
                                    EpgFocusActionButton(
                                        text = "Editar",
                                        isPrimary = false,
                                        onClick = {
                                            editingSource = src
                                            onClearTestResult()
                                            showFormDialog = true
                                        }
                                    )
                                    EpgFocusIconButton(
                                        icon = Icons.Default.Delete,
                                        contentDescription = "Excluir EPG",
                                        tint = EpgOffline,
                                        onClick = { sourceToDelete = src }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFormDialog) {
        EpgSourceFormDialog(
            initialSource = editingSource,
            servers = servers,
            testResult = epgTestResult,
            onTestUrl = onTestUrl,
            onDismiss = {
                showFormDialog = false
                editingSource = null
                onClearTestResult()
            },
            onSave = { name, url, srvId ->
                onSaveSource(editingSource?.id ?: 0L, name, url, srvId)
                showFormDialog = false
                editingSource = null
                onClearTestResult()
            }
        )
    }

    if (sourceToDelete != null) {
        val target = sourceToDelete!!
        AlertDialog(
            onDismissRequest = { sourceToDelete = null },
            containerColor = EpgBgSurface,
            title = { Text("Remover fonte EPG?", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Deseja excluir \"${target.name}\" e toda a programação armazenada por ela?",
                    color = EpgTextSecondary
                )
            },
            confirmButton = {
                EpgFocusActionButton(
                    text = "Excluir",
                    isPrimary = true,
                    primaryColor = EpgOffline,
                    onClick = {
                        onDeleteSource(target.id)
                        sourceToDelete = null
                    }
                )
            },
            dismissButton = {
                EpgFocusActionButton(
                    text = "Cancelar",
                    isPrimary = false,
                    onClick = { sourceToDelete = null }
                )
            }
        )
    }
}

@Composable
private fun EpgSourceFormDialog(
    initialSource: EpgSourceEntity?,
    servers: List<ServerEntity>,
    testResult: EpgTestResult?,
    onTestUrl: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: (String, String, Long?) -> Unit
) {
    var name by remember(initialSource) { mutableStateOf(initialSource?.name ?: "") }
    var url by remember(initialSource) { mutableStateOf(initialSource?.url ?: "") }
    var selectedServerId by remember(initialSource) { mutableStateOf(initialSource?.serverId) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = EpgBgSurface,
        title = {
            Text(
                text = if (initialSource != null) "Editar Fonte EPG" else "Nova Fonte EPG (XMLTV)",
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
                    label = { Text("Nome da fonte EPG", color = EpgTextSecondary) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = EpgAccentRed,
                        unfocusedBorderColor = EpgBorder,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    )
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it; errorMsg = null },
                    singleLine = true,
                    label = { Text("URL XMLTV (.xml ou .xml.gz)", color = EpgTextSecondary) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = EpgAccentRed,
                        unfocusedBorderColor = EpgBorder,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White
                    )
                )

                Text(
                    text = "Associar fonte EPG a:",
                    color = EpgTextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    EpgPillButton(
                        text = "Global (todos)",
                        selected = selectedServerId == null,
                        onClick = { selectedServerId = null }
                    )
                    servers.forEach { srv ->
                        EpgPillButton(
                            text = srv.customName,
                            selected = selectedServerId == srv.id,
                            onClick = { selectedServerId = srv.id }
                        )
                    }
                }

                EpgFocusActionButton(
                    text = "Testar Conexão XMLTV",
                    isPrimary = false,
                    icon = Icons.Default.WifiTethering,
                    enabled = url.isNotBlank(),
                    onClick = { onTestUrl(url.trim()) },
                    modifier = Modifier.fillMaxWidth()
                )

                if (testResult != null) {
                    Text(
                        text = testResult.message,
                        color = if (testResult.success) EpgOnline else EpgOffline,
                        fontSize = 12.sp
                    )
                }
                if (errorMsg != null) {
                    Text(errorMsg!!, color = EpgOffline, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            EpgFocusActionButton(
                text = "Salvar e Atualizar",
                isPrimary = true,
                onClick = {
                    if (name.isBlank() || url.isBlank()) {
                        errorMsg = "Informe o nome e a URL XMLTV."
                    } else {
                        onSave(name.trim(), url.trim(), selectedServerId)
                    }
                }
            )
        },
        dismissButton = {
            EpgFocusActionButton(
                text = "Cancelar",
                isPrimary = false,
                onClick = onDismiss
            )
        }
    )
}

@Composable
private fun EpgPillButton(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.06f else 1f, tween(130), label = "epgPillScale")
    Surface(
        modifier = Modifier
            .scale(scale)
            .clip(RoundedCornerShape(18.dp))
            .border(
                width = if (isFocused) 2.5.dp else 1.dp,
                color = when {
                    isFocused -> Color.White
                    selected -> EpgAccentRed
                    else -> EpgBorder
                },
                shape = RoundedCornerShape(18.dp)
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        color = when {
            isFocused -> EpgAccentRed
            selected -> EpgAccentRed
            else -> EpgBgElevated
        },
        shape = RoundedCornerShape(18.dp)
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = if (selected || isFocused) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

private fun floorToHalfHour(epochMs: Long): Long {
    val halfHour = 30L * 60_000L
    return (epochMs / halfHour) * halfHour
}

private fun startOfDayPlusHours(dayOffset: Int, hourOfDay: Int): Long {
    return Calendar.getInstance(TimeZone.getDefault()).apply {
        add(Calendar.DAY_OF_YEAR, dayOffset)
        set(Calendar.HOUR_OF_DAY, hourOfDay)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

private fun formatShortDayOffset(dayOffset: Int): String {
    val cal = Calendar.getInstance(TimeZone.getDefault()).apply {
        add(Calendar.DAY_OF_YEAR, dayOffset)
    }
    return SimpleDateFormat("EEE dd/MM", Locale("pt", "BR")).format(cal.time)
}

private fun formatDayFullLabel(epochMs: Long): String {
    return SimpleDateFormat("EEE, dd/MM/yyyy", Locale("pt", "BR")).apply {
        timeZone = TimeZone.getDefault()
    }.format(Date(epochMs))
}
