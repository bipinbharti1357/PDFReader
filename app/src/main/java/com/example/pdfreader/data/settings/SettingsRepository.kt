package com.example.pdfreader.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class HighlightMode { SENTENCE, PARAGRAPH }

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val speechRate: Float = 1.0f,
    val pitch: Float = 1.0f,
    /** BCP-47 tag, empty = follow device language. */
    val languageTag: String = "",
    /** Voice name from TextToSpeech.getVoices(), empty = engine default for the language. */
    val voiceName: String = "",
    val autoContinue: Boolean = true,
    val autoPlayOnOpen: Boolean = false,
    val highlightMode: HighlightMode = HighlightMode.SENTENCE,
    val keepScreenOn: Boolean = true,
    val textScale: Float = 1.0f,
    val translateTarget: String = "en",
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val theme = stringPreferencesKey("theme")
        val dynamic = booleanPreferencesKey("dynamic_color")
        val rate = floatPreferencesKey("speech_rate")
        val pitch = floatPreferencesKey("pitch")
        val language = stringPreferencesKey("language")
        val voice = stringPreferencesKey("voice")
        val autoContinue = booleanPreferencesKey("auto_continue")
        val autoPlay = booleanPreferencesKey("auto_play")
        val highlight = stringPreferencesKey("highlight")
        val keepScreenOn = booleanPreferencesKey("keep_screen_on")
        val textScale = floatPreferencesKey("text_scale")
        val translateTarget = stringPreferencesKey("translate_target")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        val d = AppSettings()
        AppSettings(
            themeMode = p[Keys.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: d.themeMode,
            dynamicColor = p[Keys.dynamic] ?: d.dynamicColor,
            speechRate = p[Keys.rate] ?: d.speechRate,
            pitch = p[Keys.pitch] ?: d.pitch,
            languageTag = p[Keys.language] ?: d.languageTag,
            voiceName = p[Keys.voice] ?: d.voiceName,
            autoContinue = p[Keys.autoContinue] ?: d.autoContinue,
            autoPlayOnOpen = p[Keys.autoPlay] ?: d.autoPlayOnOpen,
            highlightMode = p[Keys.highlight]?.let { runCatching { HighlightMode.valueOf(it) }.getOrNull() } ?: d.highlightMode,
            keepScreenOn = p[Keys.keepScreenOn] ?: d.keepScreenOn,
            textScale = p[Keys.textScale] ?: d.textScale,
            translateTarget = p[Keys.translateTarget] ?: d.translateTarget,
        )
    }

    suspend fun setThemeMode(v: ThemeMode) = context.dataStore.edit { it[Keys.theme] = v.name }
    suspend fun setDynamicColor(v: Boolean) = context.dataStore.edit { it[Keys.dynamic] = v }
    suspend fun setSpeechRate(v: Float) = context.dataStore.edit { it[Keys.rate] = v.coerceIn(0.5f, 2.0f) }
    suspend fun setPitch(v: Float) = context.dataStore.edit { it[Keys.pitch] = v.coerceIn(0.5f, 2.0f) }
    suspend fun setLanguage(tag: String) = context.dataStore.edit {
        it[Keys.language] = tag
        it[Keys.voice] = "" // a voice belongs to a language; reset to that language's default
    }
    suspend fun setVoice(name: String) = context.dataStore.edit { it[Keys.voice] = name }
    suspend fun setAutoContinue(v: Boolean) = context.dataStore.edit { it[Keys.autoContinue] = v }
    suspend fun setAutoPlayOnOpen(v: Boolean) = context.dataStore.edit { it[Keys.autoPlay] = v }
    suspend fun setHighlightMode(v: HighlightMode) = context.dataStore.edit { it[Keys.highlight] = v.name }
    suspend fun setKeepScreenOn(v: Boolean) = context.dataStore.edit { it[Keys.keepScreenOn] = v }
    suspend fun setTextScale(v: Float) = context.dataStore.edit { it[Keys.textScale] = v.coerceIn(0.8f, 1.8f) }
    suspend fun setTranslateTarget(v: String) = context.dataStore.edit { it[Keys.translateTarget] = v }
}
