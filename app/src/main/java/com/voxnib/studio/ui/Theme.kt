package com.voxnib.studio.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.roundToInt

data class StudioTheme(
    val id: String,
    val name: String,
    val isLight: Boolean,
    val bg: Color,
    val panel: Color,
    val panelElevated: Color,
    val border: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val accentPrimary: Color,
    val accentMcp: Color,
    val statusOk: Color,
    val statusErr: Color
)

object StudioThemes {
    val Obsidian = StudioTheme(
        id = "obsidian",
        name = "Obsidian",
        isLight = false,
        bg = Color(0xFF0E1014),
        panel = Color(0xFF171A21),
        panelElevated = Color(0xFF1E222B),
        border = Color(0xFF262B36),
        textPrimary = Color(0xFFF4F6FA),
        textMuted = Color(0xFF8F99AB),
        accentPrimary = Color(0xFFFF6B4A),
        accentMcp = Color(0xFF38BDF8),
        statusOk = Color(0xFF34D399),
        statusErr = Color(0xFFF87171)
    )

    val PaperLight = StudioTheme(
        id = "paper",
        name = "Paper Light",
        isLight = true,
        bg = Color(0xFFF3F5F8),
        panel = Color(0xFFFFFFFF),
        panelElevated = Color(0xFFE7EBF2),
        border = Color(0xFFD0D7E2),
        textPrimary = Color(0xFF141821),
        textMuted = Color(0xFF5A6578),
        accentPrimary = Color(0xFFE85334),
        accentMcp = Color(0xFF0284C7),
        statusOk = Color(0xFF059669),
        statusErr = Color(0xFFDC2626)
    )

    val WarmParchment = StudioTheme(
        id = "parchment",
        name = "Warm Parchment",
        isLight = true,
        bg = Color(0xFFF5EFE6),
        panel = Color(0xFFFDF9F2),
        panelElevated = Color(0xFFEBE2D3),
        border = Color(0xFFD6C8B4),
        textPrimary = Color(0xFF2A2118),
        textMuted = Color(0xFF705E4B),
        accentPrimary = Color(0xFFD9532F),
        accentMcp = Color(0xFF256D85),
        statusOk = Color(0xFF2E7D32),
        statusErr = Color(0xFFC62828)
    )

    val MatchaLight = StudioTheme(
        id = "matcha",
        name = "Matcha Light",
        isLight = true,
        bg = Color(0xFFEDF3EC),
        panel = Color(0xFFF9FCF8),
        panelElevated = Color(0xFFDDE7DB),
        border = Color(0xFFC1D2BE),
        textPrimary = Color(0xFF172419),
        textMuted = Color(0xFF4F6652),
        accentPrimary = Color(0xFF2F855A),
        accentMcp = Color(0xFF0E7490),
        statusOk = Color(0xFF15803D),
        statusErr = Color(0xFFDC2626)
    )

    val RetroSlate = StudioTheme(
        id = "aseprite_slate",
        name = "Retro Slate",
        isLight = false,
        bg = Color(0xFF25232E),
        panel = Color(0xFF33303E),
        panelElevated = Color(0xFF403C4D),
        border = Color(0xFF555066),
        textPrimary = Color(0xFFF7F2E7),
        textMuted = Color(0xFFB3ACC2),
        accentPrimary = Color(0xFFE67E45),
        accentMcp = Color(0xFF65C2CD),
        statusOk = Color(0xFF6DD47E),
        statusErr = Color(0xFFEB6F6F)
    )

    val GameBoyDmg = StudioTheme(
        id = "gameboy",
        name = "GameBoy DMG",
        isLight = false,
        bg = Color(0xFF0F2612),
        panel = Color(0xFF193B1D),
        panelElevated = Color(0xFF244F29),
        border = Color(0xFF3A6B35),
        textPrimary = Color(0xFFD8F0A6),
        textMuted = Color(0xFF8BAC0F),
        accentPrimary = Color(0xFF9BBC0F),
        accentMcp = Color(0xFFB7E458),
        statusOk = Color(0xFF9BBC0F),
        statusErr = Color(0xFFE06D53)
    )

    val Pico8Night = StudioTheme(
        id = "pico8",
        name = "PICO-8 Night",
        isLight = false,
        bg = Color(0xFF121629),
        panel = Color(0xFF1D2B53),
        panelElevated = Color(0xFF293B6B),
        border = Color(0xFF3F5285),
        textPrimary = Color(0xFFFFF1E8),
        textMuted = Color(0xFFA5AECE),
        accentPrimary = Color(0xFFFF004D),
        accentMcp = Color(0xFF29ADFF),
        statusOk = Color(0xFF00E436),
        statusErr = Color(0xFFFF004D)
    )

    val NordFrost = StudioTheme(
        id = "nord",
        name = "Nord Frost",
        isLight = false,
        bg = Color(0xFF242933),
        panel = Color(0xFF2E3440),
        panelElevated = Color(0xFF3B4252),
        border = Color(0xFF4C566A),
        textPrimary = Color(0xFFECEFF4),
        textMuted = Color(0xFFA5B1C2),
        accentPrimary = Color(0xFFD08770),
        accentMcp = Color(0xFF88C0D0),
        statusOk = Color(0xFFA3BE8C),
        statusErr = Color(0xFFBF616A)
    )

    val TokyoNight = StudioTheme(
        id = "tokyo_night",
        name = "Tokyo Night",
        isLight = false,
        bg = Color(0xFF16161E),
        panel = Color(0xFF1A1B26),
        panelElevated = Color(0xFF24283B),
        border = Color(0xFF363D59),
        textPrimary = Color(0xFFC0CAF5),
        textMuted = Color(0xFF7982A9),
        accentPrimary = Color(0xFFF7768E),
        accentMcp = Color(0xFF7AA2F7),
        statusOk = Color(0xFF9ECE6A),
        statusErr = Color(0xFFF7768E)
    )

    val GruvboxWarm = StudioTheme(
        id = "gruvbox",
        name = "Gruvbox Warm",
        isLight = false,
        bg = Color(0xFF1D2021),
        panel = Color(0xFF282828),
        panelElevated = Color(0xFF3C3836),
        border = Color(0xFF504945),
        textPrimary = Color(0xFFFBF1C7),
        textMuted = Color(0xFFBDAE93),
        accentPrimary = Color(0xFFFE8019),
        accentMcp = Color(0xFF83A598),
        statusOk = Color(0xFFB8BB26),
        statusErr = Color(0xFFFB4934)
    )

    val SakuraDusk = StudioTheme(
        id = "sakura",
        name = "Sakura Dusk",
        isLight = false,
        bg = Color(0xFF1C1421),
        panel = Color(0xFF271C2E),
        panelElevated = Color(0xFF35273E),
        border = Color(0xFF4D3A59),
        textPrimary = Color(0xFFFAF0F6),
        textMuted = Color(0xFFBFA6C7),
        accentPrimary = Color(0xFFF472B6),
        accentMcp = Color(0xFF67E8F9),
        statusOk = Color(0xFF6EE7B7),
        statusErr = Color(0xFFFB7185)
    )

    val CyberAmber = StudioTheme(
        id = "cyber_amber",
        name = "Cyber Amber",
        isLight = false,
        bg = Color(0xFF120E09),
        panel = Color(0xFF1C160E),
        panelElevated = Color(0xFF292014),
        border = Color(0xFF453620),
        textPrimary = Color(0xFFFFE5B4),
        textMuted = Color(0xFFB8965E),
        accentPrimary = Color(0xFFFF9F1C),
        accentMcp = Color(0xFF2EC4B6),
        statusOk = Color(0xFF8AC926),
        statusErr = Color(0xFFFF595E)
    )

    val all: List<StudioTheme> = listOf(
        Obsidian,
        PaperLight,
        WarmParchment,
        MatchaLight,
        RetroSlate,
        GameBoyDmg,
        Pico8Night,
        NordFrost,
        TokyoNight,
        GruvboxWarm,
        SakuraDusk,
        CyberAmber
    )

    fun findById(id: String?): StudioTheme =
        all.firstOrNull { it.id == id } ?: Obsidian
}

object StudioColors {
    private const val PREFS_NAME = "voxnib_prefs"
    private const val KEY_THEME_ID = "theme_id"
    private const val KEY_UI_SCALE = "ui_scale"
    const val MIN_UI_SCALE = 0.70f
    const val MAX_UI_SCALE = 1.25f

    var current by mutableStateOf(StudioThemes.Obsidian)
        private set

    var uiScale by mutableFloatStateOf(1.0f)
        private set

    val Bg: Color get() = current.bg
    val Panel: Color get() = current.panel
    val PanelElevated: Color get() = current.panelElevated
    val Border: Color get() = current.border
    val TextPrimary: Color get() = current.textPrimary
    val TextMuted: Color get() = current.textMuted
    val AccentPrimary: Color get() = current.accentPrimary
    val AccentMcp: Color get() = current.accentMcp
    val StatusOk: Color get() = current.statusOk
    val StatusErr: Color get() = current.statusErr

    fun loadSaved(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        current = StudioThemes.findById(prefs.getString(KEY_THEME_ID, StudioThemes.Obsidian.id))
        uiScale = prefs.getFloat(KEY_UI_SCALE, 1.0f).coerceIn(MIN_UI_SCALE, MAX_UI_SCALE)
    }

    fun selectAndSave(context: Context, theme: StudioTheme) {
        current = theme
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_THEME_ID, theme.id)
            .apply()
    }

    fun setUiScaleAndSave(context: Context, scale: Float) {
        val clamped = ((scale.coerceIn(MIN_UI_SCALE, MAX_UI_SCALE)) * 100f).roundToInt() / 100f
        uiScale = clamped
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putFloat(KEY_UI_SCALE, clamped)
            .apply()
    }
}

@Composable
fun VoxnibTheme(content: @Composable () -> Unit) {
    val t = StudioColors.current
    val baseDensity = LocalDensity.current
    val scaledDensity = Density(
        density = baseDensity.density * StudioColors.uiScale,
        fontScale = baseDensity.fontScale
    )
    val scheme = if (t.isLight) {
        lightColorScheme(
            primary = t.accentPrimary,
            secondary = t.accentMcp,
            background = t.bg,
            surface = t.panel,
            surfaceVariant = t.panelElevated,
            onPrimary = Color.White,
            onSecondary = Color.White,
            onBackground = t.textPrimary,
            onSurface = t.textPrimary,
            outline = t.border
        )
    } else {
        darkColorScheme(
            primary = t.accentPrimary,
            secondary = t.accentMcp,
            background = t.bg,
            surface = t.panel,
            surfaceVariant = t.panelElevated,
            onPrimary = Color.White,
            onSecondary = Color(0xFF07131A),
            onBackground = t.textPrimary,
            onSurface = t.textPrimary,
            outline = t.border
        )
    }
    CompositionLocalProvider(LocalDensity provides scaledDensity) {
        MaterialTheme(
            colorScheme = scheme,
            content = content
        )
    }
}

@Composable
fun QuickTogglePill(
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(if (active) StudioColors.AccentPrimary.copy(alpha = 0.22f) else StudioColors.PanelElevated)
            .border(
                1.dp,
                if (active) StudioColors.AccentPrimary else StudioColors.Border,
                RoundedCornerShape(7.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (active) StudioColors.AccentPrimary else StudioColors.TextMuted,
            maxLines = 1
        )
    }
}

@Composable
fun ImmersiveDialogEffect() {
    val view = LocalView.current
    LaunchedEffect(view) {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@LaunchedEffect
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }
}
