package com.clica.webplay.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clica.webplay.ui.theme.*
import com.clica.webplay.ui.viewmodel.WebplayMainViewModel
import kotlinx.coroutines.delay

private val AuthBgDeep = WebplayBgDeep
private val AuthBgSurface = WebplayBgSurface
private val AuthBgElevated = WebplayBgElevated
private val AuthAccentRed = WebplayAccentRed
private val AuthTextSecondary = WebplayTextSecondary
private val AuthBorder = WebplayBorderSubtle
private val AuthSuccess = WebplayStatusOnline
private val AuthDanger = WebplayStatusOffline

private enum class AuthTab { LOGIN, ACTIVATION }

@Composable
fun WebplayAuthScreen(viewModel: WebplayMainViewModel) {
    val sessionState by viewModel.sessionState.collectAsState()
    val authUi by viewModel.authUiState.collectAsState()
    val activationUi by viewModel.activationUiState.collectAsState()

    var selectedTab by remember {
        mutableStateOf(
            if (sessionState.deviceType in setOf("android_tv", "tv_box")) AuthTab.ACTIVATION else AuthTab.LOGIN
        )
    }
    var loginInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    // Solicita código automaticamente ao entrar na aba de ativação
    LaunchedEffect(selectedTab) {
        if (selectedTab == AuthTab.ACTIVATION && activationUi.code.isNullOrBlank() && !activationUi.isLoading) {
            viewModel.requestActivationCode()
        }
    }

    // Polling automático a cada 4 segundos enquanto houver código pendente
    LaunchedEffect(selectedTab, activationUi.code, activationUi.status) {
        if (selectedTab == AuthTab.ACTIVATION &&
            !activationUi.code.isNullOrBlank() &&
            activationUi.status == "pending"
        ) {
            while (true) {
                delay(4000L)
                viewModel.pollActivationStatus()
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(WebplayAccentGlow, AuthBgDeep, AuthBgDeep)
                )
            )
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 480.dp),
            color = AuthBgSurface,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, AuthBorder)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Cabeçalho WEBPLAY
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(AuthAccentRed),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "WEBPLAY",
                            tint = Color.White,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "WEBPLAY",
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 1.5.sp
                        )
                        Text(
                            text = "Acesso Centralizado",
                            color = AuthTextSecondary,
                            fontSize = 12.sp
                        )
                    }
                }

                Spacer(Modifier.height(18.dp))

                // Aviso caso a sessão tenha sido revogada ou conta bloqueada
                if (!sessionState.sessionRevokedMessage.isNullOrBlank()) {
                    Surface(
                        color = AuthDanger.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, AuthDanger.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = sessionState.sessionRevokedMessage!!,
                            color = WebplayErrorSoft,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                }

                // Seletor de modo (Login WEBPLAY ou Ativar por Código)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AuthModeTabButton(
                        text = "Login WEBPLAY",
                        icon = Icons.Default.Person,
                        selected = selectedTab == AuthTab.LOGIN,
                        onClick = { selectedTab = AuthTab.LOGIN },
                        modifier = Modifier.weight(1f)
                    )
                    AuthModeTabButton(
                        text = "Código TV",
                        icon = Icons.Default.Key,
                        selected = selectedTab == AuthTab.ACTIVATION,
                        onClick = { selectedTab = AuthTab.ACTIVATION },
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(Modifier.height(20.dp))

                if (selectedTab == AuthTab.LOGIN) {
                    OutlinedTextField(
                        value = loginInput,
                        onValueChange = { loginInput = it },
                        singleLine = true,
                        label = { Text("Login WEBPLAY", color = AuthTextSecondary) },
                        leadingIcon = { Icon(Icons.Default.AccountCircle, contentDescription = null, tint = AuthTextSecondary) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = AuthBgDeep,
                            unfocusedContainerColor = AuthBgDeep,
                            focusedBorderColor = AuthAccentRed,
                            unfocusedBorderColor = AuthBorder,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(12.dp))

                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = { passwordInput = it },
                        singleLine = true,
                        label = { Text("Senha WEBPLAY", color = AuthTextSecondary) },
                        leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null, tint = AuthTextSecondary) },
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = "Mostrar senha",
                                    tint = AuthTextSecondary
                                )
                            }
                        },
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = AuthBgDeep,
                            unfocusedContainerColor = AuthBgDeep,
                            focusedBorderColor = AuthAccentRed,
                            unfocusedBorderColor = AuthBorder,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (!authUi.errorMessage.isNullOrBlank()) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = authUi.errorMessage!!,
                            color = AuthDanger,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Spacer(Modifier.height(18.dp))

                    Button(
                        onClick = { viewModel.loginWithWebplay(loginInput, passwordInput) },
                        enabled = !authUi.isLoading && loginInput.isNotBlank() && passwordInput.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = AuthAccentRed),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        if (authUi.isLoading) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text("Autenticando...", color = Color.White, fontWeight = FontWeight.Bold)
                        } else {
                            Text("ENTRAR NO WEBPLAY", color = Color.White, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                } else {
                    // Aba de Ativação por Código Temporário
                    Text(
                        text = "Informe o código abaixo ao administrador para liberar este dispositivo automaticamente:",
                        color = AuthTextSecondary,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(16.dp))

                    Surface(
                        color = AuthBgDeep,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.5.dp, AuthAccentRed.copy(alpha = 0.7f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(vertical = 20.dp, horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (activationUi.isLoading && activationUi.code.isNullOrBlank()) {
                                CircularProgressIndicator(color = AuthAccentRed, modifier = Modifier.size(32.dp))
                                Spacer(Modifier.height(10.dp))
                                Text("Gerando código temporário...", color = AuthTextSecondary, fontSize = 12.sp)
                            } else {
                                Text(
                                    text = activationUi.code ?: "----",
                                    color = Color.White,
                                    fontSize = 34.sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 4.sp
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (activationUi.status == "pending") {
                                        CircularProgressIndicator(
                                            color = AuthSuccess,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = "Aguardando aprovação no painel...",
                                            color = AuthSuccess,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    } else {
                                        Text(
                                            text = activationUi.statusMessage ?: "Código indisponível. Gere um novo.",
                                            color = AuthDanger,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (!activationUi.errorMessage.isNullOrBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = activationUi.errorMessage!!,
                            color = AuthDanger,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center
                        )
                    }

                    Spacer(Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.requestActivationCode() },
                            enabled = !activationUi.isLoading,
                            border = BorderStroke(1.dp, AuthBorder),
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = AuthBgElevated),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Novo Código", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }

                        Button(
                            onClick = { viewModel.pollActivationStatus() },
                            enabled = !activationUi.code.isNullOrBlank() && !activationUi.isLoading,
                            colors = ButtonDefaults.buttonColors(containerColor = AuthAccentRed),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) {
                            Text("Verificar Agora", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                Text(
                    text = "${sessionState.deviceName} • v${sessionState.appVersion}",
                    color = AuthTextSecondary.copy(alpha = 0.7f),
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
private fun AuthModeTabButton(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = when {
                    isFocused -> Color.White
                    selected -> AuthAccentRed
                    else -> AuthBorder
                },
                shape = RoundedCornerShape(10.dp)
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
        color = if (selected) AuthAccentRed.copy(alpha = 0.22f) else AuthBgElevated,
        shape = RoundedCornerShape(10.dp)
    ) {
        Row(
            modifier = Modifier.padding(vertical = 11.dp, horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected || isFocused) AuthAccentRed else AuthTextSecondary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = text,
                color = if (selected || isFocused) Color.White else AuthTextSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}
