package com.voxnib.studio.viewport

import com.voxnib.studio.engine.VoxelCommandTarget
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Pure-CPU headless perspective voxel raycaster for MCP `render_view` / `export_png`.
 * Works reliably in background services without requiring an active OpenGL EGL surface.
 */
object VoxelSoftwareRenderer {

    fun renderArgb(
        engine: VoxelCommandTarget,
        width: Int = 512,
        height: Int = 512,
        yawDeg: Float = 45f,
        pitchDeg: Float = 28f,
        distanceScale: Float = 1.65f,
        bgArgb: Int = 0xFF141821.toInt(),
        showFloorGrid: Boolean = true
    ): IntArray {
        val w = width.coerceIn(32, 1024)
        val h = height.coerceIn(32, 1024)
        val info = engine.getModelInfo()
        val vol = engine.getCompositedVolume()
        val pal = engine.getPalette()

        val sx = info.sizeX
        val sy = info.sizeY
        val sz = info.sizeZ

        val cx = sx * 0.5f
        val cy = sy * 0.45f
        val cz = sz * 0.5f
        val maxDim = max(sx, max(sy, sz)).toFloat()
        val dist = maxDim * distanceScale.coerceIn(0.6f, 4.0f)

        val yawRad = Math.toRadians(yawDeg.toDouble()).toFloat()
        val pitchRad = Math.toRadians(pitchDeg.coerceIn(-85f, 85f).toDouble()).toFloat()

        val cosP = cos(pitchRad)
        val camX = cx + dist * cosP * sin(yawRad)
        val camY = cy + dist * sin(pitchRad)
        val camZ = cz + dist * cosP * cos(yawRad)

        // Camera basis
        var fx = cx - camX
        var fy = cy - camY
        var fz = cz - camZ
        val fl = sqrt(fx * fx + fy * fy + fz * fz).coerceAtLeast(1e-5f)
        fx /= fl; fy /= fl; fz /= fl

        // right = normalize(forward x up(0,1,0)) = (-fz, 0, fx)
        var rx = -fz
        var ry = 0f
        var rz = fx
        val rl = sqrt(rx * rx + rz * rz).coerceAtLeast(1e-5f)
        rx /= rl; rz /= rl

        // up = right x forward
        val ux = ry * fz - rz * fy
        val uy = rz * fx - rx * fz
        val uz = rx * fy - ry * fx

        val aspect = w.toFloat() / h.toFloat()
        val tanHalfFov = tan(Math.toRadians(22.5)).toFloat() // 45 deg FOV

        // Normalized directional light
        val lx = 0.48f
        val ly = 0.80f
        val lz = 0.36f

        val out = IntArray(w * h)
        val sxF = sx.toFloat()
        val syF = sy.toFloat()
        val szF = sz.toFloat()

        for (py in 0 until h) {
            val ndcY = (1f - 2f * (py + 0.5f) / h) * tanHalfFov
            for (px in 0 until w) {
                val ndcX = (2f * (px + 0.5f) / w - 1f) * aspect * tanHalfFov
                var dx = fx + rx * ndcX + ux * ndcY
                var dy = fy + ry * ndcX + uy * ndcY
                var dz = fz + rz * ndcX + uz * ndcY
                val dl = sqrt(dx * dx + dy * dy + dz * dz)
                dx /= dl; dy /= dl; dz /= dl

                val shaded = traceRay(
                    vol, pal, sx, sy, sz, sxF, syF, szF,
                    camX, camY, camZ, dx, dy, dz,
                    lx, ly, lz, bgArgb, showFloorGrid
                )
                out[py * w + px] = shaded
            }
        }
        return out
    }

    private fun traceRay(
        vol: ByteArray,
        pal: IntArray,
        sx: Int, sy: Int, sz: Int,
        sxF: Float, syF: Float, szF: Float,
        ox: Float, oy: Float, oz: Float,
        dx: Float, dy: Float, dz: Float,
        lx: Float, ly: Float, lz: Float,
        bgArgb: Int,
        showFloorGrid: Boolean
    ): Int {
        var tMin = 0f
        var tMax = 512f

        fun slab(o: Float, d: Float, lo: Float, hi: Float): Boolean {
            if (abs(d) < 1e-7f) return o in lo..hi
            var t1 = (lo - o) / d
            var t2 = (hi - o) / d
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            return tMin <= tMax
        }

        val hitsBox = slab(ox, dx, 0f, sxF) && slab(oy, dy, 0f, syF) && slab(oz, dz, 0f, szF)
        if (hitsBox && tMax >= 0f) {
            val startT = max(0f, tMin) + 1e-4f
            val px = ox + dx * startT
            val py = oy + dy * startT
            val pz = oz + dz * startT

            var vx = floor(px).toInt()
            var vy = floor(py).toInt()
            var vz = floor(pz).toInt()

            val stepX = if (dx > 0f) 1 else if (dx < 0f) -1 else 0
            val stepY = if (dy > 0f) 1 else if (dy < 0f) -1 else 0
            val stepZ = if (dz > 0f) 1 else if (dz < 0f) -1 else 0

            val tDeltaX = if (stepX != 0) abs(1f / dx) else 1e30f
            val tDeltaY = if (stepY != 0) abs(1f / dy) else 1e30f
            val tDeltaZ = if (stepZ != 0) abs(1f / dz) else 1e30f

            var tMaxX = if (stepX > 0) (vx + 1 - px) * tDeltaX else if (stepX < 0) (px - vx) * tDeltaX else 1e30f
            var tMaxY = if (stepY > 0) (vy + 1 - py) * tDeltaY else if (stepY < 0) (py - vy) * tDeltaY else 1e30f
            var tMaxZ = if (stepZ > 0) (vz + 1 - pz) * tDeltaZ else if (stepZ < 0) (pz - vz) * tDeltaZ else 1e30f

            var nx = 0; var ny = 0; var nz = 0
            if (tMin > 0f) {
                val eps = 1e-3f
                when {
                    abs(px) < eps -> nx = -1
                    abs(px - sxF) < eps -> nx = 1
                    abs(py) < eps -> ny = -1
                    abs(py - syF) < eps -> ny = 1
                    abs(pz) < eps -> nz = -1
                    abs(pz - szF) < eps -> nz = 1
                }
            }

            val maxSteps = sx + sy + sz + 12
            val sxy = sx * sy
            for (i in 0 until maxSteps) {
                if (vx !in 0 until sx || vy !in 0 until sy || vz !in 0 until sz) break
                val c = vol[vx + vy * sx + vz * sxy].toInt() and 0xFF
                if (c != 0) {
                    val base = pal[c]
                    val ndl = max(0f, nx * lx + ny * ly + nz * lz)
                    val hemi = 0.42f + 0.12f * (ny * 0.5f + 0.5f)
                    val light = (hemi + ndl * 0.58f).coerceIn(0.25f, 1.12f)
                    val r = (((base ushr 16) and 0xFF) * light).toInt().coerceIn(0, 255)
                    val g = (((base ushr 8) and 0xFF) * light).toInt().coerceIn(0, 255)
                    val b = ((base and 0xFF) * light).toInt().coerceIn(0, 255)
                    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
                if (tMaxX < tMaxY && tMaxX < tMaxZ) {
                    vx += stepX; tMaxX += tDeltaX; nx = -stepX; ny = 0; nz = 0
                } else if (tMaxY < tMaxZ) {
                    vy += stepY; tMaxY += tDeltaY; nx = 0; ny = -stepY; nz = 0
                } else {
                    vz += stepZ; tMaxZ += tDeltaZ; nx = 0; ny = 0; nz = -stepZ
                }
            }
        }

        if (showFloorGrid && dy < -1e-4f) {
            val tFloor = (0f - oy) / dy
            if (tFloor > 0f && tFloor < 512f) {
                val fx = ox + dx * tFloor
                val fz = oz + dz * tFloor
                if (fx in 0f..sxF && fz in 0f..szF) {
                    val gx = fx - floor(fx)
                    val gz = fz - floor(fz)
                    val onLine = gx < 0.05f || gx > 0.95f || gz < 0.05f || gz > 0.95f
                    return if (onLine) 0xFF2D3545.toInt() else 0xFF1A1F29.toInt()
                }
            }
        }

        return bgArgb
    }
}
