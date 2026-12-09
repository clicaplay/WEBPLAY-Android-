package com.clica.webplay.data.util

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Configura um ImageLoader único e otimizado para todo o WEBPLAY:
 * - Cache em RAM limitado conforme a memória do aparelho (10% a 22%).
 * - Cache em disco persistente (32 MB a 128 MB), ignorando headers ausentes de servidores IPTV.
 * - Limita requisições simultâneas por host para evitar travamentos no scroll.
 * - Usa RGB_565 em aparelhos de baixa RAM (reduz 50% do peso de cada capa na memória).
 */
object WebplayImageLoader {
    @Volatile
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val appCtx = context.applicationContext
            val profile = DevicePerformanceProfile.get(appCtx)

            val dispatcher = Dispatcher().apply {
                maxRequestsPerHost = profile.coilMaxRequestsPerHost
                maxRequests = (profile.coilMaxRequestsPerHost * 2).coerceAtLeast(6)
            }
            val okHttp = OkHttpClient.Builder()
                .dispatcher(dispatcher)
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .build()

            val loader = ImageLoader.Builder(appCtx)
                .okHttpClient(okHttp)
                .memoryCache {
                    MemoryCache.Builder(appCtx)
                        .maxSizePercent(appCtx, profile.coilMemoryCachePercent)
                        .build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(File(appCtx.cacheDir, "webplay_img_cache"))
                        .maxSizeBytes(profile.coilDiskCacheBytes)
                        .build()
                }
                .bitmapConfig(if (profile.useRgb565) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888)
                .allowHardware(true)
                .crossfade(profile.enableCrossfade)
                .respectCacheHeaders(false)
                .build()

            Coil.setImageLoader(loader)
            initialized = true
        }
    }

    fun trimMemory(context: Context, level: Int) {
        runCatching {
            val loader = Coil.imageLoader(context.applicationContext)
            if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
            ) {
                loader.memoryCache?.clear()
            } else {
                loader.memoryCache?.trimMemory(level)
            }
        }
    }
}
