package com.clica.webplay.data.remote

import android.util.JsonReader
import android.util.JsonToken
import com.clica.webplay.data.local.MediaItemEntity
import com.clica.webplay.data.local.MediaType
import com.clica.webplay.data.local.ServerEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.text.Normalizer
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

data class SyncCatalogResult(
    val items: List<MediaItemEntity>,
    val moviesCount: Int,
    val seriesCount: Int,
    val channelsCount: Int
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
        var rawHost = hostUrl.trim()
        val apiIdx = rawHost.indexOf("/player_api.php", ignoreCase = true)
        if (apiIdx != -1) rawHost = rawHost.substring(0, apiIdx)
        val getIdx = rawHost.indexOf("/get.php", ignoreCase = true)
        if (getIdx != -1) rawHost = rawHost.substring(0, getIdx)
        rawHost = rawHost.trimEnd('/')
        return if (rawHost.startsWith("http://", true) || rawHost.startsWith("https://", true)) {
            rawHost
        } else {
            "http://$rawHost"
        }
    }

    suspend fun fetchCatalog(server: ServerEntity): SyncCatalogResult = withContext(Dispatchers.IO) {
        clearError(server.id)
        try {
            val cleanHost = resolveCleanHost(server.hostUrl)
            val encUser = URLEncoder.encode(server.username.trim(), "UTF-8")
            val encPass = URLEncoder.encode(server.password.trim(), "UTF-8")
            val baseUrl = "$cleanHost/player_api.php?username=$encUser&password=$encPass"

            // 1. Valida autenticação
            val authText = fetchSmallText(baseUrl)
            val authObj = JSONObject(authText)
            val userInfo = authObj.optJSONObject("user_info")
            val isAuthOk = userInfo != null && (
                userInfo.optInt("auth", 0) == 1 ||
                userInfo.optString("auth", "").equals("1", ignoreCase = true) ||
                userInfo.optString("auth", "").equals("true", ignoreCase = true) ||
                userInfo.optString("status", "").equals("Active", ignoreCase = true)
            )
            if (!isAuthOk) {
                throw IllegalStateException("Login recusado pelo painel (status: ${userInfo?.optString("status", "desconhecido")})")
            }

            // 2. Busca mapas de categorias reais (get_live_categories, get_vod_categories, get_series_categories)
            val liveCategories = fetchCategoryMap("$baseUrl&action=get_live_categories")
            val vodCategories = fetchCategoryMap("$baseUrl&action=get_vod_categories")
            val seriesCategories = fetchCategoryMap("$baseUrl&action=get_series_categories")

            val items = mutableListOf<MediaItemEntity>()
            val maxPerCategory = 2500

            // 3. Lê cada categoria em streaming
            val channelsCount = streamCategory(
                urlStr = "$baseUrl&action=get_live_streams",
                serverId = server.id,
                cleanHost = cleanHost,
                encUser = encUser,
                encPass = encPass,
                type = MediaType.LIVE_CHANNEL,
                categoryMap = liveCategories,
                maxItems = maxPerCategory,
                outList = items
            )

            val moviesCount = streamCategory(
                urlStr = "$baseUrl&action=get_vod_streams",
                serverId = server.id,
                cleanHost = cleanHost,
                encUser = encUser,
                encPass = encPass,
                type = MediaType.MOVIE,
                categoryMap = vodCategories,
                maxItems = maxPerCategory,
                outList = items
            )

            val seriesCount = streamCategory(
                urlStr = "$baseUrl&action=get_series",
                serverId = server.id,
                cleanHost = cleanHost,
                encUser = encUser,
                encPass = encPass,
                type = MediaType.SERIES,
                categoryMap = seriesCategories,
                maxItems = maxPerCategory,
                outList = items
            )

            if (items.isEmpty()) {
                throw IllegalStateException("Login Active, mas 0 itens retornados nas listas.")
            }

            SyncCatalogResult(items, moviesCount, seriesCount, channelsCount)
        } catch (e: Throwable) {
            val msg = e.message ?: e.javaClass.simpleName
            setError(server.id, msg)
            throw IllegalStateException(msg, e)
        }
    }

    /**
     * Consulta get_series_info na Xtream Codes API para o servidor de origem da série,
     * interpretando temporadas e episódios mesmo quando diferentes servidores variam o formato JSON.
     */
    suspend fun fetchSeriesInfo(server: ServerEntity, seriesId: String): SeriesInfoResult = withContext(Dispatchers.IO) {
        val cleanHost = resolveCleanHost(server.hostUrl)
        val encUser = URLEncoder.encode(server.username.trim(), "UTF-8")
        val encPass = URLEncoder.encode(server.password.trim(), "UTF-8")
        val urlStr = "$cleanHost/player_api.php?username=$encUser&password=$encPass&action=get_series_info&series_id=${URLEncoder.encode(seriesId.trim(), "UTF-8")}"

        val rawJson = fetchSmallText(urlStr)
        val root = JSONObject(rawJson)

        val infoObj = root.optJSONObject("info")
        val synopsis = infoObj?.optString("plot")?.takeIf { it.isNotBlank() && it != "null" }
        val cover = sanitizeImageUrl(infoObj?.optString("cover")?.takeIf { it.isNotBlank() && it != "null" }, cleanHost)
        val genre = infoObj?.optString("genre")?.takeIf { it.isNotBlank() && it != "null" }
        val releaseDate = (infoObj?.optString("releaseDate")?.takeIf { it.isNotBlank() && it != "null" }
            ?: infoObj?.optString("release_date")?.takeIf { it.isNotBlank() && it != "null" })
        val rating = infoObj?.optString("rating")?.takeIf { it.isNotBlank() && it != "null" && it != "0" }

        // Mapeia nomes personalizados de temporadas se vierem no array "seasons"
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
                // Alguns painéis retornam episodes como array de arrays (índice = temporada)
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

    private fun streamCategory(
        urlStr: String,
        serverId: Long,
        cleanHost: String,
        encUser: String,
        encPass: String,
        type: MediaType,
        categoryMap: Map<String, String>,
        maxItems: Int,
        outList: MutableList<MediaItemEntity>
    ): Int {
        var count = 0
        var conn: HttpURLConnection? = null
        try {
            conn = openWithFallbackUserAgents(urlStr)
            if (conn.responseCode !in 200..299) return 0

            val defaultCat = when (type) {
                MediaType.LIVE_CHANNEL -> "TV ao Vivo"
                MediaType.MOVIE -> "Filmes"
                MediaType.SERIES -> "Séries"
            }

            JsonReader(InputStreamReader(conn.inputStream, "UTF-8")).use { reader ->
                reader.isLenient = true
                if (reader.peek() != JsonToken.BEGIN_ARRAY) return 0
                reader.beginArray()
                while (reader.hasNext() && count < maxItems) {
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

                    outList.add(
                        MediaItemEntity(
                            compositeId = "${serverId}_${prefix}_$finalId",
                            serverId = serverId,
                            remoteStreamId = finalId,
                            title = finalName,
                            normalizedTitle = normalize(finalName),
                            tmdbId = if (type == MediaType.LIVE_CHANNEL) null else tmdb,
                            type = type,
                            category = resolvedCategory,
                            posterUrl = sanitizeImageUrl(icon, cleanHost),
                            streamUrl = streamUrl,
                            isAvailable = true
                        )
                    )
                    count++
                }
            }
        } catch (_: Throwable) {
        } finally {
            conn?.disconnect()
        }
        return count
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

    private fun fetchSmallText(urlStr: String): String {
        val conn = openWithFallbackUserAgents(urlStr)
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Servidor retornou HTTP $code")
            }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun openWithFallbackUserAgents(urlStr: String): HttpURLConnection {
        val agents = listOf(
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36",
            "IPTVSmartersPro"
        )
        var lastConn: HttpURLConnection? = null
        for (ua in agents) {
            val conn = openFollowingRedirects(urlStr, ua, 5)
            if (conn.responseCode in 200..299) return conn
            lastConn?.disconnect()
            lastConn = conn
        }
        return lastConn ?: throw IllegalStateException("Falha ao abrir conexão HTTP")
    }

    private fun openFollowingRedirects(urlStr: String, userAgent: String, redirectsLeft: Int): HttpURLConnection {
        val url = URL(urlStr)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 60000
            requestMethod = "GET"
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept", "*/*")
        }
        if (conn is HttpsURLConnection) {
            conn.sslSocketFactory = trustAllSocketFactory
            conn.setHostnameVerifier { _, _ -> true }
        }
        val code = conn.responseCode
        if (code in 301..308 && redirectsLeft > 0) {
            val location = conn.getHeaderField("Location")
            conn.disconnect()
            if (!location.isNullOrBlank()) {
                val resolved = URL(url, location).toString()
                return openFollowingRedirects(resolved, userAgent, redirectsLeft - 1)
            }
        }
        return conn
    }

    companion object {
        val errorMap: MutableStateFlow<Map<Long, String>> = MutableStateFlow(emptyMap())

        fun setError(serverId: Long, message: String) {
            errorMap.value = errorMap.value + (serverId to message)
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
        }
    }
}
