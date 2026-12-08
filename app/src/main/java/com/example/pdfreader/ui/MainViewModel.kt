package com.example.pdfreader.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.pdfreader.AppContainer
import com.example.pdfreader.MainActivity
import com.example.pdfreader.data.settings.AppSettings
import com.example.pdfreader.tts.PlayerState
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface MainEvent {
    data class OpenReader(val documentId: Long) : MainEvent
    data class Message(val text: String) : MainEvent
}

/** Activity-scoped state: settings, the global player and document import. */
class MainViewModel(private val container: AppContainer) : ViewModel() {

    val settings: StateFlow<AppSettings?> = container.settings.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val player: StateFlow<PlayerState> = container.player.state

    private val _events = Channel<MainEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private var handledIntent: Intent? = null

    fun import(uri: Uri) {
        viewModelScope.launch {
            container.documents.import(uri)
                .onSuccess { _events.send(MainEvent.OpenReader(it)) }
                .onFailure { _events.send(MainEvent.Message(it.message ?: "Could not open this file.")) }
        }
    }

    fun handleIntent(intent: Intent?) {
        if (intent == null || intent === handledIntent) return
        handledIntent = intent
        val docId = intent.getLongExtra(MainActivity.EXTRA_DOCUMENT_ID, -1L)
        if (docId > 0) {
            viewModelScope.launch { _events.send(MainEvent.OpenReader(docId)) }
            return
        }
        val uri: Uri? = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            else -> null
        }
        uri?.let(::import)
    }

    fun togglePlayback() = container.player.togglePlayPause()
    fun stopPlayback() = container.player.stop()
}
