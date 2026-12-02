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
                    primary = Color(0xFFFF6D00),
                    secondary = Color(0xFFE50914),
                    background = Color(0xFF0D0D0F),
                    surface = Color(0xFF18181C)
                )
            ) {
                val vm: WebplayMainViewModel = viewModel(factory = WebplayViewModelFactory(repository))
                WebplayRootApp(viewModel = vm)
            }
        }
    }
}
