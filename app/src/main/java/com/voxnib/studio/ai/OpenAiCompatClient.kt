package com.voxnib.studio.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicReference

/**
 * Pure-Kotlin models for the OpenAI chat-completions wire format so the agent loop can be
 * unit-tested on the JVM without Android or networking.
 */
data class OpenAiToolDef(
    val name: String,
    val description: String,
    val parametersJson: String
)

data class OpenAiToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String
)

data class OpenAiMessage(
    val role: String,
    val content: String? = null,
    val toolCalls: List<OpenAiToolCall> = emptyList(),
    val toolCallId: String? = null,
    val imageBase64Png: String? = null
) {
    companion object {
        fun system(text: String): OpenAiMessage = OpenAiMessage(role = "system", content = text)

        fun user(text: String, imageBase64Png: String? = null): OpenAiMessage =
            OpenAiMessage(role = "user", content = text, imageBase64Png = imageBase64Png)

        fun assistant(text: String?, toolCalls: List<OpenAiToolCall> = emptyList()): OpenAiMessage =
            OpenAiMessage(role = "assistant", content = text, toolCalls = toolCalls)

        fun tool(callId: String, text: String): OpenAiMessage =
            OpenAiMessage(role = "tool", content = text, toolCallId = callId)
    }
}

data class ChatRequest(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val messages: List<OpenAiMessage>,
    val tools: List<OpenAiToolDef> = emptyList(),
    val temperature: Double = 0.7,
    val maxTokens: Int? = null
)

data class ChatResponse(
    val content: String?,
    val toolCalls: List<OpenAiToolCall>,
    val finishReason: String,
    val usage: TokenUsage,
    val reasoning: String? = null
)

class OpenAiException(message: String) : Exception(message)

/** Minimal OpenAI-compatible client surface used by [McpToolAgent]. */
interface OpenAiChatClient {
    suspend fun chatCompletion(request: ChatRequest): ChatResponse

    /**
     * Streams content and reasoning deltas when the provider supports SSE.
     * Defaults to non-streaming [chatCompletion] so fakes/tests stay simple.
     */
    suspend fun chatCompletionStream(
        request: ChatRequest,
        onDelta: (textDelta: String, reasoningDelta: String) -> Unit
    ): ChatResponse = chatCompletion(request)
}

/**
 * OpenAI-compatible /chat/completions client built on plain [HttpURLConnection].
 * No third-party networking dependency, no API key ever logged or echoed in errors.
 */
class OpenAiCompatClient(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 180_000
) : OpenAiChatClient {

    private val activeConnection = AtomicReference<HttpURLConnection?>(null)

    /** Best-effort cooperative cancellation: closes any in-flight connection/stream. */
    fun cancel() {
        activeConnection.getAndSet(null)?.let { conn ->
            runCatching { conn.disconnect() }
        }
    }

    override suspend fun chatCompletion(request: ChatRequest): ChatResponse =
        withContext(Dispatchers.IO) {
            val startMs = System.currentTimeMillis()
            val endpoint = chatEndpoint(request.baseUrl)
            val payload = buildChatPayload(request).toString().toByteArray(Charsets.UTF_8)
            safeLog("POST $endpoint model=${request.model} stream=false tools=${request.tools.size}")
            val body = execute(
                url = endpoint,
                method = "POST",
                apiKey = request.apiKey,
                body = payload,
                accept = "application/json"
            )
            val resp = parseChatResponse(body)
            safeLog("DONE ${System.currentTimeMillis() - startMs}ms tools=${resp.toolCalls.size} tok=${resp.usage.totalTokens}")
            resp
        }

    override suspend fun chatCompletionStream(
        request: ChatRequest,
        onDelta: (textDelta: String, reasoningDelta: String) -> Unit
    ): ChatResponse = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val endpoint = chatEndpoint(request.baseUrl)
        val json = buildChatPayload(request)
            .put("stream", true)
            .put("stream_options", JSONObject().put("include_usage", true))
        val payload = json.toString().toByteArray(Charsets.UTF_8)
        safeLog("POST $endpoint model=${request.model} stream=true tools=${request.tools.size}")

        val conn = try {
            URL(endpoint).openConnection() as HttpURLConnection
        } catch (e: Exception) {
            throw OpenAiException("Invalid endpoint URL: $endpoint")
        }
        conn.requestMethod = "POST"
        conn.connectTimeout = connectTimeoutMs
        conn.readTimeout = readTimeoutMs
        conn.useCaches = false
        conn.doOutput = true
        conn.setRequestProperty("Accept", "text/event-stream, application/json")
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("User-Agent", "Voxnib-Android")
        if (request.apiKey.isNotBlank()) {
            conn.setRequestProperty("Authorization", "Bearer ${request.apiKey}")
        }
        activeConnection.set(conn)
        val job = currentCoroutineContext()[Job]
        val cancelHandle = job?.invokeOnCompletion { cause ->
            if (cause != null) runCatching { conn.disconnect() }
        }
        try {
            conn.outputStream.use { out -> out.write(payload) }
            val code = conn.responseCode
            val contentType = conn.contentType?.lowercase().orEmpty()
            safeLog("HTTP $code ct=$contentType (${System.currentTimeMillis() - startMs}ms)")
            if (code !in 200..299) {
                val errBody = runCatching {
                    conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                }.getOrDefault("")
                throw OpenAiException(friendlyHttpError(code, errBody, request.apiKey))
            }

            if (contentType.contains("application/json")) {
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val resp = parseChatResponse(body)
                safeLog("JSON fallback done ${System.currentTimeMillis() - startMs}ms tools=${resp.toolCalls.size} tok=${resp.usage.totalTokens}")
                return@withContext resp
            }

            val accContent = StringBuilder()
            val accReasoning = StringBuilder()
            val accTools = linkedMapOf<Int, Triple<StringBuilder, StringBuilder, StringBuilder>>()
            var finishReason = ""
            var usage = TokenUsage()
            var eventCount = 0

            conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                while (true) {
                    if (!currentCoroutineContext().isActive) throw CancellationException("Request cancelled")
                    val line = reader.readLine() ?: break
                    val trimmed = line.trim()
                    if (!trimmed.startsWith("data:")) continue
                    val data = trimmed.removePrefix("data:").trim()
                    if (data.isEmpty() || data == "[DONE]") break
                    eventCount++
                    val chunk = runCatching { JSONObject(data) }.getOrNull() ?: continue
                    chunk.optJSONObject("error")?.let { errObj ->
                        val msg = errObj.optString("message").ifBlank { "Streaming error" }
                        throw OpenAiException("Provider error: $msg")
                    }
                    chunk.optJSONObject("usage")?.let { u ->
                        val p = u.optInt("prompt_tokens", 0)
                        val c = u.optInt("completion_tokens", 0)
                        usage = TokenUsage(p, c, u.optInt("total_tokens", p + c))
                    }
                    val choices = chunk.optJSONArray("choices") ?: continue
                    if (choices.length() == 0) continue
                    val ch = choices.optJSONObject(0) ?: continue
                    val fr = ch.optString("finish_reason", "")
                    if (fr.isNotBlank() && fr != "null") finishReason = fr
                    val delta = ch.optJSONObject("delta") ?: continue

                    val rDelta = delta.optString("reasoning_content", "")
                        .ifEmpty { delta.optString("reasoning", "") }
                    if (rDelta.isNotEmpty()) {
                        accReasoning.append(rDelta)
                        onDelta("", rDelta)
                    }

                    val cRaw = delta.opt("content")
                    if (cRaw is String && cRaw.isNotEmpty()) {
                        accContent.append(cRaw)
                        onDelta(cRaw, "")
                    }

                    val tcArr = delta.optJSONArray("tool_calls")
                    if (tcArr != null) {
                        for (i in 0 until tcArr.length()) {
                            val tc = tcArr.optJSONObject(i) ?: continue
                            val idx = tc.optInt("index", i)
                            val slot = accTools.getOrPut(idx) {
                                Triple(StringBuilder(), StringBuilder(), StringBuilder())
                            }
                            val id = tc.optString("id", "")
                            if (id.isNotEmpty() && slot.first.isEmpty()) slot.first.append(id)
                            tc.optJSONObject("function")?.let { fn ->
                                val nm = fn.optString("name", "")
                                if (nm.isNotEmpty()) slot.second.append(nm)
                                val arg = fn.optString("arguments", "")
                                if (arg.isNotEmpty()) slot.third.append(arg)
                            }
                        }
                    }
                }
            }

            val toolCalls = accTools.entries.sortedBy { it.key }.mapNotNull { (idx, slot) ->
                val name = slot.second.toString()
                if (name.isBlank()) null
                else OpenAiToolCall(
                    id = slot.first.toString().ifBlank { "call_$idx" },
                    name = name,
                    argumentsJson = slot.third.toString().ifBlank { "{}" }
                )
            }
            val (cleanedText, inlineThink) = splitThinkTags(accContent.toString().ifEmpty { null })
            val finalReasoning = listOf(accReasoning.toString().trim(), inlineThink)
                .filter { it.isNotBlank() }
                .joinToString("\n\n")
                .ifBlank { null }
            safeLog("STREAM DONE ${System.currentTimeMillis() - startMs}ms events=$eventCount tools=${toolCalls.size} tok=${usage.totalTokens} chars=${cleanedText?.length ?: 0} rChars=${finalReasoning?.length ?: 0}")
            ChatResponse(
                content = cleanedText,
                toolCalls = toolCalls,
                finishReason = finishReason,
                usage = usage,
                reasoning = finalReasoning
            )
        } catch (e: OpenAiException) {
            safeLog("ERROR ${e.message}")
            throw e
        } catch (e: CancellationException) {
            safeLog("CANCELLED after ${System.currentTimeMillis() - startMs}ms")
            throw e
        } catch (e: IOException) {
            if (!currentCoroutineContext().isActive) throw CancellationException("Request cancelled")
            safeLog("IOException after ${System.currentTimeMillis() - startMs}ms: ${e.message}")
            throw OpenAiException("Network error contacting the AI provider: ${e.message ?: "connection failed"}")
        } finally {
            cancelHandle?.dispose()
            activeConnection.compareAndSet(conn, null)
            runCatching { conn.disconnect() }
        }
    }

    private fun safeLog(msg: String) {
        runCatching { android.util.Log.d("VoxnibAI", msg) }
    }

    suspend fun listModels(baseUrl: String, apiKey: String): List<String> =
        withContext(Dispatchers.IO) {
            val body = execute(
                url = modelsEndpoint(baseUrl),
                method = "GET",
                apiKey = apiKey,
                body = null,
                accept = "application/json"
            )
            parseModelsResponse(body)
        }

    /** Lists models and throws [OpenAiException] with a friendly message on any failure. */
    suspend fun testConnection(baseUrl: String, apiKey: String): List<String> =
        listModels(baseUrl, apiKey)

    private suspend fun execute(
        url: String,
        method: String,
        apiKey: String,
        body: ByteArray?,
        accept: String
    ): String {
        val conn = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (e: Exception) {
            throw OpenAiException("Invalid endpoint URL: $url")
        }
        conn.requestMethod = method
        conn.connectTimeout = connectTimeoutMs
        conn.readTimeout = readTimeoutMs
        conn.useCaches = false
        conn.setRequestProperty("Accept", accept)
        conn.setRequestProperty("User-Agent", "Voxnib-Android")
        if (method == "POST") {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
        }
        if (apiKey.isNotBlank()) {
            conn.setRequestProperty("Authorization", "Bearer ${apiKey}")
        }
        activeConnection.set(conn)
        val job = currentCoroutineContext()[Job]
        val cancelHandle = job?.invokeOnCompletion { cause ->
            if (cause != null) runCatching { conn.disconnect() }
        }
        try {
            if (body != null) {
                conn.outputStream.use { out -> out.write(body) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val responseBody = try {
                stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            } catch (e: IOException) {
                if (!currentCoroutineContext().isActive) throw CancellationException("Request cancelled")
                ""
            }
            if (code !in 200..299) {
                throw OpenAiException(friendlyHttpError(code, responseBody, apiKey))
            }
            return responseBody
        } catch (e: OpenAiException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            if (!currentCoroutineContext().isActive) throw CancellationException("Request cancelled")
            throw OpenAiException("Network error contacting the AI provider: ${e.message ?: "connection failed"}")
        } finally {
            cancelHandle?.dispose()
            activeConnection.compareAndSet(conn, null)
            runCatching { conn.disconnect() }
        }
    }

    companion object {
        const val DATA_URL_PREFIX = "data:image/png;base64,"

        /** Strips trailing slashes and appends `/chat/completions` (idempotent). */
        fun chatEndpoint(baseUrl: String): String {
            val clean = baseUrl.trim().trimEnd('/')
            return when {
                clean.isEmpty() -> ""
                clean.endsWith("/chat/completions") -> clean
                else -> "$clean/chat/completions"
            }
        }

        /** Strips trailing slashes and appends `/models` (idempotent). */
        fun modelsEndpoint(baseUrl: String): String {
            val clean = baseUrl.trim().trimEnd('/')
            return when {
                clean.isEmpty() -> ""
                clean.endsWith("/models") -> clean
                clean.endsWith("/chat/completions") -> clean.removeSuffix("/chat/completions") + "/models"
                else -> "$clean/models"
            }
        }

        fun buildChatPayload(request: ChatRequest): JSONObject {
            val messages = JSONArray()
            request.messages.forEach { msg ->
                messages.put(encodeMessage(msg))
            }
            val root = JSONObject()
                .put("model", request.model)
                .put("messages", messages)
                .put("temperature", request.temperature)
            request.maxTokens?.let { root.put("max_tokens", it) }
            if (request.tools.isNotEmpty()) {
                val tools = JSONArray()
                request.tools.forEach { def ->
                    val parameters = try {
                        if (def.parametersJson.isBlank()) JSONObject()
                        else JSONObject(def.parametersJson)
                    } catch (e: Exception) {
                        JSONObject().put("type", "object").put("properties", JSONObject())
                    }
                    tools.put(
                        JSONObject()
                            .put("type", "function")
                            .put(
                                "function",
                                JSONObject()
                                    .put("name", def.name)
                                    .put("description", def.description)
                                    .put("parameters", parameters)
                            )
                    )
                }
                root.put("tools", tools)
                root.put("tool_choice", "auto")
            }
            return root
        }

        fun encodeMessage(msg: OpenAiMessage): JSONObject {
            val obj = JSONObject().put("role", msg.role)
            when {
                msg.role == "tool" -> {
                    obj.put("tool_call_id", msg.toolCallId ?: "")
                    obj.put("content", msg.content ?: "")
                }
                msg.role == "assistant" -> {
                    if (msg.content != null) {
                        obj.put("content", msg.content)
                    } else {
                        obj.put("content", JSONObject.NULL)
                    }
                    if (msg.toolCalls.isNotEmpty()) {
                        val calls = JSONArray()
                        msg.toolCalls.forEach { call ->
                            calls.put(
                                JSONObject()
                                    .put("id", call.id)
                                    .put("type", "function")
                                    .put(
                                        "function",
                                        JSONObject()
                                            .put("name", call.name)
                                            .put("arguments", call.argumentsJson.ifBlank { "{}" })
                                    )
                            )
                        }
                        obj.put("tool_calls", calls)
                    }
                }
                msg.imageBase64Png != null -> {
                    val content = JSONArray()
                        .put(JSONObject().put("type", "text").put("text", msg.content ?: ""))
                        .put(
                            JSONObject()
                                .put("type", "image_url")
                                .put(
                                    "image_url",
                                    JSONObject().put("url", DATA_URL_PREFIX + msg.imageBase64Png)
                                )
                        )
                    obj.put("content", content)
                }
                else -> obj.put("content", msg.content ?: "")
            }
            return obj
        }

        fun parseChatResponse(body: String): ChatResponse {
            val root = try {
                JSONObject(body)
            } catch (e: Exception) {
                throw OpenAiException("Provider returned a non-JSON response")
            }
            val choices = root.optJSONArray("choices")
            if (choices == null || choices.length() == 0) {
                val apiErr = root.optJSONObject("error")
                val msg = apiErr?.optString("message").orEmpty()
                throw OpenAiException(
                    if (msg.isNotBlank()) "Provider error: $msg" else "Provider returned no choices"
                )
            }
            val choice = choices.optJSONObject(0) ?: JSONObject()
            val message = choice.optJSONObject("message") ?: JSONObject()
            val rawContent = extractContent(message.opt("content"))
            val (content, inlineThinking) = splitThinkTags(rawContent)
            val fieldReasoning = message.optString("reasoning_content", "")
                .ifBlank { message.optString("reasoning", "") }
                .trim()
            val reasoning = listOf(fieldReasoning, inlineThinking)
                .filter { it.isNotBlank() }
                .joinToString("\n\n")
                .ifBlank { null }
            val calls = mutableListOf<OpenAiToolCall>()
            val toolCallsJson = message.optJSONArray("tool_calls")
            if (toolCallsJson != null) {
                for (i in 0 until toolCallsJson.length()) {
                    val tc = toolCallsJson.optJSONObject(i) ?: continue
                    val fn = tc.optJSONObject("function") ?: JSONObject()
                    val name = fn.optString("name", "")
                    if (name.isBlank()) continue
                    val arguments = when (val rawArgs = fn.opt("arguments")) {
                        is JSONObject -> rawArgs.toString()
                        is String -> rawArgs
                        else -> "{}"
                    }
                    calls.add(
                        OpenAiToolCall(
                            id = tc.optString("id", "").ifBlank { "call_$i" },
                            name = name,
                            argumentsJson = arguments.ifBlank { "{}" }
                        )
                    )
                }
            }
            val usageJson = root.optJSONObject("usage")
            val usage = if (usageJson != null) {
                TokenUsage(
                    promptTokens = usageJson.optInt("prompt_tokens", 0),
                    completionTokens = usageJson.optInt("completion_tokens", 0),
                    totalTokens = usageJson.optInt(
                        "total_tokens",
                        usageJson.optInt("prompt_tokens", 0) + usageJson.optInt("completion_tokens", 0)
                    )
                )
            } else {
                TokenUsage()
            }
            return ChatResponse(
                content = content,
                toolCalls = calls,
                finishReason = choice.optString("finish_reason", ""),
                usage = usage,
                reasoning = reasoning
            )
        }

        private val THINK_TAG_REGEX = Regex("<think>([\\s\\S]*?)</think>", RegexOption.IGNORE_CASE)

        internal fun splitThinkTags(raw: String?): Pair<String?, String> {
            if (raw.isNullOrBlank() || !raw.contains("<think>", ignoreCase = true)) {
                return raw to ""
            }
            val thoughts = ArrayList<String>()
            val cleaned = THINK_TAG_REGEX.replace(raw) { match ->
                val inner = match.groupValues[1].trim()
                if (inner.isNotEmpty()) thoughts.add(inner)
                ""
            }.trim()
            return cleaned.ifEmpty { null } to thoughts.joinToString("\n\n")
        }

        fun parseModelsResponse(body: String): List<String> {
            val root = try {
                JSONObject(body)
            } catch (e: Exception) {
                throw OpenAiException("Provider returned a non-JSON models list")
            }
            val data = root.optJSONArray("data") ?: return emptyList()
            val ids = ArrayList<String>(data.length())
            for (i in 0 until data.length()) {
                val item = data.opt(i)
                val id = when (item) {
                    is JSONObject -> item.optString("id", "")
                    is String -> item
                    else -> ""
                }
                if (id.isNotBlank()) ids.add(id)
            }
            return ids.sorted()
        }

        private fun extractContent(raw: Any?): String? = when (raw) {
            null, JSONObject.NULL -> null
            is String -> raw
            is JSONArray -> {
                val sb = StringBuilder()
                for (i in 0 until raw.length()) {
                    val part = raw.opt(i)
                    when (part) {
                        is JSONObject -> {
                            val text = part.optString("text", "")
                            if (text.isNotEmpty()) {
                                if (sb.isNotEmpty()) sb.append('\n')
                                sb.append(text)
                            }
                        }
                        is String -> {
                            if (sb.isNotEmpty()) sb.append('\n')
                            sb.append(part)
                        }
                    }
                }
                sb.toString().ifBlank { null }
            }
            else -> raw.toString()
        }

        fun friendlyHttpError(code: Int, body: String, apiKey: String): String {
            val providerDetail = extractProviderMessage(body)
            val hint = when (code) {
                401 -> "Authentication failed (HTTP 401). Check your API key in AI Settings."
                403 -> "Access denied (HTTP 403). Your key may lack permission for this model."
                404 -> "Endpoint or model not found (HTTP 404). Check the Base URL and model name."
                429 -> "Rate limited or out of credits (HTTP 429). Wait a moment or check provider billing."
                in 500..599 -> "Provider server error (HTTP $code). Try again in a few moments."
                else -> "Request failed (HTTP $code)."
            }
            val safeDetail = sanitize(providerDetail, apiKey).take(240)
            return if (safeDetail.isNotBlank()) "$hint ($safeDetail)" else hint
        }

        private fun extractProviderMessage(body: String): String {
            if (body.isBlank()) return ""
            return try {
                val root = JSONObject(body)
                val err = root.optJSONObject("error")
                val fromError = err?.optString("message").orEmpty()
                if (fromError.isNotBlank()) fromError
                else root.optString("message", "").ifBlank { body.take(200) }
            } catch (e: Exception) {
                body.take(200)
            }
        }

        private fun sanitize(text: String, apiKey: String): String {
            if (text.isBlank()) return ""
            var out = text.replace(Regex("\\s+"), " ").trim()
            if (apiKey.length >= 4) {
                out = out.replace(apiKey, "***")
            }
            out = out.replace(Regex("(sk-[A-Za-z0-9_\\-]{4})[A-Za-z0-9_\\-]+"), "$1***")
            out = out.replace(Regex("(Bearer\\s+)[A-Za-z0-9._\\-]+"), "$1***")
            return out
        }
    }
}
