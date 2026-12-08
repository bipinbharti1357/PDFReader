package com.example.pdfreader.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.pdfreader.AppContainer
import com.example.pdfreader.data.db.DocumentEntity
import com.example.pdfreader.ui.components.DocumentRow
import com.example.pdfreader.ui.components.DocumentTypeBadge
import com.example.pdfreader.ui.components.SectionHeader
import com.example.pdfreader.ui.components.appViewModel
import com.example.pdfreader.ui.navigation.AppActions
import com.example.pdfreader.ui.navigation.PickerAll
import com.example.pdfreader.ui.navigation.PickerPdf
import com.example.pdfreader.ui.navigation.PickerWord
import com.example.pdfreader.ui.theme.BrandGradient
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn

class HomeViewModel(container: AppContainer) : ViewModel() {
    val recent = container.documents.observeRecent(6)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun HomeScreen(actions: AppActions) {
    val vm = appViewModel { HomeViewModel(it) }
    val recent by vm.recent.collectAsStateWithLifecycle()
    val docs = recent.orEmpty()
    val continueDoc = docs.firstOrNull { it.progress in 0.001f..0.999f } ?: docs.firstOrNull()

    LazyColumn(
        modifier = Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item {
            Column(Modifier.widthIn(max = 720.dp).padding(horizontal = 16.dp)) {
                Spacer(Modifier.height(12.dp))
                Text("Voice Reader", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "Open a document and let it read to you.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(20.dp))
                HeroCard(actions)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    QuickAction(
                        icon = Icons.Rounded.PictureAsPdf, title = "Open PDF", subtitle = "PDF documents",
                        tint = Color(0xFFE53935), modifier = Modifier.weight(1f),
                    ) { actions.openPicker(PickerPdf) }
                    QuickAction(
                        icon = Icons.Rounded.Description, title = "Open Word", subtitle = "DOC, DOCX, RTF",
                        tint = Color(0xFF2B6DE8), modifier = Modifier.weight(1f),
                    ) { actions.openPicker(PickerWord) }
                }
            }
        }

        if (continueDoc != null) {
            item {
                Column(Modifier.widthIn(max = 720.dp).padding(top = 20.dp)) {
                    SectionHeader("Continue listening")
                    ContinueCard(continueDoc, Modifier.padding(horizontal = 16.dp)) {
                        actions.openReader(continueDoc.id, -1, 0, true)
                    }
                }
            }
        }

        item {
            Column(Modifier.widthIn(max = 720.dp).padding(top = 16.dp)) {
                SectionHeader("Recent documents") {
                    if (docs.isNotEmpty()) TextButton(onClick = actions.openLibrary) { Text("See all") }
                }
            }
        }
        if (recent != null && docs.isEmpty()) {
            item { EmptyRecent(Modifier.widthIn(max = 720.dp)) }
        }
        items(docs, key = { it.id }) { doc ->
            DocumentRow(
                doc = doc,
                onClick = { actions.openReader(doc.id, -1, 0, false) },
                modifier = Modifier.widthIn(max = 720.dp).padding(horizontal = 4.dp).animateItem(),
            )
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun HeroCard(actions: AppActions) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(BrandGradient)
            .padding(20.dp)
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Headphones, null, tint = Color.White) }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Listen to any document", color = Color.White, style = MaterialTheme.typography.titleLarge)
                    Text("PDF, Word and text files", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyMedium)
                }
            }
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = { actions.openPicker(PickerAll) },
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF3949D6)),
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                Text("Browse files", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.width(8.dp))
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null)
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Shield, null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    "Your files stay on this device",
                    color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

@Composable
private fun QuickAction(
    icon: ImageVector, title: String, subtitle: String, tint: Color,
    modifier: Modifier = Modifier, onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = modifier.height(116.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(16.dp)) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(tint.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = tint) }
            Spacer(Modifier.weight(1f))
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ContinueCard(doc: DocumentEntity, modifier: Modifier = Modifier, onResume: () -> Unit) {
    Card(
        onClick = onResume,
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            DocumentTypeBadge(doc.documentType, 52.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(doc.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (doc.pageCount > 0) "Page ${doc.lastPage + 1} of ${doc.pageCount} • ${(doc.progress * 100).toInt()}%" else "Tap to resume",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { doc.progress },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    drawStopIndicator = {},
                )
            }
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier.size(52.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.PlayArrow, "Resume", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(30.dp)) }
        }
    }
}

@Composable
private fun EmptyRecent(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("No documents yet", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(
            "Open a PDF or Word file to start listening. You can also share files to this app or use \"Open with\".",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
