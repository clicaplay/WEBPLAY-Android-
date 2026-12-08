package com.clica.webplay.data.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.clica.webplay.data.local.CatalogSyncManager
import com.clica.webplay.data.local.WebplayDatabase
import com.clica.webplay.data.local.WebplayEpgDatabase
import com.clica.webplay.data.repository.EpgRepository

/**
 * Worker dedicado exclusivamente à atualização automática do EPG em segundo plano.
 * - Não baixa novamente filmes, séries ou canais (baixo consumo de dados e bateria).
 * - Garante que servidores Xtream ativos possuam sua fonte EPG automática cadastrada.
 * - Mantém os últimos dados válidos em caso de erro e reagenda automaticamente via WorkManager.
 */
class EpgSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val mainDb = WebplayDatabase.getInstance(applicationContext)
        val epgDb = WebplayEpgDatabase.getInstance(applicationContext)
        val epgRepository = EpgRepository(epgDb.epgDao())
        val syncManager = CatalogSyncManager(applicationContext)

        return try {
            // Garante a fonte EPG nativa (xmltv.php) para servidores Xtream ativos
            val activeServers = mainDb.serverDao().getActiveServersSync()
            for (srv in activeServers) {
                runCatching { epgRepository.ensureServerAutoEpgSource(srv) }
            }

            // Evita downloads repetidos caso a fonte já tenha sido atualizada nas últimas 2 horas
            val updatedCount = epgRepository.syncAllEnabledSources(minIntervalMs = 2L * 3600_000L)
            if (updatedCount > 0) {
                syncManager.recordEpgSyncCompleted()
            }

            val enabledSources = epgDb.epgDao().getEnabledSourcesSync()
            if (enabledSources.isEmpty() || updatedCount > 0 || enabledSources.all { it.lastStatus == "OK" }) {
                Result.success()
            } else {
                Result.retry()
            }
        } catch (_: Throwable) {
            Result.retry()
        }
    }
}
