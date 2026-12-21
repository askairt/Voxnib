package com.voxnib.studio.ai

import com.voxnib.studio.engine.VoxelCommandTarget
import com.voxnib.studio.engine.VoxelEdit
import com.voxnib.studio.engine.VoxelMaterialType
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class ProceduralVoxelResult(
    val sizeX: Int,
    val sizeY: Int,
    val sizeZ: Int,
    val layersCreated: Int,
    val framesCreated: Int,
    val voxelsWritten: Int,
    val paletteEntries: Int
) {
    fun toJson(): JSONObject = JSONObject()
        .put("ok", true)
        .put("sizeX", sizeX)
        .put("sizeY", sizeY)
        .put("sizeZ", sizeZ)
        .put("layersCreated", layersCreated)
        .put("framesCreated", framesCreated)
        .put("voxelsWritten", voxelsWritten)
        .put("paletteEntries", paletteEntries)
}

/**
 * Pure-Kotlin procedural 3D voxel & animation spec renderer for Voxnib Pro Mode.
 * No Android APIs, so it is JVM unit-testable.
 *
 * Accepts a declarative JSON spec containing palette/materials, named layers with 3D primitives
 * (box, sphere, ellipsoid, cylinder, cone/pyramid, line, voxels), symmetry/hollow modifiers, and
 * per-frame transforms (offset, bounceY, scale, rotateY90, visible).
 *
 * Everything is rendered into the target [VoxelCommandTarget] inside a single Undo transaction.
 */
object ProceduralVoxelEngine {

    const val MAX_DIM = 128
    const val MAX_FRAMES = 32
    const val MAX_LAYERS = 16
    const val MAX_SHAPES_PER_LAYER = 128

    private data class PaletteEntry(
        val index: Int,
        val argb: Int,
        val type: VoxelMaterialType? = null,
        val emission: Float = 0f,
        val metallic: Float = 0f,
        val roughness: Float = 0.85f
    )

    private data class LayerTransform(
        val pivotX: Float,
        val pivotY: Float,
        val pivotZ: Float,
        val offsetX: Float = 0f,
        val offsetY: Float = 0f,
        val offsetZ: Float = 0f,
        val bounceY: Float = 0f,
        val scaleX: Float = 1f,
        val scaleY: Float = 1f,
        val scaleZ: Float = 1f,
        val rotateY90: Int = 0,
        val visible: Boolean = true
    ) {
        fun isIdentity(): Boolean =
            offsetX == 0f && offsetY == 0f && offsetZ == 0f && bounceY == 0f &&
                scaleX == 1f && scaleY == 1f && scaleZ == 1f && (rotateY90 % 4 == 0) && visible
    }

    private data class CompiledLayer(
        val name: String,
        val grid: ByteArray,
        val defaultTransform: LayerTransform
    )

    fun render(engine: VoxelCommandTarget, spec: JSONObject): ProceduralVoxelResult {
        val info = engine.getModelInfo()
        val sx = spec.optInt("width", spec.optInt("sizeX", info.sizeX)).coerceIn(1, MAX_DIM)
        val sy = spec.optInt("height", spec.optInt("sizeY", info.sizeY)).coerceIn(1, MAX_DIM)
        val sz = spec.optInt("depth", spec.optInt("sizeZ", info.sizeZ)).coerceIn(1, MAX_DIM)
        val resetModel = spec.optBoolean("resetModel", false) ||
            (spec.has("width") || spec.has("height") || spec.has("depth") ||
                spec.has("sizeX") || spec.has("sizeY") || spec.has("sizeZ")) &&
            (sx != info.sizeX || sy != info.sizeY || sz != info.sizeZ)

        // Parse palette + material definitions deterministically (org.json keys() order is unspecified)
        val paletteMap = LinkedHashMap<String, PaletteEntry>()
        val paletteObj = spec.optJSONObject("palette")
        if (paletteObj != null) {
            val sortedKeys = paletteObj.keys().asSequence().toList()
                .filter { it != "." && it != "empty" }
                .sorted()
            val usedIndices = HashSet<Int>()
            // Pass 1: honor entries that specify an explicit palette index
            for (key in sortedKeys) {
                val obj = paletteObj.optJSONObject(key) ?: continue
                if (!obj.has("index")) continue
                val entry = parsePaletteEntry(obj, 1) ?: continue
                paletteMap[key] = entry
                usedIndices.add(entry.index)
            }
            // Pass 2: assign remaining entries to the next free slots starting at 1
            var nextIdx = 1
            for (key in sortedKeys) {
                if (key in paletteMap) continue
                while (nextIdx < 256 && nextIdx in usedIndices) nextIdx++
                if (nextIdx >= 256) break
                val raw = paletteObj.opt(key) ?: continue
                val entry = parsePaletteEntry(raw, nextIdx) ?: continue
                paletteMap[key] = entry
                usedIndices.add(entry.index)
                nextIdx++
            }
        }

        // Parse layers
        val layersArr = spec.optJSONArray("layers") ?: JSONArray().also { arr ->
            val shapes = spec.optJSONArray("shapes")
            if (shapes != null) {
                arr.put(JSONObject().put("name", "Model").put("shapes", shapes))
            }
        }
        if (layersArr.length() == 0) {
            throw IllegalArgumentException("Spec must contain at least one layer or shapes array")
        }

        val compiledLayers = ArrayList<CompiledLayer>(minOf(layersArr.length(), MAX_LAYERS))
        for (i in 0 until minOf(layersArr.length(), MAX_LAYERS)) {
            val layerObj = layersArr.optJSONObject(i) ?: continue
            val name = layerObj.optString("name", "Layer ${i + 1}").ifBlank { "Layer ${i + 1}" }
            val grid = ByteArray(sx * sy * sz)
            val shapes = layerObj.optJSONArray("shapes") ?: JSONArray()
            val layerMirrorX = layerObj.optBoolean("mirrorX", false)
            val layerMirrorY = layerObj.optBoolean("mirrorY", false)
            val layerMirrorZ = layerObj.optBoolean("mirrorZ", false)

            for (s in 0 until minOf(shapes.length(), MAX_SHAPES_PER_LAYER)) {
                val shape = shapes.optJSONObject(s) ?: continue
                rasterizeShape(grid, sx, sy, sz, shape, paletteMap, layerMirrorX, layerMirrorY, layerMirrorZ)
            }
            if (layerObj.optBoolean("hollow", false)) {
                hollowGridInPlace(grid, sx, sy, sz)
            }

            val defaultTransform = parseTransform(
                layerObj.optJSONObject("transform"),
                defaultPivotX = (sx - 1) / 2f,
                defaultPivotY = 0f,
                defaultPivotZ = (sz - 1) / 2f
            )
            compiledLayers.add(CompiledLayer(name, grid, defaultTransform))
        }

        if (compiledLayers.isEmpty()) {
            throw IllegalArgumentException("No valid layers found in spec")
        }

        // Parse frames
        val framesArr = spec.optJSONArray("frames")
        val frameCount = if (framesArr != null && framesArr.length() > 0) {
            minOf(framesArr.length(), MAX_FRAMES)
        } else {
            1
        }

        var totalWritten = 0
        engine.beginTransaction()
        try {
            if (resetModel) {
                engine.newModel(sx, sy, sz)
            }

            // Apply palette & materials
            for (entry in paletteMap.values) {
                if (entry.index in 1..255) {
                    engine.setPaletteColor(entry.index, entry.argb)
                    entry.type?.let { matType ->
                        engine.setMaterial(entry.index, matType, entry.emission, entry.metallic, entry.roughness)
                    }
                }
            }

            val baseLayerInfo = engine.getModelInfo()
            val clearActive = spec.optBoolean("clearActive", false)
            if (clearActive) {
                engine.clearActiveLayer()
            }

            val layerIndices = ArrayList<Int>(compiledLayers.size)
            compiledLayers.forEachIndexed { idx, cl ->
                val targetLayerIdx = if (idx == 0 && (resetModel || clearActive || baseLayerInfo.nonEmptyVoxels == 0)) {
                    engine.renameLayer(baseLayerInfo.activeLayerIndex, cl.name)
                    baseLayerInfo.activeLayerIndex
                } else {
                    engine.addLayer(cl.name)
                }
                layerIndices.add(targetLayerIdx)
            }

            for (f in 0 until frameCount) {
                val frameObj = framesArr?.optJSONObject(f)
                val durationMs = frameObj?.optInt("durationMs", 120)?.coerceIn(20, 5000) ?: 120
                if (f == 0) {
                    engine.setActiveFrame(0)
                    engine.setFrameDuration(0, durationMs)
                } else {
                    val newFrame = engine.addFrame(duplicateActive = false, durationMs = durationMs)
                    engine.setActiveFrame(newFrame)
                }
                val transformsObj = frameObj?.optJSONObject("transforms")

                compiledLayers.forEachIndexed { idx, cl ->
                    engine.setActiveLayer(layerIndices[idx])
                    val overrideObj = transformsObj?.optJSONObject(cl.name)
                    val tf = if (overrideObj != null) {
                        parseTransform(
                            overrideObj,
                            defaultPivotX = cl.defaultTransform.pivotX,
                            defaultPivotY = cl.defaultTransform.pivotY,
                            defaultPivotZ = cl.defaultTransform.pivotZ,
                            base = cl.defaultTransform
                        )
                    } else {
                        cl.defaultTransform
                    }
                    if (!tf.visible) return@forEachIndexed

                    val outGrid = if (tf.isIdentity()) cl.grid else applyTransform(cl.grid, sx, sy, sz, tf)
                    val edits = ArrayList<VoxelEdit>()
                    for (z in 0 until sz) {
                        for (y in 0 until sy) {
                            for (x in 0 until sx) {
                                val c = outGrid[voxelIndex(x, y, z, sx, sy)].toInt() and 0xFF
                                if (c != 0) edits.add(VoxelEdit(x, y, z, c))
                            }
                        }
                    }
                    if (edits.isNotEmpty()) {
                        totalWritten += engine.setVoxelsBatch(edits, false, false, false)
                    }
                }
            }
            engine.setActiveFrame(0)
            engine.setActiveLayer(layerIndices.first())
        } finally {
            engine.endTransaction()
        }

        return ProceduralVoxelResult(
            sizeX = sx,
            sizeY = sy,
            sizeZ = sz,
            layersCreated = compiledLayers.size,
            framesCreated = frameCount,
            voxelsWritten = totalWritten,
            paletteEntries = paletteMap.size
        )
    }

    private fun parsePaletteEntry(raw: Any, defaultIdx: Int): PaletteEntry? = when (raw) {
        is String -> PaletteEntry(index = defaultIdx, argb = parseHexArgb(raw))
        is JSONObject -> {
            val hex = raw.optString("color", "#FFFFFF")
            val idx = raw.optInt("index", defaultIdx).coerceIn(1, 255)
            val typeStr = raw.optString("type", "").lowercase()
            val matType = when (typeStr) {
                "emissive", "emit" -> VoxelMaterialType.EMISSIVE
                "metal", "metallic" -> VoxelMaterialType.METAL
                "matte", "diffuse" -> VoxelMaterialType.MATTE
                else -> null
            }
            PaletteEntry(
                index = idx,
                argb = parseHexArgb(hex),
                type = matType,
                emission = raw.optDouble("emission", if (matType == VoxelMaterialType.EMISSIVE) 1.2 else 0.0).toFloat().coerceIn(0f, 3f),
                metallic = raw.optDouble("metallic", if (matType == VoxelMaterialType.METAL) 0.9 else 0.0).toFloat().coerceIn(0f, 1f),
                roughness = raw.optDouble("roughness", if (matType == VoxelMaterialType.METAL) 0.25 else 0.85).toFloat().coerceIn(0.05f, 1f)
            )
        }
        else -> null
    }

    private fun resolveColor(
        raw: Any?,
        palette: Map<String, PaletteEntry>
    ): Int = when (raw) {
        is Number -> raw.toInt().coerceIn(0, 255)
        is String -> {
            if (raw == "." || raw.isBlank() || raw.equals("empty", ignoreCase = true)) 0
            else palette[raw]?.index ?: raw.toIntOrNull()?.coerceIn(0, 255) ?: 1
        }
        else -> 1
    }

    private fun parseHexArgb(hex: String): Int {
        val clean = hex.trim().removePrefix("#")
        val v = clean.toLongOrNull(16) ?: 0xFFFFFFL
        return if (clean.length <= 6) (0xFF000000L or v).toInt() else v.toInt()
    }

    private fun parseTransform(
        obj: JSONObject?,
        defaultPivotX: Float,
        defaultPivotY: Float,
        defaultPivotZ: Float,
        base: LayerTransform? = null
    ): LayerTransform {
        if (obj == null) {
            return base ?: LayerTransform(defaultPivotX, defaultPivotY, defaultPivotZ)
        }
        val pivot = obj.optJSONArray("pivot")
        val offset = obj.optJSONArray("offset")
        val scale = obj.optJSONArray("scale")
        return LayerTransform(
            pivotX = pivot?.optDouble(0, defaultPivotX.toDouble())?.toFloat() ?: base?.pivotX ?: defaultPivotX,
            pivotY = pivot?.optDouble(1, defaultPivotY.toDouble())?.toFloat() ?: base?.pivotY ?: defaultPivotY,
            pivotZ = pivot?.optDouble(2, defaultPivotZ.toDouble())?.toFloat() ?: base?.pivotZ ?: defaultPivotZ,
            offsetX = offset?.optDouble(0, 0.0)?.toFloat() ?: base?.offsetX ?: 0f,
            offsetY = offset?.optDouble(1, 0.0)?.toFloat() ?: base?.offsetY ?: 0f,
            offsetZ = offset?.optDouble(2, 0.0)?.toFloat() ?: base?.offsetZ ?: 0f,
            bounceY = obj.optDouble("bounceY", (base?.bounceY ?: 0f).toDouble()).toFloat(),
            scaleX = scale?.optDouble(0, 1.0)?.toFloat() ?: base?.scaleX ?: 1f,
            scaleY = scale?.optDouble(1, 1.0)?.toFloat() ?: base?.scaleY ?: 1f,
            scaleZ = scale?.optDouble(2, 1.0)?.toFloat() ?: base?.scaleZ ?: 1f,
            rotateY90 = obj.optInt("rotateY90", base?.rotateY90 ?: 0),
            visible = obj.optBoolean("visible", base?.visible ?: true)
        )
    }

    private fun rasterizeShape(
        grid: ByteArray,
        sx: Int,
        sy: Int,
        sz: Int,
        shape: JSONObject,
        palette: Map<String, PaletteEntry>,
        layerMirrorX: Boolean,
        layerMirrorY: Boolean,
        layerMirrorZ: Boolean
    ) {
        val type = shape.optString("type", "").lowercase()
        val color = resolveColor(shape.opt("color"), palette)
        val mx = if (shape.has("mirrorX")) shape.optBoolean("mirrorX", false) else layerMirrorX
        val my = if (shape.has("mirrorY")) shape.optBoolean("mirrorY", false) else layerMirrorY
        val mz = if (shape.has("mirrorZ")) shape.optBoolean("mirrorZ", false) else layerMirrorZ
        val hollow = shape.optBoolean("hollow", false)

        fun plot(x: Int, y: Int, z: Int, c: Int = color) {
            setWithMirror(grid, sx, sy, sz, x, y, z, c, mx, my, mz)
        }

        when (type) {
            "box", "clear_box", "erase_box" -> {
                val c = if (type == "box") color else 0
                val x0 = minOf(shape.optInt("x0", 0), shape.optInt("x1", 0)).coerceIn(0, sx - 1)
                val x1 = maxOf(shape.optInt("x0", 0), shape.optInt("x1", 0)).coerceIn(0, sx - 1)
                val y0 = minOf(shape.optInt("y0", 0), shape.optInt("y1", 0)).coerceIn(0, sy - 1)
                val y1 = maxOf(shape.optInt("y0", 0), shape.optInt("y1", 0)).coerceIn(0, sy - 1)
                val z0 = minOf(shape.optInt("z0", 0), shape.optInt("z1", 0)).coerceIn(0, sz - 1)
                val z1 = maxOf(shape.optInt("z0", 0), shape.optInt("z1", 0)).coerceIn(0, sz - 1)
                for (z in z0..z1) {
                    for (y in y0..y1) {
                        for (x in x0..x1) {
                            if (hollow && x in (x0 + 1) until x1 && y in (y0 + 1) until y1 && z in (z0 + 1) until z1) {
                                continue
                            }
                            plot(x, y, z, c)
                        }
                    }
                }
            }
            "sphere" -> {
                val cx = shape.optDouble("cx", (sx - 1) / 2.0)
                val cy = shape.optDouble("cy", (sy - 1) / 2.0)
                val cz = shape.optDouble("cz", (sz - 1) / 2.0)
                val r = shape.optDouble("radius", 3.0).coerceAtLeast(0.5)
                val r2 = r * r
                val inner2 = (r - 1.0).coerceAtLeast(0.0).let { it * it }
                for (z in floor(cz - r).toInt().coerceAtLeast(0)..ceil(cz + r).toInt().coerceAtMost(sz - 1)) {
                    for (y in floor(cy - r).toInt().coerceAtLeast(0)..ceil(cy + r).toInt().coerceAtMost(sy - 1)) {
                        for (x in floor(cx - r).toInt().coerceAtLeast(0)..ceil(cx + r).toInt().coerceAtMost(sx - 1)) {
                            val d2 = (x - cx) * (x - cx) + (y - cy) * (y - cy) + (z - cz) * (z - cz)
                            if (d2 <= r2 && (!hollow || d2 >= inner2)) {
                                plot(x, y, z)
                            }
                        }
                    }
                }
            }
            "ellipsoid" -> {
                val cx = shape.optDouble("cx", (sx - 1) / 2.0)
                val cy = shape.optDouble("cy", (sy - 1) / 2.0)
                val cz = shape.optDouble("cz", (sz - 1) / 2.0)
                val rx = shape.optDouble("rx", 3.0).coerceAtLeast(0.5)
                val ry = shape.optDouble("ry", 3.0).coerceAtLeast(0.5)
                val rz = shape.optDouble("rz", 3.0).coerceAtLeast(0.5)
                for (z in floor(cz - rz).toInt().coerceAtLeast(0)..ceil(cz + rz).toInt().coerceAtMost(sz - 1)) {
                    for (y in floor(cy - ry).toInt().coerceAtLeast(0)..ceil(cy + ry).toInt().coerceAtMost(sy - 1)) {
                        for (x in floor(cx - rx).toInt().coerceAtLeast(0)..ceil(cx + rx).toInt().coerceAtMost(sx - 1)) {
                            val nx = (x - cx) / rx
                            val ny = (y - cy) / ry
                            val nz = (z - cz) / rz
                            val d = nx * nx + ny * ny + nz * nz
                            if (d <= 1.0 && (!hollow || d >= 0.55)) {
                                plot(x, y, z)
                            }
                        }
                    }
                }
            }
            "cylinder" -> {
                val cx = shape.optDouble("cx", (sx - 1) / 2.0)
                val cy = shape.optDouble("cy", 0.0)
                val cz = shape.optDouble("cz", (sz - 1) / 2.0)
                val r = shape.optDouble("radius", 2.0).coerceAtLeast(0.5)
                val h = shape.optInt("height", 4).coerceAtLeast(1)
                val axis = shape.optString("axis", "y").lowercase()
                val r2 = r * r
                val inner2 = (r - 1.0).coerceAtLeast(0.0).let { it * it }
                for (step in 0 until h) {
                    when (axis) {
                        "x" -> {
                            val x = (cx.roundToInt() + step).coerceIn(0, sx - 1)
                            for (z in floor(cz - r).toInt().coerceAtLeast(0)..ceil(cz + r).toInt().coerceAtMost(sz - 1)) {
                                for (y in floor(cy - r).toInt().coerceAtLeast(0)..ceil(cy + r).toInt().coerceAtMost(sy - 1)) {
                                    val d2 = (y - cy) * (y - cy) + (z - cz) * (z - cz)
                                    if (d2 <= r2 && (!hollow || step == 0 || step == h - 1 || d2 >= inner2)) plot(x, y, z)
                                }
                            }
                        }
                        "z" -> {
                            val z = (cz.roundToInt() + step).coerceIn(0, sz - 1)
                            for (y in floor(cy - r).toInt().coerceAtLeast(0)..ceil(cy + r).toInt().coerceAtMost(sy - 1)) {
                                for (x in floor(cx - r).toInt().coerceAtLeast(0)..ceil(cx + r).toInt().coerceAtMost(sx - 1)) {
                                    val d2 = (x - cx) * (x - cx) + (y - cy) * (y - cy)
                                    if (d2 <= r2 && (!hollow || step == 0 || step == h - 1 || d2 >= inner2)) plot(x, y, z)
                                }
                            }
                        }
                        else -> {
                            val y = (cy.roundToInt() + step).coerceIn(0, sy - 1)
                            for (z in floor(cz - r).toInt().coerceAtLeast(0)..ceil(cz + r).toInt().coerceAtMost(sz - 1)) {
                                for (x in floor(cx - r).toInt().coerceAtLeast(0)..ceil(cx + r).toInt().coerceAtMost(sx - 1)) {
                                    val d2 = (x - cx) * (x - cx) + (z - cz) * (z - cz)
                                    if (d2 <= r2 && (!hollow || step == 0 || step == h - 1 || d2 >= inner2)) plot(x, y, z)
                                }
                            }
                        }
                    }
                }
            }
            "cone", "pyramid" -> {
                val cx = shape.optDouble("cx", (sx - 1) / 2.0)
                val cy = shape.optDouble("cy", 0.0)
                val cz = shape.optDouble("cz", (sz - 1) / 2.0)
                val baseR = shape.optDouble("radius", 4.0).coerceAtLeast(0.5)
                val h = shape.optInt("height", 6).coerceAtLeast(1)
                val square = type == "pyramid" || shape.optBoolean("square", false)
                for (step in 0 until h) {
                    val y = cy.roundToInt() + step
                    if (y !in 0 until sy) continue
                    val t = if (h == 1) 1.0 else 1.0 - (step.toDouble() / h.toDouble())
                    val r = baseR * t
                    val r2 = r * r
                    val minX = floor(cx - r).toInt().coerceAtLeast(0)
                    val maxX = ceil(cx + r).toInt().coerceAtMost(sx - 1)
                    val minZ = floor(cz - r).toInt().coerceAtLeast(0)
                    val maxZ = ceil(cz + r).toInt().coerceAtMost(sz - 1)
                    for (z in minZ..maxZ) {
                        for (x in minX..maxX) {
                            val inside = if (square) {
                                abs(x - cx) <= r + 0.01 && abs(z - cz) <= r + 0.01
                            } else {
                                (x - cx) * (x - cx) + (z - cz) * (z - cz) <= r2 + 0.01
                            }
                            if (inside) plot(x, y, z)
                        }
                    }
                }
            }
            "line" -> {
                val x0 = shape.optDouble("x0", 0.0)
                val y0 = shape.optDouble("y0", 0.0)
                val z0 = shape.optDouble("z0", 0.0)
                val x1 = shape.optDouble("x1", 0.0)
                val y1 = shape.optDouble("y1", 0.0)
                val z1 = shape.optDouble("z1", 0.0)
                val radius = shape.optDouble("radius", 0.0).coerceAtLeast(0.0)
                val dist = sqrt((x1 - x0) * (x1 - x0) + (y1 - y0) * (y1 - y0) + (z1 - z0) * (z1 - z0))
                val steps = max(1, ceil(dist * 2.0).toInt())
                for (i in 0..steps) {
                    val t = i.toDouble() / steps.toDouble()
                    val px = x0 + (x1 - x0) * t
                    val py = y0 + (y1 - y0) * t
                    val pz = z0 + (z1 - z0) * t
                    if (radius <= 0.01) {
                        plot(px.roundToInt(), py.roundToInt(), pz.roundToInt())
                    } else {
                        val r2 = radius * radius
                        for (dz in -ceil(radius).toInt()..ceil(radius).toInt()) {
                            for (dy in -ceil(radius).toInt()..ceil(radius).toInt()) {
                                for (dx in -ceil(radius).toInt()..ceil(radius).toInt()) {
                                    if (dx * dx + dy * dy + dz * dz <= r2) {
                                        plot(px.roundToInt() + dx, py.roundToInt() + dy, pz.roundToInt() + dz)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            "voxels" -> {
                val pts = shape.optJSONArray("points") ?: shape.optJSONArray("voxels") ?: return
                for (i in 0 until pts.length()) {
                    val p = pts.opt(i)
                    when (p) {
                        is JSONArray -> if (p.length() >= 3) {
                            val x = p.optInt(0, 0)
                            val y = p.optInt(1, 0)
                            val z = p.optInt(2, 0)
                            val c = if (p.length() >= 4) resolveColor(p.opt(3), palette) else color
                            plot(x, y, z, c)
                        }
                        is JSONObject -> {
                            val x = p.optInt("x", 0)
                            val y = p.optInt("y", 0)
                            val z = p.optInt("z", 0)
                            val c = if (p.has("color")) resolveColor(p.opt("color"), palette) else color
                            plot(x, y, z, c)
                        }
                    }
                }
            }
        }
    }

    private fun setWithMirror(
        grid: ByteArray,
        sx: Int,
        sy: Int,
        sz: Int,
        x: Int,
        y: Int,
        z: Int,
        color: Int,
        mx: Boolean,
        my: Boolean,
        mz: Boolean
    ) {
        val xs = if (mx) listOf(x, sx - 1 - x) else listOf(x)
        val ys = if (my) listOf(y, sy - 1 - y) else listOf(y)
        val zs = if (mz) listOf(z, sz - 1 - z) else listOf(z)
        val b = color.toByte()
        for (cz in zs) {
            if (cz !in 0 until sz) continue
            for (cy in ys) {
                if (cy !in 0 until sy) continue
                for (cx in xs) {
                    if (cx !in 0 until sx) continue
                    grid[voxelIndex(cx, cy, cz, sx, sy)] = b
                }
            }
        }
    }

    private fun hollowGridInPlace(grid: ByteArray, sx: Int, sy: Int, sz: Int) {
        val src = grid.copyOf()
        for (z in 1 until sz - 1) {
            for (y in 1 until sy - 1) {
                for (x in 1 until sx - 1) {
                    val idx = voxelIndex(x, y, z, sx, sy)
                    if (src[idx].toInt() == 0) continue
                    val enclosed =
                        src[voxelIndex(x - 1, y, z, sx, sy)].toInt() != 0 &&
                            src[voxelIndex(x + 1, y, z, sx, sy)].toInt() != 0 &&
                            src[voxelIndex(x, y - 1, z, sx, sy)].toInt() != 0 &&
                            src[voxelIndex(x, y + 1, z, sx, sy)].toInt() != 0 &&
                            src[voxelIndex(x, y, z - 1, sx, sy)].toInt() != 0 &&
                            src[voxelIndex(x, y, z + 1, sx, sy)].toInt() != 0
                    if (enclosed) grid[idx] = 0
                }
            }
        }
    }

    private fun applyTransform(
        src: ByteArray,
        sx: Int,
        sy: Int,
        sz: Int,
        tf: LayerTransform
    ): ByteArray {
        val out = ByteArray(sx * sy * sz)
        val rot = ((tf.rotateY90 % 4) + 4) % 4
        val invScaleX = if (abs(tf.scaleX) < 0.01f) 1f else 1f / tf.scaleX
        val invScaleY = if (abs(tf.scaleY) < 0.01f) 1f else 1f / tf.scaleY
        val invScaleZ = if (abs(tf.scaleZ) < 0.01f) 1f else 1f / tf.scaleZ

        for (z in 0 until sz) {
            for (y in 0 until sy) {
                for (x in 0 until sx) {
                    val dx = x - tf.pivotX - tf.offsetX
                    val dy = y - tf.pivotY - tf.offsetY - tf.bounceY
                    val dz = z - tf.pivotZ - tf.offsetZ
                    val unRotX: Float
                    val unRotZ: Float
                    when (rot) {
                        1 -> {
                            unRotX = -dz
                            unRotZ = dx
                        }
                        2 -> {
                            unRotX = -dx
                            unRotZ = -dz
                        }
                        3 -> {
                            unRotX = dz
                            unRotZ = -dx
                        }
                        else -> {
                            unRotX = dx
                            unRotZ = dz
                        }
                    }
                    val srcX = (unRotX * invScaleX + tf.pivotX).roundToInt()
                    val srcY = (dy * invScaleY + tf.pivotY).roundToInt()
                    val srcZ = (unRotZ * invScaleZ + tf.pivotZ).roundToInt()
                    if (srcX in 0 until sx && srcY in 0 until sy && srcZ in 0 until sz) {
                        val c = src[voxelIndex(srcX, srcY, srcZ, sx, sy)]
                        if (c.toInt() != 0) {
                            out[voxelIndex(x, y, z, sx, sy)] = c
                        }
                    }
                }
            }
        }
        return out
    }

    private fun voxelIndex(x: Int, y: Int, z: Int, sx: Int, sy: Int): Int =
        x + y * sx + z * sx * sy
}
