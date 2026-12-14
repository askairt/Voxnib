package com.voxnib.studio.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.voxnib.studio.engine.NativeVoxelEngine
import com.voxnib.studio.engine.VoxelMaterial
import com.voxnib.studio.engine.VoxelMaterialType
import com.voxnib.studio.engine.VoxelModelInfo
import com.voxnib.studio.engine.VoxelRaycastHit
import com.voxnib.studio.engine.VoxelSelection
import com.voxnib.studio.mcp.McpBridgeService
import com.voxnib.studio.mcp.McpLogEntry
import com.voxnib.studio.storage.StampLibrary
import com.voxnib.studio.storage.VoxelStamp
import com.voxnib.studio.viewport.CameraPreset
import com.voxnib.studio.viewport.ShaderPreset
import com.voxnib.studio.viewport.TimeOfDay
import com.voxnib.studio.viewport.ViewportConfig
import com.voxnib.studio.viewport.VoxelTool
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sign
import kotlin.math.sin

class StudioViewModel {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var modelInfo by mutableStateOf(NativeVoxelEngine.getModelInfo())
        private set

    var palette by mutableStateOf(NativeVoxelEngine.getPalette())
        private set

    var materials by mutableStateOf(NativeVoxelEngine.getMaterials())
        private set

    var selection by mutableStateOf(NativeVoxelEngine.getSelection())
        private set

    var selectAnchor by mutableStateOf<Triple<Int, Int, Int>?>(null)
        private set

    var activeStamp by mutableStateOf<VoxelStamp?>(null)
        private set

    var activeTool by mutableStateOf(VoxelTool.ATTACH)
        private set

    var activeColorIndex by mutableIntStateOf(1)
        private set

    var mirrorX by mutableStateOf(false)
        private set

    var mirrorY by mutableStateOf(false)
        private set

    var mirrorZ by mutableStateOf(false)
        private set

    var viewportConfig by mutableStateOf(ViewportConfig())
        private set

    var showTopFrameStrip by mutableStateOf(false)
        private set

    var cursorActionOnLeft by mutableStateOf(true)
        private set

    var isPlaying by mutableStateOf(false)
        private set

    var mcpState by mutableStateOf(McpBridgeService.state.value)
        private set

    var mcpLogs by mutableStateOf<List<McpLogEntry>>(emptyList())
        private set

    var revision by mutableStateOf(NativeVoxelEngine.getRevision())
        private set

    var statusMessage by mutableStateOf<String?>(null)
        private set

    var pendingCameraPreset by mutableStateOf<Pair<CameraPreset, Long>?>(null)
        private set

    /** Custom camera bookmark: [camX, camY, camZ, targetX, targetY, targetZ]. */
    var cameraBookmark by mutableStateOf<FloatArray?>(null)
        private set

    private var playbackJob: Job? = null

    init {
        scope.launch {
            NativeVoxelEngine.revisionFlow.collect { rev ->
                revision = rev
                modelInfo = NativeVoxelEngine.getModelInfo()
                palette = NativeVoxelEngine.getPalette()
                materials = NativeVoxelEngine.getMaterials()
            }
        }
        scope.launch {
            McpBridgeService.state.collect { st ->
                mcpState = st
            }
        }
        scope.launch {
            McpBridgeService.protocol.logs.collect { logs ->
                mcpLogs = logs
            }
        }
    }

    fun refreshState() {
        revision = NativeVoxelEngine.getRevision()
        modelInfo = NativeVoxelEngine.getModelInfo()
        palette = NativeVoxelEngine.getPalette()
        materials = NativeVoxelEngine.getMaterials()
        val sel = NativeVoxelEngine.getSelection()
        selection = sel
        viewportConfig = viewportConfig.copy(
            selectionActive = sel.active,
            selX0 = sel.x0, selY0 = sel.y0, selZ0 = sel.z0,
            selX1 = sel.x1, selY1 = sel.y1, selZ1 = sel.z1
        )
    }

    fun syncThemeBg(argb: Int) {
        viewportConfig = viewportConfig.copy(bgColorArgb = argb)
    }

    fun selectTool(tool: VoxelTool) {
        activeTool = tool
    }

    fun selectColorIndex(index: Int) {
        activeColorIndex = index.coerceIn(1, 255)
    }

    fun updatePaletteEntry(index: Int, argb: Int) {
        NativeVoxelEngine.setPaletteColor(index.coerceIn(1, 255), argb)
        refreshState()
    }

    fun applyPalettePreset(colorsArgb: IntArray) {
        NativeVoxelEngine.setPalette(colorsArgb)
        refreshState()
    }

    fun setSwatchMaterial(index: Int, type: VoxelMaterialType, emission: Float) {
        val metallic = if (type == VoxelMaterialType.METAL) 0.9f else 0f
        val roughness = if (type == VoxelMaterialType.METAL) 0.3f else 0.85f
        NativeVoxelEngine.setMaterial(index, type, emission, metallic, roughness)
        refreshState()
    }

    fun cycleShaderPreset() {
        val all = ShaderPreset.entries
        val next = all[(all.indexOf(viewportConfig.shaderPreset) + 1) % all.size]
        viewportConfig = viewportConfig.copy(shaderPreset = next)
        showStatus("Shader: ${next.label}")
    }

    fun cycleTimeOfDay() {
        val all = TimeOfDay.entries
        val next = all[(all.indexOf(viewportConfig.timeOfDay) + 1) % all.size]
        viewportConfig = viewportConfig.copy(timeOfDay = next)
        showStatus("Lighting: ${next.label}")
    }

    fun equipStamp(stamp: VoxelStamp) {
        activeStamp = stamp
        activeTool = VoxelTool.STAMP
        showStatus("Equipped stamp: ${stamp.name}")
    }

    fun saveSelectionOrModelAsStamp(context: Context, name: String) {
        val sel = selection
        val x0: Int; val y0: Int; val z0: Int
        val x1: Int; val y1: Int; val z1: Int
        if (sel.active) {
            x0 = sel.x0; y0 = sel.y0; z0 = sel.z0
            x1 = sel.x1; y1 = sel.y1; z1 = sel.z1
        } else {
            x0 = 0; y0 = 0; z0 = 0
            x1 = modelInfo.sizeX - 1; y1 = modelInfo.sizeY - 1; z1 = modelInfo.sizeZ - 1
        }
        val sx = x1 - x0 + 1
        val sy = y1 - y0 + 1
        val sz = z1 - z0 + 1
        val voxels = NativeVoxelEngine.extractBoxVoxels(x0, y0, z0, x1, y1, z1)
        val saved = StampLibrary.addStamp(context, name, sx, sy, sz, voxels)
        activeStamp = saved
        showStatus("Saved stamp: ${saved.name} (${sx}×${sy}×${sz})")
    }

    fun moveSelection(dx: Int, dy: Int, dz: Int) {
        NativeVoxelEngine.moveSelection(dx, dy, dz)
        refreshState()
    }

    fun rotateSelectionY90() {
        NativeVoxelEngine.rotateSelectionY90()
        refreshState()
    }

    fun flipSelection(axis: Int) {
        NativeVoxelEngine.flipSelection(axis)
        refreshState()
    }

    fun cropToSelection() {
        if (NativeVoxelEngine.cropToSelection()) {
            refreshState()
            showStatus("Cropped volume to selection")
        }
    }

    fun clearSelection() {
        selectAnchor = null
        NativeVoxelEngine.clearSelection()
        refreshState()
    }

    fun toggleMirrorX() { mirrorX = !mirrorX }
    fun toggleMirrorY() { mirrorY = !mirrorY }
    fun toggleMirrorZ() { mirrorZ = !mirrorZ }

    fun toggleGrid() {
        viewportConfig = viewportConfig.copy(showGrid = !viewportConfig.showGrid)
    }

    fun toggleAo() {
        viewportConfig = viewportConfig.copy(showAo = !viewportConfig.showAo)
    }

    fun toggleSliceCursor() {
        val next = !viewportConfig.sliceCursorEnabled
        val cx = viewportConfig.cursorX.coerceIn(0, modelInfo.sizeX - 1)
        val cy = viewportConfig.cursorY.coerceIn(0, modelInfo.sizeY - 1)
        val cz = viewportConfig.cursorZ.coerceIn(0, modelInfo.sizeZ - 1)
        viewportConfig = viewportConfig.copy(
            sliceCursorEnabled = next,
            cursorX = cx,
            cursorY = cy,
            cursorZ = cz
        )
    }

    fun moveCursor(dx: Int, dy: Int, dz: Int) {
        val nx = (viewportConfig.cursorX + dx).coerceIn(0, modelInfo.sizeX - 1)
        val ny = (viewportConfig.cursorY + dy).coerceIn(0, modelInfo.sizeY - 1)
        val nz = (viewportConfig.cursorZ + dz).coerceIn(0, modelInfo.sizeZ - 1)
        viewportConfig = viewportConfig.copy(cursorX = nx, cursorY = ny, cursorZ = nz)
    }

    fun moveCursorCameraRelative(screenRight: Int, screenForward: Int, yawDeg: Float) {
        val yawRad = Math.toRadians(yawDeg.toDouble())
        val cosY = cos(yawRad)
        val sinY = sin(yawRad)
        val wx = screenRight * cosY + screenForward * (-sinY)
        val wz = screenRight * (-sinY) + screenForward * (-cosY)
        if (abs(wx) >= abs(wz)) {
            moveCursor(sign(wx).toInt(), 0, 0)
        } else {
            moveCursor(0, 0, sign(wz).toInt())
        }
    }

    fun toggleCursorActionSide() {
        cursorActionOnLeft = !cursorActionOnLeft
    }

    fun cursorAttach() {
        NativeVoxelEngine.setVoxel(
            viewportConfig.cursorX,
            viewportConfig.cursorY,
            viewportConfig.cursorZ,
            activeColorIndex,
            mirrorX, mirrorY, mirrorZ
        )
        refreshState()
    }

    fun cursorErase() {
        NativeVoxelEngine.setVoxel(
            viewportConfig.cursorX,
            viewportConfig.cursorY,
            viewportConfig.cursorZ,
            0,
            mirrorX, mirrorY, mirrorZ
        )
        refreshState()
    }

    fun handleViewportHit(hit: VoxelRaycastHit) {
        when (activeTool) {
            VoxelTool.ATTACH -> {
                val tx = hit.ax; val ty = hit.ay; val tz = hit.az
                NativeVoxelEngine.setVoxel(tx, ty, tz, activeColorIndex, mirrorX, mirrorY, mirrorZ)
            }
            VoxelTool.ERASE -> {
                if (hit.hit) {
                    NativeVoxelEngine.setVoxel(hit.vx, hit.vy, hit.vz, 0, mirrorX, mirrorY, mirrorZ)
                }
            }
            VoxelTool.PAINT -> {
                if (hit.hit) {
                    NativeVoxelEngine.setVoxel(hit.vx, hit.vy, hit.vz, activeColorIndex, mirrorX, mirrorY, mirrorZ)
                }
            }
            VoxelTool.BUCKET -> {
                if (hit.hit) {
                    NativeVoxelEngine.floodFill3D(hit.vx, hit.vy, hit.vz, activeColorIndex)
                }
            }
            VoxelTool.EXTRUDE -> {
                if (hit.hit) {
                    NativeVoxelEngine.extrudeFace(hit.vx, hit.vy, hit.vz, hit.nx, hit.ny, hit.nz, activeColorIndex)
                }
            }
            VoxelTool.EYEDROPPER -> {
                if (hit.hit && hit.colorIndex > 0) {
                    activeColorIndex = hit.colorIndex
                    activeTool = VoxelTool.ATTACH
                    showStatus("Picked color #$activeColorIndex")
                }
            }
            VoxelTool.BOX -> {
                val cx = if (hit.hit) hit.ax else hit.vx
                val cy = if (hit.hit) hit.ay else 0
                val cz = if (hit.hit) hit.az else hit.vz
                NativeVoxelEngine.fillBox(
                    cx - 1, cy, cz - 1,
                    cx + 1, cy + 2, cz + 1,
                    activeColorIndex, mirrorX, mirrorY, mirrorZ
                )
            }
            VoxelTool.SPHERE -> {
                val cx = if (hit.hit) hit.ax.toFloat() else hit.vx.toFloat()
                val cy = if (hit.hit) hit.ay.toFloat() + 2f else 2f
                val cz = if (hit.hit) hit.az.toFloat() else hit.vz.toFloat()
                NativeVoxelEngine.fillSphere(cx, cy, cz, 2.5f, activeColorIndex, mirrorX, mirrorY, mirrorZ)
            }
            VoxelTool.SELECT -> {
                val px = hit.vx; val py = if (hit.hit) hit.vy else 0; val pz = hit.vz
                val anchor = selectAnchor
                if (anchor == null) {
                    selectAnchor = Triple(px, py, pz)
                    NativeVoxelEngine.setSelection(px, py, pz, px, py, pz)
                    showStatus("Anchor ($px,$py,$pz) — tap opposite corner")
                } else {
                    NativeVoxelEngine.setSelection(anchor.first, anchor.second, anchor.third, px, py, pz)
                    selectAnchor = null
                    showStatus("3D Selection set")
                }
            }
            VoxelTool.STAMP -> {
                val stamp = activeStamp
                if (stamp == null) {
                    showStatus("Pick or save a 3D Stamp via Menu → 3D Stamps")
                } else {
                    val ox = if (hit.hit) hit.ax else hit.vx
                    val oy = if (hit.hit) hit.ay else 0
                    val oz = if (hit.hit) hit.az else hit.vz
                    val placed = NativeVoxelEngine.placeStamp(stamp.sx, stamp.sy, stamp.sz, stamp.voxels, ox, oy, oz)
                    showStatus("Stamped ${stamp.name} ($placed vox)")
                }
            }
        }
        refreshState()
    }

    fun requestCameraPreset(preset: CameraPreset) {
        pendingCameraPreset = preset to System.nanoTime()
    }

    fun saveCameraBookmark(pose: FloatArray) {
        cameraBookmark = pose.copyOf()
        showStatus("Camera bookmark saved")
    }

    fun hasCameraBookmark(): Boolean = cameraBookmark != null

    fun undo() {
        if (NativeVoxelEngine.undo()) refreshState()
    }

    fun redo() {
        if (NativeVoxelEngine.redo()) refreshState()
    }

    fun newModel(sx: Int, sy: Int, sz: Int) {
        NativeVoxelEngine.newModel(sx, sy, sz)
        refreshState()
        showStatus("New ${sx}×${sy}×${sz} model")
    }

    fun resizeModel(sx: Int, sy: Int, sz: Int) {
        if (NativeVoxelEngine.resizeModel(sx, sy, sz)) {
            refreshState()
            showStatus("Resized to ${sx}×${sy}×${sz}")
        }
    }

    fun hollowModel() {
        val removed = NativeVoxelEngine.hollowModel()
        refreshState()
        showStatus("Hollowed $removed interior voxels")
    }

    fun mirrorModel(axis: Int) {
        val added = NativeVoxelEngine.mirrorModel(axis)
        refreshState()
        val label = when (axis) { 0 -> "X"; 1 -> "Y"; else -> "Z" }
        showStatus("Mirrored $label (+$added voxels)")
    }

    fun clearActiveLayer() {
        NativeVoxelEngine.clearActiveLayer()
        refreshState()
        showStatus("Cleared active layer")
    }

    fun addLayer(name: String) {
        NativeVoxelEngine.addLayer(name)
        refreshState()
    }

    fun deleteLayer(idx: Int) {
        NativeVoxelEngine.deleteLayer(idx)
        refreshState()
    }

    fun renameLayer(idx: Int, name: String) {
        NativeVoxelEngine.renameLayer(idx, name)
        refreshState()
    }

    fun setActiveLayer(idx: Int) {
        NativeVoxelEngine.setActiveLayer(idx)
        refreshState()
    }

    fun toggleLayerVisibility(idx: Int) {
        val cur = modelInfo.layers.getOrNull(idx)?.visible ?: return
        NativeVoxelEngine.setLayerVisible(idx, !cur)
        refreshState()
    }

    fun toggleLayerLocked(idx: Int) {
        val cur = modelInfo.layers.getOrNull(idx)?.locked ?: return
        NativeVoxelEngine.setLayerLocked(idx, !cur)
        refreshState()
    }

    fun toggleTopFrameStrip() {
        showTopFrameStrip = !showTopFrameStrip
    }

    fun addFrame(duplicate: Boolean) {
        NativeVoxelEngine.addFrame(duplicate, 150)
        refreshState()
    }

    fun deleteFrame(idx: Int) {
        NativeVoxelEngine.deleteFrame(idx)
        refreshState()
    }

    fun setActiveFrame(idx: Int) {
        NativeVoxelEngine.setActiveFrame(idx)
        refreshState()
    }

    fun togglePlayback() {
        if (isPlaying) {
            isPlaying = false
            playbackJob?.cancel()
            playbackJob = null
            return
        }
        if (modelInfo.frameCount <= 1) return
        isPlaying = true
        playbackJob = scope.launch {
            while (isActive && isPlaying) {
                val info = NativeVoxelEngine.getModelInfo()
                if (info.frameCount <= 1) break
                val dur = info.frames.getOrNull(info.activeFrameIndex)?.durationMs?.toLong() ?: 150L
                delay(dur.coerceIn(16L, 2000L))
                val next = (info.activeFrameIndex + 1) % info.frameCount
                NativeVoxelEngine.setActiveFrame(next)
                refreshState()
            }
            isPlaying = false
        }
    }

    fun clearMcpLogs() {
        McpBridgeService.protocol.clearLogs()
    }

    fun showStatus(msg: String) {
        statusMessage = msg
    }

    fun clearStatus() {
        statusMessage = null
    }
}
