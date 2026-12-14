package com.voxnib.studio.viewport

import android.content.Context
import android.graphics.Color
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.view.MotionEvent
import com.voxnib.studio.engine.NativeVoxelEngine
import com.voxnib.studio.engine.VoxelRaycastHit
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

enum class VoxelTool(val label: String) {
    ATTACH("Attach"),
    ERASE("Erase"),
    PAINT("Paint"),
    BUCKET("Fill"),
    EXTRUDE("Extrude"),
    EYEDROPPER("Pick"),
    BOX("Box"),
    SPHERE("Sphere"),
    SELECT("Select"),
    STAMP("Stamp")
}

enum class CameraPreset {
    ISO, FRONT, TOP, SIDE, HERO
}

enum class ShaderPreset(val label: String) {
    CLASSIC("Classic"),
    PBR("PBR"),
    SHADER_MOD("ShaderMod")
}

enum class TimeOfDay(val label: String) {
    DAY("Day"),
    SUNSET("Sunset"),
    NIGHT("Night")
}

data class ViewportConfig(
    val bgColorArgb: Int = 0xFF0E1014.toInt(),
    val showGrid: Boolean = true,
    val showAo: Boolean = true,
    val shaderPreset: ShaderPreset = ShaderPreset.SHADER_MOD,
    val timeOfDay: TimeOfDay = TimeOfDay.DAY,
    val sliceCursorEnabled: Boolean = false,
    val cursorX: Int = 0,
    val cursorY: Int = 0,
    val cursorZ: Int = 0,
    val selectionActive: Boolean = false,
    val selX0: Int = 0,
    val selY0: Int = 0,
    val selZ0: Int = 0,
    val selX1: Int = 0,
    val selY1: Int = 0,
    val selZ1: Int = 0
)

class VoxelCanvasView(
    context: Context,
    private val onVoxelAction: (hit: VoxelRaycastHit) -> Unit,
    private val onUndoGesture: () -> Unit,
    private val onRedoGesture: () -> Unit
) : GLSurfaceView(context) {

    var config: ViewportConfig = ViewportConfig()
        set(value) {
            field = value
            renderer.updateConfig(value)
            requestRender()
        }

    private val renderer = VoxelGlRenderer()

    private var maxPointersInGesture = 0
    private var gestureStartTimeMs = 0L
    private var pointer1StartX = 0f
    private var pointer1StartY = 0f
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var twoFingerMoved = false
    private var prevMidX = 0f
    private var prevMidY = 0f
    private var prevSpan = 0f
    private var pendingSingleTap = false
    private var singleDragActive = false
    private var singleFingerOrbit = false
    private var lastDraggedVoxelKey: Long = Long.MIN_VALUE

    init {
        setEGLContextClientVersion(3)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
        isFocusable = true
        isFocusableInTouchMode = true
    }

    fun requestSyncAndRender() {
        renderer.markMeshCheckNeeded()
        requestRender()
    }

    fun fitCamera(sx: Int, sy: Int, sz: Int) {
        renderer.fitCamera(sx, sy, sz)
        requestRender()
    }

    fun applyCameraPreset(preset: CameraPreset, sx: Int, sy: Int, sz: Int) {
        renderer.applyPreset(preset, sx, sy, sz)
        requestRender()
    }

    fun applyCameraPose(pose: FloatArray) {
        renderer.applyCameraPose(pose)
        requestRender()
    }

    fun getCameraYawDeg(): Float = renderer.yawDeg

    fun getCameraPose(): FloatArray = renderer.getCameraPose()

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        val count = event.pointerCount

        when (action) {
            MotionEvent.ACTION_DOWN -> {
                maxPointersInGesture = 1
                gestureStartTimeMs = System.currentTimeMillis()
                pointer1StartX = event.x
                pointer1StartY = event.y
                lastTouchX = event.x
                lastTouchY = event.y
                twoFingerMoved = false
                pendingSingleTap = true
                singleDragActive = false
                lastDraggedVoxelKey = Long.MIN_VALUE
                singleFingerOrbit = if (config.sliceCursorEnabled) {
                    true
                } else {
                    val ray = renderer.screenToWorldRay(event.x, event.y)
                    val hit = if (ray != null) {
                        NativeVoxelEngine.raycast(ray[0], ray[1], ray[2], ray[3], ray[4], ray[5])
                    } else null
                    hit == null || !hit.hit
                }
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                maxPointersInGesture = max(maxPointersInGesture, count)
                pendingSingleTap = false
                singleDragActive = false
                if (count == 2) {
                    prevMidX = (event.getX(0) + event.getX(1)) * 0.5f
                    prevMidY = (event.getY(0) + event.getY(1)) * 0.5f
                    prevSpan = hypot(
                        event.getX(0) - event.getX(1),
                        event.getY(0) - event.getY(1)
                    ).coerceAtLeast(1f)
                    twoFingerMoved = false
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (count == 1 && maxPointersInGesture == 1) {
                    val distFromStart = hypot(event.x - pointer1StartX, event.y - pointer1StartY)
                    if (!singleDragActive && distFromStart > 14f) {
                        singleDragActive = true
                        pendingSingleTap = false
                    }
                    if (singleDragActive) {
                        if (config.sliceCursorEnabled || singleFingerOrbit) {
                            val dx = event.x - lastTouchX
                            val dy = event.y - lastTouchY
                            renderer.orbit(-dx * 0.35f, dy * 0.35f)
                            requestRender()
                        } else {
                            performRaycastAt(event.x, event.y, dedupeByVoxel = true)
                        }
                    }
                    lastTouchX = event.x
                    lastTouchY = event.y
                } else if (count >= 2) {
                    val midX = (event.getX(0) + event.getX(1)) * 0.5f
                    val midY = (event.getY(0) + event.getY(1)) * 0.5f
                    val span = hypot(
                        event.getX(0) - event.getX(1),
                        event.getY(0) - event.getY(1)
                    ).coerceAtLeast(1f)

                    val dMidX = midX - prevMidX
                    val dMidY = midY - prevMidY
                    val dSpan = span - prevSpan

                    if (abs(dMidX) > 2f || abs(dMidY) > 2f || abs(dSpan) > 2f) {
                        twoFingerMoved = true
                    }

                    if (abs(dMidX) > 0.5f || abs(dMidY) > 0.5f) {
                        renderer.pan(dMidX, dMidY)
                    }
                    if (abs(dSpan) > 2f) {
                        renderer.zoom(prevSpan / span)
                    }

                    prevMidX = midX
                    prevMidY = midY
                    prevSpan = span
                    requestRender()
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> return true

            MotionEvent.ACTION_UP -> {
                val elapsed = System.currentTimeMillis() - gestureStartTimeMs
                if (maxPointersInGesture == 1 && pendingSingleTap && elapsed < 350L) {
                    performRaycastAt(event.x, event.y, dedupeByVoxel = false)
                } else if (maxPointersInGesture == 2 && !twoFingerMoved && elapsed < 320L) {
                    onUndoGesture()
                } else if (maxPointersInGesture >= 3 && !twoFingerMoved && elapsed < 350L) {
                    onRedoGesture()
                }
                pendingSingleTap = false
                singleDragActive = false
                maxPointersInGesture = 0
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                pendingSingleTap = false
                singleDragActive = false
                maxPointersInGesture = 0
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun performRaycastAt(sx: Float, sy: Float, dedupeByVoxel: Boolean) {
        val ray = renderer.screenToWorldRay(sx, sy) ?: return
        val hit = NativeVoxelEngine.raycast(ray[0], ray[1], ray[2], ray[3], ray[4], ray[5])
        if (!hit.hit && !hit.hitFloor) return
        if (dedupeByVoxel) {
            val key = ((hit.ax.toLong() and 0x3FFL) shl 20) or
                ((hit.ay.toLong() and 0x3FFL) shl 10) or
                (hit.az.toLong() and 0x3FFL)
            if (key == lastDraggedVoxelKey) return
            lastDraggedVoxelKey = key
        }
        onVoxelAction(hit)
    }

    private class VoxelGlRenderer : Renderer {
        @Volatile
        private var cfg = ViewportConfig()

        @Volatile
        private var meshCheckNeeded = true

        private var lastBuiltRevision = -1L
        private var lastGridDims = Triple(-1, -1, -1)
        private var modelSx = 32
        private var modelSy = 32
        private var modelSz = 32

        private var viewWidth = 1
        private var viewHeight = 1
        private var pendingInitialFit = true

        @Volatile var yawDeg = 35f
        @Volatile var pitchDeg = 28f
        @Volatile var distance = 68f
        @Volatile var targetX = 16f
        @Volatile var targetY = 14f
        @Volatile var targetZ = 16f

        private val projMatrix = FloatArray(16)
        private val viewMatrix = FloatArray(16)
        private val vpMatrix = FloatArray(16)
        private val invVpMatrix = FloatArray(16)
        private val lightViewMatrix = FloatArray(16)
        private val lightProjMatrix = FloatArray(16)
        private val lightVpMatrix = FloatArray(16)

        // Programs
        private var voxelProgram = 0
        private var lineProgram = 0
        private var shadowProgram = 0
        private var skyProgram = 0
        private var brightProgram = 0
        private var blurProgram = 0
        private var compositeProgram = 0

        // Geometry VBOs
        private var voxelVbo = 0
        private var voxelVertexCount = 0
        private var gridVbo = 0
        private var gridVertexCount = 0
        private var cursorVbo = 0
        private var quadVbo = 0

        // Shadow map FBO (1024x1024)
        private var shadowFbo = 0
        private var shadowTex = 0

        // Scene & Bloom FBOs
        private var sceneFbo = 0
        private var sceneColorTex = 0
        private var sceneDepthRbo = 0
        private var bloomFboA = 0
        private var bloomTexA = 0
        private var bloomFboB = 0
        private var bloomTexB = 0
        private var bloomW = 1
        private var bloomH = 1

        fun updateConfig(newCfg: ViewportConfig) {
            cfg = newCfg
        }

        fun markMeshCheckNeeded() {
            meshCheckNeeded = true
        }

        fun fitCamera(sx: Int, sy: Int, sz: Int) {
            targetX = sx * 0.5f
            targetY = sy * 0.42f
            targetZ = sz * 0.5f
            val maxD = max(sx, max(sy, sz)).toFloat().coerceAtLeast(8f)
            val aspect = (viewWidth.toFloat() / viewHeight.toFloat()).coerceAtLeast(0.45f)
            val aspectBoost = if (aspect < 1f) (1.22f / aspect).coerceIn(1f, 2.2f) else 1f
            distance = maxD * 1.65f * aspectBoost
            yawDeg = 35f
            pitchDeg = 28f
        }

        fun applyPreset(preset: CameraPreset, sx: Int, sy: Int, sz: Int) {
            targetX = sx * 0.5f
            targetY = sy * 0.45f
            targetZ = sz * 0.5f
            val maxD = max(sx, max(sy, sz)).toFloat().coerceAtLeast(8f)
            val aspect = (viewWidth.toFloat() / viewHeight.toFloat()).coerceAtLeast(0.45f)
            val aspectBoost = if (aspect < 1f) (1.22f / aspect).coerceIn(1f, 2.2f) else 1f
            distance = maxD * 1.65f * aspectBoost
            when (preset) {
                CameraPreset.ISO -> { yawDeg = 35f; pitchDeg = 28f }
                CameraPreset.FRONT -> { yawDeg = 0f; pitchDeg = 8f }
                CameraPreset.TOP -> { yawDeg = 0f; pitchDeg = 85f }
                CameraPreset.SIDE -> { yawDeg = 90f; pitchDeg = 8f }
                // Low three-quarter view with a tighter crop, for hero shots.
                CameraPreset.HERO -> {
                    yawDeg = 32f
                    pitchDeg = 12f
                    distance = maxD * 1.32f * aspectBoost
                }
            }
        }

        /** Restore an arbitrary camera pose: [camX, camY, camZ, targetX, targetY, targetZ]. */
        fun applyCameraPose(pose: FloatArray) {
            if (pose.size < 6) return
            targetX = pose[3]
            targetY = pose[4]
            targetZ = pose[5]
            val dx = pose[0] - targetX
            val dy = pose[1] - targetY
            val dz = pose[2] - targetZ
            val horiz = sqrt(dx * dx + dz * dz)
            distance = sqrt(dx * dx + dy * dy + dz * dz).coerceIn(6f, 360f)
            pitchDeg = Math.toDegrees(atan2(dy.toDouble(), horiz.toDouble())).toFloat()
                .coerceIn(-85f, 85f)
            if (horiz > 1e-4f) {
                yawDeg = Math.toDegrees(atan2(dx.toDouble(), dz.toDouble())).toFloat()
            }
        }

        fun orbit(dYaw: Float, dPitch: Float) {
            yawDeg = (yawDeg + dYaw) % 360f
            pitchDeg = (pitchDeg + dPitch).coerceIn(-85f, 85f)
        }

        fun pan(dxPx: Float, dyPx: Float) {
            val h = viewHeight.toFloat().coerceAtLeast(1f)
            val yawR = Math.toRadians(yawDeg.toDouble())
            val pitchR = Math.toRadians(pitchDeg.toDouble())
            val cosY = cos(yawR).toFloat()
            val sinY = sin(yawR).toFloat()
            val cosP = cos(pitchR).toFloat()
            val sinP = sin(pitchR).toFloat()

            val rx = cosY
            val rz = -sinY
            val ux = -sinP * sinY
            val uy = cosP
            val uz = -sinP * cosY

            val worldPerPx = (2f * distance * 0.41421356f) / h
            targetX = (targetX + (-rx * dxPx + ux * dyPx) * worldPerPx).coerceIn(-64f, 192f)
            targetY = (targetY + (uy * dyPx) * worldPerPx).coerceIn(-64f, 192f)
            targetZ = (targetZ + (-rz * dxPx + uz * dyPx) * worldPerPx).coerceIn(-64f, 192f)
        }

        fun zoom(factor: Float) {
            distance = (distance * factor).coerceIn(6f, 360f)
        }

        fun getCameraPose(): FloatArray {
            val yawR = Math.toRadians(yawDeg.toDouble())
            val pitchR = Math.toRadians(pitchDeg.toDouble())
            val cosP = cos(pitchR).toFloat()
            val camX = targetX + distance * cosP * sin(yawR).toFloat()
            val camY = targetY + distance * sin(pitchR).toFloat()
            val camZ = targetZ + distance * cosP * cos(yawR).toFloat()
            return floatArrayOf(camX, camY, camZ, targetX, targetY, targetZ)
        }

        fun screenToWorldRay(px: Float, py: Float): FloatArray? {
            val w = viewWidth.toFloat().coerceAtLeast(1f)
            val h = viewHeight.toFloat().coerceAtLeast(1f)
            val ndcX = (2f * px / w) - 1f
            val ndcY = 1f - (2f * py / h)

            val inv = FloatArray(16)
            synchronized(this) {
                System.arraycopy(invVpMatrix, 0, inv, 0, 16)
            }

            val near = FloatArray(4)
            val far = FloatArray(4)
            Matrix.multiplyMV(near, 0, inv, 0, floatArrayOf(ndcX, ndcY, -1f, 1f), 0)
            Matrix.multiplyMV(far, 0, inv, 0, floatArrayOf(ndcX, ndcY, 1f, 1f), 0)
            if (abs(near[3]) < 1e-6f || abs(far[3]) < 1e-6f) return null

            val ox = near[0] / near[3]
            val oy = near[1] / near[3]
            val oz = near[2] / near[3]
            val fx = far[0] / far[3]
            val fy = far[1] / far[3]
            val fz = far[2] / far[3]

            return floatArrayOf(ox, oy, oz, fx - ox, fy - oy, fz - oz)
        }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            GLES30.glEnable(GLES30.GL_CULL_FACE)
            GLES30.glCullFace(GLES30.GL_BACK)

            voxelProgram = createProgram(VOXEL_VERT, VOXEL_FRAG)
            lineProgram = createProgram(LINE_VERT, LINE_FRAG)
            shadowProgram = createProgram(SHADOW_VERT, SHADOW_FRAG)
            skyProgram = createProgram(QUAD_VERT, SKY_FRAG)
            brightProgram = createProgram(QUAD_VERT, BRIGHT_FRAG)
            blurProgram = createProgram(QUAD_VERT, BLUR_FRAG)
            compositeProgram = createProgram(QUAD_VERT, COMPOSITE_FRAG)

            val buffers = IntArray(4)
            GLES30.glGenBuffers(4, buffers, 0)
            voxelVbo = buffers[0]
            gridVbo = buffers[1]
            cursorVbo = buffers[2]
            quadVbo = buffers[3]

            // Fullscreen quad (-1..1)
            uploadFloatBuffer(
                quadVbo,
                floatArrayOf(
                    -1f, -1f, 1f, -1f, 1f, 1f,
                    -1f, -1f, 1f, 1f, -1f, 1f
                )
            )

            initShadowFbo()

            lastBuiltRevision = -1L
            lastGridDims = Triple(-1, -1, -1)
            meshCheckNeeded = true
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            viewWidth = width.coerceAtLeast(1)
            viewHeight = height.coerceAtLeast(1)
            GLES30.glViewport(0, 0, viewWidth, viewHeight)
            val aspect = viewWidth.toFloat() / viewHeight.toFloat()
            Matrix.perspectiveM(projMatrix, 0, 45f, aspect, 0.25f, 800f)
            initPostFbos(viewWidth, viewHeight)
            if (pendingInitialFit) {
                pendingInitialFit = false
                val info = NativeVoxelEngine.getModelInfo()
                fitCamera(info.sizeX, info.sizeY, info.sizeZ)
            }
        }

        override fun onDrawFrame(gl: GL10?) {
            val c = cfg

            // 1. Sync mesh & grid
            val rev = NativeVoxelEngine.getRevision()
            if (meshCheckNeeded || rev != lastBuiltRevision) {
                meshCheckNeeded = false
                lastBuiltRevision = rev
                val verts = NativeVoxelEngine.getGreedyMesh()
                voxelVertexCount = verts.size / 14
                if (voxelVertexCount > 0) {
                    uploadFloatBuffer(voxelVbo, verts)
                }
                val info = NativeVoxelEngine.getModelInfo()
                modelSx = info.sizeX
                modelSy = info.sizeY
                modelSz = info.sizeZ
                val dims = Triple(info.sizeX, info.sizeY, info.sizeZ)
                if (dims != lastGridDims) {
                    lastGridDims = dims
                    rebuildGridVbo(info.sizeX, info.sizeY, info.sizeZ)
                }
            }

            // 2. Compute camera matrices
            val yawR = Math.toRadians(yawDeg.toDouble())
            val pitchR = Math.toRadians(pitchDeg.toDouble())
            val cosP = cos(pitchR).toFloat()
            val camX = targetX + distance * cosP * sin(yawR).toFloat()
            val camY = targetY + distance * sin(pitchR).toFloat()
            val camZ = targetZ + distance * cosP * cos(yawR).toFloat()

            Matrix.setLookAtM(viewMatrix, 0, camX, camY, camZ, targetX, targetY, targetZ, 0f, 1f, 0f)
            Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)
            synchronized(this) {
                Matrix.invertM(invVpMatrix, 0, vpMatrix, 0)
            }

            // Sun parameters per TimeOfDay
            val sunDir: FloatArray
            val sunColor: FloatArray
            val skyTop: FloatArray
            val skyHorizon: FloatArray
            val ambientStrength: Float
            when (c.timeOfDay) {
                TimeOfDay.DAY -> {
                    sunDir = floatArrayOf(0.55f, 0.78f, 0.38f)
                    sunColor = floatArrayOf(1.00f, 0.97f, 0.92f)
                    skyTop = floatArrayOf(0.11f, 0.18f, 0.30f)
                    skyHorizon = floatArrayOf(0.24f, 0.30f, 0.42f)
                    ambientStrength = 1.0f
                }
                TimeOfDay.SUNSET -> {
                    sunDir = floatArrayOf(0.75f, 0.36f, 0.52f)
                    sunColor = floatArrayOf(1.00f, 0.58f, 0.30f)
                    skyTop = floatArrayOf(0.10f, 0.09f, 0.20f)
                    skyHorizon = floatArrayOf(0.42f, 0.20f, 0.16f)
                    ambientStrength = 0.62f
                }
                TimeOfDay.NIGHT -> {
                    sunDir = floatArrayOf(-0.40f, 0.70f, -0.35f)
                    sunColor = floatArrayOf(0.26f, 0.36f, 0.58f)
                    skyTop = floatArrayOf(0.03f, 0.04f, 0.08f)
                    skyHorizon = floatArrayOf(0.06f, 0.08f, 0.14f)
                    ambientStrength = 0.15f
                }
            }

            // 3. Shadow Map Pass (only in SHADER_MOD)
            val useShaderMod = c.shaderPreset == ShaderPreset.SHADER_MOD
            val usePbr = c.shaderPreset != ShaderPreset.CLASSIC

            if (useShaderMod && voxelVertexCount > 0 && shadowFbo != 0) {
                renderShadowPass(sunDir)
            }

            // 4. Main Scene Pass (into sceneFbo for bloom if SHADER_MOD, else screen 0)
            val renderToOffscreen = useShaderMod && sceneFbo != 0
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, if (renderToOffscreen) sceneFbo else 0)
            GLES30.glViewport(0, 0, viewWidth, viewHeight)

            if (usePbr) {
                GLES30.glClearColor(skyHorizon[0], skyHorizon[1], skyHorizon[2], 1f)
                GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
                drawSkyGradient(skyTop, skyHorizon)
            } else {
                val bg = c.bgColorArgb
                GLES30.glClearColor(Color.red(bg) / 255f, Color.green(bg) / 255f, Color.blue(bg) / 255f, 1f)
                GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
            }

            // Floor grid & bounding box
            if (c.showGrid && gridVertexCount > 0) {
                GLES30.glUseProgram(lineProgram)
                GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(lineProgram, "uMvp"), 1, false, vpMatrix, 0)
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gridVbo)
                val stride = 6 * 4
                GLES30.glEnableVertexAttribArray(0)
                GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
                GLES30.glEnableVertexAttribArray(1)
                GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)
                GLES30.glDrawArrays(GLES30.GL_LINES, 0, gridVertexCount)
                GLES30.glDisableVertexAttribArray(0)
                GLES30.glDisableVertexAttribArray(1)
            }

            // Voxel Mesh
            if (voxelVertexCount > 0) {
                GLES30.glUseProgram(voxelProgram)
                GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(voxelProgram, "uMvp"), 1, false, vpMatrix, 0)
                GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(voxelProgram, "uLightVp"), 1, false, lightVpMatrix, 0)
                GLES30.glUniform3f(GLES30.glGetUniformLocation(voxelProgram, "uCamPos"), camX, camY, camZ)
                GLES30.glUniform3fv(GLES30.glGetUniformLocation(voxelProgram, "uSunDir"), 1, sunDir, 0)
                GLES30.glUniform3fv(GLES30.glGetUniformLocation(voxelProgram, "uSunColor"), 1, sunColor, 0)
                GLES30.glUniform3fv(GLES30.glGetUniformLocation(voxelProgram, "uSkyTop"), 1, skyTop, 0)
                GLES30.glUniform3fv(GLES30.glGetUniformLocation(voxelProgram, "uSkyHorizon"), 1, skyHorizon, 0)
                GLES30.glUniform1f(GLES30.glGetUniformLocation(voxelProgram, "uAmbientMul"), ambientStrength)
                GLES30.glUniform1f(GLES30.glGetUniformLocation(voxelProgram, "uUseAo"), if (c.showAo) 1f else 0f)
                GLES30.glUniform1f(GLES30.glGetUniformLocation(voxelProgram, "uUseGrid"), if (c.showGrid) 1f else 0f)
                GLES30.glUniform1f(GLES30.glGetUniformLocation(voxelProgram, "uUsePbr"), if (usePbr) 1f else 0f)
                GLES30.glUniform1f(GLES30.glGetUniformLocation(voxelProgram, "uUseShadows"), if (useShaderMod) 1f else 0f)

                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowTex)
                GLES30.glUniform1i(GLES30.glGetUniformLocation(voxelProgram, "uShadowMap"), 0)

                bindVoxelAttributes(voxelVbo)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, voxelVertexCount)
                unbindVoxelAttributes()
            }

            if (c.sliceCursorEnabled) {
                drawWireBox(
                    c.cursorX.toFloat(), c.cursorY.toFloat(), c.cursorZ.toFloat(),
                    c.cursorX + 1f, c.cursorY + 1f, c.cursorZ + 1f,
                    1f, 0.42f, 0.29f
                )
            }
            if (c.selectionActive) {
                drawWireBox(
                    c.selX0.toFloat(), c.selY0.toFloat(), c.selZ0.toFloat(),
                    c.selX1 + 1f, c.selY1 + 1f, c.selZ1 + 1f,
                    0.22f, 0.74f, 0.97f
                )
            }

            // 5. Bloom Post-Processing Pass (only in SHADER_MOD)
            if (renderToOffscreen) {
                runBloomComposite()
            }

            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        }

        private fun renderShadowPass(sunDir: FloatArray) {
            val len = kotlin.math.sqrt(sunDir[0] * sunDir[0] + sunDir[1] * sunDir[1] + sunDir[2] * sunDir[2]).coerceAtLeast(1e-4f)
            val lx = sunDir[0] / len; val ly = sunDir[1] / len; val lz = sunDir[2] / len
            val cx = modelSx * 0.5f; val cy = modelSy * 0.4f; val cz = modelSz * 0.5f
            val r = max(modelSx, max(modelSy, modelSz)).toFloat() * 0.95f

            Matrix.setLookAtM(lightViewMatrix, 0, cx + lx * 120f, cy + ly * 120f, cz + lz * 120f, cx, cy, cz, 0f, 1f, 0f)
            Matrix.orthoM(lightProjMatrix, 0, -r, r, -r, r, 10f, 260f)
            Matrix.multiplyMM(lightVpMatrix, 0, lightProjMatrix, 0, lightViewMatrix, 0)

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
            GLES30.glViewport(0, 0, SHADOW_SIZE, SHADOW_SIZE)
            GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
            GLES30.glColorMask(false, false, false, false)

            GLES30.glUseProgram(shadowProgram)
            GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(shadowProgram, "uLightVp"), 1, false, lightVpMatrix, 0)

            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, voxelVbo)
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 14 * 4, 0)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, voxelVertexCount)
            GLES30.glDisableVertexAttribArray(0)

            GLES30.glColorMask(true, true, true, true)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        }

        private fun drawSkyGradient(skyTop: FloatArray, skyHorizon: FloatArray) {
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glDepthMask(false)
            GLES30.glUseProgram(skyProgram)
            GLES30.glUniform3fv(GLES30.glGetUniformLocation(skyProgram, "uSkyTop"), 1, skyTop, 0)
            GLES30.glUniform3fv(GLES30.glGetUniformLocation(skyProgram, "uSkyHorizon"), 1, skyHorizon, 0)
            drawFullscreenQuad()
            GLES30.glDepthMask(true)
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        }

        private fun runBloomComposite() {
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)

            // 1. Bright extract -> bloomFboA
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboA)
            GLES30.glViewport(0, 0, bloomW, bloomH)
            GLES30.glUseProgram(brightProgram)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneColorTex)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(brightProgram, "uScene"), 0)
            drawFullscreenQuad()

            // 2. Horizontal blur -> bloomFboB
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboB)
            GLES30.glUseProgram(blurProgram)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloomTexA)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(blurProgram, "uTex"), 0)
            GLES30.glUniform2f(GLES30.glGetUniformLocation(blurProgram, "uDir"), 1.3f / bloomW, 0f)
            drawFullscreenQuad()

            // 3. Vertical blur -> bloomFboA
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, bloomFboA)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloomTexB)
            GLES30.glUniform2f(GLES30.glGetUniformLocation(blurProgram, "uDir"), 0f, 1.3f / bloomH)
            drawFullscreenQuad()

            // 4. Composite -> default screen FBO 0
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, viewWidth, viewHeight)
            GLES30.glUseProgram(compositeProgram)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneColorTex)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(compositeProgram, "uScene"), 0)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloomTexA)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(compositeProgram, "uBloom"), 1)
            drawFullscreenQuad()

            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        }

        private fun drawFullscreenQuad() {
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 2 * 4, 0)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
            GLES30.glDisableVertexAttribArray(0)
        }

        private fun bindVoxelAttributes(vbo: Int) {
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
            val stride = 14 * 4
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
            GLES30.glEnableVertexAttribArray(1)
            GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)
            GLES30.glEnableVertexAttribArray(2)
            GLES30.glVertexAttribPointer(2, 3, GLES30.GL_FLOAT, false, stride, 6 * 4)
            GLES30.glEnableVertexAttribArray(3)
            GLES30.glVertexAttribPointer(3, 1, GLES30.GL_FLOAT, false, stride, 9 * 4)
            GLES30.glEnableVertexAttribArray(4)
            GLES30.glVertexAttribPointer(4, 3, GLES30.GL_FLOAT, false, stride, 10 * 4)
            GLES30.glEnableVertexAttribArray(5)
            GLES30.glVertexAttribPointer(5, 1, GLES30.GL_FLOAT, false, stride, 13 * 4)
        }

        private fun unbindVoxelAttributes() {
            for (i in 0..5) GLES30.glDisableVertexAttribArray(i)
        }

        private fun initShadowFbo() {
            val fbos = IntArray(1)
            val texs = IntArray(1)
            GLES30.glGenFramebuffers(1, fbos, 0)
            GLES30.glGenTextures(1, texs, 0)
            shadowFbo = fbos[0]
            shadowTex = texs[0]

            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowTex)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_DEPTH_COMPONENT24,
                SHADOW_SIZE, SHADOW_SIZE, 0,
                GLES30.GL_DEPTH_COMPONENT, GLES30.GL_UNSIGNED_INT, null
            )
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_TEXTURE_2D, shadowTex, 0)
            GLES30.glDrawBuffers(1, intArrayOf(GLES30.GL_NONE), 0)
            GLES30.glReadBuffer(GLES30.GL_NONE)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        }

        private fun initPostFbos(w: Int, h: Int) {
            if (sceneFbo != 0) {
                GLES30.glDeleteFramebuffers(3, intArrayOf(sceneFbo, bloomFboA, bloomFboB), 0)
                GLES30.glDeleteTextures(3, intArrayOf(sceneColorTex, bloomTexA, bloomTexB), 0)
                GLES30.glDeleteRenderbuffers(1, intArrayOf(sceneDepthRbo), 0)
            }
            val fbos = IntArray(3)
            val texs = IntArray(3)
            val rbos = IntArray(1)
            GLES30.glGenFramebuffers(3, fbos, 0)
            GLES30.glGenTextures(3, texs, 0)
            GLES30.glGenRenderbuffers(1, rbos, 0)

            sceneFbo = fbos[0]; bloomFboA = fbos[1]; bloomFboB = fbos[2]
            sceneColorTex = texs[0]; bloomTexA = texs[1]; bloomTexB = texs[2]
            sceneDepthRbo = rbos[0]

            // Scene FBO
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneColorTex)
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

            GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, sceneDepthRbo)
            GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT24, w, h)

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, sceneFbo)
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, sceneColorTex, 0)
            GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, sceneDepthRbo)

            // Quarter-res bloom FBOs
            bloomW = (w / 4).coerceAtLeast(64)
            bloomH = (h / 4).coerceAtLeast(64)
            for (pair in listOf(bloomFboA to bloomTexA, bloomFboB to bloomTexB)) {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, pair.second)
                GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, bloomW, bloomH, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, pair.first)
                GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, pair.second, 0)
            }
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        }

        private fun drawWireBox(
            bx0: Float, by0: Float, bz0: Float,
            bx1: Float, by1: Float, bz1: Float,
            r: Float, g: Float, b: Float
        ) {
            val pad = 0.04f
            val x0 = bx0 - pad; val y0 = by0 - pad; val z0 = bz0 - pad
            val x1 = bx1 + pad; val y1 = by1 + pad; val z1 = bz1 + pad
            val lines = floatArrayOf(
                x0,y0,z0, r,g,b, x1,y0,z0, r,g,b,
                x1,y0,z0, r,g,b, x1,y0,z1, r,g,b,
                x1,y0,z1, r,g,b, x0,y0,z1, r,g,b,
                x0,y0,z1, r,g,b, x0,y0,z0, r,g,b,

                x0,y1,z0, r,g,b, x1,y1,z0, r,g,b,
                x1,y1,z0, r,g,b, x1,y1,z1, r,g,b,
                x1,y1,z1, r,g,b, x0,y1,z1, r,g,b,
                x0,y1,z1, r,g,b, x0,y1,z0, r,g,b,

                x0,y0,z0, r,g,b, x0,y1,z0, r,g,b,
                x1,y0,z0, r,g,b, x1,y1,z0, r,g,b,
                x1,y0,z1, r,g,b, x1,y1,z1, r,g,b,
                x0,y0,z1, r,g,b, x0,y1,z1, r,g,b
            )
            uploadFloatBuffer(cursorVbo, lines)
            GLES30.glUseProgram(lineProgram)
            GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(lineProgram, "uMvp"), 1, false, vpMatrix, 0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, cursorVbo)
            val stride = 6 * 4
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
            GLES30.glEnableVertexAttribArray(1)
            GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)
            GLES30.glDrawArrays(GLES30.GL_LINES, 0, 24)
            GLES30.glDisableVertexAttribArray(0)
            GLES30.glDisableVertexAttribArray(1)
        }

        private fun rebuildGridVbo(sx: Int, sy: Int, sz: Int) {
            val pts = ArrayList<Float>((sx + sz + 24) * 12)
            fun addLine(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, r: Float, g: Float, b: Float) {
                pts.add(x0); pts.add(y0); pts.add(z0); pts.add(r); pts.add(g); pts.add(b)
                pts.add(x1); pts.add(y1); pts.add(z1); pts.add(r); pts.add(g); pts.add(b)
            }

            for (x in 0..sx) {
                val major = (x % 8 == 0)
                val c = if (major) 0.34f else 0.22f
                addLine(x.toFloat(), 0f, 0f, x.toFloat(), 0f, sz.toFloat(), c, c + 0.02f, c + 0.05f)
            }
            for (z in 0..sz) {
                val major = (z % 8 == 0)
                val c = if (major) 0.34f else 0.22f
                addLine(0f, 0f, z.toFloat(), sx.toFloat(), 0f, z.toFloat(), c, c + 0.02f, c + 0.05f)
            }

            val bx = sx.toFloat(); val by = sy.toFloat(); val bz = sz.toFloat()
            val br = 0.28f; val bg = 0.32f; val bb = 0.40f
            addLine(0f, by, 0f, bx, by, 0f, br, bg, bb)
            addLine(bx, by, 0f, bx, by, bz, br, bg, bb)
            addLine(bx, by, bz, 0f, by, bz, br, bg, bb)
            addLine(0f, by, bz, 0f, by, 0f, br, bg, bb)
            addLine(0f, 0f, 0f, 0f, by, 0f, br, bg, bb)
            addLine(bx, 0f, 0f, bx, by, 0f, br, bg, bb)
            addLine(bx, 0f, bz, bx, by, bz, br, bg, bb)
            addLine(0f, 0f, bz, 0f, by, bz, br, bg, bb)

            val axisLen = (max(sx, sz) * 0.25f).coerceIn(3f, 8f)
            addLine(0f, 0.02f, 0f, axisLen, 0.02f, 0f, 0.95f, 0.30f, 0.30f)
            addLine(0f, 0f, 0f, 0f, axisLen, 0f, 0.30f, 0.90f, 0.45f)
            addLine(0f, 0.02f, 0f, 0f, 0.02f, axisLen, 0.30f, 0.65f, 0.98f)

            val arr = pts.toFloatArray()
            gridVertexCount = arr.size / 6
            uploadFloatBuffer(gridVbo, arr)
        }

        private fun uploadFloatBuffer(vbo: Int, data: FloatArray) {
            val fb: FloatBuffer = ByteBuffer.allocateDirect(data.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .put(data)
            fb.position(0)
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, fb, GLES30.GL_DYNAMIC_DRAW)
        }

        private fun createProgram(vertSrc: String, fragSrc: String): Int {
            val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertSrc)
            val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragSrc)
            val prog = GLES30.glCreateProgram()
            GLES30.glAttachShader(prog, vs)
            GLES30.glAttachShader(prog, fs)
            GLES30.glLinkProgram(prog)
            GLES30.glDeleteShader(vs)
            GLES30.glDeleteShader(fs)
            return prog
        }

        private fun compileShader(type: Int, src: String): Int {
            val shader = GLES30.glCreateShader(type)
            GLES30.glShaderSource(shader, src)
            GLES30.glCompileShader(shader)
            return shader
        }

        companion object {
            private const val SHADOW_SIZE = 1024

            private const val VOXEL_VERT = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec3 aColor;
layout(location = 3) in float aAo;
layout(location = 4) in vec3 aEmit;
layout(location = 5) in float aMat;

uniform mat4 uMvp;
uniform mat4 uLightVp;

out vec3 vWorldPos;
out vec3 vNormal;
out vec3 vColor;
out float vAo;
out vec3 vEmit;
out float vMat;
out vec4 vLightSpacePos;

void main() {
    vWorldPos = aPos;
    vNormal = aNormal;
    vColor = aColor;
    vAo = aAo;
    vEmit = aEmit;
    vMat = aMat;
    vLightSpacePos = uLightVp * vec4(aPos, 1.0);
    gl_Position = uMvp * vec4(aPos, 1.0);
}
"""

            private const val VOXEL_FRAG = """#version 300 es
precision highp float;

in vec3 vWorldPos;
in vec3 vNormal;
in vec3 vColor;
in float vAo;
in vec3 vEmit;
in float vMat;
in vec4 vLightSpacePos;

uniform vec3 uCamPos;
uniform vec3 uSunDir;
uniform vec3 uSunColor;
uniform vec3 uSkyTop;
uniform vec3 uSkyHorizon;
uniform float uAmbientMul;
uniform float uUseAo;
uniform float uUseGrid;
uniform float uUsePbr;
uniform float uUseShadows;
uniform sampler2D uShadowMap;

out vec4 fragColor;

float computeShadow(vec4 lightPos, vec3 N, vec3 L) {
    vec3 proj = lightPos.xyz / lightPos.w;
    proj = proj * 0.5 + 0.5;
    if (proj.z > 1.0 || proj.x < 0.0 || proj.x > 1.0 || proj.y < 0.0 || proj.y > 1.0) return 1.0;
    float bias = max(0.0045 * (1.0 - max(dot(N, L), 0.0)), 0.0014);
    float texel = 1.0 / 1024.0;
    float lit = 0.0;
    for (int x = -1; x <= 1; ++x) {
        for (int y = -1; y <= 1; ++y) {
            float d = texture(uShadowMap, proj.xy + vec2(x, y) * texel).r;
            lit += (proj.z - bias <= d) ? 1.0 : 0.0;
        }
    }
    return lit / 9.0;
}

vec3 acesToneMap(vec3 x) {
    const float a = 2.51;
    const float b = 0.03;
    const float c = 2.43;
    const float d = 0.59;
    const float e = 0.14;
    return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
}

void main() {
    vec3 N = normalize(vNormal);
    vec3 L = normalize(uSunDir);
    vec3 V = normalize(uCamPos - vWorldPos);
    float ao = mix(1.0, vAo, uUseAo);

    vec3 col;
    if (vMat > 0.85) {
        // Self-lit emissive
        col = vColor * 0.35 + vEmit * 1.15;
        if (uUsePbr > 0.5) {
            col = pow(acesToneMap(col), vec3(1.0 / 2.2));
        }
    } else if (uUsePbr < 0.5) {
        // Classic mode
        float ndl = max(dot(N, L), 0.0);
        float hemi = 0.44 + 0.12 * (N.y * 0.5 + 0.5);
        float lit = (hemi + ndl * 0.56) * ao * uAmbientMul;
        col = vColor * lit;
        if (vMat > 0.40) {
            vec3 H = normalize(L + V);
            float spec = pow(max(dot(N, H), 0.0), 18.0) * 0.42 * uAmbientMul;
            col += mix(vec3(1.0), vColor, 0.5) * spec;
        }
        col += (vColor * 0.80 + vec3(0.20)) * vEmit;
    } else {
        // PBR / ShaderMod (linear space Cook-Torrance GGX + sky reflection + PCF shadow + ACES)
        vec3 albedo = pow(vColor, vec3(2.2));
        float metallic = (vMat > 0.40) ? 0.88 : 0.0;
        float roughness = (vMat > 0.40) ? 0.24 : 0.85;

        float shadow = (uUseShadows > 0.5) ? computeShadow(vLightSpacePos, N, L) : 1.0;
        float ndl = max(dot(N, L), 0.0);
        float ndv = max(dot(N, V), 0.001);
        vec3 H = normalize(L + V);
        float ndh = max(dot(N, H), 0.0);

        vec3 F0 = mix(vec3(0.04), albedo, metallic);
        vec3 F = F0 + (1.0 - F0) * pow(1.0 - max(dot(H, V), 0.0), 5.0);

        float a2 = roughness * roughness * roughness * roughness;
        float denom = (ndh * ndh * (a2 - 1.0) + 1.0);
        float D = a2 / max(3.14159 * denom * denom, 0.0001);
        float k = ((roughness + 1.0) * (roughness + 1.0)) / 8.0;
        float G = (ndv / (ndv * (1.0 - k) + k)) * (ndl / (ndl * (1.0 - k) + k));
        vec3 spec = (D * G * F) / max(4.0 * ndv * ndl, 0.001);

        vec3 kD = (1.0 - F) * (1.0 - metallic);
        vec3 direct = (kD * albedo / 3.14159 + spec) * uSunColor * ndl * shadow * 2.2 * uAmbientMul;

        // Hemisphere sky ambient + metal sky reflection
        vec3 skyEnv = mix(uSkyHorizon, uSkyTop, clamp(N.y * 0.5 + 0.5, 0.0, 1.0));
        vec3 R = reflect(-V, N);
        vec3 reflSky = mix(uSkyHorizon, uSkyTop, clamp(R.y * 0.5 + 0.5, 0.0, 1.0));
        vec3 fresnelEnv = F0 + (max(vec3(1.0 - roughness), F0) - F0) * pow(1.0 - ndv, 5.0);
        vec3 ambient = (kD * albedo * skyEnv * 1.45 + fresnelEnv * reflSky * (0.4 + metallic * 0.8)) * ao * max(uAmbientMul, 0.14);

        // Emissive BFS colored point-light bounce
        vec3 emitLinear = pow(max(vEmit, vec3(0.0)), vec3(1.5));
        vec3 bounce = (albedo * 0.85 + vec3(0.12)) * emitLinear * 1.35;

        col = direct + ambient + bounce;
        col = pow(acesToneMap(col), vec3(1.0 / 2.2));
    }

    if (uUseGrid > 0.5) {
        vec3 f = abs(fract(vWorldPos + 0.0005) - 0.5);
        vec3 edgeMask = (1.0 - abs(vNormal)) * step(0.465, f);
        float edge = max(edgeMask.x, max(edgeMask.y, edgeMask.z));
        col = mix(col, col * 0.72, edge * 0.50);
    }

    fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
"""

            private const val SHADOW_VERT = """#version 300 es
layout(location = 0) in vec3 aPos;
uniform mat4 uLightVp;
void main() {
    gl_Position = uLightVp * vec4(aPos, 1.0);
}
"""

            private const val SHADOW_FRAG = """#version 300 es
precision mediump float;
void main() { }
"""

            private const val QUAD_VERT = """#version 300 es
layout(location = 0) in vec2 aPos;
out vec2 vUv;
void main() {
    vUv = aPos * 0.5 + 0.5;
    gl_Position = vec4(aPos, 0.0, 1.0);
}
"""

            private const val SKY_FRAG = """#version 300 es
precision mediump float;
in vec2 vUv;
uniform vec3 uSkyTop;
uniform vec3 uSkyHorizon;
out vec4 fragColor;
void main() {
    float t = smoothstep(0.05, 0.95, vUv.y);
    fragColor = vec4(mix(uSkyHorizon, uSkyTop, t), 1.0);
}
"""

            private const val BRIGHT_FRAG = """#version 300 es
precision mediump float;
in vec2 vUv;
uniform sampler2D uScene;
out vec4 fragColor;
void main() {
    vec3 c = texture(uScene, vUv).rgb;
    float peak = max(c.r, max(c.g, c.b));
    float w = smoothstep(0.76, 0.98, peak);
    fragColor = vec4(c * w, 1.0);
}
"""

            private const val BLUR_FRAG = """#version 300 es
precision mediump float;
in vec2 vUv;
uniform sampler2D uTex;
uniform vec2 uDir;
out vec4 fragColor;
void main() {
    vec3 sum = texture(uTex, vUv).rgb * 0.227027;
    sum += texture(uTex, vUv + uDir * 1.3846).rgb * 0.316216;
    sum += texture(uTex, vUv - uDir * 1.3846).rgb * 0.316216;
    sum += texture(uTex, vUv + uDir * 3.2307).rgb * 0.070270;
    sum += texture(uTex, vUv - uDir * 3.2307).rgb * 0.070270;
    fragColor = vec4(sum, 1.0);
}
"""

            private const val COMPOSITE_FRAG = """#version 300 es
precision mediump float;
in vec2 vUv;
uniform sampler2D uScene;
uniform sampler2D uBloom;
out vec4 fragColor;
void main() {
    vec3 base = texture(uScene, vUv).rgb;
    vec3 glow = texture(uBloom, vUv).rgb;
    fragColor = vec4(clamp(base + glow * 0.62, 0.0, 1.0), 1.0);
}
"""

            private const val LINE_VERT = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aColor;
uniform mat4 uMvp;
out vec3 vColor;
void main() {
    vColor = aColor;
    gl_Position = uMvp * vec4(aPos, 1.0);
}
"""

            private const val LINE_FRAG = """#version 300 es
precision mediump float;
in vec3 vColor;
out vec4 fragColor;
void main() {
    fragColor = vec4(vColor, 1.0);
}
"""
        }
    }
}
