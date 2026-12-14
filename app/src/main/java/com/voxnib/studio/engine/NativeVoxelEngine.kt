package com.voxnib.studio.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object NativeVoxelEngine : VoxelCommandTarget {
    init {
        System.loadLibrary("voxnib_engine")
    }

    private val _revisionFlow = MutableStateFlow(1L)
    val revisionFlow: StateFlow<Long> = _revisionFlow.asStateFlow()

    private fun notifyChanged() {
        _revisionFlow.value = nativeGetRevision()
    }

    override fun getModelInfo(): VoxelModelInfo {
        val raw = nativeGetModelInfo()
        val names = nativeGetLayerNames()
        val flags = nativeGetLayerFlags()
        val durs = nativeGetFrameDurations()
        val nonEmpty = nativeCountNonEmpty()

        val layers = names.indices.map { i ->
            VoxelLayerInfo(
                id = flags.getOrElse(i * 3) { i + 1 },
                name = names[i],
                visible = flags.getOrElse(i * 3 + 1) { 1 } != 0,
                locked = flags.getOrElse(i * 3 + 2) { 0 } != 0
            )
        }
        val frames = durs.indices.map { i ->
            VoxelFrameInfo(index = i, durationMs = durs[i])
        }

        return VoxelModelInfo(
            sizeX = raw[0],
            sizeY = raw[1],
            sizeZ = raw[2],
            layerCount = raw[3],
            activeLayerIndex = raw[4],
            frameCount = raw[5],
            activeFrameIndex = raw[6],
            canUndo = raw[7] != 0,
            canRedo = raw[8] != 0,
            nonEmptyVoxels = nonEmpty,
            layers = layers,
            frames = frames
        )
    }

    override fun getRevision(): Long = nativeGetRevision()

    override fun newModel(sx: Int, sy: Int, sz: Int) {
        nativeNewModel(sx, sy, sz)
        notifyChanged()
    }

    override fun resizeModel(sx: Int, sy: Int, sz: Int): Boolean {
        val ok = nativeResizeModel(sx, sy, sz)
        if (ok) notifyChanged()
        return ok
    }

    override fun getVoxel(x: Int, y: Int, z: Int): Int = nativeGetVoxel(x, y, z)

    override fun getCompositedVolume(): ByteArray = nativeGetCompositedVolume()

    override fun setVoxel(
        x: Int, y: Int, z: Int, colorIndex: Int,
        mirrorX: Boolean, mirrorY: Boolean, mirrorZ: Boolean
    ): Int {
        val n = nativeSetVoxel(x, y, z, colorIndex, mirrorX, mirrorY, mirrorZ)
        if (n > 0) notifyChanged()
        return n
    }

    override fun setVoxelsBatch(
        edits: List<VoxelEdit>,
        mirrorX: Boolean, mirrorY: Boolean, mirrorZ: Boolean
    ): Int {
        if (edits.isEmpty()) return 0
        val flat = IntArray(edits.size * 4)
        edits.forEachIndexed { i, e ->
            flat[i * 4] = e.x
            flat[i * 4 + 1] = e.y
            flat[i * 4 + 2] = e.z
            flat[i * 4 + 3] = e.colorIndex
        }
        val n = nativeSetVoxelsBatch(flat, mirrorX, mirrorY, mirrorZ)
        if (n > 0) notifyChanged()
        return n
    }

    override fun fillBox(
        x0: Int, y0: Int, z0: Int, x1: Int, y1: Int, z1: Int,
        colorIndex: Int, mirrorX: Boolean, mirrorY: Boolean, mirrorZ: Boolean
    ): Int {
        val n = nativeFillBox(x0, y0, z0, x1, y1, z1, colorIndex, mirrorX, mirrorY, mirrorZ)
        if (n > 0) notifyChanged()
        return n
    }

    override fun fillSphere(
        cx: Float, cy: Float, cz: Float, radius: Float,
        colorIndex: Int, mirrorX: Boolean, mirrorY: Boolean, mirrorZ: Boolean
    ): Int {
        val n = nativeFillSphere(cx, cy, cz, radius, colorIndex, mirrorX, mirrorY, mirrorZ)
        if (n > 0) notifyChanged()
        return n
    }

    override fun fillCylinder(
        cx: Float, cy: Float, cz: Float, radius: Float, height: Int, axis: Int,
        colorIndex: Int, mirrorX: Boolean, mirrorY: Boolean, mirrorZ: Boolean
    ): Int {
        val n = nativeFillCylinder(cx, cy, cz, radius, height, axis, colorIndex, mirrorX, mirrorY, mirrorZ)
        if (n > 0) notifyChanged()
        return n
    }

    override fun floodFill3D(x: Int, y: Int, z: Int, colorIndex: Int): Int {
        val n = nativeFloodFill3D(x, y, z, colorIndex)
        if (n > 0) notifyChanged()
        return n
    }

    override fun extrudeFace(
        x: Int, y: Int, z: Int, nx: Int, ny: Int, nz: Int, colorIndex: Int
    ): Int {
        val n = nativeExtrudeFace(x, y, z, nx, ny, nz, colorIndex)
        if (n > 0) notifyChanged()
        return n
    }

    override fun hollowModel(): Int {
        val n = nativeHollowModel()
        if (n > 0) notifyChanged()
        return n
    }

    override fun mirrorModel(axis: Int): Int {
        val n = nativeMirrorModel(axis)
        if (n > 0) notifyChanged()
        return n
    }

    override fun clearActiveLayer(): Int {
        val n = nativeClearActiveLayer()
        if (n > 0) notifyChanged()
        return n
    }

    override fun raycast(ox: Float, oy: Float, oz: Float, dx: Float, dy: Float, dz: Float): VoxelRaycastHit {
        val r = nativeRaycast(ox, oy, oz, dx, dy, dz)
        return VoxelRaycastHit(
            hit = r[0] != 0,
            hitFloor = r[1] != 0,
            vx = r[2], vy = r[3], vz = r[4],
            ax = r[5], ay = r[6], az = r[7],
            nx = r[8], ny = r[9], nz = r[10],
            colorIndex = r[11]
        )
    }

    override fun getGreedyMesh(): FloatArray = nativeGetGreedyMesh()

    override fun getPalette(): IntArray = nativeGetPalette()

    override fun setPaletteColor(index: Int, argb: Int) {
        nativeSetPaletteColor(index, argb)
        notifyChanged()
    }

    override fun setPalette(colors: IntArray) {
        nativeSetPalette(colors)
        notifyChanged()
    }

    override fun getMaterials(): List<VoxelMaterial> {
        val raw = nativeGetMaterials()
        return List(256) { i ->
            val typeInt = raw.getOrElse(i * 4) { 0f }.toInt()
            val t = VoxelMaterialType.entries.firstOrNull { it.id == typeInt } ?: VoxelMaterialType.MATTE
            VoxelMaterial(
                type = t,
                emission = raw.getOrElse(i * 4 + 1) { 0f },
                metallic = raw.getOrElse(i * 4 + 2) { 0f },
                roughness = raw.getOrElse(i * 4 + 3) { 0.85f }
            )
        }
    }

    override fun setMaterial(
        index: Int,
        type: VoxelMaterialType,
        emission: Float,
        metallic: Float,
        roughness: Float
    ) {
        nativeSetMaterial(index, type.id, emission, metallic, roughness)
        notifyChanged()
    }

    override fun addLayer(name: String): Int {
        val idx = nativeAddLayer(name)
        notifyChanged()
        return idx
    }

    override fun deleteLayer(index: Int): Boolean {
        val ok = nativeDeleteLayer(index)
        if (ok) notifyChanged()
        return ok
    }

    override fun renameLayer(index: Int, name: String): Boolean {
        val ok = nativeRenameLayer(index, name)
        if (ok) notifyChanged()
        return ok
    }

    override fun setLayerVisible(index: Int, visible: Boolean): Boolean {
        val ok = nativeSetLayerVisible(index, visible)
        if (ok) notifyChanged()
        return ok
    }

    override fun setLayerLocked(index: Int, locked: Boolean): Boolean {
        val ok = nativeSetLayerLocked(index, locked)
        if (ok) notifyChanged()
        return ok
    }

    override fun setActiveLayer(index: Int): Boolean {
        val ok = nativeSetActiveLayer(index)
        if (ok) notifyChanged()
        return ok
    }

    override fun addFrame(duplicateActive: Boolean, durationMs: Int): Int {
        val idx = nativeAddFrame(duplicateActive, durationMs)
        notifyChanged()
        return idx
    }

    override fun deleteFrame(index: Int): Boolean {
        val ok = nativeDeleteFrame(index)
        if (ok) notifyChanged()
        return ok
    }

    override fun setActiveFrame(index: Int): Boolean {
        val ok = nativeSetActiveFrame(index)
        if (ok) notifyChanged()
        return ok
    }

    override fun setFrameDuration(index: Int, durationMs: Int): Boolean {
        val ok = nativeSetFrameDuration(index, durationMs)
        if (ok) notifyChanged()
        return ok
    }

    override fun beginTransaction() = nativeBeginTransaction()
    override fun endTransaction() {
        nativeEndTransaction()
        notifyChanged()
    }

    override fun undo(): Boolean {
        val ok = nativeUndo()
        if (ok) notifyChanged()
        return ok
    }

    override fun redo(): Boolean {
        val ok = nativeRedo()
        if (ok) notifyChanged()
        return ok
    }

    override fun writeVoxBytes(): ByteArray = nativeWriteVox()

    override fun readVoxBytes(bytes: ByteArray): Boolean {
        val ok = nativeReadVox(bytes)
        if (ok) notifyChanged()
        return ok
    }

    override fun exportObj(mtlFileName: String): ObjExport {
        val pair = nativeExportObj(mtlFileName)
        return ObjExport(obj = pair[0], mtl = pair[1])
    }

    override fun getSelection(): VoxelSelection {
        val r = nativeGetSelection()
        return VoxelSelection(
            active = r[0] != 0,
            x0 = r[1], y0 = r[2], z0 = r[3],
            x1 = r[4], y1 = r[5], z1 = r[6]
        )
    }

    override fun setSelection(x0: Int, y0: Int, z0: Int, x1: Int, y1: Int, z1: Int) {
        nativeSetSelection(x0, y0, z0, x1, y1, z1)
        notifyChanged()
    }

    override fun clearSelection() {
        nativeClearSelection()
        notifyChanged()
    }

    override fun moveSelection(dx: Int, dy: Int, dz: Int): Int {
        val n = nativeMoveSelection(dx, dy, dz)
        notifyChanged()
        return n
    }

    override fun rotateSelectionY90(): Int {
        val n = nativeRotateSelectionY90()
        notifyChanged()
        return n
    }

    override fun flipSelection(axis: Int): Int {
        val n = nativeFlipSelection(axis)
        notifyChanged()
        return n
    }

    override fun cropToSelection(): Boolean {
        val ok = nativeCropToSelection()
        if (ok) notifyChanged()
        return ok
    }

    override fun extractBoxVoxels(x0: Int, y0: Int, z0: Int, x1: Int, y1: Int, z1: Int): ByteArray =
        nativeExtractBoxVoxels(x0, y0, z0, x1, y1, z1)

    override fun placeStamp(sx: Int, sy: Int, sz: Int, voxels: ByteArray, ox: Int, oy: Int, oz: Int): Int {
        val n = nativePlaceStamp(sx, sy, sz, voxels, ox, oy, oz)
        if (n > 0) notifyChanged()
        return n
    }

    override fun renderPathTraced(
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
        transparentBg: Boolean,
        exposure: Float,
        bloomStrength: Float
    ): IntArray = nativeRenderPathTraced(
        width, height, samples, bounces, camX, camY, camZ, targetX, targetY, targetZ,
        timeOfDay, transparentBg, exposure, bloomStrength
    )

    private external fun nativeGetModelInfo(): IntArray
    private external fun nativeGetRevision(): Long
    private external fun nativeCountNonEmpty(): Int
    private external fun nativeNewModel(sx: Int, sy: Int, sz: Int)
    private external fun nativeResizeModel(sx: Int, sy: Int, sz: Int): Boolean
    private external fun nativeGetVoxel(x: Int, y: Int, z: Int): Int
    private external fun nativeGetCompositedVolume(): ByteArray
    private external fun nativeSetVoxel(x: Int, y: Int, z: Int, colorIndex: Int, mx: Boolean, my: Boolean, mz: Boolean): Int
    private external fun nativeSetVoxelsBatch(flatCoordsAndColors: IntArray, mx: Boolean, my: Boolean, mz: Boolean): Int
    private external fun nativeFillBox(x0: Int, y0: Int, z0: Int, x1: Int, y1: Int, z1: Int, colorIndex: Int, mx: Boolean, my: Boolean, mz: Boolean): Int
    private external fun nativeFillSphere(cx: Float, cy: Float, cz: Float, radius: Float, colorIndex: Int, mx: Boolean, my: Boolean, mz: Boolean): Int
    private external fun nativeFillCylinder(cx: Float, cy: Float, cz: Float, radius: Float, height: Int, axis: Int, colorIndex: Int, mx: Boolean, my: Boolean, mz: Boolean): Int
    private external fun nativeFloodFill3D(x: Int, y: Int, z: Int, colorIndex: Int): Int
    private external fun nativeExtrudeFace(x: Int, y: Int, z: Int, nx: Int, ny: Int, nz: Int, colorIndex: Int): Int
    private external fun nativeHollowModel(): Int
    private external fun nativeMirrorModel(axis: Int): Int
    private external fun nativeClearActiveLayer(): Int
    private external fun nativeRaycast(ox: Float, oy: Float, oz: Float, dx: Float, dy: Float, dz: Float): IntArray
    private external fun nativeGetGreedyMesh(): FloatArray
    private external fun nativeGetPalette(): IntArray
    private external fun nativeSetPaletteColor(index: Int, argb: Int)
    private external fun nativeSetPalette(colors: IntArray)
    private external fun nativeSetMaterial(index: Int, type: Int, emission: Float, metallic: Float, roughness: Float)
    private external fun nativeGetMaterials(): FloatArray
    private external fun nativeAddLayer(name: String): Int
    private external fun nativeDeleteLayer(idx: Int): Boolean
    private external fun nativeRenameLayer(idx: Int, name: String): Boolean
    private external fun nativeSetLayerVisible(idx: Int, visible: Boolean): Boolean
    private external fun nativeSetLayerLocked(idx: Int, locked: Boolean): Boolean
    private external fun nativeSetActiveLayer(idx: Int): Boolean
    private external fun nativeGetLayerNames(): Array<String>
    private external fun nativeGetLayerFlags(): IntArray
    private external fun nativeAddFrame(dup: Boolean, durationMs: Int): Int
    private external fun nativeDeleteFrame(idx: Int): Boolean
    private external fun nativeSetActiveFrame(idx: Int): Boolean
    private external fun nativeSetFrameDuration(idx: Int, durationMs: Int): Boolean
    private external fun nativeGetFrameDurations(): IntArray
    private external fun nativeBeginTransaction()
    private external fun nativeEndTransaction()
    private external fun nativeUndo(): Boolean
    private external fun nativeRedo(): Boolean
    private external fun nativeWriteVox(): ByteArray
    private external fun nativeReadVox(data: ByteArray): Boolean
    private external fun nativeExportObj(mtlName: String): Array<String>
    private external fun nativeGetSelection(): IntArray
    private external fun nativeSetSelection(x0: Int, y0: Int, z0: Int, x1: Int, y1: Int, z1: Int)
    private external fun nativeClearSelection()
    private external fun nativeMoveSelection(dx: Int, dy: Int, dz: Int): Int
    private external fun nativeRotateSelectionY90(): Int
    private external fun nativeFlipSelection(axis: Int): Int
    private external fun nativeCropToSelection(): Boolean
    private external fun nativeExtractBoxVoxels(x0: Int, y0: Int, z0: Int, x1: Int, y1: Int, z1: Int): ByteArray
    private external fun nativePlaceStamp(sx: Int, sy: Int, sz: Int, voxels: ByteArray, ox: Int, oy: Int, oz: Int): Int
    private external fun nativeRenderPathTraced(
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
        transparentBg: Boolean,
        exposure: Float,
        bloomStrength: Float
    ): IntArray
}
