package com.voxnib.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioMenuSheet(
    vm: StudioViewModel,
    onOpenProjects: () -> Unit,
    onOpenStamps: () -> Unit,
    onNewModel: () -> Unit,
    onResizeModel: () -> Unit,
    onOpenVox: () -> Unit,
    onSaveVox: () -> Unit,
    onExportObj: () -> Unit,
    onExportGlb: () -> Unit,
    onExportPng: () -> Unit,
    onOpenRenderStudio: () -> Unit,
    onExportTurntableGif: () -> Unit,
    onOpenThemes: () -> Unit,
    onOpenAiChat: () -> Unit,
    onOpenMcp: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Panel,
        contentColor = StudioColors.TextPrimary
    ) {
        ImmersiveDialogEffect()
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            MenuSectionHeader("FILE & VOLUME")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                MenuActionCard("Projects", "Gallery & autosave", Modifier.weight(1f)) {
                    onDismiss(); onOpenProjects()
                }
                MenuActionCard("New Model", "Reset 3D grid", Modifier.weight(1f)) {
                    onDismiss(); onNewModel()
                }
                MenuActionCard("Resize", "Up to 128³", Modifier.weight(1f)) {
                    onDismiss(); onResizeModel()
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                MenuActionCard("Open .vox", "MagicaVoxel import", Modifier.weight(1f)) {
                    onDismiss(); onOpenVox()
                }
                MenuActionCard("Save .vox", "MagicaVoxel binary", Modifier.weight(1f)) {
                    onDismiss(); onSaveVox()
                }
            }

            HorizontalDivider(color = StudioColors.Border)
            MenuSectionHeader("EXPORT")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                MenuActionCard("Export .obj", "Greedy mesh + .mtl", Modifier.weight(1f)) {
                    onDismiss(); onExportObj()
                }
                MenuActionCard("Export .glb", "glTF 2.0 3D binary", Modifier.weight(1f)) {
                    onDismiss(); onExportGlb()
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                MenuActionCard("Render Photo", "Cycles path tracer", Modifier.weight(1f)) {
                    onDismiss(); onOpenRenderStudio()
                }
                MenuActionCard("Export PNG", "Quick isometric PNG", Modifier.weight(1f)) {
                    onDismiss(); onExportPng()
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                MenuActionCard("Turntable GIF", "360° animated GIF89a", Modifier.weight(1f)) {
                    onDismiss(); onExportTurntableGif()
                }
            }

            HorizontalDivider(color = StudioColors.Border)
            MenuSectionHeader("SCULPTING OPS & STAMPS")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                MenuActionCard("3D Stamps", "Custom brush props", Modifier.weight(1f)) {
                    onDismiss(); onOpenStamps()
                }
                MenuActionCard("Hollow", "Strip interior voxels", Modifier.weight(1f)) {
                    vm.hollowModel(); onDismiss()
                }
                MenuActionCard("Mirror X", "Symmetry copy X", Modifier.weight(1f)) {
                    vm.mirrorModel(0); onDismiss()
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                MenuActionCard("Clear Layer", "Erase active layer", Modifier.weight(1f)) {
                    vm.clearActiveLayer(); onDismiss()
                }
            }

            HorizontalDivider(color = StudioColors.Border)
            MenuSectionHeader("STUDIO & MCP")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                MenuActionCard("Voxnib AI", "In-app AI chat", Modifier.weight(1f)) {
                    onDismiss(); onOpenAiChat()
                }
                MenuActionCard("Theme & UI Scale", "12 themes · 70–125%", Modifier.weight(1f)) {
                    onDismiss(); onOpenThemes()
                }
                MenuActionCard("Termux MCP", "Port 38422 bridge", Modifier.weight(1f)) {
                    onDismiss(); onOpenMcp()
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun MenuSectionHeader(title: String) {
    Text(
        title,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp,
        color = StudioColors.TextMuted
    )
}

@Composable
private fun MenuActionCard(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(StudioColors.PanelElevated)
            .border(1.dp, StudioColors.Border, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = StudioColors.TextPrimary)
        Text(subtitle, fontSize = 10.sp, color = StudioColors.TextMuted)
    }
}
