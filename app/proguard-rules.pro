# ==============================================================================
# WEBPLAY — Regras ProGuard / R8 seguras para build Release (minify + shrink)
# ==============================================================================

# Preserva modelos de dados, entidades Room e DTOs de API
-keep class com.clica.webplay.data.local.** { *; }
-keep class com.clica.webplay.data.remote.** { *; }
-keep class com.clica.webplay.data.repository.** { *; }

# Room Database
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

# Media3 / ExoPlayer
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# WorkManager (Workers instanciados via reflexão)
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class com.clica.webplay.data.worker.** { *; }

# Coroutines & OkHttp / Coil
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn kotlinx.coroutines.**
-keepattributes Signature, InnerClasses, EnclosingMethod
