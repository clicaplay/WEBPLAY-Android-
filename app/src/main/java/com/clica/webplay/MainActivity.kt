package com.clica.webplay

import android.content.ComponentCallbacks2
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.viewmodel.compose.viewModel
import com.clica.webplay.data.local.CatalogSyncManager
import com.clica.webplay.data.local.ParentalControlManager
import com.clica.webplay.data.local.WebplayDatabase
import com.clica.webplay.data.local.WebplayEpgDatabase
import com.clica.webplay.data.local.WebplaySessionManager
import com.clica.webplay.data.repository.EpgRepository
import com.clica.webplay.data.repository.SourceRepository
import com.clica.webplay.data.util.WebplayImageLoader
import com.clica.webplay.data.util.WebplayPerfMonitor
import com.clica.webplay.ui.screens.IntroSplashScreen
import com.clica.webplay.ui.screens.WebplayAuthScreen
import com.clica.webplay.ui.screens.WebplayRootApp
import com.clica.webplay.ui.viewmodel.WebplayMainViewModel
import com.clica.webplay.ui.viewmodel.WebplayViewModelFactory

/**
 * Dispatcher nativo de teclas físicas do controle remoto (TV Box / Android TV).
 * Intercepta KeyEvent direto na Activity, funcionando mesmo em TV Boxes em Touch Mode
 * ou quando o foco do Compose não está no container do Player.
 */
object WebplayRemoteKeyDispatcher {
    @Volatile
    private var activeHandler: ((KeyEvent) -> Boolean)? = null

    fun setHandler(handler: ((KeyEvent) -> Boolean)?) {
        activeHandler = handler
    }

    fun dispatch(event: KeyEvent): Boolean {
        val handler = activeHandler ?: return false
        return try {
            handler(event)
        } catch (_: Throwable) {
            false
        }
    }
}

class MainActivity : ComponentActivity() {

    companion object {
        private var introPlayedInSession: Boolean = false
    }

    private var activeViewModel: WebplayMainViewModel? = null
    private var epgRepositoryRef: EpgRepository? = null

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (WebplayRemoteKeyDispatcher.dispatch(event)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        WebplayImageLoader.trimMemory(applicationContext, level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
        ) {
            val aggressive = level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE
            epgRepositoryRef?.clearMemoryCaches()
            activeViewModel?.trimMemoryCaches(aggressive = aggressive)
            WebplayPerfMonitor.logMemorySnapshot(applicationContext, "trim_$level")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onLowMemory() {
        super.onLowMemory()
        WebplayImageLoader.trimMemory(applicationContext, ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
        epgRepositoryRef?.clearMemoryCaches()
        activeViewModel?.trimMemoryCaches(aggressive = true)
        WebplayPerfMonitor.logMemorySnapshot(applicationContext, "low_memory")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WebplayPerfMonitor.markAppStart(applicationContext)
        WebplayImageLoader.init(applicationContext)

        val db = WebplayDatabase.getInstance(applicationContext)
        val epgDb = WebplayEpgDatabase.getInstance(applicationContext)
        val epgRepository = EpgRepository(epgDb.epgDao())
        epgRepositoryRef = epgRepository

        val repository = SourceRepository(
            serverDao = db.serverDao(),
            mediaDao = db.mediaDao(),
            watchHistoryDao = db.watchHistoryDao(),
            favoriteDao = db.favoriteDao(),
            epgRepository = epgRepository
        )
        val parentalManager = ParentalControlManager(applicationContext)
        val sessionManager = WebplaySessionManager(applicationContext)
        val syncManager = CatalogSyncManager(applicationContext)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFE50914),
                    onPrimary = Color.White,
                    secondary = Color(0xFFB81D24),
                    background = Color(0xFF08080A),
                    surface = Color(0xFF141418),
                    surfaceVariant = Color(0xFF1E1E24),
                    onBackground = Color.White,
                    onSurface = Color.White
                )
            ) {
                var showIntro by rememberSaveable { mutableStateOf(!introPlayedInSession) }
                val vm: WebplayMainViewModel = viewModel(
                    factory = WebplayViewModelFactory(
                        repository = repository,
                        parentalManager = parentalManager,
                        sessionManager = sessionManager,
                        syncManager = syncManager,
                        epgRepository = epgRepository,
                        appContext = applicationContext
                    )
                )
                activeViewModel = vm
                val sessionState by vm.sessionState.collectAsState()

                LaunchedEffect(Unit) {
                    WebplayPerfMonitor.markFirstFrameReady(applicationContext)
                }

                when {
                    showIntro -> {
                        IntroSplashScreen(
                            onFinished = {
                                introPlayedInSession = true
                                showIntro = false
                            }
                        )
                    }
                    !sessionState.isAuthenticated -> {
                        WebplayAuthScreen(viewModel = vm)
                    }
                    else -> {
                        WebplayRootApp(viewModel = vm)
                    }
                }
            }
        }
    }
}
