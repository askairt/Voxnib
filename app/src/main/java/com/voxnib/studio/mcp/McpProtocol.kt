package com.voxnib.studio.mcp

import com.voxnib.studio.ai.ProceduralVoxelEngine
import com.voxnib.studio.engine.VoxelCommandTarget
import com.voxnib.studio.engine.VoxelEdit
import com.voxnib.studio.engine.VoxelMaterialType
import com.voxnib.studio.storage.GlbExporter
import com.voxnib.studio.storage.TurntableGifExporter
import com.voxnib.studio.storage.VoxelStorageExporter
import com.voxnib.studio.viewport.CameraBridge
import com.voxnib.studio.viewport.VoxelSoftwareRenderer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale

data class McpLogEntry(
    val timestamp: String,
    val tool: String,
    val summary: String,
    val ok: Boolean
)

/**
 * Pure JSON-RPC 2.0 / MCP (2025-03-26) protocol handler wired directly to [VoxelCommandTarget].
 */
class McpProtocol(
    private val engine: VoxelCommandTarget,
    private val serverVersion: String = DEFAULT_SERVER_VERSION,
    private val pngEncoder: (IntArray, Int, Int) -> ByteArray = { pixels, w, h ->
        VoxelStorageExporter.encodePngBytes(pixels, w, h)
    }
) {
    private val _logs = MutableStateFlow<List<McpLogEntry>>(emptyList())
    val logs: StateFlow<List<McpLogEntry>> = _logs.asStateFlow()

    // Session-level 3D symmetry. Individual tools may still override per call by
    // passing mirrorX/mirrorY/mirrorZ explicitly.
    private var symX = false
    private var symY = false
    private var symZ = false

    private fun mirrorFlag(args: JSONObject, key: String, axisDefault: Boolean): Boolean =
        if (args.has(key)) args.optBoolean(key, false) else axisDefault

    val toolCount: Int by lazy { buildToolsArray().length() }
    val toolsHash: String by lazy { computeToolsHash(buildToolsArray().toString()) }

    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun getHealthJson(port: Int): String =
        JSONObject()
            .put("status", "ok")
            .put("name", SERVER_NAME)
            .put("version", serverVersion)
            .put("port", port)
            .put("protocol", PROTOCOL_VERSION)
            .put("toolCount", toolCount)
            .put("toolsHash", toolsHash)
            .put("resourceCount", 4)
            .put("promptCount", 3)
            .toString()

    fun getToolsJson(): String =
        JSONObject()
            .put("name", SERVER_NAME)
            .put("version", serverVersion)
            .put("protocol", PROTOCOL_VERSION)
            .put("toolCount", toolCount)
            .put("toolsHash", toolsHash)
            .put("tools", buildToolsArray())
            .toString()

    private fun buildInstructions(): String =
        "Voxnib v$serverVersion ($toolCount tools, 4 resources, 3 prompts, hash $toolsHash) is live on device. " +
            "Inspect available tools via `tools/list` (or `GET /tools`). " +
            "Recommended workflow: 1) Read `voxnib://model/info` or call `get_model_info`. " +
            "2) Build with `fill_box`, `fill_sphere`, `fill_cylinder`, `set_voxels`, or `batch_calls` (atomic 1-undo transaction). " +
            "3) Visually verify your 3D voxel model from multiple angles with `render_view`."

    fun clearLogs() {
        _logs.value = emptyList()
    }

    private fun appendLog(tool: String, summary: String, ok: Boolean) {
        val entry = McpLogEntry(
            timestamp = timeFmt.format(Date()),
            tool = tool,
            summary = summary,
            ok = ok
        )
        _logs.value = (listOf(entry) + _logs.value).take(80)
    }

    fun handleJsonRpc(rawBody: String): String? {
        val req: JSONObject = try {
            JSONObject(rawBody)
        } catch (e: Exception) {
            return errorResponse(JSONObject.NULL, -32700, "Parse error: ${e.message}")
        }

        val hasId = req.has("id") && !req.isNull("id")
        val id: Any = if (hasId) req.get("id") else JSONObject.NULL
        val method = req.optString("method", "")

        if (method.isEmpty()) {
            return errorResponse(id, -32600, "Invalid Request: missing method")
        }
        if (!hasId) {
            return null
        }

        val params = req.optJSONObject("params") ?: JSONObject()

        return when (method) {
            "initialize" -> {
                val clientProto = params.optString("protocolVersion", PROTOCOL_VERSION)
                val result = JSONObject()
                    .put("protocolVersion", if (clientProto.isNotBlank()) clientProto else PROTOCOL_VERSION)
                    .put(
                        "capabilities",
                        JSONObject()
                            .put("tools", JSONObject().put("listChanged", false))
                            .put("resources", JSONObject().put("subscribe", false).put("listChanged", false))
                            .put("prompts", JSONObject().put("listChanged", false))
                    )
                    .put("serverInfo", JSONObject().put("name", SERVER_NAME).put("version", serverVersion))
                    .put("instructions", buildInstructions())
                appendLog("initialize", "Client connected ($clientProto · v$serverVersion)", true)
                successResponse(id, result)
            }

            "ping" -> successResponse(id, JSONObject())

            "tools/list" -> successResponse(id, JSONObject().put("tools", buildToolsArray()))

            "tools/call" -> {
                val toolName = params.optString("name", "")
                val args = params.optJSONObject("arguments") ?: JSONObject()
                if (toolName.isBlank()) {
                    return errorResponse(id, -32602, "Invalid params: missing tool name")
                }
                successResponse(id, executeTool(toolName, args))
            }

            "resources/list" -> successResponse(id, handleResourcesList())

            "resources/read" -> {
                val uri = params.optString("uri", "")
                if (uri.isBlank()) {
                    errorResponse(id, -32602, "Invalid params: missing resource uri")
                } else {
                    val res = handleResourcesRead(uri)
                    if (res == null) errorResponse(id, -32602, "Unknown resource URI: $uri")
                    else successResponse(id, res)
                }
            }

            "prompts/list" -> successResponse(id, handlePromptsList())

            "prompts/get" -> {
                val promptName = params.optString("name", "")
                val promptArgs = params.optJSONObject("arguments") ?: JSONObject()
                if (promptName.isBlank()) {
                    errorResponse(id, -32602, "Invalid params: missing prompt name")
                } else {
                    val res = handlePromptsGet(promptName, promptArgs)
                    if (res == null) errorResponse(id, -32602, "Unknown prompt: $promptName")
                    else successResponse(id, res)
                }
            }

            else -> errorResponse(id, -32601, "Method not found: $method")
        }
    }

    private fun executeTool(name: String, args: JSONObject): JSONObject {
        return try {
            val resultText = dispatchTool(name, args)
            if (resultText is ToolImageResult) {
                appendLog(name, resultText.summary, true)
                JSONObject()
                    .put(
                        "content",
                        JSONArray()
                            .put(JSONObject().put("type", "text").put("text", resultText.metaJson))
                            .put(
                                JSONObject()
                                    .put("type", "image")
                                    .put("data", resultText.base64Png)
                                    .put("mimeType", "image/png")
                            )
                    )
                    .put("isError", false)
            } else {
                val text = resultText.toString()
                appendLog(name, text.take(96), true)
                JSONObject()
                    .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", text)))
                    .put("isError", false)
            }
        } catch (e: Exception) {
            val msg = e.message ?: "Tool execution failed"
            appendLog(name, "ERROR: $msg", false)
            JSONObject()
                .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", msg)))
                .put("isError", true)
        }
    }

    private data class ToolImageResult(val summary: String, val metaJson: String, val base64Png: String)

    private fun dispatchTool(name: String, args: JSONObject): Any {
        return when (name) {
            "get_model_info" -> buildModelInfoJson().toString()

            "new_model" -> {
                val sx = args.optInt("sizeX", 32).coerceIn(1, 128)
                val sy = args.optInt("sizeY", 32).coerceIn(1, 128)
                val sz = args.optInt("sizeZ", 32).coerceIn(1, 128)
                engine.newModel(sx, sy, sz)
                JSONObject().put("ok", true).put("sizeX", sx).put("sizeY", sy).put("sizeZ", sz).toString()
            }

            "resize_model" -> {
                val sx = args.getInt("sizeX").coerceIn(1, 128)
                val sy = args.getInt("sizeY").coerceIn(1, 128)
                val sz = args.getInt("sizeZ").coerceIn(1, 128)
                val ok = engine.resizeModel(sx, sy, sz)
                JSONObject().put("ok", ok).put("sizeX", sx).put("sizeY", sy).put("sizeZ", sz).toString()
            }

            "get_voxel" -> {
                val x = args.getInt("x"); val y = args.getInt("y"); val z = args.getInt("z")
                val c = engine.getVoxel(x, y, z)
                JSONObject().put("x", x).put("y", y).put("z", z).put("colorIndex", c).toString()
            }

            "get_slice_grid" -> {
                val axis = args.optString("axis", "y").lowercase()
                val index = args.optInt("index", 0)
                val info = engine.getModelInfo()
                val rows = JSONArray()
                when (axis) {
                    "y" -> {
                        val y = index.coerceIn(0, info.sizeY - 1)
                        for (z in 0 until info.sizeZ) {
                            val sb = StringBuilder()
                            for (x in 0 until info.sizeX) {
                                val c = engine.getVoxel(x, y, z)
                                sb.append(if (c == 0) '.' else ('0' + (c % 10)))
                            }
                            rows.put(sb.toString())
                        }
                    }
                    "x" -> {
                        val x = index.coerceIn(0, info.sizeX - 1)
                        for (y in info.sizeY - 1 downTo 0) {
                            val sb = StringBuilder()
                            for (z in 0 until info.sizeZ) {
                                val c = engine.getVoxel(x, y, z)
                                sb.append(if (c == 0) '.' else ('0' + (c % 10)))
                            }
                            rows.put(sb.toString())
                        }
                    }
                    else -> {
                        val z = index.coerceIn(0, info.sizeZ - 1)
                        for (y in info.sizeY - 1 downTo 0) {
                            val sb = StringBuilder()
                            for (x in 0 until info.sizeX) {
                                val c = engine.getVoxel(x, y, z)
                                sb.append(if (c == 0) '.' else ('0' + (c % 10)))
                            }
                            rows.put(sb.toString())
                        }
                    }
                }
                JSONObject().put("axis", axis).put("index", index).put("rows", rows).toString()
            }

            "render_view", "export_png" -> {
                val w = args.optInt("width", 512).coerceIn(64, 1024)
                val h = args.optInt("height", 512).coerceIn(64, 1024)
                val yaw = args.optDouble("yaw", 45.0).toFloat()
                val pitch = args.optDouble("pitch", 28.0).toFloat()
                val distScale = args.optDouble("distanceScale", 1.65).toFloat()
                val argb = VoxelSoftwareRenderer.renderArgb(engine, w, h, yaw, pitch, distScale)
                val png = pngEncoder(argb, w, h)
                val b64 = Base64.getEncoder().encodeToString(png)
                val meta = JSONObject()
                    .put("width", w).put("height", h)
                    .put("yaw", yaw).put("pitch", pitch)
                    .put("bytes", png.size)
                    .toString()
                ToolImageResult("Rendered ${w}x$h @ yaw=$yaw pitch=$pitch", meta, b64)
            }

            "set_symmetry" -> {
                // Only the axes supplied are changed, so callers can flip one at a time.
                if (args.has("x")) symX = args.optBoolean("x", false)
                if (args.has("y")) symY = args.optBoolean("y", false)
                if (args.has("z")) symZ = args.optBoolean("z", false)
                if (args.has("clear") && args.optBoolean("clear", false)) {
                    symX = false; symY = false; symZ = false
                }
                JSONObject().put("x", symX).put("y", symY).put("z", symZ).toString()
            }

            "set_voxels" -> {
                val arr = args.getJSONArray("voxels")
                val mx = mirrorFlag(args, "mirrorX", symX)
                val my = mirrorFlag(args, "mirrorY", symY)
                val mz = mirrorFlag(args, "mirrorZ", symZ)
                val edits = ArrayList<VoxelEdit>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    edits.add(VoxelEdit(o.getInt("x"), o.getInt("y"), o.getInt("z"), o.getInt("color")))
                }
                val changed = engine.setVoxelsBatch(edits, mx, my, mz)
                JSONObject().put("changed", changed).toString()
            }

            "paint_voxels" -> {
                val arr = args.getJSONArray("voxels")
                val edits = ArrayList<VoxelEdit>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val x = o.getInt("x"); val y = o.getInt("y"); val z = o.getInt("z")
                    if (engine.getVoxel(x, y, z) != 0) {
                        edits.add(VoxelEdit(x, y, z, o.getInt("color").coerceIn(1, 255)))
                    }
                }
                val changed = engine.setVoxelsBatch(edits, symX, symY, symZ)
                JSONObject().put("changed", changed).toString()
            }

            "fill_box" -> {
                val changed = engine.fillBox(
                    args.getInt("x0"), args.getInt("y0"), args.getInt("z0"),
                    args.getInt("x1"), args.getInt("y1"), args.getInt("z1"),
                    args.getInt("color"),
                    mirrorFlag(args, "mirrorX", symX),
                    mirrorFlag(args, "mirrorY", symY),
                    mirrorFlag(args, "mirrorZ", symZ)
                )
                JSONObject().put("changed", changed).toString()
            }

            "fill_sphere" -> {
                val changed = engine.fillSphere(
                    args.getDouble("cx").toFloat(),
                    args.getDouble("cy").toFloat(),
                    args.getDouble("cz").toFloat(),
                    args.getDouble("radius").toFloat(),
                    args.getInt("color"),
                    mirrorFlag(args, "mirrorX", symX),
                    mirrorFlag(args, "mirrorY", symY),
                    mirrorFlag(args, "mirrorZ", symZ)
                )
                JSONObject().put("changed", changed).toString()
            }

            "fill_cylinder" -> {
                val axisStr = args.optString("axis", "y").lowercase()
                val axis = when (axisStr) { "x" -> 0; "z" -> 2; else -> 1 }
                val changed = engine.fillCylinder(
                    args.getDouble("cx").toFloat(),
                    args.getDouble("cy").toFloat(),
                    args.getDouble("cz").toFloat(),
                    args.getDouble("radius").toFloat(),
                    args.getInt("height"),
                    axis,
                    args.getInt("color"),
                    mirrorFlag(args, "mirrorX", symX),
                    mirrorFlag(args, "mirrorY", symY),
                    mirrorFlag(args, "mirrorZ", symZ)
                )
                JSONObject().put("changed", changed).toString()
            }

            "flood_fill_3d" -> {
                val changed = engine.floodFill3D(args.getInt("x"), args.getInt("y"), args.getInt("z"), args.getInt("color"))
                JSONObject().put("changed", changed).toString()
            }

            "extrude_face" -> {
                val changed = engine.extrudeFace(
                    args.getInt("x"), args.getInt("y"), args.getInt("z"),
                    args.getInt("nx"), args.getInt("ny"), args.getInt("nz"),
                    args.optInt("color", 0)
                )
                JSONObject().put("changed", changed).toString()
            }

            "hollow_model" -> JSONObject().put("removed", engine.hollowModel()).toString()

            "mirror_model" -> {
                val axis = when (args.optString("axis", "x").lowercase()) {
                    "y" -> 1
                    "z" -> 2
                    else -> 0
                }
                JSONObject().put("added", engine.mirrorModel(axis)).toString()
            }

            "clear_model" -> JSONObject().put("cleared", engine.clearActiveLayer()).toString()

            "batch_calls" -> {
                val calls = args.getJSONArray("calls")
                val maxCalls = calls.length().coerceAtMost(64)
                val results = JSONArray()
                engine.beginTransaction()
                try {
                    for (i in 0 until maxCalls) {
                        val c = calls.getJSONObject(i)
                        val subName = c.optString("name", "").ifBlank { c.optString("tool", "") }
                        if (subName.isBlank()) throw IllegalArgumentException("batch_calls item $i is missing tool name")
                        if (subName == "batch_calls") throw IllegalArgumentException("Nested batch_calls not allowed")
                        val subArgs = extractBatchSubArgs(c)
                        val res = dispatchTool(subName, subArgs)
                        results.put(
                            JSONObject()
                                .put("index", i)
                                .put("name", subName)
                                .put("result", if (res is ToolImageResult) res.metaJson else res.toString())
                        )
                    }
                } finally {
                    engine.endTransaction()
                }
                JSONObject().put("executed", maxCalls).put("results", results).toString()
            }

            "render_procedural_animation" -> {
                val res = ProceduralVoxelEngine.render(engine, args)
                res.toJson().toString()
            }

            "add_layer" -> {
                val idx = engine.addLayer(args.optString("name", ""))
                JSONObject().put("layerIndex", idx).toString()
            }
            "delete_layer" -> JSONObject().put("ok", engine.deleteLayer(args.getInt("index"))).toString()
            "rename_layer" -> JSONObject().put("ok", engine.renameLayer(args.getInt("index"), args.getString("name"))).toString()
            "set_layer_visibility" -> JSONObject().put("ok", engine.setLayerVisible(args.getInt("index"), args.getBoolean("visible"))).toString()
            "set_layer_locked" -> JSONObject().put("ok", engine.setLayerLocked(args.getInt("index"), args.getBoolean("locked"))).toString()
            "set_active_layer" -> JSONObject().put("ok", engine.setActiveLayer(args.getInt("index"))).toString()

            "add_frame" -> {
                val idx = engine.addFrame(args.optBoolean("duplicate", false), args.optInt("durationMs", 150))
                JSONObject().put("frameIndex", idx).toString()
            }
            "delete_frame" -> JSONObject().put("ok", engine.deleteFrame(args.getInt("index"))).toString()
            "set_active_frame" -> JSONObject().put("ok", engine.setActiveFrame(args.getInt("index"))).toString()
            "set_frame_duration" -> JSONObject().put("ok", engine.setFrameDuration(args.getInt("index"), args.getInt("durationMs"))).toString()

            "set_palette" -> {
                val arr = args.getJSONArray("colors")
                val colors = IntArray(arr.length()) { i -> parseHexArgb(arr.getString(i)) }
                engine.setPalette(colors)
                JSONObject().put("count", colors.size).toString()
            }
            "update_palette_entry" -> {
                val idx = args.getInt("index").coerceIn(1, 255)
                val argb = parseHexArgb(args.getString("color"))
                engine.setPaletteColor(idx, argb)
                JSONObject().put("index", idx).put("color", String.format(Locale.US, "#%08X", argb)).toString()
            }
            "set_material" -> {
                val idx = args.getInt("index").coerceIn(1, 255)
                val typeStr = args.optString("type", "matte").lowercase()
                val matType = when (typeStr) {
                    "metal" -> VoxelMaterialType.METAL
                    "emissive" -> VoxelMaterialType.EMISSIVE
                    else -> VoxelMaterialType.MATTE
                }
                val emission = args.optDouble("emission", if (matType == VoxelMaterialType.EMISSIVE) 1.5 else 0.0).toFloat()
                val metallic = args.optDouble("metallic", if (matType == VoxelMaterialType.METAL) 0.9 else 0.0).toFloat()
                val roughness = args.optDouble("roughness", if (matType == VoxelMaterialType.METAL) 0.3 else 0.85).toFloat()
                engine.setMaterial(idx, matType, emission, metallic, roughness)
                JSONObject().put("index", idx).put("type", matType.label).put("emission", emission).toString()
            }

            "export_vox" -> {
                val bytes = engine.writeVoxBytes()
                val b64 = Base64.getEncoder().encodeToString(bytes)
                JSONObject().put("bytes", bytes.size).put("voxBase64", b64).toString()
            }
            "import_vox" -> {
                val bytes = Base64.getDecoder().decode(args.getString("voxBase64"))
                val ok = engine.readVoxBytes(bytes)
                JSONObject().put("ok", ok).toString()
            }
            "export_obj" -> {
                val mtlName = args.optString("mtlFileName", "model.mtl")
                val exp = engine.exportObj(mtlName)
                JSONObject().put("obj", exp.obj).put("mtl", exp.mtl).toString()
            }
            "export_mesh" -> {
                val mtlName = args.optString("mtlFileName", "model.mtl")
                val exp = engine.exportObj(mtlName)
                val faceCount = exp.obj.lineSequence().count { it.startsWith("f ") }
                val vertexCount = exp.obj.lineSequence().count { it.startsWith("v ") }
                val materialCount = exp.mtl.lineSequence().count { it.startsWith("newmtl ") }
                JSONObject()
                    .put("format", "wavefront-obj")
                    .put("vertexCount", vertexCount)
                    .put("faceCount", faceCount)
                    .put("materialCount", materialCount)
                    .put("obj", exp.obj)
                    .put("mtl", exp.mtl)
                    .toString()
            }
            "set_camera_preset" -> {
                val handler = CameraBridge.handler
                    ?: throw IllegalStateException(
                        "Viewport camera is not attached; open the Studio screen first"
                    )
                val raw = args.optString("preset", "iso").trim()
                val key = raw.lowercase(Locale.US)
                if (key == "bookmark" || key == "recall") {
                    if (!handler.recallBookmark()) {
                        throw IllegalStateException("No camera bookmark has been saved yet")
                    }
                    JSONObject().put("preset", "bookmark").put("ok", true).toString()
                } else {
                    if (!handler.applyPreset(key)) {
                        throw IllegalArgumentException(
                            "Unknown preset '$raw'; use iso, front, side, top, hero or bookmark"
                        )
                    }
                    JSONObject().put("preset", key).put("ok", true).toString()
                }
            }
            "get_camera" -> {
                val handler = CameraBridge.handler
                    ?: throw IllegalStateException("Viewport camera is not attached")
                val pose = handler.currentPose()
                    ?: throw IllegalStateException("Camera pose is not available yet")
                JSONObject()
                    .put("camX", pose[0]).put("camY", pose[1]).put("camZ", pose[2])
                    .put("targetX", pose[3]).put("targetY", pose[4]).put("targetZ", pose[5])
                    .put("bookmarkSaved", handler.savedBookmark() != null)
                    .toString()
            }
            "save_camera_bookmark" -> {
                val handler = CameraBridge.handler
                    ?: throw IllegalStateException("Viewport camera is not attached")
                val pose = handler.currentPose()
                    ?: throw IllegalStateException("Camera pose is not available yet")
                handler.saveBookmark(pose)
                JSONObject().put("ok", true).put("pose", JSONArray(pose.toList())).toString()
            }
            "export_glb" -> {
                val bakeAo = args.optBoolean("bakeAo", true)
                val bytes = GlbExporter.exportGlb(engine, bakeAo)
                val b64 = Base64.getEncoder().encodeToString(bytes)
                JSONObject().put("bytes", bytes.size).put("glbBase64", b64).toString()
            }
            "export_turntable_gif" -> {
                val w = args.optInt("width", 256).coerceIn(64, 512)
                val h = args.optInt("height", 256).coerceIn(64, 512)
                val frames = args.optInt("frames", 24).coerceIn(8, 36)
                val pitch = args.optDouble("pitch", 26.0).toFloat()
                val delayMs = args.optInt("delayMs", 80).coerceIn(20, 500)
                val bytes = TurntableGifExporter.encodeTurntableGif(engine, w, h, frames, pitch, delayMs)
                val b64 = Base64.getEncoder().encodeToString(bytes)
                JSONObject()
                    .put("width", w).put("height", h).put("frames", frames)
                    .put("bytes", bytes.size).put("gifBase64", b64).toString()
            }

            "undo" -> JSONObject().put("ok", engine.undo()).toString()
            "redo" -> JSONObject().put("ok", engine.redo()).toString()

            "set_selection" -> {
                engine.setSelection(
                    args.getInt("x0"), args.getInt("y0"), args.getInt("z0"),
                    args.getInt("x1"), args.getInt("y1"), args.getInt("z1")
                )
                JSONObject().put("ok", true).toString()
            }
            "clear_selection" -> {
                engine.clearSelection()
                JSONObject().put("ok", true).toString()
            }
            "move_selection" -> {
                val n = engine.moveSelection(args.optInt("dx", 0), args.optInt("dy", 0), args.optInt("dz", 0))
                JSONObject().put("changed", n).toString()
            }
            "rotate_selection" -> JSONObject().put("changed", engine.rotateSelectionY90()).toString()
            "flip_selection" -> {
                val axis = when (args.optString("axis", "x").lowercase()) {
                    "y" -> 1
                    "z" -> 2
                    else -> 0
                }
                JSONObject().put("changed", engine.flipSelection(axis)).toString()
            }
            "crop_to_selection" -> JSONObject().put("ok", engine.cropToSelection()).toString()

            else -> throw IllegalArgumentException("Unknown tool: $name")
        }
    }

    private fun buildModelInfoJson(): JSONObject {
        val info = engine.getModelInfo()
        val layers = JSONArray()
        info.layers.forEachIndexed { idx, l ->
            layers.put(
                JSONObject()
                    .put("index", idx)
                    .put("id", l.id)
                    .put("name", l.name)
                    .put("visible", l.visible)
                    .put("locked", l.locked)
            )
        }
        val frames = JSONArray()
        info.frames.forEach { f ->
            frames.put(JSONObject().put("index", f.index).put("durationMs", f.durationMs))
        }
        return JSONObject()
            .put("sizeX", info.sizeX)
            .put("sizeY", info.sizeY)
            .put("sizeZ", info.sizeZ)
            .put("nonEmptyVoxels", info.nonEmptyVoxels)
            .put("layerCount", info.layerCount)
            .put("activeLayerIndex", info.activeLayerIndex)
            .put("frameCount", info.frameCount)
            .put("activeFrameIndex", info.activeFrameIndex)
            .put("canUndo", info.canUndo)
            .put("canRedo", info.canRedo)
            .put("layers", layers)
            .put("frames", frames)
    }

    private fun handleResourcesList(): JSONObject {
        val arr = JSONArray()
            .put(JSONObject().put("uri", "voxnib://model/info").put("name", "Model Info").put("mimeType", "application/json"))
            .put(JSONObject().put("uri", "voxnib://model/palette").put("name", "Model Palette").put("mimeType", "application/json"))
            .put(JSONObject().put("uri", "voxnib://model/preview.png").put("name", "Isometric Preview PNG").put("mimeType", "image/png"))
            .put(JSONObject().put("uri", "voxnib://server/tools").put("name", "Live Tool Catalog").put("mimeType", "application/json"))
        return JSONObject().put("resources", arr)
    }

    private fun handleResourcesRead(uri: String): JSONObject? {
        val contents = JSONArray()
        when (uri) {
            "voxnib://model/info" -> {
                contents.put(
                    JSONObject()
                        .put("uri", uri)
                        .put("mimeType", "application/json")
                        .put("text", buildModelInfoJson().toString())
                )
            }
            "voxnib://model/palette" -> {
                val pal = engine.getPalette()
                val hexArr = JSONArray()
                for (i in 1..32) {
                    hexArr.put(String.format(Locale.US, "#%06X", pal[i] and 0xFFFFFF))
                }
                contents.put(
                    JSONObject()
                        .put("uri", uri)
                        .put("mimeType", "application/json")
                        .put("text", JSONObject().put("colors", hexArr).toString())
                )
            }
            "voxnib://model/preview.png" -> {
                val argb = VoxelSoftwareRenderer.renderArgb(engine, 512, 512)
                val png = pngEncoder(argb, 512, 512)
                contents.put(
                    JSONObject()
                        .put("uri", uri)
                        .put("mimeType", "image/png")
                        .put("blob", Base64.getEncoder().encodeToString(png))
                )
            }
            "voxnib://server/tools" -> {
                contents.put(
                    JSONObject()
                        .put("uri", uri)
                        .put("mimeType", "application/json")
                        .put("text", getToolsJson())
                )
            }
            else -> return null
        }
        return JSONObject().put("contents", contents)
    }

    private fun handlePromptsList(): JSONObject {
        val arr = JSONArray()
            .put(JSONObject().put("name", "voxel_character").put("description", "Build a stylized 3D voxel character on a 32x32x32 grid"))
            .put(JSONObject().put("name", "isometric_room").put("description", "Build a cozy cutaway isometric voxel room with furniture"))
            .put(JSONObject().put("name", "lowpoly_prop").put("description", "Build a stylized game prop (sword, chest, tree, or vehicle)"))
        return JSONObject().put("prompts", arr)
    }

    private fun handlePromptsGet(name: String, args: JSONObject): JSONObject? {
        val text = when (name) {
            "voxel_character" -> {
                val theme = args.optString("theme", "sci-fi explorer")
                "Create a 32x32x32 voxel character ($theme) in Voxnib. Start with `new_model(32,32,32)`, use `batch_calls` with `fill_box` + `mirrorX:true` for symmetrical limbs/torso/head, add color accents via `set_voxels`, then verify front and 3/4 views using `render_view`."
            }
            "isometric_room" -> {
                "Create a 32x24x32 cutaway isometric voxel room. Place floor and two corner walls with `fill_box`, add furniture/props on separate layers via `add_layer`, and verify with `render_view(yaw=45, pitch=30)`."
            }
            "lowpoly_prop" -> {
                val prop = args.optString("prop", "treasure chest")
                "Sculpt a detailed voxel $prop inside a 24x24x24 volume using `fill_box`, `fill_cylinder`, and `set_voxels`, then verify silhouette and shading with `render_view`."
            }
            else -> return null
        }
        val messages = JSONArray().put(
            JSONObject()
                .put("role", "user")
                .put("content", JSONObject().put("type", "text").put("text", text))
        )
        return JSONObject().put("description", name).put("messages", messages)
    }

    private fun buildToolsArray(): JSONArray {
        val arr = JSONArray()
        fun add(name: String, desc: String, props: JSONObject = JSONObject(), required: List<String> = emptyList()) {
            val schema = JSONObject()
                .put("type", "object")
                .put("properties", props)
            if (required.isNotEmpty()) {
                schema.put("required", JSONArray(required))
            }
            arr.put(JSONObject().put("name", name).put("description", desc).put("inputSchema", schema))
        }
        fun intProp(d: String) = JSONObject().put("type", "integer").put("description", d)
        fun numProp(d: String) = JSONObject().put("type", "number").put("description", d)
        fun strProp(d: String) = JSONObject().put("type", "string").put("description", d)
        fun boolProp(d: String) = JSONObject().put("type", "boolean").put("description", d)

        add("get_model_info", "Get model dimensions, voxel count, layers, frames, and undo state.")
        add("new_model", "Create a new empty voxel volume (1..128 per axis).", JSONObject().put("sizeX", intProp("Width")).put("sizeY", intProp("Height")).put("sizeZ", intProp("Depth")))
        add("resize_model", "Resize voxel volume dimensions preserving existing voxels.", JSONObject().put("sizeX", intProp("Width")).put("sizeY", intProp("Height")).put("sizeZ", intProp("Depth")), listOf("sizeX", "sizeY", "sizeZ"))
        add("get_voxel", "Get palette color index (0=empty, 1..255) at (x,y,z).", JSONObject().put("x", intProp("X")).put("y", intProp("Y")).put("z", intProp("Z")), listOf("x", "y", "z"))
        add("get_slice_grid", "Read a 2D slice of the voxel volume along axis 'x','y','z'.", JSONObject().put("axis", strProp("x|y|z")).put("index", intProp("Slice index")))
        add("render_view", "Render a 3D perspective PNG view from any yaw/pitch camera angle.", JSONObject().put("width", intProp("Width px")).put("height", intProp("Height px")).put("yaw", numProp("Yaw degrees")).put("pitch", numProp("Pitch degrees")).put("distanceScale", numProp("Zoom scale")))

        add(
            "set_symmetry",
            "Turn 3D mirror symmetry on/off for later edits (set_voxels, paint_voxels, fill_box, fill_sphere, fill_cylinder). Only the axes you pass change.",
            JSONObject()
                .put("x", boolProp("Mirror across X"))
                .put("y", boolProp("Mirror across Y"))
                .put("z", boolProp("Mirror across Z"))
                .put("clear", boolProp("Turn all three axes off"))
        )
        add(
            "set_voxels",
            "Place or erase an array of voxels {x,y,z,color} (color 0 erases).",
            JSONObject()
                .put("voxels", JSONArrayProp("Array of {x,y,z,color} objects"))
                .put("mirrorX", boolProp("Mirror across X"))
                .put("mirrorY", boolProp("Mirror across Y"))
                .put("mirrorZ", boolProp("Mirror across Z")),
            listOf("voxels")
        )
        add("paint_voxels", "Recolor existing non-empty voxels at {x,y,z,color}.", JSONObject().put("voxels", JSONArrayProp("Array of {x,y,z,color}")), listOf("voxels"))
        add(
            "fill_box",
            "Fill an axis-aligned box [x0..x1, y0..y1, z0..z1] with palette color index.",
            JSONObject()
                .put("x0", intProp("Min X")).put("y0", intProp("Min Y")).put("z0", intProp("Min Z"))
                .put("x1", intProp("Max X")).put("y1", intProp("Max Y")).put("z1", intProp("Max Z"))
                .put("color", intProp("Palette index 0..255"))
                .put("mirrorX", boolProp("Mirror X")).put("mirrorY", boolProp("Mirror Y")).put("mirrorZ", boolProp("Mirror Z")),
            listOf("x0", "y0", "z0", "x1", "y1", "z1", "color")
        )
        add(
            "fill_sphere",
            "Fill a 3D sphere centered at (cx,cy,cz) with radius.",
            JSONObject()
                .put("cx", numProp("Center X")).put("cy", numProp("Center Y")).put("cz", numProp("Center Z"))
                .put("radius", numProp("Radius")).put("color", intProp("Palette index"))
                .put("mirrorX", boolProp("Mirror X")).put("mirrorY", boolProp("Mirror Y")).put("mirrorZ", boolProp("Mirror Z")),
            listOf("cx", "cy", "cz", "radius", "color")
        )
        add(
            "fill_cylinder",
            "Fill a 3D cylinder along axis x, y, or z.",
            JSONObject()
                .put("cx", numProp("Base center X")).put("cy", numProp("Base center Y")).put("cz", numProp("Base center Z"))
                .put("radius", numProp("Radius")).put("height", intProp("Height")).put("axis", strProp("x|y|z"))
                .put("color", intProp("Palette index"))
                .put("mirrorX", boolProp("Mirror X")).put("mirrorY", boolProp("Mirror Y")).put("mirrorZ", boolProp("Mirror Z")),
            listOf("cx", "cy", "cz", "radius", "height", "color")
        )
        add("flood_fill_3d", "6-connected 3D flood fill starting at (x,y,z).", JSONObject().put("x", intProp("X")).put("y", intProp("Y")).put("z", intProp("Z")).put("color", intProp("Palette index")), listOf("x", "y", "z", "color"))
        add("extrude_face", "Extrude coplanar exposed face voxels by 1 voxel along normal (nx,ny,nz).", JSONObject().put("x", intProp("X")).put("y", intProp("Y")).put("z", intProp("Z")).put("nx", intProp("Normal X")).put("ny", intProp("Normal Y")).put("nz", intProp("Normal Z")).put("color", intProp("Optional override color")), listOf("x", "y", "z", "nx", "ny", "nz"))
        add("hollow_model", "Remove fully enclosed interior voxels from the active layer.")
        add("mirror_model", "Mirror active layer voxels across axis x, y, or z.", JSONObject().put("axis", strProp("x|y|z")))
        add("clear_model", "Clear all voxels on the active layer and frame.")
        add(
            "batch_calls",
            "Execute up to 64 tool calls inside a single atomic Undo transaction.",
            JSONObject().put(
                "calls",
                JSONObject()
                    .put("type", "array")
                    .put("description", "Array of {name, arguments} calls (max 64)")
                    .put(
                        "items",
                        JSONObject()
                            .put("type", "object")
                            .put(
                                "properties",
                                JSONObject()
                                    .put("name", strProp("MCP tool name to call"))
                                    .put("arguments", JSONObject().put("type", "object").put("description", "Arguments object for that tool"))
                            )
                            .put("required", JSONArray().put("name").put("arguments"))
                    )
            ),
            listOf("calls")
        )

        add(
            "render_procedural_animation",
            "Render a multi-layer, multi-frame 3D voxel model/animation from a declarative JSON spec in ONE atomic Undo step. Supports palette with PBR materials (matte/metal/emissive), shapes (box, sphere, ellipsoid, cylinder, cone, pyramid, line, voxels), mirrorX/Y/Z, hollow, and per-frame transforms (offset, bounceY, scale, rotateY90, visible).",
            JSONObject()
                .put("width", intProp("Optional volume width 1..128"))
                .put("height", intProp("Optional volume height 1..128"))
                .put("depth", intProp("Optional volume depth 1..128"))
                .put("resetModel", boolProp("Reset volume before rendering"))
                .put("clearActive", boolProp("Clear active layer before rendering"))
                .put("palette", JSONObject().put("type", "object").put("description", "Map of key -> #RRGGBB or {color, type, emission, metallic, roughness}"))
                .put("layers", JSONArrayProp("Array of {name, shapes, mirrorX, mirrorY, mirrorZ, hollow, transform}"))
                .put("shapes", JSONArrayProp("Shorthand single-layer array of shape objects"))
                .put("frames", JSONArrayProp("Array of {durationMs, transforms: {layerName: {offset, bounceY, scale, rotateY90, visible}}}"))
        )

        add("add_layer", "Add a new voxel layer and make it active.", JSONObject().put("name", strProp("Layer name")))
        add("delete_layer", "Delete layer by index.", JSONObject().put("index", intProp("Layer index")), listOf("index"))
        add("rename_layer", "Rename layer at index.", JSONObject().put("index", intProp("Layer index")).put("name", strProp("New name")), listOf("index", "name"))
        add("set_layer_visibility", "Toggle layer visibility.", JSONObject().put("index", intProp("Layer index")).put("visible", boolProp("Visible")), listOf("index", "visible"))
        add("set_layer_locked", "Lock or unlock a layer.", JSONObject().put("index", intProp("Layer index")).put("locked", boolProp("Locked")), listOf("index", "locked"))
        add("set_active_layer", "Select active layer index.", JSONObject().put("index", intProp("Layer index")), listOf("index"))

        add("add_frame", "Add animation frame.", JSONObject().put("duplicate", boolProp("Copy active frame")).put("durationMs", intProp("Frame duration ms")))
        add("delete_frame", "Delete animation frame by index.", JSONObject().put("index", intProp("Frame index")), listOf("index"))
        add("set_active_frame", "Switch active animation frame.", JSONObject().put("index", intProp("Frame index")), listOf("index"))
        add("set_frame_duration", "Set frame duration in ms.", JSONObject().put("index", intProp("Frame index")).put("durationMs", intProp("Duration ms")), listOf("index", "durationMs"))

        add("set_palette", "Replace palette colors (indices 1..N) from hex array.", JSONObject().put("colors", JSONArrayProp("Array of #RRGGBB hex strings")), listOf("colors"))
        add("update_palette_entry", "Set a single palette entry (1..255) to a #RRGGBB color.", JSONObject().put("index", intProp("Palette index 1..255")).put("color", strProp("#RRGGBB hex")), listOf("index", "color"))
        add(
            "set_material",
            "Set material properties (matte, metal, or emissive light-casting) for a palette swatch.",
            JSONObject()
                .put("index", intProp("Palette index 1..255"))
                .put("type", strProp("matte|metal|emissive"))
                .put("emission", numProp("Light emission intensity 0..2.5"))
                .put("metallic", numProp("Metallic factor 0..1"))
                .put("roughness", numProp("Roughness factor 0.05..1")),
            listOf("index", "type")
        )

        add("export_vox", "Export the model as base64-encoded MagicaVoxel .vox binary.")
        add("import_vox", "Import a base64-encoded MagicaVoxel .vox file.", JSONObject().put("voxBase64", strProp("Base64 .vox bytes")), listOf("voxBase64"))
        add("export_obj", "Export greedy-meshed 3D Wavefront .obj and .mtl strings.", JSONObject().put("mtlFileName", strProp("MTL filename reference")))
        add("export_mesh", "Export the face-culled 3D mesh as .obj + .mtl with vertex/face/material counts.", JSONObject().put("mtlFileName", strProp("MTL filename reference")))
        add("set_camera_preset", "Move the live viewport camera: iso | front | side | top | hero | bookmark.", JSONObject().put("preset", strProp("iso|front|side|top|hero|bookmark")))
        add("get_camera", "Read the live viewport camera pose and bookmark state.")
        add("save_camera_bookmark", "Save the current viewport camera pose as the custom bookmark.")
        add("export_glb", "Export greedy-meshed glTF 2.0 binary (.glb) encoded as base64.", JSONObject().put("bakeAo", boolProp("Bake per-vertex AO into vertex colors")))
        add("export_png", "Export a 3D perspective PNG render of the model.", JSONObject().put("width", intProp("Width")).put("height", intProp("Height")).put("yaw", numProp("Yaw deg")).put("pitch", numProp("Pitch deg")))
        add("export_turntable_gif", "Render and export a 360-degree animated turntable GIF89a (base64).", JSONObject().put("width", intProp("Width px")).put("height", intProp("Height px")).put("frames", intProp("Frame count 8..36")).put("pitch", numProp("Pitch deg")).put("delayMs", intProp("Frame delay ms")))
        add("undo", "Undo the last edit or batch transaction.")
        add("redo", "Redo the last undone edit.")
        add("set_selection", "Set active 3D selection box [x0..x1, y0..y1, z0..z1].", JSONObject().put("x0", intProp("Min X")).put("y0", intProp("Min Y")).put("z0", intProp("Min Z")).put("x1", intProp("Max X")).put("y1", intProp("Max Y")).put("z1", intProp("Max Z")), listOf("x0", "y0", "z0", "x1", "y1", "z1"))
        add("clear_selection", "Clear the active 3D selection box.")
        add("move_selection", "Translate voxels inside the active selection by (dx,dy,dz).", JSONObject().put("dx", intProp("Delta X")).put("dy", intProp("Delta Y")).put("dz", intProp("Delta Z")))
        add("rotate_selection", "Rotate voxels inside the active selection 90 degrees around Y.")
        add("flip_selection", "Flip voxels inside the active selection across x, y, or z.", JSONObject().put("axis", strProp("x|y|z")))
        add("crop_to_selection", "Crop the entire volume dimensions to the active 3D selection.")

        return arr
    }

    private fun extractBatchSubArgs(item: JSONObject): JSONObject {
        // Preferred: nested JSON object under "arguments" (or aliases "args" / "params")
        for (key in listOf("arguments", "args", "params")) {
            item.optJSONObject(key)?.let { return it }
            val rawStr = item.optString(key, "").trim()
            if (rawStr.startsWith("{")) {
                runCatching { JSONObject(rawStr) }.getOrNull()?.let { return it }
            }
        }
        // Fallback: some models flatten sub-tool arguments directly onto the call item object
        val reserved = setOf("name", "tool", "arguments", "args", "params")
        val flattened = JSONObject()
        val keys = item.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (k !in reserved) {
                flattened.put(k, item.opt(k))
            }
        }
        return flattened
    }

    private fun JSONArrayProp(desc: String): JSONObject =
        JSONObject().put("type", "array").put("description", desc)

    private fun parseHexArgb(hex: String): Int {
        val clean = hex.trim().removePrefix("#")
        val v = clean.toLongOrNull(16) ?: 0xFFFFFFL
        return if (clean.length <= 6) {
            (0xFF000000L or v).toInt()
        } else {
            v.toInt()
        }
    }

    private fun successResponse(id: Any, result: JSONObject): String =
        JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result).toString()

    private fun errorResponse(id: Any, code: Int, message: String): String =
        JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", id)
            .put("error", JSONObject().put("code", code).put("message", message))
            .toString()

    private fun computeToolsHash(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(StandardCharsets.UTF_8))
        return digest.take(6).joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val SERVER_NAME = "voxnib-mcp"
        const val PROTOCOL_VERSION = "2025-03-26"
        const val DEFAULT_SERVER_VERSION = "0.1.0"
    }
}
