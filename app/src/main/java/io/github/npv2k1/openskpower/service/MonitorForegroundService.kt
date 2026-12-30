package io.github.npv2k1.openskpower.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import io.github.npv2k1.openskpower.MainActivity
import io.github.npv2k1.openskpower.OpenSkPowerApp
import io.github.npv2k1.openskpower.R
import io.github.npv2k1.openskpower.data.AlertEvent
import io.github.npv2k1.openskpower.data.ConnectionState
import io.github.npv2k1.openskpower.data.PowerSupplyUiState
import kotlinx.coroutines.launch
import java.util.Locale

class MonitorForegroundService : LifecycleService() {
    private val notificationManager by lazy {
        getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    private var acquiredPolling = false

    override fun onCreate() {
        super.onCreate()
        ensureChannels(this)
        val app = application as OpenSkPowerApp
        app.repository.acquirePolling()
        acquiredPolling = true

        startForegroundCompat(buildMonitorNotification(app.repository.state.value))

        lifecycleScope.launch {
            app.repository.state.collect { state ->
                notificationManager.notify(MONITOR_NOTIFICATION_ID, buildMonitorNotification(state))
            }
        }
        lifecycleScope.launch {
            app.repository.alertEvents.collect { event ->
                postAlertNotification(event)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val app = application as OpenSkPowerApp
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TURN_OFF_OUTPUT -> {
                lifecycleScope.launch {
                    app.repository.setOutput(false)
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        if (acquiredPolling) {
            (application as OpenSkPowerApp).repository.releasePolling()
            acquiredPolling = false
        }
        super.onDestroy()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                MONITOR_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(MONITOR_NOTIFICATION_ID, notification)
        }
    }

    private fun buildMonitorNotification(state: PowerSupplyUiState): Notification {
        val status = state.status
        val title = when (state.connectionState) {
            ConnectionState.CONNECTED -> {
                val outTxt = if (status?.outputEnabled == true) "BẬT" else "TẮT"
                "${state.activeDevice.name} • $outTxt • ${status?.mode?.label ?: "—"}"
            }
            ConnectionState.STALE -> "${state.activeDevice.name} • Số cũ (mất kết nối)"
            else -> "${state.activeDevice.name} • ${state.connectionState.labelVi}"
        }
        val text = if (status != null) {
            String.format(
                Locale.US,
                "%.2f V  |  %.3f A  |  %.2f W  |  Vào %.2f V",
                status.outputVoltageV,
                status.outputCurrentA,
                status.outputPowerW,
                status.inputVoltageV
            )
        } else {
            "Chưa đọc được số liệu từ nguồn."
        }

        val openAppIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val turnOffIntent = PendingIntent.getService(
            this,
            101,
            Intent(this, MonitorForegroundService::class.java).apply { action = ACTION_TURN_OFF_OUTPUT },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            102,
            Intent(this, MonitorForegroundService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_MONITOR)
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "Tắt đầu ra", turnOffIntent)
            .addAction(0, "Dừng giám sát", stopIntent)
            .build()
    }

    private fun postAlertNotification(event: AlertEvent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
        }
        val openIntent = PendingIntent.getActivity(
            this,
            200 + event.type.ordinal,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_ALERT)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(event.title)
            .setContentText(event.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(event.message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        notificationManager.notify(ALERT_NOTIFICATION_BASE + event.type.ordinal, notif)
    }

    companion object {
        const val CHANNEL_MONITOR = "monitor_channel"
        const val CHANNEL_ALERT = "alert_channel"
        const val MONITOR_NOTIFICATION_ID = 1001
        const val ALERT_NOTIFICATION_BASE = 2000

        const val ACTION_TURN_OFF_OUTPUT = "io.github.npv2k1.openskpower.ACTION_TURN_OFF_OUTPUT"
        const val ACTION_STOP = "io.github.npv2k1.openskpower.ACTION_STOP_SERVICE"

        fun ensureChannels(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val monitor = NotificationChannel(
                CHANNEL_MONITOR,
                context.getString(R.string.channel_monitor_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.channel_monitor_desc)
            }
            val alert = NotificationChannel(
                CHANNEL_ALERT,
                context.getString(R.string.channel_alert_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.channel_alert_desc)
            }
            nm.createNotificationChannel(monitor)
            nm.createNotificationChannel(alert)
        }

        fun start(context: Context) {
            ensureChannels(context)
            ContextCompat.startForegroundService(context, Intent(context, MonitorForegroundService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, MonitorForegroundService::class.java))
        }
    }
}
