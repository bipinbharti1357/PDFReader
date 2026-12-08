package com.example.pdfreader.tts

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class VoiceGender { MALE, FEMALE }

data class VoiceInfo(
    val name: String,
    val locale: Locale,
    val quality: Int,
    val requiresNetwork: Boolean,
    val notInstalled: Boolean,
    val gender: VoiceGender?,
) {
    val isHighQuality: Boolean get() = quality >= Voice.QUALITY_HIGH
}

enum class EngineStatus { NOT_STARTED, INITIALIZING, READY, ERROR }

/** Thin wrapper over Android's [TextToSpeech] that runs fully on-device with installed voices. */
class TtsEngine(private val context: Context) {

    interface Listener {
        fun onUtteranceStart(id: String)
        fun onUtteranceDone(id: String)
        fun onUtteranceError(id: String, code: Int)
        fun onUtteranceRange(id: String, start: Int, end: Int)
    }

    private var tts: TextToSpeech? = null
    private val _status = MutableStateFlow(EngineStatus.NOT_STARTED)
    val status: StateFlow<EngineStatus> = _status.asStateFlow()
    var listener: Listener? = null
    private val readyCallbacks = mutableListOf<() -> Unit>()

    /** Starts the engine if needed; [onReady] runs on the main thread once it is usable. */
    fun ensureInitialized(onReady: (() -> Unit)? = null) {
        when (_status.value) {
            EngineStatus.READY -> { onReady?.invoke(); return }
            EngineStatus.INITIALIZING -> { onReady?.let { readyCallbacks += it }; return }
            else -> Unit
        }
        onReady?.let { readyCallbacks += it }
        _status.value = EngineStatus.INITIALIZING
        tts = TextToSpeech(context.applicationContext) { result ->
            if (result == TextToSpeech.SUCCESS) {
                tts?.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                tts?.setOnUtteranceProgressListener(progressListener)
                _status.value = EngineStatus.READY
                val callbacks = readyCallbacks.toList(); readyCallbacks.clear()
                callbacks.forEach { it() }
            } else {
                _status.value = EngineStatus.ERROR
                readyCallbacks.clear()
                tts?.shutdown(); tts = null
            }
        }
    }

    private val progressListener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String) { listener?.onUtteranceStart(utteranceId) }
        override fun onDone(utteranceId: String) { listener?.onUtteranceDone(utteranceId) }
        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String) { listener?.onUtteranceError(utteranceId, -1) }
        override fun onError(utteranceId: String, errorCode: Int) { listener?.onUtteranceError(utteranceId, errorCode) }
        override fun onStop(utteranceId: String, interrupted: Boolean) = Unit
        override fun onRangeStart(utteranceId: String, start: Int, end: Int, frame: Int) {
            listener?.onUtteranceRange(utteranceId, start, end)
        }
    }

    val maxInputLength: Int get() = TextToSpeech.getMaxSpeechInputLength()

    fun speak(text: String, id: String, flush: Boolean): Boolean {
        val engine = tts ?: return false
        val params = Bundle().apply { putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, id) }
        return engine.speak(text, if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, params, id) == TextToSpeech.SUCCESS
    }

    fun stop() { tts?.stop() }

    fun setRate(rate: Float) { tts?.setSpeechRate(rate) }
    fun setPitch(pitch: Float) { tts?.setPitch(pitch) }

    sealed interface LanguageResult {
        data object Ok : LanguageResult
        data class MissingData(val locale: Locale) : LanguageResult
        data class NotSupported(val locale: Locale) : LanguageResult
    }

    /** Applies [languageTag] (empty = device language) and, if available, the voice named [voiceName]. */
    fun applyLanguageAndVoice(languageTag: String, voiceName: String): LanguageResult {
        val engine = tts ?: return LanguageResult.Ok
        val locale = if (languageTag.isBlank()) Locale.getDefault() else Locale.forLanguageTag(languageTag)
        if (voiceName.isNotBlank()) {
            val voice = runCatching { engine.voices }.getOrNull()?.firstOrNull { it.name == voiceName }
            if (voice != null && !voice.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) {
                if (engine.setVoice(voice) == TextToSpeech.SUCCESS) return LanguageResult.Ok
            }
        }
        return when (engine.setLanguage(locale)) {
            TextToSpeech.LANG_MISSING_DATA -> LanguageResult.MissingData(locale)
            TextToSpeech.LANG_NOT_SUPPORTED -> {
                // Fall back to the language without region before giving up.
                if (locale.country.isNotEmpty() && engine.setLanguage(Locale(locale.language)) >= TextToSpeech.LANG_AVAILABLE) {
                    LanguageResult.Ok
                } else LanguageResult.NotSupported(locale)
            }
            else -> LanguageResult.Ok
        }
    }

    fun availableLanguages(): List<Locale> {
        val engine = tts ?: return emptyList()
        val fromLanguages = runCatching { engine.availableLanguages?.toList() }.getOrNull().orEmpty()
        val fromVoices = runCatching { engine.voices?.map { it.locale } }.getOrNull().orEmpty()
        return (fromLanguages + fromVoices)
            .distinctBy { it.toLanguageTag() }
            .sortedBy { it.getDisplayName(Locale.getDefault()) }
    }

    fun voices(): List<VoiceInfo> {
        val engine = tts ?: return emptyList()
        return runCatching { engine.voices?.toList() }.getOrNull().orEmpty().map { v ->
            VoiceInfo(
                name = v.name,
                locale = v.locale,
                quality = v.quality,
                requiresNetwork = v.isNetworkConnectionRequired,
                notInstalled = v.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED),
                gender = guessGender(v),
            )
        }.sortedWith(compareBy<VoiceInfo>({ it.requiresNetwork }, { -it.quality }, { it.name }))
    }

    fun currentVoiceName(): String? = runCatching { tts?.voice?.name }.getOrNull()

    fun defaultEngineName(): String? = tts?.defaultEngine

    fun shutdown() {
        tts?.stop(); tts?.shutdown(); tts = null
        _status.value = EngineStatus.NOT_STARTED
    }

    private fun guessGender(v: Voice): VoiceGender? {
        val n = v.name.lowercase(Locale.ROOT)
        val features = v.features.orEmpty().joinToString(" ").lowercase(Locale.ROOT)
        val all = "$n $features"
        return when {
            "female" in all || Regex("(^|[^a-z])woman").containsMatchIn(all) -> VoiceGender.FEMALE
            Regex("(^|[^e])male").containsMatchIn(all) -> VoiceGender.MALE
            // Samsung engine naming, e.g. "en-US-SMTf00" / "en-US-SMTm00".
            Regex("smtf\\d").containsMatchIn(n) -> VoiceGender.FEMALE
            Regex("smtm\\d").containsMatchIn(n) -> VoiceGender.MALE
            else -> null
        }
    }
}
