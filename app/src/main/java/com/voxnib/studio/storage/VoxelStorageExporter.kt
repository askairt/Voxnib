package com.voxnib.studio.storage

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream

object VoxelStorageExporter {

    fun encodePngBytes(argbPixels: IntArray, width: Int, height: Int): ByteArray {
        val bmp = Bitmap.createBitmap(argbPixels, width, height, Bitmap.Config.ARGB_8888)
        return ByteArrayOutputStream().use { baos ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
            bmp.recycle()
            baos.toByteArray()
        }
    }
}
