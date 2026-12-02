package com.clica.webplay.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.text.format.DateUtils
import androidx.annotation.OptIn
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.clica.webplay.R
import com.clica.webplay.data.local.*
import com.clica.webplay.data.remote.IptvApiService
import com.clica.webplay.ui.viewmodel.WebplayMainViewModel
import kotlinx.coroutines.delay

@Composable
fun WebplayRootApp(viewModel: WebplayMainViewModel) {
    val state by viewModel.uiState.collectAsState()
    var showSourcesScreen by remember { mutableStateOf(false) }
    var selectedItem by remember { mutableStateOf<MediaItemEntity?>(null) }
    var activePlayback by remember { mutableStateOf<Triple<MediaItemEntity, ContentSourceUiModel, Long>?>(null) }

    when {
        activePlayback != null -> {
            val (item, initialSource, startMs) = activePlayback!!
            val compatibleSources by viewModel.observeCompatibleSources(item).collectAsState(initial = emptyList())
            WebplayPlayerScreen(
                mediaItem = item,
                initialSource = initialSource,
                compatibleSources = compatibleSources,
                startPositionMs = startMs,
                onSaveProgress = { srvId, pos, dur -> viewModel.saveProgress(item, srvId, pos, dur) },
                onClose = { activePlayback = null }
            )
        }
        selectedItem != null -> {
            val item = selectedItem!!
            val compatibleSources by viewModel.observeCompatibleSources(item).collectAsState(initial = emptyList())
            val history by viewModel.observeHistory(item).collectAsState(initial = null)
            MediaDetailsScreen(
                mediaItem = item,
                compatibleSources = compatibleSources,
                watchHistory = history,
                onPlayFromSource = { source, resumeMs ->
                    activePlayback = Triple(item, source, resumeMs)
                },
                onBack = { selectedItem = null }
            )
        }
        showSourcesScreen -> {
            ContentSourcesScreen(
                servers = state.servers,
                onRefreshServer = viewModel::refreshServer,
                onToggleServer = viewModel::toggleServerActive,
                onAddServer = viewModel::addServer,
                onBack = { showSourcesScreen = false }
            )
        }
        else -> {
            UnifiedCatalogScreen(
                servers = state.servers,
                selectedServerId = state.selectedServerId,
                selectedMediaType = state.selectedMediaType,
                searchQuery = state.searchQuery,
                catalogItems = state.catalogItems,
                onSelectServer = viewModel::selectServerFilter,
                onSelectMediaType = viewModel::selectMediaTypeFilter,
                onSearchChange = viewModel::updateSearchQuery,
                onOpenSourcesManager = { showSourcesScreen = true },
                onOpenItemDetails = { selectedItem = it }
            )
        }
    }
}

@Composable
fun UnifiedCatalogScreen(
    servers: List<ServerEntity>,
    selectedServerId: Long?,
    selectedMediaType: MediaType?,
    searchQuery: String,
    catalogItems: List<MediaItemEntity>,
    onSelectServer: (Long?) -> Unit,
    onSelectMediaType: (MediaType?) -> Unit,
    onSearchChange: (String) -> Unit,
    onOpenSourcesManager: () -> Unit,
    onOpenItemDetails: (MediaItemEntity) -> Unit
) {
    // Agrupamento dinâmico por categorias reais vindas dos servidores
    val categories = remember(catalogItems) {
        catalogItems.map { it.category }.distinct().sorted()
    }
    var selectedCategory by remember(selectedServerId, selectedMediaType) {
        mutableStateOf<String?>(null)
    }
    LaunchedEffect(categories) {
        if (selectedCategory != null && selectedCategory !in categories) {
            selectedCategory = null
        }
    }

    val filteredByCategory = remember(catalogItems, selectedCategory) {
        if (selectedCategory == null) catalogItems
        else catalogItems.filter { it.category == selectedCategory }
    }

    val groupedByCategory = remember(filteredByCategory) {
        filteredByCategory.groupBy { it.category }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0D0D0F))
    ) {
        // Barra Superior com Logo CLICA e botão Fontes
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(id = R.drawable.logo_clica),
                    contentDescription = "Logo CLICA",
                    modifier = Modifier.size(36.dp).clip(CircleShape)
                )
                Spacer(Modifier.width(10.dp))
                Text("WEBPLAY", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
            }
            FilledTonalButton(
                onClick = onOpenSourcesManager,
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color(0xFF1E1E24))
            ) {
                Icon(Icons.Default.Dns, contentDescription = null, tint = Color(0xFFFF6D00), modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Fontes", color = Color.White, fontSize = 13.sp)
            }
        }

        // Busca Global Inteligente
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text("Buscar filmes, séries ou canais...", color = Color.Gray, fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = Color.Gray) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(Icons.Default.Close, contentDescription = "Limpar", tint = Color.Gray)
                    }
                }
            },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedContainerColor = Color(0xFF18181C),
                unfocusedContainerColor = Color(0xFF18181C),
                focusedBorderColor = Color(0xFFFF6D00),
                unfocusedBorderColor = Color(0xFF2A2A32)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        )

        Spacer(Modifier.height(8.dp))

        // Filtro por Servidor
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                FilterChip(
                    selected = selectedServerId == null,
                    onClick = { onSelectServer(null) },
                    label = { Text("Todos servidores") }
                )
            }
            items(servers.filter { it.isActive }) { server ->
                FilterChip(
                    selected = selectedServerId == server.id,
                    onClick = { onSelectServer(server.id) },
                    label = { Text(server.customName) }
                )
            }
        }

        // Filtro por Tipo (Tudo, Filmes, Séries, Canais)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                FilterChip(
                    selected = selectedMediaType == null,
                    onClick = { onSelectMediaType(null) },
                    label = { Text("Tudo") }
                )
            }
            items(MediaType.entries) { type ->
                FilterChip(
                    selected = selectedMediaType == type,
                    onClick = { onSelectMediaType(type) },
                    label = { Text(type.label) }
                )
            }
        }

        // Filtro por Categorias Reais do Servidor
        if (categories.size > 1) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    FilterChip(
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null },
                        label = { Text("Todas categorias") }
                    )
                }
                items(categories) { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = { Text(cat, maxLines = 1) }
                    )
                }
            }
        }

        // Exibição do Catálogo: Carrosséis por Categoria (estilo Netflix) ou Grade quando filtrado
        if (filteredByCategory.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Nenhum conteúdo encontrado para o filtro selecionado.", color = Color.Gray)
            }
        } else if (searchQuery.isNotBlank() || selectedCategory != null) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 128.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(filteredByCategory, key = { it.compositeId }) { item ->
                    MediaPosterCard(item = item, onClick = { onOpenItemDetails(item) })
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                groupedByCategory.forEach { (categoryName, itemsInCategory) ->
                    item(key = "cat_$categoryName") {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = categoryName,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 17.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { selectedCategory = categoryName }) {
                                    Text(
                                        text = "Ver todos (${itemsInCategory.size})",
                                        color = Color(0xFFFF6D00),
                                        fontSize = 12.sp
                                    )
                                }
                            }
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(itemsInCategory.take(30), key = { it.compositeId }) { item ->
                                    MediaPosterCard(
                                        item = item,
                                        modifier = Modifier.width(126.dp),
                                        onClick = { onOpenItemDetails(item) }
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
fun MediaPosterCard(
    item: MediaItemEntity,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = Color(0xFF18181C)),
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(175.dp)
                    .background(Color(0xFF22222A)),
                contentAlignment = Alignment.Center
            ) {
                if (!item.posterUrl.isNullOrBlank()) {
                    SubcomposeAsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(item.posterUrl)
                            .crossfade(true)
                            .build(),
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                        loading = {
                            CircularProgressIndicator(
                                color = Color(0xFFFF6D00),
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(24.dp)
                            )
                        },
                        error = {
                            MediaFallbackIcon(item.type)
                        }
                    )
                } else {
                    MediaFallbackIcon(item.type)
                }

                // Selo discreto do tipo de mídia no canto superior
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = item.type.label,
                        color = Color(0xFFFFAB40),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                Text(
                    text = item.title,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    maxLines = 2,
                    minLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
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
        tint = Color(0xFFFF6D00),
        modifier = Modifier.size(40.dp)
    )
}

@Composable
fun MediaDetailsScreen(
    mediaItem: MediaItemEntity,
    compatibleSources: List<ContentSourceUiModel>,
    watchHistory: WatchHistoryEntity?,
    onPlayFromSource: (ContentSourceUiModel, Long) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var selectedSource by remember(compatibleSources, watchHistory) {
        mutableStateOf(
            compatibleSources.find { it.serverId == watchHistory?.lastPlayedServerId }
                ?: compatibleSources.firstOrNull()
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0D0D0F))
            .verticalScroll(rememberScrollState())
    ) {
        // Banner com Capa em Destaque
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(280.dp)
                .background(Color(0xFF1A1A22))
        ) {
            if (!mediaItem.posterUrl.isNullOrBlank()) {
                SubcomposeAsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(mediaItem.posterUrl)
                        .crossfade(true)
                        .build(),
                    contentDescription = mediaItem.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    error = {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            MediaFallbackIcon(mediaItem.type)
                        }
                    }
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    MediaFallbackIcon(mediaItem.type)
                }
            }

            // Gradiente escuro para leitura confortável
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.55f),
                                Color.Transparent,
                                Color(0xFF0D0D0F)
                            )
                        )
                    )
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.background(Color.Black.copy(alpha = 0.5f), CircleShape)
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

        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(mediaItem.title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text("${mediaItem.type.label} • ${mediaItem.category}", color = Color(0xFFFFAB40), fontSize = 14.sp)

            Spacer(Modifier.height(18.dp))

            // Identificação da Origem (Sem credenciais)
            selectedSource?.let { src ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF18181C)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Origem Selecionada", color = Color(0xFFFF6D00), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Spacer(Modifier.height(6.dp))
                        Text("Servidor: ${src.serverName}", color = Color.White, fontSize = 15.sp)
                        Text(
                            text = "Status: ${if (src.connectionStatus == ConnectionStatus.ONLINE) "Conectado" else "Instável/Offline"}",
                            color = if (src.connectionStatus == ConnectionStatus.ONLINE) Color(0xFF00E676) else Color(0xFFFF5252),
                            fontSize = 13.sp
                        )
                        Text(
                            text = "Disponibilidade: ${if (src.isAvailable) "Disponível" else "Indisponível"}",
                            color = Color(0xFFB0B0B8),
                            fontSize = 13.sp
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            val resumeMs = watchHistory?.positionMs ?: 0L
            Button(
                onClick = { selectedSource?.let { onPlayFromSource(it, resumeMs) } },
                enabled = selectedSource?.isAvailable == true,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE50914)),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (resumeMs > 0L) "Continuar Assistindo" else "Assistir Agora",
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }

            if (compatibleSources.size > 1) {
                Spacer(Modifier.height(24.dp))
                Text(
                    text = "Outras Fontes Compatíveis (${compatibleSources.size} servidores)",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
                Spacer(Modifier.height(8.dp))

                compatibleSources.forEach { source ->
                    val isSelected = source.compositeId == selectedSource?.compositeId
                    OutlinedCard(
                        onClick = { selectedSource = source },
                        border = BorderStroke(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) Color(0xFFFF6D00) else Color(0xFF2C2C34)
                        ),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF141418)),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp).fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(source.serverName, color = Color.White, fontWeight = FontWeight.Medium)
                                Text(
                                    text = if (source.isAvailable) "Disponível para reprodução" else "Indisponível",
                                    color = Color.Gray,
                                    fontSize = 12.sp
                                )
                            }
                            if (isSelected) {
                                Text("Prioritária", color = Color(0xFFFF6D00), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContentSourcesScreen(
    servers: List<ServerEntity>,
    onRefreshServer: (ServerEntity) -> Unit,
    onToggleServer: (ServerEntity, Boolean) -> Unit,
    onAddServer: (String, String, String, String) -> Unit,
    onBack: () -> Unit
) {
    var showAddDialog by remember { mutableStateOf(false) }
    val errorMap by IptvApiService.errorMap.collectAsState()

    Scaffold(
        containerColor = Color(0xFF0D0D0F),
        topBar = {
            TopAppBar(
                title = { Text("Fontes de Conteúdo", color = Color.White, fontWeight = FontWeight.Bold) },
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
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF0D0D0F))
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = Color(0xFFFF6D00)
            ) {
                Icon(Icons.Default.Add, contentDescription = "Adicionar Servidor", tint = Color.White)
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(servers, key = { it.id }) { server ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF18181C)),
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
                                Spacer(Modifier.width(8.dp))
                                Text(server.customName, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            }
                            Switch(
                                checked = server.isActive,
                                onCheckedChange = { onToggleServer(server, it) }
                            )
                        }

                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Filmes: ${server.moviesCount}  •  Séries: ${server.seriesCount}  •  Canais: ${server.channelsCount}",
                            color = Color(0xFFB0B0B8),
                            fontSize = 13.sp
                        )

                        val errMsg = errorMap[server.id]
                        if (server.connectionStatus == ConnectionStatus.ERROR && !errMsg.isNullOrBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(text = "Erro: $errMsg", color = Color(0xFFFF5252), fontSize = 12.sp)
                        }

                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val syncText = if (server.lastSyncTimestamp > 0L) {
                                DateUtils.getRelativeTimeSpanString(server.lastSyncTimestamp).toString()
                            } else "Nunca"
                            Text("Última sincronização: $syncText", color = Color.Gray, fontSize = 12.sp)
                            TextButton(onClick = { onRefreshServer(server) }) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Atualizar")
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
            onDismissRequest = { showAddDialog = false },
            title = { Text("Adicionar Servidor IPTV") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nome (Ex: Servidor 03)") })
                    OutlinedTextField(value = host, onValueChange = { host = it }, label = { Text("URL do Servidor (http://...)") })
                    OutlinedTextField(value = user, onValueChange = { user = it }, label = { Text("Usuário") })
                    OutlinedTextField(value = pass, onValueChange = { pass = it }, label = { Text("Senha") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (name.isNotBlank() && host.isNotBlank()) {
                        onAddServer(name, host, user, pass)
                        showAddDialog = false
                    }
                }) { Text("Salvar e Sincronizar") }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("Cancelar") }
            }
        )
    }
}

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
    initialSource: ContentSourceUiModel,
    compatibleSources: List<ContentSourceUiModel>,
    startPositionMs: Long,
    onSaveProgress: (Long, Long, Long) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    var currentSource by remember { mutableStateOf(initialSource) }
    var playbackError by remember { mutableStateOf(false) }
    var lastPositionMs by remember { mutableLongStateOf(startPositionMs) }
    var showSubtitlesDialog by remember { mutableStateOf(false) }
    var subtitleOptions by remember { mutableStateOf<List<SubtitleTrackOption>>(emptyList()) }
    var subtitlesDisabled by remember { mutableStateOf(false) }

    // Modo imersivo + rotação automática pelo sensor durante o vídeo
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

    val exoPlayer = remember(currentSource) {
        ExoPlayer.Builder(context).build().apply {
            // Prioriza legendas em português quando disponíveis no vídeo
            trackSelectionParameters = trackSelectionParameters
                .buildUpon()
                .setPreferredTextLanguages("pt", "pt-BR", "por")
                .build()
            setMediaItem(MediaItem.fromUri(currentSource.streamUrl))
            if (lastPositionMs > 0L) seekTo(lastPositionMs)
            prepare()
            playWhenReady = true
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                lastPositionMs = exoPlayer.currentPosition.coerceAtLeast(lastPositionMs)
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
            exoPlayer.release()
        }
    }

    LaunchedEffect(exoPlayer) {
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
                    keepScreenOn = true
                }
            },
            update = { view ->
                view.player = exoPlayer
            },
            modifier = Modifier.fillMaxSize()
        )

        // Barra Superior do Player (Voltar, Título, Legendas e Botão de Rotação)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent)
                    )
                )
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Fechar", tint = Color.White)
                }
                Text(
                    text = "${mediaItem.title} • ${currentSource.serverName}",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                // Botão de Legendas (CC)
                IconButton(onClick = { showSubtitlesDialog = true }) {
                    Icon(
                        imageVector = Icons.Default.Subtitles,
                        contentDescription = "Legendas",
                        tint = if (!subtitlesDisabled && subtitleOptions.any { it.isSelected }) Color(0xFFFF6D00) else Color.White
                    )
                }
                // Botão para alternar Rotação (Retrato / Paisagem)
                IconButton(onClick = {
                    activity?.requestedOrientation = if (isLandscape) {
                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                    } else {
                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    }
                }) {
                    Icon(
                        imageVector = Icons.Default.ScreenRotation,
                        contentDescription = "Girar tela",
                        tint = Color.White
                    )
                }
            }
        }

        // Diálogo de Seleção de Legendas
        if (showSubtitlesDialog) {
            AlertDialog(
                onDismissRequest = { showSubtitlesDialog = false },
                title = { Text("Legendas") },
                text = {
                    if (subtitleOptions.isEmpty()) {
                        Text("Este vídeo não possui faixas de legenda embutidas enviadas pelo servidor.")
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
                                    color = if (subtitlesDisabled) Color(0xFFFF6D00) else Color.White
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
                                                TrackSelectionOverride(
                                                    option.group.mediaTrackGroup,
                                                    option.trackIndex
                                                )
                                            )
                                            .build()
                                        showSubtitlesDialog = false
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = if (!subtitlesDisabled && option.isSelected) "✓ ${option.label}" else option.label,
                                        color = if (!subtitlesDisabled && option.isSelected) Color(0xFFFF6D00) else Color.White
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showSubtitlesDialog = false }) { Text("Fechar") }
                }
            )
        }

        // Fallback manual para outra fonte compatível em caso de falha
        if (playbackError) {
            val alternatives = compatibleSources.filter { it.serverId != currentSource.serverId && it.isAvailable }
            AlertDialog(
                onDismissRequest = { playbackError = false },
                title = { Text("Falha na fonte: ${currentSource.serverName}") },
                text = {
                    if (alternatives.isEmpty()) {
                        Text("Não há outras fontes compatíveis disponíveis para este conteúdo.")
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Deseja tentar reproduzir este mesmo título por outra fonte?")
                            alternatives.forEach { alt ->
                                Button(
                                    onClick = {
                                        playbackError = false
                                        currentSource = alt
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Tentar via ${alt.serverName}")
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = onClose) { Text("Sair do Player") }
                }
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
