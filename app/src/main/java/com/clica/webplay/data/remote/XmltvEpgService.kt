package com.clica.webplay.data.remote

import android.util.Xml
import com.clica.webplay.data.local.EpgChannelMetaEntity
import com.clica.webplay.data.local.EpgProgramEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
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
    val isIncrementalFiltered: Boolean = false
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

    fun matchesChannel(normalizedId: String, normalizedName: String, channelNumber: String): Boolean {
        if (!isActive) return true
        return (normalizedId.isNotBlank() && normalizedId in allowedNormalizedIds) ||
            (normalizedName.isNotBlank() && normalizedName in allowedNormalizedNames) ||
            (channelNumber.isNotBlank() && channelNumber in allowedChannelNumbers)
    }
}

data class M3uEpgAttributes(
    val tvgId: String,
    val tvgName: String,
    val tvgChno: String
)

/**
 * Serviço de download e parse em streaming de fontes XMLTV (.xml e .xml.gz).
 * - Usa XmlPullParser direto do stream para baixo consumo de RAM em Android TVs.
 * - Detecta GZIP automaticamente pelos magic bytes (0x1F 0x8B).
 * - Converte corretamente fusos horários XMLTV (+0000, -0300, UTC, etc.) para UTC millis.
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

            val (stream, isGzip) = wrapIfGzip(conn.inputStream, urlStr)
            stream.use { input ->
                val parser = Xml.newPullParser()
                parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
                parser.setInput(input, "UTF-8")

                var foundTvRoot = false
                var sampleChannels = 0
                var samplePrograms = 0
                var event = parser.eventType
                var inspectedTags = 0

                while (event != XmlPullParser.END_DOCUMENT && inspectedTags < 1500) {
                    if (event == XmlPullParser.START_TAG) {
                        inspectedTags++
                        when (parser.name.lowercase(Locale.US)) {
                            "tv" -> foundTvRoot = true
                            "channel" -> sampleChannels++
                            "programme" -> samplePrograms++
                        }
                        if (foundTvRoot && (samplePrograms >= 5 || sampleChannels >= 20)) {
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
                return@withContext EpgTestResult(
                    true,
                    "Conexão OK ($formatLabel • ${elapsed} ms)",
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

        val useIncrementalFilter = activeChannelFilter?.isActive == true
        val matchedChannelIds = HashSet<String>(512)

        val nowMs = System.currentTimeMillis()
        // Janela otimizada: últimos 30 minutos até 5 dias à frente
        val minEndMs = nowMs - 30L * 60_000L
        val maxStartMs = nowMs + 5L * 24L * 3600_000L

        try {
            conn = openWithFallback(urlStr, readTimeoutMs = 120_000)
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Servidor EPG retornou HTTP $code")
            }

            val (stream, _) = wrapIfGzip(conn.inputStream, urlStr)
            stream.use { input ->
                val parser = Xml.newPullParser()
                parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
                parser.setInput(input, "UTF-8")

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
                                tag == "channel" -> {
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
                                    insideProgramme = true
                                    progChannelId = parser.getAttributeValue(null, "channel")?.trim().orEmpty()
                                    progStartMs = parseXmltvTimestamp(parser.getAttributeValue(null, "start"))
                                    progEndMs = parseXmltvTimestamp(parser.getAttributeValue(null, "stop"))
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
                                    val isRelevantChannel = !useIncrementalFilter ||
                                        activeChannelFilter!!.matchesChannel(normId, normName, chNumber)

                                    if (isRelevantChannel) {
                                        matchedChannelIds.add(normId)
                                        channelBatch.add(
                                            EpgChannelMetaEntity(
                                                sourceId = sourceId,
                                                xmltvChannelId = chId,
                                                normalizedId = normId,
                                                displayName = finalDisplay,
                                                normalizedName = normName,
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
                                } else if (progChannelId.isNotBlank() &&
                                    progTitle.isNotBlank() &&
                                    progStartMs > 0L &&
                                    progEndMs > progStartMs &&
                                    progEndMs >= minEndMs &&
                                    progStartMs <= maxStartMs
                                ) {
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

            if (channelsCount == 0 && programsCount == 0) {
                throw IllegalStateException("O arquivo XMLTV não retornou nenhum canal ou programa válido.")
            }
            EpgParseSummary(channelsCount, programsCount, skippedProgramsCount, useIncrementalFilter && matchedChannelIds.isNotEmpty())
        } finally {
            conn?.disconnect()
        }
    }

    private fun safeNextText(parser: XmlPullParser): String {
        return try {
            parser.nextText().orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }

    private fun wrapIfGzip(rawStream: InputStream, urlStr: String): Pair<InputStream, Boolean> {
        val buffered = BufferedInputStream(rawStream, 16 * 1024)
        buffered.mark(4)
        val b1 = buffered.read()
        val b2 = buffered.read()
        buffered.reset()
        val isGzipMagic = (b1 == 0x1F && b2 == 0x8B)
        return if (isGzipMagic || urlStr.endsWith(".gz", ignoreCase = true)) {
            if (isGzipMagic) GZIPInputStream(buffered) to true else buffered to false
        } else {
            buffered to false
        }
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
            setRequestProperty("Accept", "application/xml, text/xml, application/gzip, */*")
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
            "^(\\d{4})(\\d{2})(\\d{2})(\\d{2})(\\d{2})(\\d{2})?(?:\\s*([+-]\\d{2}:?\\d{2}|Z|UTC|GMT))?$"
        )

        /**
         * Converte datas XMLTV (ex.: "20261208180000 -0300", "20261208210000 +0000", "20261208210000")
         * para timestamp UTC em milissegundos, garantindo exibição correta no fuso local do aparelho.
         */
        fun parseXmltvTimestamp(raw: String?): Long {
            val input = raw?.trim().orEmpty()
            if (input.isBlank()) return 0L
            val match = XMLTV_REGEX.matchEntire(input) ?: return 0L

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
                    val normalizedOffset = if (tzRaw.contains(":")) tzRaw else {
                        tzRaw.substring(0, 3) + ":" + tzRaw.substring(3)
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
