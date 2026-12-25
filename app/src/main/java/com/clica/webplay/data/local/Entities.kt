package com.clica.webplay.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class ConnectionStatus { ONLINE, OFFLINE, SYNCING, ERROR }

enum class MediaType(val label: String) {
    MOVIE("Filmes"),
    SERIES("Séries"),
    LIVE_CHANNEL("Canais")
}

@Entity(tableName = "servers")
data class ServerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val customName: String,
    val hostUrl: String,
    val username: String,
    val password: String,
    val isActive: Boolean = true,
    val connectionStatus: ConnectionStatus = ConnectionStatus.ONLINE,
    val lastSyncTimestamp: Long = 0L,
    val moviesCount: Int = 0,
    val seriesCount: Int = 0,
    val channelsCount: Int = 0
)

@Entity(
    tableName = "media_items",
    foreignKeys = [
        ForeignKey(
            entity = ServerEntity::class,
            parentColumns = ["id"],
            childColumns = ["serverId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("serverId"),
        Index("normalizedTitle"),
        Index("tmdbId"),
        Index("category"),
        Index("type"),
        Index("isAdult"),
        Index("logicalChannelKey"),
        Index("rating"),
        Index(value = ["type", "isAdult", "serverId"]),
        Index(value = ["type", "isAdult", "rating"]),
        Index(value = ["category", "type", "isAdult"])
    ]
)
data class MediaItemEntity(
    @PrimaryKey val compositeId: String,
    val serverId: Long,
    val remoteStreamId: String,
    val title: String,
    val normalizedTitle: String,
    val tmdbId: String?,
    val type: MediaType,
    val category: String,
    val posterUrl: String?,
    val streamUrl: String,
    val isAvailable: Boolean = true,
    val isAdult: Boolean = false,
    val logicalChannelKey: String = "",
    val logicalChannelName: String = "",
    val qualityLabel: String = "",
    val qualityRank: Int = 0,
    val rating: Double = 0.0
)

@Entity(
    tableName = "watch_history",
    indices = [
        Index("profileId"),
        Index("isCompleted"),
        Index("updatedAt")
    ]
)
data class WatchHistoryEntity(
    @PrimaryKey val contentGroupKey: String,
    val profileId: String = "default",
    val mediaType: MediaType = MediaType.MOVIE,
    val title: String = "",
    val posterUrl: String? = null,
    val lastPlayedServerId: Long,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeId: String? = null,
    val episodeTitle: String? = null,
    val nextSeasonNumber: Int? = null,
    val nextEpisodeNumber: Int? = null,
    val nextEpisodeId: String? = null,
    val nextEpisodeTitle: String? = null,
    val nextEpisodeStreamUrl: String? = null,
    val positionMs: Long,
    val durationMs: Long,
    val isCompleted: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "favorites",
    indices = [
        Index("type"),
        Index("isAdult")
    ]
)
data class FavoriteEntity(
    @PrimaryKey val contentGroupKey: String,
    val representativeCompositeId: String,
    val title: String,
    val normalizedTitle: String,
    val type: MediaType,
    val category: String,
    val posterUrl: String?,
    val isAdult: Boolean = false,
    val logicalChannelKey: String = "",
    val addedAt: Long = System.currentTimeMillis()
)

data class ContentSourceUiModel(
    val compositeId: String,
    val serverId: Long,
    val serverName: String,
    val connectionStatus: ConnectionStatus,
    val isAvailable: Boolean,
    val streamUrl: String,
    val qualityLabel: String = "",
    val qualityRank: Int = 0
)

data class CategoryCountItem(
    val category: String,
    val itemCount: Int
)

data class ContinueWatchingUiModel(
    val history: WatchHistoryEntity,
    val mediaItem: MediaItemEntity
)
