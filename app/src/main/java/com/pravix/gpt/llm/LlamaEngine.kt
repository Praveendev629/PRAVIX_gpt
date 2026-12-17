package com.pravix.gpt.llm

/**
 * Thin wrapper over the llama.cpp JNI bridge.
 *
 * Threading rules:
 *  - [load] / [unload] must not run while [generate] is in flight.
 *  - [cancel] may be called from any thread.
 *  - [generate] blocks until generation finishes; run it off the main thread.
 */
object LlamaEngine {

    init {
        System.loadLibrary("pravix_native")
    }

    fun load(path: String, nCtx: Int, nThreads: Int): Boolean =
        nativeLoad(path, nCtx, nThreads)

    fun unload() = nativeUnload()

    fun isLoaded(): Boolean = nativeIsLoaded()

    fun cancel() = nativeCancel()

    fun modelInfo(): String = nativeModelInfo()

    fun generate(
        messagesJson: String,
        maxTokens: Int,
        temp: Float,
        topP: Float,
        topK: Int,
        minP: Float,
        repeatPenalty: Float,
        seed: Int,
        listener: TokenListener
    ): String = nativeGenerate(
        messagesJson, maxTokens, temp, topP, topK, minP, repeatPenalty, seed, listener
    )

    private external fun nativeLoad(path: String, nCtx: Int, nThreads: Int): Boolean
    private external fun nativeUnload()
    private external fun nativeIsLoaded(): Boolean
    private external fun nativeCancel()
    private external fun nativeModelInfo(): String
    private external fun nativeGenerate(
        messagesJson: String,
        maxTokens: Int,
        temp: Float,
        topP: Float,
        topK: Int,
        minP: Float,
        repeatPenalty: Float,
        seed: Int,
        listener: TokenListener
    ): String
}
