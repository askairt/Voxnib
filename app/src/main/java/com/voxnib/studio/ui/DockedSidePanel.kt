package com.voxnib.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.voxnib.studio.viewport.CameraBridge
import com.voxnib.studio.viewport.CameraPreset

@Composable
fun DockedSidePanel(
    vm: StudioViewModel,
    onOpenColorPicker: () -> Unit,
    onOpenTimeline: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableIntStateOf(0) } // 0=Palette, 1=Layers, 2=Camera

    Column(
        modifier = modifier
            .width(232.dp)
            .fillMaxHeight()
            .background(StudioColors.Panel)
            .border(1.dp, StudioColors.Border)
            .padding(8.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            listOf("Palette", "Layers", "Camera").forEachIndexed { idx, label ->
                val active = selectedTab == idx
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (active) StudioColors.AccentMcp.copy(alpha = 0.22f) else StudioColors.PanelElevated)
                        .border(
                            1.dp,
                            if (active) StudioColors.AccentMcp else StudioColors.Border,
                            RoundedCornerShape(6.dp)
                        )
                        .clickable { selectedTab = idx }
                        .padding(vertical = 5.dp)
                ) {
                    Text(
                        label,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (active) StudioColors.AccentMcp else StudioColors.TextMuted,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        when (selectedTab) {
            0 -> DockedPaletteTab(vm, onOpenColorPicker, Modifier.weight(1f))
            1 -> DockedLayersTab(vm, onOpenTimeline, Modifier.weight(1f))
            else -> DockedCameraTab(vm, Modifier.weight(1f))
        }
    }
}

@Composable
private fun DockedPaletteTab(
    vm: StudioViewModel,
    onOpenColorPicker: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
    ) {
        for (row in 0 until 8) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)
            ) {
                for (col in 0 until 4) {
                    val idx = row * 4 + col + 1
                    val argb = vm.palette.getOrElse(idx) { 0xFF808080.toInt() }
                    val selected = idx == vm.activeColorIndex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(26.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color(argb))
                            .border(
                                if (selected) 2.dp else 1.dp,
                                if (selected) StudioColors.AccentPrimary else StudioColors.Border,
                                RoundedCornerShape(5.dp)
                            )
                            .clickable { vm.selectColorIndex(idx) }
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        OutlinedButton(onClick = onOpenColorPicker, modifier = Modifier.fillMaxWidth()) {
            Text("Palette & HSV Studio", fontSize = 11.sp)
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun DockedLayersTab(
    vm: StudioViewModel,
    onOpenTimeline: () -> Unit,
    modifier: Modifier = Modifier
) {
    val info = vm.modelInfo
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Layers (${info.layerCount})", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(StudioColors.PanelElevated)
                    .clickable { vm.addLayer("Layer ${info.layerCount + 1}") }
                    .padding(4.dp)
            ) {
                Icon(Icons.Default.Add, "Add Layer", modifier = Modifier.size(16.dp))
            }
        }
        Spacer(Modifier.height(6.dp))
        info.layers.forEachIndexed { idx, layer ->
            val active = idx == info.activeLayerIndex
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (active) StudioColors.AccentPrimary.copy(alpha = 0.16f) else StudioColors.PanelElevated)
                    .border(1.dp, if (active) StudioColors.AccentPrimary else StudioColors.Border, RoundedCornerShape(6.dp))
                    .clickable { vm.setActiveLayer(idx) }
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            ) {
                Text(layer.name, fontSize = 11.sp, modifier = Modifier.weight(1f), maxLines = 1)
                Icon(
                    if (layer.visible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                    "Visible",
                    modifier = Modifier.size(15.dp).clickable { vm.toggleLayerVisibility(idx) }
                )
                Spacer(Modifier.width(6.dp))
                Icon(
                    if (layer.locked) Icons.Default.Lock else Icons.Default.LockOpen,
                    "Lock",
                    modifier = Modifier.size(15.dp).clickable { vm.toggleLayerLocked(idx) }
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onOpenTimeline, modifier = Modifier.fillMaxWidth()) {
            Text("Layers & Frames Sheet", fontSize = 11.sp)
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun DockedCameraTab(
    vm: StudioViewModel,
    modifier: Modifier = Modifier
) {
    val info = vm.modelInfo
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
    ) {
        Text("Model Info", fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(
            "Volume: ${info.sizeX} × ${info.sizeY} × ${info.sizeZ}\nVoxels: ${info.nonEmptyVoxels}",
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            color = StudioColors.TextMuted
        )
        Spacer(Modifier.height(2.dp))
        Text("Camera Presets", fontSize = 12.sp, fontWeight = FontWeight.Bold)
        // Compact rows keep all five presets reachable on a 720px-tall landscape
        // viewport without hunting for the scroll gesture.
        CameraPreset.entries.forEach { preset ->
            OutlinedButton(
                onClick = { vm.requestCameraPreset(preset) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 30.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
            ) {
                Text(preset.name, fontSize = 11.sp)
            }
        }

        Spacer(Modifier.height(4.dp))
        Text("Camera Bookmark", fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(
                onClick = {
                    CameraBridge.handler?.currentPose()?.let { vm.saveCameraBookmark(it) }
                },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 34.dp),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
            ) {
                Text("Save View", fontSize = 11.sp)
            }
            OutlinedButton(
                onClick = { CameraBridge.handler?.recallBookmark() },
                enabled = vm.hasCameraBookmark(),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 34.dp),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
            ) {
                Text("Recall", fontSize = 11.sp)
            }
        }
        // Breathing room so the last row is never clipped against the panel edge.
        Spacer(Modifier.height(10.dp))
    }
}
