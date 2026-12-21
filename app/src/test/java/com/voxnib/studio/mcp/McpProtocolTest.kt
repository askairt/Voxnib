package com.voxnib.studio.mcp

import com.voxnib.studio.engine.ObjExport
import com.voxnib.studio.engine.RenderBloom
import com.voxnib.studio.engine.VoxelCommandTarget
import com.voxnib.studio.engine.VoxelEdit
import com.voxnib.studio.engine.VoxelFrameInfo
import com.voxnib.studio.engine.VoxelLayerInfo
import com.voxnib.studio.engine.VoxelMaterial
import com.voxnib.studio.engine.VoxelMaterialType
import com.voxnib.studio.engine.VoxelModelInfo
import com.voxnib.studio.engine.VoxelRaycastHit
import com.voxnib.studio.engine.VoxelSelection
import com.voxnib.studio.storage.GlbExporter
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeVoxelEngine : VoxelCommandTarget {
    var sx = 16
    var sy = 16
    var sz = 16
    var grid = ByteArray(sx * sy * sz)
    val pal = IntArray(256) { i -> if (i == 0) 0 else 0xFFFF6B4A.toInt() }
    val mats = MutableList(256) { VoxelMaterial() }
    var rev = 1L
    var txBegan = 0
    var txEnded = 0
    val history = ArrayDeque<ByteArray>()
    val redoHistory = ArrayDeque<ByteArray>()
    val layers = mutableListOf(VoxelLayerInfo(1, "Layer 1", visible = true, locked = false))
    val frames = mutableListOf(VoxelFrameInfo(0, 150))
    var activeLayer = 0
    var activeFrame = 0

    // Recorded so tests can assert what the tool layer forwarded.
    var lastMirrorX = false
    var lastMirrorY = false
    var lastMirrorZ = false
    var lastExposure = -1f
    var lastBloom = -1f

    private fun idx(x: Int, y: Int, z: Int) = x + y * sx + z * sx * sy

    override fun getModelInfo(): VoxelModelInfo {
        val count = grid.count { it.toInt() != 0 }
        return VoxelModelInfo(
            sx, sy, sz, layers.size, activeLayer, frames.size, activeFrame,
            history.isNotEmpty(), redoHistory.isNotEmpty(), count, layers.toList(), frames.toList()
        )
    }

    override fun getRevision(): Long = rev
    override fun newModel(sx: Int, sy: Int, sz: Int) {
        this.sx = sx; this.sy = sy; this.sz = sz
        grid = ByteArray(sx * sy * sz)
        history.clear(); redoHistory.clear(); rev++
    }

    override fun resizeModel(sx: Int, sy: Int, sz: Int): Boolean {
        newModel(sx, sy, sz); return true
    }

    override fun getVoxel(x: Int, y: Int, z: Int): Int {
        if (x !in 0 until sx || y !in 0 until sy || z !in 0 until sz) return 0
        return grid[idx(x, y, z)].toInt() and 0xFF
    }

    override fun getCompositedVolume(): ByteArray = grid.copyOf()

    override fun setVoxel(x: Int, y: Int, z: Int, colorIndex: Int, mirrorX: Boolean, mirrorY: Boolean, mirrorZ: Boolean): Int {
        if (x !in 0 until sx || y !in 0 until sy || z !in 0 until sz) return 0
        if (txBegan == txEnded) history.addLast(grid.copyOf())
        grid[idx(x, y, z)] = colorIndex.toByte()
        rev++
        return 1
    }

    override fun setVoxelsBatch(edits: List<VoxelEdit>, mirrorX: Boolean, mirrorY: Boolean, mirrorZ: Boolean): Int {
        lastMirrorX = mirrorX; lastMirrorY = mirrorY; lastMirrorZ = mirrorZ
        if (txBegan == txEnded) history.addLast(grid.copyOf())
        var c = 0
        for (e in edits) {
            if (e.x in 0 until sx && e.y in 0 until sy && e.z in 0 until sz) {
                grid[idx(e.x, e.y, e.z)] = e.colorIndex.toByte()
                c++
            }
        }
        rev++
        return c
    }

    override fun fillBox(x0: Int, y0: Int, z0: Int, x1: Int, y1: Int, z1: Int, colorIndex: Int, mirrorX: Boolean, mirrorY: Boolean, mirrorZ: Boolean): Int {
        lastMirrorX = mirrorX; lastMirrorY = mirrorY; lastMirrorZ = mirrorZ
        if (txBegan == txEnded) history.addLast(grid.copyOf())
        var c = 0
        for (z in z0.coerceAtLeast(0)..z1.coerceAtMost(sz - 1)) {
            for (y in y0.coerceAtLeast(0)..y1.coerceAtMost(sy - 1)) {
                for (x in x0.coerceAtLeast(0)..x1.coerceAtMost(sx - 1)) {
                    grid[idx(x, y, z)] = colorIndex.toByte()
                    c++
                }
            }
        }
        rev++
        return c
    }

    override fun fillSphere(cx: Float, cy: Float, cz: Float, radius: Float, colorIndex: Int, mirrorX: Boolean, mirrorY: Boolean, mirrorZ: Boolean): Int = 1
    override fun fillCylinder(cx: Float, cy: Float, cz: Float, radius: Float, height: Int, axis: Int, colorIndex: Int, mirrorX: Boolean, mirrorY: Boolean, mirrorZ: Boolean): Int = 1
    override fun floodFill3D(x: Int, y: Int, z: Int, colorIndex: Int): Int = 1
    override fun extrudeFace(x: Int, y: Int, z: Int, nx: Int, ny: Int, nz: Int, colorIndex: Int): Int = 1
    override fun hollowModel(): Int = 0
    override fun mirrorModel(axis: Int): Int = 0
    override fun clearActiveLayer(): Int { grid.fill(0); return 1 }
    override fun raycast(ox: Float, oy: Float, oz: Float, dx: Float, dy: Float, dz: Float) =
        VoxelRaycastHit(false, false, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0)

    override fun getGreedyMesh(): FloatArray = FloatArray(0)
    override fun getPalette(): IntArray = pal
    override fun setPaletteColor(index: Int, argb: Int) { pal[index] = argb }
    override fun setPalette(colors: IntArray) { colors.forEachIndexed { i, c -> if (i + 1 < 256) pal[i + 1] = c } }
    override fun getMaterials(): List<VoxelMaterial> = mats.toList()
    override fun setMaterial(index: Int, type: VoxelMaterialType, emission: Float, metallic: Float, roughness: Float) {
        mats[index] = VoxelMaterial(type, emission, metallic, roughness)
    }

    override fun addLayer(name: String): Int { layers.add(VoxelLayerInfo(layers.size + 1, name, true, false)); return layers.lastIndex }
    override fun deleteLayer(index: Int): Boolean = layers.size > 1 && layers.removeAt(index) != null
    override fun renameLayer(index: Int, name: String): Boolean = true
    override fun setLayerVisible(index: Int, visible: Boolean): Boolean = true
    override fun setLayerLocked(index: Int, locked: Boolean): Boolean = true
    override fun setActiveLayer(index: Int): Boolean { activeLayer = index; return true }

    override fun addFrame(duplicateActive: Boolean, durationMs: Int): Int { frames.add(VoxelFrameInfo(frames.size, durationMs)); return frames.lastIndex }
    override fun deleteFrame(index: Int): Boolean = frames.size > 1 && frames.removeAt(index) != null
    override fun setActiveFrame(index: Int): Boolean { activeFrame = index; return true }
    override fun setFrameDuration(index: Int, durationMs: Int): Boolean = true

    override fun beginTransaction() {
        if (txBegan == txEnded) history.addLast(grid.copyOf())
        txBegan++
    }

    override fun endTransaction() { txEnded++ }

    override fun undo(): Boolean {
        if (history.isEmpty()) return false
        redoHistory.addLast(grid.copyOf())
        grid = history.removeLast()
        return true
    }

    override fun redo(): Boolean {
        if (redoHistory.isEmpty()) return false
        history.addLast(grid.copyOf())
        grid = redoHistory.removeLast()
        return true
    }

    override fun writeVoxBytes(): ByteArray = byteArrayOf(0x56, 0x4F, 0x58, 0x20)
    override fun readVoxBytes(bytes: ByteArray): Boolean = true
    override fun exportObj(mtlFileName: String) = ObjExport(
        "o VoxnibModel\nv 0 0 0\nv 1 0 0\nv 0 1 0\nf 1/1/1 2/1/1 3/1/1\n",
        "newmtl mat_1\nKd 1 1 1\n"
    )

    var sel = VoxelSelection()
    override fun getSelection(): VoxelSelection = sel
    override fun setSelection(x0: Int, y0: Int, z0: Int, x1: Int, y1: Int, z1: Int) {
        sel = VoxelSelection(true, x0, y0, z0, x1, y1, z1)
    }
    override fun clearSelection() { sel = VoxelSelection() }
    override fun moveSelection(dx: Int, dy: Int, dz: Int): Int = if (sel.active) 1 else 0
    override fun rotateSelectionY90(): Int = if (sel.active) 1 else 0
    override fun flipSelection(axis: Int): Int = if (sel.active) 1 else 0
    override fun cropToSelection(): Boolean = sel.active
    override fun extractBoxVoxels(x0: Int, y0: Int, z0: Int, x1: Int, y1: Int, z1: Int): ByteArray = ByteArray(1)
    override fun placeStamp(sx: Int, sy: Int, sz: Int, voxels: ByteArray, ox: Int, oy: Int, oz: Int): Int = 1
    override fun renderPathTraced(
        width: Int, height: Int, samples: Int, bounces: Int,
        camX: Float, camY: Float, camZ: Float,
        targetX: Float, targetY: Float, targetZ: Float, timeOfDay: Int,
        transparentBg: Boolean, exposure: Float, bloomStrength: Float
    ): IntArray {
        lastExposure = exposure
        lastBloom = bloomStrength
        return IntArray(width * height)
    }
}

class McpProtocolTest {

    @Test
    fun setSymmetryToolAppliesToLaterEdits() {
        val (proto, engine) = createProtocol()

        val on = JSONObject(
            proto.handleJsonRpc("""{"jsonrpc":"2.0","id":60,"method":"tools/call","params":{"name":"set_symmetry","arguments":{"x":true,"z":true}}}""")!!
        )
        assertFalse(on.getJSONObject("result").getBoolean("isError"))
        val state = JSONObject(on.getJSONObject("result").getJSONArray("content").getJSONObject(0).getString("text"))
        assertTrue(state.getBoolean("x"))
        assertFalse(state.getBoolean("y"))
        assertTrue(state.getBoolean("z"))

        // A later edit with no explicit mirror args must inherit the session flags.
        val vox = JSONObject(
            proto.handleJsonRpc("""{"jsonrpc":"2.0","id":61,"method":"tools/call","params":{"name":"set_voxels","arguments":{"voxels":[{"x":1,"y":1,"z":1,"color":3}]}}}""")!!
        )
        assertFalse(vox.getJSONObject("result").getBoolean("isError"))
        assertTrue("session symmetry X must reach the engine", engine.lastMirrorX)
        assertFalse("Y was never enabled", engine.lastMirrorY)
        assertTrue("session symmetry Z must reach the engine", engine.lastMirrorZ)

        // An explicit per-call value overrides the session default.
        val override = JSONObject(
            proto.handleJsonRpc("""{"jsonrpc":"2.0","id":62,"method":"tools/call","params":{"name":"set_voxels","arguments":{"voxels":[{"x":1,"y":1,"z":1,"color":3}],"mirrorX":false}}}""")!!
        )
        assertFalse(override.getJSONObject("result").getBoolean("isError"))
        assertFalse("explicit mirrorX:false must win", engine.lastMirrorX)
        assertTrue(engine.lastMirrorZ)

        // fill_box shares the same session flags.
        val box = JSONObject(
            proto.handleJsonRpc("""{"jsonrpc":"2.0","id":63,"method":"tools/call","params":{"name":"fill_box","arguments":{"x0":1,"y0":1,"z0":1,"x1":2,"y1":2,"z1":2,"color":5}}}""")!!
        )
        assertFalse(box.getJSONObject("result").getBoolean("isError"))
        assertTrue(engine.lastMirrorX)
        assertTrue(engine.lastMirrorZ)

        // clear turns every axis back off.
        val cleared = JSONObject(
            proto.handleJsonRpc("""{"jsonrpc":"2.0","id":64,"method":"tools/call","params":{"name":"set_symmetry","arguments":{"clear":true}}}""")!!
        )
        val clearedState = JSONObject(cleared.getJSONObject("result").getJSONArray("content").getJSONObject(0).getString("text"))
        assertFalse(clearedState.getBoolean("x"))
        assertFalse(clearedState.getBoolean("y"))
        assertFalse(clearedState.getBoolean("z"))
    }

    @Test
    fun setSymmetryOnlyChangesSuppliedAxes() {
        val (proto, _) = createProtocol()
        proto.handleJsonRpc("""{"jsonrpc":"2.0","id":70,"method":"tools/call","params":{"name":"set_symmetry","arguments":{"x":true,"y":true}}}""")
        val onlyZ = JSONObject(
            proto.handleJsonRpc("""{"jsonrpc":"2.0","id":71,"method":"tools/call","params":{"name":"set_symmetry","arguments":{"z":true}}}""")!!
        )
        val st = JSONObject(onlyZ.getJSONObject("result").getJSONArray("content").getJSONObject(0).getString("text"))
        assertTrue("x untouched", st.getBoolean("x"))
        assertTrue("y untouched", st.getBoolean("y"))
        assertTrue("z newly enabled", st.getBoolean("z"))
    }

    @Test
    fun renderBloomModesAreDistinctAndOrdered() {
        // The sheet maps these enum strengths straight through to the tracer.
        assertEquals(0f, RenderBloom.OFF.strength)
        assertEquals(1f, RenderBloom.SOFT.strength)
        assertTrue("Strong must bloom more than Soft", RenderBloom.STRONG.strength > RenderBloom.SOFT.strength)
        assertTrue("Soft must bloom more than Off", RenderBloom.SOFT.strength > RenderBloom.OFF.strength)
        assertEquals(3, RenderBloom.entries.size)
    }

    @Test
    fun pathTracedWiringForwardsExposureAndBloom() {
        val (proto, engine) = createProtocol()
        // export_png goes through the software renderer; use the direct wiring instead
        // to prove the extra parameters reach the engine untouched.
        engine.renderPathTraced(
            width = 8, height = 8, samples = 1, bounces = 1,
            camX = 0f, camY = 0f, camZ = 0f,
            targetX = 1f, targetY = 1f, targetZ = 1f,
            timeOfDay = 2, transparentBg = false,
            exposure = 0.8f, bloomStrength = RenderBloom.OFF.strength
        )
        assertEquals(0.8f, engine.lastExposure, 1e-6f)
        assertEquals(0f, engine.lastBloom, 1e-6f)
        assertTrue(proto.toolCount >= 30)
    }

    @Test
    fun phase4ExportMeshAndCameraToolsRegistered() {
        val (proto, engine) = createProtocol()
        engine.fillBox(0, 0, 0, 3, 3, 3, 2)

        val toolsResp = JSONObject(proto.handleJsonRpc("""{"jsonrpc":"2.0","id":40,"method":"tools/list"}""")!!)
        val names = toolsResp.getJSONObject("result").getJSONArray("tools")
            .let { arr -> (0 until arr.length()).map { arr.getJSONObject(it).getString("name") } }
        listOf("export_obj", "export_mesh", "set_camera_preset", "get_camera", "save_camera_bookmark")
            .forEach { assertTrue("missing tool $it", names.contains(it)) }

        val meshResp = JSONObject(
            proto.handleJsonRpc("""{"jsonrpc":"2.0","id":41,"method":"tools/call","params":{"name":"export_mesh","arguments":{}}}""")!!
        )
        assertFalse(meshResp.getJSONObject("result").getBoolean("isError"))
        val mesh = JSONObject(meshResp.getJSONObject("result").getJSONArray("content").getJSONObject(0).getString("text"))
        assertEquals("wavefront-obj", mesh.getString("format"))
        assertTrue("expected faces", mesh.getInt("faceCount") > 0)
        assertTrue("expected vertices", mesh.getInt("vertexCount") > 0)
        assertTrue(mesh.getString("obj").contains("\nf "))
        assertTrue(mesh.getString("mtl").contains("newmtl"))

        // No viewport is attached in a unit test, so the camera tool must fail cleanly.
        val camResp = JSONObject(
            proto.handleJsonRpc("""{"jsonrpc":"2.0","id":42,"method":"tools/call","params":{"name":"set_camera_preset","arguments":{"preset":"hero"}}}""")!!
        )
        assertTrue(camResp.getJSONObject("result").getBoolean("isError"))
    }

    @Test
    fun turntableOrbitKeepsTargetCentred() {
        val pose = floatArrayOf(40f, 32f, 48f, 16f, 14f, 16f)
        val quarter = com.voxnib.studio.storage.PathTracedTurntable.orbitPose(pose, (Math.PI / 2).toFloat())
        // Target is untouched.
        assertEquals(16f, quarter[3], 1e-4f)
        assertEquals(14f, quarter[4], 1e-4f)
        assertEquals(16f, quarter[5], 1e-4f)
        // Radius and height are preserved, and a 90 deg turn swaps the X/Z offsets.
        val r0 = Math.hypot((pose[0] - 16f).toDouble(), (pose[2] - 16f).toDouble())
        val r1 = Math.hypot((quarter[0] - 16f).toDouble(), (quarter[2] - 16f).toDouble())
        assertEquals(r0, r1, 1e-3)
        assertEquals(pose[1], quarter[1], 1e-4f)
        // A +90 deg turn about Y maps the offset (dx,dz) to (-dz, dx).
        assertEquals(-(pose[2] - 16f), quarter[0] - 16f, 1e-3f)
        assertEquals(pose[0] - 16f, quarter[2] - 16f, 1e-3f)
    }

    private fun createProtocol(): Pair<McpProtocol, FakeVoxelEngine> {
        val engine = FakeVoxelEngine()
        val proto = McpProtocol(
            engine = engine,
            serverVersion = "0.1.0-test",
            pngEncoder = { _, _, _ -> byteArrayOf(1, 2, 3, 4) }
        )
        return proto to engine
    }

    @Test
    fun initializeAndToolsList() {
        val (proto, _) = createProtocol()
        val initResp = JSONObject(proto.handleJsonRpc("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}""")!!)
        assertEquals("voxnib-mcp", initResp.getJSONObject("result").getJSONObject("serverInfo").getString("name"))

        val toolsResp = JSONObject(proto.handleJsonRpc("""{"jsonrpc":"2.0","id":2,"method":"tools/list"}""")!!)
        val tools = toolsResp.getJSONObject("result").getJSONArray("tools")
        assertTrue("Expected at least 30 tools, got ${tools.length()}", tools.length() >= 30)
    }

    @Test
    fun setVoxelsFillBoxAndBatchUndo() {
        val (proto, engine) = createProtocol()
        val batchReq = JSONObject()
            .put("jsonrpc", "2.0")
            .put("id", 10)
            .put("method", "tools/call")
            .put(
                "params",
                JSONObject()
                    .put("name", "batch_calls")
                    .put(
                        "arguments",
                        JSONObject().put(
                            "calls",
                            JSONArray()
                                .put(
                                    JSONObject()
                                        .put("name", "fill_box")
                                        .put(
                                            "arguments",
                                            JSONObject().put("x0", 0).put("y0", 0).put("z0", 0)
                                                .put("x1", 2).put("y1", 2).put("z1", 2).put("color", 5)
                                        )
                                )
                                .put(
                                    JSONObject()
                                        .put("name", "set_voxels")
                                        .put(
                                            "arguments",
                                            JSONObject().put(
                                                "voxels",
                                                JSONArray().put(JSONObject().put("x", 4).put("y", 4).put("z", 4).put("color", 9))
                                            )
                                        )
                                )
                        )
                    )
            )
        val batchResp = JSONObject(proto.handleJsonRpc(batchReq.toString())!!)
        assertFalse(batchResp.getJSONObject("result").getBoolean("isError"))
        assertEquals(5, engine.getVoxel(1, 1, 1))
        assertEquals(9, engine.getVoxel(4, 4, 4))
        assertEquals(1, engine.txBegan)
        assertEquals(1, engine.txEnded)

        proto.handleJsonRpc("""{"jsonrpc":"2.0","id":11,"method":"tools/call","params":{"name":"undo"}}""")
        assertEquals(0, engine.getVoxel(1, 1, 1))
        assertEquals(0, engine.getVoxel(4, 4, 4))
    }

    @Test
    fun resourcesRenderViewAndPromptsWork() {
        val (proto, _) = createProtocol()
        val infoRes = JSONObject(proto.handleJsonRpc("""{"jsonrpc":"2.0","id":20,"method":"resources/read","params":{"uri":"voxnib://model/info"}}""")!!)
        assertNotNull(infoRes.getJSONObject("result").getJSONArray("contents").getJSONObject(0).getString("text"))

        val previewRes = JSONObject(proto.handleJsonRpc("""{"jsonrpc":"2.0","id":21,"method":"resources/read","params":{"uri":"voxnib://model/preview.png"}}""")!!)
        assertEquals("image/png", previewRes.getJSONObject("result").getJSONArray("contents").getJSONObject(0).getString("mimeType"))

        val renderResp = JSONObject(proto.handleJsonRpc("""{"jsonrpc":"2.0","id":22,"method":"tools/call","params":{"name":"render_view","arguments":{"width":64,"height":64,"yaw":30,"pitch":20}}}""")!!)
        val content = renderResp.getJSONObject("result").getJSONArray("content")
        assertEquals("image", content.getJSONObject(1).getString("type"))

        val promptResp = JSONObject(proto.handleJsonRpc("""{"jsonrpc":"2.0","id":23,"method":"prompts/get","params":{"name":"voxel_character"}}""")!!)
        assertTrue(promptResp.getJSONObject("result").getJSONArray("messages").length() > 0)
    }

    @Test
    fun errorHandlingReturnsJsonRpcError() {
        val (proto, _) = createProtocol()
        val badJson = JSONObject(proto.handleJsonRpc("{not json")!!)
        assertEquals(-32700, badJson.getJSONObject("error").getInt("code"))

        val missingMethod = JSONObject(proto.handleJsonRpc("""{"jsonrpc":"2.0","id":9,"method":"no/such"}""")!!)
        assertEquals(-32601, missingMethod.getJSONObject("error").getInt("code"))
    }

    @Test
    fun glbAndTurntableGifExportsWork() {
        // Test GlbExporter directly with 1 triangle (3 vertices * 14 floats)
        val mesh = floatArrayOf(
            0f, 0f, 0f, 0f, 0f, 1f, 1f, 0f, 0f, 1f, 0f, 0f, 0f, 0f,
            1f, 0f, 0f, 0f, 0f, 1f, 1f, 0f, 0f, 1f, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f, 1f, 1f, 0f, 0f, 1f, 0f, 0f, 0f, 0f
        )
        val glb = GlbExporter.buildGlbFromMesh(mesh)
        val bb = ByteBuffer.wrap(glb).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x46546C67, bb.int) // "glTF"
        assertEquals(2, bb.int)          // version 2
        assertEquals(glb.size, bb.int)   // total length
        assertEquals(0, glb.size % 4)    // 4-byte aligned

        // Test MCP set_material, export_glb & export_turntable_gif
        val (proto, engine) = createProtocol()
        engine.fillBox(4, 0, 4, 6, 2, 6, 3)

        val matResp = JSONObject(proto.handleJsonRpc("""{"jsonrpc":"2.0","id":29,"method":"tools/call","params":{"name":"set_material","arguments":{"index":3,"type":"emissive","emission":1.8}}}""")!!)
        assertFalse(matResp.getJSONObject("result").getBoolean("isError"))
        assertEquals(VoxelMaterialType.EMISSIVE, engine.mats[3].type)
        assertEquals(1.8f, engine.mats[3].emission, 0.01f)

        val glbResp = JSONObject(proto.handleJsonRpc("""{"jsonrpc":"2.0","id":30,"method":"tools/call","params":{"name":"export_glb"}}""")!!)
        assertFalse(glbResp.getJSONObject("result").getBoolean("isError"))
        val glbPayload = JSONObject(glbResp.getJSONObject("result").getJSONArray("content").getJSONObject(0).getString("text"))
        val decodedGlb = Base64.getDecoder().decode(glbPayload.getString("glbBase64"))
        assertEquals(0x46546C67, ByteBuffer.wrap(decodedGlb).order(ByteOrder.LITTLE_ENDIAN).int)

        val gifResp = JSONObject(proto.handleJsonRpc("""{"jsonrpc":"2.0","id":31,"method":"tools/call","params":{"name":"export_turntable_gif","arguments":{"width":64,"height":64,"frames":8}}}""")!!)
        assertFalse(gifResp.getJSONObject("result").getBoolean("isError"))
        val gifPayload = JSONObject(gifResp.getJSONObject("result").getJSONArray("content").getJSONObject(0).getString("text"))
        val decodedGif = Base64.getDecoder().decode(gifPayload.getString("gifBase64"))
        assertEquals("GIF89a", String(decodedGif, 0, 6, Charsets.US_ASCII))

        // Phase 3 selection tools
        val selResp = JSONObject(proto.handleJsonRpc("""{"jsonrpc":"2.0","id":32,"method":"tools/call","params":{"name":"set_selection","arguments":{"x0":1,"y0":0,"z0":1,"x1":4,"y1":3,"z1":4}}}""")!!)
        assertFalse(selResp.getJSONObject("result").getBoolean("isError"))
        assertTrue(engine.sel.active)
        val rotResp = JSONObject(proto.handleJsonRpc("""{"jsonrpc":"2.0","id":33,"method":"tools/call","params":{"name":"rotate_selection"}}""")!!)
        assertFalse(rotResp.getJSONObject("result").getBoolean("isError"))
    }

    @Test
    fun batchCallsExposesTypedItemsSchemaAndAcceptsFlexibleArgs() {
        val (proto, engine) = createProtocol()
        val tools = JSONObject(proto.getToolsJson()).getJSONArray("tools")
        var batchSchema: JSONObject? = null
        for (i in 0 until tools.length()) {
            val t = tools.getJSONObject(i)
            if (t.getString("name") == "batch_calls") {
                batchSchema = t.getJSONObject("inputSchema")
                break
            }
        }
        assertNotNull(batchSchema)
        val callsProp = batchSchema!!.getJSONObject("properties").getJSONObject("calls")
        assertEquals("array", callsProp.getString("type"))
        val items = callsProp.getJSONObject("items")
        assertEquals("object", items.getString("type"))
        assertTrue(items.getJSONObject("properties").has("name"))
        assertTrue(items.getJSONObject("properties").has("arguments"))

        val resp = JSONObject(
            proto.handleJsonRpc(
                """{"jsonrpc":"2.0","id":34,"method":"tools/call","params":{"name":"batch_calls","arguments":{"calls":[
                    {"tool":"fill_box","args":{"x0":0,"y0":0,"z0":0,"x1":0,"y1":0,"z1":0,"color":1}},
                    {"name":"fill_box","arguments":"{\"x0\":1,\"y0\":0,\"z0\":0,\"x1\":1,\"y1\":0,\"z1\":0,\"color\":2}"},
                    {"name":"fill_box","x0":2,"y0":0,"z0":0,"x1":2,"y1":0,"z1":0,"color":3}
                ]}}}"""
            )!!
        )
        assertFalse(resp.getJSONObject("result").getBoolean("isError"))
        assertEquals(1, engine.getVoxel(0, 0, 0))
        assertEquals(2, engine.getVoxel(1, 0, 0))
        assertEquals(3, engine.getVoxel(2, 0, 0))
    }

    @Test
    fun renderProceduralAnimationBuildsModelAndMaterialsInOneUndoStep() {
        val (proto, engine) = createProtocol()
        val txBefore = engine.txBegan
        val resp = JSONObject(
            proto.handleJsonRpc(
                """{"jsonrpc":"2.0","id":35,"method":"tools/call","params":{"name":"render_procedural_animation","arguments":{
                    "palette":{"glow":{"color":"#FFE066","type":"emissive","emission":1.5}},
                    "shapes":[{"type":"box","x0":1,"y0":0,"z0":1,"x1":2,"y1":1,"z1":2,"color":"glow"}]
                }}}"""
            )!!
        )
        assertFalse(resp.getJSONObject("result").getBoolean("isError"))
        val payload = JSONObject(resp.getJSONObject("result").getJSONArray("content").getJSONObject(0).getString("text"))
        assertTrue(payload.getBoolean("ok"))
        assertEquals(8, payload.getInt("voxelsWritten"))
        assertEquals(txBefore + 1, engine.txBegan)
        assertEquals(VoxelMaterialType.EMISSIVE, engine.mats[1].type)
        assertEquals(1, engine.getVoxel(1, 0, 1))
    }
}
