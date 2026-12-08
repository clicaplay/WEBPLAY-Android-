package com.clica.webplay.data.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.clica.webplay.data.local.CatalogSyncManager
import com.clica.webplay.data.local.WebplayDatabase
import com.clica.webplay.data.local.WebplayEpgDatabase
import com.clica.webplay.data.local.WebplaySessionManager
import com.clica.webplay.data.remote.CentralApiException
import com.clica.webplay.data.remote.WebplayCentralApiService
import com.clica.webplay.data.repository.EpgRepository
import com.clica.webplay.data.repository.SourceRepository
import com.clica.webplay.data.repository.WebplaySyncBus

/**
 * Worker de atualização automática em segundo plano via WorkManager.
 * - Atualiza servidores gerenciados, catálogo e fontes EPG habilitadas.
 * - Evita downloads repetidos do EPG se já atualizado recentemente.
 * - Preserva 100% dos dados locais em caso de falha.
 */
class CatalogSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (WebplaySyncBus.hasAnyActiveSync()) {
            return Result.success()
        }

        val db = WebplayDatabase.getInstance(applicationContext)
        val epgDb = WebplayEpgDatabase.getInstance(applicationContext)
        val epgRepository = EpgRepository(epgDb.epgDao())
        val repository = SourceRepository(
            serverDao = db.serverDao(),
            mediaDao = db.mediaDao(),
            watchHistoryDao = db.watchHistoryDao(),
            favoriteDao = db.favoriteDao(),
            epgRepository = epgRepository
        )
        val sessionManager = WebplaySessionManager(applicationContext)
        val syncManager = CatalogSyncManager(applicationContext)
        val centralApi = WebplayCentralApiService()

        return try {
            val token = sessionManager.getToken()
            if (!token.isNullOrBlank()) {
                try {
                    val profile = centralApi.fetchClientProfile(token)
                    sessionManager.updateClientProfile(
                        clientName = profile.name,
                        clientLogin = profile.login,
                        clientStatus = profile.status,
                        clientExpiresAt = profile.expiresAt
                    )
                    val remoteServers = centralApi.fetchClientServers(token)
                    repository.syncManagedServersFromCentral(
                        remoteServers = remoteServers,
                        sessionManager = sessionManager,
                        triggerCatalogSync = false
                    )
                } catch (e: CentralApiException) {
                    if (e.isSessionInvalid) {
                        sessionManager.clearSession(revokedReason = e.message)
                        return Result.success()
                    }
                } catch (_: Throwable) {
                }
            }

            val result = repository.syncAllActiveServers(syncManager = syncManager)
            // Atualiza fontes EPG habilitadas (sem repetir se já atualizada nas últimas 3 horas)
            runCatching {
                epgRepository.syncAllEnabledSources(minIntervalMs = 3L * 3600_000L)
            }

            if (result.succeededServers > 0 || result.totalAttempted == 0) {
                Result.success()
            } else {
                Result.retry()
            }
        } catch (_: Throwable) {
            Result.retry()
        }
    }
}
