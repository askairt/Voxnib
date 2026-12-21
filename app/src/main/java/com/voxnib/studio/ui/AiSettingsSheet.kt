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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.voxnib.studio.ai.AiChatViewModel
import com.voxnib.studio.ai.AiProviderPreset
import com.voxnib.studio.ai.AiProviderPresets
import com.voxnib.studio.ai.AiReasoningEffort
import com.voxnib.studio.ai.AiSettings
import com.voxnib.studio.ai.AiVerbosity
import com.voxnib.studio.mcp.McpBridgeService
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiSettingsSheet(
    vm: AiChatViewModel,
    onDismiss: () -> Unit
) {
    var draft by remember(vm.settings) { mutableStateOf(vm.settings) }
    var showKey by remember { mutableStateOf(false) }
    var modelFilter by remember { mutableStateOf("") }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val toolCount = McpBridgeService.protocol.toolCount

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = StudioColors.Panel,
        contentColor = StudioColors.TextPrimary
    ) {
        ImmersiveDialogEffect()
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Text(
                "AI Settings",
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                color = StudioColors.TextPrimary
            )

            SettingsLabel("PROVIDER PRESET")
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                AiProviderPresets.all.forEach { preset ->
                    PresetChip(
                        preset = preset,
                        selected = draft.presetId == preset.id,
                        onClick = {
                            draft = draft.copy(
                                presetId = preset.id,
                                baseUrl = if (preset.id == AiProviderPresets.Custom.id) draft.baseUrl else preset.baseUrl,
                                model = if (preset.id == AiProviderPresets.Custom.id) draft.model else preset.defaultModel
                            )
                        }
                    )
                }
            }

            OutlinedTextField(
                value = draft.baseUrl,
                onValueChange = { draft = draft.copy(baseUrl = it) },
                label = { Text("Base URL") },
                placeholder = { Text("https://api.openai.com/v1") },
                singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                modifier = Modifier.fillMaxWidth()
            )

            SettingsLabel("API KEY (AES-256-GCM KEYSTORE ENCRYPTED)")
            OutlinedTextField(
                value = draft.apiKey,
                onValueChange = { draft = draft.copy(apiKey = it) },
                label = { Text("API Key") },
                placeholder = { Text("Not required for Ollama / Local") },
                singleLine = true,
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showKey = !showKey }) {
                        Icon(
                            if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (showKey) "Hide key" else "Show key",
                            tint = StudioColors.TextMuted
                        )
                    }
                },
                textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                modifier = Modifier.fillMaxWidth()
            )

            SettingsLabel("MODEL")
            OutlinedTextField(
                value = draft.model,
                onValueChange = { draft = draft.copy(model = it) },
                label = { Text("Model") },
                placeholder = { Text("gpt-4o-mini") },
                singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(
                onClick = { vm.testAndFetchModels(draft) },
                enabled = !vm.modelsLoading,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    if (vm.modelsLoading) "Testing…" else "Test & Fetch Models",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
            }
            vm.modelFetchStatus?.let { status ->
                Text(
                    status,
                    fontSize = 11.sp,
                    color = if (vm.fetchedModels.isNotEmpty()) StudioColors.StatusOk else StudioColors.TextMuted
                )
            }
            if (vm.fetchedModels.isNotEmpty()) {
                val filteredModels = remember(vm.fetchedModels, modelFilter) {
                    val q = modelFilter.trim().lowercase()
                    if (q.isEmpty()) vm.fetchedModels
                    else vm.fetchedModels.filter { it.lowercase().contains(q) }
                }
                if (vm.fetchedModels.size > 6) {
                    OutlinedTextField(
                        value = modelFilter,
                        onValueChange = { modelFilter = it },
                        label = { Text("Filter models (${filteredModels.size}/${vm.fetchedModels.size})") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 200.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(StudioColors.Bg)
                        .border(1.dp, StudioColors.Border, RoundedCornerShape(8.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(6.dp)
                ) {
                    filteredModels.forEach { modelName ->
                        Text(
                            modelName,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = if (modelName == draft.model) StudioColors.AccentMcp else StudioColors.TextPrimary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (modelName == draft.model) StudioColors.AccentMcp.copy(alpha = 0.14f) else androidx.compose.ui.graphics.Color.Transparent)
                                .clickable { draft = draft.copy(model = modelName) }
                                .padding(horizontal = 6.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            SettingsLabel("TOOL CALLING")
            ToggleRow(
                title = if (draft.proMode) "Pro Mode (ON)" else "Pro Mode",
                subtitle = "Full toolset, procedural 3D animation engine, auto-retry & multi-angle critique.",
                checked = draft.proMode,
                onCheckedChange = { draft = draft.copy(proMode = it) }
            )
            ToggleRow(
                title = if (draft.compactToolSet) "Compact tool set (curated core tools)" else "Full tool set (all $toolCount tools)",
                subtitle = if (draft.proMode) {
                    "Overridden while Pro Mode is on: all $toolCount tools are sent."
                } else {
                    "Compact sends far fewer tokens per request."
                },
                checked = draft.compactToolSet,
                onCheckedChange = { draft = draft.copy(compactToolSet = it) }
            )
            ToggleRow(
                title = "Vision previews",
                subtitle = "Send rendered 3D PNG previews back to vision models.",
                checked = draft.visionEnabled,
                onCheckedChange = { draft = draft.copy(visionEnabled = it) }
            )
            ToggleRow(
                title = "Voxel craft guide",
                subtitle = "Inject grounding, silhouette, material & multi-angle rules.",
                checked = draft.voxelCraftGuide,
                onCheckedChange = { draft = draft.copy(voxelCraftGuide = it) }
            )
            ToggleRow(
                title = "Show thinking",
                subtitle = "Display collapsible reasoning_content / <think> blocks.",
                checked = draft.showThinking,
                onCheckedChange = { draft = draft.copy(showThinking = it) }
            )

            SettingsLabel("VERBOSITY")
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                AiVerbosity.entries.forEach { level ->
                    val selected = draft.verbosity == level
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) StudioColors.AccentPrimary.copy(alpha = 0.2f) else StudioColors.PanelElevated)
                            .border(
                                1.dp,
                                if (selected) StudioColors.AccentPrimary else StudioColors.Border,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable { draft = draft.copy(verbosity = level) }
                            .padding(vertical = 8.dp)
                    ) {
                        Text(
                            level.label,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) StudioColors.AccentPrimary else StudioColors.TextPrimary
                        )
                    }
                }
            }

            SettingsLabel("REASONING EFFORT")
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                AiReasoningEffort.entries.forEach { level ->
                    val selected = draft.reasoningEffort == level
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) StudioColors.AccentMcp.copy(alpha = 0.2f) else StudioColors.PanelElevated)
                            .border(
                                1.dp,
                                if (selected) StudioColors.AccentMcp else StudioColors.Border,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable { draft = draft.copy(reasoningEffort = level) }
                            .padding(vertical = 8.dp)
                    ) {
                        Text(
                            level.label,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) StudioColors.AccentMcp else StudioColors.TextPrimary,
                            maxLines = 1
                        )
                    }
                }
            }
            Text(
                "Controls `reasoning_effort` for models that support it (Auto omits it).",
                fontSize = 10.sp,
                color = StudioColors.TextMuted
            )

            SettingsLabel("MAX TOOL STEPS: ${draft.maxToolSteps}")
            Slider(
                value = draft.maxToolSteps.toFloat(),
                onValueChange = { draft = draft.copy(maxToolSteps = it.roundToInt()) },
                valueRange = AiSettings.MIN_TOOL_STEPS.toFloat()..AiSettings.MAX_TOOL_STEPS.toFloat(),
                steps = AiSettings.MAX_TOOL_STEPS - AiSettings.MIN_TOOL_STEPS - 1,
                modifier = Modifier.fillMaxWidth()
            )

            SettingsLabel("TEMPERATURE: ${"%.2f".format(draft.temperature)}")
            Slider(
                value = draft.temperature.toFloat(),
                onValueChange = { draft = draft.copy(temperature = (it * 100f).roundToInt() / 100f.toDouble()) },
                valueRange = AiSettings.MIN_TEMPERATURE.toFloat()..AiSettings.MAX_TEMPERATURE.toFloat(),
                modifier = Modifier.fillMaxWidth()
            )

            SettingsLabel("SYSTEM PROMPT ADDON (OPTIONAL)")
            OutlinedTextField(
                value = draft.systemPromptAddon,
                onValueChange = { draft = draft.copy(systemPromptAddon = it) },
                label = { Text("Extra instructions for the model") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(2.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Cancel", fontSize = 13.sp)
                }
                Button(
                    onClick = {
                        vm.updateSettings(draft)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AccentPrimary),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Save", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }

            // Gesture-bar clearance so the Save button is never blocked.
            Spacer(Modifier.height(72.dp))
        }
    }
}

@Composable
private fun SettingsLabel(text: String) {
    Text(
        text,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.8.sp,
        color = StudioColors.TextMuted
    )
}

@Composable
private fun PresetChip(
    preset: AiProviderPreset,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) StudioColors.AccentMcp.copy(alpha = 0.18f) else StudioColors.PanelElevated)
            .border(
                1.dp,
                if (selected) StudioColors.AccentMcp else StudioColors.Border,
                RoundedCornerShape(14.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            preset.label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) StudioColors.AccentMcp else StudioColors.TextPrimary
        )
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(StudioColors.PanelElevated)
            .border(1.dp, StudioColors.Border, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = StudioColors.TextPrimary)
            Text(subtitle, fontSize = 10.sp, color = StudioColors.TextMuted)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
