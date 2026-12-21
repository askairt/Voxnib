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
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Base64
import java.util.UUID

/**
 * Compose-facing state holder for the in-app AI chat. Drives [McpToolAgent] against the
 * in-process [McpBridgeService.protocol], so no Termux or local HTTP server is required.
 *
 * Streaming text/reasoning is accumulated off the UI thread in a [StreamBuffer] and pushed into
 * Compose state on a fixed cadence ([STREAM_FLUSH_INTERVAL_MS]) instead of once per SSE delta.
 * Providers can emit hundreds of tiny deltas per second (and thinking blocks of 10k+ chars), and
 * one state update per delta froze the chat list.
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
        val streamBuffer = StreamBuffer()

        runJob = scope.launch {
            // Throttled UI pump: snapshots the off-thread buffers on a fixed cadence.
            val pump = launch {
                while (isActive) {
                    delay(STREAM_FLUSH_INTERVAL_MS)
                    flushStream(pending.id, streamBuffer, includeReasoning = cleanSettings.showThinking)
                }
            }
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
                    onEvent = { event -> handleEvent(event, pending.id, usageAtStart, streamBuffer) }
                )
                pump.cancel()
                flushStream(pending.id, streamBuffer, includeReasoning = true)
                messages = messages.map { msg ->
                    if (msg.id != pending.id) return@map msg
                    val text = result.finalText.ifBlank { msg.text }.ifBlank { "(no reply)" }
                    val mergedReasoning = result.reasoning.ifBlank { msg.reasoning }
                    msg.copy(text = text, reasoning = mergedReasoning, toolCalls = result.toolCalls, isPending = false)
                }
            } catch (e: CancellationException) {
                pump.cancel()
                messages = messages.map { msg ->
                    if (msg.id == pending.id) {
                        msg.copy(isPending = false, text = msg.text.ifBlank { "Stopped." })
                    } else {
                        msg
                    }
                }
                throw e
            } catch (e: Exception) {
                pump.cancel()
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
                pump.cancel()
                isRunning = false
                runJob = null
            }
        }
    }

    /**
     * Called from the streaming (IO) thread. Text/reasoning deltas are only appended to the
     * lock-guarded [StreamBuffer] here; the UI pump reads them on the main thread. Rare events
     * hop to the main dispatcher as before.
     */
    private fun handleEvent(
        event: AgentEvent,
        pendingId: String,
        usageAtStart: TokenUsage,
        buffer: StreamBuffer
    ) {
        when (event) {
            is AgentEvent.AssistantDelta -> buffer.appendText(event.text)
            is AgentEvent.AssistantText -> buffer.appendTextBlock(event.text, event.isFinal)
            is AgentEvent.ReasoningDelta -> buffer.appendReasoning(event.text)
            is AgentEvent.Reasoning -> buffer.appendReasoningBlock(event.text)
            is AgentEvent.ToolCalls -> scope.launch {
                messages = messages.map { msg ->
                    if (msg.id != pendingId) msg else msg.copy(toolCalls = event.records)
                }
            }
            is AgentEvent.Usage -> scope.launch {
                sessionUsage = usageAtStart + event.total
            }
            is AgentEvent.StepStarted -> Unit
            is AgentEvent.StreamReset -> buffer.reset()
        }
    }

    /** Pushes a buffered snapshot into the pending message, touching only that one entry. */
    private fun flushStream(pendingId: String, buffer: StreamBuffer, includeReasoning: Boolean) {
        val index = messages.indexOfLast { it.id == pendingId }
        if (index < 0) return
        val current = messages[index]
        val snapshot = buffer.snapshot(includeReasoning)
        val text = snapshot.text
        val reasoning = if (includeReasoning) snapshot.reasoning else current.reasoning
        val pending = if (snapshot.textFinal) false else current.isPending
        if (current.text == text && current.reasoning == reasoning && current.isPending == pending) return
        val copy = messages.toMutableList()
        copy[index] = current.copy(text = text, reasoning = reasoning, isPending = pending)
        messages = copy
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

    /** Snapshot handed to the UI thread. */
    private class Snapshot(val text: String, val reasoning: String, val textFinal: Boolean)

    /**
     * Lock-guarded accumulators for one streaming turn. Deltas arrive on the network thread while
     * the UI pump reads on main, so every access is synchronized; [StringBuilder] appends keep
     * accumulation O(n) instead of copying the whole string per token.
     */
    private class StreamBuffer {
        private val lock = Any()
        private val text = StringBuilder()
        private val reasoning = StringBuilder()
        private var textFinal = false

        fun appendText(delta: String) {
            if (delta.isEmpty()) return
            synchronized(lock) { text.append(delta) }
        }

        fun appendTextBlock(block: String, isFinal: Boolean) {
            if (block.isEmpty()) {
                if (isFinal) synchronized(lock) { textFinal = true }
                return
            }
            synchronized(lock) {
                if (text.isNotEmpty()) text.append("\n\n")
                text.append(block)
                if (isFinal) textFinal = true
            }
        }

        fun appendReasoning(delta: String) {
            if (delta.isEmpty()) return
            synchronized(lock) { reasoning.append(delta) }
        }

        fun appendReasoningBlock(block: String) {
            if (block.isEmpty()) return
            synchronized(lock) {
                if (reasoning.isNotEmpty()) reasoning.append("\n\n")
                reasoning.append(block)
            }
        }

        fun reset() {
            synchronized(lock) {
                text.setLength(0)
                reasoning.setLength(0)
                textFinal = false
            }
        }

        fun snapshot(includeReasoning: Boolean): Snapshot = synchronized(lock) {
            Snapshot(
                text = text.toString(),
                reasoning = if (includeReasoning) reasoning.toString() else "",
                textFinal = textFinal
            )
        }
    }

    companion object {
        /** ~12 UI updates per second is plenty for streaming text and keeps Compose calm. */
        const val STREAM_FLUSH_INTERVAL_MS = 80L

        fun decodeBase64(base64: String): ByteArray? = runCatching {
            Base64.getDecoder().decode(base64)
        }.getOrNull()
    }
}
