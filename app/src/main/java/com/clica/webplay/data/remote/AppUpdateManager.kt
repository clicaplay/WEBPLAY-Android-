package com.clica.webplay.data.remote

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.clica.webplay.data.network.WebplayResilientDns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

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

sealed class ApkDownloadState {
    data object Idle : ApkDownloadState()
    data class Downloading(
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val progressPercent: Int?
    ) : ApkDownloadState()
    data object Verifying : ApkDownloadState()
    data class ReadyToInstall(
        val apkFile: File,
        val verifiedVersionName: String,
        val verifiedVersionCode: Int
    ) : ApkDownloadState()
    data class Failed(
        val message: String,
        val canFallbackToExternal: Boolean = true
    ) : ApkDownloadState()
}

object AppUpdateManager {
    private const val UPDATE_ENDPOINT_URL = "https://webplay.clica.my/api/app-version.php"
    const val DOWNLOADER_PACKAGE_NAME = "com.esaba.downloader"
    private const val APK_MIME_TYPE = "application/vnd.android.package-archive"

    private const val PREFS_NAME = "webplay_update_prefs"
    private const val KEY_LAST_CHECK_MS = "last_check_ms"
    private const val KEY_SNOOZED_VERSION = "snoozed_version_code"
    private const val KEY_SNOOZED_UNTIL_MS = "snoozed_until_ms"
    private const val AUTO_CHECK_COOLDOWN_MS = 6L * 60L * 60L * 1000L // 6 horas
    private const val SNOOZE_DURATION_MS = 24L * 60L * 60L * 1000L // 24 horas

    fun getInstalledVersionCode(context: Context): Int {
        return runCatching {
            val info = getPackageInfoCompat(context.packageManager, context.packageName, 0)
            extractVersionCode(info)
        }.getOrDefault(1)
    }

    fun getInstalledVersionName(context: Context): String {
        return runCatching {
            val info = getPackageInfoCompat(context.packageManager, context.packageName, 0)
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

    /**
     * Detecta de forma segura se o aplicativo Downloader (AFTVnews) está instalado e habilitado.
     */
    fun isDownloaderInstalled(context: Context): Boolean {
        return runCatching {
            val info = getPackageInfoCompat(context.packageManager, DOWNLOADER_PACKAGE_NAME, 0)
            info.applicationInfo?.enabled != false
        }.getOrDefault(false)
    }

    /**
     * Verifica se o Android permite que o WEBPLAY solicite a instalação de pacotes APK.
     */
    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
        } else {
            true
        }
    }

    /**
     * Abre diretamente a tela de autorização "Instalar apps desconhecidos" para o WEBPLAY.
     */
    fun openUnknownAppSourcesSettings(context: Context): Result<Unit> {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val specificIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (specificIntent.resolveActivity(context.packageManager) != null) {
                    context.startActivity(specificIntent)
                    return@runCatching
                }
            }
            val securityIntent = Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(securityIntent)
        }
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
                conn = WebplayResilientDns.openResilientConnection(
                    urlString = UPDATE_ENDPOINT_URL,
                    connectTimeoutMs = 8_000,
                    readTimeoutMs = 10_000
                ).apply {
                    requestMethod = "GET"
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
                val sha256 = json.optString("sha256", "").trim().lowercase(Locale.ROOT)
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

    /**
     * Camada 1: Baixa o APK via HTTPS em cache interno, valida integridade SHA-256,
     * packageName, versionCode e assinatura digital antes de liberar a instalação.
     */
    suspend fun downloadAndVerifyApk(
        context: Context,
        release: AppReleaseInfo,
        onProgress: (ApkDownloadState) -> Unit
    ): ApkDownloadState = withContext(Dispatchers.IO) {
        if (!release.apkUrl.startsWith("https://", ignoreCase = true)) {
            val err = ApkDownloadState.Failed("O link de atualização precisa usar HTTPS.", canFallbackToExternal = false)
            onProgress(err)
            return@withContext err
        }

        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        // Remove APKs antigos do cache para economizar espaço em TV Boxes
        updatesDir.listFiles()?.forEach { stale ->
            if (stale.name != "webplay_v${release.versionCode}.apk") {
                runCatching { stale.delete() }
            }
        }

        val finalApk = File(updatesDir, "webplay_v${release.versionCode}.apk")
        val tempPart = File(updatesDir, "webplay_v${release.versionCode}.apk.part")

        // Se já existe um APK validado em cache para esta exata versão, reutiliza após revalidar
        if (finalApk.exists() && finalApk.length() > 100_000L) {
            val cachedValidation = validateDownloadedApkFile(context, finalApk, release, precomputedSha256 = null)
            if (cachedValidation is ApkDownloadState.ReadyToInstall) {
                onProgress(cachedValidation)
                return@withContext cachedValidation
            } else {
                runCatching { finalApk.delete() }
            }
        }

        runCatching { tempPart.delete() }
        onProgress(ApkDownloadState.Downloading(0L, release.fileSizeBytes.coerceAtLeast(0L), 0))

        var conn: HttpURLConnection? = null
        try {
            conn = openHttpsWithRedirects(release.apkUrl, getInstalledVersionName(context))
            val httpCode = conn.responseCode
            if (httpCode !in 200..299) {
                val err = ApkDownloadState.Failed("Falha ao baixar atualização (HTTP $httpCode).")
                onProgress(err)
                return@withContext err
            }

            val contentLength = conn.contentLengthLong.takeIf { it > 0L } ?: release.fileSizeBytes.coerceAtLeast(0L)
            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            var lastEmitMs = 0L

            conn.inputStream.use { input ->
                FileOutputStream(tempPart).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        if (read > 0) {
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            downloaded += read

                            val now = System.currentTimeMillis()
                            if (now - lastEmitMs >= 150L) {
                                lastEmitMs = now
                                val pct = if (contentLength > 0L) {
                                    ((downloaded * 100L) / contentLength).toInt().coerceIn(0, 99)
                                } else {
                                    null
                                }
                                onProgress(ApkDownloadState.Downloading(downloaded, contentLength, pct))
                            }
                        }
                    }
                    output.flush()
                }
            }

            onProgress(ApkDownloadState.Verifying)
            val computedSha256 = digest.digest().joinToString("") { "%02x".format(it) }

            val verificationResult = validateDownloadedApkFile(
                context = context,
                apkFile = tempPart,
                release = release,
                precomputedSha256 = computedSha256
            )

            if (verificationResult !is ApkDownloadState.ReadyToInstall) {
                runCatching { tempPart.delete() }
                onProgress(verificationResult)
                return@withContext verificationResult
            }

            if (finalApk.exists()) {
                runCatching { finalApk.delete() }
            }
            if (!tempPart.renameTo(finalApk)) {
                tempPart.copyTo(finalApk, overwrite = true)
                runCatching { tempPart.delete() }
            }

            val finalReady = ApkDownloadState.ReadyToInstall(
                apkFile = finalApk,
                verifiedVersionName = verificationResult.verifiedVersionName,
                verifiedVersionCode = verificationResult.verifiedVersionCode
            )
            onProgress(finalReady)
            finalReady
        } catch (e: kotlinx.coroutines.CancellationException) {
            runCatching { tempPart.delete() }
            throw e
        } catch (e: Throwable) {
            runCatching { tempPart.delete() }
            val err = ApkDownloadState.Failed(
                message = "Erro no download: ${e.message ?: "conexão interrompida"}."
            )
            onProgress(err)
            err
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Valida tamanho, hash SHA-256, packageName, versionCode e assinatura digital do APK.
     */
    private fun validateDownloadedApkFile(
        context: Context,
        apkFile: File,
        release: AppReleaseInfo,
        precomputedSha256: String?
    ): ApkDownloadState {
        if (!apkFile.exists() || apkFile.length() < 100_000L) {
            return ApkDownloadState.Failed("Arquivo de atualização incompleto ou inválido.")
        }

        if (release.fileSizeBytes > 0L && apkFile.length() != release.fileSizeBytes) {
            return ApkDownloadState.Failed("Tamanho do APK divergente do esperado pelo servidor.")
        }

        val expectedSha = release.sha256.trim().lowercase(Locale.ROOT)
        if (expectedSha.isNotBlank()) {
            val actualSha = precomputedSha256 ?: computeFileSha256(apkFile)
            if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                return ApkDownloadState.Failed("Falha na verificação de integridade (SHA-256 inválido).")
            }
        }

        val pm = context.packageManager
        val signingFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }

        val archiveInfo = getPackageArchiveInfoCompat(pm, apkFile.absolutePath, signingFlag)
            ?: return ApkDownloadState.Failed("Não foi possível ler o pacote APK baixado.")

        if (archiveInfo.packageName != context.packageName) {
            return ApkDownloadState.Failed(
                "Pacote incompatível (${archiveInfo.packageName}).",
                canFallbackToExternal = false
            )
        }

        val localCode = getInstalledVersionCode(context)
        val archiveCode = extractVersionCode(archiveInfo)
        if (archiveCode <= localCode) {
            return ApkDownloadState.Failed(
                "A versão do arquivo ($archiveCode) não é mais recente que a instalada ($localCode).",
                canFallbackToExternal = false
            )
        }

        // Valida compatibilidade da assinatura digital para garantir atualização sem perda de dados
        val installedSigners = runCatching {
            val installedInfo = getPackageInfoCompat(pm, context.packageName, signingFlag)
            extractSigningCertDigests(installedInfo)
        }.getOrDefault(emptySet())

        val archiveSigners = extractSigningCertDigests(archiveInfo)
        if (installedSigners.isNotEmpty() && archiveSigners.isNotEmpty()) {
            val hasMatchingSignature = installedSigners.intersect(archiveSigners).isNotEmpty()
            if (!hasMatchingSignature) {
                return ApkDownloadState.Failed(
                    "Assinatura digital incompatível com o WEBPLAY instalado. Atualização bloqueada para proteger seus dados.",
                    canFallbackToExternal = false
                )
            }
        }

        return ApkDownloadState.ReadyToInstall(
            apkFile = apkFile,
            verifiedVersionName = archiveInfo.versionName ?: release.versionName,
            verifiedVersionCode = archiveCode
        )
    }

    /**
     * Dispara o instalador nativo do Android via FileProvider (preserva todos os dados do app).
     */
    fun launchNativeApkInstaller(context: Context, apkFile: File): Result<Unit> {
        return runCatching {
            if (!apkFile.exists()) {
                throw IllegalStateException("Arquivo APK não encontrado no cache.")
            }
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, APK_MIME_TYPE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(installIntent)
        }
    }

    /**
     * Camada 2: Abre diretamente o aplicativo Downloader (AFTVnews) com o endereço HTTPS do APK.
     */
    fun openDownloadInDownloader(context: Context, apkUrl: String): Result<Unit> {
        if (!apkUrl.startsWith("https://", ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("O link de atualização deve usar HTTPS."))
        }
        return runCatching {
            val downloaderIntent = Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl)).apply {
                setPackage(DOWNLOADER_PACKAGE_NAME)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (downloaderIntent.resolveActivity(context.packageManager) == null) {
                throw IllegalStateException("Downloader não está instalado neste dispositivo.")
            }
            context.startActivity(downloaderIntent)
        }
    }

    /**
     * Camada 3: Abre o link HTTPS do APK no navegador padrão (fallback para smartphones/tablets).
     */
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

    private fun openHttpsWithRedirects(
        initialUrl: String,
        versionName: String,
        redirectsLeft: Int = 5
    ): HttpURLConnection {
        val parsed = URL(initialUrl)
        if (!parsed.protocol.equals("https", ignoreCase = true)) {
            throw SecurityException("Apenas endereços HTTPS são permitidos para atualização.")
        }
        val conn = WebplayResilientDns.openResilientConnection(
            urlString = initialUrl,
            connectTimeoutMs = 12_000,
            readTimeoutMs = 45_000
        ).apply {
            requestMethod = "GET"
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/vnd.android.package-archive, application/octet-stream, */*")
            setRequestProperty("User-Agent", "WEBPLAY/$versionName")
        }

        val code = conn.responseCode
        if (code in 301..308 && redirectsLeft > 0) {
            val location = conn.getHeaderField("Location")
            conn.disconnect()
            if (!location.isNullOrBlank()) {
                val resolved = URL(parsed, location).toString()
                return openHttpsWithRedirects(resolved, versionName, redirectsLeft - 1)
            }
        }
        return conn
    }

    private fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read == -1) break
                if (read > 0) digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun getPackageInfoCompat(pm: PackageManager, packageName: String, flags: Int): PackageInfo {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, flags)
        }
    }

    private fun getPackageArchiveInfoCompat(pm: PackageManager, archivePath: String, flags: Int): PackageInfo? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(archivePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(archivePath, flags)
        }
    }

    private fun extractVersionCode(info: PackageInfo): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode.toInt()
        } else {
            @Suppress("DEPRECATION")
            info.versionCode
        }
    }

    private fun extractSigningCertDigests(info: PackageInfo): Set<String> {
        val rawSignatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo
            if (signingInfo == null) {
                emptyArray()
            } else if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners ?: emptyArray()
            } else {
                signingInfo.signingCertificateHistory ?: emptyArray()
            }
        } else {
            @Suppress("DEPRECATION")
            info.signatures ?: emptyArray()
        }

        if (rawSignatures.isEmpty()) return emptySet()
        return rawSignatures.mapNotNull { sig ->
            runCatching {
                val md = MessageDigest.getInstance("SHA-256")
                md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
            }.getOrNull()
        }.toSet()
    }
}
