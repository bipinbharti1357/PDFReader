package com.example.pdfreader.ui.bookmarks

import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.pdfreader.AppContainer
import com.example.pdfreader.data.db.BookmarkWithDocument
import com.example.pdfreader.parser.DocumentType
import com.example.pdfreader.ui.components.EmptyState
import com.example.pdfreader.ui.components.SectionHeader
import com.example.pdfreader.ui.components.appViewModel
import com.example.pdfreader.ui.components.icon
import com.example.pdfreader.ui.components.tint
import com.example.pdfreader.ui.navigation.AppActions
import com.example.pdfreader.util.formatRelative
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class BookmarksViewModel(private val container: AppContainer) : ViewModel() {
    /** Bookmarks grouped by document name, most recent first. */
    val grouped = container.documents.observeAllBookmarks()
        .map { list -> list.groupBy { it.bookmark.documentId }.values.toList() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun delete(id: Long) = viewModelScope.launch { container.documents.deleteBookmark(id) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookmarksScreen(actions: AppActions) {
    val vm = appViewModel { BookmarksViewModel(it) }
    val groups by vm.grouped.collectAsStateWithLifecycle()

    Scaffold(
        topBar = { TopAppBar(title = { Text("Bookmarks") }) },
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets.statusBars,
    ) { padding ->
        val list = groups ?: return@Scaffold
        if (list.isEmpty()) {
            EmptyState(
                icon = Icons.Rounded.Bookmarks,
                title = "No bookmarks yet",
                message = "While reading, tap the bookmark icon or long-press a paragraph to save your place.",
                modifier = Modifier.padding(padding),
            )
            return@Scaffold
        }
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            list.forEach { group ->
                val first = group.first()
                item(key = "h${first.bookmark.documentId}") {
                    SectionHeader(first.documentName, Modifier.widthIn(max = 720.dp))
                }
                items(group, key = { it.bookmark.id }) { item ->
                    BookmarkCard(
                        item = item,
                        onOpen = { actions.openReader(item.bookmark.documentId, item.bookmark.page, item.bookmark.paragraph, false) },
                        onListen = { actions.openReader(item.bookmark.documentId, item.bookmark.page, item.bookmark.paragraph, true) },
                        onDelete = { vm.delete(item.bookmark.id) },
                        modifier = Modifier.widthIn(max = 720.dp).animateItem(),
                    )
                }
            }
        }
    }
}

@Composable
private fun BookmarkCard(
    item: BookmarkWithDocument,
    onOpen: () -> Unit,
    onListen: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val type = DocumentType.fromName(item.documentType) ?: DocumentType.TXT
    Card(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp).clickable(onClick = onOpen),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Bookmark, null, tint = type.tint())
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(type.icon(), null, Modifier.padding(end = 4.dp).width(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        "Page ${item.bookmark.page + 1} • ${formatRelative(item.bookmark.createdAt)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(item.bookmark.snippet, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onListen) { Icon(Icons.Rounded.PlayArrow, "Listen from here") }
            IconButton(onClick = onDelete) { Icon(Icons.Rounded.Delete, "Delete bookmark") }
        }
    }
}
