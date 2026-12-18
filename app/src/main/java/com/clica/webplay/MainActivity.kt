package com.clica.webplay

import android.app.Activity
import android.app.PictureInPictureParams
import android.app.UiModeManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.Coil
import coil.request.ImageRequest
import com.clica.webplay.data.util.WebplayImageLoader
import com.clica.webplay.data.util.WebplayPerfMonitor
import com.clica.webplay.ui.screens.IntroSplashScreen
import com.clica.webplay.ui.screens.WebplayAuthScreen
import com.clica.webplay.ui.screens.WebplayRootApp
import com.clica.webplay.ui.theme.WebplayTheme
import com.clica.webplay.ui.viewmodel.WebplayMainViewModel
import com.clica.webplay.ui.viewmodel.WebplayViewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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


/**
 * Controlador leve de Picture-in-Picture (PiP) para smartphones e tablets Android 8+.
 * Não dispara em Android TV / TV Box para preservar o comportamento nativo do controle remoto.
 */
object WebplayPipController {
    @Volatile
    var isPlaybackEligible: Boolean = false
        private set

    private val _isInPipMode = MutableStateFlow(false)
    val isInPipMode: StateFlow<Boolean> = _isInPipMode.asStateFlow()

    fun setPlaybackEligible(eligible: Boolean) {
        isPlaybackEligible = eligible
    }

    fun setInPipMode(inPip: Boolean) {
        _isInPipMode.value = inPip
    }

    fun supportsPip(context: Context): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }

    fun isTvDevice(context: Context): Boolean {
        val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        return context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
            uiMode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    }

    fun requestEnterPip(activity: Activity?): Boolean {
        if (activity == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        if (!supportsPip(activity) || !isPlaybackEligible) return false
        return runCatching {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            activity.enterPictureInPictureMode(params)
        }.getOrDefault(false)
    }
}

class MainActivity : ComponentActivity() {

    companion object {
        private var introPlayedInSession: Boolean = false
    }

    private var activeViewModel: WebplayMainViewModel? = null
    private val webplayApp: WebplayApplication
        get() = application as WebplayApplication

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
            webplayApp.clearEpgMemoryCachesIfInitialized()
            activeViewModel?.trimMemoryCaches(aggressive = aggressive)
            WebplayPerfMonitor.logMemorySnapshot(applicationContext, "trim_$level")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onLowMemory() {
        super.onLowMemory()
        WebplayImageLoader.trimMemory(applicationContext, ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
        webplayApp.clearEpgMemoryCachesIfInitialized()
        activeViewModel?.trimMemoryCaches(aggressive = true)
        WebplayPerfMonitor.logMemorySnapshot(applicationContext, "low_memory")
    }

    override fun onResume() {
        super.onResume()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (WebplayPipController.isPlaybackEligible && !WebplayPipController.isTvDevice(this)) {
            WebplayPipController.requestEnterPip(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        addOnPictureInPictureModeChangedListener { info ->
            WebplayPipController.setInPipMode(info.isInPictureInPictureMode)
        }

        val app = webplayApp

        setContent {
            val isTvLayout = LocalConfiguration.current.smallestScreenWidthDp >= 600
            WebplayTheme(isTvLayout = isTvLayout) {
                var showIntro by rememberSaveable { mutableStateOf(!introPlayedInSession) }
                val vm: WebplayMainViewModel = viewModel(
                    factory = WebplayViewModelFactory(
                        repository = app.sourceRepository,
                        parentalManager = app.parentalManager,
                        sessionManager = app.sessionManager,
                        syncManager = app.syncManager,
                        epgRepository = app.epgRepository,
                        appContext = applicationContext
                    )
                )
                activeViewModel = vm
                val sessionState by vm.sessionState.collectAsState()
                val uiState by vm.uiState.collectAsState()

                LaunchedEffect(showIntro, sessionState.isAuthenticated, uiState.recentItems) {
                    if (showIntro && sessionState.isAuthenticated && uiState.recentItems.isNotEmpty()) {
                        val imageLoader = Coil.imageLoader(applicationContext)
                        uiState.recentItems
                            .mapNotNull { it.posterUrl?.takeIf { url -> url.isNotBlank() } }
                            .distinct()
                            .take(12)
                            .forEach { url ->
                                val request = ImageRequest.Builder(applicationContext)
                                    .data(url)
                                    .size(300, 450)
                                    .build()
                                imageLoader.enqueue(request)
                            }
                    }
                }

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
