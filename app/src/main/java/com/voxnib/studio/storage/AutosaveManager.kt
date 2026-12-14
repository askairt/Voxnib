package com.voxnib.studio.storage

import android.content.Context
import com.voxnib.studio.engine.VoxelCommandTarget
import com.voxnib.studio.viewport.VoxelSoftwareRenderer
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class VoxelProjectMeta(
    val id: String,
    val name: String,
    val updatedAtMs: Long,
    val sizeX: Int,
    val sizeY: Int,
    val sizeZ: Int,
    val voxelCount: Int
)

object AutosaveManager {
    private const val PREFS_NAME = "voxnib_prefs"
    private const val KEY_ACTIVE_ID = "active_project_id"
    private const val DIR_PROJECTS = "projects"
    private const val FILE_VOX = "model.vox"
    private const val FILE_META = "meta.json"
    private const val FILE_THUMB = "thumb.png"

    private fun projectsRoot(context: Context): File =
        File(context.filesDir, DIR_PROJECTS).apply { mkdirs() }

    private fun projectDir(context: Context, id: String): File =
        File(projectsRoot(context), id)

    fun getActiveProjectId(context: Context): String? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ACTIVE_ID, null)

    fun setActiveProjectId(context: Context, id: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ACTIVE_ID, id)
            .apply()
    }

    fun listProjects(context: Context): List<VoxelProjectMeta> {
        val root = projectsRoot(context)
        val dirs = root.listFiles { f -> f.isDirectory } ?: return emptyList()
        return dirs.mapNotNull { dir ->
            val metaFile = File(dir, FILE_META)
            if (!metaFile.isFile) return@mapNotNull null
            try {
                val obj = JSONObject(metaFile.readText(Charsets.UTF_8))
                VoxelProjectMeta(
                    id = obj.optString("id", dir.name),
                    name = obj.optString("name", "Untitled"),
                    updatedAtMs = obj.optLong("updatedAtMs", dir.lastModified()),
                    sizeX = obj.optInt("sizeX", 32),
                    sizeY = obj.optInt("sizeY", 32),
                    sizeZ = obj.optInt("sizeZ", 32),
                    voxelCount = obj.optInt("voxelCount", 0)
                )
            } catch (_: Exception) {
                null
            }
        }.sortedByDescending { it.updatedAtMs }
    }

    fun saveCurrentProject(
        context: Context,
        engine: VoxelCommandTarget,
        explicitName: String? = null
    ): VoxelProjectMeta {
        val id = getActiveProjectId(context)?.takeIf { projectDir(context, it).isDirectory }
            ?: UUID.randomUUID().toString().take(8).also { setActiveProjectId(context, it) }

        val dir = projectDir(context, id).apply { mkdirs() }
        val existingName = readName(dir)
        val name = explicitName?.takeIf { it.isNotBlank() }
            ?: existingName
            ?: "Voxel ${SimpleDateFormat("MMM d HH:mm", Locale.US).format(Date())}"

        val voxBytes = engine.writeVoxBytes()
        File(dir, FILE_VOX).writeBytes(voxBytes)

        val info = engine.getModelInfo()
        val thumbArgb = VoxelSoftwareRenderer.renderArgb(engine, width = 128, height = 128)
        val thumbPng = VoxelStorageExporter.encodePngBytes(thumbArgb, 128, 128)
        File(dir, FILE_THUMB).writeBytes(thumbPng)

        val now = System.currentTimeMillis()
        val meta = VoxelProjectMeta(
            id = id,
            name = name,
            updatedAtMs = now,
            sizeX = info.sizeX,
            sizeY = info.sizeY,
            sizeZ = info.sizeZ,
            voxelCount = info.nonEmptyVoxels
        )
        writeMeta(dir, meta)
        return meta
    }

    fun loadActiveOrIgnore(context: Context, engine: VoxelCommandTarget): Boolean {
        val id = getActiveProjectId(context) ?: return false
        return loadProject(context, engine, id)
    }

    fun loadProject(context: Context, engine: VoxelCommandTarget, id: String): Boolean {
        val dir = projectDir(context, id)
        val voxFile = File(dir, FILE_VOX)
        if (!voxFile.isFile) return false
        val ok = engine.readVoxBytes(voxFile.readBytes())
        if (ok) {
            setActiveProjectId(context, id)
        }
        return ok
    }

    fun createNewProject(
        context: Context,
        engine: VoxelCommandTarget,
        name: String,
        sx: Int,
        sy: Int,
        sz: Int
    ): VoxelProjectMeta {
        engine.newModel(sx, sy, sz)
        val id = UUID.randomUUID().toString().take(8)
        setActiveProjectId(context, id)
        return saveCurrentProject(context, engine, name)
    }

    fun duplicateProject(context: Context, id: String): VoxelProjectMeta? {
        val srcDir = projectDir(context, id)
        if (!srcDir.isDirectory) return null
        val srcMeta = listProjects(context).firstOrNull { it.id == id } ?: return null
        val newId = UUID.randomUUID().toString().take(8)
        val dstDir = projectDir(context, newId).apply { mkdirs() }
        File(srcDir, FILE_VOX).takeIf { it.isFile }?.copyTo(File(dstDir, FILE_VOX), overwrite = true)
        File(srcDir, FILE_THUMB).takeIf { it.isFile }?.copyTo(File(dstDir, FILE_THUMB), overwrite = true)
        val newMeta = srcMeta.copy(
            id = newId,
            name = "${srcMeta.name} Copy",
            updatedAtMs = System.currentTimeMillis()
        )
        writeMeta(dstDir, newMeta)
        return newMeta
    }

    fun renameProject(context: Context, id: String, newName: String): Boolean {
        val dir = projectDir(context, id)
        val meta = listProjects(context).firstOrNull { it.id == id } ?: return false
        val clean = newName.trim()
        if (clean.isEmpty()) return false
        writeMeta(dir, meta.copy(name = clean, updatedAtMs = System.currentTimeMillis()))
        return true
    }

    fun deleteProject(context: Context, id: String): Boolean {
        val dir = projectDir(context, id)
        val ok = dir.deleteRecursively()
        if (ok && getActiveProjectId(context) == id) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_ACTIVE_ID)
                .apply()
        }
        return ok
    }

    fun loadThumbBytes(context: Context, id: String): ByteArray? {
        val f = File(projectDir(context, id), FILE_THUMB)
        return if (f.isFile) f.readBytes() else null
    }

    private fun readName(dir: File): String? {
        val metaFile = File(dir, FILE_META)
        if (!metaFile.isFile) return null
        return try {
            JSONObject(metaFile.readText(Charsets.UTF_8)).optString("name", "").takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    private fun writeMeta(dir: File, meta: VoxelProjectMeta) {
        val obj = JSONObject()
            .put("id", meta.id)
            .put("name", meta.name)
            .put("updatedAtMs", meta.updatedAtMs)
            .put("sizeX", meta.sizeX)
            .put("sizeY", meta.sizeY)
            .put("sizeZ", meta.sizeZ)
            .put("voxelCount", meta.voxelCount)
        File(dir, FILE_META).writeText(obj.toString(), Charsets.UTF_8)
    }
}
