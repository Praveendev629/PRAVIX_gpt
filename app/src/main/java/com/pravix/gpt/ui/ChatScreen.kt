package com.pravix.gpt.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pravix.gpt.ChatViewModel
import com.pravix.gpt.data.ChatMessage
import com.pravix.gpt.data.Conversation
import com.pravix.gpt.data.ModelCatalog
import com.pravix.gpt.ui.theme.PravixTextDim
import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    vm: ChatViewModel,
    snackbarHostState: SnackbarHostState,
    onOpenModels: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val conversation by vm.activeConversation.collectAsState()
    val draft by vm.draft.collectAsState()
    val isGenerating by vm.isGenerating.collectAsState()
    val streamText by vm.streamText.collectAsState()
    val modelState by vm.modelState.collectAsState()
    val conversations by vm.conversations.collectAsState()
    val settings by vm.settings.collectAsState()
    val tts = rememberTtsManager()
    var speakingKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(settings.ttsRate, settings.ttsVoiceName) {
        tts.configure(settings.ttsRate, settings.ttsVoiceName)
    }
    val context = LocalContext.current
    val pdfScope = rememberCoroutineScope()
    fun showOpenPdfPopup(file: File) {
        pdfScope.launch {
            val r = snackbarHostState.showSnackbar(
                message = "PDF exported",
                actionLabel = "Open",
                duration = SnackbarDuration.Long
            )
            if (r == SnackbarResult.ActionPerformed) {
                try {
                    context.startActivity(openPdfIntent(context, file))
                } catch (e: Exception) {
                    snackbarHostState.showSnackbar("No PDF viewer found on this device")
                }
            }
        }
    }
    fun exportSections(title: String, sections: List<Pair<String, String>>) {
        pdfScope.launch(Dispatchers.IO) {
            val f = runCatching { exportToPdf(context, title, sections) }.getOrNull()
            withContext(Dispatchers.Main) {
                if (f != null) showOpenPdfPopup(f)
                else snackbarHostState.showSnackbar("Export failed")
            }
        }
    }

    val toggleListen: (ChatMessage) -> Unit = { msg ->
        val k = msg.content.hashCode().toString()
        if (speakingKey == k) {
            tts.stop()
            speakingKey = null
        } else {
            speakingKey = k
            tts.speak(stripForSpeech(msg.content)) {
                if (speakingKey == k) speakingKey = null
            }
        }
    }
    var showHistory by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val messages = conversation?.messages ?: emptyList()
    val visibleCount = messages.size + if (streamText.isNotEmpty() || isGenerating) 1 else 0

    LaunchedEffect(visibleCount, streamText) {
        if (visibleCount > 0) {
            delay(50)
            listState.animateScrollToItem(visibleCount - 1)
        }
    }

    if (showHistory) {
        ModalBottomSheet(
            onDismissRequest = { showHistory = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Text(
                    "Chat history",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                if (conversations.isEmpty()) {
                    Text(
                        "No conversations yet",
                        color = PravixTextDim,
                        modifier = Modifier.padding(20.dp)
                    )
                }
                conversations.forEach { conv ->
                    HistoryRow(
                        conv = conv,
                        active = conv.id == conversation?.id,
                        onOpen = {
                            vm.openChat(conv.id)
                            showHistory = false
                        },
                        onDelete = { vm.deleteChat(conv.id) }
                    )
                }
            }
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("PRAVIX GPT", fontWeight = FontWeight.SemiBold)
                        Text(
                            text = when (val ms = modelState) {
                                is com.pravix.gpt.ModelState.Ready -> ms.displayName
                                is com.pravix.gpt.ModelState.Loading -> "Loading model…"
                                is com.pravix.gpt.ModelState.Error -> ms.message
                                com.pravix.gpt.ModelState.None -> "No model · offline"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = when (modelState) {
                                is com.pravix.gpt.ModelState.Ready -> MaterialTheme.colorScheme.primary
                                else -> PravixTextDim
                            },
                            maxLines = 1
                        )
                        Text(
                            "Developed by Praveen",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
                            maxLines = 1
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showHistory = true }) {
                        Icon(Icons.Default.History, contentDescription = "History")
                    }
                    IconButton(onClick = { vm.newChat() }) {
                        Icon(Icons.Default.Add, contentDescription = "New chat")
                    }
                    IconButton(onClick = onOpenModels) {
                        Icon(Icons.Default.Memory, contentDescription = "Models")
                    }
                    IconButton(onClick = {
                        if (messages.isNotEmpty()) {
                            exportSections(
                                "PRAVIX GPT — chat",
                                messages.map {
                                    (if (it.role == "user") "You" else "PRAVIX") to it.content
                                }
                            )
                        }
                    }) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = "Export chat as PDF")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent
                )
            )
        },
        bottomBar = {
            ChatInputBar(
                draft = draft,
                isGenerating = isGenerating,
                enabled = modelState is com.pravix.gpt.ModelState.Ready || isGenerating,
                onDraftChange = vm::setDraft,
                onSend = {
                    tts.stop(); speakingKey = null
                    vm.send()
                },
                onStop = vm::stop,
                onVoiceError = vm::showNotice
            )
        }
    ) { padding ->
        when (val ms = modelState) {
            is com.pravix.gpt.ModelState.None -> NoModelState(Modifier.padding(padding), onOpenModels)
            is com.pravix.gpt.ModelState.Loading -> LoadingState(Modifier.padding(padding))
            is com.pravix.gpt.ModelState.Error -> ErrorState(
                Modifier.padding(padding),
                message = ms.message,
                onOpenModels = onOpenModels
            )

            is com.pravix.gpt.ModelState.Ready -> {
                if (messages.isEmpty() && streamText.isEmpty()) {
                    EmptyChatState(
                        Modifier.padding(padding),
                        userName = settings.userName
                    ) { suggestion ->
                        vm.setDraft(suggestion)
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(messages.size) { i ->
                            val msg = messages[i]
                            MessageBubble(
                                msg,
                                speaking = speakingKey == msg.content.hashCode().toString(),
                                onListen = if (msg.role == "assistant") ({ toggleListen(msg) }) else null,
                                onExport = if (msg.role == "assistant") ({
                                    exportSections("PRAVIX GPT", listOf("PRAVIX" to msg.content))
                                }) else null
                            )
                        }
                        if (isGenerating || streamText.isNotEmpty()) {
                            item {
                                MessageBubble(
                                    ChatMessage("assistant", streamText),
                                    streaming = isGenerating
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryRow(
    conv: Conversation,
    active: Boolean,
    onOpen: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
    ) {
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = 8.dp, vertical = 8.dp)
                .clickable(onClick = onOpen)
        ) {
            Text(
                conv.title,
                maxLines = 1,
                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
            Text(
                "${conv.messages.size} messages",
                style = MaterialTheme.typography.bodySmall,
                color = PravixTextDim
            )
        }
        TextButton(onClick = onDelete) { Text("Delete", color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun CopyButton(text: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(text) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1500)
            copied = false
        }
    }
    IconButton(
        onClick = {
            clipboard.setText(AnnotatedString(text))
            copied = true
        },
        modifier = Modifier.size(36.dp)
    ) {
        Icon(
            if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
            contentDescription = if (copied) "Copied" else "Copy message",
            tint = if (copied) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun MessageBubble(
    message: ChatMessage,
    streaming: Boolean = false,
    speaking: Boolean = false,
    onListen: (() -> Unit)? = null,
    onExport: (() -> Unit)? = null
) {
    val isUser = message.role == "user"
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(
        topStart = 24.dp,
        topEnd = 24.dp,
        bottomStart = if (isUser) 24.dp else 8.dp,
        bottomEnd = if (isUser) 8.dp else 24.dp
    )
    val content = message.content + if (streaming) " ▌" else ""
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        if (isUser) {
            Column(horizontalAlignment = Alignment.End) {
                // Solid primary (red) bubble
                Box(
                    Modifier
                        .widthIn(max = 320.dp)
                        .background(scheme.primary, shape)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    MarkdownText(content, textColor = Color.White)
                }
                if (!streaming) {
                    CopyButton(message.content)
                }
            }
        } else {
            // Frosted-glass bubble over the glow backdrop; wide so code blocks read well.
            Box(
                Modifier
                    .fillMaxWidth(0.94f)
                    .background(scheme.surface, shape)
                    .border(1.dp, scheme.outline, shape)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Column {
                    MarkdownText(content)
                    if (onListen != null || onExport != null) {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 2.dp),
                            horizontalArrangement = Arrangement.End
                        ) {
                            CopyButton(message.content)
                            if (onExport != null) {
                                IconButton(onClick = onExport, modifier = Modifier.size(36.dp)) {
                                    Icon(
                                        Icons.Default.PictureAsPdf,
                                        contentDescription = "Export as PDF",
                                        tint = scheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            if (onListen != null) {
                                IconButton(onClick = onListen, modifier = Modifier.size(36.dp)) {
                                    Icon(
                                        if (speaking) Icons.Default.Stop else Icons.Default.VolumeUp,
                                        contentDescription = if (speaking) "Stop speaking" else "Listen",
                                        tint = if (speaking) scheme.error else scheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatInputBar(
    draft: String,
    isGenerating: Boolean,
    enabled: Boolean,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onVoiceError: (String) -> Unit
) {
    // Speech-to-text: opens the system speech recogniser, appends to the draft.
    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrBlank()) {
                onDraftChange(if (draft.isBlank()) spoken else draft.trimEnd() + " " + spoken)
            }
        }
    }
    fun launchMic() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toString())
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak now…")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        runCatching { micLauncher.launch(intent) }
            .onFailure { onVoiceError("Voice input is not available on this device") }
    }
    // Edge-to-edge: lift the input row above the system nav bar (keyboard
    // closed) or above the IME (keyboard open). Taking the max avoids
    // double-counting the nav bar when the keyboard is up, since the IME
    // inset already includes the nav bar region.
    val bottomInset = maxOf(
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
        WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    )
    Surface(
        color = Color.Transparent,
        tonalElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = bottomInset)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            IconButton(
                onClick = { launchMic() },
                enabled = enabled && !isGenerating,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    Icons.Default.Mic,
                    contentDescription = "Voice input",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.width(4.dp))
            OutlinedTextField(
                value = draft,
                onValueChange = onDraftChange,
                modifier = Modifier.weight(1f),
                placeholder = { Text("Message PRAVIX…", color = PravixTextDim) },
                maxLines = 5,
                shape = RoundedCornerShape(26.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface
                )
            )
            Spacer(Modifier.width(8.dp))
            val scheme = MaterialTheme.colorScheme
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .then(
                        if (isGenerating) Modifier.background(scheme.error, RoundedCornerShape(24.dp))
                        else Modifier.background(scheme.primary, RoundedCornerShape(24.dp))
                    ),
                contentAlignment = Alignment.Center
            ) {
                IconButton(
                    onClick = { if (isGenerating) onStop() else onSend() },
                    enabled = enabled || isGenerating
                ) {
                    Icon(
                        imageVector = if (isGenerating) Icons.Default.Stop else Icons.AutoMirrored.Filled.Send,
                        contentDescription = if (isGenerating) "Stop" else "Send",
                        tint = if (isGenerating) MaterialTheme.colorScheme.onError
                        else MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun NoModelState(modifier: Modifier = Modifier, onOpenModels: () -> Unit) {
    CenterCard(modifier) {
        Icon(
            Icons.Default.Memory,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(42.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text("No model installed", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            "PRAVIX GPT runs 100% on-device. Pick a Hugging Face model sized for your phone — it downloads once, then works offline.",
            color = PravixTextDim,
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(16.dp))
        androidx.compose.material3.Button(onClick = onOpenModels) { Text("Choose a model") }
    }
}

@Composable
private fun LoadingState(modifier: Modifier = Modifier) {
    CenterCard(modifier) {
        CircularProgressIndicator()
        Spacer(Modifier.height(14.dp))
        Text("Loading model into memory…", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            "First load maps the file; it takes a few seconds.",
            color = PravixTextDim,
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun ErrorState(modifier: Modifier = Modifier, message: String, onOpenModels: () -> Unit) {
    CenterCard(modifier) {
        Text("Model error", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
        Spacer(Modifier.height(6.dp))
        Text(message, color = PravixTextDim, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(16.dp))
        androidx.compose.material3.Button(onClick = onOpenModels) { Text("Open model manager") }
    }
}

@Composable
private fun EmptyChatState(
    modifier: Modifier = Modifier,
    userName: String = "",
    onPick: (String) -> Unit
) {
    val suggestions = listOf(
        "Explain how offline AI works on my phone",
        "Write a short story about a robot",
        "Summarize the benefits of local LLMs",
        "Give me 3 ideas for a weekend project"
    )
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(28.dp)
        ) {
            if (userName.isNotBlank()) {
                Text(
                    "Hello, $userName 👋",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(6.dp))
            }
            Text(
                "Running fully offline",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Your conversations never leave this device.",
                color = PravixTextDim,
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(20.dp))
            suggestions.forEach { s ->
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .padding(vertical = 4.dp)
                        .clickable { onPick(s) }
                ) {
                    Text(
                        s,
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CenterCard(modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(28.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.padding(24.dp)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                content = content
            )
        }
    }
}
