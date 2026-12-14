package com.voxnib.studio.storage

import com.voxnib.studio.engine.VoxelCommandTarget
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import kotlin.math.max
import kotlin.math.min

/**
 * Exports Voxnib's greedy-meshed voxel geometry into a spec-compliant glTF 2.0 binary (.glb).
 */
object GlbExporter {

    private const val GLB_MAGIC = 0x46546C67 // "glTF"
    private const val GLB_VERSION = 2
    private const val CHUNK_JSON = 0x4E4F534A // "JSON"
    private const val CHUNK_BIN = 0x004E4942  // "BIN\0"
    private const val FLOATS_PER_VERTEX = 14

    fun exportGlb(engine: VoxelCommandTarget, bakeAoIntoColor: Boolean = true): ByteArray {
        val verts = engine.getGreedyMesh()
        return buildGlbFromMesh(verts, bakeAoIntoColor)
    }

    fun buildGlbFromMesh(verts: FloatArray, bakeAoIntoColor: Boolean = true): ByteArray {
        val vertexCount = verts.size / FLOATS_PER_VERTEX

        val jsonRoot = JSONObject()
            .put("asset", JSONObject().put("version", "2.0").put("generator", "Voxnib Studio"))
            .put("scene", 0)
            .put("scenes", JSONArray().put(JSONObject().put("nodes", JSONArray().put(0))))

        val binBytes: ByteArray
        if (vertexCount > 0) {
            val vec3ByteLen = vertexCount * 3 * 4
            val totalBinLen = vec3ByteLen * 3
            val binBuf = ByteBuffer.allocate(totalBinLen).order(ByteOrder.LITTLE_ENDIAN)

            var minX = Float.POSITIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var minZ = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            var maxZ = Float.NEGATIVE_INFINITY

            // 1. POSITION
            for (i in 0 until vertexCount) {
                val base = i * FLOATS_PER_VERTEX
                val x = verts[base]
                val y = verts[base + 1]
                val z = verts[base + 2]
                minX = min(minX, x); minY = min(minY, y); minZ = min(minZ, z)
                maxX = max(maxX, x); maxY = max(maxY, y); maxZ = max(maxZ, z)
                binBuf.putFloat(x).putFloat(y).putFloat(z)
            }
            // 2. NORMAL
            for (i in 0 until vertexCount) {
                val base = i * FLOATS_PER_VERTEX
                binBuf.putFloat(verts[base + 3])
                    .putFloat(verts[base + 4])
                    .putFloat(verts[base + 5])
            }
            // 3. COLOR_0 (VEC3 float)
            for (i in 0 until vertexCount) {
                val base = i * FLOATS_PER_VERTEX
                val ao = if (bakeAoIntoColor) verts[base + 9] else 1f
                binBuf.putFloat((verts[base + 6] * ao).coerceIn(0f, 1f))
                    .putFloat((verts[base + 7] * ao).coerceIn(0f, 1f))
                    .putFloat((verts[base + 8] * ao).coerceIn(0f, 1f))
            }
            binBytes = binBuf.array()

            val buffers = JSONArray().put(JSONObject().put("byteLength", totalBinLen))
            val bufferViews = JSONArray()
                .put(JSONObject().put("buffer", 0).put("byteOffset", 0).put("byteLength", vec3ByteLen).put("target", 34962))
                .put(JSONObject().put("buffer", 0).put("byteOffset", vec3ByteLen).put("byteLength", vec3ByteLen).put("target", 34962))
                .put(JSONObject().put("buffer", 0).put("byteOffset", vec3ByteLen * 2).put("byteLength", vec3ByteLen).put("target", 34962))

            val accessors = JSONArray()
                .put(
                    JSONObject()
                        .put("bufferView", 0)
                        .put("componentType", 5126) // FLOAT
                        .put("count", vertexCount)
                        .put("type", "VEC3")
                        .put("min", JSONArray().put(minX).put(minY).put(minZ))
                        .put("max", JSONArray().put(maxX).put(maxY).put(maxZ))
                )
                .put(
                    JSONObject()
                        .put("bufferView", 1)
                        .put("componentType", 5126)
                        .put("count", vertexCount)
                        .put("type", "VEC3")
                )
                .put(
                    JSONObject()
                        .put("bufferView", 2)
                        .put("componentType", 5126)
                        .put("count", vertexCount)
                        .put("type", "VEC3")
                )

            val materials = JSONArray().put(
                JSONObject()
                    .put("name", "VoxnibMatte")
                    .put(
                        "pbrMetallicRoughness",
                        JSONObject()
                            .put("metallicFactor", 0.0)
                            .put("roughnessFactor", 0.9)
                    )
            )

            val attributes = JSONObject()
                .put("POSITION", 0)
                .put("NORMAL", 1)
                .put("COLOR_0", 2)

            val meshes = JSONArray().put(
                JSONObject()
                    .put("name", "VoxnibModel")
                    .put(
                        "primitives",
                        JSONArray().put(
                            JSONObject()
                                .put("attributes", attributes)
                                .put("material", 0)
                                .put("mode", 4) // TRIANGLES
                        )
                    )
            )

            jsonRoot
                .put("nodes", JSONArray().put(JSONObject().put("name", "VoxnibModel").put("mesh", 0)))
                .put("meshes", meshes)
                .put("materials", materials)
                .put("buffers", buffers)
                .put("bufferViews", bufferViews)
                .put("accessors", accessors)
        } else {
            binBytes = ByteArray(0)
            jsonRoot.put("nodes", JSONArray().put(JSONObject().put("name", "Empty")))
        }

        val jsonRaw = jsonRoot.toString().toByteArray(StandardCharsets.UTF_8)
        val jsonPad = (4 - (jsonRaw.size % 4)) % 4
        val jsonChunkLen = jsonRaw.size + jsonPad

        val binPad = (4 - (binBytes.size % 4)) % 4
        val binChunkLen = binBytes.size + binPad

        val hasBinChunk = binBytes.isNotEmpty()
        val totalLength = 12 + 8 + jsonChunkLen + (if (hasBinChunk) 8 + binChunkLen else 0)

        val out = ByteArrayOutputStream(totalLength)
        fun writeU32LE(v: Int) {
            out.write(v and 0xFF)
            out.write((v ushr 8) and 0xFF)
            out.write((v ushr 16) and 0xFF)
            out.write((v ushr 24) and 0xFF)
        }

        // GLB Header
        writeU32LE(GLB_MAGIC)
        writeU32LE(GLB_VERSION)
        writeU32LE(totalLength)

        // JSON Chunk
        writeU32LE(jsonChunkLen)
        writeU32LE(CHUNK_JSON)
        out.write(jsonRaw)
        repeat(jsonPad) { out.write(0x20) } // space padding

        // BIN Chunk
        if (hasBinChunk) {
            writeU32LE(binChunkLen)
            writeU32LE(CHUNK_BIN)
            out.write(binBytes)
            repeat(binPad) { out.write(0x00) }
        }

        return out.toByteArray()
    }
}
