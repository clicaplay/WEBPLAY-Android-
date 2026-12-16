package com.clica.webplay.data.remote

import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

class TmdbLogoResolver(
    private val okHttpClient: OkHttpClient,
    private val tmdbApiKey: String
) {
    companion object {
        private const val TMDB_BASE_URL = "https://api.themoviedb.org/3"
        private const val TMDB_IMAGE_ORIGINAL = "https://image.tmdb.org/t/p/w500"
        private const val NO_LOGO_SENTINEL = "NONE"
    }

    private val memoryCache = LruCache<String, String>(200)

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

        val request = Request.Builder()
            .url(url)
            .get()
            .build()

        runCatching {
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body?.string() ?: return@use null
                val json = JSONObject(body)
                val logos = json.optJSONArray("logos") ?: return@use null
                if (logos.length() == 0) return@use null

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
                            when (it.isoLang?.lowercase()) {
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
        }.getOrNull().also { resolvedUrl ->
            memoryCache.put(cacheKey, resolvedUrl ?: NO_LOGO_SENTINEL)
        }
    }
}
