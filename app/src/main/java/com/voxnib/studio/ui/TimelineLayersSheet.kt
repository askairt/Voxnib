package com.voxnib.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimelineLayersSheet(
    vm: StudioViewModel,
    onDismiss: () -> Unit
) {
    val info = vm.modelInfo

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Panel,
        contentColor = StudioColors.TextPrimary
    ) {
        ImmersiveDialogEffect()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Voxel Layers (${info.layerCount})", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                OutlinedButton(onClick = { vm.addLayer("Layer ${info.layerCount + 1}") }) {
                    Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp))
                    Text("Add Layer", fontSize = 12.sp)
                }
            }

            Spacer(Modifier.height(8.dp))

            info.layers.forEachIndexed { idx, layer ->
                val active = idx == info.activeLayerIndex
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (active) StudioColors.AccentPrimary.copy(alpha = 0.16f) else StudioColors.PanelElevated)
                        .border(
                            1.dp,
                            if (active) StudioColors.AccentPrimary else StudioColors.Border,
                            RoundedCornerShape(8.dp)
                        )
                        .clickable { vm.setActiveLayer(idx) }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        layer.name,
                        fontSize = 13.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = StudioColors.TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { vm.toggleLayerVisibility(idx) }, modifier = Modifier.size(30.dp)) {
                            Icon(
                                if (layer.visible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                "Visibility",
                                tint = if (layer.visible) StudioColors.TextPrimary else StudioColors.TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(onClick = { vm.toggleLayerLocked(idx) }, modifier = Modifier.size(30.dp)) {
                            Icon(
                                if (layer.locked) Icons.Default.Lock else Icons.Default.LockOpen,
                                "Lock",
                                tint = if (layer.locked) StudioColors.AccentPrimary else StudioColors.TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        if (info.layerCount > 1) {
                            IconButton(onClick = { vm.deleteLayer(idx) }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Default.Delete, "Delete Layer", tint = StudioColors.StatusErr, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = StudioColors.Border)
            Spacer(Modifier.height(10.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Animation Frames (${info.frameCount})", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    QuickTogglePill(if (vm.isPlaying) "Pause" else "Play", vm.isPlaying) {
                        vm.togglePlayback()
                    }
                    QuickTogglePill("+ Frame", false) { vm.addFrame(duplicate = false) }
                    QuickTogglePill("Dup", false) { vm.addFrame(duplicate = true) }
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                info.frames.forEach { f ->
                    val active = f.index == info.activeFrameIndex
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) StudioColors.AccentMcp.copy(alpha = 0.22f) else StudioColors.PanelElevated)
                            .border(
                                1.dp,
                                if (active) StudioColors.AccentMcp else StudioColors.Border,
                                RoundedCornerShape(8.dp)
                            )
                            .clickable { vm.setActiveFrame(f.index) }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                "F${f.index + 1}",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = if (active) StudioColors.AccentMcp else StudioColors.TextPrimary
                            )
                            Text(
                                "${f.durationMs}ms",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.sp,
                                color = StudioColors.TextMuted
                            )
                        }
                    }
                }
            }

            if (info.frameCount > 1) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { vm.deleteFrame(info.activeFrameIndex) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Delete Active Frame (F${info.activeFrameIndex + 1})", color = StudioColors.StatusErr, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
