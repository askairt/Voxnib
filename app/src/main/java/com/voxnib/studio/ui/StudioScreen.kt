package com.voxnib.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.ViewSidebar
import androidx.compose.material.icons.filled.AddBox
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.FormatColorFill
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.voxnib.studio.ai.AiChatViewModel
import com.voxnib.studio.viewport.CameraBridge
import com.voxnib.studio.viewport.CameraPreset
import com.voxnib.studio.viewport.VoxelCanvasView
import com.voxnib.studio.viewport.VoxelTool

@Composable
fun StudioScreen(
    vm: StudioViewModel,
    onOpenVox: () -> Unit,
    onSaveVox: () -> Unit,
    onExportObj: () -> Unit,
    onExportGlb: () -> Unit,
    onExportPng: () -> Unit,
    onSaveRenderedPng: (ByteArray) -> Unit,
    onSaveTurntableGif: (ByteArray) -> Unit,
    onExportTurntableGif: () -> Unit,
    onStartMcp: (Int, String) -> Unit,
    onStopMcp: () -> Unit
) {
    var canvasViewRef by remember { mutableStateOf<VoxelCanvasView?>(null) }
    var showTimelineSheet by remember { mutableStateOf(false) }
    var showMcpSheet by remember { mutableStateOf(false) }
    var showAiChatSheet by remember { mutableStateOf(false) }
    val appContext = LocalContext.current
    val aiChatVm = remember { AiChatViewModel() }
    var showColorPickerSheet by remember { mutableStateOf(false) }
    var showProjectsSheet by remember { mutableStateOf(false) }
    var showStampsSheet by remember { mutableStateOf(false) }
    var showRenderStudioSheet by remember { mutableStateOf(false) }
    var showThemeSheet by remember { mutableStateOf(false) }
    var showMenuSheet by remember { mutableStateOf(false) }
    var showNewDialog by remember { mutableStateOf(false) }
    var showResizeDialog by remember { mutableStateOf(false) }
    var showDockedPanel by remember { mutableStateOf(true) }
    var presetIdx by remember { mutableIntStateOf(0) }

    val effectiveWidthDp = LocalConfiguration.current.screenWidthDp / StudioColors.uiScale
    val isWideWorkspace = effectiveWidthDp >= 600f
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(StudioColors.current) {
        vm.syncThemeBg(StudioColors.current.bg.toArgb())
    }

    LaunchedEffect(Unit) {
        aiChatVm.initialize(appContext)
    }

    LaunchedEffect(vm.statusMessage) {
        val msg = vm.statusMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            vm.clearStatus()
        }
    }

    LaunchedEffect(vm.viewportConfig, vm.modelInfo, vm.revision) {
        canvasViewRef?.config = vm.viewportConfig
        canvasViewRef?.requestSyncAndRender()
    }

    LaunchedEffect(vm.modelInfo.sizeX, vm.modelInfo.sizeY, vm.modelInfo.sizeZ) {
        canvasViewRef?.fitCamera(vm.modelInfo.sizeX, vm.modelInfo.sizeY, vm.modelInfo.sizeZ)
    }

    LaunchedEffect(vm.pendingCameraPreset) {
        val p = vm.pendingCameraPreset?.first ?: return@LaunchedEffect
        canvasViewRef?.applyCameraPreset(p, vm.modelInfo.sizeX, vm.modelInfo.sizeY, vm.modelInfo.sizeZ)
    }

    // Expose the live viewport camera to the MCP bridge for the whole lifetime of the screen.
    DisposableEffect(Unit) {
        CameraBridge.handler = object : CameraBridge.Handler {
            override fun applyPreset(name: String): Boolean {
                val preset = CameraPreset.entries.firstOrNull {
                    it.name.equals(name, ignoreCase = true)
                }
                return if (preset != null) {
                    vm.requestCameraPreset(preset)
                    canvasViewRef?.applyCameraPreset(
                        preset, vm.modelInfo.sizeX, vm.modelInfo.sizeY, vm.modelInfo.sizeZ
                    )
                    true
                } else false
            }

            override fun currentPose(): FloatArray? = canvasViewRef?.getCameraPose()

            override fun saveBookmark(pose: FloatArray) = vm.saveCameraBookmark(pose)

            override fun savedBookmark(): FloatArray? = vm.cameraBookmark

            override fun recallBookmark(): Boolean {
                val pose = vm.cameraBookmark ?: return false
                canvasViewRef?.applyCameraPose(pose)
                return true
            }
        }
        onDispose { CameraBridge.handler = null }
    }

    Surface(
        color = StudioColors.Bg,
        contentColor = StudioColors.TextPrimary,
        modifier = Modifier.fillMaxSize()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .displayCutoutPadding()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // 1. Top Studio Bar
                TopStudioBar(
                    vm = vm,
                    isWideWorkspace = isWideWorkspace,
                    showDockedPanel = showDockedPanel,
                    onToggleDockedPanel = { showDockedPanel = !showDockedPanel },
                    onFitCamera = {
                        canvasViewRef?.fitCamera(vm.modelInfo.sizeX, vm.modelInfo.sizeY, vm.modelInfo.sizeZ)
                    },
                    onCyclePreset = {
                        val presets = CameraPreset.entries
                        presetIdx = (presetIdx + 1) % presets.size
                        vm.requestCameraPreset(presets[presetIdx])
                    },
                    onOpenMcp = { showMcpSheet = true },
                    onOpenAiChat = { showAiChatSheet = true },
                    onOpenMenu = { showMenuSheet = true }
                )

                // 2. Modifier Strip
                ModifierStrip(vm = vm)

                // 2b. Optional Pinned Frame Strip
                if (vm.showTopFrameStrip) {
                    PinnedFrameStrip(vm = vm)
                }

                // 3. Center 3D OpenGL ES 3.0 Viewport + Docked Side Panel
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        AndroidView(
                            factory = { ctx ->
                                VoxelCanvasView(
                                    context = ctx,
                                    onVoxelAction = { hit -> vm.handleViewportHit(hit) },
                                    onUndoGesture = { vm.undo() },
                                    onRedoGesture = { vm.redo() }
                                ).also {
                                    canvasViewRef = it
                                    it.config = vm.viewportConfig
                                    it.fitCamera(vm.modelInfo.sizeX, vm.modelInfo.sizeY, vm.modelInfo.sizeZ)
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )

                        // Floating model stats pill (top-left)
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(8.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(StudioColors.Panel.copy(alpha = 0.82f))
                                .border(1.dp, StudioColors.Border, RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            val info = vm.modelInfo
                            Text(
                                "${info.sizeX}×${info.sizeY}×${info.sizeZ} · ${info.nonEmptyVoxels} vox",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                color = StudioColors.TextMuted
                            )
                        }

                        // Floating Selection Action Bar
                        if (vm.selection.active && !vm.viewportConfig.sliceCursorEnabled) {
                            SelectionActionBar(
                                vm = vm,
                                onSaveStamp = { showStampsSheet = true },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(10.dp)
                            )
                        }

                        // Bitnib-Style Two-Hand 3D Smart-Cursor Overlay HUD
                        if (vm.viewportConfig.sliceCursorEnabled) {
                            SliceCursorHud(
                                vm = vm,
                                getYawDeg = { canvasViewRef?.getCameraYawDeg() ?: 35f },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 10.dp)
                            )
                        }
                    }

                    if (isWideWorkspace && showDockedPanel) {
                        DockedSidePanel(
                            vm = vm,
                            onOpenColorPicker = { showColorPickerSheet = true },
                            onOpenTimeline = { showTimelineSheet = true }
                        )
                    }
                }

                // 4. Bottom Dock (Tool Strip + Palette Swatches)
                BottomStudioDock(
                    vm = vm,
                    hidePaletteRow = isWideWorkspace && showDockedPanel,
                    onOpenColorPicker = { showColorPickerSheet = true },
                    onOpenTimeline = { showTimelineSheet = true }
                )
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 104.dp)
            ) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = StudioColors.PanelElevated,
                    contentColor = StudioColors.TextPrimary
                )
            }
        }
    }

    if (showColorPickerSheet) {
        ColorPickerSheet(vm = vm, onDismiss = { showColorPickerSheet = false })
    }
    if (showTimelineSheet) {
        TimelineLayersSheet(vm = vm, onDismiss = { showTimelineSheet = false })
    }
    if (showMcpSheet) {
        McpBridgeSheet(
            vm = vm,
            onRequestStartBridge = onStartMcp,
            onStopBridge = onStopMcp,
            onOpenAiChat = {
                showMcpSheet = false
                showAiChatSheet = true
            },
            onDismiss = { showMcpSheet = false }
        )
    }
    if (showAiChatSheet) {
        AiChatSheet(
            chatVm = aiChatVm,
            onDismiss = { showAiChatSheet = false }
        )
    }
    if (showProjectsSheet) {
        ProjectsSheet(vm = vm, onDismiss = { showProjectsSheet = false })
    }
    if (showStampsSheet) {
        StampsSheet(vm = vm, onDismiss = { showStampsSheet = false })
    }
    if (showRenderStudioSheet) {
        val pose = canvasViewRef?.getCameraPose() ?: floatArrayOf(40f, 32f, 48f, 16f, 14f, 16f)
        RenderStudioSheet(
            vm = vm,
            cameraPose = pose,
            onSavePngBytes = onSaveRenderedPng,
            onSaveTurntableGif = onSaveTurntableGif,
            onDismiss = { showRenderStudioSheet = false }
        )
    }
    if (showThemeSheet) {
        ThemePickerSheet(
            onThemeChanged = { theme -> vm.syncThemeBg(theme.bg.toArgb()) },
            onDismiss = { showThemeSheet = false }
        )
    }
    if (showMenuSheet) {
        StudioMenuSheet(
            vm = vm,
            onOpenProjects = { showProjectsSheet = true },
            onOpenStamps = { showStampsSheet = true },
            onNewModel = { showNewDialog = true },
            onResizeModel = { showResizeDialog = true },
            onOpenVox = onOpenVox,
            onSaveVox = onSaveVox,
            onExportObj = onExportObj,
            onExportGlb = onExportGlb,
            onExportPng = onExportPng,
            onOpenRenderStudio = { showRenderStudioSheet = true },
            onExportTurntableGif = onExportTurntableGif,
            onOpenThemes = { showThemeSheet = true },
            onOpenAiChat = { showAiChatSheet = true },
            onOpenMcp = { showMcpSheet = true },
            onDismiss = { showMenuSheet = false }
        )
    }
    if (showNewDialog) {
        VolumeDimsDialog(
            title = "New Voxel Model",
            confirmLabel = "Create",
            initX = 32, initY = 32, initZ = 32,
            onConfirm = { x, y, z -> vm.newModel(x, y, z); showNewDialog = false },
            onDismiss = { showNewDialog = false }
        )
    }
    if (showResizeDialog) {
        val info = vm.modelInfo
        VolumeDimsDialog(
            title = "Resize Volume",
            confirmLabel = "Resize",
            initX = info.sizeX, initY = info.sizeY, initZ = info.sizeZ,
            onConfirm = { x, y, z -> vm.resizeModel(x, y, z); showResizeDialog = false },
            onDismiss = { showResizeDialog = false }
        )
    }
}

@Composable
private fun TopStudioBar(
    vm: StudioViewModel,
    isWideWorkspace: Boolean,
    showDockedPanel: Boolean,
    onToggleDockedPanel: () -> Unit,
    onFitCamera: () -> Unit,
    onCyclePreset: () -> Unit,
    onOpenMcp: () -> Unit,
    onOpenAiChat: () -> Unit,
    onOpenMenu: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .background(StudioColors.Panel)
            .border(1.dp, StudioColors.Border)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Icon(
                Icons.Default.ViewInAr,
                contentDescription = "Voxnib",
                tint = StudioColors.AccentPrimary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text("Voxnib", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)

            IconButton(onClick = { vm.undo() }, enabled = vm.modelInfo.canUndo, modifier = Modifier.size(34.dp)) {
                Icon(
                    Icons.AutoMirrored.Filled.Undo, "Undo",
                    tint = if (vm.modelInfo.canUndo) StudioColors.TextPrimary else StudioColors.TextMuted.copy(alpha = 0.4f),
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(onClick = { vm.redo() }, enabled = vm.modelInfo.canRedo, modifier = Modifier.size(34.dp)) {
                Icon(
                    Icons.AutoMirrored.Filled.Redo, "Redo",
                    tint = if (vm.modelInfo.canRedo) StudioColors.TextPrimary else StudioColors.TextMuted.copy(alpha = 0.4f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            IconButton(onClick = onFitCamera, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.FitScreen, "Fit Camera", tint = StudioColors.TextPrimary, modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onCyclePreset, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.CenterFocusStrong, "Camera Preset", tint = StudioColors.TextPrimary, modifier = Modifier.size(18.dp))
            }

            // In-App AI Chat sparkle button
            IconButton(onClick = onOpenAiChat, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Default.AutoAwesome,
                    contentDescription = "AI Chat",
                    tint = StudioColors.AccentPrimary,
                    modifier = Modifier.size(18.dp)
                )
            }

            // MCP pill
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (vm.mcpState.running) StudioColors.StatusOk.copy(alpha = 0.16f) else StudioColors.PanelElevated)
                    .border(
                        1.dp,
                        if (vm.mcpState.running) StudioColors.StatusOk else StudioColors.Border,
                        RoundedCornerShape(8.dp)
                    )
                    .clickable(onClick = onOpenMcp)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (vm.mcpState.running) StudioColors.StatusOk else StudioColors.TextMuted)
                )
                Text(
                    "MCP",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (vm.mcpState.running) StudioColors.StatusOk else StudioColors.TextPrimary
                )
            }

            if (isWideWorkspace) {
                IconButton(onClick = onToggleDockedPanel, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.AutoMirrored.Filled.ViewSidebar, "Dock Panel",
                        tint = if (showDockedPanel) StudioColors.AccentMcp else StudioColors.TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            IconButton(onClick = onOpenMenu, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.MoreVert, "Menu", tint = StudioColors.TextPrimary, modifier = Modifier.size(19.dp))
            }
        }
    }
}

@Composable
private fun ModifierStrip(vm: StudioViewModel) {
    val cfg = vm.viewportConfig
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(StudioColors.Bg)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        QuickTogglePill(cfg.shaderPreset.label, cfg.shaderPreset != com.voxnib.studio.viewport.ShaderPreset.CLASSIC) {
            vm.cycleShaderPreset()
        }
        QuickTogglePill(cfg.timeOfDay.label, cfg.timeOfDay != com.voxnib.studio.viewport.TimeOfDay.DAY) {
            vm.cycleTimeOfDay()
        }
        QuickTogglePill("SymX", vm.mirrorX) { vm.toggleMirrorX() }
        QuickTogglePill("SymY", vm.mirrorY) { vm.toggleMirrorY() }
        QuickTogglePill("SymZ", vm.mirrorZ) { vm.toggleMirrorZ() }
        QuickTogglePill("Grid", cfg.showGrid) { vm.toggleGrid() }
        QuickTogglePill("AO", cfg.showAo) { vm.toggleAo() }
        QuickTogglePill("Cursor3D", cfg.sliceCursorEnabled) { vm.toggleSliceCursor() }
        QuickTogglePill("Frames", vm.showTopFrameStrip) { vm.toggleTopFrameStrip() }
    }
}

@Composable
private fun PinnedFrameStrip(vm: StudioViewModel) {
    val info = vm.modelInfo
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier
            .fillMaxWidth()
            .background(StudioColors.Panel)
            .border(1.dp, StudioColors.Border)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.weight(1f)
        ) {
            items(info.frames, key = { it.index }) { f ->
                val active = f.index == info.activeFrameIndex
                QuickTogglePill("F${f.index + 1}", active) { vm.setActiveFrame(f.index) }
            }
        }
        QuickTogglePill("+", false) { vm.addFrame(duplicate = false) }
        QuickTogglePill("Dup", false) { vm.addFrame(duplicate = true) }
        IconButton(onClick = { vm.togglePlayback() }, modifier = Modifier.size(28.dp)) {
            Icon(
                if (vm.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                "Play",
                tint = StudioColors.AccentMcp,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun SliceCursorHud(
    vm: StudioViewModel,
    getYawDeg: () -> Float,
    modifier: Modifier = Modifier
) {
    val cfg = vm.viewportConfig
    val actionPad: @Composable () -> Unit = {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(StudioColors.Panel.copy(alpha = 0.90f))
                .border(1.dp, StudioColors.Border, RoundedCornerShape(12.dp))
                .padding(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    "X:${cfg.cursorX} Y:${cfg.cursorY} Z:${cfg.cursorZ}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = StudioColors.AccentMcp
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(22.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(StudioColors.PanelElevated)
                        .border(1.dp, StudioColors.Border, RoundedCornerShape(6.dp))
                        .clickable { vm.toggleCursorActionSide() }
                ) {
                    Icon(Icons.Default.SwapHoriz, "Swap Sides", tint = StudioColors.TextMuted, modifier = Modifier.size(14.dp))
                }
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .width(92.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(StudioColors.AccentPrimary)
                    .clickable { vm.cursorAttach() }
                    .padding(vertical = 10.dp)
            ) {
                Text("PLACE", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .width(92.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(StudioColors.PanelElevated)
                    .border(1.dp, StudioColors.StatusErr, RoundedCornerShape(8.dp))
                    .clickable { vm.cursorErase() }
                    .padding(vertical = 8.dp)
            ) {
                Text("ERASE", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = StudioColors.StatusErr)
            }
        }
    }

    val dpadCluster: @Composable () -> Unit = {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(StudioColors.Panel.copy(alpha = 0.90f))
                .border(1.dp, StudioColors.Border, RoundedCornerShape(12.dp))
                .padding(8.dp)
        ) {
            // Camera-relative 4-way floor D-pad (X/Z)
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                DpadArrowButton(Icons.Default.KeyboardArrowUp, "Forward") {
                    vm.moveCursorCameraRelative(0, 1, getYawDeg())
                }
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                    DpadArrowButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Left") {
                        vm.moveCursorCameraRelative(-1, 0, getYawDeg())
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(StudioColors.Bg)
                            .border(1.dp, StudioColors.Border, RoundedCornerShape(7.dp))
                    ) {
                        Text("XZ", fontFamily = FontFamily.Monospace, fontSize = 9.sp, color = StudioColors.TextMuted)
                    }
                    DpadArrowButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Right") {
                        vm.moveCursorCameraRelative(1, 0, getYawDeg())
                    }
                }
                DpadArrowButton(Icons.Default.KeyboardArrowDown, "Back") {
                    vm.moveCursorCameraRelative(0, -1, getYawDeg())
                }
            }

            // Slim vertical Y+ / Y- height rocker
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .width(34.dp)
                        .height(42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(StudioColors.PanelElevated)
                        .border(1.dp, StudioColors.AccentMcp.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                        .clickable { vm.moveCursor(0, 1, 0) }
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.KeyboardArrowUp, "Y+", tint = StudioColors.AccentMcp, modifier = Modifier.size(16.dp))
                        Text("Y+", fontFamily = FontFamily.Monospace, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = StudioColors.AccentMcp)
                    }
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .width(34.dp)
                        .height(42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(StudioColors.PanelElevated)
                        .border(1.dp, StudioColors.AccentMcp.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                        .clickable { vm.moveCursor(0, -1, 0) }
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Y-", fontFamily = FontFamily.Monospace, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = StudioColors.AccentMcp)
                        Icon(Icons.Default.KeyboardArrowDown, "Y-", tint = StudioColors.AccentMcp, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }

    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
        modifier = modifier
    ) {
        if (vm.cursorActionOnLeft) {
            actionPad()
            dpadCluster()
        } else {
            dpadCluster()
            actionPad()
        }
    }
}

@Composable
private fun DpadArrowButton(
    icon: ImageVector,
    desc: String,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(32.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(StudioColors.PanelElevated)
            .border(1.dp, StudioColors.Border, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        Icon(icon, contentDescription = desc, tint = StudioColors.TextPrimary, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun BottomStudioDock(
    vm: StudioViewModel,
    hidePaletteRow: Boolean,
    onOpenColorPicker: () -> Unit,
    onOpenTimeline: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(StudioColors.Panel)
            .border(1.dp, StudioColors.Border)
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        if (!hidePaletteRow) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
            ) {
                val activeArgb = vm.palette.getOrElse(vm.activeColorIndex) { 0xFFFF6B4A.toInt() }
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(Color(activeArgb))
                        .border(2.dp, StudioColors.AccentPrimary, RoundedCornerShape(7.dp))
                        .clickable(onClick = onOpenColorPicker)
                )

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items((1..32).toList()) { idx ->
                        val c = vm.palette.getOrElse(idx) { 0xFF808080.toInt() }
                        val sel = idx == vm.activeColorIndex
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(Color(c))
                                .border(
                                    if (sel) 2.dp else 1.dp,
                                    if (sel) StudioColors.TextPrimary else StudioColors.Border,
                                    RoundedCornerShape(5.dp)
                                )
                                .clickable { vm.selectColorIndex(idx) }
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(StudioColors.PanelElevated)
                        .border(1.dp, StudioColors.Border, RoundedCornerShape(7.dp))
                        .clickable(onClick = onOpenTimeline)
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Default.Layers, "Layers", modifier = Modifier.size(15.dp))
                        Text("L${vm.modelInfo.activeLayerIndex + 1}", fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }

        // Tools Row
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
        ) {
            ToolButton(VoxelTool.ATTACH, Icons.Default.AddBox, vm.activeTool) { vm.selectTool(VoxelTool.ATTACH) }
            ToolButton(VoxelTool.ERASE, Icons.Default.AutoFixHigh, vm.activeTool) { vm.selectTool(VoxelTool.ERASE) }
            ToolButton(VoxelTool.PAINT, Icons.Default.Brush, vm.activeTool) { vm.selectTool(VoxelTool.PAINT) }
            ToolButton(VoxelTool.BUCKET, Icons.Default.FormatColorFill, vm.activeTool) { vm.selectTool(VoxelTool.BUCKET) }
            ToolButton(VoxelTool.EXTRUDE, Icons.Default.OpenWith, vm.activeTool) { vm.selectTool(VoxelTool.EXTRUDE) }
            ToolButton(VoxelTool.EYEDROPPER, Icons.Default.Colorize, vm.activeTool) { vm.selectTool(VoxelTool.EYEDROPPER) }
            ToolButton(VoxelTool.BOX, Icons.Default.CropSquare, vm.activeTool) { vm.selectTool(VoxelTool.BOX) }
            ToolButton(VoxelTool.SPHERE, Icons.Default.Circle, vm.activeTool) { vm.selectTool(VoxelTool.SPHERE) }
            ToolButton(VoxelTool.SELECT, Icons.Default.SelectAll, vm.activeTool) { vm.selectTool(VoxelTool.SELECT) }
            ToolButton(VoxelTool.STAMP, Icons.Default.Widgets, vm.activeTool) { vm.selectTool(VoxelTool.STAMP) }
        }
    }
}

@Composable
private fun SelectionActionBar(
    vm: StudioViewModel,
    onSaveStamp: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(StudioColors.Panel.copy(alpha = 0.92f))
            .border(1.dp, StudioColors.AccentMcp, RoundedCornerShape(10.dp))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        QuickTogglePill("X-", false) { vm.moveSelection(-1, 0, 0) }
        QuickTogglePill("X+", false) { vm.moveSelection(1, 0, 0) }
        QuickTogglePill("Y+", false) { vm.moveSelection(0, 1, 0) }
        QuickTogglePill("Y-", false) { vm.moveSelection(0, -1, 0) }
        QuickTogglePill("Rot90°", false) { vm.rotateSelectionY90() }
        QuickTogglePill("FlipX", false) { vm.flipSelection(0) }
        QuickTogglePill("FlipZ", false) { vm.flipSelection(2) }
        QuickTogglePill("Crop", false) { vm.cropToSelection() }
        QuickTogglePill("+ Stamp", false) { onSaveStamp() }
        QuickTogglePill("Done", true) { vm.clearSelection() }
    }
}

@Composable
private fun ToolButton(
    tool: VoxelTool,
    icon: ImageVector,
    activeTool: VoxelTool,
    onClick: () -> Unit
) {
    val active = tool == activeTool
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) StudioColors.AccentPrimary.copy(alpha = 0.22f) else StudioColors.PanelElevated)
            .border(
                1.dp,
                if (active) StudioColors.AccentPrimary else StudioColors.Border,
                RoundedCornerShape(8.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Icon(
            icon,
            contentDescription = tool.label,
            tint = if (active) StudioColors.AccentPrimary else StudioColors.TextPrimary,
            modifier = Modifier.size(16.dp)
        )
        Text(
            tool.label,
            fontSize = 9.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = if (active) StudioColors.AccentPrimary else StudioColors.TextMuted,
            maxLines = 1
        )
    }
}

@Composable
private fun VolumeDimsDialog(
    title: String,
    confirmLabel: String,
    initX: Int,
    initY: Int,
    initZ: Int,
    onConfirm: (Int, Int, Int) -> Unit,
    onDismiss: () -> Unit
) {
    var xText by remember { mutableStateOf(initX.toString()) }
    var yText by remember { mutableStateOf(initY.toString()) }
    var zText by remember { mutableStateOf(initZ.toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Panel,
        title = { Text(title) },
        text = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = xText,
                    onValueChange = { xText = it.filter(Char::isDigit) },
                    label = { Text("X") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = yText,
                    onValueChange = { yText = it.filter(Char::isDigit) },
                    label = { Text("Y (H)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = zText,
                    onValueChange = { zText = it.filter(Char::isDigit) },
                    label = { Text("Z") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val x = xText.toIntOrNull()?.coerceIn(1, 128) ?: initX
                val y = yText.toIntOrNull()?.coerceIn(1, 128) ?: initY
                val z = zText.toIntOrNull()?.coerceIn(1, 128) ?: initZ
                onConfirm(x, y, z)
            }) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
