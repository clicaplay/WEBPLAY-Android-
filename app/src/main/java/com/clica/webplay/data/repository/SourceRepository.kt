package com.clica.webplay.data.repository

import com.clica.webplay.data.local.*
import com.clica.webplay.data.remote.IptvApiService
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope

class SourceRepository(
    val serverDao: ServerDao,
    val mediaDao: MediaDao,
    val watchHistoryDao: WatchHistoryDao,
    private val apiService: IptvApiService = IptvApiService()
) {
    suspend fun syncAllActiveServers() = supervisorScope {
        val activeServers = serverDao.getActiveServersSync()
        activeServers.forEach { server ->
            launch { syncSingleServer(server) }
        }
    }

    suspend fun syncSingleServer(server: ServerEntity) {
        serverDao.updateStatus(server.id, ConnectionStatus.SYNCING)
        try {
            val result = apiService.fetchCatalog(server)
            mediaDao.replaceServerMedia(server.id, result.items)
            serverDao.updateSyncSuccess(
                serverId = server.id,
                status = ConnectionStatus.ONLINE,
                timestamp = System.currentTimeMillis(),
                movies = result.moviesCount,
                series = result.seriesCount,
                channels = result.channelsCount
            )
        } catch (e: Exception) {
            serverDao.updateStatus(server.id, ConnectionStatus.ERROR)
        }
    }

    suspend fun addServerAndSync(customName: String, hostUrl: String, username: String, password: String) {
        val newId = serverDao.insertServer(
            ServerEntity(
                customName = customName.trim(),
                hostUrl = hostUrl.trim(),
                username = username.trim(),
                password = password.trim()
            )
        )
        syncSingleServer(
            ServerEntity(
                id = newId,
                customName = customName.trim(),
                hostUrl = hostUrl.trim(),
                username = username.trim(),
                password = password.trim()
            )
        )
    }

    // Popula servidores de exemplo na primeira abertura para teste imediato da UI
    suspend fun seedDemoDataIfEmpty() {
        if (serverDao.getServerCount() > 0) return

        val s1 = serverDao.insertServer(
            ServerEntity(
                customName = "Servidor Principal",
                hostUrl = "http://demo1.webplay.local",
                username = "demo1",
                password = "***",
                isActive = true,
                connectionStatus = ConnectionStatus.ONLINE,
                lastSyncTimestamp = System.currentTimeMillis(),
                moviesCount = 2,
                seriesCount = 1,
                channelsCount = 1
            )
        )
        val s2 = serverDao.insertServer(
            ServerEntity(
                customName = "Servidor 02",
                hostUrl = "http://demo2.webplay.local",
                username = "demo2",
                password = "***",
                isActive = true,
                connectionStatus = ConnectionStatus.ONLINE,
                lastSyncTimestamp = System.currentTimeMillis() - 3600_000L,
                moviesCount = 2,
                seriesCount = 1,
                channelsCount = 0
            )
        )

        val demoItems = listOf(
            MediaItemEntity(
                compositeId = "${s1}_m1",
                serverId = s1,
                remoteStreamId = "101",
                title = "Interestelar (4K)",
                normalizedTitle = "interestelar",
                tmdbId = "157336",
                type = MediaType.MOVIE,
                category = "Ficção Científica",
                posterUrl = null,
                streamUrl = "https://storage.googleapis.com/exoplayer-test-media-0/BigBuckBunny_320x180.mp4"
            ),
            MediaItemEntity(
                compositeId = "${s2}_m1",
                serverId = s2,
                remoteStreamId = "505",
                title = "Interestelar (Dublado)",
                normalizedTitle = "interestelar",
                tmdbId = "157336", // Mesmo tmdbId: agrupa como fonte alternativa!
                type = MediaType.MOVIE,
                category = "Ficção Científica",
                posterUrl = null,
                streamUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ElephantsDream.mp4"
            ),
            MediaItemEntity(
                compositeId = "${s1}_m2",
                serverId = s1,
                remoteStreamId = "102",
                title = "O Cavaleiro das Trevas",
                normalizedTitle = "o cavaleiro das trevas",
                tmdbId = "155",
                type = MediaType.MOVIE,
                category = "Ação",
                posterUrl = null,
                streamUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4"
            ),
            MediaItemEntity(
                compositeId = "${s1}_s1",
                serverId = s1,
                remoteStreamId = "201",
                title = "Breaking Bad",
                normalizedTitle = "breaking bad",
                tmdbId = "1396",
                type = MediaType.SERIES,
                category = "Drama",
                posterUrl = null,
                streamUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerEscapes.mp4"
            ),
            MediaItemEntity(
                compositeId = "${s2}_s1",
                serverId = s2,
                remoteStreamId = "601",
                title = "Breaking Bad",
                normalizedTitle = "breaking bad",
                tmdbId = "1396",
                type = MediaType.SERIES,
                category = "Drama",
                posterUrl = null,
                streamUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerFun.mp4"
            ),
            MediaItemEntity(
                compositeId = "${s1}_c1",
                serverId = s1,
                remoteStreamId = "301",
                title = "Esportes HD Ao Vivo",
                normalizedTitle = "esportes hd ao vivo",
                tmdbId = null,
                type = MediaType.LIVE_CHANNEL,
                category = "Esportes",
                posterUrl = null,
                streamUrl = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"
            )
        )
        mediaDao.insertAll(demoItems)
    }
}
