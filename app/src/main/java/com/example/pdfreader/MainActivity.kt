package com.example.pdfreader

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.pdfreader.ui.MainViewModel
import com.example.pdfreader.ui.navigation.AppRoot
import com.example.pdfreader.ui.theme.VoiceReaderTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels {
        viewModelFactory { initializer { MainViewModel(container) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        // Keep the system splash until settings (theme) are loaded to avoid a flash of the wrong theme.
        splash.setKeepOnScreenCondition { viewModel.settings.value == null }
        enableEdgeToEdge()
        if (savedInstanceState == null) viewModel.handleIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val s = settings ?: return@setContent
            VoiceReaderTheme(themeMode = s.themeMode, dynamicColor = s.dynamicColor) {
                AppRoot(
                    mainViewModel = viewModel,
                    // Skip the in-app splash when launched to open a specific document.
                    showSplash = savedInstanceState == null && intent?.action == Intent.ACTION_MAIN,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.handleIntent(intent)
    }

    companion object {
        const val EXTRA_DOCUMENT_ID = "document_id"
    }
}
