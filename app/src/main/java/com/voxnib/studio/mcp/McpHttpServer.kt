package com.voxnib.studio.mcp

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.UUID

/**
 * Lightweight Streamable HTTP MCP server bound strictly to 127.0.0.1 for Termux AI agents.
 */
class McpHttpServer(
    private val protocol: McpProtocol,
    private val port: Int,
    private val bearerToken: String
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val sessionId = UUID.randomUUID().toString()

    fun start() {
        val sock = ServerSocket(port, 32, InetAddress.getByName("127.0.0.1"))
        serverSocket = sock
        acceptJob = scope.launch {
            while (isActive && !sock.isClosed) {
                try {
                    val client = sock.accept()
                    launch { handleClient(client) }
                } catch (_: Exception) {
                    if (sock.isClosed) break
                }
            }
        }
    }

    fun stop() {
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        acceptJob?.cancel()
        scope.cancel()
    }

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 15_000
            val input = BufferedInputStream(client.getInputStream())
            val output = client.getOutputStream()

            val requestLine = readLineCrlf(input) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0].uppercase()
            val path = parts[1].substringBefore('?')

            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = readLineCrlf(input) ?: break
                if (line.isEmpty()) break
                val colon = line.indexOf(':')
                if (colon > 0) {
                    val k = line.substring(0, colon).trim().lowercase()
                    val v = line.substring(colon + 1).trim()
                    headers[k] = v
                }
            }

            if (bearerToken.isNotBlank()) {
                val auth = headers["authorization"].orEmpty()
                if (auth != "Bearer $bearerToken") {
                    writeHttp(output, 401, "Unauthorized", "application/json", """{"error":"Unauthorized"}""")
                    return
                }
            }

            val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 8 * 1024 * 1024) ?: 0
            val bodyBytes = ByteArray(contentLength)
            var readTotal = 0
            while (readTotal < contentLength) {
                val n = input.read(bodyBytes, readTotal, contentLength - readTotal)
                if (n <= 0) break
                readTotal += n
            }
            val body = String(bodyBytes, 0, readTotal, StandardCharsets.UTF_8)

            when {
                method == "GET" && path == "/health" -> {
                    writeHttp(output, 200, "OK", "application/json", protocol.getHealthJson(port))
                }

                method == "GET" && path == "/tools" -> {
                    writeHttp(output, 200, "OK", "application/json", protocol.getToolsJson())
                }

                method == "POST" && (path == "/mcp" || path == "/") -> {
                    val reply = protocol.handleJsonRpc(body)
                    if (reply == null) {
                        writeHttp(output, 202, "Accepted", "application/json", "", sessionId)
                    } else {
                        writeHttp(output, 200, "OK", "application/json", reply, sessionId)
                    }
                }

                method == "DELETE" && path == "/mcp" -> {
                    writeHttp(output, 200, "OK", "application/json", """{"closed":true}""", sessionId)
                }

                method == "OPTIONS" -> {
                    writeHttp(output, 204, "No Content", "text/plain", "")
                }

                else -> {
                    writeHttp(output, 404, "Not Found", "application/json", """{"error":"Not Found"}""")
                }
            }
        }
    }

    private fun readLineCrlf(input: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (baos.size() == 0) null else baos.toString(StandardCharsets.UTF_8.name())
            }
            if (b == '\n'.code) {
                val bytes = baos.toByteArray()
                val len = if (prev == '\r'.code && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, StandardCharsets.UTF_8)
            }
            baos.write(b)
            prev = b
        }
    }

    private fun writeHttp(
        out: OutputStream,
        code: Int,
        reason: String,
        contentType: String,
        body: String,
        mcpSessionId: String? = null
    ) {
        val payload = body.toByteArray(StandardCharsets.UTF_8)
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
        sb.append("Content-Type: ").append(contentType).append("; charset=utf-8\r\n")
        sb.append("Content-Length: ").append(payload.size).append("\r\n")
        sb.append("Connection: close\r\n")
        sb.append("Access-Control-Allow-Origin: *\r\n")
        sb.append("Access-Control-Allow-Headers: Content-Type, Authorization, Mcp-Session-Id\r\n")
        if (mcpSessionId != null) {
            sb.append("Mcp-Session-Id: ").append(mcpSessionId).append("\r\n")
        }
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(StandardCharsets.UTF_8))
        if (payload.isNotEmpty()) {
            out.write(payload)
        }
        out.flush()
    }
}
