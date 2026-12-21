package com.voxnib.studio.ai

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.voxnib.studio.mcp.McpBridgeService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Base64
import java.util.UUID

/**
 * Compose-facing state holder for the in-app AI chat. Drives [McpToolAgent] against the
 * in-process [McpBridgeService.protocol], so no Termux or local HTTP server is required.
 */
class AiChatViewModel {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val client = OpenAiCompatClient()
    private var runJob: Job? = null
    private var appContext: Context? = null

    var settings by mutableStateOf(AiSettings())
        private set

    var messages by mutableStateOf<List<ChatMessage>>(emptyList())
        private set

    var isRunning by mutableStateOf(false)
        private set

    var sessionUsage by mutableStateOf(TokenUsage())
        private set

    var errorMessage by mutableStateOf<String?>(null)
        private set

    var fetchedModels by mutableStateOf<List<String>>(emptyList())
        private set

    var modelFetchStatus by mutableStateOf<String?>(null)
        private set

    var modelsLoading by mutableStateOf(false)
        private set

    fun initialize(context: Context) {
        if (appContext != null) return
        val appCtx = context.applicationContext
        appContext = appCtx
        settings = AiSettingsStore.load(appCtx)
    }

    fun updateSettings(newSettings: AiSettings) {
        settings = newSettings.sanitized()
        appContext?.let { AiSettingsStore.save(it, settings) }
    }

    fun clearError() {
        errorMessage = null
    }

    fun clearChat() {
        stop()
        messages = emptyList()
        sessionUsage = TokenUsage()
        errorMessage = null
    }

    fun stop() {
        client.cancel()
        runJob?.cancel()
        runJob = null
        isRunning = false
        messages = messages.map { msg ->
            if (msg.isPending) {
                msg.copy(isPending = false, text = msg.text.ifBlank { "Stopped." })
            } else {
                msg
            }
        }
    }

    fun testAndFetchModels(candidate: AiSettings = settings) {
        val clean = candidate.sanitized()
        if (clean.baseUrl.isBlank()) {
            modelFetchStatus = "Enter a Base URL first."
            return
        }
        modelsLoading = true
        modelFetchStatus = "Testing connection…"
        scope.launch {
            try {
                val models = client.listModels(clean.baseUrl, clean.apiKey)
                fetchedModels = models
                // Persist working connection details immediately so backing out won't drop the API key.
                if (models.isNotEmpty()) {
                    updateSettings(clean)
                }
                modelFetchStatus = if (models.isEmpty()) {
                    "Connected, but the provider returned no models."
                } else {
                    "Connected & saved · ${models.size} models available"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fetchedModels = emptyList()
                modelFetchStatus = e.message ?: "Connection failed"
            } finally {
                modelsLoading = false
            }
        }
    }

    fun send(rawText: String, attachViewportPng: Boolean = false) {
        val prompt = rawText.trim()
        if (prompt.isEmpty() || isRunning) return
        errorMessage = null
        val cleanSettings = settings.sanitized()
        if (cleanSettings.baseUrl.isBlank() || cleanSettings.model.isBlank()) {
            errorMessage = "Set a Base URL and Model in AI Settings first."
            return
        }
        val preset = AiProviderPresets.findById(cleanSettings.presetId)
        if (cleanSettings.apiKey.isBlank() && preset.requiresKey && !cleanSettings.isLocalEndpoint()) {
            errorMessage = "Add your API key in AI Settings (or pick Ollama / Local)."
            return
        }

        val history = messages.filter { !it.isPending && !it.isError && it.text.isNotBlank() }
        val userMsg = ChatMessage(id = newId(), role = ChatRole.USER, text = prompt)
        val pending = ChatMessage(id = newId(), role = ChatRole.ASSISTANT, text = "", isPending = true)
        messages = messages + userMsg + pending
        isRunning = true
        val usageAtStart = sessionUsage

        runJob = scope.launch {
            try {
                val viewportPng = if (attachViewportPng) exportViewportPngBase64() else null
                if (viewportPng != null) {
                    val bytes = decodeBase64(viewportPng)
                    if (bytes != null) {
                        messages = messages.map { msg ->
                            if (msg.id == userMsg.id) msg.copy(pngBytes = bytes) else msg
                        }
                    }
                }
                val agent = McpToolAgent(client, McpBridgeService.protocol, cleanSettings)
                val result = agent.run(
                    history = history,
                    userPrompt = prompt,
                    attachedPngBase64 = viewportPng,
                    onEvent = { event ->
                        scope.launch { handleEvent(event, pending.id, usageAtStart) }
                    }
                )
                messages = messages.map { msg ->
                    if (msg.id != pending.id) return@map msg
                    val text = result.finalText.ifBlank { msg.text }.ifBlank { "(no reply)" }
                    val mergedReasoning = result.reasoning.ifBlank { msg.reasoning }
                    msg.copy(text = text, reasoning = mergedReasoning, toolCalls = result.toolCalls, isPending = false)
                }
            } catch (e: CancellationException) {
                messages = messages.map { msg ->
                    if (msg.id == pending.id) {
                        msg.copy(isPending = false, text = msg.text.ifBlank { "Stopped." })
                    } else {
                        msg
                    }
                }
                throw e
            } catch (e: Exception) {
                val message = e.message ?: "Request failed"
                errorMessage = message
                messages = messages.map { msg ->
                    if (msg.id != pending.id) return@map msg
                    msg.copy(
                        isPending = false,
                        isError = true,
                        text = if (msg.text.isBlank()) message else msg.text + "\n\n$message"
                    )
                }
            } finally {
                isRunning = false
                runJob = null
            }
        }
    }

    private fun handleEvent(event: AgentEvent, pendingId: String, usageAtStart: TokenUsage) {
        when (event) {
            is AgentEvent.AssistantText -> {
                messages = messages.map { msg ->
                    if (msg.id != pendingId) return@map msg
                    val merged = if (msg.text.isBlank()) event.text else msg.text + "\n\n" + event.text
                    msg.copy(text = merged, isPending = !event.isFinal)
                }
            }
            is AgentEvent.AssistantDelta -> {
                messages = messages.map { msg ->
                    if (msg.id != pendingId) return@map msg
                    msg.copy(text = msg.text + event.text)
                }
            }
            is AgentEvent.Reasoning -> {
                messages = messages.map { msg ->
                    if (msg.id != pendingId) return@map msg
                    val merged = if (msg.reasoning.isBlank()) event.text else msg.reasoning + "\n\n" + event.text
                    msg.copy(reasoning = merged)
                }
            }
            is AgentEvent.ReasoningDelta -> {
                messages = messages.map { msg ->
                    if (msg.id != pendingId) return@map msg
                    msg.copy(reasoning = msg.reasoning + event.text)
                }
            }
            is AgentEvent.ToolCalls -> {
                messages = messages.map { msg ->
                    if (msg.id != pendingId) msg else msg.copy(toolCalls = event.records)
                }
            }
            is AgentEvent.Usage -> {
                sessionUsage = usageAtStart + event.total
            }
            is AgentEvent.StepStarted -> Unit
        }
    }

    private fun exportViewportPngBase64(): String? {
        val reply = McpBridgeService.protocol.handleJsonRpc(
            McpOpenAiSchemaConverter.buildToolCallRpc(
                900_000L,
                "render_view",
                "{\"width\":512,\"height\":512,\"yaw\":45,\"pitch\":28}"
            )
        )
        val result = McpOpenAiSchemaConverter.extractToolResult(reply)
        return result.images.firstOrNull { it.isPng() }?.base64Data
    }

    private fun newId(): String = UUID.randomUUID().toString()

    companion object {
        fun decodeBase64(base64: String): ByteArray? = runCatching {
            Base64.getDecoder().decode(base64)
        }.getOrNull()
    }
}
