package com.pravix.gpt.llm

/**
 * Called from the native generation loop. All methods are invoked on the
 * thread that started [LlamaEngine.generate].
 */
interface TokenListener {
    fun onToken(text: String)
    fun onComplete(promptTokens: Int, genTokens: Int, tps: Float)
    fun onError(message: String)
}
