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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemePickerSheet(
    onThemeChanged: (StudioTheme) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val activeId = StudioColors.current.id
    val currentScale = StudioColors.uiScale
    val scalePercent = (currentScale * 100f).roundToInt()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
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
                Text(
                    "UI Scale · $scalePercent%",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    color = StudioColors.TextPrimary
                )
                QuickTogglePill("Reset 100%", abs(currentScale - 1.0f) < 0.01f) {
                    StudioColors.setUiScaleAndSave(context, 1.0f)
                }
            }

            Spacer(Modifier.height(6.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                listOf(0.75f, 0.85f, 0.90f, 1.00f, 1.10f, 1.20f).forEach { preset ->
                    val active = abs(currentScale - preset) < 0.015f
                    val pct = (preset * 100f).roundToInt()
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
                            .clickable { StudioColors.setUiScaleAndSave(context, preset) }
                            .padding(vertical = 5.dp)
                    ) {
                        Text(
                            "$pct%",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (active) StudioColors.AccentMcp else StudioColors.TextPrimary,
                            maxLines = 1
                        )
                    }
                }
            }

            Slider(
                value = currentScale,
                onValueChange = { StudioColors.setUiScaleAndSave(context, it) },
                valueRange = StudioColors.MIN_UI_SCALE..StudioColors.MAX_UI_SCALE,
                colors = SliderDefaults.colors(
                    thumbColor = StudioColors.AccentMcp,
                    activeTrackColor = StudioColors.AccentMcp
                )
            )

            Spacer(Modifier.height(8.dp))
            Text(
                "Studio Theme (${StudioThemes.all.size})",
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                color = StudioColors.TextPrimary
            )
            Spacer(Modifier.height(8.dp))

            StudioThemes.all.chunked(2).forEach { pair ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                ) {
                    pair.forEach { theme ->
                        val selected = theme.id == activeId
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(theme.panel)
                                .border(
                                    if (selected) 2.dp else 1.dp,
                                    if (selected) theme.accentPrimary else theme.border,
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable {
                                    StudioColors.selectAndSave(context, theme)
                                    onThemeChanged(theme)
                                }
                                .padding(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(theme.accentPrimary)
                            )
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(theme.accentMcp)
                            )
                            Text(
                                theme.name,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = theme.textPrimary,
                                maxLines = 1
                            )
                        }
                    }
                    if (pair.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
