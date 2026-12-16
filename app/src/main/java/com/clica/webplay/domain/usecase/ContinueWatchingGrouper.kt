package com.clica.webplay.domain.usecase

import java.util.Locale

data class WatchProgressRecord(
    val streamId: String,
    val title: String,
    val seriesId: String? = null,
    val seriesTitle: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeTitle: String? = null,
    val backdropUrl: String? = null,
    val posterUrl: String? = null,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtEpochMs: Long,
    val nextEpisodeStreamId: String? = null,
    val nextEpisodeSeason: Int? = null,
    val nextEpisodeNumber: Int? = null,
    val nextEpisodeTitle: String? = null,
    val nextEpisodeBackdropUrl: String? = null
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

    val remainingMinutes: Int
        get() = if (durationMs > positionMs) {
            ((durationMs - positionMs) / 60_000L).toInt().coerceAtLeast(1)
        } else {
            0
        }
}

data class ContinueWatchingCardModel(
    val targetStreamId: String,
    val groupKey: String,
    val primaryTitle: String,
    val subtitle: String,
    val thumbnailUrl: String?,
    val fallbackPosterUrl: String?,
    val progressFraction: Float,
    val isNextEpisodeSuggestion: Boolean
)

class ContinueWatchingGrouper {

    companion object {
        private const val COMPLETION_THRESHOLD = 0.92f
        private const val MIN_VISIBLE_PROGRESS = 0.02f
    }

    fun buildCards(
        records: List<WatchProgressRecord>,
        maxItems: Int = 15
    ): List<ContinueWatchingCardModel> {
        if (records.isEmpty()) return emptyList()

        val groupedByShow = records.groupBy { record ->
            resolveGroupKey(record)
        }

        val latestPerGroup = groupedByShow.mapNotNull { (groupKey, groupRecords) ->
            val latest = groupRecords.maxByOrNull { it.updatedAtEpochMs } ?: return@mapNotNull null
            mapToCard(groupKey, latest)
        }

        return latestPerGroup.take(maxItems)
    }

    private fun resolveGroupKey(record: WatchProgressRecord): String {
        if (!record.seriesId.isNullOrBlank()) {
            return "series_${record.seriesId.trim()}"
        }
        if (!record.seriesTitle.isNullOrBlank()) {
            val normalized = record.seriesTitle
                .lowercase(Locale.ROOT)
                .replace(Regex("[^a-z0-9]"), "")
            if (normalized.isNotBlank()) return "series_title_$normalized"
        }
        return "movie_${record.streamId}"
    }

    private fun mapToCard(
        groupKey: String,
        record: WatchProgressRecord
    ): ContinueWatchingCardModel? {
        val isSeries = record.seasonNumber != null && record.episodeNumber != null
        val progress = record.progressFraction

        if (isSeries && progress >= COMPLETION_THRESHOLD && !record.nextEpisodeStreamId.isNullOrBlank()) {
            val nextS = record.nextEpisodeSeason ?: record.seasonNumber ?: 1
            val nextE = record.nextEpisodeNumber ?: ((record.episodeNumber ?: 0) + 1)
            val code = String.format(Locale.ROOT, "T%02d:E%02d", nextS, nextE)
            val epName = record.nextEpisodeTitle?.takeIf { it.isNotBlank() }?.let { " • $it" } ?: ""

            return ContinueWatchingCardModel(
                targetStreamId = record.nextEpisodeStreamId,
                groupKey = groupKey,
                primaryTitle = record.seriesTitle ?: record.title,
                subtitle = "Próximo: $code$epName",
                thumbnailUrl = record.nextEpisodeBackdropUrl ?: record.backdropUrl ?: record.posterUrl,
                fallbackPosterUrl = record.posterUrl,
                progressFraction = 0f,
                isNextEpisodeSuggestion = true
            )
        }

        if (progress >= COMPLETION_THRESHOLD || progress < MIN_VISIBLE_PROGRESS) {
            return null
        }

        if (isSeries) {
            val code = String.format(
                Locale.ROOT,
                "T%02d:E%02d",
                record.seasonNumber,
                record.episodeNumber
            )
            val remaining = if (record.remainingMinutes > 0) " • Restam ${record.remainingMinutes} min" else ""
            return ContinueWatchingCardModel(
                targetStreamId = record.streamId,
                groupKey = groupKey,
                primaryTitle = record.seriesTitle ?: record.title,
                subtitle = "$code$remaining",
                thumbnailUrl = record.backdropUrl ?: record.posterUrl,
                fallbackPosterUrl = record.posterUrl,
                progressFraction = progress,
                isNextEpisodeSuggestion = false
            )
        }

        val remaining = if (record.remainingMinutes > 0) "Restam ${record.remainingMinutes} min" else "Em andamento"
        return ContinueWatchingCardModel(
            targetStreamId = record.streamId,
            groupKey = groupKey,
            primaryTitle = record.title,
            subtitle = remaining,
            thumbnailUrl = record.backdropUrl ?: record.posterUrl,
            fallbackPosterUrl = record.posterUrl,
            progressFraction = progress,
            isNextEpisodeSuggestion = false
        )
    }
}
