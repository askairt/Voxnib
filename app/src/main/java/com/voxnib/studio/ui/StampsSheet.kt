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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.voxnib.studio.storage.StampLibrary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StampsSheet(
    vm: StudioViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var stamps by remember { mutableStateOf(StampLibrary.loadStamps(context)) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }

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
                Text("3D Voxel Stamps (${stamps.size})", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Button(
                    onClick = { newName = ""; showSaveDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AccentPrimary)
                ) {
                    Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp))
                    Text(if (vm.selection.active) " Save Selection" else " Save Model", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(10.dp))

            stamps.forEach { s ->
                val equipped = vm.activeStamp?.id == s.id
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (equipped) StudioColors.AccentPrimary.copy(alpha = 0.16f) else StudioColors.PanelElevated)
                        .border(
                            1.dp,
                            if (equipped) StudioColors.AccentPrimary else StudioColors.Border,
                            RoundedCornerShape(8.dp)
                        )
                        .clickable {
                            vm.equipStamp(s)
                            onDismiss()
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(s.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${s.sx}×${s.sy}×${s.sz} · ${s.nonEmptyCount} vox",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = StudioColors.TextMuted
                        )
                    }
                    IconButton(
                        onClick = {
                            StampLibrary.deleteStamp(context, s.id)
                            stamps = StampLibrary.loadStamps(context)
                        },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(Icons.Default.Delete, "Delete Stamp", tint = StudioColors.StatusErr, modifier = Modifier.size(17.dp))
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = StudioColors.Panel,
            title = { Text("Save 3D Stamp") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Stamp Name") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.saveSelectionOrModelAsStamp(context, newName)
                    stamps = StampLibrary.loadStamps(context)
                    showSaveDialog = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("Cancel") }
            }
        )
    }
}
