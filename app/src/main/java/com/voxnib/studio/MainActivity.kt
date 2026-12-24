package com.voxnib.studio

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.voxnib.studio.engine.NativeVoxelEngine
import com.voxnib.studio.mcp.McpBridgeService
import com.voxnib.studio.mcp.McpBridgeState
import com.voxnib.studio.storage.AutosaveManager
import com.voxnib.studio.storage.GlbExporter
import com.voxnib.studio.storage.TurntableGifExporter
import com.voxnib.studio.storage.VoxelStorageExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.voxnib.studio.ui.SplashOverlay
import com.voxnib.studio.ui.StudioColors
import com.voxnib.studio.ui.StudioScreen
import com.voxnib.studio.ui.StudioViewModel
import com.voxnib.studio.ui.VoxnibTheme
import com.voxnib.studio.viewport.VoxelSoftwareRenderer

class MainActivity : ComponentActivity() {

    private lateinit var vm: StudioViewModel
    private var pendingMcpPort = McpBridgeState.DEFAULT_PORT
    private var pendingMcpToken = ""

    private val openVoxLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val bytes = readUriBytes(uri)
            if (bytes != null && NativeVoxelEngine.readVoxBytes(bytes)) {
                vm.refreshState()
                vm.showStatus("Loaded .vox model")
            } else {
                vm.showStatus("Failed to parse .vox file")
            }
        }
    }

    private val saveVoxLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            writeUriBytes(uri, NativeVoxelEngine.writeVoxBytes())
            vm.showStatus("Saved .vox model")
        }
    }

    private var pendingMtlContent: String? = null
    private val exportObjLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            val exported = NativeVoxelEngine.exportObj("voxnib_model.mtl")
            writeUriBytes(uri, exported.obj.toByteArray(Charsets.UTF_8))
            pendingMtlContent = exported.mtl
            exportMtlLauncher.launch("voxnib_model.mtl")
        }
    }

    private val exportMtlLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val mtl = pendingMtlContent
        pendingMtlContent = null
        if (uri != null && mtl != null) {
            writeUriBytes(uri, mtl.toByteArray(Charsets.UTF_8))
            vm.showStatus("Exported .obj + .mtl")
        }
    }

    private val exportPngLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        if (uri != null) {
            val px = VoxelSoftwareRenderer.renderArgb(NativeVoxelEngine, width = 512, height = 512)
            val png = VoxelStorageExporter.encodePngBytes(px, 512, 512)
            writeUriBytes(uri, png)
            vm.showStatus("Exported 512×512 PNG render")
        }
    }

    private var pendingRenderedPngBytes: ByteArray? = null
    private val saveRenderedPngLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        val bytes = pendingRenderedPngBytes
        pendingRenderedPngBytes = null
        if (uri != null && bytes != null) {
            writeUriBytes(uri, bytes)
            vm.showStatus("Saved path-traced PNG")
        }
    }

    private var pendingTurntableGifBytes: ByteArray? = null
    private val saveTurntableGifLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("image/gif")
    ) { uri ->
        val bytes = pendingTurntableGifBytes
        pendingTurntableGifBytes = null
        if (uri != null && bytes != null) {
            writeUriBytes(uri, bytes)
            vm.showStatus("Saved path-traced turntable GIF (${bytes.size} bytes)")
        }
    }

    private val exportGlbLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("model/gltf-binary")
    ) { uri ->
        if (uri != null) {
            val glb = GlbExporter.exportGlb(NativeVoxelEngine)
            writeUriBytes(uri, glb)
            vm.showStatus("Exported .glb (${glb.size} bytes)")
        }
    }

    private val exportTurntableGifLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("image/gif")
    ) { uri ->
        if (uri != null) {
            vm.showStatus("Rendering 360° Turntable GIF…")
            lifecycleScope.launch {
                val gif = withContext(Dispatchers.Default) {
                    TurntableGifExporter.encodeTurntableGif(NativeVoxelEngine)
                }
                writeUriBytes(uri, gif)
                vm.showStatus("Exported Turntable GIF (${gif.size} bytes)")
            }
        }
    }

    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        McpBridgeService.start(this, pendingMcpPort, pendingMcpToken)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        hideSystemBars()

        StudioColors.loadSaved(this)
        AutosaveManager.loadActiveOrIgnore(this, NativeVoxelEngine)
        vm = StudioViewModel()

        setContent {
            VoxnibTheme {
                var showSplash by remember { mutableStateOf(true) }
                StudioScreen(
                    vm = vm,
                    onOpenVox = { openVoxLauncher.launch(arrayOf("*/*")) },
                    onSaveVox = { saveVoxLauncher.launch("model.vox") },
                    onExportObj = { exportObjLauncher.launch("voxnib_model.obj") },
                    onExportGlb = { exportGlbLauncher.launch("voxnib_model.glb") },
                    onExportPng = { exportPngLauncher.launch("voxnib_render.png") },
                    onSaveRenderedPng = { bytes ->
                        pendingRenderedPngBytes = bytes
                        saveRenderedPngLauncher.launch("voxnib_cycles.png")
                    },
                    onSaveTurntableGif = { bytes ->
                        pendingTurntableGifBytes = bytes
                        saveTurntableGifLauncher.launch("voxnib_turntable_cycles.gif")
                    },
                    onExportTurntableGif = { exportTurntableGifLauncher.launch("voxnib_turntable.gif") },
                    onStartMcp = { port, token -> startMcpBridge(port, token) },
                    onStopMcp = { McpBridgeService.stop(this) }
                )
                if (showSplash) {
                    SplashOverlay(onFinished = { showSplash = false })
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        AutosaveManager.saveCurrentProject(this, NativeVoxelEngine)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        // Android 11 (API 30) can paint an opaque scrim/bar over edge-to-edge top chrome when
        // statusBarColor is opaque or contrast enforcement stays enabled.
        @Suppress("DEPRECATION")
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun startMcpBridge(port: Int, token: String) {
        pendingMcpPort = port
        pendingMcpToken = token
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            McpBridgeService.start(this, port, token)
        }
    }

    private fun readUriBytes(uri: Uri): ByteArray? = try {
        contentResolver.openInputStream(uri)?.use { it.readBytes() }
    } catch (_: Exception) {
        null
    }

    private fun writeUriBytes(uri: Uri, bytes: ByteArray) {
        try {
            contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
        } catch (_: Exception) {
        }
    }
}
