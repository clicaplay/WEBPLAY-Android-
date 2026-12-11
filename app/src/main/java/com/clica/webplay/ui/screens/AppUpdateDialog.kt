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
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

@Composable
internal fun AppUpdateDialog(
    release: AppReleaseInfo,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val primaryFocusRequester = remember { FocusRequester() }

    var browserOpened by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun dismissIfAllowed() {
        if (!release.isMandatory) {
            AppUpdateManager.snoozeOptionalUpdate(context, release.versionCode)
            onDismiss()
        }
    }

    fun launchBrowserDownload() {
        errorMessage = null
        val res = AppUpdateManager.openDownloadInBrowser(context, release.apkUrl)
        res.onSuccess {
            browserOpened = true
        }.onFailure {
            errorMessage = "Nenhum navegador encontrado neste aparelho. Acesse no celular ou PC: ${release.apkUrl}"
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

                if (browserOpened) {
                    Surface(
                        color = StatusOnline.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, StatusOnline.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Download iniciado no navegador! Assim que concluir, abra o arquivo baixado para atualizar por cima.",
                            color = Color.White,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            modifier = Modifier.padding(10.dp)
                        )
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
                    text = "O download será aberto no navegador. Seus servidores, favoritos e configurações serão preservados.",
                    color = TextSecondary,
                    fontSize = 11.sp
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!release.isMandatory) {
                        WebplayFocusOutlinedButton(
                            text = if (browserOpened) "Fechar" else "Mais tarde",
                            onClick = { dismissIfAllowed() }
                        )
                    }

                    WebplayFocusButton(
                        text = if (browserOpened) "Abrir navegador novamente" else "Atualizar agora",
                        icon = Icons.Default.OpenInBrowser,
                        onClick = { launchBrowserDownload() },
                        modifier = Modifier.focusRequester(primaryFocusRequester)
                    )
                }
            }
        }
    }
}
