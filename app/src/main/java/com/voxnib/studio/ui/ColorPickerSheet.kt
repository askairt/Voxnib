package com.voxnib.studio.ui

import android.graphics.Color as AndroidColor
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import com.voxnib.studio.engine.VoxelMaterial
import com.voxnib.studio.engine.VoxelMaterialType
import java.util.Locale
import kotlin.math.roundToInt

data class PalettePreset(
    val name: String,
    val colorsArgb: IntArray
)

object PalettePresets {
    private fun rgb(vararg hex: Int): IntArray = IntArray(hex.size) { i -> (0xFF shl 24) or hex[i] }

    val all = listOf(
        PalettePreset(
            "Endesga-32",
            rgb(
                0xbe4a2f, 0xd77643, 0xead4aa, 0xe4a672, 0xb86f50, 0x733e39, 0x3e2731, 0xa22633,
                0xe43b44, 0xf77622, 0xfeae34, 0xfee761, 0x63c74d, 0x3e8948, 0x265c42, 0x193c3e,
                0x124e89, 0x0099db, 0x2ce8f5, 0xffffff, 0xc0cbdc, 0x8b9bb4, 0x5a6988, 0x3a4466,
                0x262b44, 0x181425, 0xff0044, 0x68386c, 0xb55088, 0xf6757a, 0xe8b796, 0xc28569
            )
        ),
        PalettePreset(
            "PICO-8",
            rgb(
                0x1D2B53, 0x7E2553, 0x008751, 0xAB5236, 0x5F574F, 0xC2C3C7, 0xFFF1E8, 0xFF004D,
                0xFFA300, 0xFFEC27, 0x00E436, 0x29ADFF, 0x83769C, 0xFF77A8, 0xFFCCAA, 0x000000
            )
        ),
        PalettePreset(
            "Sweetie-16",
            rgb(
                0x1a1c2c, 0x5d275d, 0xb13e53, 0xef7d57, 0xffcd75, 0xa7f070, 0x38b764, 0x257179,
                0x29366f, 0x3b5dc9, 0x41a6f6, 0x73eff7, 0xf4f4f4, 0x94b0c2, 0x566c86, 0x333c57
            )
        ),
        PalettePreset(
            "GameBoy-4",
            rgb(0x0f380f, 0x306230, 0x8bac0f, 0x9bbc0f)
        )
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ColorPickerSheet(
    vm: StudioViewModel,
    onDismiss: () -> Unit
) {
    val activeIdx = vm.activeColorIndex
    val initArgb = vm.palette.getOrElse(activeIdx) { 0xFFFF6B4A.toInt() }
    val activeMat = vm.materials.getOrElse(activeIdx) { VoxelMaterial() }
    val hsvInit = remember(activeIdx, initArgb) {
        FloatArray(3).also { AndroidColor.colorToHSV(initArgb, it) }
    }
    var hue by remember(activeIdx, initArgb) { mutableFloatStateOf(hsvInit[0]) }
    var sat by remember(activeIdx, initArgb) { mutableFloatStateOf(hsvInit[1]) }
    var value by remember(activeIdx, initArgb) { mutableFloatStateOf(hsvInit[2]) }
    var emitStrength by remember(activeIdx, activeMat) {
        mutableFloatStateOf(if (activeMat.emission > 0.05f) activeMat.emission else 1.4f)
    }

    val previewArgb = remember(hue, sat, value) {
        AndroidColor.HSVToColor(0xFF, floatArrayOf(hue, sat, value))
    }
    val rampColors = remember(hue, sat, value) {
        buildHueShiftedRamp(hue, sat, value)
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(previewArgb))
                            .border(2.dp, StudioColors.Border, RoundedCornerShape(8.dp))
                    )
                    Column {
                        Text(
                            "Swatch #$activeIdx",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            String.format(Locale.US, "#%06X", previewArgb and 0xFFFFFF),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = StudioColors.TextMuted
                        )
                    }
                }
                Button(
                    onClick = { vm.updatePaletteEntry(activeIdx, previewArgb) },
                    colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AccentPrimary)
                ) {
                    Text("Update #$activeIdx", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(10.dp))

            // HSV Sliders
            SliderLabelRow("Hue", "${hue.toInt()}°")
            Slider(
                value = hue,
                onValueChange = { hue = it },
                valueRange = 0f..360f,
                colors = SliderDefaults.colors(thumbColor = StudioColors.AccentPrimary, activeTrackColor = StudioColors.AccentPrimary)
            )
            SliderLabelRow("Saturation", "${(sat * 100).toInt()}%")
            Slider(
                value = sat,
                onValueChange = { sat = it },
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(thumbColor = StudioColors.AccentPrimary, activeTrackColor = StudioColors.AccentPrimary)
            )
            SliderLabelRow("Value", "${(value * 100).toInt()}%")
            Slider(
                value = value,
                onValueChange = { value = it },
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(thumbColor = StudioColors.AccentPrimary, activeTrackColor = StudioColors.AccentPrimary)
            )

            // Hue-Shifted 5-Step Ramp
            Text("Hue-Shifted Ramp", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = StudioColors.TextMuted)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                rampColors.forEach { argb ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(28.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(argb))
                            .border(1.dp, StudioColors.Border, RoundedCornerShape(6.dp))
                            .clickable {
                                val hsv = FloatArray(3)
                                AndroidColor.colorToHSV(argb, hsv)
                                hue = hsv[0]; sat = hsv[1]; value = hsv[2]
                            }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = StudioColors.Border)
            Spacer(Modifier.height(10.dp))

            // Material & Emissive Light Controls
            Text(
                "Material (Swatch #$activeIdx)",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = StudioColors.TextMuted
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                VoxelMaterialType.entries.forEach { matType ->
                    val selected = activeMat.type == matType
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) StudioColors.AccentMcp.copy(alpha = 0.22f) else StudioColors.PanelElevated)
                            .border(
                                1.dp,
                                if (selected) StudioColors.AccentMcp else StudioColors.Border,
                                RoundedCornerShape(8.dp)
                            )
                            .clickable {
                                val em = if (matType == VoxelMaterialType.EMISSIVE) emitStrength else 0f
                                vm.setSwatchMaterial(activeIdx, matType, em)
                            }
                            .padding(vertical = 8.dp)
                    ) {
                        Text(
                            matType.label,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) StudioColors.AccentMcp else StudioColors.TextPrimary
                        )
                    }
                }
            }
            if (activeMat.type == VoxelMaterialType.EMISSIVE) {
                Spacer(Modifier.height(6.dp))
                SliderLabelRow("Light Emission", "${((emitStrength * 10f).roundToInt() / 10f)}×")
                Slider(
                    value = emitStrength,
                    onValueChange = {
                        emitStrength = it
                        vm.setSwatchMaterial(activeIdx, VoxelMaterialType.EMISSIVE, it)
                    },
                    valueRange = 0.4f..2.5f,
                    colors = SliderDefaults.colors(
                        thumbColor = StudioColors.AccentMcp,
                        activeTrackColor = StudioColors.AccentMcp
                    )
                )
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = StudioColors.Border)
            Spacer(Modifier.height(10.dp))

            // Palette Presets
            Text("Presets", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = StudioColors.TextMuted)
            Spacer(Modifier.height(6.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            ) {
                PalettePresets.all.forEach { preset ->
                    OutlinedButton(onClick = {
                        vm.applyPalettePreset(preset.colorsArgb)
                        vm.showStatus("Loaded ${preset.name}")
                    }) {
                        Text(preset.name, fontSize = 11.sp)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Text("Palette Swatches (1–32)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = StudioColors.TextMuted)
            Spacer(Modifier.height(6.dp))

            for (row in 0 until 4) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                ) {
                    for (col in 0 until 8) {
                        val idx = row * 8 + col + 1
                        val argb = vm.palette.getOrElse(idx) { 0xFF808080.toInt() }
                        val selected = idx == activeIdx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(30.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(argb))
                                .border(
                                    if (selected) 2.dp else 1.dp,
                                    if (selected) StudioColors.AccentPrimary else StudioColors.Border,
                                    RoundedCornerShape(6.dp)
                                )
                                .clickable { vm.selectColorIndex(idx) }
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SliderLabelRow(label: String, value: String) {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(label, fontSize = 11.sp, color = StudioColors.TextMuted)
        Text(value, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = StudioColors.TextPrimary)
    }
}

private fun buildHueShiftedRamp(hue: Float, sat: Float, value: Float): List<Int> {
    val shifts = listOf(-24f, -12f, 0f, 12f, 24f)
    val valOffsets = listOf(-0.26f, -0.13f, 0f, 0.13f, 0.24f)
    val satOffsets = listOf(0.10f, 0.05f, 0f, -0.06f, -0.14f)
    return shifts.indices.map { i ->
        val h = ((hue + shifts[i]) % 360f + 360f) % 360f
        val s = (sat + satOffsets[i]).coerceIn(0f, 1f)
        val v = (value + valOffsets[i]).coerceIn(0.05f, 1f)
        AndroidColor.HSVToColor(0xFF, floatArrayOf(h, s, v))
    }
}
