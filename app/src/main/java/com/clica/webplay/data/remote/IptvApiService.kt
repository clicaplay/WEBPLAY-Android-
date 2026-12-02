package com.clica.webplay.data.remote

import com.clica.webplay.data.local.MediaItemEntity
import com.clica.webplay.data.local.MediaType
import com.clica.webplay.data.local.ServerEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer

data class SyncCatalogResult(
    val items: List<MediaItemEntity>,
    val moviesCount: Int,
    val seriesCount: Int,
    val channelsCount: Int
)

class IptvApiService {

    suspend fun fetchCatalog(server: ServerEntity): SyncCatalogResult = withContext(Dispatchers.IO) {
        val rawHost = server.hostUrl.trim().trimEnd('/')
        val cleanHost = if (rawHost.startsWith("http://") || rawHost.startsWith("https://")) {
            rawHost
        } else {
            "http://$rawHost"
        }

        val encUser = URLEncoder.encode(server.username.trim(), "UTF-8")
        val encPass = URLEncoder.encode(server.password.trim(), "UTF-8")

        val items = mutableListOf<MediaItemEntity>()
        var moviesCount = 0
        var seriesCount = 0
        var channelsCount = 0

        val vodJson = httpGet("$cleanHost/player_api.php?username=$encUser&password=$encPass&action=get_vod_streams")
        val seriesJson = httpGet("$cleanHost/player_api.php?username=$encUser&password=$encPass&action=get_series")
        val liveJson = httpGet("$cleanHost/player_api.php?username=$encUser&password=$encPass&action=get_live_streams")

        if (vodJson != null && vodJson.trim().startsWith("[")) {
            try {
                val arr = JSONArray(vodJson)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val id = obj.optString("stream_id")
                    val name = obj.optString("name", "Filme $id")
                    val ext = obj.optString("container_extension", "mp4").ifBlank { "mp4" }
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
                            category = obj.optString("category_name", "Filmes").ifBlank { "Filmes" },
                            posterUrl = obj.optString("stream_icon").takeIf { it.isNotBlank() },
                            streamUrl = "$cleanHost/movie/$encUser/$encPass/$id.$ext",
                            isAvailable = true
                        )
                    )
                    moviesCount++
                }
            } catch (_: Exception) {}
        }

        if (seriesJson != null && seriesJson.trim().startsWith("[")) {
            try {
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
                            category = obj.optString("category_name", "Séries").ifBlank { "Séries" },
                            posterUrl = obj.optString("cover").takeIf { it.isNotBlank() },
                            streamUrl = "$cleanHost/series/$encUser/$encPass/$id.mp4",
                            isAvailable = true
                        )
                    )
                    seriesCount++
                }
            } catch (_: Exception) {}
        }

        if (liveJson != null && liveJson.trim().startsWith("[")) {
            try {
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
                            category = obj.optString("category_name", "TV ao Vivo").ifBlank { "TV ao Vivo" },
                            posterUrl = obj.optString("stream_icon").takeIf { it.isNotBlank() },
                            streamUrl = "$cleanHost/live/$encUser/$encPass/$id.m3u8",
                            isAvailable = true
                        )
                    )
                    channelsCount++
                }
            } catch (_: Exception) {}
        }

        if (items.isEmpty()) {
            throw IllegalStateException("Nenhum conteúdo retornado por ${server.customName}")
        }

        SyncCatalogResult(items, moviesCount, seriesCount, channelsCount)
    }

    private fun httpGet(urlStr: String, redirectsLeft: Int = 3): String? {
        if (redirectsLeft < 0) return null
        return try {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 60000
                requestMethod = "GET"
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                setRequestProperty("Accept", "application/json, */*")
            }
            val code = conn.responseCode
            if (code in 301..308) {
                val newLocation = conn.getHeaderField("Location")
                conn.disconnect()
                if (!newLocation.isNullOrBlank()) {
                    return httpGet(newLocation, redirectsLeft - 1)
                }
            }
            if (code in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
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
