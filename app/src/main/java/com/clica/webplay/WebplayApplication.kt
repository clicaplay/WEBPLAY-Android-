package com.clica.webplay

import android.app.Application
import com.clica.webplay.data.local.CatalogSyncManager
import com.clica.webplay.data.local.ParentalControlManager
import com.clica.webplay.data.local.WebplayDatabase
import com.clica.webplay.data.local.WebplayEpgDatabase
import com.clica.webplay.data.local.WebplaySessionManager
import com.clica.webplay.data.repository.EpgRepository
import com.clica.webplay.data.repository.SourceRepository
import com.clica.webplay.data.util.WebplayImageLoader
import com.clica.webplay.data.util.WebplayPerfMonitor

/**
 * Container Application do WEBPLAY com inicialização preguiçosa (by lazy).
 * Evita bloquear o primeiro frame na MainActivity e preserva instâncias únicas
 * de bancos Room, repositórios e gerenciadores durante todo o ciclo de vida do processo.
 */
class WebplayApplication : Application() {

    @Volatile
    private var isEpgRepoInitialized: Boolean = false

    val database: WebplayDatabase by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        WebplayDatabase.getInstance(applicationContext)
    }

    val epgDatabase: WebplayEpgDatabase by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        WebplayEpgDatabase.getInstance(applicationContext)
    }

    val epgRepository: EpgRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        isEpgRepoInitialized = true
        EpgRepository(
            epgDao = epgDatabase.epgDao(),
            activeLiveChannelNamesProvider = { srvId ->
                database.mediaDao().getActiveLiveChannelNames(srvId)
            },
            serverLookupProvider = { srvId ->
                database.serverDao().getActiveServersSync().firstOrNull { it.id == srvId }
            }
        )
    }

    val sourceRepository: SourceRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        SourceRepository(
            serverDao = database.serverDao(),
            mediaDao = database.mediaDao(),
            watchHistoryDao = database.watchHistoryDao(),
            favoriteDao = database.favoriteDao(),
            epgRepository = epgRepository
        )
    }

    val parentalManager: ParentalControlManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ParentalControlManager(applicationContext)
    }

    val sessionManager: WebplaySessionManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        WebplaySessionManager(applicationContext)
    }

    val syncManager: CatalogSyncManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        CatalogSyncManager(applicationContext)
    }

    override fun onCreate() {
        super.onCreate()
        WebplayPerfMonitor.markAppStart(applicationContext)
        WebplayImageLoader.init(applicationContext)
    }

    fun clearEpgMemoryCachesIfInitialized() {
        if (isEpgRepoInitialized) {
            epgRepository.clearMemoryCaches()
        }
    }
}
