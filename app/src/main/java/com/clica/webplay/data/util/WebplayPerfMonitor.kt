package com.clica.webplay.data.util

import android.app.ActivityManager
import android.content.Context
import android.os.SystemClock
import android.util.Log
import coil.Coil

enum class PlaybackErrorCategory(val label: String) {
    NETWORK("Sem conexão / Rede"),
    HTTP_AUTH("Acesso negado (HTTP 401/403)"),
    HTTP_SERVER("Servidor indisponível"),
    TIMEOUT("Tempo limite excedido"),
    CODEC("Codec incompatível"),
    UNKNOWN("Erro de reprodução")
}

/**
 * Monitor interno leve de desempenho (Logcat tag: WEBPLAY_PERF).
 * Registra tempo de inicialização, tempo de abertura de canal, consumo de RAM,
 * tamanho do cache de imagens e falhas de reprodução categorizadas sem exibir dados técnicos ao cliente.
 */
object WebplayPerfMonitor {
    private const val TAG = "WEBPLAY_PERF"

    @Volatile
    private var appStartElapsedMs: Long = 0L

    @Volatile
    private var firstFrameLogged: Boolean = false

    @Volatile
    private var channelTuneStartMs: Long = 0L

    @Volatile
    private var channelTuneCount: Int = 0

    @Volatile
    private var channelTuneTotalMs: Long = 0L

    fun markAppStart(context: Context) {
        appStartElapsedMs = SystemClock.elapsedRealtime()
        firstFrameLogged = false
        val profile = DevicePerformanceProfile.get(context)
        Log.i(
            TAG,
            "AppStart | tier=${profile.tier} totalRam=${profile.totalRamMb}MB " +
                "coilRam=${(profile.coilMemoryCachePercent * 100).toInt()}% rgb565=${profile.useRgb565}"
        )
    }

    fun markFirstFrameReady(context: Context) {
        if (firstFrameLogged || appStartElapsedMs == 0L) return
        firstFrameLogged = true
        val elapsed = SystemClock.elapsedRealtime() - appStartElapsedMs
        Log.i(TAG, "StartupToFirstFrame=${elapsed}ms")
        logMemorySnapshot(context, "startup_ready")
    }

    fun markChannelTuneStart(channelName: String) {
        channelTuneStartMs = SystemClock.elapsedRealtime()
        Log.d(TAG, "ChannelTuneStart | $channelName")
    }

    fun markChannelReady(channelName: String) {
        if (channelTuneStartMs == 0L) return
        val elapsed = SystemClock.elapsedRealtime() - channelTuneStartMs
        channelTuneStartMs = 0L
        channelTuneCount++
        channelTuneTotalMs += elapsed
        val avg = channelTuneTotalMs / channelTuneCount.coerceAtLeast(1)
        Log.i(TAG, "ChannelReady | $channelName | open=${elapsed}ms | avg=${avg}ms (n=$channelTuneCount)")
    }

    fun logPlaybackError(
        channelName: String,
        detail: String,
        category: PlaybackErrorCategory = PlaybackErrorCategory.UNKNOWN
    ) {
        Log.w(TAG, "PlaybackError[${category.name}] | $channelName | $detail")
    }

    fun logMemorySnapshot(context: Context, reason: String) {
        runCatching {
            val runtime = Runtime.getRuntime()
            val usedHeapMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L)
            val maxHeapMb = runtime.maxMemory() / (1024L * 1024L)
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val mi = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(mi)
            val availSysMb = mi.availMem / (1024L * 1024L)
            val imgCacheMb = (Coil.imageLoader(context.applicationContext).memoryCache?.size ?: 0) / (1024 * 1024)
            Log.i(
                TAG,
                "Mem[$reason] | heap=${usedHeapMb}/${maxHeapMb}MB | sysAvail=${availSysMb}MB | coilRam=${imgCacheMb}MB"
            )
        }
    }
}
