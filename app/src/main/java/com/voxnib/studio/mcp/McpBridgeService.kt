package com.voxnib.studio.mcp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.voxnib.studio.BuildConfig
import com.voxnib.studio.MainActivity
import com.voxnib.studio.engine.NativeVoxelEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class McpBridgeState(
    val running: Boolean = false,
    val port: Int = DEFAULT_PORT,
    val bearerToken: String = "",
    val error: String? = null
) {
    companion object {
        const val DEFAULT_PORT = 38422
    }
}

class McpBridgeService : Service() {

    private var server: McpHttpServer? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopServer()
            stopSelf()
            return START_NOT_STICKY
        }

        val port = intent?.getIntExtra(EXTRA_PORT, McpBridgeState.DEFAULT_PORT)
            ?: McpBridgeState.DEFAULT_PORT
        val token = intent?.getStringExtra(EXTRA_TOKEN).orEmpty()

        ensureChannel()
        val notification = buildNotification(port)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        startServer(port, token)
        return START_STICKY
    }

    private fun startServer(port: Int, token: String) {
        stopServer()
        try {
            val s = McpHttpServer(protocol, port, token)
            s.start()
            server = s
            _state.value = McpBridgeState(running = true, port = port, bearerToken = token, error = null)
        } catch (e: Exception) {
            _state.value = McpBridgeState(running = false, port = port, bearerToken = token, error = e.message)
            stopSelf()
        }
    }

    private fun stopServer() {
        server?.stop()
        server = null
        val cur = _state.value
        _state.value = cur.copy(running = false)
    }

    override fun onDestroy() {
        stopServer()
        super.onDestroy()
    }

    private fun ensureChannel() {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Voxnib Termux MCP Bridge",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps the local 127.0.0.1 Voxnib MCP server alive while switching to Termux."
            }
            mgr.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(port: Int): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, McpBridgeService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE
        )

        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Voxnib MCP Bridge Active")
            .setContentText("Listening on http://127.0.0.1:$port/mcp")
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentIntent(openIntent)
            .addAction(
                Notification.Action.Builder(null, "Stop", stopIntent).build()
            )
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "voxnib_mcp_bridge"
        private const val NOTIFICATION_ID = 4301
        const val ACTION_START = "com.voxnib.studio.action.START_MCP"
        const val ACTION_STOP = "com.voxnib.studio.action.STOP_MCP"
        const val EXTRA_PORT = "port"
        const val EXTRA_TOKEN = "token"

        val protocol: McpProtocol by lazy {
            McpProtocol(NativeVoxelEngine, serverVersion = BuildConfig.VERSION_NAME)
        }

        private val _state = MutableStateFlow(McpBridgeState())
        val state: StateFlow<McpBridgeState> = _state.asStateFlow()

        fun start(context: Context, port: Int, token: String) {
            val intent = Intent(context, McpBridgeService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_PORT, port)
                putExtra(EXTRA_TOKEN, token)
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, McpBridgeService::class.java).apply {
                    action = ACTION_STOP
                }
            )
        }
    }
}
