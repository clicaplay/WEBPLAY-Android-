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
import androidx.compose.foundation.text.KeyboardActions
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
import androidx.compose.ui.focus.onFocusChanged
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
import androidx.compose.ui.text.input.ImeAction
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
import com.clica.webplay.data.remote.AppUpdateManager
import com.clica.webplay.data.remote.SeriesEpisodeItem
import com.clica.webplay.data.remote.SyncMediaPhase
import com.clica.webplay.data.repository.ChannelEpgNowNext
import com.clica.webplay.data.repository.EpgRepository
import com.clica.webplay.data.repository.GlobalSyncBannerState
import com.clica.webplay.data.repository.SyncProgressState
import com.clica.webplay.ui.viewmodel.CategorySortOrder
import com.clica.webplay.ui.theme.WebplayStatusWarning
import com.clica.webplay.ui.viewmodel.WebplayMainViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
private fun DialogFocusActionButton(
    text: String,
    isPrimary: Boolean,
    primaryColor: Color = AccentRed,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (isFocused) 1.07f else 1f, tween(140), label = "dlgBtnScale")

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        color = when {
            isFocused -> primaryColor
            isPrimary -> primaryColor
            else -> BgGraphiteLight
        },
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(
            width = if (isFocused) 2.5.dp else 1.dp,
            color = when {
                isFocused -> Color.White
                isPrimary -> primaryColor
                else -> BorderSubtle
            }
        ),
        modifier = modifier.scale(scale)
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
        )
    }
}

@Composable
internal fun ServersManagementScreen(
    servers: List<ServerEntity>,
    syncProgressMap: Map<Long, SyncProgressState>,
    totalCatalogCount: Int,
    parentalState: ParentalControlState,
    sessionState: WebplaySessionState,
    syncSettings: CatalogSyncSettingsState,
    epgSources: List<EpgSourceEntity>,
    epgSyncState: com.clica.webplay.data.repository.EpgSyncUiState,
    epgTestResult: com.clica.webplay.data.remote.EpgTestResult?,
    onSaveEpgSource: (Long, String, String, Long?) -> Unit,
    onDeleteEpgSource: (Long) -> Unit,
    onSyncEpgSource: (Long) -> Unit,
    onSyncAllEpg: () -> Unit,
    onTestEpgUrl: (String) -> Unit,
    onClearEpgTest: () -> Unit,
    onAddAutoServerEpg: (ServerEntity) -> Unit,
    onSelectEpgFrequency: (EpgSyncFrequency) -> Unit,
    onClearAllLockedChannels: () -> Unit = {},
    onSelectSyncFrequency: (SyncFrequency) -> Unit,
    onToggleSyncWifiOnly: (Boolean) -> Unit,
    onTriggerManualSync: () -> Unit,
    onSyncCentralPanel: () -> Unit,
    onLogoutAccount: () -> Unit,
    onAddServer: (String, String, String, String) -> Unit,
    onUpdateServer: (ServerEntity, String, String, String, String) -> Unit,
    onToggleActive: (ServerEntity, Boolean) -> Unit,
    onRefreshServer: (ServerEntity) -> Unit,
    onRefreshAll: () -> Unit,
    onDeleteServer: (ServerEntity) -> Unit,
    onSetupParentalPin: (String, String, String, String) -> Result<Unit>,
    onSetParentalEnabled: (Boolean, String?) -> Result<Unit>,
    onChangeParentalPin: (String, String, String) -> Result<Unit>,
    onResetParentalPin: (String, String, String) -> Result<Unit>,
    onUnlockParentalTemp: (String) -> Boolean,
    onLockParentalNow: () -> Unit,
    isCheckingAppUpdate: Boolean = false,
    appUpdateStatusMessage: String? = null,
    onCheckAppUpdate: () -> Unit = {},
    onBack: () -> Unit
) {
    var showFormDialog by remember { mutableStateOf(false) }
    var editingServer by remember { mutableStateOf<ServerEntity?>(null) }
    var serverToDelete by remember { mutableStateOf<ServerEntity?>(null) }
    var showParentalDialog by remember { mutableStateOf(false) }
    var pendingNewServerName by remember { mutableStateOf<String?>(null) }

    val activeSyncEntries = remember(syncProgressMap, servers) {
        syncProgressMap.entries.filter { it.value.isSyncing }
    }
    val hasAnySyncing = activeSyncEntries.isNotEmpty() || servers.any { it.connectionStatus == ConnectionStatus.SYNCING }

    LaunchedEffect(hasAnySyncing, servers.size) {
        if (hasAnySyncing) {
            pendingNewServerName = null
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeepBlack),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WebplayFocusIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Voltar",
                        onClick = onBack
                    )
                    Column {
                        Text(
                            text = "Servidores",
                            color = Color.White,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = "$totalCatalogCount itens indexados",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WebplayFocusOutlinedButton(
                        text = "Sincronizar",
                        icon = Icons.Default.Refresh,
                        containerColorIdle = BgGraphite,
                        onClick = onRefreshAll
                    )
                    WebplayFocusButton(
                        text = "Novo",
                        icon = Icons.Default.Add,
                        onClick = {
                            editingServer = null
                            showFormDialog = true
                        }
                    )
                }
            }
        }

        if (sessionState.isAuthenticated) {
            item(key = "central_account_card") {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    color = BgGraphite,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, AccentRed.copy(alpha = 0.55f))
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Conta WEBPLAY: ${sessionState.clientName.ifBlank { sessionState.clientLogin }}",
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Login: ${sessionState.clientLogin} • ${sessionState.deviceName}",
                                    color = TextSecondary,
                                    fontSize = 12.sp
                                )
                                if (!sessionState.clientExpiresAt.isNullOrBlank()) {
                                    Text(
                                        text = "Vencimento: ${sessionState.clientExpiresAt}",
                                        color = TextSecondary,
                                        fontSize = 11.sp
                                    )
                                }
                                if (!sessionState.lastSyncMessage.isNullOrBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = sessionState.lastSyncMessage!!,
                                        color = StatusOnline,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            WebplayFocusButton(
                                text = "Sincronizar Painel",
                                icon = Icons.Default.CloudSync,
                                onClick = onSyncCentralPanel
                            )
                            WebplayFocusOutlinedButton(
                                text = "Sair da Conta",
                                textColor = StatusOffline,
                                containerColorIdle = BgGraphiteLight,
                                onClick = onLogoutAccount
                            )
                        }
                    }
                }
            }
        }

        if (pendingNewServerName != null || hasAnySyncing) {
            item(key = "global_sync_banner") {
                val activeSync = activeSyncEntries.firstOrNull()?.value
                val bannerTitle = when {
                    pendingNewServerName != null -> "Adicionando servidor \"${pendingNewServerName}\"..."
                    activeSync != null -> activeSync.stage.ifBlank { "Carregando lista do servidor..." }
                    else -> "Sincronizando catálogo do servidor..."
                }
                val bannerDetail = if (activeSync != null) {
                    "Canais: ${activeSync.channelsReceived} • Filmes: ${activeSync.moviesReceived} • Séries: ${activeSync.seriesReceived}"
                } else {
                    "Aguarde, conectando e baixando a lista..."
                }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    color = AccentRed.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, AccentRed.copy(alpha = 0.65f))
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                color = AccentRed,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = bannerTitle,
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = bannerDetail,
                                    color = TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            color = AccentRed,
                            trackColor = BgGraphiteLight,
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                        )
                    }
                }
            }
        }

        items(servers, key = { it.id }) { srv ->
            val syncState = syncProgressMap[srv.id]
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                color = BgGraphite,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, BorderSubtle)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .background(
                                        when (srv.connectionStatus) {
                                            ConnectionStatus.ONLINE -> StatusOnline
                                            ConnectionStatus.SYNCING -> WebplayStatusWarning
                                            else -> StatusOffline
                                        },
                                        CircleShape
                                    )
                            )
                            Text(
                                text = srv.customName,
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Switch(
                            checked = srv.isActive,
                            onCheckedChange = { onToggleActive(srv, it) },
                            colors = SwitchDefaults.colors(checkedTrackColor = AccentRed)
                        )
                    }

                    Text(
                        text = srv.hostUrl,
                        color = TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(Modifier.height(6.dp))

                    Text(
                        text = "Filmes: ${srv.moviesCount} • Séries: ${srv.seriesCount} • Canais: ${srv.channelsCount}",
                        color = TextSecondary,
                        fontSize = 11.sp
                    )

                    if ((syncState != null && syncState.isSyncing) || srv.connectionStatus == ConnectionStatus.SYNCING) {
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            color = AccentRed,
                            trackColor = BgGraphiteLight,
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = syncState?.stage ?: "Carregando lista do servidor...",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (syncState != null && (syncState.channelsReceived > 0 || syncState.moviesReceived > 0 || syncState.seriesReceived > 0)) {
                            Text(
                                text = "Carregados: ${syncState.channelsReceived} canais • ${syncState.moviesReceived} filmes • ${syncState.seriesReceived} séries",
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    } else if (syncState?.errorMessage != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = syncState.errorMessage,
                            color = StatusOffline,
                            fontSize = 11.sp
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        WebplayFocusOutlinedButton(
                            text = "Atualizar",
                            icon = Icons.Default.Refresh,
                            onClick = { onRefreshServer(srv) }
                        )
                        WebplayFocusOutlinedButton(
                            text = "Editar",
                            icon = Icons.Default.Edit,
                            onClick = {
                                editingServer = srv
                                showFormDialog = true
                            }
                        )
                        WebplayFocusIconButton(
                            icon = Icons.Default.Delete,
                            contentDescription = "Excluir",
                            tint = StatusOffline,
                            onClick = { serverToDelete = srv }
                        )
                    }
                }
            }
        }

        item(key = "epg_settings_section") {
            Spacer(Modifier.height(12.dp))
            EpgSettingsSection(
                epgSources = epgSources,
                epgSyncState = epgSyncState,
                epgTestResult = epgTestResult,
                servers = servers,
                epgFrequency = syncSettings.epgFrequency,
                nextEpgSyncTimestamp = syncSettings.nextEpgScheduledSyncTimestamp,
                onSelectEpgFrequency = onSelectEpgFrequency,
                onSaveSource = onSaveEpgSource,
                onDeleteSource = onDeleteEpgSource,
                onSyncSource = onSyncEpgSource,
                onSyncAllEpg = onSyncAllEpg,
                onTestUrl = onTestEpgUrl,
                onClearTestResult = onClearEpgTest,
                onAddAutoServerEpg = onAddAutoServerEpg
            )
        }

        item(key = "auto_sync_settings_card") {
            Spacer(Modifier.height(12.dp))
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                color = BgGraphite,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, BorderSubtle)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Schedule,
                                contentDescription = null,
                                tint = AccentRed,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "Atualização automática da lista",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        WebplayFocusButton(
                            text = if (hasAnySyncing) "Atualizando..." else "Atualizar agora",
                            icon = Icons.Default.Refresh,
                            enabled = !hasAnySyncing,
                            onClick = onTriggerManualSync
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(SyncFrequency.entries, key = { it.key }) { freq ->
                            PremiumFilterPill(
                                text = freq.label,
                                selected = syncSettings.frequency == freq,
                                onClick = { onSelectSyncFrequency(freq) }
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Atualizar somente via Wi-Fi",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Economiza dados móveis em atualizações automáticas",
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = syncSettings.wifiOnly,
                            onCheckedChange = onToggleSyncWifiOnly,
                            colors = SwitchDefaults.colors(checkedTrackColor = AccentRed)
                        )
                    }

                    HorizontalDivider(
                        color = BorderSubtle,
                        modifier = Modifier.padding(vertical = 10.dp)
                    )

                    Text(
                        text = "Última atualização: ${CatalogSyncManager.formatTimestamp(syncSettings.lastSyncTimestamp)}",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (syncSettings.frequency == SyncFrequency.MANUAL) {
                            "Próxima atualização prevista: Desativada (somente manual)"
                        } else {
                            "Próxima atualização prevista: ${CatalogSyncManager.formatTimestamp(syncSettings.nextScheduledSyncTimestamp)}"
                        },
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }
        }

        item {
            Spacer(Modifier.height(12.dp))
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                color = BgGraphite,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, BorderSubtle)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Controle Parental (PIN)",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = when {
                                !parentalState.hasPin -> "Não configurado — toque para definir PIN e recuperação"
                                !parentalState.isEnabled -> "Bloqueio desativado — conteúdo adulto liberado"
                                parentalState.isLocked && parentalState.isUsingDefaultPin -> "Bloqueio ativo (PIN padrão: 0000) — toque para liberar ou alterar"
                                parentalState.isLocked -> "Bloqueio ativo — conteúdo adulto oculto"
                                else -> "Bloqueio ativo (desbloqueado temporariamente nesta sessão)"
                            },
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    WebplayFocusOutlinedButton(
                        text = "Configurar",
                        icon = Icons.Default.Lock,
                        iconTint = AccentRed,
                        containerColorIdle = BgGraphiteLight,
                        onClick = { showParentalDialog = true }
                    )
                }
            }
        }

        item(key = "startup_and_locked_channels_card") {
            val context = LocalContext.current
            val uiPrefs = remember(context) {
                context.getSharedPreferences("webplay_ui_prefs", Context.MODE_PRIVATE)
            }
            var autoPlayLastChannel by remember {
                mutableStateOf(uiPrefs.getBoolean("auto_play_last_on_launch", false))
            }
            val lockedCount = parentalState.lockedChannelKeys.size

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                color = BgGraphite,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, BorderSubtle)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Inicialização e Canais Bloqueados",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Abrir último canal ao iniciar",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Retoma automaticamente o último canal ao vivo assistido ao abrir o WEBPLAY.",
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Switch(
                            checked = autoPlayLastChannel,
                            onCheckedChange = { enabled ->
                                autoPlayLastChannel = enabled
                                uiPrefs.edit().putBoolean("auto_play_last_on_launch", enabled).apply()
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = AccentRed
                            )
                        )
                    }

                    HorizontalDivider(color = BorderSubtle.copy(alpha = 0.6f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Canais bloqueados individualmente: $lockedCount",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Você pode bloquear ou desbloquear qualquer canal pelo botão Opções dentro do player.",
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        if (lockedCount > 0) {
                            Spacer(Modifier.width(10.dp))
                            WebplayFocusOutlinedButton(
                                text = "Desbloquear todos",
                                onClick = onClearAllLockedChannels
                            )
                        }
                    }
                }
            }
        }

        item(key = "app_update_card") {
            val ctx = LocalContext.current
            val installedVerName = remember(ctx) { AppUpdateManager.getInstalledVersionName(ctx) }
            val installedVerCode = remember(ctx) { AppUpdateManager.getInstalledVersionCode(ctx) }

            Spacer(Modifier.height(12.dp))
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                color = BgGraphite,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, BorderSubtle)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Atualização do Aplicativo",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Versão instalada: v$installedVerName (Code $installedVerCode)",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                        if (!appUpdateStatusMessage.isNullOrBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = appUpdateStatusMessage,
                                color = if (appUpdateStatusMessage.startsWith("Erro")) StatusOffline else StatusOnline,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    WebplayFocusOutlinedButton(
                        text = if (isCheckingAppUpdate) "Verificando..." else "Verificar",
                        icon = Icons.Default.SystemUpdate,
                        iconTint = AccentRed,
                        containerColorIdle = BgGraphiteLight,
                        enabled = !isCheckingAppUpdate,
                        onClick = onCheckAppUpdate
                    )
                }
            }
        }
    }

    if (showFormDialog) {
        ServerFormDialog(
            initialServer = editingServer,
            onDismiss = {
                showFormDialog = false
                editingServer = null
            },
            onSave = { name, host, user, pass ->
                val currentEdit = editingServer
                pendingNewServerName = name
                if (currentEdit != null) {
                    onUpdateServer(currentEdit, name, host, user, pass)
                } else {
                    onAddServer(name, host, user, pass)
                }
                showFormDialog = false
                editingServer = null
            }
        )
    }

    if (serverToDelete != null) {
        val target = serverToDelete!!
        AlertDialog(
            onDismissRequest = { serverToDelete = null },
            containerColor = BgGraphite,
            title = { Text("Remover servidor?", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Deseja excluir \"${target.customName}\" e todos os itens sincronizados dele?",
                    color = TextSecondary
                )
            },
            confirmButton = {
                DialogFocusActionButton(
                    text = "Excluir",
                    isPrimary = true,
                    primaryColor = StatusOffline,
                    onClick = {
                        onDeleteServer(target)
                        serverToDelete = null
                    }
                )
            },
            dismissButton = {
                DialogFocusActionButton(
                    text = "Cancelar",
                    isPrimary = false,
                    onClick = { serverToDelete = null }
                )
            }
        )
    }

    if (showParentalDialog) {
        ParentalControlSettingsDialog(
            parentalState = parentalState,
            onDismiss = { showParentalDialog = false },
            onSetupPin = onSetupParentalPin,
            onSetEnabled = onSetParentalEnabled,
            onChangePin = onChangeParentalPin,
            onResetPin = onResetParentalPin,
            onUnlockTemp = onUnlockParentalTemp,
            onLockNow = onLockParentalNow
        )
    }
}

@Composable
private fun ServerFormDialog(
    initialServer: ServerEntity?,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String) -> Unit
) {
    var name by remember(initialServer) { mutableStateOf(initialServer?.customName ?: "") }
    var host by remember(initialServer) { mutableStateOf(initialServer?.hostUrl ?: "") }
    var user by remember(initialServer) { mutableStateOf(initialServer?.username ?: "") }
    var pass by remember(initialServer) { mutableStateOf(initialServer?.password ?: "") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val nameFocus = remember { FocusRequester() }
    val hostFocus = remember { FocusRequester() }
    val userFocus = remember { FocusRequester() }
    val passFocus = remember { FocusRequester() }
    val saveFocus = remember { FocusRequester() }
    val cancelFocus = remember { FocusRequester() }
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = AccentRed,
        unfocusedBorderColor = BorderSubtle,
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White
    )

    fun focusWithScroll(target: FocusRequester, scrollPx: Int) {
        scope.launch {
            runCatching { scrollState.animateScrollTo(scrollPx) }
            runCatching { target.requestFocus() }
        }
    }

    fun Modifier.tvFieldNavigation(
        currentFocus: FocusRequester,
        prevFocus: FocusRequester?,
        nextFocus: FocusRequester,
        scrollPx: Int
    ): Modifier = this
        .fillMaxWidth()
        .focusRequester(currentFocus)
        .focusProperties {
            if (prevFocus != null) up = prevFocus
            down = nextFocus
            next = nextFocus
        }
        .onFocusChanged { state ->
            if (state.isFocused) {
                scope.launch { runCatching { scrollState.animateScrollTo(scrollPx) } }
            }
        }
        .onPreviewKeyEvent { ev ->
            if (ev.type == KeyEventType.KeyDown) {
                when (ev.key) {
                    Key.DirectionDown -> {
                        runCatching { nextFocus.requestFocus() }
                        true
                    }
                    Key.DirectionUp -> {
                        if (prevFocus != null) {
                            runCatching { prevFocus.requestFocus() }
                            true
                        } else {
                            false
                        }
                    }
                    else -> false
                }
            } else {
                false
            }
        }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BgGraphite,
        title = {
            Text(
                text = if (initialServer != null) "Editar Servidor" else "Adicionar Servidor",
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; errorMsg = null },
                    singleLine = true,
                    label = { Text("Nome do Servidor", color = TextSecondary) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(
                        onNext = { focusWithScroll(hostFocus, 140) }
                    ),
                    colors = fieldColors,
                    modifier = Modifier.tvFieldNavigation(
                        currentFocus = nameFocus,
                        prevFocus = null,
                        nextFocus = hostFocus,
                        scrollPx = 0
                    )
                )
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it; errorMsg = null },
                    singleLine = true,
                    label = { Text("URL / Host ou link M3U", color = TextSecondary) },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next
                    ),
                    keyboardActions = KeyboardActions(
                        onNext = { focusWithScroll(userFocus, 280) }
                    ),
                    colors = fieldColors,
                    modifier = Modifier.tvFieldNavigation(
                        currentFocus = hostFocus,
                        prevFocus = nameFocus,
                        nextFocus = userFocus,
                        scrollPx = 140
                    )
                )
                OutlinedTextField(
                    value = user,
                    onValueChange = { user = it; errorMsg = null },
                    singleLine = true,
                    label = { Text("Usuário (opcional p/ M3U direto)", color = TextSecondary) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(
                        onNext = { focusWithScroll(passFocus, 420) }
                    ),
                    colors = fieldColors,
                    modifier = Modifier.tvFieldNavigation(
                        currentFocus = userFocus,
                        prevFocus = hostFocus,
                        nextFocus = passFocus,
                        scrollPx = 280
                    )
                )
                OutlinedTextField(
                    value = pass,
                    onValueChange = { pass = it; errorMsg = null },
                    singleLine = true,
                    label = { Text("Senha (opcional p/ M3U direto)", color = TextSecondary) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = { runCatching { saveFocus.requestFocus() } }
                    ),
                    colors = fieldColors,
                    modifier = Modifier.tvFieldNavigation(
                        currentFocus = passFocus,
                        prevFocus = userFocus,
                        nextFocus = saveFocus,
                        scrollPx = 420
                    )
                )
                if (errorMsg != null) {
                    Text(errorMsg!!, color = StatusOffline, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            DialogFocusActionButton(
                text = "Salvar",
                isPrimary = true,
                primaryColor = AccentRed,
                modifier = Modifier
                    .focusRequester(saveFocus)
                    .focusProperties {
                        up = passFocus
                        left = cancelFocus
                    },
                onClick = {
                    if (name.isBlank() || host.isBlank()) {
                        errorMsg = "Informe pelo menos o nome e a URL do servidor."
                    } else {
                        onSave(name.trim(), host.trim(), user.trim(), pass.trim())
                    }
                }
            )
        },
        dismissButton = {
            DialogFocusActionButton(
                text = "Cancelar",
                isPrimary = false,
                modifier = Modifier
                    .focusRequester(cancelFocus)
                    .focusProperties {
                        up = passFocus
                        right = saveFocus
                    },
                onClick = onDismiss
            )
        }
    )
}
