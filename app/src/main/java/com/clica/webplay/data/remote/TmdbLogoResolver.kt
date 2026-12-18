package com.clica.webplay.data.remote

import android.util.LruCache
import com.clica.webplay.data.network.WebplayResilientDns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.util.Locale

data class TmdbCastMember(
    val id: Int,
    val name: String,
    val character: String,
    val profileUrl: String?
)

data class TmdbSimilarItem(
    val tmdbId: Int,
    val title: String,
    val posterUrl: String?,
    val rating: Double,
    val year: String?
)

data class TmdbExtraDetails(
    val clearLogoUrl: String?,
    val cast: List<TmdbCastMember>,
    val similar: List<TmdbSimilarItem>,
    val overviewPtBr: String? = null
)

/**
 * Resolve dinamicamente ClearLogo transparente (PNG), sinopse oficial em pt-BR,
 * elenco e títulos semelhantes via API v3 do TMDB usando HttpURLConnection nativo
 * + fallback DNS-over-HTTPS (sem dependências externas).
 */
class TmdbLogoResolver(
    private val tmdbApiKey: String
) {
    companion object {
        private const val TMDB_BASE_URL = "https://api.themoviedb.org/3"
        private const val TMDB_IMAGE_LOGO = "https://image.tmdb.org/t/p/w500"
        private const val TMDB_IMAGE_PROFILE = "https://image.tmdb.org/t/p/w185"
        private const val TMDB_IMAGE_POSTER = "https://image.tmdb.org/t/p/w342"
        private const val NO_LOGO_SENTINEL = "NONE"
    }

    private val memoryCache = LruCache<String, String>(200)
    private val overviewCache = LruCache<String, String>(200)
    private val extraDetailsCache = LruCache<String, TmdbExtraDetails>(120)

    enum class MediaType(val pathSegment: String) {
        MOVIE("movie"),
        TV("tv")
    }

    private fun pickBestClearLogo(logos: JSONArray?): String? {
        if (logos == null || logos.length() == 0) return null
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

        return best?.let { "$TMDB_IMAGE_LOGO${it.filePath}" }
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
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val json = JSONObject(body)
                pickBestClearLogo(json.optJSONArray("logos"))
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

    /**
     * Carrega em uma única chamada HTTP o ClearLogo, o elenco (credits),
     * os títulos semelhantes/recomendados e a sinopse em pt-BR.
     */
    suspend fun getExtraDetails(
        tmdbId: Int,
        mediaType: MediaType
    ): TmdbExtraDetails? = withContext(Dispatchers.IO) {
        if (tmdbId <= 0 || tmdbApiKey.isBlank()) return@withContext null

        val extraKey = "extra_${mediaType.pathSegment}_$tmdbId"
        extraDetailsCache.get(extraKey)?.let { return@withContext it }

        val url = "$TMDB_BASE_URL/${mediaType.pathSegment}/$tmdbId" +
            "?api_key=$tmdbApiKey&language=pt-BR" +
            "&append_to_response=credits,recommendations,similar,images" +
            "&include_image_language=pt-BR,pt,en,null"

        var conn: HttpURLConnection? = null
        val parsed = try {
            conn = WebplayResilientDns.openResilientConnection(
                urlString = url,
                connectTimeoutMs = 8_000,
                readTimeoutMs = 12_000
            ).apply {
                requestMethod = "GET"
                setRequestProperty("Accept", "application/json")
            }

            if (conn.responseCode !in 200..299) {
                null
            } else {
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val json = JSONObject(body)

                val overviewPt = json.optString("overview", "")
                    .trim()
                    .takeIf { it.isNotBlank() && it != "null" }

                val clearLogo = pickBestClearLogo(
                    json.optJSONObject("images")?.optJSONArray("logos")
                )

                val castList = buildList {
                    val castArr = json.optJSONObject("credits")?.optJSONArray("cast")
                    if (castArr != null) {
                        val limit = minOf(castArr.length(), 14)
                        for (i in 0 until limit) {
                            val obj = castArr.optJSONObject(i) ?: continue
                            val name = obj.optString("name", "").trim()
                            if (name.isBlank()) continue
                            val character = obj.optString("character", "").trim()
                            val profilePath = obj.optString("profile_path", "")
                                .trim()
                                .takeIf { it.isNotBlank() && it != "null" }
                            add(
                                TmdbCastMember(
                                    id = obj.optInt("id", i),
                                    name = name,
                                    character = character,
                                    profileUrl = profilePath?.let { "$TMDB_IMAGE_PROFILE$it" }
                                )
                            )
                        }
                    }
                }

                val seenIds = LinkedHashSet<Int>()
                val similarList = buildList {
                    fun collectFrom(array: JSONArray?) {
                        if (array == null) return
                        for (i in 0 until array.length()) {
                            if (size >= 16) return
                            val obj = array.optJSONObject(i) ?: continue
                            val id = obj.optInt("id", 0)
                            if (id <= 0 || id == tmdbId || !seenIds.add(id)) continue
                            val rawTitle = obj.optString("title", "")
                                .ifBlank { obj.optString("name", "") }
                                .trim()
                            if (rawTitle.isBlank()) continue
                            val posterPath = obj.optString("poster_path", "")
                                .trim()
                                .takeIf { it.isNotBlank() && it != "null" }
                            val rawDate = obj.optString("release_date", "")
                                .ifBlank { obj.optString("first_air_date", "") }
                                .trim()
                            add(
                                TmdbSimilarItem(
                                    tmdbId = id,
                                    title = rawTitle,
                                    posterUrl = posterPath?.let { "$TMDB_IMAGE_POSTER$it" },
                                    rating = obj.optDouble("vote_average", 0.0),
                                    year = rawDate.take(4).takeIf { it.length == 4 }
                                )
                            )
                        }
                    }
                    collectFrom(json.optJSONObject("recommendations")?.optJSONArray("results"))
                    collectFrom(json.optJSONObject("similar")?.optJSONArray("results"))
                }

                val logoCacheKey = "${mediaType.pathSegment}_$tmdbId"
                memoryCache.put(logoCacheKey, clearLogo ?: NO_LOGO_SENTINEL)
                if (!overviewPt.isNullOrBlank()) {
                    overviewCache.put("ov_${mediaType.pathSegment}_$tmdbId", overviewPt)
                }

                TmdbExtraDetails(
                    clearLogoUrl = clearLogo,
                    cast = castList,
                    similar = similarList,
                    overviewPtBr = overviewPt
                )
            }
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }

        if (parsed != null) {
            extraDetailsCache.put(extraKey, parsed)
        }
        parsed
    }
}
