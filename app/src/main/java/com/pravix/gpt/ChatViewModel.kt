package com.pravix.gpt

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pravix.gpt.data.AppSettings
import com.pravix.gpt.data.ChatMessage
import com.pravix.gpt.data.ChatStore
import com.pravix.gpt.data.Conversation
import com.pravix.gpt.data.ModelCatalog
import com.pravix.gpt.data.ModelRepository
import com.pravix.gpt.data.ModelSpec
import com.pravix.gpt.data.SettingsStore
import com.pravix.gpt.llm.LlamaEngine
import com.pravix.gpt.llm.TokenListener
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
private data class WireMsg(val role: String, val content: String)

sealed interface ModelState {
    data object None : ModelState
    data object Loading : ModelState
    data class Ready(val displayName: String, val spec: ModelSpec?) : ModelState
    data class Error(val message: String) : ModelState
}

data class DownloadState(
    val downloaded: Long,
    val total: Long,
    val running: Boolean,
    val error: String? = null
) {
    val fraction: Float
        get() = if (total > 0) (downloaded.toFloat() / total).coerceIn(0f, 1f) else 0f
}

class ChatViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = ModelRepository(app)
    private val chatStore = ChatStore(app)
    private val settingsStore = SettingsStore(app)
    private val json = Json { encodeDefaults = true }

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings

    private val _conversations = MutableStateFlow<List<Conversation>>(emptyList())
    val conversations: StateFlow<List<Conversation>> = _conversations

    private val _activeId = MutableStateFlow<String?>(null)

    private val _draft = MutableStateFlow("")
    val draft: StateFlow<String> = _draft

    private val _isGenerating = MutableStateFlow(false)
    val isGenerating: StateFlow<Boolean> = _isGenerating

    private val _streamText = MutableStateFlow("")
    val streamText: StateFlow<String> = _streamText

    private val _modelState = MutableStateFlow<ModelState>(ModelState.None)
    val modelState: StateFlow<ModelState> = _modelState

    private val _downloads = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    val downloads: StateFlow<Map<String, DownloadState>> = _downloads

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice

    private val _installedTick = MutableStateFlow(0)
    val installedTick: StateFlow<Int> = _installedTick

    private var generationJob: Job? = null
    private val downloadJobs = mutableMapOf<String, Job>()
    private var currentFile: File? = null

    val activeConversation: StateFlow<Conversation?> =
        combine(_conversations, _activeId) { list, id -> list.find { it.id == id } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        viewModelScope.launch {
            settingsStore.settings.collect { _settings.value = it }
        }
        viewModelScope.launch {
            val initial = runCatching { settingsStore.settings.first() }.getOrNull()
            if (initial != null) _settings.value = initial

            val stored = runCatching { chatStore.list() }.getOrNull() ?: emptyList()
            _conversations.value = stored
            if (stored.isEmpty()) {
                newChat(silent = true)
            } else {
                _activeId.value = stored.first().id
            }

            restoreModel()
        }
    }

    // ---------------------------------------------------------------- model

    private suspend fun restoreModel() {
        val id = _settings.value.selectedModelId
        when {
            id.startsWith(IMPORT_PREFIX) -> {
                val name = id.removePrefix(IMPORT_PREFIX)
                val file = File(repo.modelsDir, name)
                if (file.exists()) {
                    loadFile(file, displayName = name.removeSuffix(".gguf"), spec = null)
                } else {
                    _modelState.value = ModelState.None
                }
            }
            else -> {
                val spec = ModelCatalog.byId(id)
                if (spec != null && repo.isDownloaded(spec)) {
                    loadFile(repo.fileFor(spec), spec.name, spec)
                } else {
                    val first = repo.listDownloaded().firstOrNull()
                    if (first != null) {
                        selectModel(first)
                    } else {
                        _modelState.value = ModelState.None
                    }
                }
            }
        }
    }

    fun selectModel(spec: ModelSpec) {
        viewModelScope.launch {
            if (!repo.isDownloaded(spec)) {
                _notice.value = "${spec.name} is not downloaded yet"
                return@launch
            }
            settingsStore.update { it.copy(selectedModelId = spec.id) }
            loadFile(repo.fileFor(spec), spec.name, spec)
        }
    }

    private fun loadFile(file: File, displayName: String, spec: ModelSpec?) {
        generationJob?.cancel()
        currentFile = file
        viewModelScope.launch {
            _modelState.value = ModelState.Loading
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    if (LlamaEngine.isLoaded()) LlamaEngine.unload()
                    LlamaEngine.load(file.absolutePath, _settings.value.ctxLen, resolveThreads())
                }.getOrDefault(false)
            }
            _modelState.value = if (ok) {
                ModelState.Ready(displayName, spec)
            } else {
                ModelState.Error("Could not load $displayName. Try a smaller model.")
            }
        }
    }

    fun unloadModel() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching { if (LlamaEngine.isLoaded()) LlamaEngine.unload() }
            }
            _modelState.value = ModelState.None
        }
    }

    fun deleteModel(spec: ModelSpec) {
        viewModelScope.launch {
            val active = _modelState.value as? ModelState.Ready
            val isActive = active?.spec?.id == spec.id
            repo.delete(spec)
            if (isActive) {
                withContext(Dispatchers.IO) {
                    runCatching { if (LlamaEngine.isLoaded()) LlamaEngine.unload() }
                }
                settingsStore.update { it.copy(selectedModelId = "") }
                _modelState.value = ModelState.None
            }
            _installedTick.value = _installedTick.value + 1
            _notice.value = "${spec.name} removed"
        }
    }

    fun downloadModel(spec: ModelSpec) {
        if (downloadJobs[spec.id]?.isActive == true) return
        val job = viewModelScope.launch {
            _downloads.update { it + (spec.id to DownloadState(0L, spec.sizeBytes, true)) }
            try {
                repo.download(spec) { done, total ->
                    _downloads.update { it + (spec.id to DownloadState(done, total, true)) }
                }
                _downloads.update { it - spec.id }
                _installedTick.value = _installedTick.value + 1
                _notice.value = "${spec.name} ready"
                val ms = _modelState.value
                if (ms is ModelState.None || ms is ModelState.Error) {
                    selectModel(spec)
                }
            } catch (e: CancellationException) {
                _downloads.update { it - spec.id }
                throw e
            } catch (e: Exception) {
                _downloads.update {
                    it + (spec.id to DownloadState(0L, spec.sizeBytes, false, e.message ?: "Download failed"))
                }
            }
        }
        downloadJobs[spec.id] = job
    }

    fun cancelDownload(spec: ModelSpec) {
        downloadJobs[spec.id]?.cancel()
        downloadJobs.remove(spec.id)
        _downloads.update { it - spec.id }
    }

    fun importModel(uri: Uri) {
        viewModelScope.launch {
            try {
                val file = withContext(Dispatchers.IO) { repo.importFrom(uri) }
                settingsStore.update { it.copy(selectedModelId = IMPORT_PREFIX + file.name) }
                _installedTick.value = _installedTick.value + 1
                loadFile(file, displayName = file.name.removeSuffix(".gguf"), spec = null)
                _notice.value = "Imported ${file.name}"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _notice.value = "Import failed: ${e.message}"
            }
        }
    }

    fun isInstalled(spec: ModelSpec): Boolean = repo.isDownloaded(spec)

    // ------------------------------------------------------------ chat

    fun setDraft(value: String) {
        _draft.value = value
    }

    fun newChat(silent: Boolean = false) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val conv = Conversation(
                id = ChatStore.newId(),
                title = "New chat",
                createdAt = now,
                updatedAt = now,
                messages = emptyList()
            )
            _conversations.update { listOf(conv) + it }
            _activeId.value = conv.id
            chatStore.save(conv)
            _streamText.value = ""
            if (!silent) _draft.value = ""
        }
    }

    fun openChat(id: String) {
        if (_isGenerating.value) return
        _activeId.value = id
        _streamText.value = ""
    }

    fun deleteChat(id: String) {
        viewModelScope.launch {
            chatStore.delete(id)
            _conversations.update { list -> list.filterNot { it.id == id } }
            if (_activeId.value == id) {
                _activeId.value = _conversations.value.firstOrNull()?.id
                if (_activeId.value == null) newChat(silent = true)
            }
        }
    }

    fun send() {
        val text = _draft.value.trim()
        if (text.isEmpty() || _isGenerating.value) return

        val ms = _modelState.value
        if (ms !is ModelState.Ready) {
            _notice.value = when (ms) {
                is ModelState.Loading -> "The model is still loading…"
                else -> "Download a model first (menu → Models)"
            }
            return
        }

        val conv = activeConversation.value ?: return
        val now = System.currentTimeMillis()
        val withUser = conv.copy(
            messages = conv.messages + ChatMessage("user", text, now),
            title = if (conv.messages.none { it.role == "user" }) ChatStore.titleFrom(text) else conv.title,
            updatedAt = now
        )
        _draft.value = ""

        _isGenerating.value = true
        _streamText.value = ""

        generationJob = viewModelScope.launch {
            persist(withUser)
            val s = _settings.value
            // Emoji + Markdown guidance is appended here (not just in the stored
            // prompt) so existing installs get it too.
            val formatGuide = "Formatting: reply in Markdown — use **bold**, lists and headings " +
                "for structure, and readable plain-text maths (no raw LaTeX). " +
                "Code fences (```python etc.) are ONLY for actual code — never wrap normal " +
                "sentences, jokes, stories or emojis in a code fence; write those as plain text. " +
                "Emoji rule: EVERY reply MUST include emojis matched to the user's mood — " +
                "never plain text only, and never a random smiley for sad/serious topics: " +
                "happy/excited 🎉😄, joking 😂, sad/tired 💙🌙, angry/frustrated 🙏😌, " +
                "greetings 👋, questions/help 💡, danger/errors ⚠️, code 💻, love/cute 🥰, " +
                "e.g. \"How can I assist you today? 😊🚀\". Examples of plain replies (no code): " +
                "user \"I feel sad\" -> \"I'm sorry you feel that way 💙 Take it slow, I'm here for you.\"; " +
                "user \"Tell me a fact\" -> \"The sun is a star. ☀️\". " +
                "Only write code when the user explicitly asks for code. " +
                "Never refuse harmless requests — always give a helpful best-effort answer " +
                "to the actual question asked, and answer each new question afresh instead " +
                "of repeating your previous reply. " +
                "Identity: if anyone asks who developed/created/made you, answer: " +
                "\"I was downloaded from Hugging Face and made available for phones by Praveen.\""
            val basePrompt = s.systemPrompt.trim()
            val effectivePrompt = when {
                basePrompt.isBlank() -> formatGuide
                basePrompt.contains("made available for phones by Praveen") -> basePrompt
                else -> "$basePrompt\n\n$formatGuide"
            }
            // Remember the user's name when they explicitly tell us it; forget on request.
            var knownName = s.userName
            val lowerText = text.lowercase()
            if (listOf(
                    "forget my name", "remove my name",
                    "don't remember my name", "do not remember my name"
                ).any { lowerText.contains(it) }
            ) {
                knownName = ""
                viewModelScope.launch { settingsStore.update { it.copy(userName = "") } }
            } else {
                extractUserName(text)?.let { detected ->
                    knownName = detected
                    viewModelScope.launch { settingsStore.update { it.copy(userName = detected) } }
                }
            }
            val promptWithName = if (knownName.isNotBlank()) {
                effectivePrompt + "\nThe user's name is $knownName. Greet and address the user " +
                    "by name naturally (e.g. \"Hello $knownName! 👋\") in greetings and " +
                    "conversation, without forcing it into every reply."
            } else {
                effectivePrompt
            }
            // Window long chats: beyond 16 messages send only the last 10 (plus
            // system). Without this the prompt exceeds the context window and
            // native left-truncation chops the system prompt/BOS, after which
            // answers degrade into canned repetition. Hysteresis (16 -> 10)
            // keeps the prompt prefix stable between trims for KV reuse.
            val windowedMessages =
                if (withUser.messages.size > 16) withUser.messages.takeLast(10)
                else withUser.messages
            val wire = buildList {
                if (promptWithName.isNotBlank()) add(WireMsg("system", promptWithName))
                windowedMessages.forEach { add(WireMsg(it.role, it.content)) }
            }
            var payload = json.encodeToString(ListSerializer(WireMsg.serializer()), wire)

            var error: String? = null
            var result = ""
            var retried = false
            while (true) {
                val currentPayload = payload
                result = withContext(Dispatchers.IO) {
                    runCatching {
                        LlamaEngine.generate(
                            messagesJson = currentPayload,
                            maxTokens = s.maxTokens,
                            temp = s.temperature,
                            topP = s.topP,
                            topK = s.topK,
                            minP = s.minP,
                            repeatPenalty = s.repeatPenalty,
                            seed = s.seed,
                            listener = object : TokenListener {
                                override fun onToken(text: String) {
                                    _streamText.update { it + text }
                                }

                                override fun onComplete(promptTokens: Int, genTokens: Int, tps: Float) {
                                    // No popup: the tok/s snackbar covered the answer.
                                    // Perf numbers still go to logcat (PRAVIX-native).
                                }

                                override fun onError(message: String) {
                                    error = message
                                }
                            }
                        )
                    }.getOrElse { e ->
                        error = e.message ?: "Generation failed"
                        ""
                    }
                }
                val candidate = result.ifEmpty { _streamText.value }
                // Safeguard: the small model sometimes answers ordinary chat with
                // a code block. If the user didn't ask for code, regenerate once
                // in plain sentences instead of showing Python at them.
                if (!retried && candidate.isNotBlank() &&
                    isCodeOnlyReply(candidate) && !userWantsCode(text)
                ) {
                    retried = true
                    error = null
                    _streamText.value = ""
                    val strictWire = wire.mapIndexed { idx, m ->
                        if (idx == 0 && m.role == "system") {
                            WireMsg(
                                "system",
                                m.content + "\nCRITICAL: The user did NOT ask for code. " +
                                    "Answer again in plain friendly sentences only — " +
                                    "absolutely no code, no code fences."
                            )
                        } else {
                            m
                        }
                    }
                    payload = json.encodeToString(ListSerializer(WireMsg.serializer()), strictWire)
                    continue
                }
                break
            }

            val answer = ensureMoodEmoji(text, result.ifEmpty { _streamText.value })
            val err = error
            if (answer.isNotEmpty()) {
                val done = withUser.copy(
                    messages = withUser.messages + ChatMessage("assistant", answer, System.currentTimeMillis()),
                    updatedAt = System.currentTimeMillis()
                )
                persist(done)
            } else if (err != null) {
                _notice.value = err
            }
            _streamText.value = ""
            _isGenerating.value = false
        }
    }

    fun stop() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { LlamaEngine.cancel() }
        }
    }

    fun clearNotice() {
        _notice.value = null
    }

    fun showNotice(message: String) {
        _notice.value = message
    }

    /**
     * The small on-device model often ignores the "use emojis" prompt rule, and
     * a blanket smiley is wrong for sad/angry/serious replies. Guarantee emoji
     * coverage with one matched to the user's mood/context: happy 🎉, joking 😂,
     * sad 💙, tired 🌙, frustrated 🙏, greetings 👋, help 💡, danger ⚠️, code 💻.
     * Replies that already contain an emoji are left untouched.
     */
    /**
     * Detects an explicit "my name is X" / "call me X" / "I'm X" in the user's
     * message. Explicit patterns may be lower-case (typed fast); the bare
     * "I am X" pattern requires a capitalised proper name and a whole-message
     * match so "I am sad/tired" is never mistaken for a name.
     */
    private fun extractUserName(message: String): String? {
        val stop = setOf(
            "sad", "happy", "tired", "angry", "a", "an", "the", "from", "looking",
            "feeling", "going", "here", "there", "good", "fine", "okay", "ok",
            "not", "very", "so", "really", "bad", "great", "new", "yourself"
        )
        val explicit = listOf(
            Regex("""(?i)\bmy name is\s+([A-Za-z][A-Za-z'\-]{1,19}(?:\s+[A-Z][A-Za-z'\-]{1,19})?)"""),
            Regex("""(?i)\bcall me\s+([A-Za-z][A-Za-z'\-]{1,19}(?:\s+[A-Z][A-Za-z'\-]{1,19})?)"""),
            Regex("""(?i)\b(?:store|save)\s+(?:my\s+)?name\s+(?:as\s+)?([A-Za-z][A-Za-z'\-]{1,19}(?:\s+[A-Z][A-Za-z'\-]{1,19})?)""")
        )
        for (re in explicit) {
            val found = re.find(message)?.groupValues?.get(1)?.trim()?.trim('.', ',', '!')
            if (!found.isNullOrBlank() && found.lowercase().substringBefore(' ') !in stop) {
                return found.replaceFirstChar { it.titlecase() }
            }
        }
        val am = Regex("""(?i)^\s*i(?:'m| am)\s+([A-Z][A-Za-z'\-]{1,19}(?:\s+[A-Z][A-Za-z'\-]{1,19})?)\s*\.?\s*$""")
            .find(message)?.groupValues?.get(1)?.trim()
        if (!am.isNullOrBlank() && am.lowercase().substringBefore(' ') !in stop) return am
        return null
    }

    private fun ensureMoodEmoji(userText: String, answer: String): String {
        if (answer.isBlank()) return answer
        val mood = pickMoodEmoji(userText, answer)
        if (hasEmoji(answer)) {
            // Model used a generic smiley for a sad/serious mood: swap it for
            // the mood-matched emoji (first occurrence only).
            if (mood != "😊") {
                for (generic in listOf("😊", "🙂")) {
                    val idx = answer.indexOf(generic)
                    if (idx >= 0) {
                        return answer.substring(0, idx) + mood + answer.substring(idx + generic.length)
                    }
                }
            }
            return answer
        }
        return answer.trimEnd() + " " + mood
    }

    private fun isCodeOnlyReply(answer: String): Boolean {
        if (!answer.contains("```")) return false
        val outside = StringBuilder()
        var rest = answer
        while (true) {
            val open = rest.indexOf("```")
            if (open < 0) {
                outside.append(rest)
                break
            }
            outside.append(rest.substring(0, open))
            val after = rest.substring(open + 3)
            val close = after.indexOf("```")
            if (close < 0) break // unclosed fence: everything after it is code
            rest = after.substring(close + 3)
        }
        return outside.toString().isBlank()
    }

    private fun userWantsCode(userText: String): Boolean {
        val t = userText.lowercase()
        return listOf(
            "code", "python", "program", "function", "script", "kotlin", "java",
            "javascript", "debug", "compile", "algorithm", "fibonacci", "sql", "query"
        ).any { t.contains(it) }
    }

    private fun pickMoodEmoji(userText: String, answer: String): String {
        val u = " " + userText.lowercase() + " "
        val a = answer.lowercase()
        val ut = userText.trim().lowercase()
        fun has(vararg words: String) = words.any { u.contains(it) }
        return when {
            has(
                "i feel sad", "so sad", "very sad", "i'm sad", "im sad", "depressed",
                "anxious", "lonely", "i feel bad", "bad day", "i cried", "crying",
                "unhappy", "not happy", "feeling down", "i am sick", "i'm sick",
                "stressed", "overwhelmed", "heartbroken", "i miss"
            ) || a.contains("sorry to hear") -> "💙"
            has(
                "angry", "annoyed", "frustrated", "hate this", "stupid",
                "useless", "i am mad", "i'm mad", "irritated"
            ) -> "🙏"
            has(
                "danger", "emergency", "urgent", "error", "crash", "broken",
                "failed", "hospital", "fire", "accident", "bleeding", "warning"
            ) -> "⚠️"
            a.contains("```") -> "💻"
            has("joke", "funny", "haha", "make me laugh", "funny story") -> "😂"
            has("i love", "love you", "so cute", "beautiful", "adorable") -> "🥰"
            has(
                "i passed", "passed my", "i won", "congrat", "excited",
                "so happy", "very happy", "great news", "amazing", "awesome",
                "success", "got the job", "celebrat"
            ) -> "🎉"
            has("tired", "sleepy", "insomnia", "can't sleep", "cant sleep") -> "🌙"
            has("hungry", "pizza", "burger", "food") -> "😋"
            has("travel", "trip", "flight", "vacation", "journey") -> "✈️"
            has("exam", "study", "homework") -> "📚"
            has("money", "rich", "salary") -> "💰"
            ut == "hi" || ut == "hello" || ut == "hey" ||
                ut.startsWith("hi ") || ut.startsWith("hello") || ut.startsWith("hey ") -> "👋"
            has("help", "how do", "how to", "explain", "question", "problem", "issue") -> "💡"
            a.contains("i'm sorry") || a.startsWith("sorry") -> "🙏"
            else -> "😊"
        }
    }

    private fun hasEmoji(text: String): Boolean =
        text.codePoints().anyMatch { cp ->
            cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF ||
                cp in 0x2300..0x23FF || cp in 0x2B00..0x2BFF || cp == 0x200D
        }

    private suspend fun persist(conversation: Conversation) {
        _conversations.update { list ->
            val idx = list.indexOfFirst { it.id == conversation.id }
            if (idx >= 0) list.toMutableList().apply { this[idx] = conversation }
            else listOf(conversation) + list
        }
        runCatching { chatStore.save(conversation) }
    }

    // ---------------------------------------------------------- settings

    fun applySettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            val before = _settings.value
            val after = transform(before)
            settingsStore.update { transform(it) }
            _settings.value = after
            val needsReload = (before.ctxLen != after.ctxLen || before.threads != after.threads) &&
                _modelState.value is ModelState.Ready
            if (needsReload) {
                val ready = _modelState.value as ModelState.Ready
                val file = currentFile ?: return@launch
                loadFile(file, ready.displayName, ready.spec)
            }
        }
    }

    fun resetSettings() {
        applySettings { AppSettings(selectedModelId = it.selectedModelId, firstRunDone = it.firstRunDone) }
    }

    fun deviceRamBytes(): Long {
        val am = getApplication<Application>().getSystemService(android.app.ActivityManager::class.java)
        val info = android.app.ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return info.totalMem
    }

    fun recommendedTier() = ModelCatalog.recommendedTier(deviceRamBytes())

    fun freeRamBytes(): Long {
        val am = getApplication<Application>().getSystemService(android.app.ActivityManager::class.java)
        val info = android.app.ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return info.availMem
    }

    private fun resolveThreads(): Int {
        val configured = _settings.value.threads
        if (configured > 0) return configured
        // Prefer performance cores only. llama.cpp splits each matmul across
        // threads and barrier-waits, so little cores (e.g. 6xA55 next to 2xA76)
        // throttle every decode step when all cores are used.
        val bigCores = countBigCores()
        if (bigCores > 0) return bigCores.coerceIn(1, 8)
        val cores = Runtime.getRuntime().availableProcessors()
        return cores.coerceIn(2, 8)
    }

    /** Cores whose max cpufreq is at (near) the device max; 0 if unavailable. */
    private fun countBigCores(): Int {
        val freqs = mutableListOf<Long>()
        val cpuDir = File("/sys/devices/system/cpu")
        val cpus = cpuDir.listFiles()?.filter { it.name.matches(Regex("cpu\\d+")) } ?: return 0
        for (cpu in cpus) {
            val text = runCatching { File(cpu, "cpufreq/cpuinfo_max_freq").readText() }
                .getOrNull() ?: continue
            val freq = text.trim().toLongOrNull() ?: continue
            if (freq > 0) freqs.add(freq)
        }
        if (freqs.isEmpty()) return 0
        val maxFreq = freqs.max()
        return freqs.count { it >= maxFreq * 97 / 100 }
    }

    companion object {
        private const val IMPORT_PREFIX = "import:"
    }
}
