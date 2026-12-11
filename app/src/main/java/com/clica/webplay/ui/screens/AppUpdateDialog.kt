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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clica.webplay.WebplayRemoteKeyDispatcher
import com.clica.webplay.data.remote.AppReleaseInfo
import com.clica.webplay.data.remote.AppUpdateManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

@Composable
internal fun AppUpdateDialog(
    release: AppReleaseInfo,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val primaryFocusRequester = remember { FocusRequester() }

    var isDownloading by remember { mutableStateOf(false) }
    var downloadedBytes by remember { mutableStateOf(0L) }
    var totalBytes by remember { mutableStateOf(release.fileSizeBytes) }
    var downloadedApk by remember { mutableStateOf<File?>(null) }
    var needsInstallPermission by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun dismissIfAllowed() {
        if (!release.isMandatory && !isDownloading) {
            AppUpdateManager.snoozeOptionalUpdate(context, release.versionCode)
            onDismiss()
        }
    }

    fun tryInstall(file: File) {
        if (!AppUpdateManager.canRequestPackageInstalls(context)) {
            needsInstallPermission = true
            errorMessage = "Autorize \"Fontes desconhecidas\" para o WEBPLAY e toque em Instalar novamente."
            return
        }
        needsInstallPermission = false
        val res = AppUpdateManager.launchApkInstaller(context, file)
        if (res.isFailure) {
            errorMessage = res.exceptionOrNull()?.message ?: "Não foi possível abrir o instalador."
        }
    }

    fun startDownload() {
        if (isDownloading) return
        errorMessage = null
        needsInstallPermission = false
        isDownloading = true
        downloadedBytes = 0L
        scope.launch {
            val result = AppUpdateManager.downloadAndVerifyApk(
                context = context,
                release = release,
                onProgress = { dl, tot ->
                    downloadedBytes = dl
                    if (tot > 0L) totalBytes = tot
                }
            )
            isDownloading = false
            result.onSuccess { file ->
                downloadedApk = file
                tryInstall(file)
            }.onFailure { err ->
                errorMessage = err.message ?: "Falha ao baixar atualização."
            }
        }
    }

    BackHandler(enabled = true) {
        dismissIfAllowed()
    }

    LaunchedEffect(Unit) {
        delay(80L)
        runCatching { primaryFocusRequester.requestFocus() }
    }

    DisposableEffect(release.isMandatory, isDownloading) {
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

    val progressFraction = if (totalBytes > 0L) {
        (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.86f))
            .pointerInput(release.isMandatory, isDownloading) {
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
                .widthIn(max = 520.dp)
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
                            text = "WEBPLAY v${release.versionName} (Code ${release.versionCode})",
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

                if (isDownloading) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (totalBytes > 0L) {
                            LinearProgressIndicator(
                                progress = { progressFraction },
                                color = AccentRed,
                                trackColor = BgGraphiteLight,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                            )
                            val pct = (progressFraction * 100).toInt()
                            val dlMb = downloadedBytes / 1_048_576.0
                            val totMb = totalBytes / 1_048_576.0
                            Text(
                                text = "Baixando atualização... $pct% (%.1f / %.1f MB)".format(dlMb, totMb),
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        } else {
                            LinearProgressIndicator(
                                color = AccentRed,
                                trackColor = BgGraphiteLight,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                            )
                            Text(
                                text = "Baixando atualização...",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                if (errorMessage != null) {
                    Text(
                        text = errorMessage!!,
                        color = StatusOffline,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Text(
                    text = "Seus servidores, favoritos e configurações serão preservados.",
                    color = TextSecondary,
                    fontSize = 11.sp
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!release.isMandatory && !isDownloading) {
                        WebplayFocusOutlinedButton(
                            text = "Mais tarde",
                            onClick = { dismissIfAllowed() }
                        )
                    }

                    if (needsInstallPermission) {
                        WebplayFocusOutlinedButton(
                            text = "Abrir Permissão",
                            icon = Icons.Default.Security,
                            onClick = {
                                val opened = AppUpdateManager.openUnknownSourcesSettings(context)
                                if (!opened) {
                                    errorMessage = "Abra as Configurações da TV Box > Segurança > Fontes desconhecidas e habilite o WEBPLAY."
                                }
                            }
                        )
                    }

                    if (downloadedApk != null && !isDownloading) {
                        WebplayFocusButton(
                            text = "Instalar agora",
                            icon = Icons.Default.InstallMobile,
                            onClick = { tryInstall(downloadedApk!!) },
                            modifier = Modifier.focusRequester(primaryFocusRequester)
                        )
                    } else {
                        WebplayFocusButton(
                            text = if (isDownloading) "Baixando..." else "Atualizar agora",
                            icon = Icons.Default.Download,
                            enabled = !isDownloading,
                            onClick = { startDownload() },
                            modifier = Modifier.focusRequester(primaryFocusRequester)
                        )
                    }
                }
            }
        }
    }
}
