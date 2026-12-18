package com.clica.webplay.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backspace
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clica.webplay.data.local.ParentalControlState
import com.clica.webplay.ui.theme.*

private val PcBgGraphite = WebplayBgSurface
private val PcBgGraphiteLight = WebplayBgElevated
private val PcAccentRed = WebplayAccentRed
private val PcTextSecondary = WebplayTextSecondary
private val PcBorderSubtle = WebplayBorderSubtle

@Composable
fun ParentalControlSettingsSection(
    parentalState: ParentalControlState,
    onSetupPin: (pin: String, confirm: String, question: String, answer: String) -> Result<Unit>,
    onToggleEnabled: (enabled: Boolean, currentPin: String?) -> Result<Unit>,
    onChangePin: (currentPin: String, newPin: String, confirmNewPin: String) -> Result<Unit>,
    onResetPinWithRecovery: (answer: String, newPin: String, confirmNewPin: String) -> Result<Unit>,
    onUnlockTemporarily: (pin: String) -> Boolean,
    onLockNow: () -> Unit
) {
    var showSetupDialog by remember { mutableStateOf(false) }
    var showDisablePinDialog by remember { mutableStateOf(false) }
    var showChangePinDialog by remember { mutableStateOf(false) }
    var showRecoveryDialog by remember { mutableStateOf(false) }
    var showUnlockDialog by remember { mutableStateOf(false) }
    var statusFeedback by remember { mutableStateOf<String?>(null) }

    Card(
        colors = CardDefaults.cardColors(containerColor = PcBgGraphite),
        border = BorderStroke(1.dp, PcBorderSubtle),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = if (parentalState.isLocked) Icons.Default.Lock else Icons.Default.Security,
                        contentDescription = null,
                        tint = PcAccentRed,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "CONTROLE PARENTAL",
                            color = PcAccentRed,
                            fontWeight = FontWeight.Black,
                            fontSize = 12.sp,
                            letterSpacing = 1.sp
                        )
                        Text(
                            text = when {
                                !parentalState.hasPin -> "Desativado (nenhum PIN configurado)"
                                !parentalState.isEnabled -> "Desativado"
                                parentalState.isTemporarilyUnlocked -> "Desbloqueado temporariamente nesta sessão"
                                parentalState.isUsingDefaultPin -> "Ativo (PIN padrão: 0000) — conteúdo adulto oculto e bloqueado"
                                else -> "Ativo — conteúdo adulto oculto e bloqueado"
                            },
                            color = Color.White,
                            fontSize = 13.sp
                        )
                    }
                }
                Switch(
                    checked = parentalState.isEnabled,
                    onCheckedChange = { wantEnable ->
                        statusFeedback = null
                        if (wantEnable) {
                            if (!parentalState.hasPin) {
                                showSetupDialog = true
                            } else {
                                onToggleEnabled(true, null)
                                statusFeedback = "Controle Parental ativado."
                            }
                        } else {
                            showDisablePinDialog = true
                        }
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = PcAccentRed)
                )
            }

            if (!statusFeedback.isNullOrBlank()) {
                Text(text = statusFeedback!!, color = WebplayStatusOnline, fontSize = 12.sp)
            }

            if (!parentalState.hasPin) {
                Button(
                    onClick = { showSetupDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = PcAccentRed),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Criar PIN (4 a 6 dígitos)", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    if (parentalState.isEnabled) {
                        if (parentalState.isTemporarilyUnlocked) {
                            Button(
                                onClick = {
                                    onLockNow()
                                    statusFeedback = "Conteúdo adulto bloqueado novamente."
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = PcAccentRed),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Default.Lock, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Bloquear agora", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        } else {
                            OutlinedButton(
                                onClick = { showUnlockDialog = true },
                                border = BorderStroke(1.dp, PcAccentRed),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Default.LockOpen, contentDescription = null, tint = PcAccentRed, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Desbloquear sessão", color = Color.White, fontSize = 12.sp)
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = { showChangePinDialog = true },
                        border = BorderStroke(1.dp, PcBorderSubtle),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Alterar PIN", color = Color.White, fontSize = 12.sp)
                    }
                }

                if (parentalState.securityQuestion.isNotBlank()) {
                    TextButton(
                        onClick = { showRecoveryDialog = true },
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text("Esqueci o PIN (recuperar com segurança)", color = PcTextSecondary, fontSize = 12.sp)
                    }
                }
            }
        }
    }

    if (showSetupDialog) {
        var pin by remember { mutableStateOf("") }
        var confirm by remember { mutableStateOf("") }
        var question by remember { mutableStateOf("Nome do primeiro animal de estimação?") }
        var answer by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            containerColor = PcBgGraphite,
            onDismissRequest = { showSetupDialog = false },
            title = { Text("Configurar Controle Parental", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Crie um PIN numérico de 4 a 6 dígitos para proteger conteúdos adultos.", color = PcTextSecondary, fontSize = 12.sp)
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) pin = it },
                        label = { Text("Novo PIN (4 a 6 dígitos)") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = confirm,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) confirm = it },
                        label = { Text("Confirmar PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = question,
                        onValueChange = { question = it },
                        label = { Text("Pergunta de recuperação") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = answer,
                        onValueChange = { answer = it },
                        label = { Text("Resposta secreta") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                    error?.let { Text(it, color = WebplayStatusOffline, fontSize = 12.sp) }
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = PcAccentRed),
                    onClick = {
                        val res = onSetupPin(pin, confirm, question, answer)
                        if (res.isSuccess) {
                            statusFeedback = "PIN criado e Controle Parental ativado."
                            showSetupDialog = false
                        } else {
                            error = res.exceptionOrNull()?.message
                        }
                    }
                ) { Text("Salvar e Ativar", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { showSetupDialog = false }) { Text("Cancelar", color = PcTextSecondary) }
            }
        )
    }

    if (showDisablePinDialog) {
        PinVerificationDialog(
            title = "Desativar Controle Parental",
            subtitle = "Informe o PIN atual para desativar a proteção.",
            onVerifyPin = { enteredPin ->
                val res = onToggleEnabled(false, enteredPin)
                if (res.isSuccess) {
                    statusFeedback = "Controle Parental desativado."
                    true
                } else false
            },
            onDismiss = { showDisablePinDialog = false },
            onForgotPin = {
                showDisablePinDialog = false
                showRecoveryDialog = true
            }
        )
    }

    if (showUnlockDialog) {
        PinVerificationDialog(
            title = "Desbloquear Conteúdo Adulto",
            subtitle = "Informe o PIN para liberar temporariamente nesta sessão.",
            onVerifyPin = { enteredPin ->
                val ok = onUnlockTemporarily(enteredPin)
                if (ok) statusFeedback = "Sessão desbloqueada temporariamente."
                ok
            },
            onDismiss = { showUnlockDialog = false },
            onForgotPin = {
                showUnlockDialog = false
                showRecoveryDialog = true
            }
        )
    }

    if (showChangePinDialog) {
        var currentPin by remember { mutableStateOf("") }
        var newPin by remember { mutableStateOf("") }
        var confirmNew by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            containerColor = PcBgGraphite,
            onDismissRequest = { showChangePinDialog = false },
            title = { Text("Alterar PIN", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = currentPin,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) currentPin = it },
                        label = { Text("PIN atual") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) newPin = it },
                        label = { Text("Novo PIN (4 a 6 dígitos)") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = confirmNew,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) confirmNew = it },
                        label = { Text("Confirmar novo PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true
                    )
                    error?.let { Text(it, color = WebplayStatusOffline, fontSize = 12.sp) }
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = PcAccentRed),
                    onClick = {
                        val res = onChangePin(currentPin, newPin, confirmNew)
                        if (res.isSuccess) {
                            statusFeedback = "PIN alterado com sucesso."
                            showChangePinDialog = false
                        } else {
                            error = res.exceptionOrNull()?.message
                        }
                    }
                ) { Text("Confirmar", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { showChangePinDialog = false }) { Text("Cancelar", color = PcTextSecondary) }
            }
        )
    }

    if (showRecoveryDialog) {
        var answer by remember { mutableStateOf("") }
        var newPin by remember { mutableStateOf("") }
        var confirmNew by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            containerColor = PcBgGraphite,
            onDismissRequest = { showRecoveryDialog = false },
            title = { Text("Redefinir PIN", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Pergunta de segurança: ${parentalState.securityQuestion.ifBlank { "Não configurada" }}",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    OutlinedTextField(
                        value = answer,
                        onValueChange = { answer = it },
                        label = { Text("Resposta secreta") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) newPin = it },
                        label = { Text("Novo PIN (4 a 6 dígitos)") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = confirmNew,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) confirmNew = it },
                        label = { Text("Confirmar novo PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true
                    )
                    error?.let { Text(it, color = WebplayStatusOffline, fontSize = 12.sp) }
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = PcAccentRed),
                    onClick = {
                        val res = onResetPinWithRecovery(answer, newPin, confirmNew)
                        if (res.isSuccess) {
                            statusFeedback = "PIN redefinido com sucesso."
                            showRecoveryDialog = false
                        } else {
                            error = res.exceptionOrNull()?.message
                        }
                    }
                ) { Text("Redefinir PIN", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { showRecoveryDialog = false }) { Text("Cancelar", color = PcTextSecondary) }
            }
        )
    }
}

@Composable
fun PinVerificationDialog(
    title: String,
    subtitle: String,
    onVerifyPin: (String) -> Boolean,
    onDismiss: () -> Unit,
    onForgotPin: (() -> Unit)? = null
) {
    var pin by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        containerColor = PcBgGraphite,
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = PcAccentRed, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            }
        },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(subtitle, color = PcTextSecondary, fontSize = 12.sp)

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(PcBgGraphiteLight, RoundedCornerShape(8.dp))
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (pin.isEmpty()) "••••" else "•".repeat(pin.length),
                        color = if (pin.isEmpty()) PcTextSecondary else Color.White,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 6.sp
                    )
                }

                errorMsg?.let {
                    Text(it, color = WebplayStatusOffline, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }

                val rows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf("C", "0", "DEL")
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    rows.forEach { row ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            row.forEach { key ->
                                PinKeypadButton(
                                    label = key,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        errorMsg = null
                                        when (key) {
                                            "C" -> pin = ""
                                            "DEL" -> if (pin.isNotEmpty()) pin = pin.dropLast(1)
                                            else -> if (pin.length < 6) pin += key
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                if (onForgotPin != null) {
                    TextButton(onClick = onForgotPin) {
                        Text("Esqueci o PIN", color = PcTextSecondary, fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = PcAccentRed),
                enabled = pin.length in 4..6,
                onClick = {
                    if (onVerifyPin(pin)) {
                        onDismiss()
                    } else {
                        errorMsg = "PIN incorreto. Tente novamente."
                        pin = ""
                    }
                }
            ) { Text("Confirmar", color = Color.White, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar", color = PcTextSecondary) }
        }
    )
}

@Composable
private fun PinKeypadButton(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(8.dp),
        color = if (isFocused) PcAccentRed else PcBgGraphiteLight,
        border = BorderStroke(if (isFocused) 2.dp else 1.dp, if (isFocused) Color.White else PcBorderSubtle),
        modifier = modifier.height(44.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (label == "DEL") {
                Icon(Icons.Default.Backspace, contentDescription = "Apagar", tint = Color.White, modifier = Modifier.size(18.dp))
            } else {
                Text(label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
