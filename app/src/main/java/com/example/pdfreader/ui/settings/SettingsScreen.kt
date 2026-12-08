package com.example.pdfreader.ui.settings

import androidx.compose.foundation.layout.statusBars
import android.content.Intent
import android.os.Build
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Female
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Male
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.pdfreader.AppContainer
import com.example.pdfreader.BuildConfig
import com.example.pdfreader.data.settings.AppSettings
import com.example.pdfreader.data.settings.HighlightMode
import com.example.pdfreader.data.settings.ThemeMode
import com.example.pdfreader.tts.EngineStatus
import com.example.pdfreader.tts.VoiceGender
import com.example.pdfreader.tts.VoiceInfo
import com.example.pdfreader.ui.components.appViewModel
import com.example.pdfreader.util.formatRate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale

class SettingsViewModel(private val container: AppContainer) : ViewModel() {
    private val repo = container.settings
    private val engine = container.tts

    val settings: StateFlow<AppSettings?> = repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val engineStatus = engine.status

    private val _languages = MutableStateFlow<List<Locale>>(emptyList())
    val languages = _languages.asStateFlow()
    private val _voices = MutableStateFlow<List<VoiceInfo>>(emptyList())
    val voices = _voices.asStateFlow()

    init {
        engine.ensureInitialized { refreshVoices() }
    }

    fun refreshVoices() {
        _languages.value = engine.availableLanguages()
        _voices.value = engine.voices()
    }

    fun setTheme(v: ThemeMode) = launch { repo.setThemeMode(v) }
    fun setDynamic(v: Boolean) = launch { repo.setDynamicColor(v) }
    fun setRate(v: Float) = launch { repo.setSpeechRate(v) }
    fun setPitch(v: Float) = launch { repo.setPitch(v) }
    fun setLanguage(tag: String) = launch { repo.setLanguage(tag) }
    fun setVoice(name: String) = launch { repo.setVoice(name) }
    fun setAutoContinue(v: Boolean) = launch { repo.setAutoContinue(v) }
    fun setAutoPlay(v: Boolean) = launch { repo.setAutoPlayOnOpen(v) }
    fun setHighlight(v: HighlightMode) = launch { repo.setHighlightMode(v) }
    fun setKeepScreenOn(v: Boolean) = launch { repo.setKeepScreenOn(v) }
    fun setTextScale(v: Float) = launch { repo.setTextScale(v) }

    /** Speaks a short sample with the given voice (or the current settings). */
    fun preview(voiceName: String? = null) {
        val s = settings.value ?: return
        if (container.player.state.value.isPlaying) container.player.pause()
        engine.ensureInitialized {
            engine.applyLanguageAndVoice(s.languageTag, voiceName ?: s.voiceName)
            engine.setRate(s.speechRate)
            engine.setPitch(s.pitch)
            val lang = (if (s.languageTag.isBlank()) Locale.getDefault() else Locale.forLanguageTag(s.languageTag))
            engine.speak(sampleText(lang), "preview", flush = true)
        }
    }

    private fun sampleText(locale: Locale) = when (locale.language) {
        "es" -> "Hola. Así es como sonará la lectura de tus documentos."
        "fr" -> "Bonjour. Voici comment vos documents seront lus."
        "de" -> "Hallo. So werden Ihre Dokumente vorgelesen."
        "it" -> "Ciao. Ecco come verranno letti i tuoi documenti."
        "pt" -> "Olá. É assim que seus documentos serão lidos."
        "hi" -> "नमस्ते। आपके दस्तावेज़ इस आवाज़ में पढ़े जाएंगे।"
        else -> "Hello. This is how your documents will sound when read aloud."
    }

    private fun launch(block: suspend () -> Unit) = viewModelScope.launch { block() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen() {
    val vm = appViewModel { SettingsViewModel(it) }
    val settingsState by vm.settings.collectAsStateWithLifecycle()
    val languages by vm.languages.collectAsStateWithLifecycle()
    val voices by vm.voices.collectAsStateWithLifecycle()
    val engineStatus by vm.engineStatus.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var languageDialog by remember { mutableStateOf(false) }
    var voiceDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Settings") }) },
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets.statusBars,
    ) { padding ->
        val s = settingsState ?: return@Scaffold
        val selectedLocale = if (s.languageTag.isBlank()) Locale.getDefault() else Locale.forLanguageTag(s.languageTag)
        val languageVoices = voices.filter { it.locale.language == selectedLocale.language && !it.notInstalled }

        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 720.dp).padding(horizontal = 16.dp)) {
                SettingsGroup("Voice", Icons.Rounded.RecordVoiceOver) {
                    if (engineStatus == EngineStatus.ERROR) {
                        Text(
                            "No text-to-speech engine is available. Install \"Speech Services by Google\" or another TTS engine.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                    ClickRow(
                        icon = Icons.Rounded.Language,
                        title = "Language",
                        value = if (s.languageTag.isBlank()) "Device default (${Locale.getDefault().displayName})" else selectedLocale.displayName,
                    ) { vm.refreshVoices(); languageDialog = true }
                    ClickRow(
                        icon = Icons.Rounded.GraphicEq,
                        title = "Voice",
                        value = s.voiceName.ifBlank { "Default for language" }.let { name ->
                            val v = voices.firstOrNull { it.name == name }
                            if (v != null) voiceLabel(v, languageVoices) else name
                        },
                    ) { vm.refreshVoices(); voiceDialog = true }
                    SliderRow(
                        title = "Speed", valueLabel = formatRate(s.speechRate),
                        value = s.speechRate, range = 0.5f..2.0f, steps = 14, onChange = vm::setRate,
                    )
                    SliderRow(
                        title = "Pitch", valueLabel = String.format(Locale.US, "%.1f", s.pitch),
                        value = s.pitch, range = 0.5f..2.0f, steps = 14, onChange = vm::setPitch,
                    )
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { vm.preview() }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.VolumeUp, null); Spacer(Modifier.width(6.dp)); Text("Test voice")
                        }
                        FilledTonalButton(
                            onClick = {
                                runCatching { context.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                                    .recoverCatching { context.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Rounded.Download, null); Spacer(Modifier.width(6.dp)); Text("Get voices")
                        }
                    }
                    ClickRow(icon = Icons.Rounded.Tune, title = "System text-to-speech settings", value = "Choose the speech engine") {
                        runCatching { context.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }
                }

                SettingsGroup("Reading", Icons.Rounded.Tune) {
                    SwitchRow("Continue to next page automatically", "Keep reading when a page ends", s.autoContinue, vm::setAutoContinue)
                    SwitchRow("Resume automatically", "Start reading where you stopped when opening a document", s.autoPlayOnOpen, vm::setAutoPlay)
                    SwitchRow("Keep screen on while reading", null, s.keepScreenOn, vm::setKeepScreenOn)
                    Text("Highlight", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp, top = 8.dp))
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(16.dp, 8.dp)) {
                        HighlightMode.entries.forEachIndexed { i, mode ->
                            SegmentedButton(
                                selected = s.highlightMode == mode,
                                onClick = { vm.setHighlight(mode) },
                                shape = SegmentedButtonDefaults.itemShape(i, HighlightMode.entries.size),
                            ) { Text(if (mode == HighlightMode.SENTENCE) "Sentence" else "Paragraph") }
                        }
                    }
                    SliderRow(
                        title = "Text size", valueLabel = "${(s.textScale * 100).toInt()}%",
                        value = s.textScale, range = 0.8f..1.8f, steps = 9, onChange = vm::setTextScale,
                    )
                }

                SettingsGroup("Appearance", Icons.Rounded.Palette) {
                    Text("Theme", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp, top = 8.dp))
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(16.dp, 8.dp)) {
                        ThemeMode.entries.forEachIndexed { i, mode ->
                            SegmentedButton(
                                selected = s.themeMode == mode,
                                onClick = { vm.setTheme(mode) },
                                shape = SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size),
                            ) { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) }
                        }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        SwitchRow("Use wallpaper colors", "Material You dynamic color", s.dynamicColor, vm::setDynamic)
                    }
                }

                SettingsGroup("Privacy", Icons.Rounded.Shield) {
                    Text(
                        "Documents are opened and read entirely on this device. Text is never uploaded. " +
                            "Speech uses the voices installed on your phone; voices marked \"online\" may use your speech engine's servers, so offline voices are listed first. " +
                            "Translation downloads a language model once, then translates on the device.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
                Text(
                    "Voice Document Reader ${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 24.dp),
                )
            }
        }

        if (languageDialog) {
            LanguageDialog(
                languages = languages,
                selected = s.languageTag,
                onSelect = { vm.setLanguage(it); languageDialog = false },
                onDismiss = { languageDialog = false },
            )
        }
        if (voiceDialog) {
            VoiceDialog(
                voices = languageVoices,
                selected = s.voiceName,
                onPreview = vm::preview,
                onSelect = { vm.setVoice(it); voiceDialog = false },
                onDismiss = { voiceDialog = false },
            )
        }
    }
}

private fun voiceLabel(v: VoiceInfo, all: List<VoiceInfo>): String {
    val index = all.indexOf(v).takeIf { it >= 0 }?.plus(1)
    val region = v.locale.displayCountry.takeIf { it.isNotBlank() }
    val gender = when (v.gender) { VoiceGender.FEMALE -> "Female"; VoiceGender.MALE -> "Male"; null -> null }
    return listOfNotNull(gender ?: index?.let { "Voice $it" }, region, if (v.requiresNetwork) "online" else null).joinToString(" · ")
}

@Composable
private fun SettingsGroup(title: String, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    Row(Modifier.padding(top = 20.dp, bottom = 8.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(vertical = 4.dp), content = content)
    }
}

@Composable
private fun ClickRow(icon: ImageVector?, title: String, value: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (value != null) Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Slider that updates its label live and persists the value when the drag ends. */
@Composable
fun SliderRow(
    title: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    labelFor: ((Float) -> String)? = null,
) {
    var dragging by remember { mutableStateOf(false) }
    var local by remember { mutableFloatStateOf(value) }
    val shown = if (dragging) local else value
    Column(modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(
                if (dragging) labelFor?.invoke(local) ?: valueLabelFor(title, local, valueLabel) else valueLabel,
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = shown,
            onValueChange = { dragging = true; local = it },
            onValueChangeFinished = { dragging = false; onChange(local) },
            valueRange = range,
            steps = steps,
        )
    }
}

private fun valueLabelFor(title: String, v: Float, fallback: String): String = when (title) {
    "Speed" -> formatRate(v)
    "Pitch" -> String.format(Locale.US, "%.1f", v)
    "Text size" -> "${(v * 100).toInt()}%"
    else -> fallback
}

@Composable
private fun LanguageDialog(languages: List<Locale>, selected: String, onSelect: (String) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val filtered = languages.filter { query.isBlank() || it.displayName.contains(query, ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Reading language") },
        text = {
            Column {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    leadingIcon = { Icon(Icons.Rounded.Search, null) }, placeholder = { Text("Search") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    item {
                        RadioRow("Device default", selected.isBlank()) { onSelect("") }
                    }
                    if (languages.isEmpty()) {
                        item { Text("Loading languages…", Modifier.padding(16.dp)) }
                    }
                    items(filtered, key = { it.toLanguageTag() }) { locale ->
                        RadioRow(locale.displayName, selected == locale.toLanguageTag()) { onSelect(locale.toLanguageTag()) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun VoiceDialog(
    voices: List<VoiceInfo>,
    selected: String,
    onPreview: (String) -> Unit,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var genderFilter by remember { mutableStateOf<VoiceGender?>(null) }
    val hasGender = voices.any { it.gender != null }
    val shown = voices.filter { genderFilter == null || it.gender == genderFilter }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Voice") },
        text = {
            Column {
                if (hasGender) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = genderFilter == null, onClick = { genderFilter = null }, label = { Text("All") })
                        FilterChip(
                            selected = genderFilter == VoiceGender.FEMALE, onClick = { genderFilter = VoiceGender.FEMALE },
                            label = { Text("Female") }, leadingIcon = { Icon(Icons.Rounded.Female, null, Modifier.size(18.dp)) },
                        )
                        FilterChip(
                            selected = genderFilter == VoiceGender.MALE, onClick = { genderFilter = VoiceGender.MALE },
                            label = { Text("Male") }, leadingIcon = { Icon(Icons.Rounded.Male, null, Modifier.size(18.dp)) },
                        )
                    }
                } else if (voices.isNotEmpty()) {
                    Text(
                        "Your speech engine doesn't label voices as male or female. Use the play button to hear each one.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    item { RadioRow("Default for language", selected.isBlank()) { onSelect("") } }
                    if (voices.isEmpty()) {
                        item {
                            Text(
                                "No installed voices for this language. Tap \"Get voices\" in Settings to download one.",
                                Modifier.padding(16.dp),
                            )
                        }
                    }
                    items(shown, key = { it.name }) { v ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                RadioRow(voiceLabel(v, voices), selected == v.name) { onSelect(v.name) }
                            }
                            if (v.requiresNetwork) Icon(Icons.Rounded.CloudQueue, "Requires internet", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            IconButton(onClick = { onPreview(v.name) }) { Icon(Icons.AutoMirrored.Rounded.VolumeUp, "Preview") }
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

