package com.example.pdfreader.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import com.example.pdfreader.data.settings.AppSettings
import com.example.pdfreader.parser.DocumentContent
import com.example.pdfreader.parser.ReadingPosition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

enum class PlayerStatus { IDLE, PLAYING, PAUSED, STOPPED, COMPLETED }

data class PlayerState(
    val documentId: Long? = null,
    val title: String = "",
    val status: PlayerStatus = PlayerStatus.IDLE,
    val position: ReadingPosition = ReadingPosition(),
    val totalPages: Int = 0,
    val currentSentence: String = "",
    /** Character range of the word being spoken, relative to the current paragraph. */
    val wordRange: IntRange? = null,
    val speechRate: Float = 1f,
    val pitch: Float = 1f,
    val sleepTimerEndsAt: Long? = null,
    val sleepAtPageEnd: Boolean = false,
    val singleParagraph: Boolean = false,
    val waitingForText: Boolean = false,
    val engineStatus: EngineStatus = EngineStatus.NOT_STARTED,
    val message: String? = null,
) {
    val isPlaying: Boolean get() = status == PlayerStatus.PLAYING
    val isActive: Boolean get() = documentId != null && (status == PlayerStatus.PLAYING || status == PlayerStatus.PAUSED)
}

/**
 * Reads a [DocumentContent] aloud sentence by sentence. Exactly one sentence is queued ahead
 * in the TTS engine so playback is gap-free while highlighting stays in sync.
 * All public methods must be called on the main thread.
 */
class ReadingPlayer(
    context: Context,
    private val engine: TtsEngine,
    private val scope: CoroutineScope,
    private val onSavePosition: suspend (documentId: Long, pos: ReadingPosition, totalPages: Int, paragraphsOnPage: Int) -> Unit,
    private val onStartForeground: () -> Unit,
) : TtsEngine.Listener {

    private val appContext = context.applicationContext
    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private var content: DocumentContent? = null
    private var settings = AppSettings()
    private var generation = 0
    private var advancedFrom: ReadingPosition? = null
    private var endAfter: Pair<ReadingPosition, EndReason>? = null
    private var consecutiveErrors = 0
    private var sleepJob: Job? = null
    private var waitJob: Job? = null
    private var contentWatchJob: Job? = null
    private var lastSavedParagraph: ReadingPosition? = null

    private sealed interface EndReason {
        data class PauseAt(val next: ReadingPosition) : EndReason
        data class WaitForPage(val page: Int) : EndReason
        data object DocumentEnd : EndReason
    }

    init {
        engine.listener = this
        scope.launch {
            engine.status.collect { s ->
                _state.update { it.copy(engineStatus = s) }
                if (s == EngineStatus.ERROR && _state.value.isPlaying) {
                    _state.update { it.copy(status = PlayerStatus.PAUSED, message = "No text-to-speech engine is available. Install one from Settings › Text-to-speech.") }
                    abandonAudioFocus()
                }
            }
        }
    }

    // ---- document ---------------------------------------------------------------------------

    /** Makes [content] the active document without starting playback. */
    fun attach(documentId: Long, title: String, content: DocumentContent, start: ReadingPosition) {
        if (_state.value.documentId == documentId && this.content === content) return
        if (_state.value.documentId == documentId && this.content != null) {
            // Same document reloaded (e.g. after entering a password): swap text, keep playback state.
            this.content = content
            contentWatchJob?.cancel()
            contentWatchJob = scope.launch {
                content.state.collect { snap -> _state.update { it.copy(totalPages = snap.totalPages) } }
            }
            return
        }
        if (_state.value.documentId != null && _state.value.documentId != documentId) {
            stopInternal(PlayerStatus.IDLE)
        }
        this.content = content
        contentWatchJob?.cancel()
        contentWatchJob = scope.launch {
            content.state.collect { snap -> _state.update { it.copy(totalPages = snap.totalPages) } }
        }
        _state.update {
            it.copy(
                documentId = documentId, title = title, status = PlayerStatus.PAUSED,
                position = start, totalPages = content.totalPages, currentSentence = "",
                wordRange = null, singleParagraph = false, message = null,
            )
        }
        lastSavedParagraph = null
    }

    fun isAttached(documentId: Long) = _state.value.documentId == documentId && content != null

    /** Clears the active document (e.g. when it is deleted). */
    fun detach() {
        stopInternal(PlayerStatus.IDLE)
        content = null
        contentWatchJob?.cancel()
        _state.update { PlayerState(speechRate = it.speechRate, pitch = it.pitch, engineStatus = it.engineStatus) }
    }

    fun applySettings(new: AppSettings) {
        val old = settings
        settings = new
        _state.update { it.copy(speechRate = new.speechRate, pitch = new.pitch) }
        if (engine.status.value != EngineStatus.READY) return
        val voiceChanged = old.languageTag != new.languageTag || old.voiceName != new.voiceName
        if (voiceChanged) applyVoice()
        if (old.speechRate != new.speechRate) engine.setRate(new.speechRate)
        if (old.pitch != new.pitch) engine.setPitch(new.pitch)
        // Re-speak the current sentence so the change is heard immediately.
        if ((voiceChanged || old.speechRate != new.speechRate || old.pitch != new.pitch) && _state.value.isPlaying) {
            startSpeaking(_state.value.position)
        }
    }

    private fun applyVoice() {
        when (val r = engine.applyLanguageAndVoice(settings.languageTag, settings.voiceName)) {
            is TtsEngine.LanguageResult.MissingData -> postMessage(
                "Voice data for ${r.locale.getDisplayName(Locale.getDefault())} is not installed. Install it from Settings › Text-to-speech."
            )
            is TtsEngine.LanguageResult.NotSupported -> postMessage(
                "${r.locale.getDisplayName(Locale.getDefault())} is not supported by the current speech engine."
            )
            TtsEngine.LanguageResult.Ok -> Unit
        }
    }

    // ---- transport controls -----------------------------------------------------------------

    fun play(from: ReadingPosition? = null, singleParagraph: Boolean = false) {
        val c = content ?: return
        val start = from ?: _state.value.position.let { pos ->
            if (_state.value.status == PlayerStatus.COMPLETED) ReadingPosition() else pos
        }
        _state.update { it.copy(singleParagraph = singleParagraph, message = null) }
        if (!requestAudioFocus()) {
            postMessage("Audio is in use by another app.")
            return
        }
        _state.update { it.copy(status = PlayerStatus.PLAYING, position = start) }
        onStartForeground()
        engine.ensureInitialized {
            engine.setRate(settings.speechRate)
            engine.setPitch(settings.pitch)
            applyVoice()
            if (_state.value.isPlaying && content === c) startSpeaking(_state.value.position)
        }
    }

    fun pause() {
        if (_state.value.status != PlayerStatus.PLAYING) return
        generation++
        engine.stop()
        waitJob?.cancel()
        _state.update { it.copy(status = PlayerStatus.PAUSED, wordRange = null, waitingForText = false) }
        savePosition(force = true)
    }

    fun togglePlayPause() = if (_state.value.isPlaying) pause() else play()

    fun stop() = stopInternal(PlayerStatus.STOPPED)

    private fun stopInternal(newStatus: PlayerStatus) {
        val wasActive = _state.value.documentId != null
        generation++
        engine.stop()
        waitJob?.cancel()
        cancelSleepTimer()
        abandonAudioFocus()
        if (wasActive) savePosition(force = true)
        _state.update { it.copy(status = newStatus, wordRange = null, waitingForText = false, singleParagraph = false) }
    }

    /** Moves to [pos]; continues playing if currently playing. */
    fun seekTo(pos: ReadingPosition) {
        val c = content ?: return
        val clamped = clamp(c, pos)
        if (_state.value.isPlaying) {
            _state.update { it.copy(singleParagraph = false) }
            startSpeaking(clamped)
        } else {
            _state.update { it.copy(position = clamped, currentSentence = c.paragraph(clamped)?.sentenceText(clamped.sentence) ?: "", wordRange = null) }
            savePosition(force = true)
        }
    }

    fun nextParagraph() {
        val c = content ?: return
        val pos = _state.value.position
        val page = c.page(pos.page) ?: return
        val target = if (pos.paragraph + 1 < page.paragraphs.size) ReadingPosition(pos.page, pos.paragraph + 1, 0)
        else firstReadableFrom(c, pos.page + 1) ?: return
        seekTo(target)
    }

    fun previousParagraph() {
        val c = content ?: return
        val pos = _state.value.position
        val target = when {
            pos.sentence > 0 -> ReadingPosition(pos.page, pos.paragraph, 0)
            pos.paragraph > 0 -> ReadingPosition(pos.page, pos.paragraph - 1, 0)
            else -> {
                var p = pos.page - 1
                while (p >= 0 && c.page(p)?.isEmpty != false) p--
                if (p < 0) return
                ReadingPosition(p, c.page(p)!!.paragraphs.size - 1, 0)
            }
        }
        seekTo(target)
    }

    fun nextPage() {
        val c = content ?: return
        val pos = _state.value.position
        if (pos.page + 1 >= c.totalPages) return
        seekTo(ReadingPosition(pos.page + 1, 0, 0))
    }

    fun previousPage() {
        val pos = _state.value.position
        // Like music players: first go to the start of the current page.
        val target = if (pos.paragraph > 0 || pos.sentence > 0) ReadingPosition(pos.page, 0, 0)
        else ReadingPosition((pos.page - 1).coerceAtLeast(0), 0, 0)
        seekTo(target)
    }

    fun goToPage(page: Int) = seekTo(ReadingPosition(page, 0, 0))

    fun repeatParagraph() {
        val pos = _state.value.position
        val target = ReadingPosition(pos.page, pos.paragraph, 0)
        if (_state.value.isPlaying) startSpeaking(target) else play(target)
    }

    // ---- sleep timer ------------------------------------------------------------------------

    fun setSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        val endsAt = System.currentTimeMillis() + minutes * 60_000L
        _state.update { it.copy(sleepTimerEndsAt = endsAt, sleepAtPageEnd = false) }
        sleepJob = scope.launch {
            delay(minutes * 60_000L)
            _state.update { it.copy(sleepTimerEndsAt = null) }
            pause()
        }
    }

    fun setSleepAtEndOfPage() {
        sleepJob?.cancel()
        _state.update { it.copy(sleepTimerEndsAt = null, sleepAtPageEnd = true) }
    }

    fun cancelSleepTimer() {
        sleepJob?.cancel()
        _state.update { it.copy(sleepTimerEndsAt = null, sleepAtPageEnd = false) }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun postMessage(msg: String) = _state.update { it.copy(message = msg) }

    // ---- speaking ---------------------------------------------------------------------------

    private fun startSpeaking(pos: ReadingPosition) {
        val c = content ?: return
        generation++
        engine.stop()
        waitJob?.cancel()
        advancedFrom = null
        endAfter = null
        consecutiveErrors = 0
        val page = c.page(pos.page)
        val target = if (page == null) null else {
            val para = page.paragraphs.getOrNull(pos.paragraph)
            when {
                para != null && pos.sentence in para.sentences.indices -> pos
                para != null -> nextPosition(c, pos.copy(sentence = para.sentences.lastIndex.coerceAtLeast(0)))
                else -> firstReadableFrom(c, pos.page)
            }
        }
        if (target == null) {
            // Either the page is still being extracted or nothing readable is loaded after it yet.
            if (!c.isComplete) waitForPage(if (page == null) pos.page else c.pages.size) else complete()
            return
        }
        _state.update { it.copy(position = target, waitingForText = false) }
        speak(target, flush = true)
    }

    private fun speak(pos: ReadingPosition, flush: Boolean) {
        val text = content?.paragraph(pos)?.sentenceText(pos.sentence).orEmpty()
        val id = "$generation|${pos.page}|${pos.paragraph}|${pos.sentence}"
        if (!engine.speak(text.ifBlank { " " }, id, flush)) {
            postMessage("The speech engine is not available.")
            pause()
        }
    }

    private fun parseId(id: String): ReadingPosition? {
        val parts = id.split('|')
        if (parts.size != 4 || parts[0].toIntOrNull() != generation) return null
        return ReadingPosition(parts[1].toInt(), parts[2].toInt(), parts[3].toInt())
    }

    override fun onUtteranceStart(id: String) = onMain {
        val pos = parseId(id) ?: return@onMain
        if (!_state.value.isPlaying) return@onMain
        consecutiveErrors = 0
        val sentence = content?.paragraph(pos)?.sentenceText(pos.sentence).orEmpty()
        _state.update { it.copy(position = pos, currentSentence = sentence, wordRange = null) }
        savePosition(force = false)
        advanceFrom(pos)
    }

    override fun onUtteranceRange(id: String, start: Int, end: Int) = onMain {
        val pos = parseId(id) ?: return@onMain
        val span = content?.paragraph(pos)?.sentences?.getOrNull(pos.sentence) ?: return@onMain
        _state.update { it.copy(wordRange = (span.start + start) until (span.start + end)) }
    }

    override fun onUtteranceDone(id: String) = onMain {
        val pos = parseId(id) ?: return@onMain
        if (!_state.value.isPlaying) return@onMain
        if (advancedFrom != pos) advanceFrom(pos) // engine skipped onStart
        val end = endAfter
        if (end != null && end.first == pos) {
            endAfter = null
            handleEnd(end.second)
        }
    }

    override fun onUtteranceError(id: String, code: Int) = onMain {
        val pos = parseId(id) ?: return@onMain
        if (!_state.value.isPlaying) return@onMain
        consecutiveErrors++
        if (consecutiveErrors >= 3) {
            postMessage("The speech engine reported an error ($code). Try another voice or language in Settings.")
            pause()
            return@onMain
        }
        // Skip the failing sentence and keep going.
        val c = content ?: return@onMain
        val next = nextPosition(c, pos)
        if (next != null) startSpeaking(next) else complete()
    }

    /** Queues the sentence after [pos], or records why reading must stop after it. */
    private fun advanceFrom(pos: ReadingPosition) {
        if (advancedFrom == pos) return
        advancedFrom = pos
        val c = content ?: return
        val s = _state.value
        val next = nextPosition(c, pos)
        val reason: EndReason? = when {
            next == null -> if (!c.isComplete || pos.page + 1 < c.totalPages) EndReason.WaitForPage(pos.page + 1) else EndReason.DocumentEnd
            s.singleParagraph && (next.page != pos.page || next.paragraph != pos.paragraph) -> EndReason.PauseAt(ReadingPosition(pos.page, pos.paragraph, 0))
            next.page != pos.page && s.sleepAtPageEnd -> EndReason.PauseAt(next)
            next.page != pos.page && !settings.autoContinue -> EndReason.PauseAt(next)
            else -> null
        }
        if (reason == null) {
            speak(next!!, flush = false)
            if (next.paragraph != pos.paragraph || next.page != pos.page) savePosition(force = false)
        } else {
            endAfter = pos to reason
        }
    }

    private fun handleEnd(reason: EndReason) {
        when (reason) {
            is EndReason.PauseAt -> {
                if (_state.value.sleepAtPageEnd && reason.next.page != _state.value.position.page) {
                    _state.update { it.copy(sleepAtPageEnd = false) }
                }
                _state.update { it.copy(position = reason.next, singleParagraph = false) }
                pause()
            }
            is EndReason.WaitForPage -> {
                if (_state.value.sleepAtPageEnd) {
                    _state.update { it.copy(sleepAtPageEnd = false, position = ReadingPosition(reason.page, 0, 0)) }
                    pause()
                } else if (!settings.autoContinue) {
                    _state.update { it.copy(position = ReadingPosition(reason.page, 0, 0)) }
                    pause()
                } else waitForPage(reason.page)
            }
            EndReason.DocumentEnd -> complete()
        }
    }

    private fun waitForPage(page: Int) {
        val c = content ?: return
        val gen = generation
        _state.update { it.copy(waitingForText = true) }
        waitJob?.cancel()
        waitJob = scope.launch {
            c.awaitPage(page)
            if (gen != generation || !_state.value.isPlaying) return@launch
            val target = firstReadableFrom(c, page)
            if (target != null) startSpeaking(target) else if (c.isComplete) complete() else waitForPage(page + 1)
        }
    }

    private fun complete() {
        generation++
        engine.stop()
        cancelSleepTimer()
        abandonAudioFocus()
        _state.update { it.copy(status = PlayerStatus.COMPLETED, wordRange = null, waitingForText = false) }
        savePosition(force = true)
    }

    // ---- navigation helpers -----------------------------------------------------------------

    private fun nextPosition(c: DocumentContent, pos: ReadingPosition): ReadingPosition? {
        val page = c.page(pos.page) ?: return null
        val para = page.paragraphs.getOrNull(pos.paragraph)
        if (para != null && pos.sentence + 1 < para.sentences.size) return pos.copy(sentence = pos.sentence + 1)
        for (pi in pos.paragraph + 1 until page.paragraphs.size) {
            if (page.paragraphs[pi].sentences.isNotEmpty()) return ReadingPosition(pos.page, pi, 0)
        }
        return firstReadableFrom(c, pos.page + 1)
    }

    /** First readable position on or after [page], considering only pages already loaded. */
    private fun firstReadableFrom(c: DocumentContent, page: Int): ReadingPosition? {
        val pages = c.pages
        for (p in page.coerceAtLeast(0) until pages.size) {
            val idx = pages[p].paragraphs.indexOfFirst { it.sentences.isNotEmpty() }
            if (idx >= 0) return ReadingPosition(p, idx, 0)
        }
        return null
    }

    private fun clamp(c: DocumentContent, pos: ReadingPosition): ReadingPosition {
        val maxPage = (c.totalPages - 1).coerceAtLeast(0)
        val page = pos.page.coerceIn(0, maxPage)
        val paragraphs = c.page(page)?.paragraphs ?: return ReadingPosition(page, 0, 0)
        if (paragraphs.isEmpty()) return ReadingPosition(page, 0, 0)
        val para = pos.paragraph.coerceIn(0, paragraphs.size - 1)
        val sentence = pos.sentence.coerceIn(0, (paragraphs[para].sentences.size - 1).coerceAtLeast(0))
        return ReadingPosition(page, para, sentence)
    }

    private fun savePosition(force: Boolean) {
        val s = _state.value
        val id = s.documentId ?: return
        val c = content ?: return
        val paragraphKey = s.position.copy(sentence = 0)
        if (!force && paragraphKey == lastSavedParagraph) return
        lastSavedParagraph = paragraphKey
        val paragraphs = c.page(s.position.page)?.paragraphs?.size ?: 0
        scope.launch { onSavePosition(id, s.position, c.totalPages, paragraphs) }
    }

    private fun onMain(block: () -> Unit) {
        scope.launch { block() }
    }

    // ---- audio focus ------------------------------------------------------------------------

    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var resumeOnFocusGain = false
    private val focusRequest: AudioFocusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener { change -> onMain { onFocusChange(change) } }
            .build()
    }

    private fun requestAudioFocus(): Boolean =
        audioManager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED

    private fun abandonAudioFocus() {
        resumeOnFocusGain = false
        audioManager.abandonAudioFocusRequest(focusRequest)
    }

    private fun onFocusChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> { resumeOnFocusGain = false; pause() }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (_state.value.isPlaying) { resumeOnFocusGain = true; pause() }
            }
            AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnFocusGain) { resumeOnFocusGain = false; play() }
        }
    }
}
