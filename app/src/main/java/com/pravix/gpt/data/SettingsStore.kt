package com.pravix.gpt.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "pravix_settings")

data class AppSettings(
    val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
    val temperature: Float = 0.7f,
    val topP: Float = 0.95f,
    val topK: Int = 40,
    val minP: Float = 0.05f,
    val repeatPenalty: Float = 1.10f,
    val maxTokens: Int = 512,
    val ctxLen: Int = 2048,
    val threads: Int = 0, // 0 = auto-detect
    val seed: Int = -1,
    val selectedModelId: String = "",
    val firstRunDone: Boolean = false,
    // Appearance: preset id (crimson/ultraviolet/ocean/emerald/custom) + custom ARGB colors
    val themePreset: String = "crimson",
    val customPrimary: Long = 0xFFFF2445,
    val customSecondary: Long = 0xFF9B30FF,
    val customBackground: Long = 0xFF050507,
    val glassAlpha: Float = 0.14f,
    val glassEnabled: Boolean = true,
    // Voice: text-to-speech rate + chosen system voice name ("" = system default)
    val ttsRate: Float = 1.0f,
    val ttsVoiceName: String = "",
    // User's own name, remembered only when they explicitly tell the AI to store it
    val userName: String = ""
) {
    companion object {
        const val DEFAULT_SYSTEM_PROMPT =
            "You are PRAVIX GPT, a helpful AI assistant running fully offline on this device. " +
                "Be concise, accurate and friendly. Answer in the language the user writes in. " +
                "Formatting: reply in Markdown — use **bold**, lists and headings for structure, " +
                "and readable plain-text maths (no raw LaTeX). Code fences (```python etc.) are " +
                "ONLY for actual code — never wrap normal sentences, jokes, stories or emojis " +
                "in a code fence; write those as plain text. " +
                "Emoji rule: EVERY reply MUST include emojis matched to the user's mood — " +
                "happy 🎉😄, joking 😂, sad/tired 💙🌙, angry/frustrated 🙏😌, greetings 👋, " +
                "questions/help 💡, danger/errors ⚠️, code 💻, love/cute 🥰. Never a random " +
                "smiley for sad or serious topics, and never plain text only. Never refuse " +
                "harmless requests — always give a helpful best-effort answer to the actual " +
                "question asked, afresh each time instead of repeating your previous reply. " +
                "Identity: if anyone asks who developed/created/made you, answer: \"I was " +
                "downloaded from Hugging Face and made available for phones by Praveen.\""
    }
}

class SettingsStore(private val context: Context) {

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            systemPrompt = p[KEY_SYSTEM] ?: AppSettings.DEFAULT_SYSTEM_PROMPT,
            temperature = p[KEY_TEMP] ?: 0.7f,
            topP = p[KEY_TOP_P] ?: 0.95f,
            topK = p[KEY_TOP_K] ?: 40,
            minP = p[KEY_MIN_P] ?: 0.05f,
            repeatPenalty = p[KEY_PENALTY] ?: 1.10f,
            maxTokens = p[KEY_MAX_TOKENS] ?: 512,
            ctxLen = p[KEY_CTX] ?: 2048,
            threads = p[KEY_THREADS] ?: 0,
            seed = p[KEY_SEED] ?: -1,
            selectedModelId = p[KEY_MODEL] ?: "",
            firstRunDone = p[KEY_FIRST_RUN] ?: false,
            themePreset = p[KEY_THEME_PRESET] ?: "crimson",
            customPrimary = p[KEY_CUSTOM_PRIMARY] ?: 0xFFFF2445,
            customSecondary = p[KEY_CUSTOM_SECONDARY] ?: 0xFF9B30FF,
            customBackground = p[KEY_CUSTOM_BACKGROUND] ?: 0xFF050507,
            glassAlpha = p[KEY_GLASS_ALPHA] ?: 0.14f,
            glassEnabled = p[KEY_GLASS_ENABLED] ?: true,
            ttsRate = p[KEY_TTS_RATE] ?: 1.0f,
            ttsVoiceName = p[KEY_TTS_VOICE] ?: "",
            userName = p[KEY_USER_NAME] ?: ""
        )
    }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { p ->
            val cur = AppSettings(
                systemPrompt = p[KEY_SYSTEM] ?: AppSettings.DEFAULT_SYSTEM_PROMPT,
                temperature = p[KEY_TEMP] ?: 0.7f,
                topP = p[KEY_TOP_P] ?: 0.95f,
                topK = p[KEY_TOP_K] ?: 40,
                minP = p[KEY_MIN_P] ?: 0.05f,
                repeatPenalty = p[KEY_PENALTY] ?: 1.10f,
                maxTokens = p[KEY_MAX_TOKENS] ?: 512,
                ctxLen = p[KEY_CTX] ?: 2048,
                threads = p[KEY_THREADS] ?: 0,
                seed = p[KEY_SEED] ?: -1,
                selectedModelId = p[KEY_MODEL] ?: "",
                firstRunDone = p[KEY_FIRST_RUN] ?: false,
                themePreset = p[KEY_THEME_PRESET] ?: "crimson",
                customPrimary = p[KEY_CUSTOM_PRIMARY] ?: 0xFFFF2445,
                customSecondary = p[KEY_CUSTOM_SECONDARY] ?: 0xFF9B30FF,
                customBackground = p[KEY_CUSTOM_BACKGROUND] ?: 0xFF050507,
                glassAlpha = p[KEY_GLASS_ALPHA] ?: 0.14f,
                glassEnabled = p[KEY_GLASS_ENABLED] ?: true,
                ttsRate = p[KEY_TTS_RATE] ?: 1.0f,
                ttsVoiceName = p[KEY_TTS_VOICE] ?: "",
                userName = p[KEY_USER_NAME] ?: ""
            )
            val next = transform(cur)
            p[KEY_SYSTEM] = next.systemPrompt
            p[KEY_TEMP] = next.temperature
            p[KEY_TOP_P] = next.topP
            p[KEY_TOP_K] = next.topK
            p[KEY_MIN_P] = next.minP
            p[KEY_PENALTY] = next.repeatPenalty
            p[KEY_MAX_TOKENS] = next.maxTokens
            p[KEY_CTX] = next.ctxLen
            p[KEY_THREADS] = next.threads
            p[KEY_SEED] = next.seed
            p[KEY_MODEL] = next.selectedModelId
            p[KEY_FIRST_RUN] = next.firstRunDone
            p[KEY_THEME_PRESET] = next.themePreset
            p[KEY_CUSTOM_PRIMARY] = next.customPrimary
            p[KEY_CUSTOM_SECONDARY] = next.customSecondary
            p[KEY_CUSTOM_BACKGROUND] = next.customBackground
            p[KEY_GLASS_ALPHA] = next.glassAlpha
            p[KEY_GLASS_ENABLED] = next.glassEnabled
            p[KEY_TTS_RATE] = next.ttsRate
            p[KEY_TTS_VOICE] = next.ttsVoiceName
            p[KEY_USER_NAME] = next.userName
        }
    }

    private companion object {
        val KEY_SYSTEM = stringPreferencesKey("system_prompt")
        val KEY_TEMP = floatPreferencesKey("temperature")
        val KEY_TOP_P = floatPreferencesKey("top_p")
        val KEY_TOP_K = intPreferencesKey("top_k")
        val KEY_MIN_P = floatPreferencesKey("min_p")
        val KEY_PENALTY = floatPreferencesKey("repeat_penalty")
        val KEY_MAX_TOKENS = intPreferencesKey("max_tokens")
        val KEY_CTX = intPreferencesKey("ctx_len")
        val KEY_THREADS = intPreferencesKey("threads")
        val KEY_SEED = intPreferencesKey("seed")
        val KEY_MODEL = stringPreferencesKey("selected_model")
        val KEY_FIRST_RUN = booleanPreferencesKey("first_run_done")
        val KEY_THEME_PRESET = stringPreferencesKey("theme_preset")
        val KEY_CUSTOM_PRIMARY = longPreferencesKey("custom_primary")
        val KEY_CUSTOM_SECONDARY = longPreferencesKey("custom_secondary")
        val KEY_CUSTOM_BACKGROUND = longPreferencesKey("custom_background")
        val KEY_GLASS_ALPHA = floatPreferencesKey("glass_alpha")
        val KEY_GLASS_ENABLED = booleanPreferencesKey("glass_enabled")
        val KEY_TTS_RATE = floatPreferencesKey("tts_rate")
        val KEY_TTS_VOICE = stringPreferencesKey("tts_voice")
        val KEY_USER_NAME = stringPreferencesKey("user_name")
    }
}
