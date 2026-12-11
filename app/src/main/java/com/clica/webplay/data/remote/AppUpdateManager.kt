package com.clica.webplay.data.remote

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class AppReleaseInfo(
    val versionCode: Int,
    val versionName: String,
    val minVersionCode: Int,
    val isMandatory: Boolean,
    val apkUrl: String,
    val sha256: String,
    val fileSizeBytes: Long,
    val changelog: String
)

sealed class UpdateCheckResult {
    data class Available(val release: AppReleaseInfo) : UpdateCheckResult()
    data class UpToDate(val currentVersionName: String, val currentVersionCode: Int) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
    data object Skipped : UpdateCheckResult()
}

object AppUpdateManager {
    private const val UPDATE_ENDPOINT_URL = "https://webplay.clica.my/api/app-version.php"
    private const val PREFS_NAME = "webplay_update_prefs"
    private const val KEY_LAST_CHECK_MS = "last_check_ms"
    private const val KEY_SNOOZED_VERSION = "snoozed_version_code"
    private const val KEY_SNOOZED_UNTIL_MS = "snoozed_until_ms"
    private const val AUTO_CHECK_COOLDOWN_MS = 6L * 60L * 60L * 1000L // 6 horas
    private const val SNOOZE_DURATION_MS = 24L * 60L * 60L * 1000L // 24 horas

    fun getInstalledVersionCode(context: Context): Int {
        return runCatching {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode.toInt()
            } else {
                @Suppress("DEPRECATION")
                info.versionCode
            }
        }.getOrDefault(1)
    }

    fun getInstalledVersionName(context: Context): String {
        return runCatching {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
            info.versionName ?: "1.0.0"
        }.getOrDefault("1.0.0")
    }

    fun snoozeOptionalUpdate(context: Context, versionCode: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putInt(KEY_SNOOZED_VERSION, versionCode)
            .putLong(KEY_SNOOZED_UNTIL_MS, System.currentTimeMillis() + SNOOZE_DURATION_MS)
            .apply()
    }

    suspend fun checkForUpdate(context: Context, force: Boolean = false): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            if (!force) {
                val lastCheck = prefs.getLong(KEY_LAST_CHECK_MS, 0L)
                if (now - lastCheck < AUTO_CHECK_COOLDOWN_MS) {
                    return@withContext UpdateCheckResult.Skipped
                }
            }

            val localCode = getInstalledVersionCode(context)
            val localName = getInstalledVersionName(context)

            var conn: HttpURLConnection? = null
            try {
                val url = URL(UPDATE_ENDPOINT_URL)
                if (!url.protocol.equals("https", ignoreCase = true)) {
                    return@withContext UpdateCheckResult.Error("Endpoint de atualização precisa usar HTTPS.")
                }
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8_000
                    readTimeout = 10_000
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "WEBPLAY/$localName")
                }

                val code = conn.responseCode
                if (code !in 200..299) {
                    return@withContext UpdateCheckResult.Error("Servidor retornou HTTP $code.")
                }

                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                prefs.edit().putLong(KEY_LAST_CHECK_MS, now).apply()

                if (!json.optBoolean("ok", false) || !json.optBoolean("has_release", false)) {
                    return@withContext UpdateCheckResult.UpToDate(localName, localCode)
                }

                val remoteCode = json.optInt("version_code", 0)
                val remoteName = json.optString("version_name", "").trim()
                val minCode = json.optInt("min_version_code", 1)
                val apkUrl = json.optString("apk_url", "").trim()
                val sha256 = json.optString("sha256", "").trim().lowercase()
                val fileSize = json.optLong("file_size_bytes", 0L)
                val changelog = json.optString("changelog", "").trim()
                val rawMandatory = json.optBoolean("is_mandatory", false)

                if (remoteCode <= localCode || remoteName.isBlank() || !apkUrl.startsWith("https://", ignoreCase = true)) {
                    return@withContext UpdateCheckResult.UpToDate(localName, localCode)
                }

                val effectiveMandatory = rawMandatory || localCode < minCode
                if (!force && !effectiveMandatory) {
                    val snoozedVer = prefs.getInt(KEY_SNOOZED_VERSION, -1)
                    val snoozedUntil = prefs.getLong(KEY_SNOOZED_UNTIL_MS, 0L)
                    if (snoozedVer == remoteCode && now < snoozedUntil) {
                        return@withContext UpdateCheckResult.Skipped
                    }
                }

                UpdateCheckResult.Available(
                    AppReleaseInfo(
                        versionCode = remoteCode,
                        versionName = remoteName,
                        minVersionCode = minCode,
                        isMandatory = effectiveMandatory,
                        apkUrl = apkUrl,
                        sha256 = sha256,
                        fileSizeBytes = fileSize,
                        changelog = changelog
                    )
                )
            } catch (e: Exception) {
                UpdateCheckResult.Error(e.message ?: "Falha ao verificar atualizações.")
            } finally {
                conn?.disconnect()
            }
        }

    fun openDownloadInBrowser(context: Context, apkUrl: String): Result<Unit> {
        if (!apkUrl.startsWith("https://", ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("O link de atualização deve usar HTTPS."))
        }
        return runCatching {
            val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl)).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(browserIntent)
        }
    }
}
