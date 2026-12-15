package com.clica.webplay.data.remote

import android.util.JsonReader
import android.util.JsonToken
import com.clica.webplay.data.local.EpgChannelLinkEntity
import com.clica.webplay.data.local.MediaItemEntity
import com.clica.webplay.data.local.MediaType
import com.clica.webplay.data.local.ServerEntity
import com.clica.webplay.data.util.ContentClassifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.FilterInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.MalformedURLException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.text.Normalizer
import java.util.Locale
import kotlin.math.round
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

enum class SyncMediaPhase(val label: String) {
    IDLE("Aguardando"),
    AUTHENTICATING("Autenticando"),
    CATEGORIES("Categorias"),
    LIVE_CHANNELS("Canais"),
    MOVIES("Filmes"),
    SERIES("Séries"),
    COMPLETED("Concluído"),
    ERROR("Erro")
}

data class DetailedSyncProgress(
    val stage: String,
    val phase: SyncMediaPhase,
    val channelsCount: Int,
    val moviesCount: Int,
    val seriesCount: Int,
    val progressPercent: Float? = null
)

data class SyncCatalogSummary(
    val moviesCount: Int,
    val seriesCount: Int,
    val channelsCount: Int
)

data class VodInfoResult(
    val vodId: String,
    val serverId: Long,
    val title: String?,
    val synopsis: String?,
    val posterUrl: String?,
    val backdropUrl: String?,
    val releaseYear: String?,
    val genre: String?,
    val duration: String?,
    val rating: String?,
    val ageRating: String?
)

data class SeriesEpisodeItem(
    val episodeId: String,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val title: String,
    val plot: String?,
    val duration: String?,
    val thumbnailUrl: String?,
    val streamUrl: String
)

data class SeriesSeasonGroup(
    val seasonNumber: Int,
    val name: String,
    val episodes: List<SeriesEpisodeItem>
)

data class SeriesInfoResult(
    val seriesId: String,
    val serverId: Long,
    val synopsis: String?,
    val coverUrl: String?,
    val genre: String?,
    val releaseDate: String?,
    val rating: String?,
    val seasons: List<SeriesSeasonGroup>
)

class IptvApiService {

    private fun resolveCleanHost(hostUrl: String): String {
        var rawHost = hostUrl.trim().replace("\\s+".toRegex(), "")
        for (marker in listOf("/player_api.php", "/get.php", "/xmltv.php", "/portal.php")) {
            val idx = rawHost.indexOf(marker, ignoreCase = true)
            if (idx != -1) {
                rawHost = rawHost.substring(0, idx)
            }
        }
        rawHost = rawHost.trimEnd('/')
        if (rawHost.isBlank()) {
            throw IllegalStateException("Endereço do servidor vazio. Informe a URL (ex.: http://servidor.com:8080).")
        }
        val withScheme = if (rawHost.startsWith("http://", true) || rawHost.startsWith("https://", true)) {
            rawHost
        } else {
            "http://$rawHost"
        }
        val parsed = runCatching { URL(withScheme) }.getOrNull()
        if (parsed == null || parsed.host.isNullOrBlank()) {
            throw IllegalStateException("Endereço do servidor inválido. Verifique o formato (ex.: http://servidor.com:8080).")
        }
        return withScheme
    }

    private fun buildHostCandidates(primaryCleanHost: String): List<String> {
        val candidates = linkedSetOf(primaryCleanHost)
        val parsed = runCatching { URL(primaryCleanHost) }.getOrNull() ?: return candidates.toList()
        if (isOfficialCentralHost(primaryCleanHost)) return candidates.toList()
        val scheme = parsed.protocol.lowercase(Locale.US)
        val port = parsed.port
        if (scheme == "https") {
            val httpUrl = primaryCleanHost.replaceFirst(Regex("^https://", RegexOption.IGNORE_CASE), "http://")
            candidates.add(httpUrl)
        } else if (scheme == "http" && (port == -1 || port == 80)) {
            val httpsUrl = primaryCleanHost
                .replaceFirst(Regex("^http://", RegexOption.IGNORE_CASE), "https://")
                .replaceFirst(":80/", "/")
                .removeSuffix(":80")
            candidates.add(httpsUrl)
        }
        return candidates.toList()
    }

    /**
     * Sincroniza 100% do catálogo disponibilizado pelo servidor (sem limite artificial de 2.500 itens),
     * processando em streaming (JsonReader) e gravando em blocos de 500 registros para manter baixo uso de RAM.
     */
    suspend fun syncCatalogInBatches(
        server: ServerEntity,
        onClearType: suspend (MediaType) -> Unit,
        onBatch: suspend (List<MediaItemEntity>) -> Unit,
        onProgress: (stage: String, channels: Int, movies: Int, series: Int) -> Unit,
        onDetailedProgress: ((DetailedSyncProgress) -> Unit)? = null,
        clearBeforeWrite: Boolean = false,
        onEpgChannelLinks: (suspend (List<EpgChannelLinkEntity>) -> Unit)? = null
    ): SyncCatalogSummary = withContext(Dispatchers.IO) {
        clearError(server.id)
        fun emitProgress(
            stage: String,
            phase: SyncMediaPhase,
            channels: Int,
            movies: Int,
            series: Int,
            progressPercent: Float? = null
        ) {
            onProgress(stage, channels, movies, series)
            onDetailedProgress?.invoke(
                DetailedSyncProgress(
                    stage = stage,
                    phase = phase,
                    channelsCount = channels,
                    moviesCount = movies,
                    seriesCount = series,
                    progressPercent = progressPercent
                )
            )
        }

        try {
            val primaryHost = resolveCleanHost(server.hostUrl)
            val cleanUser = server.username.trim()
            val cleanPass = server.password.trim()
            if (cleanUser.isBlank() || cleanPass.isBlank()) {
                throw IllegalStateException("Usuário ou senha em branco. Preencha os dados de acesso do servidor.")
            }
            val encUser = URLEncoder.encode(cleanUser, "UTF-8")
            val encPass = URLEncoder.encode(cleanPass, "UTF-8")

            emitProgress("Autenticando no servidor...", SyncMediaPhase.AUTHENTICATING, 0, 0, 0, null)
            val (cleanHost, authObj) = authenticateWithHostFallback(primaryHost, encUser, encPass)
            val baseUrl = "$cleanHost/player_api.php?username=$encUser&password=$encPass"

            val userInfo = authObj.optJSONObject("user_info")
                ?: throw IllegalStateException(
                    "Resposta incompatível com API Xtream Codes. Verifique se o endereço do servidor está correto."
                )
            val rawStatus = userInfo.optString("status", "").trim()
            val isAuthOk = userInfo.optInt("auth", 0) == 1 ||
                userInfo.optString("auth", "").equals("1", ignoreCase = true) ||
                userInfo.optString("auth", "").equals("true", ignoreCase = true) ||
                rawStatus.equals("Active", ignoreCase = true)
            if (!isAuthOk) {
                val statusHint = when {
                    rawStatus.equals("Expired", ignoreCase = true) -> "conta expirada"
                    rawStatus.equals("Banned", ignoreCase = true) -> "conta bloqueada"
                    rawStatus.equals("Disabled", ignoreCase = true) -> "conta desativada"
                    rawStatus.isNotBlank() && !rawStatus.equals("null", ignoreCase = true) -> "status: $rawStatus"
                    else -> "usuário ou senha incorretos"
                }
                throw IllegalStateException("Login recusado pelo painel ($statusHint).")
            }

            emitProgress("Carregando categorias...", SyncMediaPhase.CATEGORIES, 0, 0, 0, null)
            val liveCategories = fetchCategoryMap("$baseUrl&action=get_live_categories")
            val vodCategories = fetchCategoryMap("$baseUrl&action=get_vod_categories")
            val seriesCategories = fetchCategoryMap("$baseUrl&action=get_series_categories")

            var channelsCount = 0
            var moviesCount = 0
            var seriesCount = 0

            // 1. TV ao Vivo (upsert incremental em blocos de 500 — não apaga dados anteriores em caso de falha)
            emitProgress("Atualizando canais...", SyncMediaPhase.LIVE_CHANNELS, channelsCount, moviesCount, seriesCount, null)
            channelsCount = streamCategoryWithRetry(
                urlStr = "$baseUrl&action=get_live_streams",
                serverId = server.id,
                cleanHost = cleanHost,
                encUser = encUser,
                encPass = encPass,
                type = MediaType.LIVE_CHANNEL,
                categoryMap = liveCategories,
                onClearType = { if (clearBeforeWrite) onClearType(MediaType.LIVE_CHANNEL) },
                onBatch = { batch, pct ->
                    onBatch(batch)
                    channelsCount += batch.size
                    val combinedPct = pct?.let { (it * 0.33f).coerceIn(0f, 0.33f) }
                    emitProgress("Atualizando canais ($channelsCount)...", SyncMediaPhase.LIVE_CHANNELS, channelsCount, moviesCount, seriesCount, combinedPct)
                },
                onEpgLinksBatch = onEpgChannelLinks
            )

            // 2. Filmes VOD
            emitProgress("Atualizando filmes...", SyncMediaPhase.MOVIES, channelsCount, moviesCount, seriesCount, null)
            moviesCount = streamCategoryWithRetry(
                urlStr = "$baseUrl&action=get_vod_streams",
                serverId = server.id,
                cleanHost = cleanHost,
                encUser = encUser,
                encPass = encPass,
                type = MediaType.MOVIE,
                categoryMap = vodCategories,
                onClearType = { if (clearBeforeWrite) onClearType(MediaType.MOVIE) },
                onBatch = { batch, pct ->
                    onBatch(batch)
                    moviesCount += batch.size
                    val combinedPct = pct?.let { (0.33f + it * 0.34f).coerceIn(0.33f, 0.67f) }
                    emitProgress("Atualizando filmes ($moviesCount)...", SyncMediaPhase.MOVIES, channelsCount, moviesCount, seriesCount, combinedPct)
                }
            )

            // 3. Séries
            emitProgress("Atualizando séries...", SyncMediaPhase.SERIES, channelsCount, moviesCount, seriesCount, null)
            seriesCount = streamCategoryWithRetry(
                urlStr = "$baseUrl&action=get_series",
                serverId = server.id,
                cleanHost = cleanHost,
                encUser = encUser,
                encPass = encPass,
                type = MediaType.SERIES,
                categoryMap = seriesCategories,
                onClearType = { if (clearBeforeWrite) onClearType(MediaType.SERIES) },
                onBatch = { batch, pct ->
                    onBatch(batch)
                    seriesCount += batch.size
                    val combinedPct = pct?.let { (0.67f + it * 0.33f).coerceIn(0.67f, 0.99f) }
                    emitProgress("Atualizando séries ($seriesCount)...", SyncMediaPhase.SERIES, channelsCount, moviesCount, seriesCount, combinedPct)
                }
            )

            if (channelsCount == 0 && moviesCount == 0 && seriesCount == 0) {
                throw IllegalStateException("Login ativo, mas nenhum item foi retornado pelo servidor.")
            }

            emitProgress("Lista atualizada com sucesso", SyncMediaPhase.COMPLETED, channelsCount, moviesCount, seriesCount, 1.0f)
            SyncCatalogSummary(moviesCount, seriesCount, channelsCount)
        } catch (e: Throwable) {
            val msg = formatFriendlyError(e)
            setError(server.id, msg)
            throw IllegalStateException(msg, e)
        }
    }

    /**
     * Consulta get_vod_info na Xtream Codes API para exibir sinopse real, banner, ano, gênero, duração e nota.
     */
    suspend fun fetchVodInfo(server: ServerEntity, vodId: String): VodInfoResult = withContext(Dispatchers.IO) {
        val cleanHost = resolveCleanHost(server.hostUrl)
        val encUser = URLEncoder.encode(server.username.trim(), "UTF-8")
        val encPass = URLEncoder.encode(server.password.trim(), "UTF-8")
        val urlStr = "$cleanHost/player_api.php?username=$encUser&password=$encPass&action=get_vod_info&vod_id=${URLEncoder.encode(vodId.trim(), "UTF-8")}"

        val root = fetchJsonObject(urlStr)
        val infoObj = root.optJSONObject("info")
        val movieData = root.optJSONObject("movie_data")

        val title = infoObj?.optString("name")?.takeIf { it.isNotBlank() && it != "null" }
            ?: movieData?.optString("name")?.takeIf { it.isNotBlank() && it != "null" }

        val synopsis = (infoObj?.optString("plot")?.takeIf { it.isNotBlank() && it != "null" }
            ?: infoObj?.optString("description")?.takeIf { it.isNotBlank() && it != "null" })

        val poster = sanitizeImageUrl(
            infoObj?.optString("movie_image")?.takeIf { it.isNotBlank() && it != "null" }
                ?: infoObj?.optString("cover_big")?.takeIf { it.isNotBlank() && it != "null" },
            cleanHost
        )

        var backdrop: String? = null
        val backdropNode = infoObj?.opt("backdrop_path")
        if (backdropNode is JSONArray && backdropNode.length() > 0) {
            backdrop = sanitizeImageUrl(backdropNode.optString(0), cleanHost)
        } else if (backdropNode is String && backdropNode.isNotBlank() && backdropNode != "null") {
            backdrop = sanitizeImageUrl(backdropNode, cleanHost)
        }

        val rawDate = (infoObj?.optString("releasedate")?.takeIf { it.isNotBlank() && it != "null" }
            ?: infoObj?.optString("release_date")?.takeIf { it.isNotBlank() && it != "null" }
            ?: infoObj?.optString("year")?.takeIf { it.isNotBlank() && it != "null" })
        val releaseYear = rawDate?.take(4)

        val genre = infoObj?.optString("genre")?.takeIf { it.isNotBlank() && it != "null" }
        val duration = infoObj?.optString("duration")?.takeIf { it.isNotBlank() && it != "null" && it != "00:00:00" }
        val normalizedRating = parseNormalizedRating(
            rawRating = infoObj?.optString("rating")
                ?.takeIf { extractNumericRating(it) != null }
                ?: infoObj?.optString("imdb_rating"),
            rawRating5Based = infoObj?.optString("rating_5based")
        )
        val rating = if (normalizedRating > 0.0) String.format(Locale.US, "%.1f", normalizedRating) else null
        val ageRating = (infoObj?.optString("mpaa_rating")?.takeIf { it.isNotBlank() && it != "null" }
            ?: infoObj?.optString("age")?.takeIf { it.isNotBlank() && it != "null" })

        VodInfoResult(
            vodId = vodId,
            serverId = server.id,
            title = title,
            synopsis = synopsis,
            posterUrl = poster,
            backdropUrl = backdrop ?: poster,
            releaseYear = releaseYear,
            genre = genre,
            duration = duration,
            rating = rating,
            ageRating = ageRating
        )
    }

    /**
     * Consulta get_series_info na Xtream Codes API para o servidor de origem da série.
     */
    suspend fun fetchSeriesInfo(server: ServerEntity, seriesId: String): SeriesInfoResult = withContext(Dispatchers.IO) {
        val cleanHost = resolveCleanHost(server.hostUrl)
        val encUser = URLEncoder.encode(server.username.trim(), "UTF-8")
        val encPass = URLEncoder.encode(server.password.trim(), "UTF-8")
        val urlStr = "$cleanHost/player_api.php?username=$encUser&password=$encPass&action=get_series_info&series_id=${URLEncoder.encode(seriesId.trim(), "UTF-8")}"

        val root = fetchJsonObject(urlStr)

        val infoObj = root.optJSONObject("info")
        val synopsis = infoObj?.optString("plot")?.takeIf { it.isNotBlank() && it != "null" }
        val cover = sanitizeImageUrl(infoObj?.optString("cover")?.takeIf { it.isNotBlank() && it != "null" }, cleanHost)
        val genre = infoObj?.optString("genre")?.takeIf { it.isNotBlank() && it != "null" }
        val releaseDate = (infoObj?.optString("releaseDate")?.takeIf { it.isNotBlank() && it != "null" }
            ?: infoObj?.optString("release_date")?.takeIf { it.isNotBlank() && it != "null" })
        val normalizedRating = parseNormalizedRating(
            rawRating = infoObj?.optString("rating")
                ?.takeIf { extractNumericRating(it) != null }
                ?: infoObj?.optString("imdb_rating"),
            rawRating5Based = infoObj?.optString("rating_5based")
        )
        val rating = if (normalizedRating > 0.0) String.format(Locale.US, "%.1f", normalizedRating) else null

        val seasonNamesMap = mutableMapOf<Int, String>()
        val seasonsArr = root.optJSONArray("seasons")
        if (seasonsArr != null) {
            for (i in 0 until seasonsArr.length()) {
                val sObj = seasonsArr.optJSONObject(i) ?: continue
                val sNum = sObj.optInt("season_number", -1)
                val sName = sObj.optString("name", "").trim()
                if (sNum >= 0 && sName.isNotBlank() && sName != "null") {
                    seasonNamesMap[sNum] = sName
                }
            }
        }

        val seasonGroups = mutableListOf<SeriesSeasonGroup>()
        val episodesNode = root.opt("episodes")

        fun parseEpisodeArray(seasonNum: Int, arr: JSONArray): List<SeriesEpisodeItem> {
            val list = mutableListOf<SeriesEpisodeItem>()
            for (i in 0 until arr.length()) {
                val epObj = arr.optJSONObject(i) ?: continue
                val epId = epObj.optString("id", "").trim()
                if (epId.isBlank() || epId == "null") continue

                val epNum = epObj.optInt("episode_num", i + 1)
                val rawTitle = epObj.optString("title", "").trim()
                val title = if (rawTitle.isNotBlank() && rawTitle != "null") {
                    rawTitle
                } else {
                    "Episódio ${epNum.toString().padStart(2, '0')}"
                }
                val ext = epObj.optString("container_extension", "mp4").trim().ifBlank { "mp4" }
                val epInfo = epObj.optJSONObject("info")
                val epPlot = epInfo?.optString("plot")?.takeIf { it.isNotBlank() && it != "null" }
                val epDuration = epInfo?.optString("duration")?.takeIf { it.isNotBlank() && it != "null" && it != "00:00:00" }
                val epThumb = sanitizeImageUrl(
                    epInfo?.optString("movie_image")?.takeIf { it.isNotBlank() && it != "null" }
                        ?: epObj.optString("movie_image")?.takeIf { it.isNotBlank() && it != "null" },
                    cleanHost
                )
                val streamUrl = "$cleanHost/series/$encUser/$encPass/$epId.$ext"

                list.add(
                    SeriesEpisodeItem(
                        episodeId = epId,
                        seasonNumber = seasonNum,
                        episodeNumber = epNum,
                        title = title,
                        plot = epPlot,
                        duration = epDuration,
                        thumbnailUrl = epThumb,
                        streamUrl = streamUrl
                    )
                )
            }
            return list.sortedBy { it.episodeNumber }
        }

        when (episodesNode) {
            is JSONObject -> {
                val keys = episodesNode.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val arr = episodesNode.optJSONArray(key) ?: continue
                    val seasonNum = key.toIntOrNull() ?: 1
                    val parsed = parseEpisodeArray(seasonNum, arr)
                    if (parsed.isNotEmpty()) {
                        seasonGroups.add(
                            SeriesSeasonGroup(
                                seasonNumber = seasonNum,
                                name = seasonNamesMap[seasonNum] ?: "Temporada $seasonNum",
                                episodes = parsed
                            )
                        )
                    }
                }
            }
            is JSONArray -> {
                for (idx in 0 until episodesNode.length()) {
                    val sub = episodesNode.opt(idx)
                    if (sub is JSONArray) {
                        val seasonNum = if (idx == 0) 1 else idx
                        val parsed = parseEpisodeArray(seasonNum, sub)
                        if (parsed.isNotEmpty()) {
                            seasonGroups.add(
                                SeriesSeasonGroup(
                                    seasonNumber = seasonNum,
                                    name = seasonNamesMap[seasonNum] ?: "Temporada $seasonNum",
                                    episodes = parsed
                                )
                            )
                        }
                    }
                }
            }
        }

        SeriesInfoResult(
            seriesId = seriesId,
            serverId = server.id,
            synopsis = synopsis,
            coverUrl = cover,
            genre = genre,
            releaseDate = releaseDate,
            rating = rating,
            seasons = seasonGroups.sortedBy { it.seasonNumber }
        )
    }

    private suspend fun streamCategoryWithRetry(
        urlStr: String,
        serverId: Long,
        cleanHost: String,
        encUser: String,
        encPass: String,
        type: MediaType,
        categoryMap: Map<String, String>,
        onClearType: suspend () -> Unit,
        onBatch: suspend (List<MediaItemEntity>, Float?) -> Unit,
        onEpgLinksBatch: (suspend (List<EpgChannelLinkEntity>) -> Unit)? = null
    ): Int {
        var attempt = 0
        while (attempt < 2) {
            attempt++
            val count = streamCategoryBatched(
                urlStr = urlStr,
                serverId = serverId,
                cleanHost = cleanHost,
                encUser = encUser,
                encPass = encPass,
                type = type,
                categoryMap = categoryMap,
                onClearType = onClearType,
                onBatch = onBatch,
                onEpgLinksBatch = onEpgLinksBatch
            )
            if (count > 0 || attempt >= 2) return count
            delay(800)
        }
        return 0
    }

    private suspend fun streamCategoryBatched(
        urlStr: String,
        serverId: Long,
        cleanHost: String,
        encUser: String,
        encPass: String,
        type: MediaType,
        categoryMap: Map<String, String>,
        onClearType: suspend () -> Unit,
        onBatch: suspend (List<MediaItemEntity>, Float?) -> Unit,
        onEpgLinksBatch: (suspend (List<EpgChannelLinkEntity>) -> Unit)? = null
    ): Int {
        var totalCount = 0
        var conn: HttpURLConnection? = null
        val batchSize = 500
        val batchBuffer = ArrayList<MediaItemEntity>(batchSize)
        val epgLinksBuffer = ArrayList<EpgChannelLinkEntity>(batchSize)

        try {
            conn = openWithFallbackUserAgents(urlStr)
            if (conn.responseCode !in 200..299) return 0

            val contentLength = conn.contentLengthLong
            val countingStream = CountingInputStream(conn.inputStream)
            fun currentByteProgress(): Float? {
                return if (contentLength > 0L) {
                    (countingStream.bytesRead.toFloat() / contentLength.toFloat()).coerceIn(0f, 1f)
                } else {
                    null
                }
            }

            val defaultCat = when (type) {
                MediaType.LIVE_CHANNEL -> "TV ao Vivo"
                MediaType.MOVIE -> "Filmes"
                MediaType.SERIES -> "Séries"
            }

            JsonReader(InputStreamReader(countingStream, "UTF-8")).use { reader ->
                reader.isLenient = true
                if (reader.peek() != JsonToken.BEGIN_ARRAY) return 0
                // Só limpa os registros antigos desse tipo após confirmar resposta válida do servidor
                onClearType()
                reader.beginArray()
                while (reader.hasNext()) {
                    if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                        reader.skipValue()
                        continue
                    }
                    var streamId = ""
                    var seriesId = ""
                    var name = ""
                    var ext = "mp4"
                    var tmdb: String? = null
                    var categoryId = ""
                    var categoryName = ""
                    var icon: String? = null
                    var apiAdultFlag: String? = null
                    var epgChannelId = ""
                    var channelNum = ""
                    var rawRating: String? = null
                    var rawRating5Based: String? = null

                    reader.beginObject()
                    while (reader.hasNext()) {
                        val key = reader.nextName()
                        if (reader.peek() == JsonToken.NULL) {
                            reader.nextNull()
                            continue
                        }
                        when (key) {
                            "stream_id" -> streamId = readAsString(reader)
                            "series_id" -> seriesId = readAsString(reader)
                            "name" -> name = readAsString(reader)
                            "container_extension" -> ext = readAsString(reader).ifBlank { "mp4" }
                            "tmdb" -> tmdb = readAsString(reader).takeIf { it.isNotBlank() && it != "null" && it != "0" }
                            "category_id" -> categoryId = readAsString(reader)
                            "category_name" -> categoryName = readAsString(reader)
                            "is_adult" -> apiAdultFlag = readAsString(reader)
                            "epg_channel_id" -> epgChannelId = readAsString(reader).trim()
                            "num" -> channelNum = readAsString(reader).trim()
                            "rating", "imdb_rating", "vote_average" -> {
                                val candidate = readAsString(reader).trim()
                                if (rawRating == null && extractNumericRating(candidate) != null) {
                                    rawRating = candidate
                                }
                            }
                            "rating_5based" -> {
                                val candidate = readAsString(reader).trim()
                                if (rawRating5Based == null && extractNumericRating(candidate) != null) {
                                    rawRating5Based = candidate
                                }
                            }
                            "stream_icon", "cover" -> {
                                val raw = readAsString(reader).trim()
                                if (raw.isNotBlank() && raw != "null") {
                                    icon = raw
                                }
                            }
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()

                    val finalId = if (type == MediaType.SERIES) seriesId.ifBlank { streamId } else streamId
                    if (finalId.isBlank()) continue

                    val resolvedCategory = categoryName.ifBlank {
                        categoryMap[categoryId] ?: defaultCat
                    }

                    val finalName = name.ifBlank { "${type.label} $finalId" }
                    val streamUrl = when (type) {
                        MediaType.LIVE_CHANNEL -> "$cleanHost/live/$encUser/$encPass/$finalId.m3u8"
                        MediaType.MOVIE -> "$cleanHost/movie/$encUser/$encPass/$finalId.$ext"
                        MediaType.SERIES -> "$cleanHost/series/$encUser/$encPass/$finalId.mp4"
                    }
                    val prefix = when (type) {
                        MediaType.LIVE_CHANNEL -> "live"
                        MediaType.MOVIE -> "vod"
                        MediaType.SERIES -> "ser"
                    }

                    val isAdult = ContentClassifier.isAdultContent(
                        title = finalName,
                        category = resolvedCategory,
                        apiAdultFlag = apiAdultFlag
                    )
                    val channelAnalysis = if (type == MediaType.LIVE_CHANNEL) {
                        ContentClassifier.analyzeLiveChannel(finalName)
                    } else null

                    val compositeIdVal = "${serverId}_${prefix}_$finalId"
                    if (type == MediaType.LIVE_CHANNEL && onEpgLinksBatch != null) {
                        val cleanEpgId = if (epgChannelId.equals("null", true)) "" else XmltvEpgService.normalizeId(epgChannelId)
                        val cleanChno = if (channelNum.equals("null", true)) "" else channelNum
                        val cleanTvgName = XmltvEpgService.normalizeName(channelAnalysis?.displayName?.ifBlank { finalName } ?: finalName)
                        if (cleanEpgId.isNotBlank() || cleanTvgName.isNotBlank() || cleanChno.isNotBlank()) {
                            epgLinksBuffer.add(
                                EpgChannelLinkEntity(
                                    compositeId = compositeIdVal,
                                    serverId = serverId,
                                    epgChannelId = cleanEpgId,
                                    tvgName = cleanTvgName,
                                    tvgChno = cleanChno
                                )
                            )
                        }
                    }

                    batchBuffer.add(
                        MediaItemEntity(
                            compositeId = compositeIdVal,
                            serverId = serverId,
                            remoteStreamId = finalId,
                            title = finalName,
                            normalizedTitle = normalize(finalName),
                            tmdbId = if (type == MediaType.LIVE_CHANNEL) null else tmdb,
                            type = type,
                            category = resolvedCategory,
                            posterUrl = sanitizeImageUrl(icon, cleanHost),
                            streamUrl = streamUrl,
                            isAvailable = true,
                            isAdult = isAdult,
                            logicalChannelKey = channelAnalysis?.logicalKey ?: "",
                            logicalChannelName = channelAnalysis?.displayName ?: "",
                            qualityLabel = channelAnalysis?.qualityLabel ?: "",
                            qualityRank = channelAnalysis?.qualityRank ?: 0,
                            rating = if (type == MediaType.LIVE_CHANNEL) 0.0 else parseNormalizedRating(rawRating, rawRating5Based)
                        )
                    )
                    totalCount++

                    if (batchBuffer.size >= batchSize) {
                        onBatch(batchBuffer.toList(), currentByteProgress())
                        batchBuffer.clear()
                        if (epgLinksBuffer.isNotEmpty()) {
                            onEpgLinksBatch?.invoke(epgLinksBuffer.toList())
                            epgLinksBuffer.clear()
                        }
                    }
                }
                if (batchBuffer.isNotEmpty()) {
                    onBatch(batchBuffer.toList(), if (contentLength > 0L) 1f else null)
                    batchBuffer.clear()
                }
                if (epgLinksBuffer.isNotEmpty()) {
                    onEpgLinksBatch?.invoke(epgLinksBuffer.toList())
                    epgLinksBuffer.clear()
                }
            }
        } catch (_: Throwable) {
            if (batchBuffer.isNotEmpty()) {
                try { onBatch(batchBuffer.toList(), null) } catch (_: Throwable) {}
                batchBuffer.clear()
            }
            if (epgLinksBuffer.isNotEmpty()) {
                try { onEpgLinksBatch?.invoke(epgLinksBuffer.toList()) } catch (_: Throwable) {}
                epgLinksBuffer.clear()
            }
        } finally {
            conn?.disconnect()
        }
        return totalCount
    }

    private fun fetchCategoryMap(urlStr: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        var conn: HttpURLConnection? = null
        try {
            conn = openWithFallbackUserAgents(urlStr)
            if (conn.responseCode !in 200..299) return map
            JsonReader(InputStreamReader(conn.inputStream, "UTF-8")).use { reader ->
                reader.isLenient = true
                if (reader.peek() != JsonToken.BEGIN_ARRAY) return map
                reader.beginArray()
                while (reader.hasNext()) {
                    if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                        reader.skipValue()
                        continue
                    }
                    var id = ""
                    var name = ""
                    reader.beginObject()
                    while (reader.hasNext()) {
                        val key = reader.nextName()
                        if (reader.peek() == JsonToken.NULL) {
                            reader.nextNull()
                            continue
                        }
                        when (key) {
                            "category_id" -> id = readAsString(reader)
                            "category_name" -> name = readAsString(reader)
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                    if (id.isNotBlank() && name.isNotBlank()) {
                        map[id] = name.trim()
                    }
                }
            }
        } catch (_: Throwable) {
        } finally {
            conn?.disconnect()
        }
        return map
    }

    private fun extractNumericRating(raw: String?): Double? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim()
        if (cleaned.equals("null", ignoreCase = true) ||
            cleaned.equals("n/a", ignoreCase = true) ||
            cleaned.equals("na", ignoreCase = true)
        ) {
            return null
        }
        val primary = cleaned.substringBefore("/").replace(",", ".").trim()
        val parsed = primary.toDoubleOrNull() ?: return null
        return if (parsed.isFinite() && parsed > 0.0) parsed else null
    }

    private fun parseNormalizedRating(rawRating: String?, rawRating5Based: String?): Double {
        val direct = extractNumericRating(rawRating)
        if (direct != null && direct <= 10.0) {
            return round(direct * 10.0) / 10.0
        }
        val fiveBased = extractNumericRating(rawRating5Based)
        if (fiveBased != null) {
            val scaled = if (fiveBased <= 5.0) fiveBased * 2.0 else fiveBased
            if (scaled <= 10.0) {
                return round(scaled * 10.0) / 10.0
            }
        }
        return 0.0
    }

    private fun sanitizeImageUrl(rawUrl: String?, cleanHost: String): String? {
        if (rawUrl.isNullOrBlank()) return null
        val trimmed = rawUrl.trim().replace(" ", "%20")
        return when {
            trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) -> trimmed
            trimmed.startsWith("//") -> "http:$trimmed"
            trimmed.startsWith("/") -> "$cleanHost$trimmed"
            else -> trimmed
        }
    }

    private fun readAsString(reader: JsonReader): String {
        return when (reader.peek()) {
            JsonToken.STRING -> reader.nextString()
            JsonToken.NUMBER -> reader.nextString()
            JsonToken.BOOLEAN -> reader.nextBoolean().toString()
            JsonToken.NULL -> {
                reader.nextNull()
                ""
            }
            else -> {
                reader.skipValue()
                ""
            }
        }
    }

    private val fallbackUserAgents = listOf(
        "IPTVSmartersPro",
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36",
        "ExoPlayerLib/2.19.1 (Linux;Android 13)"
    )

    private fun authenticateWithHostFallback(
        primaryHost: String,
        encUser: String,
        encPass: String
    ): Pair<String, JSONObject> {
        val hostCandidates = buildHostCandidates(primaryHost)
        var lastError: Throwable? = null
        for (candidateHost in hostCandidates) {
            val authUrl = "$candidateHost/player_api.php?username=$encUser&password=$encPass"
            try {
                val jsonObj = fetchJsonObject(authUrl)
                return candidateHost to jsonObj
            } catch (e: Throwable) {
                lastError = e
            }
        }
        throw IllegalStateException(
            formatFriendlyError(lastError ?: IllegalStateException("Falha ao autenticar no servidor.")),
            lastError
        )
    }

    private fun fetchJsonObject(urlStr: String): JSONObject {
        val allowCertFallback = !isOfficialCentralHost(urlStr)
        var useCertFallback = false
        var lastDiagnostic: String? = null
        var lastError: Throwable? = null

        for (ua in fallbackUserAgents) {
            var conn: HttpURLConnection? = null
            try {
                conn = try {
                    openFollowingRedirects(
                        urlStr = urlStr,
                        userAgent = ua,
                        redirectsLeft = 5,
                        allowInsecureCert = useCertFallback,
                        acceptHeader = "application/json, */*"
                    )
                } catch (e: Throwable) {
                    if (allowCertFallback && !useCertFallback && isCertificateFailure(e)) {
                        useCertFallback = true
                        openFollowingRedirects(
                            urlStr = urlStr,
                            userAgent = ua,
                            redirectsLeft = 5,
                            allowInsecureCert = true,
                            acceptHeader = "application/json, */*"
                        )
                    } else {
                        throw e
                    }
                }

                val code = conn.responseCode
                val rawBody = readConnectionTextSafely(conn, isError = code !in 200..299)
                val cleaned = rawBody.trimStart('\uFEFF').trim()

                if (code !in 200..299) {
                    lastDiagnostic = diagnoseHttpError(code, cleaned)
                    continue
                }

                if (cleaned.isBlank()) {
                    lastDiagnostic = "O servidor respondeu vazio (sem dados). Verifique endereço, usuário/senha ou se o painel bloqueou o acesso."
                    continue
                }

                val parsed = tryExtractJsonObject(cleaned)
                if (parsed != null) {
                    return parsed
                }

                lastDiagnostic = diagnoseNonJsonPayload(cleaned)
            } catch (e: Throwable) {
                lastError = e
                if (lastDiagnostic == null) {
                    lastDiagnostic = formatFriendlyError(e)
                }
            } finally {
                conn?.disconnect()
            }
        }

        val finalMessage = lastDiagnostic ?: formatFriendlyError(
            lastError ?: IllegalStateException("Resposta inválida do servidor.")
        )
        throw IllegalStateException(finalMessage, lastError)
    }

    private fun readConnectionTextSafely(conn: HttpURLConnection, isError: Boolean): String {
        val stream = runCatching {
            if (isError) conn.errorStream ?: conn.inputStream else conn.inputStream
        }.getOrNull() ?: return ""
        return runCatching {
            stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrDefault("")
    }

    private fun tryExtractJsonObject(cleaned: String): JSONObject? {
        if (cleaned.startsWith("{")) {
            val direct = runCatching { JSONObject(cleaned) }.getOrNull()
            if (direct != null) return direct
        }
        val lower = cleaned.lowercase(Locale.US)
        val looksLikeHtml = lower.startsWith("<!doctype") ||
            lower.startsWith("<html") ||
            "<head" in lower ||
            "<body" in lower
        if (!looksLikeHtml) {
            val firstBrace = cleaned.indexOf('{')
            val lastBrace = cleaned.lastIndexOf('}')
            if (firstBrace >= 0 && lastBrace > firstBrace) {
                return runCatching {
                    JSONObject(cleaned.substring(firstBrace, lastBrace + 1))
                }.getOrNull()
            }
        }
        return null
    }

    private fun diagnoseHttpError(code: Int, body: String): String {
        val lower = body.lowercase(Locale.US)
        if ("cloudflare" in lower || "cf-browser-verification" in lower || "just a moment" in lower) {
            return "Acesso bloqueado por proteção do servidor (Cloudflare/Firewall, HTTP $code)."
        }
        return when (code) {
            401, 403 -> "Acesso negado pelo servidor (HTTP $code). Verifique usuário, senha ou bloqueio do painel."
            404 -> "API Xtream não encontrada nesse endereço (HTTP 404). Confira a URL e a porta do servidor."
            in 500..599 -> "Servidor temporariamente fora do ar ou instável (HTTP $code)."
            else -> "Servidor retornou erro HTTP $code."
        }
    }

    private fun diagnoseNonJsonPayload(cleaned: String): String {
        val lower = cleaned.lowercase(Locale.US)
        return when {
            "cloudflare" in lower || "cf-browser-verification" in lower || "just a moment" in lower || "attention required" in lower ->
                "Acesso bloqueado por proteção do servidor (Cloudflare/Firewall)."
            lower.startsWith("<!doctype") || lower.startsWith("<html") || "<html" in lower ->
                "O endereço retornou uma página web em vez da API Xtream. Confira a URL e a porta."
            cleaned == "[]" || cleaned == "null" ->
                "O servidor respondeu sem dados de autenticação. Verifique usuário, senha e validade da conta."
            else ->
                "Resposta inválida do servidor (formato não reconhecido pela API Xtream)."
        }
    }

    private fun formatFriendlyError(e: Throwable): String {
        val rawMsg = e.message.orEmpty()
        if (e is IllegalStateException && rawMsg.isNotBlank() && !rawMsg.contains("End of input", ignoreCase = true)) {
            return rawMsg
        }
        var cur: Throwable? = e
        var depth = 0
        while (cur != null && depth < 6) {
            when (cur) {
                is UnknownHostException ->
                    return "Não foi possível localizar o servidor (DNS). Verifique o endereço digitado e sua internet."
                is SocketTimeoutException ->
                    return "Tempo esgotado ao conectar no servidor. O painel pode estar lento ou fora do ar."
                is ConnectException ->
                    return "Não foi possível conectar ao servidor. Verifique o endereço, a porta e sua conexão."
                is MalformedURLException ->
                    return "Endereço do servidor malformado. Use o formato http://servidor.com:8080."
                is org.json.JSONException ->
                    return if (cur.message.orEmpty().contains("End of input", ignoreCase = true)) {
                        "O servidor respondeu vazio (sem dados). Verifique endereço, usuário/senha ou bloqueio do painel."
                    } else {
                        "Resposta inválida recebida do servidor (JSON malformado)."
                    }
            }
            if (isCertificateFailure(cur)) {
                return "Falha de certificado SSL/HTTPS no servidor. Tente usar http:// ou verifique o endereço."
            }
            cur = cur.cause
            depth++
        }
        if (rawMsg.contains("End of input", ignoreCase = true)) {
            return "O servidor respondeu vazio (sem dados). Verifique endereço, usuário/senha ou bloqueio do painel."
        }
        return rawMsg.ifBlank { "Erro ao conectar no servidor (${e.javaClass.simpleName})." }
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

    private fun openWithFallbackUserAgents(urlStr: String): HttpURLConnection {
        val allowCertFallback = !isOfficialCentralHost(urlStr)
        var useCertFallback = false

        var lastConn: HttpURLConnection? = null
        var lastError: Throwable? = null

        for (ua in fallbackUserAgents) {
            try {
                val conn = openFollowingRedirects(urlStr, ua, 5, allowInsecureCert = useCertFallback)
                if (conn.responseCode in 200..299) return conn
                lastConn?.disconnect()
                lastConn = conn
            } catch (e: Throwable) {
                lastError = e
                if (allowCertFallback && !useCertFallback && isCertificateFailure(e)) {
                    useCertFallback = true
                    try {
                        val conn = openFollowingRedirects(urlStr, ua, 5, allowInsecureCert = true)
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
        throw (lastError as? Exception) ?: IllegalStateException("Falha ao abrir conexão HTTP")
    }

    private fun openFollowingRedirects(
        urlStr: String,
        userAgent: String,
        redirectsLeft: Int,
        allowInsecureCert: Boolean = false,
        acceptHeader: String = "*/*"
    ): HttpURLConnection {
        val url = URL(urlStr)
        val scheme = url.protocol.lowercase()
        if (scheme != "http" && scheme != "https") {
            throw IllegalArgumentException("Protocolo não suportado: $scheme")
        }
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 120000
            requestMethod = "GET"
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept", acceptHeader)
        }
        if (conn is HttpsURLConnection && allowInsecureCert && !isOfficialCentralHost(urlStr)) {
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
                val nextAllowFallback = allowInsecureCert && !isOfficialCentralHost(resolvedUrl.toString())
                return openFollowingRedirects(
                    urlStr = resolvedUrl.toString(),
                    userAgent = userAgent,
                    redirectsLeft = redirectsLeft - 1,
                    allowInsecureCert = nextAllowFallback,
                    acceptHeader = acceptHeader
                )
            }
        }
        return conn
    }

    private class CountingInputStream(input: InputStream) : FilterInputStream(input) {
        @Volatile
        var bytesRead: Long = 0L
            private set

        override fun read(): Int {
            val r = super.read()
            if (r != -1) bytesRead++
            return r
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = super.read(b, off, len)
            if (count > 0) bytesRead += count
            return count
        }
    }

    companion object {
        val errorMap: MutableStateFlow<Map<Long, String>> = MutableStateFlow(emptyMap())

        fun setError(serverId: Long, message: String) {
            errorMap.value = errorMap.value + (serverId to message)
        }

        fun isOfficialCentralHost(rawUrl: String): Boolean {
            val host = runCatching { URL(rawUrl).host.orEmpty() }.getOrDefault("").lowercase()
            return host == "webplay.clica.my" || host.endsWith(".webplay.clica.my")
        }

        fun clearError(serverId: Long) {
            errorMap.value = errorMap.value - serverId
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

        fun normalize(input: String): String {
            return Normalizer.normalize(input.lowercase().trim(), Normalizer.Form.NFD)
                .replace("\\p{InCombiningDiacriticalMarks}+".toRegex(), "")
                .replace("\\s+".toRegex(), " ")
        }
    }
}
