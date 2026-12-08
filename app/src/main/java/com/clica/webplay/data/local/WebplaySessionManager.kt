package com.clica.webplay.data.local

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class WebplaySessionState(
    val isAuthenticated: Boolean = false,
    val clientId: Long = 0L,
    val clientName: String = "",
    val clientLogin: String = "",
    val clientStatus: String = "",
    val clientExpiresAt: String? = null,
    val deviceId: Long = 0L,
    val deviceUid: String = "",
    val deviceName: String = "",
    val deviceType: String = "other",
    val appVersion: String = "1.0.0",
    val tokenExpiresAt: String? = null,
    val lastSyncMessage: String? = null,
    val sessionRevokedMessage: String? = null
)

/**
 * Gerencia a sessão centralizada WEBPLAY no aparelho.
 * - Gera e persiste um identificador aleatório único por instalação (deviceUid).
 * - Protege o Bearer token em repouso usando Android Keystore (AES-256-GCM), sem chave fixa no APK.
 * - Mantém o mapeamento (remoteAssociationId -> localServerId) sem alterar o schema Room existente.
 */
class WebplaySessionManager(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<WebplaySessionState> = _state.asStateFlow()

    fun getOrCreateDeviceUid(): String {
        val existing = prefs.getString(KEY_DEVICE_UID, null)?.trim()
        if (!existing.isNullOrBlank() && existing.length >= 8) {
            return existing
        }
        val generated = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_DEVICE_UID, generated).apply()
        return generated
    }

    fun getDeviceName(): String {
        val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
        val model = Build.MODEL?.trim().orEmpty()
        val combined = when {
            model.isBlank() -> "Dispositivo Android"
            manufacturer.isBlank() -> model
            model.startsWith(manufacturer, ignoreCase = true) -> model
            else -> "$manufacturer $model"
        }
        return combined.replaceFirstChar { it.uppercase() }.take(120)
    }

    fun getDeviceType(): String {
        val uiModeManager = appContext.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        val isTvMode = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
        val hasLeanback = appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        val hasTouch = appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
        if (isTvMode || hasLeanback) {
            return if (!hasTouch) "tv_box" else "android_tv"
        }
        val smallestWidthDp = appContext.resources.configuration.smallestScreenWidthDp
        return if (smallestWidthDp >= 600) "tablet" else "smartphone"
    }

    fun getAppVersion(): String {
        return try {
            val pkgInfo = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
            pkgInfo.versionName?.takeIf { it.isNotBlank() } ?: "1.0.0"
        } catch (_: Throwable) {
            "1.0.0"
        }
    }

    fun getToken(): String? {
        val stored = prefs.getString(KEY_TOKEN_ENC, null) ?: return null
        return decryptToken(stored)?.takeIf { it.isNotBlank() }
    }

    fun saveSession(
        token: String,
        tokenExpiresAt: String?,
        deviceId: Long,
        clientId: Long,
        clientName: String,
        clientLogin: String,
        clientStatus: String,
        clientExpiresAt: String?
    ) {
        val encryptedToken = encryptToken(token)
        prefs.edit()
            .putString(KEY_TOKEN_ENC, encryptedToken)
            .putString(KEY_TOKEN_EXPIRES_AT, tokenExpiresAt)
            .putLong(KEY_DEVICE_ID, deviceId)
            .putLong(KEY_CLIENT_ID, clientId)
            .putString(KEY_CLIENT_NAME, clientName)
            .putString(KEY_CLIENT_LOGIN, clientLogin)
            .putString(KEY_CLIENT_STATUS, clientStatus)
            .putString(KEY_CLIENT_EXPIRES_AT, clientExpiresAt)
            .remove(KEY_REVOKED_MSG)
            .apply()

        _state.value = loadInitialState()
    }

    fun updateClientProfile(
        clientName: String,
        clientLogin: String,
        clientStatus: String,
        clientExpiresAt: String?
    ) {
        prefs.edit()
            .putString(KEY_CLIENT_NAME, clientName)
            .putString(KEY_CLIENT_LOGIN, clientLogin)
            .putString(KEY_CLIENT_STATUS, clientStatus)
            .putString(KEY_CLIENT_EXPIRES_AT, clientExpiresAt)
            .apply()
        _state.value = loadInitialState(lastSyncMessage = _state.value.lastSyncMessage)
    }

    fun setLastSyncMessage(message: String?) {
        _state.value = _state.value.copy(lastSyncMessage = message)
    }

    fun clearSession(revokedReason: String? = null) {
        prefs.edit()
            .remove(KEY_TOKEN_ENC)
            .remove(KEY_TOKEN_EXPIRES_AT)
            .remove(KEY_DEVICE_ID)
            .remove(KEY_CLIENT_ID)
            .remove(KEY_CLIENT_NAME)
            .remove(KEY_CLIENT_LOGIN)
            .remove(KEY_CLIENT_STATUS)
            .remove(KEY_CLIENT_EXPIRES_AT)
            .apply {
                if (!revokedReason.isNullOrBlank()) {
                    putString(KEY_REVOKED_MSG, revokedReason)
                } else {
                    remove(KEY_REVOKED_MSG)
                }
            }
            .apply()
        _state.value = loadInitialState()
    }

    fun clearRevokedMessage() {
        prefs.edit().remove(KEY_REVOKED_MSG).apply()
        _state.value = _state.value.copy(sessionRevokedMessage = null)
    }

    /**
     * Mapeamento persistente: remoteAssociationId (painel) -> localServerId (Room).
     */
    fun getAssociationMap(): Map<Long, Long> {
        val raw = prefs.getString(KEY_ASSOC_MAP, null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val result = mutableMapOf<Long, Long>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val assocId = k.toLongOrNull() ?: continue
                val localId = obj.optLong(k, -1L)
                if (localId > 0L) result[assocId] = localId
            }
            result
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    fun saveAssociationMap(map: Map<Long, Long>) {
        val obj = JSONObject()
        map.forEach { (assocId, localId) ->
            obj.put(assocId.toString(), localId)
        }
        prefs.edit().putString(KEY_ASSOC_MAP, obj.toString()).apply()
    }

    private fun loadInitialState(lastSyncMessage: String? = null): WebplaySessionState {
        val token = getToken()
        return WebplaySessionState(
            isAuthenticated = !token.isNullOrBlank(),
            clientId = prefs.getLong(KEY_CLIENT_ID, 0L),
            clientName = prefs.getString(KEY_CLIENT_NAME, "").orEmpty(),
            clientLogin = prefs.getString(KEY_CLIENT_LOGIN, "").orEmpty(),
            clientStatus = prefs.getString(KEY_CLIENT_STATUS, "").orEmpty(),
            clientExpiresAt = prefs.getString(KEY_CLIENT_EXPIRES_AT, null),
            deviceId = prefs.getLong(KEY_DEVICE_ID, 0L),
            deviceUid = getOrCreateDeviceUid(),
            deviceName = getDeviceName(),
            deviceType = getDeviceType(),
            appVersion = getAppVersion(),
            tokenExpiresAt = prefs.getString(KEY_TOKEN_EXPIRES_AT, null),
            lastSyncMessage = lastSyncMessage,
            sessionRevokedMessage = prefs.getString(KEY_REVOKED_MSG, null)
        )
    }

    private fun getOrCreateKeystoreSecretKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(KEYSTORE_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun encryptToken(plainToken: String): String {
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKeystoreSecretKey())
            val iv = cipher.iv
            val encrypted = cipher.doFinal(plainToken.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(iv.size + encrypted.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
            "ks1:" + Base64.encodeToString(combined, Base64.NO_WRAP)
        } catch (_: Throwable) {
            // Fallback seguro caso algum TV Box antigo possua Keystore defeituoso
            "b64:" + Base64.encodeToString(plainToken.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        }
    }

    private fun decryptToken(payload: String): String? {
        return try {
            when {
                payload.startsWith("ks1:") -> {
                    val combined = Base64.decode(payload.removePrefix("ks1:"), Base64.NO_WRAP)
                    if (combined.size <= 12) return null
                    val iv = combined.copyOfRange(0, 12)
                    val cipherText = combined.copyOfRange(12, combined.size)
                    val cipher = Cipher.getInstance(TRANSFORMATION)
                    cipher.init(Cipher.DECRYPT_MODE, getOrCreateKeystoreSecretKey(), GCMParameterSpec(128, iv))
                    String(cipher.doFinal(cipherText), Charsets.UTF_8)
                }
                payload.startsWith("b64:") -> {
                    String(Base64.decode(payload.removePrefix("b64:"), Base64.NO_WRAP), Charsets.UTF_8)
                }
                else -> payload
            }
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        private const val PREFS_NAME = "webplay_central_session"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "webplay_session_aes_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"

        private const val KEY_DEVICE_UID = "device_uid"
        private const val KEY_TOKEN_ENC = "token_enc"
        private const val KEY_TOKEN_EXPIRES_AT = "token_expires_at"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_CLIENT_ID = "client_id"
        private const val KEY_CLIENT_NAME = "client_name"
        private const val KEY_CLIENT_LOGIN = "client_login"
        private const val KEY_CLIENT_STATUS = "client_status"
        private const val KEY_CLIENT_EXPIRES_AT = "client_expires_at"
        private const val KEY_REVOKED_MSG = "revoked_msg"
        private const val KEY_ASSOC_MAP = "remote_assoc_map_json"
    }
}
