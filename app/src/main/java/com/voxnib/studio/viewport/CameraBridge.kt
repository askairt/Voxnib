package com.voxnib.studio.viewport

/**
 * Process-wide hook between the MCP bridge (a foreground service that only knows
 * the native engine) and the live GL viewport that owns the camera.
 *
 * The viewport registers a handler while it is alive; MCP tools call through it.
 * Every member is nullable-safe so tools degrade to a clear error instead of
 * touching a detached view.
 */
object CameraBridge {

    interface Handler {
        /** Apply a named preset: iso | front | side | top | hero | bookmark. */
        fun applyPreset(name: String): Boolean

        /** Current pose as [camX, camY, camZ, targetX, targetY, targetZ]. */
        fun currentPose(): FloatArray?

        /** Store [pose] as the custom bookmark. */
        fun saveBookmark(pose: FloatArray)

        /** Pose currently held in the bookmark slot, or null. */
        fun savedBookmark(): FloatArray?

        /** Restore the saved bookmark. */
        fun recallBookmark(): Boolean
    }

    @Volatile
    var handler: Handler? = null
}
