package com.voxnib.studio.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import com.voxnib.studio.mcp.McpBridgeService
import com.voxnib.studio.mcp.McpBridgeState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun McpBridgeSheet(
    vm: StudioViewModel,
    onRequestStartBridge: (port: Int, token: String) -> Unit,
    onStopBridge: () -> Unit,
    onOpenAiChat: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val state = vm.mcpState
    var portText by remember(state.port) { mutableStateOf(state.port.toString()) }
    var tokenText by remember(state.bearerToken) { mutableStateOf(state.bearerToken) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = StudioColors.Panel,
        contentColor = StudioColors.TextPrimary
    ) {
        ImmersiveDialogEffect()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            val toolCount = McpBridgeService.protocol.toolCount
            // Shortcut: built-in AI chat drives the same MCP tools in-process, no Termux needed.
            OutlinedButton(
                onClick = { onOpenAiChat() },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = StudioColors.AccentPrimary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "Open In-App AI Chat",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    color = StudioColors.TextPrimary
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "$toolCount tools · No Termux",
                    fontSize = 10.sp,
                    color = StudioColors.TextMuted
                )
            }
            Spacer(Modifier.height(10.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(if (state.running) StudioColors.StatusOk else StudioColors.TextMuted)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (state.running) "Termux MCP Bridge Running" else "Termux MCP Bridge Stopped",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                }
                Button(
                    onClick = {
                        if (state.running) {
                            onStopBridge()
                        } else {
                            val port = portText.toIntOrNull()?.coerceIn(1024, 65535)
                                ?: McpBridgeState.DEFAULT_PORT
                            onRequestStartBridge(port, tokenText.trim())
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.running) StudioColors.StatusErr else StudioColors.AccentMcp
                    )
                ) {
                    Text(if (state.running) "Stop" else "Start", fontWeight = FontWeight.Bold)
                }
            }

            state.error?.let { err ->
                Spacer(Modifier.height(6.dp))
                Text("Error: $err", color = StudioColors.StatusErr, fontSize = 12.sp)
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it.filter(Char::isDigit).take(5) },
                    label = { Text("Port (127.0.0.1)") },
                    singleLine = true,
                    enabled = !state.running,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = tokenText,
                    onValueChange = { tokenText = it },
                    label = { Text("Bearer Token (opt)") },
                    singleLine = true,
                    enabled = !state.running,
                    modifier = Modifier.weight(1.4f)
                )
            }

            Spacer(Modifier.height(10.dp))
            val effectivePort = portText.toIntOrNull()?.coerceIn(1024, 65535) ?: McpBridgeState.DEFAULT_PORT
            val endpoint = "http://127.0.0.1:$effectivePort/mcp"

            Text(
                "Endpoint: $endpoint  ·  $toolCount tools",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = StudioColors.AccentMcp
            )

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        val cfg = buildTermuxMcpConfig(endpoint, tokenText.trim())
                        copyToClipboard(context, "Voxnib MCP Config", cfg)
                        vm.showStatus("Copied Termux MCP config")
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.ContentCopy, null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copy Config", fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = {
                        val prompt = buildAgentPrompt(endpoint, tokenText.trim(), toolCount)
                        copyToClipboard(context, "Voxnib Agent Prompt", prompt)
                        vm.showStatus("Copied AI Agent prompt")
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.ContentCopy, null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Agent Prompt", fontSize = 12.sp)
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Live MCP Logs (${vm.mcpLogs.size})", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                IconButton(onClick = { vm.clearMcpLogs() }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.DeleteSweep, "Clear Logs", tint = StudioColors.TextMuted, modifier = Modifier.size(18.dp))
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(StudioColors.Bg)
                    .border(1.dp, StudioColors.Border, RoundedCornerShape(8.dp))
                    .padding(8.dp)
            ) {
                if (vm.mcpLogs.isEmpty()) {
                    Text(
                        "No MCP requests yet. Start the bridge and connect from Termux.",
                        fontSize = 11.sp,
                        color = StudioColors.TextMuted,
                        modifier = Modifier.align(Alignment.Center)
                    )
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(vm.mcpLogs) { log ->
                            Text(
                                "${log.timestamp}  [${log.tool}] ${log.summary}",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                color = if (log.ok) StudioColors.StatusOk else StudioColors.StatusErr
                            )
                        }
                    }
                }
            }
            // Gesture-bar clearance so the primary controls are never blocked.
            Spacer(Modifier.height(72.dp))
        }
    }
}

private fun buildTermuxMcpConfig(endpoint: String, token: String): String {
    val authHeader = if (token.isNotBlank()) {
        ",\n      \"headers\": { \"Authorization\": \"Bearer $token\" }"
    } else ""
    return """{
  "mcpServers": {
    "voxnib": {
      "type": "http",
      "url": "$endpoint"$authHeader
    }
  }
}"""
}

private fun buildAgentPrompt(endpoint: String, token: String, toolCount: Int): String {
    val auth = if (token.isNotBlank()) " with header Authorization: Bearer $token" else ""
    return "Voxnib 3D Voxel Studio MCP ($toolCount tools) is running at $endpoint$auth. " +
        "Call `tools/list` to inspect all 3D sculpting tools, use `batch_calls` for multi-step builds in 1 undo step, " +
        "and use `render_view` with yaw/pitch angles to visually verify your 3D voxel model."
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val mgr = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    mgr.setPrimaryClip(ClipData.newPlainText(label, text))
}
