package com.voxnib.studio.engine

data class VoxelLayerInfo(
    val id: Int,
    val name: String,
    val visible: Boolean,
    val locked: Boolean
)

data class VoxelFrameInfo(
    val index: Int,
    val durationMs: Int
)

data class VoxelModelInfo(
    val sizeX: Int,
    val sizeY: Int,
    val sizeZ: Int,
    val layerCount: Int,
    val activeLayerIndex: Int,
    val frameCount: Int,
    val activeFrameIndex: Int,
    val canUndo: Boolean,
    val canRedo: Boolean,
    val nonEmptyVoxels: Int,
    val layers: List<VoxelLayerInfo>,
    val frames: List<VoxelFrameInfo>
)

data class VoxelRaycastHit(
    val hit: Boolean,
    val hitFloor: Boolean,
    val vx: Int,
    val vy: Int,
    val vz: Int,
    val ax: Int,
    val ay: Int,
    val az: Int,
    val nx: Int,
    val ny: Int,
    val nz: Int,
    val colorIndex: Int
)

data class VoxelEdit(
    val x: Int,
    val y: Int,
    val z: Int,
    val colorIndex: Int
)

enum class VoxelMaterialType(val id: Int, val label: String) {
    MATTE(0, "Matte"),
    METAL(1, "Metal"),
    EMISSIVE(2, "Emissive")
}

data class VoxelMaterial(
    val type: VoxelMaterialType = VoxelMaterialType.MATTE,
    val emission: Float = 0f,
    val metallic: Float = 0f,
    val roughness: Float = 0.85f
)

data class ObjExport(
    val obj: String,
    val mtl: String
)

data class VoxelSelection(
    val active: Boolean = false,
    val x0: Int = 0,
    val y0: Int = 0,
    val z0: Int = 0,
    val x1: Int = 0,
    val y1: Int = 0,
    val z1: Int = 0
)

interface VoxelCommandTarget {
    fun getModelInfo(): VoxelModelInfo
    fun getRevision(): Long
    fun newModel(sx: Int, sy: Int, sz: Int)
    fun resizeModel(sx: Int, sy: Int, sz: Int): Boolean

    fun getVoxel(x: Int, y: Int, z: Int): Int
    fun getCompositedVolume(): ByteArray
    fun setVoxel(
        x: Int,
        y: Int,
        z: Int,
        colorIndex: Int,
        mirrorX: Boolean = false,
        mirrorY: Boolean = false,
        mirrorZ: Boolean = false
    ): Int

    fun setVoxelsBatch(
        edits: List<VoxelEdit>,
        mirrorX: Boolean = false,
        mirrorY: Boolean = false,
        mirrorZ: Boolean = false
    ): Int

    fun fillBox(
        x0: Int,
        y0: Int,
        z0: Int,
        x1: Int,
        y1: Int,
        z1: Int,
        colorIndex: Int,
        mirrorX: Boolean = false,
        mirrorY: Boolean = false,
        mirrorZ: Boolean = false
    ): Int

    fun fillSphere(
        cx: Float,
        cy: Float,
        cz: Float,
        radius: Float,
        colorIndex: Int,
        mirrorX: Boolean = false,
        mirrorY: Boolean = false,
        mirrorZ: Boolean = false
    ): Int

    fun fillCylinder(
        cx: Float,
        cy: Float,
        cz: Float,
        radius: Float,
        height: Int,
        axis: Int,
        colorIndex: Int,
        mirrorX: Boolean = false,
        mirrorY: Boolean = false,
        mirrorZ: Boolean = false
    ): Int

    fun floodFill3D(x: Int, y: Int, z: Int, colorIndex: Int): Int
    fun extrudeFace(x: Int, y: Int, z: Int, nx: Int, ny: Int, nz: Int, colorIndex: Int): Int
    fun hollowModel(): Int
    fun mirrorModel(axis: Int): Int
    fun clearActiveLayer(): Int

    fun raycast(ox: Float, oy: Float, oz: Float, dx: Float, dy: Float, dz: Float): VoxelRaycastHit
    fun getGreedyMesh(): FloatArray

    fun getPalette(): IntArray
    fun setPaletteColor(index: Int, argb: Int)
    fun setPalette(colors: IntArray)
    fun getMaterials(): List<VoxelMaterial>
    fun setMaterial(index: Int, type: VoxelMaterialType, emission: Float, metallic: Float = 0f, roughness: Float = 0.85f)

    fun addLayer(name: String): Int
    fun deleteLayer(index: Int): Boolean
    fun renameLayer(index: Int, name: String): Boolean
    fun setLayerVisible(index: Int, visible: Boolean): Boolean
    fun setLayerLocked(index: Int, locked: Boolean): Boolean
    fun setActiveLayer(index: Int): Boolean

    fun addFrame(duplicateActive: Boolean = false, durationMs: Int = 150): Int
    fun deleteFrame(index: Int): Boolean
    fun setActiveFrame(index: Int): Boolean
    fun setFrameDuration(index: Int, durationMs: Int): Boolean

    fun beginTransaction()
    fun endTransaction()
    fun undo(): Boolean
    fun redo(): Boolean

    fun writeVoxBytes(): ByteArray
    fun readVoxBytes(bytes: ByteArray): Boolean
    fun exportObj(mtlFileName: String = "model.mtl"): ObjExport

    // Phase 3: 3D Selection, Transforms & Stamps
    fun getSelection(): VoxelSelection
    fun setSelection(x0: Int, y0: Int, z0: Int, x1: Int, y1: Int, z1: Int)
    fun clearSelection()
    fun moveSelection(dx: Int, dy: Int, dz: Int): Int
    fun rotateSelectionY90(): Int
    fun flipSelection(axis: Int): Int
    fun cropToSelection(): Boolean
    fun extractBoxVoxels(x0: Int, y0: Int, z0: Int, x1: Int, y1: Int, z1: Int): ByteArray
    fun placeStamp(sx: Int, sy: Int, sz: Int, voxels: ByteArray, ox: Int, oy: Int, oz: Int): Int

    fun renderPathTraced(
        width: Int,
        height: Int,
        samples: Int,
        bounces: Int,
        camX: Float,
        camY: Float,
        camZ: Float,
        targetX: Float,
        targetY: Float,
        targetZ: Float,
        timeOfDay: Int,
        transparentBg: Boolean = false,
        exposure: Float = 1.0f,
        bloomStrength: Float = 1.0f
    ): IntArray
}

/** Render tuning knobs surfaced by the Render sheet. */
enum class RenderBloom(val label: String, val strength: Float) {
    OFF("Off", 0f),
    SOFT("Soft", 1f),
    STRONG("Strong", 2.2f)
}
