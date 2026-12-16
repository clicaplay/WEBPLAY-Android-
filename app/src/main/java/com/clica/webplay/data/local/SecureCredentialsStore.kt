package com.clica.webplay.data.local

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class SecureCredentialsStore(context: Context) {

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "webplay_credentials_aes_gcm_v1"
        private const val SECURE_PREFS_NAME = "webplay_secure_vault"
        private const val GCM_IV_LENGTH = 12
        private const val GCM_TAG_LENGTH_BITS = 128

        const val KEY_SERVER_URL = "iptv_server_url"
        const val KEY_USERNAME = "iptv_username"
        const val KEY_PASSWORD = "iptv_password"
        const val KEY_PARENTAL_PIN = "parental_pin"
    }

    private val securePrefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(SECURE_PREFS_NAME, Context.MODE_PRIVATE)

    fun putSecret(key: String, plainValue: String?) {
        if (plainValue.isNullOrEmpty()) {
            securePrefs.edit().remove(key).apply()
            return
        }
        val encrypted = encrypt(plainValue)
        securePrefs.edit().putString(key, encrypted).apply()
    }

    fun getSecret(key: String): String? {
        val stored = securePrefs.getString(key, null) ?: return null
        return runCatching { decrypt(stored) }.getOrNull()
    }

    fun clearAll() {
        securePrefs.edit().clear().apply()
    }

    fun migrateFromLegacyPlaintextPrefs(
        legacyPrefs: SharedPreferences,
        keysToMigrate: List<String> = listOf(KEY_SERVER_URL, KEY_USERNAME, KEY_PASSWORD, KEY_PARENTAL_PIN)
    ) {
        val editor = legacyPrefs.edit()
        var migratedAny = false

        for (key in keysToMigrate) {
            val legacyValue = legacyPrefs.getString(key, null)
            if (!legacyValue.isNullOrEmpty()) {
                putSecret(key, legacyValue)
                editor.remove(key)
                migratedAny = true
            }
        }

        if (migratedAny) {
            editor.apply()
        }
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existingEntry = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existingEntry != null) {
            return existingEntry.secretKey
        }

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()

        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun encrypt(plainText: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val cipherText = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))

        val combined = ByteBuffer.allocate(iv.size + cipherText.size)
            .put(iv)
            .put(cipherText)
            .array()

        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decrypt(encodedPayload: String): String {
        val combined = Base64.decode(encodedPayload, Base64.NO_WRAP)
        val buffer = ByteBuffer.wrap(combined)

        val iv = ByteArray(GCM_IV_LENGTH)
        buffer.get(iv)

        val cipherText = ByteArray(buffer.remaining())
        buffer.get(cipherText)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val spec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), spec)

        val plainBytes = cipher.doFinal(cipherText)
        return String(plainBytes, StandardCharsets.UTF_8)
    }
}
