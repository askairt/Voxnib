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
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ProceduralVoxelEngineTest {

    private class MemoryVoxelTarget(
        var sx: Int = 16,
        var sy: Int = 16,
        var sz: Int = 16
    ) : VoxelCommandTarget {
        val layers = mutableListOf(VoxelLayerInfo(1, "Layer 1", visible = true, locked = false))
        val frames = mutableListOf(VoxelFrameInfo(0, 150))
        val grids = mutableMapOf<Pair<Int, Int>, ByteArray>() // (layer, frame) -> grid
        val pal = IntArray(256)
        val mats = MutableList(256) { VoxelMaterial() }
        var activeLayer = 0
        var activeFrame = 0
        var txDepth = 0
        var txCount = 0

        private fun idx(x: Int, y: Int, z: Int) = x + y * sx + z * sx * sy
        private fun currentGrid(): ByteArray = grids.getOrPut(activeLayer to activeFrame) { ByteArray(sx * sy * sz) }

        fun voxelAt(layer: Int, frame: Int, x: Int, y: Int, z: Int): Int {
            val g = grids[layer to frame] ?: return 0
            return g[idx(x, y, z)].toInt() and 0xFF
        }

        fun countVoxels(layer: Int, frame: Int): Int =
            grids[layer to frame]?.count { it.toInt() != 0 } ?: 0

        override fun getModelInfo(): VoxelModelInfo = VoxelModelInfo(
            sizeX = sx, sizeY = sy, sizeZ = sz,
            layerCount = layers.size, activeLayerIndex = activeLayer,
            frameCount = frames.size, activeFrameIndex = activeFrame,
            canUndo = txCount > 0, canRedo = false,
            nonEmptyVoxels = grids.values.sumOf { g -> g.count { it.toInt() != 0 } },
            layers = layers.toList(), frames = frames.toList()
        )
        override fun getRevision(): Long = 1L
        override fun newModel(sx: Int, sy: Int, sz: Int) {
            this.sx = sx; this.sy = sy; this.sz = sz
            layers.clear(); layers.add(VoxelLayerInfo(1, "Layer 1", true, false))
            frames.clear(); frames.add(VoxelFrameInfo(0, 150))
            grids.clear(); activeLayer = 0; activeFrame = 0
        }
        override fun resizeModel(sx: Int, sy: Int, sz: Int): Boolean = true
        override fun getVoxel(x: Int, y: Int, z: Int): Int = currentGrid()[idx(x, y, z)].toInt() and 0xFF
        override fun getCompositedVolume(): ByteArray = currentGrid().copyOf()
        override fun setVoxel(x: Int, y: Int, z: Int, colorIndex: Int, mirrorX: Boolean, mirrorY: Boolean, mirrorZ: Boolean): Int {
            currentGrid()[idx(x, y, z)] = colorIndex.toByte(); return 1
        }
        override fun setVoxelsBatch(edits: List<VoxelEdit>, mirrorX: Boolean, mirrorY: Boolean, mirrorZ: Boolean): Int {
            val g = currentGrid()
            var c = 0
            for (e in edits) {
                if (e.x in 0 until sx && e.y in 0 until sy && e.z in 0 until sz) {
                    g[idx(e.x, e.y, e.z)] = e.colorIndex.toByte(); c++
                }
            }
            return c
        }
        override fun fillBox(x0: Int, y0: Int, z0: Int, x1: Int, y1: Int, z1: Int, colorIndex: Int, mirrorX: Boolean, mirrorY: Boolean, mirrorZ: Boolean): Int = 0
        override fun fillSphere(cx: Float, cy: Float, cz: Float, radius: Float, colorIndex: Int, mirrorX: Boolean, mirrorY: Boolean, mirrorZ: Boolean): Int = 0
        override fun fillCylinder(cx: Float, cy: Float, cz: Float, radius: Float, height: Int, axis: Int, colorIndex: Int, mirrorX: Boolean, mirrorY: Boolean, mirrorZ: Boolean): Int = 0
        override fun floodFill3D(x: Int, y: Int, z: Int, colorIndex: Int): Int = 0
        override fun extrudeFace(x: Int, y: Int, z: Int, nx: Int, ny: Int, nz: Int, colorIndex: Int): Int = 0
        override fun hollowModel(): Int = 0
        override fun mirrorModel(axis: Int): Int = 0
        override fun clearActiveLayer(): Int { currentGrid().fill(0); return 1 }
        override fun raycast(ox: Float, oy: Float, oz: Float, dx: Float, dy: Float, dz: Float) =
            VoxelRaycastHit(false, false, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0)
        override fun getGreedyMesh(): FloatArray = FloatArray(0)
        override fun getPalette(): IntArray = pal
        override fun setPaletteColor(index: Int, argb: Int) { pal[index] = argb }
        override fun setPalette(colors: IntArray) {}
        override fun getMaterials(): List<VoxelMaterial> = mats.toList()
        override fun setMaterial(index: Int, type: VoxelMaterialType, emission: Float, metallic: Float, roughness: Float) {
            mats[index] = VoxelMaterial(type, emission, metallic, roughness)
        }
        override fun addLayer(name: String): Int {
            layers.add(VoxelLayerInfo(layers.size + 1, name, true, false))
            activeLayer = layers.lastIndex
            return activeLayer
        }
        override fun deleteLayer(index: Int): Boolean = true
        override fun renameLayer(index: Int, name: String): Boolean {
            layers[index] = layers[index].copy(name = name); return true
        }
        override fun setLayerVisible(index: Int, visible: Boolean): Boolean = true
        override fun setLayerLocked(index: Int, locked: Boolean): Boolean = true
        override fun setActiveLayer(index: Int): Boolean { activeLayer = index; return true }
        override fun addFrame(duplicateActive: Boolean, durationMs: Int): Int {
            frames.add(VoxelFrameInfo(frames.size, durationMs))
            activeFrame = frames.lastIndex
            return activeFrame
        }
        override fun deleteFrame(index: Int): Boolean = true
        override fun setActiveFrame(index: Int): Boolean { activeFrame = index; return true }
        override fun setFrameDuration(index: Int, durationMs: Int): Boolean {
            frames[index] = frames[index].copy(durationMs = durationMs); return true
        }
        override fun beginTransaction() {
            if (txDepth == 0) txCount++
            txDepth++
        }
        override fun endTransaction() { txDepth-- }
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

    @Test
    fun rendersBoxWithPaletteMaterialsInSingleTransaction() {
        val target = MemoryVoxelTarget()
        val spec = JSONObject(
            """
            {
              "palette": {
                "stone": "#6B7280",
                "glow": { "color": "#FFD166", "type": "emissive", "emission": 1.6 }
              },
              "layers": [
                {
                  "name": "Lantern",
                  "shapes": [
                    { "type": "box", "x0": 2, "y0": 0, "z0": 2, "x1": 4, "y1": 2, "z1": 4, "color": "stone" },
                    { "type": "voxels", "points": [[3, 1, 3, "glow"]] }
                  ]
                }
              ]
            }
            """.trimIndent()
        )
        val res = ProceduralVoxelEngine.render(target, spec)
        assertEquals(1, target.txCount)
        assertEquals(1, res.layersCreated)
        assertEquals(1, res.framesCreated)
        assertEquals(2, res.paletteEntries)
        assertEquals(27, target.countVoxels(0, 0))
        val stoneIdx = target.voxelAt(0, 0, 2, 0, 2)
        val glowIdx = target.voxelAt(0, 0, 3, 1, 3)
        assertTrue(stoneIdx in 1..2)
        assertTrue(glowIdx in 1..2)
        assertTrue(stoneIdx != glowIdx)
        assertEquals(VoxelMaterialType.EMISSIVE, target.mats[glowIdx].type)
        assertEquals(1.6f, target.mats[glowIdx].emission, 0.01f)
        assertEquals("Lantern", target.layers[0].name)
    }

    @Test
    fun mirrorsAndHollowsLayerGeometry() {
        val target = MemoryVoxelTarget(sx = 10, sy = 10, sz = 10)
        val spec = JSONObject(
            """
            {
              "palette": { "a": "#FF0000" },
              "layers": [
                {
                  "name": "Sym",
                  "mirrorX": true,
                  "hollow": true,
                  "shapes": [
                    { "type": "box", "x0": 0, "y0": 0, "z0": 0, "x1": 2, "y1": 2, "z1": 2, "color": "a" }
                  ]
                }
              ]
            }
            """.trimIndent()
        )
        ProceduralVoxelEngine.render(target, spec)
        // Mirrored to x=7..9
        assertEquals(1, target.voxelAt(0, 0, 9, 0, 0))
        // Interior voxel (1,1,1) hollowed out
        assertEquals(0, target.voxelAt(0, 0, 1, 1, 1))
        // Exterior voxel (0,0,0) preserved
        assertEquals(1, target.voxelAt(0, 0, 0, 0, 0))
    }

    @Test
    fun rendersMultiFrameAnimationWithBounceAndVisibility() {
        val target = MemoryVoxelTarget(sx = 12, sy = 12, sz = 12)
        val spec = JSONObject(
            """
            {
              "palette": { "body": "#38BDF8", "spark": "#FBBF24" },
              "layers": [
                {
                  "name": "Body",
                  "shapes": [{ "type": "box", "x0": 5, "y0": 0, "z0": 5, "x1": 6, "y1": 1, "z1": 6, "color": "body" }]
                },
                {
                  "name": "Spark",
                  "shapes": [{ "type": "voxels", "points": [[5, 4, 5, "spark"]] }]
                }
              ],
              "frames": [
                { "durationMs": 100, "transforms": { "Body": { "bounceY": 0 }, "Spark": { "visible": true } } },
                { "durationMs": 150, "transforms": { "Body": { "bounceY": 3 }, "Spark": { "visible": false } } }
              ]
            }
            """.trimIndent()
        )
        val res = ProceduralVoxelEngine.render(target, spec)
        assertEquals(2, res.layersCreated)
        assertEquals(2, res.framesCreated)
        assertEquals(100, target.frames[0].durationMs)
        assertEquals(150, target.frames[1].durationMs)
        // Frame 0: Body at y=0, Spark visible
        val bodyIdx = target.voxelAt(0, 0, 5, 0, 5)
        val sparkIdx = target.voxelAt(1, 0, 5, 4, 5)
        assertTrue(bodyIdx in 1..2)
        assertTrue(sparkIdx in 1..2)
        assertTrue(bodyIdx != sparkIdx)
        // Frame 1: Body shifted up by +3, Spark hidden
        assertEquals(0, target.voxelAt(0, 1, 5, 0, 5))
        assertEquals(bodyIdx, target.voxelAt(0, 1, 5, 3, 5))
        assertEquals(0, target.countVoxels(1, 1))
    }

    @Test
    fun supportsShorthandPrimitivesSphereCylinderConeLine() {
        val target = MemoryVoxelTarget(sx = 16, sy = 16, sz = 16)
        val spec = JSONObject(
            """
            {
              "palette": { "c": "#34D399" },
              "shapes": [
                { "type": "sphere", "cx": 4, "cy": 4, "cz": 4, "radius": 2, "color": "c" },
                { "type": "ellipsoid", "cx": 11, "cy": 4, "cz": 4, "rx": 2, "ry": 3, "rz": 1.5, "color": "c" },
                { "type": "cylinder", "cx": 4, "cy": 0, "cz": 11, "radius": 2, "height": 5, "axis": "y", "color": "c" },
                { "type": "cone", "cx": 11, "cy": 0, "cz": 11, "radius": 2, "height": 4, "color": "c" },
                { "type": "line", "x0": 0, "y0": 15, "z0": 0, "x1": 5, "y1": 15, "z1": 0, "color": "c" }
              ]
            }
            """.trimIndent()
        )
        val res = ProceduralVoxelEngine.render(target, spec)
        assertTrue(res.voxelsWritten > 40)
        assertEquals(1, target.voxelAt(0, 0, 4, 4, 4))
        assertEquals(1, target.voxelAt(0, 0, 0, 15, 0))
        assertEquals(1, target.voxelAt(0, 0, 5, 15, 0))
    }

    @Test
    fun rejectsEmptySpec() {
        val target = MemoryVoxelTarget()
        try {
            ProceduralVoxelEngine.render(target, JSONObject("{}"))
            fail("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }
}
