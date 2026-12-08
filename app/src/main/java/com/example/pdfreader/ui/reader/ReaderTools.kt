package com.example.pdfreader.ui.reader

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.pdfreader.parser.ReadingPosition
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolsSheet(
    vm: ReaderViewModel,
    onDismiss: () -> Unit,
    onJump: (ReadingPosition) -> Unit,
    onListen: (ReadingPosition) -> Unit,
) {
    val tool by vm.tool.collectAsStateWithLifecycle()
    var tab by remember { mutableIntStateOf(0) }
    var question by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        PrimaryTabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0; vm.resetTool() }, text = { Text("Summary") })
            Tab(selected = tab == 1, onClick = { tab = 1; vm.resetTool() }, text = { Text("Ask a question") })
        }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
            PrivacyNote("Runs on your device by finding the key sentences in the text. No internet or AI service is used.")
            Spacer(Modifier.height(12.dp))
            if (tab == 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { vm.summarize(false) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("This page") }
                    FilledTonalButton(onClick = { vm.summarize(true) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Whole document") }
                }
            } else {
                OutlinedTextField(
                    value = question,
                    onValueChange = { question = it },
                    placeholder = { Text("e.g. What is the deadline?") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { if (question.isNotBlank()) vm.ask(question) }),
                    trailingIcon = {
                        IconButton(onClick = { vm.ask(question) }, enabled = question.isNotBlank()) {
                            Icon(Icons.AutoMirrored.Rounded.Send, "Ask")
                        }
                    },
                )
            }
            Spacer(Modifier.height(12.dp))
            ToolResult(tool, onJump, onListen)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ToolResult(tool: ToolState, onJump: (ReadingPosition) -> Unit, onListen: (ReadingPosition) -> Unit) {
    when (tool) {
        ToolState.Idle -> Unit
        is ToolState.Working -> WorkingRow(tool.label)
        is ToolState.Error -> Text(tool.message, color = MaterialTheme.colorScheme.error)
        is ToolState.Summary -> {
            Text("Key points — ${tool.scope}", style = MaterialTheme.typography.titleMedium)
            if (tool.partial) {
                Text("Some pages are still loading; the summary covers the pages loaded so far.", style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(Modifier.heightIn(max = 460.dp)) {
                items(tool.sentences) { s ->
                    Row(Modifier.fillMaxWidth().clickable { onJump(s.position) }.padding(vertical = 6.dp)) {
                        Text("•", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(end = 8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.text, style = MaterialTheme.typography.bodyLarge)
                            Text("Page ${s.position.page + 1}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
        is ToolState.Answers -> {
            if (tool.answers.isEmpty()) {
                Text("No matching passages found. Try different keywords.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text("Most relevant passages", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(tool.answers) { a ->
                        Card(
                            onClick = { onJump(a.position) },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        ) {
                            Column(Modifier.padding(14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Page ${a.position.page + 1}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                                    IconButton(onClick = { onListen(a.position) }, modifier = Modifier.size(36.dp)) {
                                        Icon(Icons.Rounded.PlayArrow, "Listen from here")
                                    }
                                }
                                Text(a.bestSentence, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                                if (a.paragraph != a.bestSentence) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(a.paragraph, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
        is ToolState.Translation -> Unit // shown by TranslateSheet
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TranslateSheet(vm: ReaderViewModel, initialTarget: String, onDismiss: () -> Unit) {
    val tool by vm.tool.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val languages = remember { vm.translationLanguages }
    var target by remember { mutableStateOf(initialTarget) }
    var menu by remember { mutableStateOf(false) }
    val targetName = Locale.forLanguageTag(target).getDisplayName(Locale.getDefault()).replaceFirstChar(Char::titlecase)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            Text("Translate page", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            PrivacyNote("Translation runs on your device. A language model (about 30 MB) is downloaded once per language; your text is never sent.")
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    OutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("To: $targetName") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.heightIn(max = 400.dp)) {
                        languages.forEach { (tag, name) ->
                            DropdownMenuItem(text = { Text(name) }, onClick = { target = tag; menu = false })
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(onClick = { vm.translatePage(target) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Translate") }
            }
            Spacer(Modifier.height(12.dp))
            when (val t = tool) {
                is ToolState.Working -> WorkingRow(t.label)
                is ToolState.Error -> Text(t.message, color = MaterialTheme.colorScheme.error)
                is ToolState.Translation -> {
                    val text = t.paragraphs.joinToString("\n\n")
                    Row {
                        Text("Page ${t.page + 1}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                        IconButton(onClick = { copyToClipboard(context, text) }) { Icon(Icons.Rounded.ContentCopy, "Copy") }
                        IconButton(onClick = { share(context, text) }) { Icon(Icons.Rounded.Share, "Share") }
                    }
                    LazyColumn(Modifier.heightIn(max = 460.dp)) {
                        itemsIndexed(t.paragraphs) { _, p ->
                            Text(p, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 6.dp))
                        }
                    }
                }
                else -> Unit
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun WorkingRow(label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 12.dp)) {
        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(12.dp))
        Text(label)
    }
}

@Composable
private fun PrivacyNote(text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(Icons.Rounded.Shield, null, Modifier.size(16.dp).padding(top = 2.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun share(context: Context, text: String) {
    context.startActivity(
        Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}
