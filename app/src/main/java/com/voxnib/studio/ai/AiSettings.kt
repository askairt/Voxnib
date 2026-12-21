package com.voxnib.studio.ai

/**
 * Provider preset describing an OpenAI-compatible endpoint.
 */
data class AiProviderPreset(
    val id: String,
    val label: String,
    val baseUrl: String,
    val defaultModel: String,
    val requiresKey: Boolean = true
)

object AiProviderPresets {
    val OpenAI = AiProviderPreset(
        id = "openai",
        label = "OpenAI",
        baseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4o-mini"
    )
    val OpenRouter = AiProviderPreset(
        id = "openrouter",
        label = "OpenRouter",
        baseUrl = "https://openrouter.ai/api/v1",
        defaultModel = "openai/gpt-4o-mini"
    )
    val DeepSeek = AiProviderPreset(
        id = "deepseek",
        label = "DeepSeek",
        baseUrl = "https://api.deepseek.com/v1",
        defaultModel = "deepseek-chat"
    )
    val TokenHarbor = AiProviderPreset(
        id = "tokenharbor",
        label = "Token Harbor",
        baseUrl = "https://tokenharbor.ai/v1",
        defaultModel = "gpt-4o-mini"
    )
    val Gemini = AiProviderPreset(
        id = "gemini",
        label = "Gemini (OpenAI-compat)",
        baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
        defaultModel = "gemini-2.0-flash"
    )
    val Ollama = AiProviderPreset(
        id = "ollama",
        label = "Ollama / Local",
        baseUrl = "http://127.0.0.1:11434/v1",
        defaultModel = "llava",
        requiresKey = false
    )
    val Custom = AiProviderPreset(
        id = "custom",
        label = "Custom",
        baseUrl = "",
        defaultModel = "",
        requiresKey = false
    )

    val all: List<AiProviderPreset> = listOf(
        OpenAI, OpenRouter, DeepSeek, TokenHarbor, Gemini, Ollama, Custom
    )

    fun findById(id: String?): AiProviderPreset =
        all.firstOrNull { it.id == id } ?: Custom
}

enum class AiVerbosity(val id: String, val label: String, val promptInstruction: String) {
    CONCISE("concise", "Concise", "Be very brief: short confirmation only, no extra commentary."),
    BALANCED("balanced", "Balanced", "Give a short, helpful summary of what you built or changed."),
    VERBOSE("verbose", "Verbose", "Explain your 3D design plan, palette & material choices, key sculpting steps, and verification in detail.");

    companion object {
        fun fromId(id: String?): AiVerbosity =
            entries.firstOrNull { it.id == id } ?: BALANCED
    }
}

enum class AiReasoningEffort(val id: String, val label: String, val apiValue: String?) {
    AUTO("auto", "Auto", null),
    NONE("none", "Off", "none"),
    LOW("low", "Low", "low"),
    MEDIUM("medium", "Medium", "medium"),
    HIGH("high", "High", "high");

    companion object {
        fun fromId(id: String?): AiReasoningEffort =
            entries.firstOrNull { it.id == id } ?: AUTO
    }
}

data class AiSettings(
    val presetId: String = AiProviderPresets.OpenAI.id,
    val baseUrl: String = AiProviderPresets.OpenAI.baseUrl,
    val model: String = AiProviderPresets.OpenAI.defaultModel,
    val apiKey: String = "",
    val systemPromptAddon: String = "",
    val maxToolSteps: Int = DEFAULT_MAX_TOOL_STEPS,
    val temperature: Double = DEFAULT_TEMPERATURE,
    val visionEnabled: Boolean = true,
    val compactToolSet: Boolean = true,
    val showThinking: Boolean = false,
    val verbosity: AiVerbosity = AiVerbosity.BALANCED,
    val voxelCraftGuide: Boolean = true,
    val proMode: Boolean = false,
    val reasoningEffort: AiReasoningEffort = AiReasoningEffort.AUTO
) {
    fun sanitized(): AiSettings {
        val (baseWithoutInlineKey, inlineKey) = AiEndpoints.splitInlineKey(baseUrl)
        val effectiveKey = apiKey.trim().ifBlank { inlineKey }
        return copy(
            presetId = presetId.ifBlank { AiProviderPresets.Custom.id },
            baseUrl = AiEndpoints.normalizeBaseUrl(baseWithoutInlineKey),
            model = AiEndpoints.normalizeModelId(model),
            apiKey = effectiveKey,
            systemPromptAddon = systemPromptAddon.trim(),
            maxToolSteps = maxToolSteps.coerceIn(MIN_TOOL_STEPS, MAX_TOOL_STEPS),
            temperature = temperature.coerceIn(MIN_TEMPERATURE, MAX_TEMPERATURE)
        )
    }

    fun isLocalEndpoint(): Boolean {
        val host = runCatching { java.net.URI(baseUrl.trim()).host }.getOrNull()?.lowercase() ?: return false
        return host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2" || host == "0.0.0.0"
    }

    companion object {
        const val DEFAULT_MAX_TOOL_STEPS = 12
        const val MIN_TOOL_STEPS = 1
        const val MAX_TOOL_STEPS = 30
        const val DEFAULT_TEMPERATURE = 0.7
        const val MIN_TEMPERATURE = 0.0
        const val MAX_TEMPERATURE = 1.5
    }
}

enum class ToolCallStatus { RUNNING, OK, ERROR }

data class ToolCallRecord(
    val id: String,
    val name: String,
    val argsJson: String,
    val status: ToolCallStatus = ToolCallStatus.RUNNING,
    val summary: String = "",
    val resultPreview: String = "",
    val pngBytes: ByteArray? = null
) {
    fun hasImage(): Boolean = pngBytes != null && pngBytes.isNotEmpty()
}

data class TokenUsage(
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val totalTokens: Int = 0
) {
    operator fun plus(other: TokenUsage): TokenUsage = TokenUsage(
        promptTokens = promptTokens + other.promptTokens,
        completionTokens = completionTokens + other.completionTokens,
        totalTokens = totalTokens + other.totalTokens
    )

    fun isEmpty(): Boolean = promptTokens == 0 && completionTokens == 0 && totalTokens == 0
}

enum class ChatRole { USER, ASSISTANT, SYSTEM }

data class ChatMessage(
    val id: String,
    val role: ChatRole,
    val text: String = "",
    val reasoning: String = "",
    val toolCalls: List<ToolCallRecord> = emptyList(),
    val pngBytes: ByteArray? = null,
    val isError: Boolean = false,
    val isPending: Boolean = false
)
