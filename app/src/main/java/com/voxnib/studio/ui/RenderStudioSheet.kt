package com.voxnib.studio.ui

import android.graphics.Bitmap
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.voxnib.studio.engine.NativeVoxelEngine
import com.voxnib.studio.engine.RenderBloom
import com.voxnib.studio.storage.PathTracedTurntable
import com.voxnib.studio.storage.VoxelStorageExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RenderStudioSheet(
    vm: StudioViewModel,
    cameraPose: FloatArray,
    onSavePngBytes: (ByteArray) -> Unit,
    onSaveTurntableGif: (ByteArray) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var resolution by remember { mutableIntStateOf(512) }
    var samples by remember { mutableIntStateOf(16) }
    var bounces by remember { mutableIntStateOf(3) }
    var transparentBg by remember { mutableStateOf(false) }
    var exposure by remember { mutableStateOf(1.0f) }
    var bloom by remember { mutableStateOf(RenderBloom.SOFT) }
    var turntable by remember { mutableStateOf(false) }
    var turntableFrames by remember { mutableIntStateOf(12) }
    var rendering by remember { mutableStateOf(false) }
    var framesDone by remember { mutableIntStateOf(0) }
    var elapsedMs by remember { mutableLongStateOf(0L) }
    var renderedBytes by remember { mutableStateOf<ByteArray?>(null) }
    var turntableGifBytes by remember { mutableStateOf<ByteArray?>(null) }
    var previewBitmap by remember { mutableStateOf<ImageBitmap?>(null) }

    fun traceOne(
        pose: FloatArray,
        res: Int,
        spp: Int,
        bnc: Int,
        tod: Int,
        trans: Boolean,
        expo: Float,
        bloomStrength: Float
    ): IntArray = NativeVoxelEngine.renderPathTraced(
        width = res,
        height = res,
        samples = spp,
        bounces = bnc,
        camX = pose[0], camY = pose[1], camZ = pose[2],
        targetX = pose[3], targetY = pose[4], targetZ = pose[5],
        timeOfDay = tod,
        transparentBg = trans,
        exposure = expo,
        bloomStrength = bloomStrength
    )

    fun triggerRender() {
        if (rendering) return
        rendering = true
        framesDone = 0
        val res = resolution
        val spp = samples
        val bnc = bounces
        val tod = vm.viewportConfig.timeOfDay.ordinal
        val trans = transparentBg
        val expo = exposure
        val bloomStrength = bloom.strength
        val asTurntable = turntable
        val frameCount = turntableFrames
        scope.launch {
            val t0 = System.currentTimeMillis()
            if (!asTurntable) {
                val pair = withContext(Dispatchers.Default) {
                    val argb = traceOne(cameraPose, res, spp, bnc, tod, trans, expo, bloomStrength)
                    val png = VoxelStorageExporter.encodePngBytes(argb, res, res)
                    val bmp = Bitmap.createBitmap(argb, res, res, Bitmap.Config.ARGB_8888)
                    png to bmp
                }
                elapsedMs = System.currentTimeMillis() - t0
                renderedBytes = pair.first
                turntableGifBytes = null
                previewBitmap = pair.second.asImageBitmap()
                framesDone = 1
            } else {
                val out = withContext(Dispatchers.Default) {
                    val acc = ArrayList<IntArray>(frameCount)
                    for (i in 0 until frameCount) {
                        val pose = PathTracedTurntable.orbitPose(
                            cameraPose,
                            (2.0 * PI * i / frameCount).toFloat()
                        )
                        acc.add(traceOne(pose, res, spp, bnc, tod, trans, expo, bloomStrength))
                        withContext(Dispatchers.Main.immediate) { framesDone = i + 1 }
                    }
                    val gif = PathTracedTurntable.encodeGif(res, res, acc, 90)
                    gif to Bitmap.createBitmap(acc.first(), res, res, Bitmap.Config.ARGB_8888)
                }
                elapsedMs = System.currentTimeMillis() - t0
                renderedBytes = null
                turntableGifBytes = out.first
                previewBitmap = out.second.asImageBitmap()
            }
            rendering = false
        }
    }

    LaunchedEffect(Unit) {
        triggerRender()
    }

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
                Column {
                    Text("Cycles Path-Traced Render", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text(
                        if (rendering) {
                            if (turntable) "Turntable ${framesDone}/${turntableFrames} frames…"
                            else "Tracing rays (${samples} spp)…"
                        } else if (elapsedMs > 0) {
                            "${resolution}×${resolution} · ${samples} spp · ${bounces} bounces · ${elapsedMs}ms" +
                                if (turntable) " · ${turntableFrames} frames" else ""
                        } else {
                            "Ready"
                        },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = StudioColors.AccentMcp
                    )
                }
                Button(
                    onClick = { triggerRender() },
                    enabled = !rendering,
                    colors = ButtonDefaults.buttonColors(containerColor = StudioColors.AccentPrimary)
                ) {
                    Text(if (rendering) "Rendering…" else "Render", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(10.dp))

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(StudioColors.Bg)
                    .border(1.dp, StudioColors.Border, RoundedCornerShape(10.dp))
            ) {
                val bmp = previewBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = "Path Traced Render",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.matchParentSize()
                    )
                }
                if (rendering) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .matchParentSize()
                            .background(StudioColors.Bg.copy(alpha = 0.55f))
                    ) {
                        CircularProgressIndicator(color = StudioColors.AccentMcp, modifier = Modifier.size(36.dp))
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Text("Resolution", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = StudioColors.TextMuted)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(384, 512, 768, 1024).forEach { r ->
                    OptionChip("${r}px", resolution == r, Modifier.weight(1f)) { resolution = r }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text("Samples (SPP — Higher = Cleaner Shadows & GI)", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = StudioColors.TextMuted)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(4, 8, 16, 32, 64).forEach { s ->
                    OptionChip("${s}", samples == s, Modifier.weight(1f)) { samples = s }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text("Light Bounces", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = StudioColors.TextMuted)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(2, 3, 4).forEach { b ->
                    OptionChip("$b Bounces", bounces == b, Modifier.weight(1f)) { bounces = b }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text("Exposure", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = StudioColors.TextMuted)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(0.8f to "0.8x", 1.0f to "1.0x", 1.25f to "1.25x").forEach { (value, label) ->
                    OptionChip(label, exposure == value, Modifier.weight(1f)) { exposure = value }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text("Bloom", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = StudioColors.TextMuted)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                RenderBloom.entries.forEach { mode ->
                    OptionChip(mode.label, bloom == mode, Modifier.weight(1f)) { bloom = mode }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text("Render Mode", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = StudioColors.TextMuted)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                OptionChip("Single", !turntable, Modifier.weight(1f)) {
                    turntable = false
                    turntableGifBytes = null
                }
                OptionChip("Turntable", turntable, Modifier.weight(1f)) { turntable = true }
            }
            if (turntable) {
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(8, 12, 16).forEach { n ->
                        OptionChip("$n frames", turntableFrames == n, Modifier.weight(1f)) {
                            turntableFrames = n
                            turntableGifBytes = null
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text("Background", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = StudioColors.TextMuted)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                OptionChip("Sky", !transparentBg, Modifier.weight(1f)) { transparentBg = false }
                OptionChip("Transparent", transparentBg, Modifier.weight(1f)) { transparentBg = true }
            }

            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = { renderedBytes?.let { onSavePngBytes(it) } },
                enabled = renderedBytes != null && !rendering,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Save Rendered PNG", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            if (turntable) {
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { turntableGifBytes?.let { onSaveTurntableGif(it) } },
                    enabled = turntableGifBytes != null && !rendering,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val kb = turntableGifBytes?.size?.div(1024)
                    Text(
                        if (kb != null) "Save Turntable GIF ($kb KB)" else "Save Turntable GIF",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun OptionChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(7.dp))
            .background(if (selected) StudioColors.AccentMcp.copy(alpha = 0.22f) else StudioColors.PanelElevated)
            .border(1.dp, if (selected) StudioColors.AccentMcp else StudioColors.Border, RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp)
    ) {
        Text(
            label,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = if (selected) StudioColors.AccentMcp else StudioColors.TextPrimary
        )
    }
}
