package com.voxnib.studio.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@Composable
fun SplashOverlay(
    onFinished: () -> Unit
) {
    val enterScale = remember { Animatable(0.86f) }
    val alpha = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        enterScale.animateTo(1f, animationSpec = tween(320, easing = FastOutSlowInEasing))
        delay(520)
        alpha.animateTo(0f, animationSpec = tween(240))
        onFinished()
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { this.alpha = alpha.value }
            .background(StudioColors.Bg)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                onFinished()
            }
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.graphicsLayer {
                scaleX = enterScale.value
                scaleY = enterScale.value
            }
        ) {
            VoxelCubeEmblem(modifier = Modifier.size(104.dp))
            Spacer(Modifier.height(18.dp))
            Text(
                text = "Voxnib",
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold,
                color = StudioColors.TextPrimary,
                letterSpacing = 1.sp
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "VOXEL STUDIO · MCP",
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                color = StudioColors.AccentMcp,
                letterSpacing = 2.sp
            )
        }
    }
}

@Composable
private fun VoxelCubeEmblem(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w * 0.5f
        val cy = h * 0.5f
        val r = w * 0.36f
        val dy = r * 0.56f
        val dx = r * 0.86f

        val top = Path().apply {
            moveTo(cx, cy - r)
            lineTo(cx + dx, cy - dy)
            lineTo(cx, cy)
            lineTo(cx - dx, cy - dy)
            close()
        }
        val left = Path().apply {
            moveTo(cx - dx, cy - dy)
            lineTo(cx, cy)
            lineTo(cx, cy + r)
            lineTo(cx - dx, cy + dy)
            close()
        }
        val right = Path().apply {
            moveTo(cx, cy)
            lineTo(cx + dx, cy - dy)
            lineTo(cx + dx, cy + dy)
            lineTo(cx, cy + r)
            close()
        }

        drawPath(top, Color(0xFFFF8A65))
        drawPath(left, Color(0xFFFF6B4A))
        drawPath(right, Color(0xFF38BDF8))
    }
}
