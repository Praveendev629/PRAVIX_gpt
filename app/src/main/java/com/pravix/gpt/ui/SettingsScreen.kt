package com.pravix.gpt.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pravix.gpt.ChatViewModel
import com.pravix.gpt.data.AppSettings
import com.pravix.gpt.ui.theme.PravixTextDim
import com.pravix.gpt.ui.theme.ThemePresets
import com.pravix.gpt.ui.theme.resolveThemeColors
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    vm: ChatViewModel,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit
) {
    val settings by vm.settings.collectAsState()

    var systemPrompt by remember(settings.systemPrompt) { mutableStateOf(settings.systemPrompt) }
    var temperature by remember(settings.temperature) { mutableFloatStateOf(settings.temperature) }
    var topP by remember(settings.topP) { mutableFloatStateOf(settings.topP) }
    var topK by remember(settings.topK) { mutableIntStateOf(settings.topK) }
    var repeatPenalty by remember(settings.repeatPenalty) { mutableFloatStateOf(settings.repeatPenalty) }
    var maxTokens by remember(settings.maxTokens) { mutableIntStateOf(settings.maxTokens) }
    var ctxLen by remember(settings.ctxLen) { mutableIntStateOf(settings.ctxLen) }
    var threads by remember(settings.threads) { mutableIntStateOf(settings.threads) }
    // Theme applies immediately (no Apply needed); these mirror persisted settings.
    var themePreset by remember(settings.themePreset) { mutableStateOf(settings.themePreset) }
    var customPrimary by remember(settings.customPrimary) { mutableLongStateOf(settings.customPrimary) }
    var customSecondary by remember(settings.customSecondary) { mutableLongStateOf(settings.customSecondary) }
    var customBackground by remember(settings.customBackground) { mutableLongStateOf(settings.customBackground) }
    var glassAlpha by remember(settings.glassAlpha) { mutableFloatStateOf(settings.glassAlpha) }
    var glassEnabled by remember(settings.glassEnabled) { mutableStateOf(settings.glassEnabled) }
    var userNameText by remember(settings.userName) { mutableStateOf(settings.userName) }

    val dirty = systemPrompt.trim() != settings.systemPrompt ||
        temperature != settings.temperature ||
        topP != settings.topP ||
        topK != settings.topK ||
        repeatPenalty != settings.repeatPenalty ||
        maxTokens != settings.maxTokens ||
        ctxLen != settings.ctxLen ||
        threads != settings.threads

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Settings", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent
                )
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item {
                Column {
                    SectionTitle("App theme")
                    Text(
                        "Glass presets — or tune your own colours below. Theme changes apply instantly.",
                        style = MaterialTheme.typography.bodySmall,
                        color = PravixTextDim
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemePresets.forEach { preset ->
                            Box(Modifier.weight(1f)) {
                                PresetSwatch(
                                    colors = listOf(preset.primary, preset.secondary),
                                    label = preset.label,
                                    selected = themePreset == preset.id
                                ) {
                                    themePreset = preset.id
                                    vm.applySettings { it.copy(themePreset = preset.id) }
                                }
                            }
                        }
                        Box(Modifier.weight(1f)) {
                            PresetSwatch(
                                colors = listOf(Color(customPrimary), Color(customSecondary)),
                                label = "Custom",
                                selected = themePreset == "custom"
                            ) {
                                themePreset = "custom"
                                vm.applySettings { it.copy(themePreset = "custom") }
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    val previewColors = resolveThemeColors(settings)
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Box(
                            Modifier
                                .background(
                                    previewColors.first,
                                    RoundedCornerShape(24.dp, 24.dp, 24.dp, 8.dp)
                                )
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Text("Hi! 👋", color = Color.White, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Box(
                        Modifier
                            .fillMaxWidth(0.88f)
                            .background(
                                MaterialTheme.colorScheme.surface,
                                RoundedCornerShape(24.dp, 24.dp, 8.dp, 24.dp)
                            )
                            .border(
                                1.dp, MaterialTheme.colorScheme.outline,
                                RoundedCornerShape(24.dp, 24.dp, 8.dp, 24.dp)
                            )
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(
                            "Hello! 😊 This is your glass preview.",
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
            }

            item {
                ColorEditor(
                    title = "Accent colour",
                    argb = customPrimary,
                    onLocal = { customPrimary = it; themePreset = "custom" },
                    onApply = { v ->
                        vm.applySettings { s -> s.copy(themePreset = "custom", customPrimary = v) }
                    }
                )
            }
            item {
                ColorEditor(
                    title = "Secondary colour",
                    argb = customSecondary,
                    onLocal = { customSecondary = it; themePreset = "custom" },
                    onApply = { v ->
                        vm.applySettings { s -> s.copy(themePreset = "custom", customSecondary = v) }
                    }
                )
            }
            item {
                ColorEditor(
                    title = "Background colour",
                    argb = customBackground,
                    onLocal = { customBackground = it; themePreset = "custom" },
                    onApply = { v ->
                        vm.applySettings { s -> s.copy(themePreset = "custom", customBackground = v) }
                    }
                )
            }
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 14.dp, bottom = 6.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Glass effect",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            "Frosted translucent surfaces. Off = solid purple/black colours.",
                            style = MaterialTheme.typography.bodySmall,
                            color = PravixTextDim
                        )
                    }
                    Switch(
                        checked = glassEnabled,
                        onCheckedChange = { on ->
                            glassEnabled = on
                            vm.applySettings { s -> s.copy(glassEnabled = on) }
                        }
                    )
                }
                SectionTitle("Glass opacity · ${(glassAlpha * 100).toInt()}%")
                Slider(
                    value = glassAlpha,
                    onValueChange = { glassAlpha = it },
                    onValueChangeFinished = {
                        vm.applySettings { s -> s.copy(glassAlpha = glassAlpha) }
                    },
                    valueRange = 0.05f..0.45f,
                    enabled = glassEnabled
                )
                Text(
                    "How frosted the glass cards and chat bubbles look. Higher = more see-through.",
                    style = MaterialTheme.typography.bodySmall,
                    color = PravixTextDim
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(top = 14.dp)
                )
            }

            item {
                val tts = rememberTtsManager()
                var voices by remember { mutableStateOf(tts.voices()) }
                var expanded by remember { mutableStateOf(false) }
                var ttsRate by remember(settings.ttsRate) { mutableFloatStateOf(settings.ttsRate) }
                LaunchedEffect(Unit) {
                    while (voices.isEmpty()) {
                        delay(600)
                        voices = tts.voices()
                    }
                }
                LaunchedEffect(settings.ttsRate, settings.ttsVoiceName) {
                    tts.configure(settings.ttsRate, settings.ttsVoiceName)
                }
                Column {
                    SectionTitle("Voice — text to speech")
                    Text(
                        "Pick a natural voice installed on your phone (Google en-US voices sound human). " +
                            "The 🔊 Listen button on replies uses this voice.",
                        style = MaterialTheme.typography.bodySmall,
                        color = PravixTextDim
                    )
                    Spacer(Modifier.height(10.dp))
                    val selectedVoice = voices.firstOrNull { it.name == settings.ttsVoiceName }
                    Box {
                        OutlinedTextField(
                            value = selectedVoice?.name
                                ?: if (settings.ttsVoiceName.isBlank()) "Default voice"
                                else settings.ttsVoiceName,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Speaking voice") },
                            trailingIcon = {
                                IconButton(onClick = { expanded = true }) {
                                    Icon(Icons.Default.ArrowDropDown, contentDescription = "Choose voice")
                                }
                            },
                            modifier = Modifier.fillMaxWidth().clickable { expanded = true },
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline
                            )
                        )
                        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            if (voices.isEmpty()) {
                                DropdownMenuItem(
                                    text = { Text("Loading voices…") },
                                    onClick = { expanded = false }
                                )
                            } else {
                                DropdownMenuItem(
                                    text = { Text("Default voice") },
                                    onClick = {
                                        expanded = false
                                        vm.applySettings { s -> s.copy(ttsVoiceName = "") }
                                        tts.configure(settings.ttsRate, "")
                                        tts.speak("Hello! I'm Pravix. This is how I sound. 😊", {})
                                    }
                                )
                                voices.forEach { v ->
                                    DropdownMenuItem(
                                        text = { Text(v.name) },
                                        onClick = {
                                            expanded = false
                                            vm.applySettings { s -> s.copy(ttsVoiceName = v.name) }
                                            tts.configure(settings.ttsRate, v.name)
                                            // Tap-to-preview: hear this voice right away.
                                            tts.speak("Hello! I'm Pravix. This is how I sound. 😊", {})
                                        }
                                    )
                                }
                            }
                        }
                    }
                    SectionTitle("Speaking speed · ${"%.2f".format(ttsRate)}×")
                    Slider(
                        value = ttsRate,
                        onValueChange = { ttsRate = it },
                        onValueChangeFinished = {
                            vm.applySettings { s -> s.copy(ttsRate = ttsRate) }
                            tts.configure(ttsRate, settings.ttsVoiceName)
                        },
                        valueRange = 0.5f..1.5f
                    )
                    OutlinedButton(onClick = {
                        tts.configure(ttsRate, settings.ttsVoiceName)
                        tts.speak("Hello! I'm Pravix, your offline AI assistant. 😊", {})
                    }) { Text("🔊 Test voice") }
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(top = 14.dp)
                    )
                }
            }

            item {
                Column {
                    SectionTitle("Your name")
                    Text(
                        "Tell the AI “My name is …” in chat and it will remember and greet " +
                            "you by that name. Or set it here:",
                        style = MaterialTheme.typography.bodySmall,
                        color = PravixTextDim
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = userNameText,
                        onValueChange = { userNameText = it },
                        label = { Text("Your name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline
                        )
                    )
                    TextButton(
                        onClick = {
                            userNameText = ""
                            vm.applySettings { s -> s.copy(userName = "") }
                        },
                        enabled = settings.userName.isNotBlank() || userNameText.isNotBlank()
                    ) { Text("Clear stored name") }
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(top = 14.dp)
                    )
                }
            }

            item {
                SectionTitle("System prompt")
                OutlinedTextField(
                    value = systemPrompt,
                    onValueChange = { systemPrompt = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    maxLines = 6,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    )
                )
            }

            item {
                SectionTitle("Creativity · temperature ${"%.2f".format(temperature)}")
                Slider(
                    value = temperature,
                    onValueChange = { temperature = it },
                    valueRange = 0f..1.5f
                )
                Text(
                    "0 = deterministic · 0.7 = balanced · 1.5 = wild",
                    style = MaterialTheme.typography.bodySmall,
                    color = PravixTextDim
                )
            }

            item {
                SectionTitle("Top-P ${"%.2f".format(topP)}")
                Slider(value = topP, onValueChange = { topP = it }, valueRange = 0.1f..1f)
            }

            item {
                SectionTitle("Top-K $topK")
                Slider(
                    value = topK.toFloat(),
                    onValueChange = { topK = it.toInt() },
                    valueRange = 1f..100f
                )
            }

            item {
                SectionTitle("Repetition penalty ${"%.2f".format(repeatPenalty)}")
                Slider(
                    value = repeatPenalty,
                    onValueChange = { repeatPenalty = it },
                    valueRange = 1f..1.5f
                )
            }

            item { HorizontalDivider(color = MaterialTheme.colorScheme.outline) }

            item {
                SectionTitle("Max reply tokens · $maxTokens")
                Slider(
                    value = maxTokens.toFloat(),
                    onValueChange = { maxTokens = it.toInt() },
                    valueRange = 64f..2048f,
                    steps = 14
                )
            }

            item {
                SectionTitle("Context window")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1024, 2048, 4096, 8192).forEach { len ->
                        ChoiceChip(
                            label = "$len",
                            selected = ctxLen == len,
                            onClick = { ctxLen = len }
                        )
                    }
                }
                Text(
                    "Larger context = better memory of the chat, more RAM used. The model reloads when this changes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = PravixTextDim,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            item {
                SectionTitle("CPU threads")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0, 2, 4, 6, 8).forEach { t ->
                        ChoiceChip(
                            label = if (t == 0) "Auto" else "$t",
                            selected = threads == t,
                            onClick = { threads = t }
                        )
                    }
                }
            }

            item { HorizontalDivider(color = MaterialTheme.colorScheme.outline) }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            // copy() preserves theme colours, model selection, seed, etc.
                            vm.applySettings {
                                it.copy(
                                    systemPrompt = systemPrompt.trim(),
                                    temperature = temperature,
                                    topP = topP,
                                    topK = topK,
                                    repeatPenalty = repeatPenalty,
                                    maxTokens = maxTokens,
                                    ctxLen = ctxLen,
                                    threads = threads,
                                    userName = userNameText.trim()
                                )
                            }
                        },
                        enabled = dirty
                    ) { Text("Apply") }

                    OutlinedButton(onClick = {
                        vm.resetSettings()
                    }) { Text("Reset defaults") }
                }
                Text(
                    "Model downloads and chats stay on this device. PRAVIX GPT never sends your data anywhere.",
                    style = MaterialTheme.typography.bodySmall,
                    color = PravixTextDim,
                    modifier = Modifier.padding(top = 12.dp)
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = 14.dp, bottom = 6.dp)
    )
}

@Composable
private fun PresetSwatch(colors: List<Color>, label: String, selected: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(44.dp)
                .background(Brush.horizontalGradient(colors), RoundedCornerShape(14.dp))
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outline,
                    shape = RoundedCornerShape(14.dp)
                )
                .clickable(onClick = onClick)
        )
        Spacer(Modifier.height(4.dp))
        Text(
            label,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
            color = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun ColorEditor(
    title: String,
    argb: Long,
    onLocal: (Long) -> Unit,
    onApply: (Long) -> Unit
) {
    val r = ((argb shr 16) and 0xFF).toInt()
    val g = ((argb shr 8) and 0xFF).toInt()
    val b = (argb and 0xFF).toInt()

    fun pack(nr: Int, ng: Int, nb: Int): Long =
        (0xFFL shl 24) or (nr.toLong() shl 16) or (ng.toLong() shl 8) or nb.toLong()

    Column(Modifier.padding(top = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(28.dp)
                    .background(Color(argb), RoundedCornerShape(50))
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(50))
            )
            Spacer(Modifier.width(10.dp))
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.weight(1f))
            Text(
                "#%06X".format(argb and 0xFFFFFF),
                style = MaterialTheme.typography.bodySmall,
                color = PravixTextDim
            )
        }
        listOf(Triple("R", r, 0), Triple("G", g, 1), Triple("B", b, 2)).forEach { (label, value, idx) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(18.dp))
                Slider(
                    value = value.toFloat(),
                    onValueChange = { v ->
                        val nv = v.toInt()
                        onLocal(
                            when (idx) {
                                0 -> pack(nv, g, b)
                                1 -> pack(r, nv, b)
                                else -> pack(r, g, nv)
                            }
                        )
                    },
                    onValueChangeFinished = { onApply(argb) },
                    valueRange = 0f..255f,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "$value",
                    style = MaterialTheme.typography.bodySmall,
                    color = PravixTextDim,
                    modifier = Modifier.width(32.dp)
                )
            }
        }
    }
}

@Composable
private fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    androidx.compose.material3.FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) }
    )
}
