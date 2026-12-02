package com.clica.webplay.data.remote

import com.clica.webplay.data.local.MediaItemEntity
import com.clica.webplay.data.local.MediaType
import com.clica.webplay.data.local.ServerEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer

data class SyncCatalogResult(
    val items: List<MediaItemEntity>,
    val moviesCount: Int,
    val seriesCount: Int,
    val channelsCount: Int
)

class IptvApiService {

    suspend fun fetchCatalog(server: ServerEntity): SyncCatalogResult = withContext(Dispatchers.IO) {
        val cleanHost = server.hostUrl.trimEnd('/')
        val items = mutableListOf<MediaItemEntity>()

        // Consulta Xtream Codes API (Filmes, Séries e Canais) de forma isolada
        val vodJson = httpGet("$cleanHost/player_api.php?username=${server.username}&password=${server.password}&action=get_vod_streams")
        val seriesJson = httpGet("$cleanHost/player_api.php?username=${server.username}&password=${server.password}&action=get_series")
        val liveJson = httpGet("$cleanHost/player_api.php?username=${server.username}&password=${server.password}&action=get_live_streams")

        var moviesCount = 0
        var seriesCount = 0
        var channelsCount = 0

        if (vodJson != null) {
            val arr = JSONArray(vodJson)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val id = obj.optString("stream_id")
                val name = obj.optString("name", "Filme $id")
                val ext = obj.optString("container_extension", "mp4")
                val tmdb = obj.optString("tmdb").takeIf { it.isNotBlank() && it != "null" }
                items.add(
                    MediaItemEntity(
                        compositeId = "${server.id}_vod_$id",
                        serverId = server.id,
                        remoteStreamId = id,
                        title = name,
                        normalizedTitle = normalize(name),
                        tmdbId = tmdb,
                        type = MediaType.MOVIE,
                        category = obj.optString("category_name", "Filmes"),
                        posterUrl = obj.optString("stream_icon").takeIf { it.isNotBlank() },
                        streamUrl = "$cleanHost/movie/${server.username}/${server.password}/$id.$ext",
                        isAvailable = true
                    )
                )
                moviesCount++
            }
        }

        if (seriesJson != null) {
            val arr = JSONArray(seriesJson)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val id = obj.optString("series_id")
                val name = obj.optString("name", "Série $id")
                val tmdb = obj.optString("tmdb").takeIf { it.isNotBlank() && it != "null" }
                items.add(
                    MediaItemEntity(
                        compositeId = "${server.id}_ser_$id",
                        serverId = server.id,
                        remoteStreamId = id,
                        title = name,
                        normalizedTitle = normalize(name),
                        tmdbId = tmdb,
                        type = MediaType.SERIES,
                        category = obj.optString("category_name", "Séries"),
                        posterUrl = obj.optString("cover").takeIf { it.isNotBlank() },
                        streamUrl = "$cleanHost/series/${server.username}/${server.password}/$id.mp4",
                        isAvailable = true
                    )
                )
                seriesCount++
            }
        }

        if (liveJson != null) {
            val arr = JSONArray(liveJson)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val id = obj.optString("stream_id")
                val name = obj.optString("name", "Canal $id")
                items.add(
                    MediaItemEntity(
                        compositeId = "${server.id}_live_$id",
                        serverId = server.id,
                        remoteStreamId = id,
                        title = name,
                        normalizedTitle = normalize(name),
                        tmdbId = null,
                        type = MediaType.LIVE_CHANNEL,
                        category = obj.optString("category_name", "TV ao Vivo"),
                        posterUrl = obj.optString("stream_icon").takeIf { it.isNotBlank() },
                        streamUrl = "$cleanHost/live/${server.username}/${server.password}/$id.m3u8",
                        isAvailable = true
                    )
                )
                channelsCount++
            }
        }

        if (items.isEmpty() && vodJson == null && seriesJson == null && liveJson == null) {
            throw IllegalStateException("Não foi possível conectar ao servidor ${server.customName}")
        }

        SyncCatalogResult(items, moviesCount, seriesCount, channelsCount)
    }

    private fun httpGet(urlStr: String): String? {
        return try {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 10000
                requestMethod = "GET"
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else null
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        fun normalize(input: String): String {
            return Normalizer.normalize(input.lowercase().trim(), Normalizer.Form.NFD)
                .replace("\\p{InCombiningDiacriticalMarks}+".toRegex(), "")
        }
    }
}
