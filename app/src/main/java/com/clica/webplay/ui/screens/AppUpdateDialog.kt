package com.clica.webplay.ui.screens

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.clica.webplay.WebplayRemoteKeyDispatcher
import com.clica.webplay.data.remote.ApkDownloadState
import com.clica.webplay.data.remote.AppReleaseInfo
import com.clica.webplay.data.remote.AppUpdateManager
import java.io.File
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun AppUpdateDialog(
    release: AppReleaseInfo,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val primaryFocusRequester = remember { FocusRequester() }

    val isDownloaderAvailable = remember(context) {
        AppUpdateManager.isDownloaderInstalled(context)
    }

    var downloadState by remember(release.versionCode) {
        mutableStateOf<ApkDownloadState>(ApkDownloadState.Idle)
    }
    var downloadJob by remember(release.versionCode) { mutableStateOf<Job?>(null) }
    var awaitingUnknownSourcesPermission by remember(release.versionCode) { mutableStateOf(false) }
    var installerLaunched by remember(release.versionCode) { mutableStateOf(false) }
    var externalOpenedLabel by remember(release.versionCode) { mutableStateOf<String?>(null) }
    var externalErrorMessage by remember(release.versionCode) { mutableStateOf<String?>(null) }

    fun dismissIfAllowed() {
        if (!release.isMandatory) {
            downloadJob?.cancel()
            AppUpdateManager.snoozeOptionalUpdate(context, release.versionCode)
            onDismiss()
        }
    }

    fun triggerNativeInstall(apkFile: File) {
        externalErrorMessage = null
        if (!AppUpdateManager.canRequestPackageInstalls(context)) {
            awaitingUnknownSourcesPermission = true
            return
        }
        awaitingUnknownSourcesPermission = false
        AppUpdateManager.launchNativeApkInstaller(context, apkFile)
            .onSuccess {
                installerLaunched = true
            }
            .onFailure { err ->
                externalErrorMessage = "Não foi possível abrir o instalador automático (${err.message ?: "restrição do sistema"}). Use o Downloader ou o navegador abaixo."
            }
    }

    fun startInAppUpdate() {
        externalErrorMessage = null
        externalOpenedLabel = null
        installerLaunched = false
        awaitingUnknownSourcesPermission = false

        val ready = downloadState as? ApkDownloadState.ReadyToInstall
        if (ready != null && ready.apkFile.exists()) {
            triggerNativeInstall(ready.apkFile)
            return
        }

        downloadJob?.cancel()
        downloadJob = scope.launch {
            val finalState = AppUpdateManager.downloadAndVerifyApk(
                context = context,
                release = release,
                onProgress = { progressState ->
                    downloadState = progressState
                }
            )
            if (finalState is ApkDownloadState.ReadyToInstall) {
                triggerNativeInstall(finalState.apkFile)
            }
        }
    }

    fun launchDownloaderFallback() {
        externalErrorMessage = null
        AppUpdateManager.openDownloadInDownloader(context, release.apkUrl)
            .onSuccess {
                externalOpenedLabel = "Downloader"
            }
            .onFailure {
                externalErrorMessage = "Não foi possível abrir o aplicativo Downloader neste aparelho."
            }
    }

    fun launchBrowserFallback() {
        externalErrorMessage = null
        AppUpdateManager.openDownloadInBrowser(context, release.apkUrl)
            .onSuccess {
                externalOpenedLabel = "navegador"
            }
            .onFailure {
                externalErrorMessage = "Nenhum navegador encontrado. Acesse manualmente: ${release.apkUrl}"
            }
    }

    // Retoma a instalação automaticamente assim que o usuário autorizar "Fontes desconhecidas" e voltar ao app
    DisposableEffect(lifecycleOwner, awaitingUnknownSourcesPermission, downloadState) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && awaitingUnknownSourcesPermission) {
                val ready = downloadState as? ApkDownloadState.ReadyToInstall
                if (ready != null && AppUpdateManager.canRequestPackageInstalls(context)) {
                    awaitingUnknownSourcesPermission = false
                    triggerNativeInstall(ready.apkFile)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    BackHandler(enabled = true) {
        dismissIfAllowed()
    }

    LaunchedEffect(Unit) {
        delay(80L)
        runCatching { primaryFocusRequester.requestFocus() }
    }

    DisposableEffect(release.isMandatory) {
        WebplayRemoteKeyDispatcher.setHandler { ev ->
            if (ev.keyCode == AndroidKeyEvent.KEYCODE_BACK || ev.keyCode == AndroidKeyEvent.KEYCODE_ESCAPE) {
                if (ev.action == AndroidKeyEvent.ACTION_DOWN && ev.repeatCount == 0) {
                    dismissIfAllowed()
                }
                true
            } else {
                false
            }
        }
        onDispose {
            WebplayRemoteKeyDispatcher.setHandler(null)
        }
    }

    val sizeLabel = remember(release.fileSizeBytes) {
        if (release.fileSizeBytes > 0L) {
            " • %.1f MB".format(release.fileSizeBytes / 1_048_576.0)
        } else {
            ""
        }
    }

    val isDownloadingOrVerifying = downloadState is ApkDownloadState.Downloading || downloadState is ApkDownloadState.Verifying

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.86f))
            .pointerInput(release.isMandatory) {
                detectTapGestures(onTap = { dismissIfAllowed() })
            }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = BgGraphite,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.5.dp, AccentRed.copy(alpha = 0.75f)),
            shadowElevation = 18.dp,
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 540.dp)
                .pointerInput(Unit) { detectTapGestures(onTap = {}) }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.SystemUpdate,
                        contentDescription = null,
                        tint = AccentRed,
                        modifier = Modifier.size(26.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (release.isMandatory) "Atualização Obrigatória" else "Nova Versão Disponível",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = "WEBPLAY v${release.versionName} (Code ${release.versionCode})$sizeLabel",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }

                if (release.changelog.isNotBlank()) {
                    Surface(
                        color = BgGraphiteLight,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = "Novidades desta versão",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = release.changelog,
                                color = TextSecondary,
                                fontSize = 12.sp,
                                lineHeight = 18.sp
                            )
                        }
                    }
                }

                // Progresso do download e validação nativa (Camada 1)
                when (val state = downloadState) {
                    is ApkDownloadState.Downloading -> {
                        Surface(
                            color = BgGraphiteLight,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, AccentRed.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val downloadedMb = state.bytesDownloaded / 1_048_576.0
                                val progressText = if (state.totalBytes > 0L && state.progressPercent != null) {
                                    val totalMb = state.totalBytes / 1_048_576.0
                                    "Baixando atualização: %.1f MB de %.1f MB (%d%%)".format(
                                        downloadedMb,
                                        totalMb,
                                        state.progressPercent
                                    )
                                } else {
                                    "Baixando atualização: %.1f MB...".format(downloadedMb)
                                }
                                Text(
                                    text = progressText,
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                if (state.progressPercent != null) {
                                    LinearProgressIndicator(
                                        progress = { (state.progressPercent / 100f).coerceIn(0f, 1f) },
                                        color = AccentRed,
                                        trackColor = Color.White.copy(alpha = 0.16f),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        color = AccentRed,
                                        trackColor = Color.White.copy(alpha = 0.16f),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                    )
                                }
                            }
                        }
                    }

                    is ApkDownloadState.Verifying -> {
                        Surface(
                            color = BgGraphiteLight,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, AccentRed.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    color = AccentRed,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Validando integridade e assinatura digital do APK...",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    is ApkDownloadState.ReadyToInstall -> {
                        if (awaitingUnknownSourcesPermission) {
                            Surface(
                                color = AccentRed.copy(alpha = 0.15f),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, AccentRed.copy(alpha = 0.7f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Security,
                                            contentDescription = null,
                                            tint = AccentRed,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "Permissão necessária no Android",
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text(
                                        text = "Clique em \"Autorizar instalação\", ative a opção \"Permitir desta fonte\" para o WEBPLAY e pressione Voltar no controle remoto.",
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        lineHeight = 17.sp
                                    )
                                }
                            }
                        } else if (installerLaunched) {
                            Surface(
                                color = StatusOnline.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, StatusOnline.copy(alpha = 0.55f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Pacote verificado! Confirme \"Atualizar\" ou \"Instalar\" na janela do Android.",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }

                    is ApkDownloadState.Failed -> {
                        Surface(
                            color = StatusOffline.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, StatusOffline.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = state.message,
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (state.canFallbackToExternal) {
                                    Text(
                                        text = if (isDownloaderAvailable) {
                                            "Você pode concluir a atualização pelo aplicativo Downloader."
                                        } else {
                                            "Tente novamente ou baixe pelo navegador."
                                        },
                                        color = TextSecondary,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }

                    ApkDownloadState.Idle -> Unit
                }

                if (externalOpenedLabel != null) {
                    Surface(
                        color = StatusOnline.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, StatusOnline.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Link enviado para o $externalOpenedLabel! Conclua o download e confirme a instalação por cima para manter seus dados.",
                            color = Color.White,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (externalErrorMessage != null) {
                    Text(
                        text = externalErrorMessage!!,
                        color = StatusOffline,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Text(
                    text = "Seus servidores, favoritos, histórico e configurações serão preservados após atualizar.",
                    color = TextSecondary,
                    fontSize = 11.sp
                )

                // Botões de ação adaptados ao controle remoto D-Pad
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!release.isMandatory) {
                        WebplayFocusOutlinedButton(
                            text = if (isDownloadingOrVerifying) "Cancelar" else "Mais tarde",
                            onClick = { dismissIfAllowed() }
                        )
                    }

                    // Camada 2 / Camada 3: Opção direta para Downloader (quando instalado) ou Navegador em caso de falha
                    val failedState = downloadState as? ApkDownloadState.Failed
                    if (isDownloaderAvailable) {
                        WebplayFocusOutlinedButton(
                            text = "Via Downloader",
                            icon = Icons.Default.Download,
                            onClick = { launchDownloaderFallback() }
                        )
                    } else if (failedState != null && failedState.canFallbackToExternal) {
                        WebplayFocusOutlinedButton(
                            text = "Navegador",
                            icon = Icons.Default.OpenInBrowser,
                            onClick = { launchBrowserFallback() }
                        )
                    }

                    // Botão principal (Camada 1: Download + Validação + Instalador Nativo)
                    when {
                        awaitingUnknownSourcesPermission -> {
                            WebplayFocusButton(
                                text = "Autorizar instalação",
                                icon = Icons.Default.Security,
                                onClick = { AppUpdateManager.openUnknownAppSourcesSettings(context) },
                                modifier = Modifier.focusRequester(primaryFocusRequester)
                            )
                        }

                        downloadState is ApkDownloadState.ReadyToInstall -> {
                            val ready = downloadState as ApkDownloadState.ReadyToInstall
                            WebplayFocusButton(
                                text = if (installerLaunched) "Instalar novamente" else "Instalar agora",
                                icon = Icons.Default.InstallMobile,
                                onClick = { triggerNativeInstall(ready.apkFile) },
                                modifier = Modifier.focusRequester(primaryFocusRequester)
                            )
                        }

                        else -> {
                            WebplayFocusButton(
                                text = when {
                                    isDownloadingOrVerifying -> "Baixando..."
                                    downloadState is ApkDownloadState.Failed -> "Tentar novamente"
                                    else -> "Atualizar agora"
                                },
                                icon = Icons.Default.SystemUpdate,
                                enabled = !isDownloadingOrVerifying,
                                onClick = { startInAppUpdate() },
                                modifier = Modifier.focusRequester(primaryFocusRequester)
                            )
                        }
                    }
                }
            }
        }
    }
}
