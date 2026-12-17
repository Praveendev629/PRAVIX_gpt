package com.pravix.gpt.data

/**
 * Curated GGUF models from Hugging Face, verified to exist and sized for
 * on-device use. Ordered by device RAM tier â€” the app recommends one tier
 * based on the phone's total memory.
 */
enum class ModelTier(val label: String, val ramHint: String) {
    TINY("Tiny", "2â€“3 GB RAM"),
    SMALL("Small", "4 GB RAM"),
    MEDIUM("Medium", "6 GB RAM"),
    LARGE("Large", "8 GB RAM+");
}

data class ModelSpec(
    val id: String,
    val name: String,
    val family: String,
    val repo: String,
    val file: String,
    val sizeBytes: Long,
    val tier: ModelTier,
    val minRamBytes: Long,
    val description: String
) {
    val downloadUrl: String
        get() = "https://huggingface.co/$repo/resolve/main/$file"

    fun prettySize(): String {
        val mb = sizeBytes / (1024.0 * 1024.0)
        return if (mb >= 1024) String.format("%.2f GB", mb / 1024.0)
        else String.format("%.0f MB", mb)
    }
}

object ModelCatalog {

    val all: List<ModelSpec> = listOf(
        ModelSpec(
            id = "smollm2-360m",
            name = "SmolLM2 360M Instruct",
            family = "SmolLM2",
            repo = "HuggingFaceTB/SmolLM2-360M-Instruct-GGUF",
            file = "smollm2-360m-instruct-q8_0.gguf",
            sizeBytes = 386_404_992L,
            tier = ModelTier.TINY,
            minRamBytes = 2L * 1024 * 1024 * 1024,
            description = "Ultra-light. Best for old 2â€“3 GB phones, quick replies."
        ),
        ModelSpec(
            id = "qwen2.5-0.5b",
            name = "Qwen2.5 0.5B Instruct",
            family = "Qwen",
            repo = "Qwen/Qwen2.5-0.5B-Instruct-GGUF",
            file = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
            sizeBytes = 491_400_032L,
            tier = ModelTier.TINY,
            minRamBytes = 2L * 1024 * 1024 * 1024,
            description = "Tiny multilingual chat model. Strong for its size."
        ),
        ModelSpec(
            id = "qwen3-0.6b",
            name = "Qwen3 0.6B",
            family = "Qwen3",
            repo = "unsloth/Qwen3-0.6B-GGUF",
            file = "Qwen3-0.6B-Q4_K_M.gguf",
            sizeBytes = 396_705_472L,
            tier = ModelTier.SMALL,
            minRamBytes = 3L * 1024 * 1024 * 1024,
            description = "Fast modern 0.6B. Great balance on 3â€“4 GB devices."
        ),
        ModelSpec(
            id = "llama3.2-1b",
            name = "Llama 3.2 1B Instruct",
            family = "Llama",
            repo = "bartowski/Llama-3.2-1B-Instruct-GGUF",
            file = "Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            sizeBytes = 807_694_464L,
            tier = ModelTier.SMALL,
            minRamBytes = 4L * 1024 * 1024 * 1024,
            description = "Reliable 1B assistant. ~15â€“20 tok/s on modern phones."
        ),
        ModelSpec(
            id = "qwen2.5-1.5b",
            name = "Qwen2.5 1.5B Instruct",
            family = "Qwen",
            repo = "Qwen/Qwen2.5-1.5B-Instruct-GGUF",
            file = "qwen2.5-1.5b-instruct-q4_k_m.gguf",
            sizeBytes = 1_117_320_736L,
            tier = ModelTier.MEDIUM,
            minRamBytes = 5L * 1024 * 1024 * 1024,
            description = "Best all-rounder for 6 GB phones. Solid reasoning."
        ),
        ModelSpec(
            id = "qwen3-1.7b",
            name = "Qwen3 1.7B",
            family = "Qwen3",
            repo = "unsloth/Qwen3-1.7B-GGUF",
            file = "Qwen3-1.7B-Q4_K_M.gguf",
            sizeBytes = 1_107_409_472L,
            tier = ModelTier.MEDIUM,
            minRamBytes = 5L * 1024 * 1024 * 1024,
            description = "Newer 1.7B with thinking mode. Strong quality/speed."
        ),
        ModelSpec(
            id = "llama3.2-3b",
            name = "Llama 3.2 3B Instruct",
            family = "Llama",
            repo = "bartowski/Llama-3.2-3B-Instruct-GGUF",
            file = "Llama-3.2-3B-Instruct-Q4_K_M.gguf",
            sizeBytes = 2_019_377_696L,
            tier = ModelTier.LARGE,
            minRamBytes = 8L * 1024 * 1024 * 1024,
            description = "Quality 3B for 8 GB phones. Best English assistant."
        ),
        ModelSpec(
            id = "qwen2.5-3b",
            name = "Qwen2.5 3B Instruct",
            family = "Qwen",
            repo = "Qwen/Qwen2.5-3B-Instruct-GGUF",
            file = "qwen2.5-3b-instruct-q4_k_m.gguf",
            sizeBytes = 2_104_932_768L,
            tier = ModelTier.LARGE,
            minRamBytes = 8L * 1024 * 1024 * 1024,
            description = "Multilingual 3B. Great reasoning at 8 GB+ RAM."
        )
    )

    fun byId(id: String?): ModelSpec? = all.find { it.id == id }

    /** Picks the tier that comfortably fits the device's total RAM. */
    fun recommendedTier(totalRamBytes: Long): ModelTier = when {
        totalRamBytes < 35L * 1024 * 1024 * 1024 / 10 -> ModelTier.TINY   // < 3.5 GB
        totalRamBytes < 55L * 1024 * 1024 * 1024 / 10 -> ModelTier.SMALL  // < 5.5 GB
        totalRamBytes < 75L * 1024 * 1024 * 1024 / 10 -> ModelTier.MEDIUM // < 7.5 GB
        else -> ModelTier.LARGE
    }

    fun forTier(tier: ModelTier): List<ModelSpec> = all.filter { it.tier == tier }
}
