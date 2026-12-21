package com.voxnib.studio.ai

import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

data class McpImageBlock(
    val mimeType: String,
    val base64Data: String
) {
    fun bytes(): ByteArray? = runCatching { Base64.getDecoder().decode(base64Data) }.getOrNull()

    fun isPng(): Boolean = mimeType.equals("image/png", ignoreCase = true)
}

data class McpToolResult(
    val text: String,
    val images: List<McpImageBlock>,
    val isError: Boolean
) {
    fun firstPngBytes(): ByteArray? =
        images.firstOrNull { it.isPng() }?.bytes()

    fun summaryLine(maxLen: Int = 220): String {
        val clean = text.replace(Regex("\\s+"), " ").trim()
        return if (clean.length <= maxLen) clean else clean.take(maxLen) + "…"
    }
}

/**
 * Pure Kotlin converter between Voxnib's MCP tool catalog / tool results and the OpenAI
 * chat-completions function-calling schema. No Android APIs, so it is JVM unit-testable.
 */
object McpOpenAiSchemaConverter {

    /**
     * Curated 3D voxel tool set offered to the model by default so prompts stay small and cheap.
     * Names that do not exist in the live catalog are simply skipped.
     */
    val COMPACT_TOOL_NAMES: List<String> = listOf(
        "get_model_info",
        "new_model",
        "render_procedural_animation",
        "fill_box",
        "fill_sphere",
        "fill_cylinder",
        "set_voxels",
        "paint_voxels",
        "flood_fill_3d",
        "hollow_model",
        "set_symmetry",
        "set_palette",
        "update_palette_entry",
        "set_material",
        "add_layer",
        "set_active_layer",
        "add_frame",
        "set_active_frame",
        "batch_calls",
        "render_view",
        "undo",
        "redo"
    )

    private val COMPACT_SET: Set<String> = COMPACT_TOOL_NAMES.toSet()

    fun convertTools(toolsJson: String, compact: Boolean): List<OpenAiToolDef> {
        val root = runCatching { JSONObject(toolsJson) }.getOrNull() ?: return emptyList()
        val tools = root.optJSONArray("tools") ?: JSONArray()
        val out = ArrayList<OpenAiToolDef>(tools.length())
        for (i in 0 until tools.length()) {
            val tool = tools.optJSONObject(i) ?: continue
            val name = tool.optString("name", "")
            if (name.isBlank()) continue
            if (compact && name !in COMPACT_SET) continue
            out.add(convertMcpTool(tool))
        }
        return out
    }

    fun convertMcpTool(tool: JSONObject): OpenAiToolDef {
        val name = tool.optString("name", "")
        val description = tool.optString("description", "")
        val parameters = normalizeSchema(tool.optJSONObject("inputSchema"))
        return OpenAiToolDef(
            name = name,
            description = description,
            parametersJson = parameters.toString()
        )
    }

    private fun normalizeSchema(raw: JSONObject?): JSONObject {
        val schema = JSONObject()
        schema.put("type", "object")
        val properties = raw?.optJSONObject("properties") ?: JSONObject()
        schema.put("properties", properties)
        val required = raw?.optJSONArray("required")
        if (required != null && required.length() > 0) {
            schema.put("required", required)
        }
        return schema
    }

    fun parseArguments(argumentsJson: String): JSONObject {
        val raw = argumentsJson.trim().ifBlank { "{}" }
        return runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
    }

    fun buildToolCallRpc(id: Long, name: String, argumentsJson: String): String =
        JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id)
            .put("method", "tools/call")
            .put(
                "params",
                JSONObject()
                    .put("name", name)
                    .put("arguments", parseArguments(argumentsJson))
            )
            .toString()

    fun extractToolResult(rpcResponseJson: String?): McpToolResult {
        if (rpcResponseJson.isNullOrBlank()) {
            return McpToolResult("No response from tool", emptyList(), isError = true)
        }
        return try {
            val root = JSONObject(rpcResponseJson)
            val error = root.optJSONObject("error")
            if (error != null) {
                return McpToolResult(
                    text = "Tool error: ${error.optString("message", "unknown")}",
                    images = emptyList(),
                    isError = true
                )
            }
            val result = root.optJSONObject("result") ?: JSONObject()
            val isError = result.optBoolean("isError", false)
            val content = result.optJSONArray("content") ?: JSONArray()
            val textParts = ArrayList<String>()
            val images = ArrayList<McpImageBlock>()
            for (i in 0 until content.length()) {
                val block = content.optJSONObject(i) ?: continue
                when (block.optString("type", "")) {
                    "text" -> {
                        val text = block.optString("text", "")
                        if (text.isNotEmpty()) textParts.add(text)
                    }
                    "image" -> {
                        val data = block.optString("data", "")
                        if (data.isNotBlank()) {
                            images.add(
                                McpImageBlock(
                                    mimeType = block.optString("mimeType", "image/png"),
                                    base64Data = data
                                )
                            )
                        }
                    }
                }
            }
            McpToolResult(
                text = textParts.joinToString("\n"),
                images = images,
                isError = isError
            )
        } catch (e: Exception) {
            McpToolResult("Failed to parse tool result: ${e.message}", emptyList(), isError = true)
        }
    }

    fun summarizeArgs(argumentsJson: String, maxLen: Int = 140): String {
        val parsed = parseArguments(argumentsJson)
        val flat = parsed.toString()
        return if (flat.length <= maxLen) flat else flat.take(maxLen) + "…"
    }
}
