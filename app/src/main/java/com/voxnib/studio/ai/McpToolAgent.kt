package com.voxnib.studio.ai

import com.voxnib.studio.mcp.McpProtocol
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import org.json.JSONObject

sealed interface AgentEvent {
    data class AssistantText(val text: String, val isFinal: Boolean) : AgentEvent
    data class AssistantDelta(val text: String) : AgentEvent
    data class Reasoning(val text: String) : AgentEvent
    data class ReasoningDelta(val text: String) : AgentEvent
    data class ToolCalls(val records: List<ToolCallRecord>) : AgentEvent
    data class Usage(val total: TokenUsage) : AgentEvent
    data class StepStarted(val step: Int) : AgentEvent

    /** The current step's stream dropped and is being retried from scratch. */
    data class StreamReset(val reason: String) : AgentEvent
}

data class AgentRunResult(
    val finalText: String,
    val assistantTurns: List<String>,
    val toolCalls: List<ToolCallRecord>,
    val usage: TokenUsage,
    val steps: Int,
    val stoppedByCircuitBreaker: Boolean,
    val stoppedByStepLimit: Boolean,
    val reasoning: String = ""
)

/**
 * Bounded tool-calling loop that lets an OpenAI-compatible model drive Voxnib's in-process MCP
 * tools ([McpProtocol]) without any local HTTP server or Termux.
 */
class McpToolAgent(
    private val client: OpenAiChatClient,
    private val protocol: McpProtocol,
    private val settings: AiSettings,
    private val retryDelaysMs: List<Long> = PRO_MODE_RETRY_DELAYS_MS
) {
    private val toolDefs: List<OpenAiToolDef> by lazy {
        McpOpenAiSchemaConverter.convertTools(
            protocol.getToolsJson(),
            compact = settings.compactToolSet && !settings.proMode
        )
    }

    fun buildSystemPrompt(): String {
        val modelContext = buildModelContextSummary(protocol)
        return buildString {
            appendLine("You are Voxnib AI, an expert 3D voxel artist driving Voxnib's live 3D viewport on Android through Voxnib MCP tools.")
            appendLine("Rules:")
            appendLine("- Prefer `fill_box`, `fill_sphere`, `fill_cylinder`, `set_voxels`, and `batch_calls` for multi-step builds: `batch_calls` executes as ONE Undo step.")
            appendLine("- Coordinates are integer voxels `(x, y, z)` with Y pointing up, `0 <= x < sizeX`, `0 <= y < sizeY`, `0 <= z < sizeZ`.")
            appendLine("- Colors are palette indices `1..255` (`0` = empty/erase). Use `set_palette` or `update_palette_entry` for `#RRGGBB` hex colors and `set_material` for `matte`, `metal`, or `emissive`.")
            appendLine("- Call `render_view` (e.g. `yaw=45, pitch=28`) to visually verify your 3D model before you finish.")
            appendLine("- Only call the provided tools with valid arguments; never invent tool names.")
            appendLine("- Response style: ${settings.verbosity.promptInstruction}")
            if (settings.proMode) {
                appendLine()
                appendLine(PRO_MODE_GUIDE)
            }
            if (settings.voxelCraftGuide) {
                appendLine()
                appendLine(VOXEL_CRAFT_GUIDE)
            }
            if (modelContext.isNotBlank()) {
                appendLine()
                appendLine("Live model:")
                appendLine(modelContext)
            }
            if (settings.systemPromptAddon.isNotBlank()) {
                appendLine()
                appendLine(settings.systemPromptAddon)
            }
        }.trim()
    }

    suspend fun run(
        history: List<ChatMessage> = emptyList(),
        userPrompt: String,
        attachedPngBase64: String? = null,
        onEvent: (AgentEvent) -> Unit = {}
    ): AgentRunResult {
        val cleanSettings = settings.sanitized()
        val effectiveMaxToolSteps = if (cleanSettings.proMode) {
            maxOf(cleanSettings.maxToolSteps, PRO_MODE_MIN_TOOL_STEPS)
        } else {
            cleanSettings.maxToolSteps
        }
        val messages = ArrayList<OpenAiMessage>()
        messages.add(OpenAiMessage.system(buildSystemPrompt()))
        for (msg in history) {
            when (msg.role) {
                ChatRole.USER -> if (msg.text.isNotBlank()) {
                    messages.add(OpenAiMessage.user(msg.text, msg.pngBytes?.let { encodePngBase64(it) }))
                }
                ChatRole.ASSISTANT -> if (msg.text.isNotBlank()) {
                    messages.add(OpenAiMessage.assistant(msg.text, emptyList()))
                }
                ChatRole.SYSTEM -> Unit
            }
        }
        messages.add(OpenAiMessage.user(userPrompt, attachedPngBase64))

        val assistantTurns = ArrayList<String>()
        val reasoningTurns = ArrayList<String>()
        val allRecords = ArrayList<ToolCallRecord>()
        var usageTotal = TokenUsage()
        var steps = 0
        var identicalFailures = 0
        var lastFailedSignature: String? = null
        var stoppedByCircuitBreaker = false
        var stoppedByStepLimit = false
        var finalText = ""

        while (steps < effectiveMaxToolSteps) {
            currentCoroutineContext().ensureActive()
            steps++
            onEvent(AgentEvent.StepStarted(steps))

            val streamedText = StringBuilder()
            val streamedReasoning = StringBuilder()
            val response = chatWithRetry(
                request = ChatRequest(
                    baseUrl = cleanSettings.baseUrl,
                    apiKey = cleanSettings.apiKey,
                    model = cleanSettings.model,
                    messages = messages.toList(),
                    tools = if (toolDefs.isEmpty()) emptyList() else toolDefs,
                    temperature = cleanSettings.temperature,
                    reasoningEffort = cleanSettings.reasoningEffort.apiValue
                ),
                onRetry = {
                    streamedText.setLength(0)
                    streamedReasoning.setLength(0)
                    onEvent(AgentEvent.StreamReset("Network dropped, retrying request…"))
                },
                onDelta = { textDelta, reasoningDelta ->
                    if (reasoningDelta.isNotEmpty()) {
                        streamedReasoning.append(reasoningDelta)
                        onEvent(AgentEvent.ReasoningDelta(reasoningDelta))
                    }
                    if (textDelta.isNotEmpty()) {
                        streamedText.append(textDelta)
                        onEvent(AgentEvent.AssistantDelta(textDelta))
                    }
                }
            )
            usageTotal = usageTotal + response.usage
            onEvent(AgentEvent.Usage(usageTotal))

            val stepReasoning = response.reasoning?.trim().orEmpty()
            if (stepReasoning.isNotEmpty()) {
                reasoningTurns.add(stepReasoning)
                if (streamedReasoning.isEmpty()) {
                    onEvent(AgentEvent.Reasoning(stepReasoning))
                }
            }

            val content = response.content?.trim().orEmpty()
            if (content.isNotEmpty()) {
                assistantTurns.add(content)
                if (streamedText.isEmpty()) {
                    onEvent(AgentEvent.AssistantText(content, isFinal = response.toolCalls.isEmpty()))
                }
            }

            if (response.toolCalls.isEmpty()) {
                if (content.isNotEmpty()) messages.add(OpenAiMessage.assistant(content, emptyList()))
                finalText = content
                return AgentRunResult(
                    finalText = finalText,
                    assistantTurns = assistantTurns,
                    toolCalls = allRecords.toList(),
                    usage = usageTotal,
                    steps = steps,
                    stoppedByCircuitBreaker = false,
                    stoppedByStepLimit = false,
                    reasoning = reasoningTurns.joinToString("\n\n")
                )
            }

            messages.add(OpenAiMessage.assistant(content.ifEmpty { null }, response.toolCalls))

            val stepImages = ArrayList<Pair<String, ByteArray>>()
            for (call in response.toolCalls) {
                currentCoroutineContext().ensureActive()
                val runningRecord = ToolCallRecord(
                    id = call.id,
                    name = call.name,
                    argsJson = call.argumentsJson,
                    status = ToolCallStatus.RUNNING,
                    summary = McpOpenAiSchemaConverter.summarizeArgs(call.argumentsJson)
                )
                allRecords.add(runningRecord)
                onEvent(AgentEvent.ToolCalls(allRecords.toList()))

                val rpcReply = protocol.handleJsonRpc(
                    McpOpenAiSchemaConverter.buildToolCallRpc(
                        id = allRecords.size.toLong(),
                        name = call.name,
                        argumentsJson = call.argumentsJson
                    )
                )
                val toolResult = McpOpenAiSchemaConverter.extractToolResult(rpcReply)
                val pngBytes = toolResult.firstPngBytes()
                val finishedRecord = runningRecord.copy(
                    status = if (toolResult.isError) ToolCallStatus.ERROR else ToolCallStatus.OK,
                    summary = toolResult.summaryLine(),
                    resultPreview = toolResult.summaryLine(600),
                    pngBytes = pngBytes
                )
                val idx = allRecords.indexOfLast { it.id == call.id && it.status == ToolCallStatus.RUNNING }
                if (idx >= 0) allRecords[idx] = finishedRecord else allRecords.add(finishedRecord)
                onEvent(AgentEvent.ToolCalls(allRecords.toList()))

                val modelText = buildModelFacingResult(call.name, toolResult)
                messages.add(OpenAiMessage.tool(call.id, modelText))

                if (pngBytes != null && pngBytes.isNotEmpty()) {
                    stepImages.add(call.name to pngBytes)
                }

                if (toolResult.isError) {
                    val signature = "${call.name}:${call.argumentsJson}"
                    if (signature == lastFailedSignature) {
                        identicalFailures++
                    } else {
                        lastFailedSignature = signature
                        identicalFailures = 1
                    }
                } else {
                    lastFailedSignature = null
                    identicalFailures = 0
                }
            }

            if (cleanSettings.visionEnabled && stepImages.isNotEmpty()) {
                val first = stepImages.first()
                val note = buildString {
                    append("Rendered 3D preview from `render_view`/tool output (call: ${first.first}). Inspect the silhouette, proportions, grounding, and back/side depth, and refine if anything looks wrong.")
                    if (stepImages.size > 1) {
                        append(" ${stepImages.size} images were rendered; showing the first one.")
                    }
                }
                messages.add(OpenAiMessage.user(note, encodePngBase64(first.second)))
            }

            if (identicalFailures >= CIRCUIT_BREAKER_THRESHOLD) {
                stoppedByCircuitBreaker = true
                val note = "Stopped after $CIRCUIT_BREAKER_THRESHOLD identical failed tool calls (${lastFailedSignature?.substringBefore(":")}). Check the tool arguments or your settings and try again."
                assistantTurns.add(note)
                onEvent(AgentEvent.AssistantText(note, isFinal = true))
                finalText = note
                break
            }
        }

        if (!stoppedByCircuitBreaker) {
            stoppedByStepLimit = true
            val note = if (steps >= effectiveMaxToolSteps) {
                "Stopped after reaching the max tool steps limit ($effectiveMaxToolSteps). Raise Max Steps in AI Settings to continue."
            } else {
                "Stopped."
            }
            if (assistantTurns.isEmpty()) {
                assistantTurns.add(note)
                onEvent(AgentEvent.AssistantText(note, isFinal = true))
            }
            if (finalText.isBlank()) finalText = assistantTurns.lastOrNull().orEmpty()
        }

        return AgentRunResult(
            finalText = finalText,
            assistantTurns = assistantTurns,
            toolCalls = allRecords.toList(),
            usage = usageTotal,
            steps = steps,
            stoppedByCircuitBreaker = stoppedByCircuitBreaker,
            stoppedByStepLimit = stoppedByStepLimit,
            reasoning = reasoningTurns.joinToString("\n\n")
        )
    }

    /**
     * Streams one completion. In Pro Mode a transient socket drop is retried up to
     * [retryDelaysMs].size times with the given backoff; the caller resets its buffers via [onRetry]
     * so the retried stream is not appended twice.
     */
    private suspend fun chatWithRetry(
        request: ChatRequest,
        onRetry: () -> Unit,
        onDelta: (textDelta: String, reasoningDelta: String) -> Unit
    ): ChatResponse {
        val maxRetries = if (settings.proMode) retryDelaysMs.size else 0
        var attempt = 0
        while (true) {
            try {
                return client.chatCompletionStream(request, onDelta)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (attempt >= maxRetries || !isTransientNetworkError(e)) throw e
                val waitMs = retryDelaysMs[attempt]
                attempt++
                onRetry()
                delay(waitMs)
            }
        }
    }

    private fun buildModelFacingResult(toolName: String, result: McpToolResult): String {
        val text = result.text.trim()
        val hasImage = result.images.isNotEmpty()
        val body = when {
            text.isNotEmpty() -> text
            hasImage -> "{\"ok\":true,\"image\":true}"
            else -> "{\"ok\":true}"
        }
        val bounded = if (body.length > MAX_TOOL_RESULT_CHARS) {
            body.take(MAX_TOOL_RESULT_CHARS) + "…[truncated]"
        } else {
            body
        }
        return if (hasImage) {
            "$bounded\n[image attached separately]"
        } else {
            bounded
        }
    }

    companion object {
        const val CIRCUIT_BREAKER_THRESHOLD = 3
        const val MAX_TOOL_RESULT_CHARS = 4000
        const val PRO_MODE_MIN_TOOL_STEPS = 16
        val PRO_MODE_RETRY_DELAYS_MS: List<Long> = listOf(1_000L, 2_000L)

        private val TRANSIENT_NETWORK_MARKERS = listOf(
            "software caused connection abort",
            "connection reset",
            "connection abort",
            "connection closed",
            "broken pipe",
            "timed out",
            "timeout",
            "unexpected end of stream",
            "socket closed",
            "stream closed"
        )
        private val EOF_PATTERN = Regex("\\beof\\b")

        /** True when a failure looks like a dropped socket rather than an HTTP/API error. */
        internal fun isTransientNetworkError(error: Throwable): Boolean {
            val message = generateSequence(error) { it.cause }
                .mapNotNull { it.message }
                .joinToString(" ")
                .lowercase()
            if (message.isBlank()) return false
            if (TRANSIENT_NETWORK_MARKERS.any { message.contains(it) }) return true
            return EOF_PATTERN.containsMatchIn(message)
        }

        const val PRO_MODE_GUIDE: String = """Pro Mode workflow:
1. Plan before sculpting: pick a hue-shifted palette with PBR materials (`matte`/`metal`/`emissive`), a readable 3D silhouette, and a named layer stack (e.g. Base / Structure / Details / Lights).
2. Prefer `render_procedural_animation` for multi-layer scenes, smooth primitives (`box`, `sphere`, `ellipsoid`, `cylinder`, `cone`, `pyramid`, `line`), and multi-frame animations (`bounceY`, `offset`, `scale`, `rotateY90`, `visible`). Refine fine details afterwards with `set_voxels` / `paint_voxels` / `batch_calls`.
3. After rendering, call `render_view` from at least two angles (e.g. hero `yaw=45, pitch=28` and opposite `yaw=-135, pitch=24`) to inspect silhouette, grounding, depth, and materials.
4. Patch weak proportions, floating voxels, or flat faces in one clean pass before finishing."""

        const val VOXEL_CRAFT_GUIDE: String = """3D Voxel Craft & Quality Rules:
1. Volume & Grounding:
   - Stay comfortably inside the model bounds (`0..sizeX-1`, `0..sizeY-1`, `0..sizeZ-1`) with a 1–2 voxel margin on sides and top so props never clip.
   - Ground characters, buildings, and furniture solidly on `y=0` (or a clear floor/base slab) so nothing floats awkwardly.
2. Silhouette & Proportions:
   - Build primary massing first using `fill_box`, `fill_sphere`, and `fill_cylinder`, then carve recesses, bevels, and add secondary details with `set_voxels`.
   - Give structures real depth (2+ voxels thick walls, overhanging roofs, inset windows, trim ledges) instead of flat single-voxel planes.
3. Palette & Materials:
   - Use a cohesive limited palette (2–3 shades per material: shadow/trim, base, highlight). Hue-shift shadows cooler and highlights warmer; avoid flat pure-black/gray.
   - Use `set_material` to elevate realism: `metal` for armor/trim/blades, `emissive` for lanterns/windows/gems/lava (subtle emission `0.8–1.8`), `matte` for wood/stone/cloth.
4. Symmetry & Layers:
   - Use `set_symmetry` (e.g. `x=true`) or `mirrorX=true` for bilateral characters/vehicles/buildings to cut tool calls in half and keep geometry clean.
   - Organize multi-part scenes on named layers (`add_layer`: e.g. Base, Walls, Props, Lights) so edits stay easy to tweak.
5. Animation (when requested):
   - Duplicate the previous frame (`add_frame(duplicate=true)`) and apply subtle volume-preserving motion (bobbing, wing flaps, flickering lights).
6. Multi-Angle Self-Critique:
   - After building, call `render_view` from a hero angle (`yaw=45, pitch=28`) and, for complex 3D forms, a rear/opposite angle (`yaw=-135, pitch=24`). Check for floating parts, holes, clipping, muddy contrast, or flat faces, then polish in one clean `batch_calls` pass."""

        fun encodePngBase64(bytes: ByteArray): String =
            java.util.Base64.getEncoder().encodeToString(bytes)

        /**
         * Builds a compact, token-cheap description of the live 3D voxel model by calling the
         * `get_model_info` MCP tool through the in-process protocol.
         */
        fun buildModelContextSummary(protocol: McpProtocol): String {
            val reply = protocol.handleJsonRpc(
                McpOpenAiSchemaConverter.buildToolCallRpc(0L, "get_model_info", "{}")
            )
            val text = McpOpenAiSchemaConverter.extractToolResult(reply).text
            if (text.isBlank()) return ""
            val info = runCatching { JSONObject(text) }.getOrNull() ?: return ""
            val sizeX = info.optInt("sizeX", 0)
            val sizeY = info.optInt("sizeY", 0)
            val sizeZ = info.optInt("sizeZ", 0)
            val nonEmpty = info.optInt("nonEmptyVoxels", 0)
            val activeFrame = info.optInt("activeFrameIndex", 0)
            val frameCount = info.optInt("frameCount", 1)
            val activeLayer = info.optInt("activeLayerIndex", 0)
            val layerCount = info.optInt("layerCount", 1)
            val layers = info.optJSONArray("layers")
            val layerNames = ArrayList<String>()
            if (layers != null) {
                for (i in 0 until minOf(layers.length(), 8)) {
                    val l = layers.optJSONObject(i) ?: continue
                    layerNames.add("${l.optString("name", "Layer ${i + 1}")}${if (l.optBoolean("visible", true)) "" else "(hidden)"}")
                }
            }
            val paletteColors = readPalettePreview(protocol)
            return buildString {
                append("Volume: ${sizeX}×${sizeY}×${sizeZ} voxels ($nonEmpty filled), ")
                append("active frame ${activeFrame + 1}/$frameCount, active layer ${activeLayer + 1}/$layerCount")
                if (layerNames.isNotEmpty()) append(", layers=[${layerNames.joinToString(", ")}]")
                if (paletteColors.isNotEmpty()) {
                    append(", palette[1..${paletteColors.size}]=[${paletteColors.joinToString(", ")}]")
                }
            }
        }

        private fun readPalettePreview(protocol: McpProtocol): List<String> {
            val rpc = JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", 0L)
                .put("method", "resources/read")
                .put("params", JSONObject().put("uri", "voxnib://model/palette"))
                .toString()
            val reply = protocol.handleJsonRpc(rpc) ?: return emptyList()
            return runCatching {
                val contents = JSONObject(reply).optJSONObject("result")?.optJSONArray("contents") ?: return emptyList()
                val text = contents.optJSONObject(0)?.optString("text", "").orEmpty()
                val colors = JSONObject(text).optJSONArray("colors") ?: return emptyList()
                val out = ArrayList<String>()
                for (i in 0 until minOf(colors.length(), 12)) {
                    val hex = colors.optString(i, "")
                    if (hex.isNotBlank()) out.add(hex)
                }
                out
            }.getOrDefault(emptyList())
        }
    }
}
