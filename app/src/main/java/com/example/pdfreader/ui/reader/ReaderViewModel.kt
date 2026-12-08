package com.example.pdfreader.ui.reader

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.pdfreader.AppContainer
import com.example.pdfreader.data.db.DocumentEntity
import com.example.pdfreader.data.repo.LoadStatus
import com.example.pdfreader.data.repo.OpenDocument
import com.example.pdfreader.parser.DocumentContent
import com.example.pdfreader.parser.DocumentException
import com.example.pdfreader.parser.ReadingPosition
import com.example.pdfreader.tools.Answer
import com.example.pdfreader.tools.DocumentQA
import com.example.pdfreader.tools.SentenceRef
import com.example.pdfreader.tools.Summarizer
import com.example.pdfreader.tts.PlayerStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface ToolState {
    data object Idle : ToolState
    data class Working(val label: String) : ToolState
    data class Summary(val scope: String, val sentences: List<SentenceRef>, val partial: Boolean) : ToolState
    data class Answers(val question: String, val answers: List<Answer>) : ToolState
    data class Translation(val page: Int, val target: String, val paragraphs: List<String>) : ToolState
    data class Error(val message: String) : ToolState
}

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderViewModel(
    private val container: AppContainer,
    val documentId: Long,
    private val initialPage: Int,
    private val initialParagraph: Int,
    private val autoplay: Boolean,
) : ViewModel() {

    private val repo = container.documents
    val player = container.player

    val document: StateFlow<DocumentEntity?> = repo.observe(documentId)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _notFound = MutableStateFlow(false)
    val notFound = _notFound.asStateFlow()

    private val openDoc = MutableStateFlow<OpenDocument?>(null)

    val status: StateFlow<LoadStatus> = openDoc.flatMapLatest { it?.status ?: flowOf(LoadStatus.Loading) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, LoadStatus.Loading)

    val snapshot: StateFlow<DocumentContent.Snapshot> = openDoc.flatMapLatest { it?.content?.state ?: emptyFlow() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, DocumentContent.Snapshot())

    /** Start position once known; the UI waits for it before showing pages. */
    private val _start = MutableStateFlow<ReadingPosition?>(null)
    val start = _start.asStateFlow()

    private val _displayPage = MutableStateFlow(0)
    val displayPage = _displayPage.asStateFlow()

    /** One-shot request to scroll a page's list to a paragraph. */
    private val _scrollRequest = MutableStateFlow<ReadingPosition?>(null)
    val scrollRequest = _scrollRequest.asStateFlow()

    val playerState = player.state
    val settings = container.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val bookmarks = repo.observeBookmarks(documentId)
        .map { list -> list.associateBy { it.page to it.paragraph } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    private val _tool = MutableStateFlow<ToolState>(ToolState.Idle)
    val tool = _tool.asStateFlow()
    private var toolJob: Job? = null

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    val translationLanguages get() = container.translator.supportedTargets

    init {
        viewModelScope.launch { load(null) }
        // Follow the reading position across pages while this document is playing.
        viewModelScope.launch {
            player.state
                .map { s -> if (s.documentId == documentId && (s.isPlaying || s.status == PlayerStatus.PAUSED)) s.position.page else null }
                .distinctUntilChanged()
                .filterNotNull()
                .collect { page -> _displayPage.value = page }
        }
    }

    private suspend fun load(password: String?) {
        val doc = repo.get(documentId) ?: run { _notFound.value = true; return }
        repo.markOpened(documentId)
        val open = repo.open(doc, password)
        openDoc.value = open
        if (player.isAttached(documentId)) {
            player.attach(documentId, doc.name, open.content, player.state.value.position)
        }
        if (_start.value != null) return // reloaded after password; keep current page

        val start = when {
            initialPage >= 0 -> ReadingPosition(initialPage, initialParagraph, 0)
            player.isAttached(documentId) -> player.state.value.position
            else -> doc.lastPosition
        }
        _displayPage.value = start.page
        _scrollRequest.value = start
        _start.value = start

        val alreadyPlaying = player.isAttached(documentId) && player.state.value.isPlaying
        if (player.isAttached(documentId) && initialPage >= 0) {
            player.seekTo(start) // opened from a bookmark: move the reading position there
        } else if (!alreadyPlaying && (autoplay || settings.filterNotNull().first().autoPlayOnOpen)) {
            open.content.awaitPage(start.page)
            if (open.status.value !is LoadStatus.Failed) {
                player.attach(documentId, doc.name, open.content, start)
                player.play(start)
            }
        }
    }

    fun consumeScrollRequest() { _scrollRequest.value = null }

    fun submitPassword(password: String) = viewModelScope.launch { load(password) }

    fun retry() = viewModelScope.launch { load(null) }

    private fun ensureAttached(start: ReadingPosition): Boolean {
        val doc = document.value ?: return false
        val open = openDoc.value ?: return false
        if (!player.isAttached(documentId)) player.attach(documentId, doc.name, open.content, start)
        return true
    }

    fun togglePlay() {
        val page = _displayPage.value
        val doc = document.value ?: return
        val startPos = if (doc.lastPage == page) doc.lastPosition else ReadingPosition(page, 0, 0)
        val wasAttached = player.isAttached(documentId)
        if (!ensureAttached(startPos)) return
        val s = player.state.value
        when {
            s.isPlaying -> player.pause()
            !wasAttached -> player.play(startPos)
            s.position.page != page -> player.play(ReadingPosition(page, 0, 0))
            else -> player.play()
        }
    }

    fun readFrom(page: Int, paragraph: Int, singleParagraph: Boolean = false) {
        val pos = ReadingPosition(page, paragraph, 0)
        if (!ensureAttached(pos)) return
        _displayPage.value = page
        player.play(pos, singleParagraph)
    }

    /** Called when the user swipes or navigates to a page. */
    fun goToPage(page: Int) {
        val total = snapshot.value.totalPages
        if (total <= 0) return
        val target = page.coerceIn(0, total - 1)
        _displayPage.value = target
        val s = player.state.value
        if (player.isAttached(documentId)) {
            if (s.position.page != target) {
                if (s.isPlaying) player.goToPage(target) else player.seekTo(ReadingPosition(target, 0, 0))
            }
        } else {
            val paragraphs = snapshot.value.pages.getOrNull(target)?.paragraphs?.size ?: 0
            viewModelScope.launch { repo.savePosition(documentId, ReadingPosition(target, 0, 0), total, paragraphs) }
        }
    }

    fun jumpTo(pos: ReadingPosition) {
        goToPage(pos.page)
        if (player.isAttached(documentId) && !player.state.value.isPlaying) player.seekTo(pos)
        _scrollRequest.value = pos
    }

    // ---- bookmarks --------------------------------------------------------------------------

    fun toggleBookmark(page: Int, paragraph: Int) = viewModelScope.launch {
        if (bookmarks.value.containsKey(page to paragraph)) {
            repo.deleteBookmarkAt(documentId, page, paragraph)
            _messages.send("Bookmark removed")
        } else {
            val text = snapshot.value.pages.getOrNull(page)?.paragraphs?.getOrNull(paragraph)?.text.orEmpty()
            repo.addBookmark(documentId, ReadingPosition(page, paragraph, 0), text.ifBlank { "Page ${page + 1}" })
            _messages.send("Bookmark saved")
        }
    }

    /** Bookmarks the paragraph being read, or the top of the displayed page. */
    fun bookmarkCurrent() {
        val s = player.state.value
        val page = _displayPage.value
        val paragraph = if (s.documentId == documentId && s.position.page == page) s.position.paragraph else 0
        toggleBookmark(page, paragraph)
    }

    fun deleteBookmark(id: Long) = viewModelScope.launch { repo.deleteBookmark(id) }

    // ---- export & tools ---------------------------------------------------------------------

    fun export(target: Uri) = viewModelScope.launch {
        val doc = document.value ?: return@launch
        repo.exportText(doc, target)
            .onSuccess { _messages.send("Text exported") }
            .onFailure { _messages.send(it.message ?: "Export failed") }
    }

    fun resetTool() { toolJob?.cancel(); _tool.value = ToolState.Idle }

    fun summarize(wholeDocument: Boolean) = runTool("Summarizing…") {
        val snap = snapshot.value
        val pages = if (wholeDocument) snap.pages else listOfNotNull(snap.pages.getOrNull(_displayPage.value))
        val sentences = withContext(Dispatchers.Default) { Summarizer.summarize(pages, if (wholeDocument) 10 else 5) }
        if (sentences.isEmpty()) ToolState.Error("There is not enough text to summarize.")
        else ToolState.Summary(
            if (wholeDocument) "Whole document" else "Page ${_displayPage.value + 1}",
            sentences, partial = wholeDocument && !snap.complete,
        )
    }

    fun ask(question: String) = runTool("Searching the document…") {
        val answers = withContext(Dispatchers.Default) { DocumentQA.ask(snapshot.value.pages, question) }
        ToolState.Answers(question, answers)
    }

    fun translatePage(target: String) = runTool("Translating… (the language model is downloaded once on first use)") {
        container.settings.setTranslateTarget(target)
        val page = _displayPage.value
        val paragraphs = snapshot.value.pages.getOrNull(page)?.paragraphs?.map { it.text }.orEmpty()
        if (paragraphs.isEmpty()) return@runTool ToolState.Error("This page has no text to translate.")
        val result = container.translator.translate(paragraphs, target)
        ToolState.Translation(page, target, result)
    }

    private fun runTool(label: String, block: suspend () -> ToolState) {
        toolJob?.cancel()
        _tool.value = ToolState.Working(label)
        toolJob = viewModelScope.launch {
            _tool.value = try {
                block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                ToolState.Error(e.message ?: "Something went wrong.")
            }
        }
    }

    val isThisDocumentActive: Boolean
        get() = player.state.value.documentId == documentId &&
            player.state.value.status in setOf(PlayerStatus.PLAYING, PlayerStatus.PAUSED)

    fun errorFor(status: LoadStatus): DocumentException? = (status as? LoadStatus.Failed)?.error
}
