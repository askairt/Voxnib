package com.voxnib.studio.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.voxnib.studio.ai.AiChatViewModel
import com.voxnib.studio.ai.AiVerbosity
import com.voxnib.studio.ai.ChatMessage
import com.voxnib.studio.ai.ChatRole
import com.voxnib.studio.ai.ThinkingTextFormatter
import com.voxnib.studio.ai.ToolCallRecord
import com.voxnib.studio.ai.ToolCallStatus
import com.voxnib.studio.mcp.McpBridgeService

private val STARTER_PROMPTS = listOf(
    "Cozy isometric room",
    "Stylized voxel knight",
    "Glowing treasure chest",
    "Floating island tree"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiChatSheet(
    chatVm: AiChatViewModel,
    onDismiss: () -> Unit
) {
    var showSettings by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var attachRender by remember { mutableStateOf(false) }

    if (showSettings) {
        AiSettingsSheet(vm = chatVm, onDismiss = { showSettings = false })
        return
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()
    val messages = chatVm.messages
    val usage = chatVm.sessionUsage
    val toolCount = McpBridgeService.protocol.toolCount

    // Keep the screen awake while a long AI/streaming run is active so Android doesn't drop the socket.
    val view = LocalView.current
    DisposableEffect(view, chatVm.isRunning) {
        val prev = view.keepScreenOn
        if (chatVm.isRunning) view.keepScreenOn = true
        onDispose { view.keepScreenOn = prev }
    }

    // Follow the newest message, but only at coarse text buckets: keying on the exact length
    // restarted the scroll animation on every streamed delta and caused visible jank.
    val lastMsg = messages.lastOrNull()
    val textBucket = (lastMsg?.text?.length ?: 0) / 240
    LaunchedEffect(messages.size, textBucket, lastMsg?.toolCalls?.size, lastMsg?.isPending) {
        if (messages.isEmpty()) return@LaunchedEffect
        val info = listState.layoutInfo
        val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: info.totalItemsCount
        val nearBottom = info.totalItemsCount == 0 || lastVisible >= messages.size - 2
        if (nearBottom) {
            runCatching { listState.scrollToItem(messages.size - 1) }
        }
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
                .fillMaxHeight(0.92f)
                .padding(horizontal = 12.dp)
        ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = StudioColors.AccentPrimary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("Voxnib AI", fontWeight = FontWeight.Bold, fontSize = 15.sp)

                Spacer(Modifier.width(8.dp))

                // Active model pill -> opens settings
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(StudioColors.PanelElevated)
                        .border(1.dp, StudioColors.Border, RoundedCornerShape(12.dp))
                        .clickable { showSettings = true }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        chatVm.settings.model.ifBlank { "Select model" },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = StudioColors.AccentMcp,
                        maxLines = 1,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("⚙", fontSize = 11.sp, color = StudioColors.TextMuted)
                }

                IconButton(
                    onClick = { chatVm.clearChat() },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        Icons.Default.DeleteSweep,
                        contentDescription = "Clear chat",
                        tint = StudioColors.TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Token counter
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 6.dp)
            ) {
                Text(
                    "in ${usage.promptTokens} / out ${usage.completionTokens} / total ${usage.totalTokens} tok",
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = StudioColors.TextMuted
                )
                Spacer(Modifier.weight(1f))
                if (chatVm.settings.proMode) {
                    Text(
                        "PRO",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp,
                        color = StudioColors.AccentPrimary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(StudioColors.AccentPrimary.copy(alpha = 0.18f))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    if (chatVm.settings.compactToolSet && !chatVm.settings.proMode) "compact tools" else "full tools",
                    fontSize = 10.sp,
                    color = StudioColors.TextMuted
                )
            }

            // Messages
            LazyColumn(
                state = listState,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                if (messages.isEmpty()) {
                    item(key = "starters") {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp)
                        ) {
                            Text(
                                "Describe a 3D voxel model or animation — Voxnib AI drives the live viewport through $toolCount in-process MCP tools.",
                                fontSize = 12.sp,
                                color = StudioColors.TextMuted
                            )
                            StarterChipsRow { prompt -> chatVm.send(prompt) }
                            if (chatVm.settings.apiKey.isBlank() && !chatVm.settings.isLocalEndpoint()) {
                                Text(
                                    "Tip: tap the model pill to add your API key (encrypted with Android Keystore).",
                                    fontSize = 11.sp,
                                    color = StudioColors.AccentPrimary
                                )
                            }
                        }
                    }
                }

                items(messages, key = { it.id }) { msg ->
                    ChatBubble(
                        msg = msg,
                        showThinking = chatVm.settings.showThinking,
                        verbosity = chatVm.settings.verbosity
                    )
                }
            }

            chatVm.errorMessage?.let { err ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(StudioColors.StatusErr.copy(alpha = 0.12f))
                        .border(1.dp, StudioColors.StatusErr.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Text(
                        err,
                        fontSize = 11.sp,
                        color = StudioColors.StatusErr,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        "Dismiss",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = StudioColors.TextPrimary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { chatVm.clearError() }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            // Composer
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("Describe a 3D model, scene or edit…", fontSize = 12.sp) },
                    maxLines = 4,
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp),
                    modifier = Modifier.weight(1f)
                )
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val sendEnabled = !chatVm.isRunning && input.isNotBlank()
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(
                                if (chatVm.isRunning) StudioColors.StatusErr
                                else if (sendEnabled) StudioColors.AccentPrimary
                                else StudioColors.PanelElevated
                            )
                            .clickable(enabled = chatVm.isRunning || sendEnabled) {
                                if (chatVm.isRunning) {
                                    chatVm.stop()
                                } else {
                                    val text = input
                                    input = ""
                                    chatVm.send(text, attachViewportPng = attachRender)
                                }
                            }
                    ) {
                        when {
                            chatVm.isRunning -> Icon(
                                Icons.Default.Stop,
                                contentDescription = "Stop",
                                tint = StudioColors.TextPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                            else -> Icon(
                                Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Send",
                                tint = if (sendEnabled) StudioColors.TextPrimary else StudioColors.TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                val attachModifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (attachRender) StudioColors.AccentMcp.copy(alpha = 0.18f) else StudioColors.PanelElevated
                    )
                    .border(
                        1.dp,
                        if (attachRender) StudioColors.AccentMcp else StudioColors.Border,
                        RoundedCornerShape(12.dp)
                    )
                    .clickable { attachRender = !attachRender }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = attachModifier) {
                    Icon(
                        Icons.Default.Image,
                        contentDescription = null,
                        tint = if (attachRender) StudioColors.AccentMcp else StudioColors.TextMuted,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (attachRender) "3D render PNG attached" else "Attach 3D render PNG",
                        fontSize = 11.sp,
                        color = if (attachRender) StudioColors.AccentMcp else StudioColors.TextMuted
                    )
                }
                if (messages.isNotEmpty()) {
                    StarterChipsRow(compact = true, scrollable = false) { prompt -> chatVm.send(prompt) }
                }
            }

            Spacer(Modifier.height(72.dp))
        }
    }
}

@Composable
private fun StarterChipsRow(
    compact: Boolean = false,
    scrollable: Boolean = true,
    onPick: (String) -> Unit
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = if (scrollable) Modifier.horizontalScroll(rememberScrollState()) else Modifier
    ) {
        STARTER_PROMPTS.forEach { prompt ->
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(StudioColors.PanelElevated)
                    .border(1.dp, StudioColors.Border, RoundedCornerShape(12.dp))
                    .clickable { onPick(prompt) }
                    .padding(horizontal = if (compact) 8.dp else 10.dp, vertical = if (compact) 4.dp else 8.dp)
            ) {
                Text(
                    prompt,
                    fontSize = if (compact) 11.sp else 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = StudioColors.TextPrimary
                )
            }
        }
    }
}

@Composable
private fun ChatBubble(
    msg: ChatMessage,
    showThinking: Boolean,
    verbosity: AiVerbosity
) {
    val isUser = msg.role == ChatRole.USER
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .widthIn(max = 320.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    when {
                        isUser -> StudioColors.AccentPrimary.copy(alpha = 0.16f)
                        msg.isError -> StudioColors.StatusErr.copy(alpha = 0.12f)
                        else -> StudioColors.PanelElevated
                    }
                )
                .border(
                    1.dp,
                    when {
                        isUser -> StudioColors.AccentPrimary.copy(alpha = 0.5f)
                        msg.isError -> StudioColors.StatusErr.copy(alpha = 0.5f)
                        else -> StudioColors.Border
                    },
                    RoundedCornerShape(12.dp)
                )
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            if (showThinking && msg.reasoning.isNotBlank()) {
                ThinkingSection(msg.reasoning, streaming = msg.isPending)
            }
            if (msg.text.isNotBlank()) {
                Text(
                    msg.text,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = if (msg.isError) StudioColors.StatusErr else StudioColors.TextPrimary
                )
            }
            msg.pngBytes?.let { bytes ->
                Spacer(Modifier.height(2.dp))
                RenderPreview(bytes, Modifier.size(112.dp))
            }
            if (msg.toolCalls.isNotEmpty()) {
                ToolCallSection(msg.toolCalls, defaultExpanded = verbosity == AiVerbosity.VERBOSE)
            }
            if (msg.isPending && msg.text.isBlank() && msg.toolCalls.isEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        color = StudioColors.AccentMcp,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Thinking…", fontSize = 11.sp, color = StudioColors.TextMuted)
                }
            }
        }
    }
}

@Composable
private fun ThinkingSection(reasoning: String, streaming: Boolean) {
    var expanded by remember { mutableStateOf(false) }
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(StudioColors.Bg.copy(alpha = 0.55f))
            .border(1.dp, StudioColors.Border, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
        ) {
            Text(
                if (streaming) "Thinking… (${reasoning.length} chars)" else "Thinking (${reasoning.length} chars)",
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = StudioColors.TextMuted,
                modifier = Modifier.weight(1f)
            )
            Icon(
                if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (expanded) "Collapse thinking" else "Expand thinking",
                tint = StudioColors.TextMuted,
                modifier = Modifier.size(14.dp)
            )
        }
        if (expanded) {
            if (streaming) {
                // Live view: only the newest window is laid out, pinned to the bottom.
                val chunks = remember(reasoning) {
                    ThinkingTextFormatter.chunk(
                        ThinkingTextFormatter.windowForStreaming(reasoning),
                        ThinkingTextFormatter.CHUNK_CHARS
                    )
                }
                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 200.dp)
                        .verticalScroll(rememberScrollState(), reverseScrolling = true)
                ) {
                    chunks.forEach { chunk ->
                        Text(
                            chunk,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp,
                            lineHeight = 14.sp,
                            color = StudioColors.TextMuted
                        )
                    }
                }
                Text(
                    "Streaming · showing latest ${ThinkingTextFormatter.STREAM_WINDOW_CHARS} chars",
                    fontSize = 9.sp,
                    color = StudioColors.TextMuted.copy(alpha = 0.8f)
                )
            } else {
                // Finished: virtualize the chunked text so 10k+ chars stay smooth.
                val chunks = remember(reasoning) {
                    ThinkingTextFormatter.chunk(reasoning, ThinkingTextFormatter.CHUNK_CHARS)
                }
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                ) {
                    items(chunks) { chunk ->
                        Text(
                            chunk,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp,
                            lineHeight = 14.sp,
                            color = StudioColors.TextMuted
                        )
                    }
                }
            }
        } else if (streaming) {
            // Collapsed live tail: bounded to a few lines so the bubble never grows while streaming.
            val preview = remember(reasoning) { ThinkingTextFormatter.tail(reasoning) }
            Text(
                preview,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.5.sp,
                lineHeight = 14.sp,
                color = StudioColors.TextMuted,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ToolCallSection(records: List<ToolCallRecord>, defaultExpanded: Boolean = false) {
    var expanded by remember(defaultExpanded) { mutableStateOf(defaultExpanded) }
    val failed = records.count { it.status == ToolCallStatus.ERROR }
    val running = records.count { it.status == ToolCallStatus.RUNNING }

    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(StudioColors.Bg.copy(alpha = 0.6f))
                .clickable { expanded = !expanded }
                .padding(horizontal = 6.dp, vertical = 4.dp)
        ) {
            Text(
                "Tools (${records.size})" + if (failed > 0) " · $failed failed" else if (running > 0) " · running" else "",
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = when {
                    failed > 0 -> StudioColors.StatusErr
                    running > 0 -> StudioColors.AccentMcp
                    else -> StudioColors.StatusOk
                }
            )
            Spacer(Modifier.width(4.dp))
            Icon(
                if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (expanded) "Collapse tool calls" else "Expand tool calls",
                tint = StudioColors.TextMuted,
                modifier = Modifier.size(14.dp)
            )
        }
        if (expanded) {
            records.forEach { rec ->
                ToolCallPill(rec)
            }
        }
    }
}

@Composable
private fun ToolCallPill(rec: ToolCallRecord) {
    val dotColor = when (rec.status) {
        ToolCallStatus.RUNNING -> StudioColors.AccentMcp
        ToolCallStatus.OK -> StudioColors.StatusOk
        ToolCallStatus.ERROR -> StudioColors.StatusErr
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(StudioColors.Bg)
            .border(1.dp, StudioColors.Border, RoundedCornerShape(8.dp))
            .padding(horizontal = 6.dp, vertical = 5.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                rec.name,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                color = StudioColors.TextPrimary
            )
            Spacer(Modifier.width(6.dp))
            Text(
                when (rec.status) {
                    ToolCallStatus.RUNNING -> "running…"
                    ToolCallStatus.OK -> "ok"
                    ToolCallStatus.ERROR -> "failed"
                },
                fontSize = 10.sp,
                color = dotColor
            )
        }
        if (rec.argsJson.isNotBlank() && rec.argsJson != "{}") {
            Text(
                rec.argsJson.take(160),
                fontFamily = FontFamily.Monospace,
                fontSize = 9.5.sp,
                color = StudioColors.TextMuted,
                maxLines = 2
            )
        }
        if (rec.status != ToolCallStatus.RUNNING && rec.resultPreview.isNotBlank()) {
            Text(
                rec.resultPreview.take(220),
                fontSize = 10.sp,
                color = if (rec.status == ToolCallStatus.ERROR) StudioColors.StatusErr else StudioColors.TextPrimary,
                maxLines = 4
            )
        }
        rec.pngBytes?.let { bytes ->
            Spacer(Modifier.height(2.dp))
            RenderPreview(bytes, Modifier.size(96.dp))
        }
    }
}

@Composable
private fun RenderPreview(bytes: ByteArray, modifier: Modifier = Modifier) {
    val bitmap = remember(bytes) {
        runCatching {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = "Rendered 3D voxel preview",
            filterQuality = FilterQuality.Medium,
            contentScale = ContentScale.Fit,
            modifier = modifier
                .clip(RoundedCornerShape(6.dp))
                .border(1.dp, StudioColors.Border, RoundedCornerShape(6.dp))
        )
    }
}
