package com.clica.webplay.data.remote

import android.util.Base64
import android.util.Xml
import com.clica.webplay.data.local.EpgChannelMetaEntity
import com.clica.webplay.data.local.EpgProgramEntity
import com.clica.webplay.data.local.ServerEntity
import com.clica.webplay.data.util.ContentClassifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.text.Normalizer
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPInputStream
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

data class EpgTestResult(
    val success: Boolean,
    val message: String,
    val responseMs: Long,
    val isGzip: Boolean = false
)

data class EpgParseSummary(
    val channelsCount: Int,
    val programsCount: Int,
    val skippedProgramsCount: Int = 0,
    val isIncrementalFiltered: Boolean = false,
    val rawChannelsSeen: Int = 0,
    val rawProgramsSeen: Int = 0,
    val filteredOutByWindow: Int = 0,
    val invalidTimestampPrograms: Int = 0,
    val foundTvRoot: Boolean = false
)

/**
 * Filtro incremental de canais ativos no catálogo local para descartar
 * canais e programas inexistentes na lista IPTV durante o streaming XMLTV.
 */
data class ActiveEpgChannelFilter(
    val allowedNormalizedIds: Set<String> = emptySet(),
    val allowedNormalizedNames: Set<String> = emptySet(),
    val allowedChannelNumbers: Set<String> = emptySet()
) {
    val isActive: Boolean
        get() = allowedNormalizedIds.isNotEmpty() ||
            allowedNormalizedNames.isNotEmpty() ||
            allowedChannelNumbers.isNotEmpty()

    fun matchesChannel(
        normalizedId: String,
        normalizedName: String,
        cleanedNormalizedName: String,
        channelNumber: String
    ): Boolean {
        if (!isActive) return true
        return (normalizedId.isNotBlank() && normalizedId in allowedNormalizedIds) ||
            (normalizedName.isNotBlank() && normalizedName in allowedNormalizedNames) ||
            (cleanedNormalizedName.isNotBlank() && cleanedNormalizedName in allowedNormalizedNames) ||
            (channelNumber.isNotBlank() && channelNumber in allowedChannelNumbers)
    }
}

data class M3uEpgAttributes(
    val tvgId: String,
    val tvgName: String,
    val tvgChno: String
)

/**
 * Serviço de download e parse em streaming de fontes XMLTV (.xml e .xml.gz)
 * e fallback sob demanda via API Xtream (get_short_epg).
 */
class XmltvEpgService {

    suspend fun testConnection(rawUrl: String): EpgTestResult = withContext(Dispatchers.IO) {
        val urlStr = rawUrl.trim()
        if (urlStr.isBlank()) {
            return@withContext EpgTestResult(false, "Informe uma URL XMLTV válida.", 0L)
        }
        val start = System.currentTimeMillis()
        var conn: HttpURLConnection? = null
        try {
            conn = openWithFallback(urlStr, readTimeoutMs = 20_000)
            val code = conn.responseCode
            val elapsed = System.currentTimeMillis() - start
            if (code !in 200..299) {
                return@withContext EpgTestResult(false, "Servidor retornou HTTP $code.", elapsed)
            }

            val (stream, isGzip) = wrapIfGzipAndStripBom(conn.inputStream, urlStr)
            stream.use { input ->
                val parser = Xml.newPullParser()
                parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
                parser.setInput(input, null)

                var foundTvRoot = false
                var sampleChannels = 0
                var samplePrograms = 0
                var event = parser.eventType
                var inspectedTags = 0

                while (event != XmlPullParser.END_DOCUMENT && inspectedTags < 2500) {
                    if (event == XmlPullParser.START_TAG) {
                        inspectedTags++
                        when (parser.name.lowercase(Locale.US)) {
                            "tv" -> foundTvRoot = true
                            "channel" -> sampleChannels++
                            "programme" -> samplePrograms++
                        }
                        if (foundTvRoot && sampleChannels >= 20 && samplePrograms >= 5) {
                            break
                        }
                    }
                    event = parser.next()
                }

                if (!foundTvRoot) {
                    return@withContext EpgTestResult(
                        false,
                        "A URL respondeu HTTP $code, mas não contém um XMLTV válido (tag <tv> ausente).",
                        elapsed,
                        isGzip
                    )
                }

                val formatLabel = if (isGzip) "XMLTV GZIP (.xml.gz)" else "XMLTV (.xml)"
                if (sampleChannels == 0 && samplePrograms == 0) {
                    return@withContext EpgTestResult(
                        false,
                        "Servidor retornou <tv> vazio (0 canais e 0 programas • ${elapsed} ms). O xmltv.php deste servidor está sem grade; o EPG rápido por canal será usado como fallback.",
                        elapsed,
                        isGzip
                    )
                }

                return@withContext EpgTestResult(
                    true,
                    "Conexão OK ($formatLabel • ${sampleChannels}+ canais • ${samplePrograms}+ prog. • ${elapsed} ms)",
                    elapsed,
                    isGzip
                )
            }
        } catch (e: Throwable) {
            val elapsed = System.currentTimeMillis() - start
            EpgTestResult(
                false,
                "Falha ao conectar: ${e.message ?: e.javaClass.simpleName}",
                elapsed
            )
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun streamParseXmltv(
        sourceId: Long,
        rawUrl: String,
        syncRunId: Long,
        activeChannelFilter: ActiveEpgChannelFilter? = null,
        onChannelBatch: suspend (List<EpgChannelMetaEntity>) -> Unit,
        onProgramBatch: suspend (List<EpgProgramEntity>) -> Unit,
        onProgress: (channels: Int, programs: Int) -> Unit = { _, _ -> }
    ): EpgParseSummary = withContext(Dispatchers.IO) {
        val urlStr = rawUrl.trim()
        var conn: HttpURLConnection? = null
        val channelBatch = ArrayList<EpgChannelMetaEntity>(300)
        val programBatch = ArrayList<EpgProgramEntity>(500)
        var channelsCount = 0
        var programsCount = 0
        var skippedProgramsCount = 0
        var rawChannelsSeen = 0
        var rawProgramsSeen = 0
        var filteredOutByWindow = 0
        var invalidTimestampPrograms = 0
        var foundTvRoot = false

        val useIncrementalFilter = activeChannelFilter?.isActive == true
        val matchedChannelIds = HashSet<String>(512)

        val nowMs = System.currentTimeMillis()
        // Janela tolerante: últimas 2 horas até 7 dias à frente
        val minEndMs = nowMs - 2L * 3600_000L
        val maxStartMs = nowMs + 7L * 24L * 3600_000L

        try {
            conn = openWithFallback(urlStr, readTimeoutMs = 120_000)
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Servidor EPG retornou HTTP $code")
            }

            val (stream, _) = wrapIfGzipAndStripBom(conn.inputStream, urlStr)
            stream.use { input ->
                val parser = Xml.newPullParser()
                parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
                parser.setInput(input, null)

                var event = parser.eventType
                var insideChannel = false
                var insideProgramme = false

                var chId = ""
                var chName = ""
                var chNumber = ""
                var chIcon: String? = null

                var progChannelId = ""
                var progStartMs = 0L
                var progEndMs = 0L
                var progTitle = ""
                var progDesc: String? = null
                var progCat: String? = null

                while (event != XmlPullParser.END_DOCUMENT) {
                    when (event) {
                        XmlPullParser.START_TAG -> {
                            val tag = parser.name?.lowercase(Locale.US).orEmpty()
                            when {
                                tag == "tv" -> {
                                    foundTvRoot = true
                                }
                                tag == "channel" -> {
                                    rawChannelsSeen++
                                    insideChannel = true
                                    chId = parser.getAttributeValue(null, "id")?.trim().orEmpty()
                                    chName = ""
                                    chNumber = ""
                                    chIcon = null
                                }
                                insideChannel && tag == "display-name" -> {
                                    val text = safeNextText(parser).trim()
                                    if (text.isNotBlank()) {
                                        if (text.all { it.isDigit() } && chNumber.isBlank()) {
                                            chNumber = text
                                        } else if (chName.isBlank()) {
                                            chName = text
                                        }
                                    }
                                }
                                insideChannel && tag == "icon" -> {
                                    if (chIcon.isNullOrBlank()) {
                                        chIcon = parser.getAttributeValue(null, "src")?.trim()?.takeIf { it.isNotBlank() }
                                    }
                                }
                                tag == "programme" -> {
                                    rawProgramsSeen++
                                    insideProgramme = true
                                    progChannelId = parser.getAttributeValue(null, "channel")?.trim().orEmpty()
                                    progStartMs = parseXmltvTimestamp(parser.getAttributeValue(null, "start"))
                                    val parsedStop = parseXmltvTimestamp(parser.getAttributeValue(null, "stop"))
                                    progEndMs = when {
                                        parsedStop > progStartMs -> parsedStop
                                        progStartMs > 0L && parsedStop == 0L -> progStartMs + 60L * 60_000L
                                        else -> parsedStop
                                    }
                                    progTitle = ""
                                    progDesc = null
                                    progCat = null
                                }
                                insideProgramme && tag == "title" -> {
                                    if (progTitle.isBlank()) {
                                        progTitle = safeNextText(parser).trim()
                                    }
                                }
                                insideProgramme && tag == "desc" -> {
                                    if (progDesc.isNullOrBlank()) {
                                        progDesc = safeNextText(parser).trim().takeIf { it.isNotBlank() }
                                    }
                                }
                                insideProgramme && tag == "category" -> {
                                    if (progCat.isNullOrBlank()) {
                                        progCat = safeNextText(parser).trim().takeIf { it.isNotBlank() }
                                    }
                                }
                            }
                        }

                        XmlPullParser.END_TAG -> {
                            val tag = parser.name?.lowercase(Locale.US).orEmpty()
                            if (tag == "channel" && insideChannel) {
                                insideChannel = false
                                if (chId.isNotBlank()) {
                                    val finalDisplay = chName.ifBlank { chId }
                                    val normId = normalizeId(chId)
                                    val normName = normalizeName(finalDisplay)
                                    val cleanedName = normalizeName(
                                        ContentClassifier.analyzeLiveChannel(finalDisplay).displayName
                                    )
                                    val isRelevantChannel = !useIncrementalFilter ||
                                        activeChannelFilter!!.matchesChannel(normId, normName, cleanedName, chNumber)

                                    if (isRelevantChannel) {
                                        matchedChannelIds.add(normId)
                                        channelBatch.add(
                                            EpgChannelMetaEntity(
                                                sourceId = sourceId,
                                                xmltvChannelId = chId,
                                                normalizedId = normId,
                                                displayName = finalDisplay,
                                                normalizedName = cleanedName.ifBlank { normName },
                                                channelNumber = chNumber,
                                                iconUrl = chIcon,
                                                syncRunId = syncRunId
                                            )
                                        )
                                        channelsCount++
                                        if (channelBatch.size >= 300) {
                                            onChannelBatch(channelBatch.toList())
                                            channelBatch.clear()
                                            onProgress(channelsCount, programsCount)
                                        }
                                    }
                                }
                            } else if (tag == "programme" && insideProgramme) {
                                insideProgramme = false
                                val normProgChannelId = normalizeId(progChannelId)
                                val channelAllowed = !useIncrementalFilter ||
                                    matchedChannelIds.isEmpty() ||
                                    normProgChannelId in matchedChannelIds ||
                                    normProgChannelId in activeChannelFilter!!.allowedNormalizedIds

                                if (!channelAllowed) {
                                    skippedProgramsCount++
                                } else if (progStartMs <= 0L || progEndMs <= progStartMs) {
                                    invalidTimestampPrograms++
                                } else if (progEndMs < minEndMs || progStartMs > maxStartMs) {
                                    filteredOutByWindow++
                                } else if (progChannelId.isNotBlank() && progTitle.isNotBlank()) {
                                    programBatch.add(
                                        EpgProgramEntity(
                                            sourceId = sourceId,
                                            xmltvChannelId = progChannelId,
                                            normalizedChannelId = normProgChannelId,
                                            title = progTitle,
                                            description = progDesc,
                                            category = progCat,
                                            startTimeMs = progStartMs,
                                            endTimeMs = progEndMs,
                                            syncRunId = syncRunId
                                        )
                                    )
                                    programsCount++
                                    if (programBatch.size >= 500) {
                                        onProgramBatch(programBatch.toList())
                                        programBatch.clear()
                                        onProgress(channelsCount, programsCount)
                                    }
                                }
                            }
                        }
                    }
                    event = parser.next()
                }

                if (channelBatch.isNotEmpty()) {
                    onChannelBatch(channelBatch.toList())
                    channelBatch.clear()
                }
                if (programBatch.isNotEmpty()) {
                    onProgramBatch(programBatch.toList())
                    programBatch.clear()
                }
                onProgress(channelsCount, programsCount)
            }

            EpgParseSummary(
                channelsCount = channelsCount,
                programsCount = programsCount,
                skippedProgramsCount = skippedProgramsCount,
                isIncrementalFiltered = useIncrementalFilter && matchedChannelIds.isNotEmpty(),
                rawChannelsSeen = rawChannelsSeen,
                rawProgramsSeen = rawProgramsSeen,
                filteredOutByWindow = filteredOutByWindow,
                invalidTimestampPrograms = invalidTimestampPrograms,
                foundTvRoot = foundTvRoot
            )
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Fallback leve sob demanda para servidores Xtream cujo xmltv.php retorna vazio:
     * consulta player_api.php?action=get_short_epg&stream_id=... e decodifica títulos Base64.
     */
    suspend fun fetchXtreamShortEpg(
        server: ServerEntity,
        remoteStreamId: String,
        limit: Int = 4
    ): List<EpgProgramEntity> = withContext(Dispatchers.IO) {
        val streamId = remoteStreamId.trim()
        if (streamId.isBlank() || server.username.isBlank() || server.password.isBlank()) {
            return@withContext emptyList()
        }
        val cleanHost = sanitizeBaseHost(server.hostUrl) ?: return@withContext emptyList()
        val u = URLEncoder.encode(server.username.trim(), "UTF-8")
        val p = URLEncoder.encode(server.password.trim(), "UTF-8")
        val urlStr = "$cleanHost/player_api.php?username=$u&password=$p&action=get_short_epg&stream_id=$streamId&limit=$limit"

        var conn: HttpURLConnection? = null
        try {
            conn = openWithFallback(urlStr, readTimeoutMs = 8_000)
            if (conn.responseCode !in 200..299) return@withContext emptyList()
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (body.isBlank() || !body.trimStart().startsWith("{")) return@withContext emptyList()
            val json = JSONObject(body)
            val listings = json.optJSONArray("epg_listings") ?: return@withContext emptyList()
            val nowMs = System.currentTimeMillis()
            val out = ArrayList<EpgProgramEntity>(listings.length())

            for (i in 0 until listings.length()) {
                val obj = listings.optJSONObject(i) ?: continue
                val rawTitle = decodeMaybeBase64(obj.optString("title", "")).trim()
                if (rawTitle.isBlank()) continue
                val rawDesc = decodeMaybeBase64(obj.optString("description", ""))
                    .trim()
                    .takeIf { it.isNotBlank() }

                val startSec = obj.optString("start_timestamp", "").trim().toLongOrNull() ?: 0L
                val stopSec = obj.optString("stop_timestamp", "").trim().toLongOrNull() ?: 0L
                val startMs = if (startSec > 0L) startSec * 1000L else parseXmltvTimestamp(obj.optString("start", ""))
                val endMs = if (stopSec > 0L) stopSec * 1000L else parseXmltvTimestamp(obj.optString("end", ""))
                val resolvedEnd = if (endMs > startMs) endMs else if (startMs > 0L) startMs + 60L * 60_000L else 0L

                if (startMs > 0L && resolvedEnd > startMs && resolvedEnd > nowMs - 60_000L) {
                    val chId = obj.optString("channel_id", streamId).ifBlank { streamId }
                    out.add(
                        EpgProgramEntity(
                            sourceId = -server.id,
                            xmltvChannelId = chId,
                            normalizedChannelId = normalizeId(chId),
                            title = rawTitle,
                            description = rawDesc,
                            category = null,
                            startTimeMs = startMs,
                            endTimeMs = resolvedEnd,
                            syncRunId = nowMs
                        )
                    )
                }
            }
            out.sortedBy { it.startTimeMs }
        } catch (_: Throwable) {
            emptyList()
        } finally {
            conn?.disconnect()
        }
    }

    private fun decodeMaybeBase64(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        val looksLikeBase64 = trimmed.length >= 4 &&
            trimmed.length % 4 == 0 &&
            trimmed.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '+' || it == '/' || it == '=' }
        if (!looksLikeBase64) return trimmed
        return try {
            val decoded = String(Base64.decode(trimmed, Base64.DEFAULT), Charsets.UTF_8)
            val printableRatio = decoded.count { !it.isISOControl() || it == '\n' || it == '\r' || it == '\t' }
                .toFloat() / decoded.length.coerceAtLeast(1).toFloat()
            if (decoded.isNotBlank() && printableRatio >= 0.85f) decoded else trimmed
        } catch (_: Throwable) {
            trimmed
        }
    }

    private fun safeNextText(parser: XmlPullParser): String {
        return try {
            parser.nextText().orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }

    private fun wrapIfGzipAndStripBom(rawStream: InputStream, urlStr: String): Pair<InputStream, Boolean> {
        val buffered = BufferedInputStream(rawStream, 16 * 1024)
        buffered.mark(4)
        val b1 = buffered.read()
        val b2 = buffered.read()
        buffered.reset()
        val isGzipMagic = (b1 == 0x1F && b2 == 0x8B)
        val unpacked: BufferedInputStream = if (isGzipMagic) {
            BufferedInputStream(GZIPInputStream(buffered), 16 * 1024)
        } else {
            buffered
        }
        // Remove UTF-8 BOM (EF BB BF) se presente para evitar falha no XmlPullParser
        unpacked.mark(4)
        val bom1 = unpacked.read()
        val bom2 = unpacked.read()
        val bom3 = unpacked.read()
        if (!(bom1 == 0xEF && bom2 == 0xBB && bom3 == 0xBF)) {
            unpacked.reset()
        }
        return unpacked to isGzipMagic
    }

    private fun isCertificateFailure(throwable: Throwable): Boolean {
        var cur: Throwable? = throwable
        while (cur != null) {
            if (cur is javax.net.ssl.SSLHandshakeException ||
                cur is javax.net.ssl.SSLPeerUnverifiedException ||
                cur is java.security.cert.CertPathValidatorException ||
                cur is java.security.cert.CertificateException
            ) {
                return true
            }
            cur = cur.cause
        }
        return false
    }

    private fun openWithFallback(urlStr: String, readTimeoutMs: Int): HttpURLConnection {
        val agents = listOf(
            "IPTVSmartersPro",
            "TiviMate/4.7.0 (Linux; Android 11)",
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
        )
        val isHttpsTarget = URL(urlStr).protocol.equals("https", ignoreCase = true)
        val allowCertFallback = isHttpsTarget && !IptvApiService.isOfficialCentralHost(urlStr)
        var useCertFallback = false

        var lastConn: HttpURLConnection? = null
        var lastError: Throwable? = null

        for (ua in agents) {
            try {
                val conn = openFollowingRedirects(urlStr, ua, 5, readTimeoutMs, allowInsecureCert = useCertFallback)
                if (conn.responseCode in 200..299) return conn
                lastConn?.disconnect()
                lastConn = conn
            } catch (e: Throwable) {
                lastError = e
                if (allowCertFallback && !useCertFallback && isCertificateFailure(e)) {
                    useCertFallback = true
                    try {
                        val conn = openFollowingRedirects(urlStr, ua, 5, readTimeoutMs, allowInsecureCert = true)
                        if (conn.responseCode in 200..299) return conn
                        lastConn?.disconnect()
                        lastConn = conn
                        continue
                    } catch (e2: Throwable) {
                        lastError = e2
                    }
                }
            }
        }
        if (lastConn != null) return lastConn
        throw (lastError as? Exception) ?: IllegalStateException("Não foi possível abrir conexão EPG.")
    }

    private fun openFollowingRedirects(
        urlStr: String,
        userAgent: String,
        redirectsLeft: Int,
        readTimeoutMs: Int,
        allowInsecureCert: Boolean = false
    ): HttpURLConnection {
        val url = URL(urlStr)
        val scheme = url.protocol.lowercase()
        if (scheme != "http" && scheme != "https") {
            throw IllegalArgumentException("Protocolo não suportado: $scheme")
        }
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = readTimeoutMs
            requestMethod = "GET"
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept", "application/xml, text/xml, application/gzip, application/json, */*")
        }
        if (conn is HttpsURLConnection && allowInsecureCert && !IptvApiService.isOfficialCentralHost(urlStr)) {
            conn.sslSocketFactory = trustAllSocketFactory
            conn.setHostnameVerifier { _, _ -> true }
        }
        val code = conn.responseCode
        if (code in 301..308 && redirectsLeft > 0) {
            val location = conn.getHeaderField("Location")
            conn.disconnect()
            if (!location.isNullOrBlank()) {
                val resolvedUrl = URL(url, location)
                val nextScheme = resolvedUrl.protocol.lowercase()
                if (nextScheme != "http" && nextScheme != "https") {
                    throw IllegalArgumentException("Redirecionamento para protocolo inválido: $nextScheme")
                }
                val nextAllowFallback = allowInsecureCert &&
                    resolvedUrl.protocol.equals("https", ignoreCase = true) &&
                    !IptvApiService.isOfficialCentralHost(resolvedUrl.toString())
                return openFollowingRedirects(resolvedUrl.toString(), userAgent, redirectsLeft - 1, readTimeoutMs, nextAllowFallback)
            }
        }
        return conn
    }

    companion object {
        private val XMLTV_REGEX = Regex(
            "^(\\d{4})(\\d{2})(\\d{2})(\\d{2})(\\d{2})(\\d{2})?(?:\\.\\d+)?(?:\\s*([+-]\\d{2}:?\\d{2}|[+-]\\d{2}|Z|UTC|GMT))?$"
        )
        private val ISO_REGEX = Regex(
            "^(\\d{4})-(\\d{2})-(\\d{2})[T\\s](\\d{2}):(\\d{2})(?::(\\d{2}))?(?:\\.\\d+)?(?:\\s*([+-]\\d{2}:?\\d{2}|[+-]\\d{2}|Z|UTC|GMT))?$"
        )

        fun sanitizeBaseHost(rawHostInput: String): String? {
            var rawHost = rawHostInput.trim()
            if (rawHost.isBlank()) return null
            for (marker in listOf("/player_api.php", "/get.php", "/xmltv.php", "/portal.php")) {
                val idx = rawHost.indexOf(marker, ignoreCase = true)
                if (idx != -1) rawHost = rawHost.substring(0, idx)
            }
            rawHost = rawHost.trimEnd('/')
            val withScheme = if (rawHost.startsWith("http://", true) || rawHost.startsWith("https://", true)) {
                rawHost
            } else {
                "http://$rawHost"
            }
            return withScheme
                .replace(Regex("^(http://[^/:]+):80(?=/|$)", RegexOption.IGNORE_CASE), "$1")
                .replace(Regex("^(https://[^/:]+):443(?=/|$)", RegexOption.IGNORE_CASE), "$1")
        }

        /**
         * Converte datas XMLTV ou ISO-8601 (ex.: "20261208180000 -0300", "20261208210000+00",
         * "2026-12-08 18:00:00") para timestamp UTC em milissegundos.
         */
        fun parseXmltvTimestamp(raw: String?): Long {
            val input = raw?.trim().orEmpty()
            if (input.isBlank()) return 0L
            val match = XMLTV_REGEX.matchEntire(input) ?: ISO_REGEX.matchEntire(input) ?: return 0L

            val year = match.groupValues[1].toIntOrNull() ?: return 0L
            val month = (match.groupValues[2].toIntOrNull() ?: return 0L) - 1
            val day = match.groupValues[3].toIntOrNull() ?: return 0L
            val hour = match.groupValues[4].toIntOrNull() ?: return 0L
            val minute = match.groupValues[5].toIntOrNull() ?: return 0L
            val second = match.groupValues[6].toIntOrNull() ?: 0
            val tzRaw = match.groupValues[7].trim()

            val tz = when {
                tzRaw.isBlank() -> TimeZone.getTimeZone("UTC")
                tzRaw.equals("Z", true) || tzRaw.equals("UTC", true) || tzRaw.equals("GMT", true) ->
                    TimeZone.getTimeZone("UTC")
                tzRaw.startsWith("+") || tzRaw.startsWith("-") -> {
                    val normalizedOffset = when {
                        tzRaw.contains(":") -> tzRaw
                        tzRaw.length == 3 -> "$tzRaw:00"
                        tzRaw.length >= 5 -> tzRaw.substring(0, 3) + ":" + tzRaw.substring(3, 5)
                        else -> "+00:00"
                    }
                    TimeZone.getTimeZone("GMT$normalizedOffset")
                }
                else -> TimeZone.getTimeZone("UTC")
            }

            return Calendar.getInstance(tz).apply {
                set(Calendar.YEAR, year)
                set(Calendar.MONTH, month)
                set(Calendar.DAY_OF_MONTH, day)
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, second)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        }

        fun normalizeId(raw: String): String = raw.trim().lowercase(Locale.US)

        fun normalizeName(raw: String): String {
            return Normalizer.normalize(raw.lowercase(Locale.US).trim(), Normalizer.Form.NFD)
                .replace("\\p{InCombiningDiacriticalMarks}+".toRegex(), "")
                .replace("[^a-z0-9\\s]".toRegex(), " ")
                .replace("\\s+".toRegex(), " ")
                .trim()
        }

        /**
         * Extrai tvg-id, tvg-name e tvg-chno de linhas #EXTINF de listas M3U.
         */
        fun parseM3uChannelAttributes(extinfLine: String): M3uEpgAttributes {
            fun extractAttr(attrName: String): String {
                val regex = Regex("""$attrName\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE)
                return regex.find(extinfLine)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            }
            return M3uEpgAttributes(
                tvgId = extractAttr("tvg-id"),
                tvgName = extractAttr("tvg-name"),
                tvgChno = extractAttr("tvg-chno")
            )
        }

        private val trustAllSocketFactory by lazy {
            val trustAll = arrayOf<TrustManager>(object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            })
            SSLContext.getInstance("TLS").apply {
                init(null, trustAll, SecureRandom())
            }.socketFactory
        }
    }
}
