package com.clica.webplay.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import java.security.SecureRandom

data class ParentalControlState(
    val isEnabled: Boolean = true,
    val hasPin: Boolean = true,
    val isTemporarilyUnlocked: Boolean = false,
    val securityQuestion: String = "",
    val isUsingDefaultPin: Boolean = false,
    val lockedChannelKeys: Set<String> = emptySet()
) {
    val isLocked: Boolean
        get() = isEnabled && hasPin && !isTemporarilyUnlocked
}

class ParentalControlManager(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("webplay_parental_secure", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<ParentalControlState> = _state.asStateFlow()

    private fun loadInitialState(): ParentalControlState {
        val storedHash = prefs.getString(KEY_PIN_HASH, null)
        val storedSalt = prefs.getString(KEY_PIN_SALT, null)
        if (storedHash.isNullOrBlank() || storedSalt.isNullOrBlank()) {
            // Primeira execução ou atualização sem PIN configurado: já inicia bloqueado com PIN padrão 0000
            val defaultSalt = generateSalt()
            val defaultHash = hashWithSalt(DEFAULT_PIN, defaultSalt)
            prefs.edit()
                .putString(KEY_PIN_SALT, defaultSalt)
                .putString(KEY_PIN_HASH, defaultHash)
                .putBoolean(KEY_ENABLED, true)
                .putBoolean(KEY_USING_DEFAULT_PIN, true)
                .apply()
            return ParentalControlState(
                isEnabled = true,
                hasPin = true,
                isTemporarilyUnlocked = false,
                securityQuestion = "",
                isUsingDefaultPin = true
            )
        }

        val enabled = prefs.getBoolean(KEY_ENABLED, true)
        val question = prefs.getString(KEY_RECOVERY_QUESTION, "") ?: ""
        val usingDefaultPin = prefs.getBoolean(KEY_USING_DEFAULT_PIN, false)
        val lockedChannels = prefs.getStringSet(KEY_LOCKED_CHANNELS, emptySet())
            ?.filter { it.isNotBlank() }
            ?.toSet()
            .orEmpty()
        return ParentalControlState(
            isEnabled = enabled,
            hasPin = true,
            isTemporarilyUnlocked = false,
            securityQuestion = question,
            isUsingDefaultPin = usingDefaultPin,
            lockedChannelKeys = lockedChannels
        )
    }

    fun isValidPinFormat(pin: String): Boolean {
        return pin.length in 4..6 && pin.all { it.isDigit() }
    }

    fun setupPin(
        pin: String,
        confirmPin: String,
        securityQuestion: String,
        securityAnswer: String,
        enableImmediately: Boolean = true
    ): Result<Unit> {
        if (!isValidPinFormat(pin)) {
            return Result.failure(IllegalArgumentException("O PIN deve ter entre 4 e 6 dígitos numéricos."))
        }
        if (pin != confirmPin) {
            return Result.failure(IllegalArgumentException("Os PINs informados não coincidem."))
        }
        val cleanQuestion = securityQuestion.trim()
        val cleanAnswer = securityAnswer.trim().lowercase()
        if (cleanQuestion.length < 4 || cleanAnswer.length < 2) {
            return Result.failure(IllegalArgumentException("Informe uma pergunta e resposta de recuperação válidas."))
        }

        val pinSalt = generateSalt()
        val pinHash = hashWithSalt(pin, pinSalt)
        val ansSalt = generateSalt()
        val ansHash = hashWithSalt(cleanAnswer, ansSalt)

        prefs.edit()
            .putString(KEY_PIN_SALT, pinSalt)
            .putString(KEY_PIN_HASH, pinHash)
            .putString(KEY_RECOVERY_QUESTION, cleanQuestion)
            .putString(KEY_RECOVERY_SALT, ansSalt)
            .putString(KEY_RECOVERY_HASH, ansHash)
            .putBoolean(KEY_ENABLED, enableImmediately)
            .putBoolean(KEY_USING_DEFAULT_PIN, false)
            .apply()

        _state.value = ParentalControlState(
            isEnabled = enableImmediately,
            hasPin = true,
            isTemporarilyUnlocked = false,
            securityQuestion = cleanQuestion,
            isUsingDefaultPin = false
        )
        return Result.success(Unit)
    }

    fun verifyPin(pin: String): Boolean {
        val salt = prefs.getString(KEY_PIN_SALT, null) ?: return false
        val expectedHash = prefs.getString(KEY_PIN_HASH, null) ?: return false
        if (!isValidPinFormat(pin)) return false
        return constantTimeEquals(hashWithSalt(pin, salt), expectedHash)
    }

    fun setEnabled(enabled: Boolean, currentPin: String? = null): Result<Unit> {
        if (!_state.value.hasPin) {
            return Result.failure(IllegalStateException("Crie um PIN antes de ativar o Controle Parental."))
        }
        if (!enabled && (currentPin == null || !verifyPin(currentPin))) {
            return Result.failure(IllegalArgumentException("PIN atual incorreto."))
        }
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        _state.value = _state.value.copy(
            isEnabled = enabled,
            isTemporarilyUnlocked = false
        )
        return Result.success(Unit)
    }

    fun changePin(currentPin: String, newPin: String, confirmNewPin: String): Result<Unit> {
        if (!verifyPin(currentPin)) {
            return Result.failure(IllegalArgumentException("PIN atual incorreto."))
        }
        if (!isValidPinFormat(newPin)) {
            return Result.failure(IllegalArgumentException("O novo PIN deve ter entre 4 e 6 dígitos."))
        }
        if (newPin != confirmNewPin) {
            return Result.failure(IllegalArgumentException("A confirmação do novo PIN não coincide."))
        }

        val newSalt = generateSalt()
        val newHash = hashWithSalt(newPin, newSalt)
        prefs.edit()
            .putString(KEY_PIN_SALT, newSalt)
            .putString(KEY_PIN_HASH, newHash)
            .putBoolean(KEY_USING_DEFAULT_PIN, false)
            .apply()
        _state.value = _state.value.copy(isUsingDefaultPin = false)
        return Result.success(Unit)
    }

    fun resetPinWithRecovery(securityAnswer: String, newPin: String, confirmNewPin: String): Result<Unit> {
        val ansSalt = prefs.getString(KEY_RECOVERY_SALT, null)
            ?: return Result.failure(IllegalStateException("Nenhuma pergunta de recuperação configurada."))
        val expectedAnsHash = prefs.getString(KEY_RECOVERY_HASH, null)
            ?: return Result.failure(IllegalStateException("Nenhuma pergunta de recuperação configurada."))

        val cleanAnswer = securityAnswer.trim().lowercase()
        if (!constantTimeEquals(hashWithSalt(cleanAnswer, ansSalt), expectedAnsHash)) {
            return Result.failure(IllegalArgumentException("Resposta de recuperação incorreta."))
        }
        if (!isValidPinFormat(newPin)) {
            return Result.failure(IllegalArgumentException("O novo PIN deve ter entre 4 e 6 dígitos."))
        }
        if (newPin != confirmNewPin) {
            return Result.failure(IllegalArgumentException("A confirmação do novo PIN não coincide."))
        }

        val newSalt = generateSalt()
        val newHash = hashWithSalt(newPin, newSalt)
        prefs.edit()
            .putString(KEY_PIN_SALT, newSalt)
            .putString(KEY_PIN_HASH, newHash)
            .putBoolean(KEY_USING_DEFAULT_PIN, false)
            .apply()
        _state.value = _state.value.copy(isUsingDefaultPin = false)
        return Result.success(Unit)
    }

    fun unlockTemporarily(pin: String): Boolean {
        if (!verifyPin(pin)) return false
        _state.value = _state.value.copy(isTemporarilyUnlocked = true)
        return true
    }

    fun lockNow() {
        _state.value = _state.value.copy(isTemporarilyUnlocked = false)
    }

    fun isChannelLocked(channelKey: String): Boolean {
        val clean = channelKey.trim()
        return clean.isNotBlank() && clean in _state.value.lockedChannelKeys
    }

    fun toggleChannelLocked(channelKey: String): Boolean {
        val clean = channelKey.trim()
        if (clean.isBlank()) return false
        val current = _state.value.lockedChannelKeys.toMutableSet()
        val nowLocked = if (clean in current) {
            current.remove(clean)
            false
        } else {
            current.add(clean)
            true
        }
        prefs.edit().putStringSet(KEY_LOCKED_CHANNELS, current.toSet()).apply()
        _state.value = _state.value.copy(lockedChannelKeys = current.toSet())
        return nowLocked
    }

    fun unlockAllChannels() {
        prefs.edit().remove(KEY_LOCKED_CHANNELS).apply()
        _state.value = _state.value.copy(lockedChannelKeys = emptySet())
    }

    private fun generateSalt(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun hashWithSalt(value: String, salt: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val hashBytes = digest.digest("$salt:$value".toByteArray(Charsets.UTF_8))
        return hashBytes.joinToString("") { "%02x".format(it) }
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) {
            diff = diff or (a[i].code xor b[i].code)
        }
        return diff == 0
    }

    companion object {
        private const val KEY_ENABLED = "parental_enabled"
        private const val KEY_PIN_SALT = "parental_pin_salt"
        private const val KEY_PIN_HASH = "parental_pin_hash"
        private const val KEY_RECOVERY_QUESTION = "parental_recovery_q"
        private const val KEY_RECOVERY_SALT = "parental_recovery_salt"
        private const val KEY_RECOVERY_HASH = "parental_recovery_hash"
        private const val KEY_USING_DEFAULT_PIN = "parental_using_default_pin"
        private const val KEY_LOCKED_CHANNELS = "parental_locked_channels"
        const val DEFAULT_PIN = "0000"
    }
}
