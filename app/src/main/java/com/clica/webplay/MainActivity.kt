package com.clica.webplay

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.viewmodel.compose.viewModel
import com.clica.webplay.data.local.WebplayDatabase
import com.clica.webplay.data.repository.SourceRepository
import com.clica.webplay.ui.screens.IntroSplashScreen
import com.clica.webplay.ui.screens.WebplayRootApp
import com.clica.webplay.ui.viewmodel.WebplayMainViewModel
import com.clica.webplay.ui.viewmodel.WebplayViewModelFactory

class MainActivity : ComponentActivity() {

    companion object {
        // Garante que o vídeo de abertura seja exibido apenas uma vez por inicialização do app
        private var introPlayedInSession: Boolean = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val db = WebplayDatabase.getInstance(applicationContext)
        val repository = SourceRepository(
            serverDao = db.serverDao(),
            mediaDao = db.mediaDao(),
            watchHistoryDao = db.watchHistoryDao()
        )

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFE50914),       // Vermelho streaming premium
                    onPrimary = Color.White,
                    secondary = Color(0xFFB81D24),
                    background = Color(0xFF08080A),    // Preto profundo
                    surface = Color(0xFF141418),       // Grafite escuro
                    surfaceVariant = Color(0xFF1E1E24),
                    onBackground = Color.White,
                    onSurface = Color.White
                )
            ) {
                var showIntro by rememberSaveable { mutableStateOf(!introPlayedInSession) }
                val vm: WebplayMainViewModel = viewModel(factory = WebplayViewModelFactory(repository))

                if (showIntro) {
                    IntroSplashScreen(
                        onFinished = {
                            introPlayedInSession = true
                            showIntro = false
                        }
                    )
                } else {
                    WebplayRootApp(viewModel = vm)
                }
            }
        }
    }
}
