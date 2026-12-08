package com.example.pdfreader.ui.library

import androidx.compose.foundation.layout.statusBars
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.pdfreader.AppContainer
import com.example.pdfreader.data.db.DocumentEntity
import com.example.pdfreader.parser.DocumentType
import com.example.pdfreader.ui.components.DocumentRow
import com.example.pdfreader.ui.components.EmptyState
import com.example.pdfreader.ui.components.appViewModel
import com.example.pdfreader.ui.navigation.AppActions
import com.example.pdfreader.ui.navigation.PickerAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class LibraryFilter(val label: String) { ALL("All"), PDF("PDF"), WORD("Word"), TEXT("Text") }
enum class LibrarySort(val label: String) { RECENT("Recently opened"), NAME("Name"), ADDED("Date added"), PROGRESS("Progress") }

class LibraryViewModel(private val container: AppContainer) : ViewModel() {
    val query = MutableStateFlow("")
    val filter = MutableStateFlow(LibraryFilter.ALL)
    val sort = MutableStateFlow(LibrarySort.RECENT)
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    val documents = combine(container.documents.observeAll(), query, filter, sort) { all, q, f, s ->
        all.asSequence()
            .filter { q.isBlank() || it.name.contains(q.trim(), ignoreCase = true) }
            .filter {
                when (f) {
                    LibraryFilter.ALL -> true
                    LibraryFilter.PDF -> it.documentType == DocumentType.PDF
                    LibraryFilter.WORD -> it.documentType.isWord
                    LibraryFilter.TEXT -> it.documentType == DocumentType.TXT
                }
            }
            .let { seq ->
                when (s) {
                    LibrarySort.RECENT -> seq.sortedByDescending { it.lastOpenedAt }
                    LibrarySort.NAME -> seq.sortedBy { it.name.lowercase() }
                    LibrarySort.ADDED -> seq.sortedByDescending { it.addedAt }
                    LibrarySort.PROGRESS -> seq.sortedByDescending { it.progress }
                }
            }
            .toList()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun delete(doc: DocumentEntity) = viewModelScope.launch {
        if (container.player.state.value.documentId == doc.id) container.player.detach()
        container.documents.delete(doc)
        _messages.send("Removed \"${doc.name}\" from your library")
    }

    fun export(doc: DocumentEntity, target: android.net.Uri) = viewModelScope.launch {
        container.documents.exportText(doc, target)
            .onSuccess { _messages.send("Text exported") }
            .onFailure { _messages.send(it.message ?: "Export failed") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(actions: AppActions) {
    val vm = appViewModel { LibraryViewModel(it) }
    val docs by vm.documents.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val sort by vm.sort.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var confirmDelete by remember { mutableStateOf<DocumentEntity?>(null) }
    var exportDoc by remember { mutableStateOf<DocumentEntity?>(null) }
    var sortMenu by remember { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val d = exportDoc
        if (uri != null && d != null) vm.export(d, uri)
        exportDoc = null
    }

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Library") },
                actions = {
                    IconButton(onClick = { searching = !searching; if (!searching) vm.query.value = "" }) {
                        Icon(if (searching) Icons.Rounded.Close else Icons.Rounded.Search, contentDescription = "Search")
                    }
                    Box {
                        IconButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = "Sort") }
                        DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                            LibrarySort.entries.forEach { s ->
                                DropdownMenuItem(
                                    text = { Text(s.label) },
                                    onClick = { vm.sort.value = s; sortMenu = false },
                                    trailingIcon = if (s == sort) ({ Text("✓") }) else null,
                                )
                            }
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { actions.openPicker(PickerAll) },
                icon = { Icon(Icons.Rounded.Add, null) },
                text = { Text("Import") },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets.statusBars,
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (searching) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { vm.query.value = it },
                    placeholder = { Text("Search documents") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    singleLine = true,
                    shape = CircleShape,
                    modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            Row(
                Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LibraryFilter.entries.forEach { f ->
                    FilterChip(selected = filter == f, onClick = { vm.filter.value = f }, label = { Text(f.label) })
                }
            }
            val list = docs
            when {
                list == null -> Unit
                list.isEmpty() && query.isBlank() && filter == LibraryFilter.ALL -> EmptyState(
                    icon = Icons.Rounded.FolderOpen,
                    title = "Your library is empty",
                    message = "Import PDF or Word documents from your phone. They are read on this device and never uploaded.",
                    actionLabel = "Import a document",
                    onAction = { actions.openPicker(PickerAll) },
                )
                list.isEmpty() -> EmptyState(Icons.Rounded.Search, "No matches", "Try a different search or filter.")
                else -> LazyColumn(
                    modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
                    contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = 96.dp),
                ) {
                    items(list, key = { it.id }) { doc ->
                        var menu by remember { mutableStateOf(false) }
                        DocumentRow(
                            doc = doc,
                            onClick = { actions.openReader(doc.id, -1, 0, false) },
                            modifier = Modifier.animateItem(),
                            trailing = {
                                Box {
                                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More options") }
                                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                        DropdownMenuItem(
                                            text = { Text("Listen") },
                                            leadingIcon = { Icon(Icons.Rounded.Headphones, null) },
                                            onClick = { menu = false; actions.openReader(doc.id, -1, 0, true) },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Export text") },
                                            leadingIcon = { Icon(Icons.Rounded.FileDownload, null) },
                                            onClick = {
                                                menu = false; exportDoc = doc
                                                exportLauncher.launch(doc.name.substringBeforeLast('.') + ".txt")
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Remove") },
                                            leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                                            onClick = { menu = false; confirmDelete = doc },
                                        )
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    confirmDelete?.let { doc ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Remove document?") },
            text = { Text("\"${doc.name}\" and its bookmarks will be removed from the app. The original file on your device is not deleted.") },
            confirmButton = {
                TextButton(onClick = { vm.delete(doc); confirmDelete = null }) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}
