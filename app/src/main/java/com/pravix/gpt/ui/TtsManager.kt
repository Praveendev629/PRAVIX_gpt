package com.pravix.gpt.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

/**
 * Thin wrapper over Android's built-in TextToSpeech. Voice quality depends on
 * the voices installed on the device (Google's en-US voices sound natural);
 * the user can pick any installed voice + rate in Settings.
 */
class TtsManager(context: Context) {

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        if (status == TextToSpeech.SUCCESS) {
            ready = true
            tts.language = Locale.getDefault()
            applyVoice()
            tts.setSpeechRate(rate)
            pendingText?.let { text ->
                val cb = pendingDone
                pendingText = null
                pendingDone = null
                speakNow(text, cb)
            }
        }
    }

    private var ready = false
    private var rate = 1.0f
    private var voiceName = ""
    private var pendingText: String? = null
    private var pendingDone: (() -> Unit)? = null

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) = finishUtterance()
            @Deprecated("deprecated in API level 21")
            override fun onError(utteranceId: String?) = finishUtterance()
            override fun onError(utteranceId: String?, errorCode: Int) = finishUtterance()
        })
    }

    private fun finishUtterance() {
        val cb = pendingDone
        pendingDone = null
        if (cb != null) {
            Handler(Looper.getMainLooper()).post { cb() }
        }
    }

    fun configure(rate: Float, voiceName: String) {
        this.rate = rate.coerceIn(0.5f, 2.0f)
        this.voiceName = voiceName
        if (ready) {
            tts.setSpeechRate(this.rate)
            applyVoice()
        }
    }

    private fun applyVoice() {
        if (voiceName.isBlank()) return
        val match = tts.voices?.firstOrNull { it.name == voiceName }
        if (match != null) tts.voice = match
    }

    fun voices(): List<Voice> =
        (tts.voices ?: emptySet()).sortedWith(
            compareByDescending<Voice> { it.locale?.toString() ?: "" }.thenBy { it.name }
        )

    fun speak(text: String, onDone: () -> Unit) {
        if (text.isBlank()) {
            onDone()
            return
        }
        if (!ready) {
            pendingText = text
            pendingDone = onDone
            return
        }
        speakNow(text, onDone)
    }

    private fun speakNow(text: String, onDone: (() -> Unit)?) {
        pendingDone = onDone
        tts.setSpeechRate(rate)
        applyVoice()
        val rc = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE_ID)
        if (rc == TextToSpeech.ERROR) finishUtterance()
    }

    fun stop() {
        pendingText = null
        pendingDone = null
        if (ready) tts.stop()
    }

    fun shutdown() {
        stop()
        tts.shutdown()
    }

    private companion object {
        const val UTTERANCE_ID = "pravix-utterance"
    }
}

@Composable
fun rememberTtsManager(): TtsManager {
    val context = LocalContext.current
    val manager = remember { TtsManager(context) }
    DisposableEffect(manager) {
        onDispose { manager.shutdown() }
    }
    return manager
}

/** Turns a Markdown/LaTeX reply into text that sounds good read aloud. */
fun stripForSpeech(raw: String): String {
    var s = raw
    // Fenced code: announce instead of reading symbols aloud.
    s = Regex("```[a-zA-Z0-9_-]*\\s*\\n?[\\s\\S]*?(```|$)").replace(s, " Code block omitted. ")
    // Display/inline maths -> readable Unicode.
    s = Regex("\\$\\$([\\s\\S]*?)\\$\\$").replace(s) { latexToUnicode(it.groupValues[1]) }
    s = Regex("\\\\\\[([\\s\\S]*?)\\\\\\]").replace(s) { latexToUnicode(it.groupValues[1]) }
    s = Regex("\\\\\\(([\\s\\S]*?)\\\\\\)").replace(s) { latexToUnicode(it.groupValues[1]) }
    s = Regex("\\$([^$\\n]+?)\\$").replace(s) { latexToUnicode(it.groupValues[1]) }
    // Images off, links keep their label.
    s = Regex("!\\[[^\\]]*\\]\\([^)]*\\)").replace(s, "")
    s = Regex("\\[([^\\]]+)\\]\\([^)]*\\)").replace(s, "$1")
    // Line-leading Markdown markers.
    s = s.lines().joinToString("\n") { line ->
        line.trim()
            .removePrefix("# ").removePrefix("## ").removePrefix("### ")
            .removePrefix("> ").removePrefix("- ").removePrefix("* ").removePrefix("+ ")
    }
    // Inline emphasis/code markers, backslashes and table pipes.
    s = s.replace("**", "").replace("__", "").replace("~~", "")
        .replace("`", "").replace("|", ", ").replace("\\", "")
    s = Regex("[*_]{1,2}").replace(s, "")
    return s.replace(Regex("\\s+"), " ").trim()
}
