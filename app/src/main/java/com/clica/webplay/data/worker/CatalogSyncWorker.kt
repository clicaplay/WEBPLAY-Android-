package com.clica.webplay.data.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.clica.webplay.data.local.CatalogSyncManager
import com.clica.webplay.data.local.WebplayDatabase
import com.clica.webplay.data.local.WebplaySessionManager
import com.clica.webplay.data.remote.CentralApiException
import com.clica.webplay.data.remote.WebplayCentralApiService
import com.clica.webplay.data.repository.SourceRepository
import com.clica.webplay.data.repository.WebplaySyncBus

/**
 * Worker de atualização automática em segundo plano via WorkManager.
 * - Reaproveita o SourceRepository e o controle global WebplaySyncBus (sem duplicar sincronizações).
 * - Atualiza primeiro os servidores associados no painel central (se autenticado).
 * - Preserva 100% dos dados locais caso algum servidor ou a internet falhe.
 */
class CatalogSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        // Se já houver sincronização ativa em andamento, ignora duplicidade
        if (WebplaySyncBus.hasAnyActiveSync()) {
            return Result.success()
        }

        val db = WebplayDatabase.getInstance(applicationContext)
        val repository = SourceRepository(
            serverDao = db.serverDao(),
            mediaDao = db.mediaDao(),
            watchHistoryDao = db.watchHistoryDao(),
            favoriteDao = db.favoriteDao()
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
                    // Falha temporária no painel: tenta sincronizar servidores locais ativos
                }
            }

            val result = repository.syncAllActiveServers(syncManager = syncManager)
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
