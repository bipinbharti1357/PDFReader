package com.example.pdfreader.ui.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.HideImage
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Pages
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Summarize
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.pdfreader.data.repo.LoadStatus
import com.example.pdfreader.data.settings.HighlightMode
import com.example.pdfreader.parser.DocumentException
import com.example.pdfreader.parser.Page
import com.example.pdfreader.parser.Paragraph
import com.example.pdfreader.parser.ReadingPosition
import com.example.pdfreader.tts.PlayerState
import com.example.pdfreader.tts.PlayerStatus
import com.example.pdfreader.container
import com.example.pdfreader.ui.components.EmptyState
import com.example.pdfreader.ui.components.appViewModel
import com.example.pdfreader.ui.navigation.AppActions
import com.example.pdfreader.ui.player.SleepTimerDialog
import com.example.pdfreader.ui.player.TransportControls
import com.example.pdfreader.ui.theme.readerTextStyle
import com.example.pdfreader.util.formatRate
import kotlinx.coroutines.launch

/** Highlight information for the page being displayed. */
private data class Highlight(val paragraph: Int, val sentence: Int, val word: IntRange?, val mode: HighlightMode)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    documentId: Long,
    initialPage: Int,
    initialParagraph: Int,
    autoplay: Boolean,
    actions: AppActions,
) {
    val vm = appViewModel(key = "reader-$documentId-$initialPage-$initialParagraph") {
        ReaderViewModel(it, documentId, initialPage, initialParagraph, autoplay)
    }
    val doc by vm.document.collectAsStateWithLifecycle()
    val notFound by vm.notFound.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val snapshot by vm.snapshot.collectAsStateWithLifecycle()
    val start by vm.start.collectAsStateWithLifecycle()
    val displayPage by vm.displayPage.collectAsStateWithLifecycle()
    val player by vm.playerState.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val bookmarks by vm.bookmarks.collectAsStateWithLifecycle()
    val scrollRequest by vm.scrollRequest.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var showTools by remember { mutableStateOf(false) }
    var showTranslate by remember { mutableStateOf(false) }
    var showGoTo by remember { mutableStateOf(false) }
    var showTextSize by remember { mutableStateOf(false) }
    var showBookmarks by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        uri?.let(vm::export)
    }

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(player.message) {
        val msg = player.message
        if (msg != null && player.documentId == documentId) {
            snackbar.showSnackbar(msg)
            vm.player.clearMessage()
        }
    }

    val thisDoc = player.documentId == documentId
    val playingHere = thisDoc && player.isPlaying

    // Keep the screen awake while listening, if enabled.
    val view = LocalView.current
    val keepOn = playingHere && settings?.keepScreenOn == true
    DisposableEffect(keepOn) {
        view.keepScreenOn = keepOn
        onDispose { view.keepScreenOn = false }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = actions.back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
                title = {
                    Column {
                        Text(doc?.name ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        if (snapshot.totalPages > 0) {
                            Text(
                                "Page ${displayPage + 1} of ${snapshot.totalPages}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = vm::bookmarkCurrent, enabled = snapshot.pages.isNotEmpty()) {
                        Icon(Icons.Rounded.BookmarkAdd, "Add bookmark")
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text("Summary & questions") }, leadingIcon = { Icon(Icons.Rounded.Summarize, null) },
                                onClick = { menu = false; vm.resetTool(); showTools = true }, enabled = snapshot.pages.isNotEmpty(),
                            )
                            DropdownMenuItem(
                                text = { Text("Translate page") }, leadingIcon = { Icon(Icons.Rounded.Translate, null) },
                                onClick = { menu = false; vm.resetTool(); showTranslate = true }, enabled = snapshot.pages.isNotEmpty(),
                            )
                            DropdownMenuItem(
                                text = { Text("Go to page") }, leadingIcon = { Icon(Icons.Rounded.Pages, null) },
                                onClick = { menu = false; showGoTo = true }, enabled = snapshot.totalPages > 1,
                            )
                            DropdownMenuItem(
                                text = { Text("Bookmarks") }, leadingIcon = { Icon(Icons.Rounded.Bookmarks, null) },
                                onClick = { menu = false; showBookmarks = true },
                            )
                            DropdownMenuItem(
                                text = { Text("Text size") }, leadingIcon = { Icon(Icons.Rounded.TextFields, null) },
                                onClick = { menu = false; showTextSize = true },
                            )
                            DropdownMenuItem(
                                text = { Text("Export text") }, leadingIcon = { Icon(Icons.Rounded.FileDownload, null) },
                                onClick = {
                                    menu = false
                                    exportLauncher.launch((doc?.name ?: "document").substringBeforeLast('.') + ".txt")
                                },
                                enabled = snapshot.pages.isNotEmpty(),
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (snapshot.pages.isNotEmpty()) {
                ReaderBottomBar(
                    player = player,
                    thisDoc = thisDoc,
                    loading = status is LoadStatus.Loading,
                    loadedPages = snapshot.pages.size,
                    totalPages = snapshot.totalPages,
                    rate = settings?.speechRate ?: 1f,
                    onToggle = vm::togglePlay,
                    vm = vm,
                    onOpenPlayer = actions.openPlayer,
                    onSleep = { showSleep = true },
                )
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            val error = vm.errorFor(status)
            when {
                notFound -> EmptyState(
                    Icons.Rounded.ErrorOutline, "Document not found",
                    "It may have been removed from your library.", actionLabel = "Go back", onAction = actions.back,
                )
                error is DocumentException.PasswordProtected -> PasswordPrompt(error.wrongPassword, vm::submitPassword, actions.back)
                error != null && snapshot.pages.isEmpty() -> EmptyState(
                    icon = if (error is DocumentException.NoText) Icons.Rounded.HideImage else Icons.Rounded.ErrorOutline,
                    title = if (error is DocumentException.NoText) "No text found" else "Can't open this document",
                    message = error.message ?: "",
                    actionLabel = "Try again",
                    onAction = { vm.retry() },
                )
                start == null || snapshot.pages.isEmpty() -> LoadingView()
                else -> {
                    val pagerState = rememberPagerState(initialPage = start!!.page.coerceAtMost((snapshot.totalPages - 1).coerceAtLeast(0))) {
                        snapshot.totalPages.coerceAtLeast(1)
                    }
                    // ViewModel -> pager (player follows pages, go-to-page, bookmarks).
                    LaunchedEffect(displayPage) {
                        if (pagerState.currentPage != displayPage && displayPage < pagerState.pageCount) {
                            if (kotlin.math.abs(pagerState.currentPage - displayPage) > 2) pagerState.scrollToPage(displayPage)
                            else pagerState.animateScrollToPage(displayPage)
                        }
                    }
                    // Pager -> ViewModel (user swipes).
                    LaunchedEffect(pagerState) {
                        snapshotFlow { pagerState.settledPage }.collect { page ->
                            if (page != vm.displayPage.value) vm.goToPage(page)
                        }
                    }
                    val textStyle = readerTextStyle(settings?.textScale ?: 1f)
                    HorizontalPager(state = pagerState, beyondViewportPageCount = 1, key = { it }) { pageIndex ->
                        val page = snapshot.pages.getOrNull(pageIndex)
                        val highlight = if (thisDoc && player.position.page == pageIndex &&
                            player.status in setOf(PlayerStatus.PLAYING, PlayerStatus.PAUSED)
                        ) {
                            Highlight(player.position.paragraph, player.position.sentence, player.wordRange, settings?.highlightMode ?: HighlightMode.SENTENCE)
                        } else null
                        val listState = rememberLazyListState()
                        val request = scrollRequest
                        LaunchedEffect(request, page != null) {
                            if (request != null && request.page == pageIndex && page != null) {
                                listState.scrollToItem((request.paragraph + 1).coerceAtMost(page.paragraphs.size))
                                vm.consumeScrollRequest()
                            }
                        }
                        if (page == null) {
                            LoadingView("Extracting page ${pageIndex + 1}…")
                        } else {
                            PageContent(
                                page = page,
                                listState = listState,
                                highlight = highlight,
                                followPlayback = playingHere,
                                bookmarked = { p -> bookmarks.containsKey(pageIndex to p) },
                                textStyle = textStyle,
                                onParagraphClick = { p -> selected = pageIndex to p },
                            )
                        }
                    }
                }
            }
        }
    }

    // ---- sheets & dialogs -------------------------------------------------------------------

    selected?.let { (page, paragraph) ->
        val text = snapshot.pages.getOrNull(page)?.paragraphs?.getOrNull(paragraph)?.text.orEmpty()
        val isBookmarked = bookmarks.containsKey(page to paragraph)
        ModalBottomSheet(onDismissRequest = { selected = null }) {
            Text(
                text, maxLines = 4, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SheetAction(Icons.Rounded.PlayArrow, "Read from here") { vm.readFrom(page, paragraph); selected = null }
            SheetAction(Icons.Rounded.RecordVoiceOver, "Read this paragraph only") { vm.readFrom(page, paragraph, true); selected = null }
            SheetAction(if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkAdd, if (isBookmarked) "Remove bookmark" else "Bookmark paragraph") {
                vm.toggleBookmark(page, paragraph); selected = null
            }
            SheetAction(Icons.Rounded.ContentCopy, "Copy text") {
                copyToClipboard(context, text)
                selected = null
                scope.launch { snackbar.showSnackbar("Copied") }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showTools) {
        ToolsSheet(vm = vm, onDismiss = { showTools = false }, onJump = { pos ->
            showTools = false; vm.jumpTo(pos)
        }, onListen = { pos -> showTools = false; vm.readFrom(pos.page, pos.paragraph) })
    }
    if (showTranslate) {
        TranslateSheet(vm = vm, initialTarget = settings?.translateTarget ?: "en", onDismiss = { showTranslate = false })
    }
    if (showGoTo) {
        GoToPageDialog(snapshot.totalPages, onGo = { vm.goToPage(it); showGoTo = false }, onDismiss = { showGoTo = false })
    }
    if (showTextSize) {
        AlertDialog(
            onDismissRequest = { showTextSize = false },
            title = { Text("Text size") },
            text = {
                com.example.pdfreader.ui.settings.SliderRow(
                    title = "Text size", valueLabel = "${((settings?.textScale ?: 1f) * 100).toInt()}%",
                    value = settings?.textScale ?: 1f, range = 0.8f..1.8f, steps = 9,
                    onChange = { v -> scope.launch { context.container.settings.setTextScale(v) } },
                )
            },
            confirmButton = { TextButton(onClick = { showTextSize = false }) { Text("Done") } },
        )
    }
    if (showBookmarks) {
        DocumentBookmarksSheet(vm, onDismiss = { showBookmarks = false }) { pos -> showBookmarks = false; vm.jumpTo(pos) }
    }
    if (showSleep) SleepTimerDialog(player, vm.player) { showSleep = false }
}

internal fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(ClipboardManager::class.java)
    cm.setPrimaryClip(ClipData.newPlainText("Document text", text))
}

@Composable
private fun LoadingView(label: String = "Extracting text…") {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        CircularProgressIndicator()
        Spacer(Modifier.height(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Text("Everything stays on your device", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PageContent(
    page: Page,
    listState: LazyListState,
    highlight: Highlight?,
    followPlayback: Boolean,
    bookmarked: (Int) -> Boolean,
    textStyle: androidx.compose.ui.text.TextStyle,
    onParagraphClick: (Int) -> Unit,
) {
    // Keep the spoken paragraph in view while playing.
    LaunchedEffect(highlight?.paragraph, followPlayback) {
        val target = highlight?.paragraph ?: return@LaunchedEffect
        if (!followPlayback) return@LaunchedEffect
        val itemIndex = target + 1
        val info = listState.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == itemIndex }
        val fullyVisible = item != null && item.offset >= info.viewportStartOffset && item.offset + item.size <= info.viewportEndOffset
        if (!fullyVisible) listState.animateScrollToItem(itemIndex, scrollOffset = -48)
    }

    if (page.isEmpty) {
        EmptyState(
            icon = Icons.Rounded.HideImage,
            title = "No text on this page",
            message = "This page may contain only images (for example a scanned page). Reading will skip it.",
        )
        return
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            state = listState,
            modifier = Modifier.widthIn(max = 760.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp),
        ) {
            item {
                Text(
                    "Page ${page.index + 1}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 12.dp, bottom = 8.dp),
                )
            }
            itemsIndexed(page.paragraphs, key = { i, _ -> i }) { i, paragraph ->
                val active = highlight?.paragraph == i
                val bg by animateColorAsState(
                    if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f) else Color.Transparent,
                    label = "paragraphBg",
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(bg)
                        .combinedClickable(onClick = { onParagraphClick(i) }, onLongClick = { onParagraphClick(i) })
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = if (active && highlight?.mode == HighlightMode.SENTENCE) highlighted(paragraph, highlight) else AnnotatedString(paragraph.text),
                        style = textStyle,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    if (bookmarked(i)) {
                        Icon(
                            Icons.Rounded.Bookmark, "Bookmarked",
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.padding(start = 4.dp).size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun highlighted(paragraph: Paragraph, h: Highlight): AnnotatedString {
    val sentenceBg = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
    val wordColor = MaterialTheme.colorScheme.primary
    return buildAnnotatedString {
        append(paragraph.text)
        paragraph.sentences.getOrNull(h.sentence)?.let { span ->
            addStyle(SpanStyle(background = sentenceBg), span.start, span.end)
        }
        h.word?.let { w ->
            val s = w.first.coerceIn(0, paragraph.text.length)
            val e = (w.last + 1).coerceIn(s, paragraph.text.length)
            if (e > s) addStyle(SpanStyle(color = wordColor, fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline), s, e)
        }
    }
}

@Composable
private fun ReaderBottomBar(
    player: PlayerState,
    thisDoc: Boolean,
    loading: Boolean,
    loadedPages: Int,
    totalPages: Int,
    rate: Float,
    onToggle: () -> Unit,
    vm: ReaderViewModel,
    onOpenPlayer: () -> Unit,
    onSleep: () -> Unit,
) {
    Surface(tonalElevation = 3.dp, shadowElevation = 8.dp) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 4.dp)) {
            if (loading && totalPages > 0) {
                LinearProgressIndicator(
                    progress = { loadedPages.toFloat() / totalPages },
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(MaterialTheme.shapes.small),
                    drawStopIndicator = {},
                )
                Text(
                    "Preparing pages: $loadedPages / $totalPages", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val shown = if (thisDoc) player else player.copy(status = PlayerStatus.PAUSED)
            Row(verticalAlignment = Alignment.CenterVertically) {
                AssistChip(onClick = onOpenPlayer, label = { Text(formatRate(rate)) }, leadingIcon = { Icon(Icons.Rounded.Headphones, null, Modifier.size(18.dp)) })
                Spacer(Modifier.weight(1f))
                if (thisDoc && (player.sleepTimerEndsAt != null || player.sleepAtPageEnd)) {
                    TextButton(onClick = onSleep) { Text("Sleep on") }
                } else {
                    TextButton(onClick = onSleep) { Text("Sleep timer") }
                }
                IconButton(onClick = onOpenPlayer) { Icon(Icons.Rounded.OpenInFull, "Open player") }
            }
            if (thisDoc) {
                TransportControls(shown, vm.player, big = false)
            } else {
                // Not attached yet: a single large play button that starts reading this document.
                Button(onClick = onToggle, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(bottom = 6.dp)) {
                    Icon(Icons.Rounded.PlayArrow, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Listen", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun SheetAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        leadingContent = { Icon(icon, null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun PasswordPrompt(wrong: Boolean, onSubmit: (String) -> Unit, onCancel: () -> Unit) {
    var password by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Rounded.Lock, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text("Password protected", style = MaterialTheme.typography.titleLarge)
        Text(
            if (wrong) "That password is incorrect. Please try again." else "Enter the document password to open it.",
            style = MaterialTheme.typography.bodyMedium,
            color = if (wrong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = password, onValueChange = { password = it }, singleLine = true,
            label = { Text("Password") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.widthIn(max = 400.dp).fillMaxWidth(),
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onCancel) { Text("Cancel") }
            Button(onClick = { onSubmit(password) }, enabled = password.isNotEmpty()) { Text("Open") }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "Note: Word documents protected with a password can't be opened. Save an unprotected copy instead.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun GoToPageDialog(total: Int, onGo: (Int) -> Unit, onDismiss: () -> Unit) {
    var value by remember { mutableStateOf("") }
    val number = value.toIntOrNull()
    val valid = number != null && number in 1..total
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Go to page") },
        text = {
            OutlinedTextField(
                value = value, onValueChange = { value = it.filter(Char::isDigit).take(6) },
                label = { Text("Page (1–$total)") }, singleLine = true, isError = value.isNotEmpty() && !valid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        },
        confirmButton = { TextButton(onClick = { onGo(number!! - 1) }, enabled = valid) { Text("Go") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DocumentBookmarksSheet(vm: ReaderViewModel, onDismiss: () -> Unit, onOpen: (ReadingPosition) -> Unit) {
    val bookmarks by vm.bookmarks.collectAsStateWithLifecycle()
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text("Bookmarks", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp))
        Spacer(Modifier.height(8.dp))
        val list = bookmarks.values.sortedWith(compareBy({ it.page }, { it.paragraph }))
        if (list.isEmpty()) {
            Text(
                "No bookmarks in this document yet. Tap a paragraph and choose \"Bookmark paragraph\".",
                modifier = Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn(Modifier.heightIn(max = 480.dp)) {
            itemsIndexed(list, key = { _, b -> b.id }) { _, b ->
                ListItem(
                    headlineContent = { Text(b.snippet, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    overlineContent = { Text("Page ${b.page + 1}") },
                    leadingContent = { Icon(Icons.Rounded.Bookmark, null, tint = MaterialTheme.colorScheme.secondary) },
                    trailingContent = {
                        IconButton(onClick = { vm.deleteBookmark(b.id) }) { Icon(Icons.Rounded.Delete, "Delete bookmark") }
                    },
                    modifier = Modifier.clickable { onOpen(b.position) },
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

