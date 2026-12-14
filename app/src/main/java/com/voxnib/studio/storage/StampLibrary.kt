package com.voxnib.studio.storage

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Base64
import java.util.UUID

data class VoxelStamp(
    val id: String,
    val name: String,
    val sx: Int,
    val sy: Int,
    val sz: Int,
    val voxels: ByteArray
) {
    val nonEmptyCount: Int get() = voxels.count { it.toInt() != 0 }
}

object StampLibrary {
    private const val FILE_NAME = "stamps.json"

    private fun stampsFile(context: Context): File = File(context.filesDir, FILE_NAME)

    fun loadStamps(context: Context): List<VoxelStamp> {
        val f = stampsFile(context)
        if (!f.isFile) {
            val defaults = defaultStamps()
            saveAll(context, defaults)
            return defaults
        }
        return try {
            val arr = JSONArray(f.readText(Charsets.UTF_8))
            val out = ArrayList<VoxelStamp>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    VoxelStamp(
                        id = o.getString("id"),
                        name = o.getString("name"),
                        sx = o.getInt("sx"),
                        sy = o.getInt("sy"),
                        sz = o.getInt("sz"),
                        voxels = Base64.getDecoder().decode(o.getString("voxelsB64"))
                    )
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addStamp(context: Context, name: String, sx: Int, sy: Int, sz: Int, voxels: ByteArray): VoxelStamp {
        val current = loadStamps(context).toMutableList()
        val stamp = VoxelStamp(
            id = UUID.randomUUID().toString().take(8),
            name = name.trim().ifEmpty { "Stamp ${current.size + 1}" },
            sx = sx,
            sy = sy,
            sz = sz,
            voxels = voxels
        )
        current.add(0, stamp)
        saveAll(context, current)
        return stamp
    }

    fun deleteStamp(context: Context, id: String) {
        val updated = loadStamps(context).filterNot { it.id == id }
        saveAll(context, updated)
    }

    private fun saveAll(context: Context, stamps: List<VoxelStamp>) {
        val arr = JSONArray()
        stamps.forEach { s ->
            arr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("name", s.name)
                    .put("sx", s.sx)
                    .put("sy", s.sy)
                    .put("sz", s.sz)
                    .put("voxelsB64", Base64.getEncoder().encodeToString(s.voxels))
            )
        }
        stampsFile(context).writeText(arr.toString(), Charsets.UTF_8)
    }

    private fun defaultStamps(): List<VoxelStamp> {
        // 3x4x3 Potted Shrub
        val tree = ByteArray(3 * 4 * 3)
        fun setT(x: Int, y: Int, z: Int, c: Int) { tree[x + y * 3 + z * 9] = c.toByte() }
        setT(1, 0, 1, 5); setT(1, 1, 1, 5)
        for (z in 0..2) for (x in 0..2) for (y in 2..3) setT(x, y, z, 13)

        // 1x4x1 Mini Torch
        val torch = byteArrayOf(5, 5, 5, 11)

        return listOf(
            VoxelStamp("builtin_tree", "Mini Shrub", 3, 4, 3, tree),
            VoxelStamp("builtin_torch", "Torch Post", 1, 4, 1, torch)
        )
    }
}
