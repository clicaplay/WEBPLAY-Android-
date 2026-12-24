package com.clica.webplay.data.local

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.clica.webplay.data.worker.CatalogSyncWorker
import com.clica.webplay.data.worker.EpgSyncWorker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class SyncFrequency(
    val key: String,
    val label: String,
    val intervalHours: Long?
) {
    MANUAL("manual", "Desativada (manual)", null),
    EVERY_12_HOURS("12h", "A cada 12 horas", 12L),
    DAILY("daily", "Uma vez ao dia", 24L),
    WEEKLY("weekly", "Uma vez por semana", 168L),
    BIWEEKLY("biweekly", "A cada 15 dias", 360L);

    companion object {
        fun fromKey(key: String?): SyncFrequency {
            // Ativo por padrão uma vez ao dia para manter novos conteúdos atualizados em segundo plano
            return entries.firstOrNull { it.key == key } ?: DAILY
        }
    }
}

enum class EpgSyncFrequency(
    val key: String,
    val label: String,
    val intervalHours: Long?
) {
    EVERY_6_HOURS("6h", "A cada 6 horas", 6L),
    EVERY_12_HOURS("12h", "A cada 12 horas", 12L),
    DAILY("daily", "Uma vez ao dia", 24L),
    MANUAL("manual", "Manual", null);

    companion object {
        fun fromKey(key: String?): EpgSyncFrequency {
            // Ativo por padrão a cada 12 horas para manter o EPG sempre atualizado em segundo plano
            return entries.firstOrNull { it.key == key } ?: EVERY_12_HOURS
        }
    }
}

data class CatalogSyncSettingsState(
    val frequency: SyncFrequency = SyncFrequency.DAILY,
    val wifiOnly: Boolean = false,
    val lastSyncTimestamp: Long? = null,
    val nextScheduledSyncTimestamp: Long? = null,
    val lastSyncResultMessage: String? = null,
    val epgFrequency: EpgSyncFrequency = EpgSyncFrequency.EVERY_12_HOURS,
    val lastEpgSyncTimestamp: Long? = null,
    val nextEpgScheduledSyncTimestamp: Long? = null
)

/**
 * Gerencia preferências de atualização automática da lista e do EPG via WorkManager.
 * - O EPG já vem configurado para atualizar automaticamente em segundo plano (a cada 12h por padrão),
 *   sem precisar baixar novamente toda a lista de canais, filmes e séries.
 * - Reagenda com backoff exponencial caso falte conexão ou o dispositivo reinicie.
 */
class CatalogSyncManager(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(loadState())
    val state: StateFlow<CatalogSyncSettingsState> = _state.asStateFlow()

    fun setFrequency(frequency: SyncFrequency) {
        val now = System.currentTimeMillis()
        val nextTs = frequency.intervalHours?.let { hours ->
            now + TimeUnit.HOURS.toMillis(hours)
        }
        prefs.edit()
            .putString(KEY_FREQUENCY, frequency.key)
            .apply {
                if (nextTs != null) putLong(KEY_NEXT_SYNC_TS, nextTs) else remove(KEY_NEXT_SYNC_TS)
            }
            .apply()

        _state.value = loadState()
        applyCatalogWorkManagerSchedule(frequency, _state.value.wifiOnly)
    }

    fun setEpgFrequency(frequency: EpgSyncFrequency) {
        val now = System.currentTimeMillis()
        val nextTs = frequency.intervalHours?.let { hours ->
            now + TimeUnit.HOURS.toMillis(hours)
        }
        prefs.edit()
            .putString(KEY_EPG_FREQUENCY, frequency.key)
            .apply {
                if (nextTs != null) putLong(KEY_EPG_NEXT_SYNC_TS, nextTs) else remove(KEY_EPG_NEXT_SYNC_TS)
            }
            .apply()

        _state.value = loadState()
        applyEpgWorkManagerSchedule(frequency, _state.value.wifiOnly)
    }

    fun setWifiOnly(wifiOnly: Boolean) {
        prefs.edit().putBoolean(KEY_WIFI_ONLY, wifiOnly).apply()
        val current = loadState()
        _state.value = current
        applyCatalogWorkManagerSchedule(current.frequency, wifiOnly)
        applyEpgWorkManagerSchedule(current.epgFrequency, wifiOnly)
    }

    fun recordSyncCompleted(timestampMs: Long = System.currentTimeMillis(), message: String? = null) {
        val freq = SyncFrequency.fromKey(prefs.getString(KEY_FREQUENCY, SyncFrequency.DAILY.key))
        val nextTs = freq.intervalHours?.let { hours ->
            timestampMs + TimeUnit.HOURS.toMillis(hours)
        }
        prefs.edit()
            .putLong(KEY_LAST_SYNC_TS, timestampMs)
            .apply {
                if (nextTs != null) putLong(KEY_NEXT_SYNC_TS, nextTs) else remove(KEY_NEXT_SYNC_TS)
                if (!message.isNullOrBlank()) putString(KEY_LAST_RESULT_MSG, message)
            }
            .apply()
        _state.value = loadState()
    }

    fun recordEpgSyncCompleted(timestampMs: Long = System.currentTimeMillis()) {
        val freq = EpgSyncFrequency.fromKey(prefs.getString(KEY_EPG_FREQUENCY, EpgSyncFrequency.EVERY_12_HOURS.key))
        val nextTs = freq.intervalHours?.let { hours ->
            timestampMs + TimeUnit.HOURS.toMillis(hours)
        }
        prefs.edit()
            .putLong(KEY_EPG_LAST_SYNC_TS, timestampMs)
            .apply {
                if (nextTs != null) putLong(KEY_EPG_NEXT_SYNC_TS, nextTs) else remove(KEY_EPG_NEXT_SYNC_TS)
            }
            .apply()
        _state.value = loadState()
    }

    fun ensureScheduledIfNeeded() {
        val current = loadState()
        _state.value = current
        if (current.frequency != SyncFrequency.MANUAL) {
            applyCatalogWorkManagerSchedule(current.frequency, current.wifiOnly, keepIfExists = true)
        }
        if (current.epgFrequency != EpgSyncFrequency.MANUAL) {
            applyEpgWorkManagerSchedule(current.epgFrequency, current.wifiOnly, keepIfExists = true)
        }
    }

    private fun applyCatalogWorkManagerSchedule(
        frequency: SyncFrequency,
        wifiOnly: Boolean,
        keepIfExists: Boolean = false
    ) {
        val workManager = WorkManager.getInstance(appContext)
        val hours = frequency.intervalHours
        if (hours == null) {
            workManager.cancelUniqueWork(UNIQUE_PERIODIC_WORK_NAME)
            return
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<CatalogSyncWorker>(hours, TimeUnit.HOURS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .addTag(WORK_TAG)
            .build()

        val policy = if (keepIfExists) {
            ExistingPeriodicWorkPolicy.KEEP
        } else {
            ExistingPeriodicWorkPolicy.UPDATE
        }

        workManager.enqueueUniquePeriodicWork(
            UNIQUE_PERIODIC_WORK_NAME,
            policy,
            request
        )
    }

    private fun applyEpgWorkManagerSchedule(
        frequency: EpgSyncFrequency,
        wifiOnly: Boolean,
        keepIfExists: Boolean = false
    ) {
        val workManager = WorkManager.getInstance(appContext)
        val hours = frequency.intervalHours
        if (hours == null) {
            workManager.cancelUniqueWork(UNIQUE_PERIODIC_EPG_WORK_NAME)
            return
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<EpgSyncWorker>(hours, TimeUnit.HOURS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .addTag(EPG_WORK_TAG)
            .build()

        val policy = if (keepIfExists) {
            ExistingPeriodicWorkPolicy.KEEP
        } else {
            ExistingPeriodicWorkPolicy.UPDATE
        }

        workManager.enqueueUniquePeriodicWork(
            UNIQUE_PERIODIC_EPG_WORK_NAME,
            policy,
            request
        )
    }

    private fun loadState(): CatalogSyncSettingsState {
        val freq = SyncFrequency.fromKey(prefs.getString(KEY_FREQUENCY, SyncFrequency.DAILY.key))
        val wifiOnly = prefs.getBoolean(KEY_WIFI_ONLY, false)
        val lastTs = prefs.getLong(KEY_LAST_SYNC_TS, -1L).takeIf { it > 0L }
        val storedNextTs = prefs.getLong(KEY_NEXT_SYNC_TS, -1L).takeIf { it > 0L }
        val nextTs = if (freq == SyncFrequency.MANUAL) {
            null
        } else {
            storedNextTs
                ?: lastTs?.let { it + TimeUnit.HOURS.toMillis(freq.intervalHours ?: 24L) }
                ?: (System.currentTimeMillis() + TimeUnit.HOURS.toMillis(freq.intervalHours ?: 24L))
        }

        val epgFreq = EpgSyncFrequency.fromKey(prefs.getString(KEY_EPG_FREQUENCY, EpgSyncFrequency.EVERY_12_HOURS.key))
        val lastEpgTs = prefs.getLong(KEY_EPG_LAST_SYNC_TS, -1L).takeIf { it > 0L }
        val storedNextEpgTs = prefs.getLong(KEY_EPG_NEXT_SYNC_TS, -1L).takeIf { it > 0L }
        val nextEpgTs = if (epgFreq == EpgSyncFrequency.MANUAL) {
            null
        } else {
            storedNextEpgTs
                ?: lastEpgTs?.let { it + TimeUnit.HOURS.toMillis(epgFreq.intervalHours ?: 12L) }
                ?: (System.currentTimeMillis() + TimeUnit.HOURS.toMillis(epgFreq.intervalHours ?: 12L))
        }

        return CatalogSyncSettingsState(
            frequency = freq,
            wifiOnly = wifiOnly,
            lastSyncTimestamp = lastTs,
            nextScheduledSyncTimestamp = nextTs,
            lastSyncResultMessage = prefs.getString(KEY_LAST_RESULT_MSG, null),
            epgFrequency = epgFreq,
            lastEpgSyncTimestamp = lastEpgTs,
            nextEpgScheduledSyncTimestamp = nextEpgTs
        )
    }

    companion object {
        private const val PREFS_NAME = "webplay_sync_prefs"
        private const val KEY_FREQUENCY = "sync_frequency"
        private const val KEY_WIFI_ONLY = "sync_wifi_only"
        private const val KEY_LAST_SYNC_TS = "last_sync_ts"
        private const val KEY_NEXT_SYNC_TS = "next_sync_ts"
        private const val KEY_LAST_RESULT_MSG = "last_result_msg"

        private const val KEY_EPG_FREQUENCY = "epg_sync_frequency"
        private const val KEY_EPG_LAST_SYNC_TS = "epg_last_sync_ts"
        private const val KEY_EPG_NEXT_SYNC_TS = "epg_next_sync_ts"

        const val UNIQUE_PERIODIC_WORK_NAME = "webplay_periodic_catalog_sync"
        const val WORK_TAG = "webplay_catalog_sync"

        const val UNIQUE_PERIODIC_EPG_WORK_NAME = "webplay_periodic_epg_sync"
        const val EPG_WORK_TAG = "webplay_epg_sync"

        fun formatTimestamp(ts: Long?): String {
            if (ts == null || ts <= 0L) return "Ainda não realizada"
            return try {
                SimpleDateFormat("dd/MM/yyyy 'às' HH:mm", Locale("pt", "BR")).format(Date(ts))
            } catch (_: Throwable) {
                "—"
            }
        }
    }
}
