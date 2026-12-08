package com.example.pdfreader

import android.app.Application
import android.content.Context
import com.example.pdfreader.data.db.AppDatabase
import com.example.pdfreader.data.repo.DocumentRepository
import com.example.pdfreader.data.settings.SettingsRepository
import com.example.pdfreader.service.PlaybackService
import com.example.pdfreader.tools.TranslationService
import com.example.pdfreader.tts.ReadingPlayer
import com.example.pdfreader.tts.TtsEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class VoiceReaderApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/** Simple manual dependency container (keeps the build light; no DI framework needed). */
class AppContainer(context: Context) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val database = AppDatabase.create(context)
    val settings = SettingsRepository(context)
    val documents = DocumentRepository(context, database, appScope)
    val tts = TtsEngine(context)
    val translator by lazy { TranslationService() }
    val player = ReadingPlayer(
        context = context,
        engine = tts,
        scope = appScope,
        onSavePosition = { id, pos, total, paragraphs -> documents.savePosition(id, pos, total, paragraphs) },
        onStartForeground = { PlaybackService.start(context) },
    )

    init {
        appScope.launch { settings.settings.collect { player.applySettings(it) } }
    }
}

val Context.container: AppContainer get() = (applicationContext as VoiceReaderApp).container
