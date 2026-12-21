package com.voxnib.studio.ai

import com.voxnib.studio.engine.ObjExport
import com.voxnib.studio.engine.VoxelCommandTarget
import com.voxnib.studio.engine.VoxelEdit
import com.voxnib.studio.engine.VoxelFrameInfo
import com.voxnib.studio.engine.VoxelLayerInfo
import com.voxnib.studio.engine.VoxelMaterial
import com.voxnib.studio.engine.VoxelMaterialType
import com.voxnib.studio.engine.VoxelModelInfo
import com.voxnib.studio.engine.VoxelRaycastHit
import com.voxnib.studio.engine.VoxelSelection
import com.voxnib.studio.mcp.McpProtocol
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class McpOpenAiSchemaConverterTest {

    private class MinimalVoxelTarget : VoxelCommandTarget {
        override fun getModelInfo(): VoxelModelInfo = VoxelModelInfo(
            sizeX = 16, sizeY = 16, sizeZ = 16,
            layerCount = 1, activeLayerIndex = 0,
            frameCount = 1, activeFrameIndex = 0,
            canUndo = true, canRedo = false,
            nonEmptyVoxels = 0,
            layers = listOf(VoxelLayerInfo(1, "Layer 1", visible = true, locked = false)),
            frames = listOf(VoxelFrameInfo(0, 150))
        )
        override fun getRevision(): Long = 1L
        override fun newModel(sx: Int, sy: Int, sz: Int) {}
        override fun resizeModel(sx: Int, sy: Int, sz: Int): Boolean = true
        override fun getVoxel(x: Int, y: Int, z: Int): Int = 0
        override fun getCompositedVolume(): ByteArray = ByteArray(16 * 16 * 16)
        override fun setVoxel(x: Int, y: Int, z: Int, colorIndex: Int, mirrorX: Boolean, mirrorY: Boolean, mirrorZ: Boolean): Int = 1
        override fun setVoxelsBatch(edits: List<VoxelEdit>, mirrorX: Boolean, mirrorY: Boolean, mirrorZ: Boolean): Int = edits.size
        override fun fillBox(x0: Int, y0: Int, z0: Int, x1: Int, y1: Int, z1: Int, colorIndex: Int, mirrorX: Boolean, mirrorY: Boolean, mirrorZ: Boolean): Int = 1
        override fun fillSphere(cx: Float, cy: Float, cz: Float, radius: Float, colorIndex: Int, mirrorX: Boolean, mirrorY: Boolean, mirrorZ: Boolean): Int = 1
        override fun fillCylinder(cx: Float, cy: Float, cz: Float, radius: Float, height: Int, axis: Int, colorIndex: Int, mirrorX: Boolean, mirrorY: Boolean, mirrorZ: Boolean): Int = 1
        override fun floodFill3D(x: Int, y: Int, z: Int, colorIndex: Int): Int = 1
        override fun extrudeFace(x: Int, y: Int, z: Int, nx: Int, ny: Int, nz: Int, colorIndex: Int): Int = 1
        override fun hollowModel(): Int = 0
        override fun mirrorModel(axis: Int): Int = 0
        override fun clearActiveLayer(): Int = 0
        override fun raycast(ox: Float, oy: Float, oz: Float, dx: Float, dy: Float, dz: Float) =
            VoxelRaycastHit(false, false, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0)
        override fun getGreedyMesh(): FloatArray = FloatArray(0)
        override fun getPalette(): IntArray = IntArray(256) { if (it == 0) 0 else 0xFFFF6B4A.toInt() }
        override fun setPaletteColor(index: Int, argb: Int) {}
        override fun setPalette(colors: IntArray) {}
        override fun getMaterials(): List<VoxelMaterial> = List(256) { VoxelMaterial() }
        override fun setMaterial(index: Int, type: VoxelMaterialType, emission: Float, metallic: Float, roughness: Float) {}
        override fun addLayer(name: String): Int = 1
        override fun deleteLayer(index: Int): Boolean = true
        override fun renameLayer(index: Int, name: String): Boolean = true
        override fun setLayerVisible(index: Int, visible: Boolean): Boolean = true
        override fun setLayerLocked(index: Int, locked: Boolean): Boolean = true
        override fun setActiveLayer(index: Int): Boolean = true
        override fun addFrame(duplicateActive: Boolean, durationMs: Int): Int = 1
        override fun deleteFrame(index: Int): Boolean = true
        override fun setActiveFrame(index: Int): Boolean = true
        override fun setFrameDuration(index: Int, durationMs: Int): Boolean = true
        override fun beginTransaction() {}
        override fun endTransaction() {}
        override fun undo(): Boolean = true
        override fun redo(): Boolean = true
        override fun writeVoxBytes(): ByteArray = byteArrayOf()
        override fun readVoxBytes(bytes: ByteArray): Boolean = true
        override fun exportObj(mtlFileName: String) = ObjExport("", "")
        override fun getSelection(): VoxelSelection = VoxelSelection()
        override fun setSelection(x0: Int, y0: Int, z0: Int, x1: Int, y1: Int, z1: Int) {}
        override fun clearSelection() {}
        override fun moveSelection(dx: Int, dy: Int, dz: Int): Int = 0
        override fun rotateSelectionY90(): Int = 0
        override fun flipSelection(axis: Int): Int = 0
        override fun cropToSelection(): Boolean = true
        override fun extractBoxVoxels(x0: Int, y0: Int, z0: Int, x1: Int, y1: Int, z1: Int): ByteArray = ByteArray(1)
        override fun placeStamp(sx: Int, sy: Int, sz: Int, voxels: ByteArray, ox: Int, oy: Int, oz: Int): Int = 1
        override fun renderPathTraced(
            width: Int, height: Int, samples: Int, bounces: Int,
            camX: Float, camY: Float, camZ: Float,
            targetX: Float, targetY: Float, targetZ: Float, timeOfDay: Int,
            transparentBg: Boolean, exposure: Float, bloomStrength: Float
        ): IntArray = IntArray(width * height)
    }

    private fun protocol(): McpProtocol = McpProtocol(
        engine = MinimalVoxelTarget(),
        pngEncoder = { _, w, h -> byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, w.toByte(), h.toByte()) }
    )

    @Test
    fun compactConversionOnlyKeepsCoreVoxelTools() {
        val proto = protocol()
        val toolsJson = proto.getToolsJson()
        val compact = McpOpenAiSchemaConverter.convertTools(toolsJson, compact = true)
        val names = compact.map { it.name }
        assertTrue(names.contains("get_model_info"))
        assertTrue(names.contains("fill_box"))
        assertTrue(names.contains("render_view"))
        assertTrue(names.contains("batch_calls"))
        assertTrue(names.contains("set_material"))
        // Not part of the compact set
        assertFalse(names.contains("export_turntable_gif"))
        assertFalse(names.contains("export_glb"))
        // Every compact tool must actually exist in the catalog
        val catalogNames = (0 until JSONObject(toolsJson).getJSONArray("tools").length())
            .map { JSONObject(toolsJson).getJSONArray("tools").getJSONObject(it).getString("name") }
            .toSet()
        McpOpenAiSchemaConverter.COMPACT_TOOL_NAMES.forEach {
            assertTrue("Compact tool missing from catalog: $it", catalogNames.contains(it))
        }
        assertEquals(McpOpenAiSchemaConverter.COMPACT_TOOL_NAMES.size, compact.size)
    }

    @Test
    fun fullConversionIncludesAllToolsWithOpenAiShape() {
        val proto = protocol()
        val toolsJson = proto.getToolsJson()
        val full = McpOpenAiSchemaConverter.convertTools(toolsJson, compact = false)
        assertEquals(proto.toolCount, full.size)
        val box = full.first { it.name == "fill_box" }
        val params = JSONObject(box.parametersJson)
        assertEquals("object", params.getString("type"))
        assertTrue(params.getJSONObject("properties").has("x0"))
        assertTrue(params.getJSONObject("properties").has("color"))
        val required = params.getJSONArray("required")
        val requiredNames = (0 until required.length()).map { required.getString(it) }.toSet()
        assertEquals(setOf("x0", "y0", "z0", "x1", "y1", "z1", "color"), requiredNames)

        val payload = OpenAiCompatClient.buildChatPayload(
            ChatRequest(
                baseUrl = "https://api.openai.com/v1",
                apiKey = "test-placeholder",
                model = "gpt-4o-mini",
                messages = listOf(OpenAiMessage.user("hi")),
                tools = listOf(box),
                temperature = 0.7
            )
        )
        val wireTool = payload.getJSONArray("tools").getJSONObject(0)
        assertEquals("function", wireTool.getString("type"))
        val fn = wireTool.getJSONObject("function")
        assertEquals("fill_box", fn.getString("name"))
        assertEquals("object", fn.getJSONObject("parameters").getString("type"))
        assertEquals("auto", payload.getString("tool_choice"))
    }

    @Test
    fun extractToolResultReadsTextAndBase64Png() {
        val pngBytes = byteArrayOf(1, 2, 3, 4, 5)
        val b64 = Base64.getEncoder().encodeToString(pngBytes)
        val reply = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 1)
            .put(
                "result",
                JSONObject()
                    .put("isError", false)
                    .put(
                        "content",
                        JSONArray()
                            .put(JSONObject().put("type", "image").put("data", b64).put("mimeType", "image/png"))
                            .put(JSONObject().put("type", "text").put("text", """{"width":512,"height":512}"""))
                    )
            )
            .toString()

        val result = McpOpenAiSchemaConverter.extractToolResult(reply)
        assertFalse(result.isError)
        assertTrue(result.text.contains("512"))
        assertEquals(1, result.images.size)
        assertEquals("image/png", result.images[0].mimeType)
        assertTrue(result.images[0].isPng())
        assertNotNull(result.firstPngBytes())
        assertEquals(5, result.firstPngBytes()!!.size)
        assertEquals(1.toByte(), result.firstPngBytes()!![0])
    }

    @Test
    fun extractToolResultHandlesJsonRpcErrorsAndEmptyPayloads() {
        val rpcError = """{"jsonrpc":"2.0","id":1,"error":{"code":-32602,"message":"Invalid params"}}"""
        val errResult = McpOpenAiSchemaConverter.extractToolResult(rpcError)
        assertTrue(errResult.isError)
        assertTrue(errResult.text.contains("Invalid params"))
        assertTrue(errResult.images.isEmpty())

        val nullResult = McpOpenAiSchemaConverter.extractToolResult(null)
        assertTrue(nullResult.isError)
        assertNull(nullResult.firstPngBytes())
    }

    @Test
    fun toolCallRpcArgumentsAreParsedAndFallbackToEmptyObject() {
        val rpc = JSONObject(
            McpOpenAiSchemaConverter.buildToolCallRpc(
                id = 7L,
                name = "fill_box",
                argumentsJson = """{"x0":0,"y0":0,"z0":0,"x1":1,"y1":1,"z1":1,"color":2}"""
            )
        )
        assertEquals("2.0", rpc.getString("jsonrpc"))
        assertEquals(7, rpc.getInt("id"))
        assertEquals("tools/call", rpc.getString("method"))
        val params = rpc.getJSONObject("params")
        assertEquals("fill_box", params.getString("name"))
        assertEquals(2, params.getJSONObject("arguments").getInt("color"))

        val brokenRpc = JSONObject(
            McpOpenAiSchemaConverter.buildToolCallRpc(8L, "undo", "{not valid json")
        )
        assertEquals(0, brokenRpc.getJSONObject("params").getJSONObject("arguments").length())
    }

    @Test
    fun summarizeArgsTruncatesLongPayloads() {
        val longArgs = JSONObject().put("blob", "x".repeat(500)).toString()
        val summary = McpOpenAiSchemaConverter.summarizeArgs(longArgs, maxLen = 60)
        assertEquals(61, summary.length)
        assertTrue(summary.endsWith("…"))
        assertEquals("{}", McpOpenAiSchemaConverter.summarizeArgs(""))
    }
}
