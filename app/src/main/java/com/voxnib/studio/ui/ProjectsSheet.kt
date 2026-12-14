package com.voxnib.studio.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.voxnib.studio.engine.NativeVoxelEngine
import com.voxnib.studio.storage.AutosaveManager
import com.voxnib.studio.storage.VoxelProjectMeta

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectsSheet(
    vm: StudioViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var projects by remember { mutableStateOf(AutosaveManager.listProjects(context)) }
    var activeId by remember { mutableStateOf(AutosaveManager.getActiveProjectId(context)) }
    var renamingProject by remember { mutableStateOf<VoxelProjectMeta?>(null) }
    var renameText by remember { mutableStateOf("") }

    fun reloadList() {
        projects = AutosaveManager.listProjects(context)
        activeId = AutosaveManager.getActiveProjectId(context)
    }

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
                Text("Voxel Projects (${projects.size})", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = {
                        AutosaveManager.saveCurrentProject(context, NativeVoxelEngine)
                        reloadList()
                        vm.showStatus("Saved project snapshot")
                    }) {
                        Icon(Icons.Default.Save, null, modifier = Modifier.size(15.dp))
                        Text(" Save", fontSize = 11.sp)
                    }
                    Button(
                        onClick = {
                            AutosaveManager.createNewProject(context, NativeVoxelEngine, "New Voxel ${projects.size + 1}", 32, 32, 32)
                            vm.refreshState()
                            reloadList()
                            onDismiss()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AccentPrimary)
                    ) {
                        Icon(Icons.Default.Add, null, modifier = Modifier.size(15.dp))
                        Text(" New", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            if (projects.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(StudioColors.Bg)
                        .border(1.dp, StudioColors.Border, RoundedCornerShape(10.dp))
                        .padding(24.dp)
                ) {
                    Text(
                        "No saved projects yet. Tap Save to snapshot the current model.",
                        fontSize = 12.sp,
                        color = StudioColors.TextMuted
                    )
                }
            } else {
                projects.chunked(2).forEach { pair ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                    ) {
                        pair.forEach { proj ->
                            val isActive = proj.id == activeId
                            val thumbBytes = remember(proj.id, proj.updatedAtMs) {
                                AutosaveManager.loadThumbBytes(context, proj.id)
                            }
                            val thumbBmp = remember(thumbBytes) {
                                thumbBytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(StudioColors.PanelElevated)
                                    .border(
                                        if (isActive) 2.dp else 1.dp,
                                        if (isActive) StudioColors.AccentPrimary else StudioColors.Border,
                                        RoundedCornerShape(10.dp)
                                    )
                                    .clickable {
                                        AutosaveManager.saveCurrentProject(context, NativeVoxelEngine)
                                        if (AutosaveManager.loadProject(context, NativeVoxelEngine, proj.id)) {
                                            vm.refreshState()
                                            vm.showStatus("Loaded ${proj.name}")
                                            onDismiss()
                                        }
                                    }
                                    .padding(8.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(1.25f)
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(StudioColors.Bg)
                                ) {
                                    if (thumbBmp != null) {
                                        Image(
                                            bitmap = thumbBmp,
                                            contentDescription = proj.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.matchParentSize()
                                        )
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    proj.name,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${proj.sizeX}×${proj.sizeY}×${proj.sizeZ} · ${proj.voxelCount} vox",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    color = StudioColors.TextMuted
                                )
                                Row(
                                    horizontalArrangement = Arrangement.End,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    IconButton(
                                        onClick = { renamingProject = proj; renameText = proj.name },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Default.Edit, "Rename", tint = StudioColors.TextMuted, modifier = Modifier.size(15.dp))
                                    }
                                    IconButton(
                                        onClick = { AutosaveManager.duplicateProject(context, proj.id); reloadList() },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Default.ContentCopy, "Duplicate", tint = StudioColors.TextMuted, modifier = Modifier.size(15.dp))
                                    }
                                    IconButton(
                                        onClick = { AutosaveManager.deleteProject(context, proj.id); reloadList() },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Default.Delete, "Delete", tint = StudioColors.StatusErr, modifier = Modifier.size(15.dp))
                                    }
                                }
                            }
                        }
                        if (pair.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    val target = renamingProject
    if (target != null) {
        AlertDialog(
            onDismissRequest = { renamingProject = null },
            containerColor = StudioColors.Panel,
            title = { Text("Rename Project") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text("Name") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    AutosaveManager.renameProject(context, target.id, renameText)
                    renamingProject = null
                    reloadList()
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renamingProject = null }) { Text("Cancel") }
            }
        )
    }
}
