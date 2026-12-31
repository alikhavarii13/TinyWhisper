package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.data.ThemeMode
import com.example.ime.WhisperInputMethodService
import com.example.ui.MainViewModel
import com.example.ui.WhisperKeyRoot
import com.example.ui.theme.WhisperKeyTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels {
        val app = application as WhisperKeyApp
        MainViewModel.Factory(
            app,
            app.container.repository,
            app.container.tinyAsrModelManager,
            app.container.sharedTinyAsrEngine
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val requestMic = intent?.getBooleanExtra(WhisperInputMethodService.EXTRA_REQUEST_MIC, false) == true

        setContent {
            val prefs by viewModel.preferences.collectAsStateWithLifecycle()
            val darkTheme = when (prefs.themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }
            WhisperKeyTheme(darkTheme = darkTheme) {
                WhisperKeyRoot(
                    viewModel = viewModel,
                    autoRequestMicOnStart = requestMic
                )
            }
        }
    }
}
