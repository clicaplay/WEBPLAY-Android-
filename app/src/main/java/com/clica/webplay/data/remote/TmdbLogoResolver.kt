package com.clica.webplay.data.remote

import android.util.LruCache
import com.clica.webplay.data.network.WebplayResilientDns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.util.Locale

/**
 * Resolve dinamicamente o ClearLogo transparente (PNG) de filmes e séries via API v3 do TMDB
 * utilizando HttpURLConnection nativo + fallback DNS-over-HTTPS (sem dependências externas).
 */
class TmdbLogoResolver(
    private val tmdbApiKey: String
) {
    companion object {
        private const val TMDB_BASE_URL = "https://api.themoviedb.org/3"
        private const val TMDB_IMAGE_ORIGINAL = "https://image.tmdb.org/t/p/w500"
        private const val NO_LOGO_SENTINEL = "NONE"
    }

    private val memoryCache = LruCache<String, String>(200)
    private val overviewCache = LruCache<String, String>(200)

    enum class MediaType(val pathSegment: String) {
        MOVIE("movie"),
        TV("tv")
    }

    suspend fun getClearLogoUrl(
        tmdbId: Int,
        mediaType: MediaType
    ): String? = withContext(Dispatchers.IO) {
        if (tmdbId <= 0 || tmdbApiKey.isBlank()) return@withContext null

        val cacheKey = "${mediaType.pathSegment}_$tmdbId"
        memoryCache.get(cacheKey)?.let { cached ->
            return@withContext if (cached == NO_LOGO_SENTINEL) null else cached
        }

        val url = "$TMDB_BASE_URL/${mediaType.pathSegment}/$tmdbId/images" +
            "?api_key=$tmdbApiKey&include_image_language=pt-BR,pt,en,null"

        var conn: HttpURLConnection? = null
        val resolvedUrl = try {
            conn = WebplayResilientDns.openResilientConnection(
                urlString = url,
                connectTimeoutMs = 8_000,
                readTimeoutMs = 10_000
            ).apply {
                requestMethod = "GET"
                setRequestProperty("Accept", "application/json")
            }

            if (conn.responseCode !in 200..299) {
                null
            } else {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val logos = json.optJSONArray("logos")
                if (logos == null || logos.length() == 0) {
                    null
                } else {
                    data class CandidateLogo(
                        val filePath: String,
                        val isoLang: String?,
                        val voteAverage: Double,
                        val width: Int
                    )

                    val candidates = buildList {
                        for (i in 0 until logos.length()) {
                            val item = logos.optJSONObject(i) ?: continue
                            val path = item.optString("file_path")
                            if (path.isNullOrBlank() || path.endsWith(".svg", ignoreCase = true)) continue
                            val lang = if (item.isNull("iso_639_1")) null else item.optString("iso_639_1")
                            add(
                                CandidateLogo(
                                    filePath = path,
                                    isoLang = lang,
                                    voteAverage = item.optDouble("vote_average", 0.0),
                                    width = item.optInt("width", 0)
                                )
                            )
                        }
                    }

                    val best = candidates.sortedWith(
                        compareBy<CandidateLogo>(
                            {
                                when (it.isoLang?.lowercase(Locale.ROOT)) {
                                    "pt" -> 0
                                    "en" -> 1
                                    null, "" -> 2
                                    else -> 3
                                }
                            },
                            { -it.voteAverage },
                            { -it.width }
                        )
                    ).firstOrNull()

                    best?.let { "$TMDB_IMAGE_ORIGINAL${it.filePath}" }
                }
            }
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }

        memoryCache.put(cacheKey, resolvedUrl ?: NO_LOGO_SENTINEL)
        resolvedUrl
    }

    /**
     * Busca a sinopse oficial em pt-BR no TMDB para substituir textos vazios ou com acentuação corrompida.
     */
    suspend fun getOverviewPtBr(
        tmdbId: Int,
        mediaType: MediaType
    ): String? = withContext(Dispatchers.IO) {
        if (tmdbId <= 0 || tmdbApiKey.isBlank()) return@withContext null

        val cacheKey = "ov_${mediaType.pathSegment}_$tmdbId"
        overviewCache.get(cacheKey)?.let { cached ->
            return@withContext if (cached == NO_LOGO_SENTINEL) null else cached
        }

        val url = "$TMDB_BASE_URL/${mediaType.pathSegment}/$tmdbId" +
            "?api_key=$tmdbApiKey&language=pt-BR"

        var conn: HttpURLConnection? = null
        val overview = try {
            conn = WebplayResilientDns.openResilientConnection(
                urlString = url,
                connectTimeoutMs = 8_000,
                readTimeoutMs = 10_000
            ).apply {
                requestMethod = "GET"
                setRequestProperty("Accept", "application/json")
            }

            if (conn.responseCode !in 200..299) {
                null
            } else {
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val json = JSONObject(body)
                json.optString("overview", "")
                    .trim()
                    .takeIf { it.isNotBlank() && it != "null" }
            }
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }

        overviewCache.put(cacheKey, overview ?: NO_LOGO_SENTINEL)
        overview
    }
}
