package com.voxnib.studio.storage

import kotlin.math.cos
import kotlin.math.sin

/**
 * Orbit helpers for the path-traced turntable in the Render sheet.
 *
 * A camera pose here is [camX, camY, camZ, targetX, targetY, targetZ], matching
 * `VoxelCanvasView.getCameraPose()` and `NativeVoxelEngine.renderPathTraced`.
 */
object PathTracedTurntable {

    /** Rotate [pose] around its own target about the world Y axis, keeping the target centred. */
    fun orbitPose(pose: FloatArray, radians: Float): FloatArray {
        val tx = pose[3]
        val ty = pose[4]
        val tz = pose[5]
        val dx = pose[0] - tx
        val dy = pose[1] - ty
        val dz = pose[2] - tz
        val c = cos(radians)
        val s = sin(radians)
        return floatArrayOf(
            tx + dx * c - dz * s,
            ty + dy,
            tz + dx * s + dz * c,
            tx,
            ty,
            tz
        )
    }

    fun encodeGif(
        width: Int,
        height: Int,
        frames: List<IntArray>,
        delayMs: Int
    ): ByteArray = GifEncoder.encodeStreaming(
        width = width,
        height = height,
        frameCount = frames.size,
        durationAt = { delayMs },
        pixelsAt = { index -> frames[index] }
    )
}
