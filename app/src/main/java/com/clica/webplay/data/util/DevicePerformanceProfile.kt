package com.clica.webplay.data.util

import android.app.ActivityManager
import android.content.Context

enum class DeviceTier {
    LOW,     // <= 1.5 GB RAM ou ActivityManager.isLowRamDevice
    MEDIUM,  // 2 GB a 3 GB RAM
    HIGH     // >= 4 GB RAM
}

/**
 * Perfil adaptativo de desempenho do dispositivo.
 * Ajusta automaticamente cache de imagens, tamanho de miniaturas, concorrência de rede,
 * limites de cache em RAM e buffers do ExoPlayer sem remover nenhuma funcionalidade.
 */
data class DevicePerformanceProfile(
    val tier: DeviceTier,
    val totalRamMb: Long,
    val coilMemoryCachePercent: Double,
    val coilDiskCacheBytes: Long,
    val coilMaxRequestsPerHost: Int,
    val useRgb565: Boolean,
    val enableCrossfade: Boolean,
    val posterThumbWidthPx: Int,
    val posterThumbHeightPx: Int,
    val logoSizePx: Int,
    val bannerWidthPx: Int,
    val bannerHeightPx: Int,
    val maxCategoryPreviewCache: Int,
    val maxDetailsCacheEntries: Int,
    val maxEpgMemoryEntries: Int,
    val liveMinBufferMs: Int,
    val liveMaxBufferMs: Int,
    val liveBufferForPlaybackMs: Int,
    val liveBufferAfterRebufferMs: Int,
    val vodMinBufferMs: Int,
    val vodMaxBufferMs: Int,
    val vodBufferForPlaybackMs: Int,
    val vodBufferAfterRebufferMs: Int
) {
    companion object {
        @Volatile
        private var cached: DevicePerformanceProfile? = null

        fun get(context: Context): DevicePerformanceProfile {
            cached?.let { return it }
            return synchronized(this) {
                cached ?: detect(context.applicationContext).also { cached = it }
            }
        }

        private fun detect(context: Context): DevicePerformanceProfile {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(memInfo)
            val totalRamMb = if (memInfo.totalMem > 0L) memInfo.totalMem / (1024L * 1024L) else 2048L
            val isLowRamFlag = am?.isLowRamDevice == true

            val tier = when {
                isLowRamFlag || totalRamMb <= 1650L -> DeviceTier.LOW
                totalRamMb <= 3300L -> DeviceTier.MEDIUM
                else -> DeviceTier.HIGH
            }

            return when (tier) {
                DeviceTier.LOW -> DevicePerformanceProfile(
                    tier = tier,
                    totalRamMb = totalRamMb,
                    coilMemoryCachePercent = 0.10,
                    coilDiskCacheBytes = 32L * 1024L * 1024L,
                    coilMaxRequestsPerHost = 3,
                    useRgb565 = true,
                    enableCrossfade = false,
                    posterThumbWidthPx = 180,
                    posterThumbHeightPx = 264,
                    logoSizePx = 96,
                    bannerWidthPx = 640,
                    bannerHeightPx = 360,
                    maxCategoryPreviewCache = 8,
                    maxDetailsCacheEntries = 10,
                    maxEpgMemoryEntries = 120,
                    liveMinBufferMs = 2000,
                    liveMaxBufferMs = 8000,
                    liveBufferForPlaybackMs = 800,
                    liveBufferAfterRebufferMs = 1500,
                    vodMinBufferMs = 4000,
                    vodMaxBufferMs = 15000,
                    vodBufferForPlaybackMs = 1000,
                    vodBufferAfterRebufferMs = 2000
                )
                DeviceTier.MEDIUM -> DevicePerformanceProfile(
                    tier = tier,
                    totalRamMb = totalRamMb,
                    coilMemoryCachePercent = 0.16,
                    coilDiskCacheBytes = 64L * 1024L * 1024L,
                    coilMaxRequestsPerHost = 5,
                    useRgb565 = false,
                    enableCrossfade = true,
                    posterThumbWidthPx = 240,
                    posterThumbHeightPx = 352,
                    logoSizePx = 128,
                    bannerWidthPx = 960,
                    bannerHeightPx = 540,
                    maxCategoryPreviewCache = 16,
                    maxDetailsCacheEntries = 24,
                    maxEpgMemoryEntries = 260,
                    liveMinBufferMs = 2500,
                    liveMaxBufferMs = 12000,
                    liveBufferForPlaybackMs = 900,
                    liveBufferAfterRebufferMs = 1800,
                    vodMinBufferMs = 5000,
                    vodMaxBufferMs = 22000,
                    vodBufferForPlaybackMs = 1200,
                    vodBufferAfterRebufferMs = 2500
                )
                DeviceTier.HIGH -> DevicePerformanceProfile(
                    tier = tier,
                    totalRamMb = totalRamMb,
                    coilMemoryCachePercent = 0.22,
                    coilDiskCacheBytes = 128L * 1024L * 1024L,
                    coilMaxRequestsPerHost = 8,
                    useRgb565 = false,
                    enableCrossfade = true,
                    posterThumbWidthPx = 300,
                    posterThumbHeightPx = 440,
                    logoSizePx = 160,
                    bannerWidthPx = 1280,
                    bannerHeightPx = 720,
                    maxCategoryPreviewCache = 25,
                    maxDetailsCacheEntries = 45,
                    maxEpgMemoryEntries = 500,
                    liveMinBufferMs = 3000,
                    liveMaxBufferMs = 15000,
                    liveBufferForPlaybackMs = 1000,
                    liveBufferAfterRebufferMs = 2000,
                    vodMinBufferMs = 6000,
                    vodMaxBufferMs = 30000,
                    vodBufferForPlaybackMs = 1200,
                    vodBufferAfterRebufferMs = 2500
                )
            }
        }
    }
}
