package com.example.pdfreader.ui.player

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.NavigateBefore
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.pdfreader.AppContainer
import com.example.pdfreader.tts.PlayerState
import com.example.pdfreader.tts.ReadingPlayer
import com.example.pdfreader.ui.components.EmptyState
import com.example.pdfreader.ui.components.appViewModel
import com.example.pdfreader.ui.navigation.AppActions
import com.example.pdfreader.ui.settings.SliderRow
import com.example.pdfreader.ui.theme.BrandGradient
import com.example.pdfreader.util.formatRate
import com.example.pdfreader.util.formatRemaining
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale

class PlayerViewModel(private val container: AppContainer) : ViewModel() {
    val player: ReadingPlayer = container.player
    val state = player.state
    val settings = container.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    fun setRate(v: Float) = viewModelScope.launch { container.settings.setSpeechRate(v) }
    fun setPitch(v: Float) = viewModelScope.launch { container.settings.setPitch(v) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(actions: AppActions) {
    val vm = appViewModel { PlayerViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var sleepDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Now reading") },
                navigationIcon = { IconButton(onClick = actions.back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
                actions = {
                    state.documentId?.let { id ->
                        IconButton(onClick = { actions.openReader(id, state.position.page, state.position.paragraph, false) }) {
                            Icon(Icons.AutoMirrored.Rounded.MenuBook, "Open document")
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (state.documentId == null) {
            EmptyState(
                icon = Icons.Rounded.Headphones,
                title = "Nothing is playing",
                message = "Open a document and press play to start listening.",
                actionLabel = "Go to library",
                onAction = actions.openLibrary,
                modifier = Modifier.padding(padding),
            )
            return@Scaffold
        }
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 600.dp).padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Artwork(state.isPlaying)
                Spacer(Modifier.height(20.dp))
                Text(state.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                Text(
                    "Page ${state.position.page + 1} of ${state.totalPages.coerceAtLeast(1)} • Paragraph ${state.position.paragraph + 1}",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                Card(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Box(Modifier.padding(16.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (state.waitingForText) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(10.dp)); Text("Preparing the next page…")
                            }
                        } else {
                            Text(
                                state.currentSentence.ifBlank { "Press play to start reading." },
                                style = MaterialTheme.typography.bodyLarge, maxLines = 6, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                PageSlider(state) { vm.player.goToPage(it) }
                TransportControls(state, vm.player, big = true)
                Spacer(Modifier.height(8.dp))
                SecondaryControls(state, vm.player, onSleep = { sleepDialog = true })
                Spacer(Modifier.height(8.dp))
                settings?.let { s ->
                    SliderRow(
                        title = "Speed", valueLabel = formatRate(s.speechRate), value = s.speechRate,
                        range = 0.5f..2.0f, steps = 14, onChange = { vm.setRate(it) }, modifier = Modifier.fillMaxWidth(),
                    )
                    SliderRow(
                        title = "Pitch", valueLabel = String.format(Locale.US, "%.1f", s.pitch), value = s.pitch,
                        range = 0.5f..2.0f, steps = 14, onChange = { vm.setPitch(it) }, modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (sleepDialog) SleepTimerDialog(state, vm.player) { sleepDialog = false }
}

@Composable
private fun Artwork(playing: Boolean) {
    Box(
        Modifier.padding(top = 8.dp).size(200.dp).clip(RoundedCornerShape(40.dp)).background(BrandGradient),
        contentAlignment = Alignment.Center,
    ) {
        Equalizer(playing, barWidth = 14.dp, maxHeight = 90.dp)
    }
}

/** Animated bars that move while speech is playing. */
@Composable
fun Equalizer(playing: Boolean, barWidth: Dp, maxHeight: Dp, color: Color = Color.White) {
    val transition = rememberInfiniteTransition(label = "eq")
    val durations = listOf(520, 380, 610, 450, 560)
    Row(horizontalArrangement = Arrangement.spacedBy(barWidth / 2), verticalAlignment = Alignment.CenterVertically) {
        durations.forEachIndexed { i, d ->
            val anim by transition.animateFloat(
                initialValue = 0.25f, targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(d), RepeatMode.Reverse), label = "bar$i",
            )
            val fraction = if (playing) anim else 0.2f + 0.1f * (i % 3)
            Box(
                Modifier.width(barWidth).height(maxHeight * fraction).clip(CircleShape).background(color.copy(alpha = 0.9f))
            )
        }
    }
}

@Composable
fun PageSlider(state: PlayerState, onPage: (Int) -> Unit) {
    val total = state.totalPages.coerceAtLeast(1)
    var dragging by remember { mutableStateOf(false) }
    var local by remember { mutableFloatStateOf(0f) }
    val value = if (dragging) local else state.position.page.toFloat()
    Column(Modifier.fillMaxWidth()) {
        Slider(
            value = value.coerceIn(0f, (total - 1).toFloat().coerceAtLeast(0f)),
            onValueChange = { dragging = true; local = it },
            onValueChangeFinished = { dragging = false; onPage(local.toInt()) },
            valueRange = 0f..(total - 1).toFloat().coerceAtLeast(1f),
            enabled = total > 1,
        )
        Row {
            Text("Page ${value.toInt() + 1}", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            Text("$total", style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
fun TransportControls(state: PlayerState, player: ReadingPlayer, big: Boolean, modifier: Modifier = Modifier) {
    val main = if (big) 76.dp else 60.dp
    val side = if (big) 52.dp else 44.dp
    Row(
        modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = player::previousPage, modifier = Modifier.size(side)) {
            Icon(Icons.AutoMirrored.Rounded.NavigateBefore, "Previous page", Modifier.size(32.dp))
        }
        FilledTonalIconButton(onClick = player::previousParagraph, modifier = Modifier.size(side)) {
            Icon(Icons.Rounded.SkipPrevious, "Previous paragraph")
        }
        FilledIconButton(
            onClick = player::togglePlayPause,
            modifier = Modifier.size(main),
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary),
        ) {
            Icon(
                if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (state.isPlaying) "Pause" else "Play",
                modifier = Modifier.size(main * 0.5f),
            )
        }
        FilledTonalIconButton(onClick = player::nextParagraph, modifier = Modifier.size(side)) {
            Icon(Icons.Rounded.SkipNext, "Next paragraph")
        }
        IconButton(onClick = player::nextPage, modifier = Modifier.size(side)) {
            Icon(Icons.AutoMirrored.Rounded.NavigateNext, "Next page", Modifier.size(32.dp))
        }
    }
}

@Composable
private fun SecondaryControls(state: PlayerState, player: ReadingPlayer, onSleep: () -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.sleepTimerEndsAt) {
        while (state.sleepTimerEndsAt != null) { now = System.currentTimeMillis(); delay(1000) }
    }
    val sleepLabel = when {
        state.sleepAtPageEnd -> "End of page"
        state.sleepTimerEndsAt != null -> formatRemaining(state.sleepTimerEndsAt - now)
        else -> "Sleep"
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        LabeledAction(Icons.Rounded.Stop, "Stop", onClick = player::stop)
        LabeledAction(Icons.Rounded.Replay, "Repeat", onClick = player::repeatParagraph)
        LabeledAction(
            Icons.Rounded.Bedtime, sleepLabel, onClick = onSleep,
            active = state.sleepAtPageEnd || state.sleepTimerEndsAt != null,
        )
    }
}

@Composable
private fun LabeledAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        Text(label, style = MaterialTheme.typography.labelMedium, color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SleepTimerDialog(state: PlayerState, player: ReadingPlayer, onDismiss: () -> Unit) {
    val options = listOf(5, 10, 15, 30, 45, 60, 90)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sleep timer") },
        text = {
            Column {
                options.forEach { minutes ->
                    TextButton(onClick = { player.setSleepTimer(minutes); onDismiss() }, modifier = Modifier.fillMaxWidth()) {
                        Text("$minutes minutes", modifier = Modifier.fillMaxWidth())
                    }
                }
                TextButton(onClick = { player.setSleepAtEndOfPage(); onDismiss() }, modifier = Modifier.fillMaxWidth()) {
                    Text("End of current page", modifier = Modifier.fillMaxWidth())
                }
                if (state.sleepTimerEndsAt != null || state.sleepAtPageEnd) {
                    TextButton(onClick = { player.cancelSleepTimer(); onDismiss() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Turn off timer", color = MaterialTheme.colorScheme.error, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
