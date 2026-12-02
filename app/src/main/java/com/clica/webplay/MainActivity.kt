package com.clica.webplay

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.viewmodel.compose.viewModel
import com.clica.webplay.data.local.WebplayDatabase
import com.clica.webplay.data.repository.SourceRepository
import com.clica.webplay.ui.screens.WebplayRootApp
import com.clica.webplay.ui.viewmodel.WebplayMainViewModel
import com.clica.webplay.ui.viewmodel.WebplayViewModelFactory

class MainActivity : ComponentActivity() {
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
                val vm: WebplayMainViewModel = viewModel(factory = WebplayViewModelFactory(repository))
                WebplayRootApp(viewModel = vm)
            }
        }
    }
}
