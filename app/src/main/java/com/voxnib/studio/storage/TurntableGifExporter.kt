package com.voxnib.studio.storage

import com.voxnib.studio.engine.VoxelCommandTarget
import com.voxnib.studio.viewport.VoxelSoftwareRenderer

object TurntableGifExporter {

    fun encodeTurntableGif(
        engine: VoxelCommandTarget,
        width: Int = 256,
        height: Int = 256,
        frameCount: Int = 24,
        pitchDeg: Float = 26f,
        delayMs: Int = 80
    ): ByteArray {
        val w = width.coerceIn(64, 512)
        val h = height.coerceIn(64, 512)
        val count = frameCount.coerceIn(8, 36)
        val delay = delayMs.coerceIn(20, 500)

        return GifEncoder.encodeStreaming(
            width = w,
            height = h,
            frameCount = count,
            durationAt = { delay },
            pixelsAt = { fi ->
                val yaw = (fi.toFloat() / count) * 360f
                VoxelSoftwareRenderer.renderArgb(
                    engine = engine,
                    width = w,
                    height = h,
                    yawDeg = yaw,
                    pitchDeg = pitchDeg,
                    distanceScale = 1.65f
                )
            }
        )
    }
}
