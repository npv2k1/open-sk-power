package io.github.npv2k1.openskpower.service

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import io.github.npv2k1.openskpower.MainActivity
import io.github.npv2k1.openskpower.OpenSkPowerApp
import io.github.npv2k1.openskpower.R
import io.github.npv2k1.openskpower.data.ConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Locale

class PowerWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateAllWidgets(context, appWidgetManager, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_TOGGLE_OUTPUT -> {
                val app = context.applicationContext as OpenSkPowerApp
                val state = app.repository.state.value
                val outputOn = state.status?.outputEnabled == true
                if (outputOn || state.connectionState != ConnectionState.CONNECTED) {
                    // Always 1-tap OFF!
                    val pending = goAsync()
                    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                        try {
                            app.repository.setOutput(false)
                            refreshWidgets(context)
                        } finally {
                            pending.finish()
                        }
                    }
                } else {
                    if (app.repository.settings.value.confirmOutputOn) {
                        val confirmIntent = Intent(context, ConfirmActionActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        }
                        context.startActivity(confirmIntent)
                    } else {
                        val pending = goAsync()
                        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                            try {
                                app.repository.setOutput(true)
                                refreshWidgets(context)
                            } finally {
                                pending.finish()
                            }
                        }
                    }
                }
            }
            ACTION_REFRESH -> {
                val app = context.applicationContext as OpenSkPowerApp
                val pending = goAsync()
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        app.repository.refreshNow(includeExtended = false)
                        refreshWidgets(context)
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_TOGGLE_OUTPUT = "io.github.npv2k1.openskpower.WIDGET_TOGGLE_OUTPUT"
        const val ACTION_REFRESH = "io.github.npv2k1.openskpower.WIDGET_REFRESH"

        fun refreshWidgets(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, PowerWidgetProvider::class.java))
            if (ids.isNotEmpty()) {
                updateAllWidgets(context, mgr, ids)
            }
        }

        private fun updateAllWidgets(context: Context, mgr: AppWidgetManager, ids: IntArray) {
            val app = context.applicationContext as OpenSkPowerApp
            val state = app.repository.state.value
            val status = state.status
            val title = "${state.activeDevice.name} • ${
                when {
                    state.connectionState != ConnectionState.CONNECTED -> state.connectionState.labelVi
                    status?.outputEnabled == true -> "BẬT (${status.mode.label})"
                    else -> "TẮT"
                }
            }"
            val metrics = if (status != null) {
                String.format(
                    Locale.US,
                    "%.2f V   %.3f A   %.2f W",
                    status.outputVoltageV,
                    status.outputCurrentA,
                    status.outputPowerW
                )
            } else {
                "— V   — A   — W"
            }
            val btnLabel = if (status?.outputEnabled == true) "TẮT" else "BẬT"

            val openIntent = PendingIntent.getActivity(
                context, 300,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val toggleIntent = PendingIntent.getBroadcast(
                context, 301,
                Intent(context, PowerWidgetProvider::class.java).apply { action = ACTION_TOGGLE_OUTPUT },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val refreshIntent = PendingIntent.getBroadcast(
                context, 302,
                Intent(context, PowerWidgetProvider::class.java).apply { action = ACTION_REFRESH },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            for (id in ids) {
                val rv = RemoteViews(context.packageName, R.layout.widget_power).apply {
                    setTextViewText(R.id.widget_title, title)
                    setTextViewText(R.id.widget_metrics, metrics)
                    setTextViewText(R.id.widget_toggle_btn, btnLabel)
                    setOnClickPendingIntent(R.id.widget_root, openIntent)
                    setOnClickPendingIntent(R.id.widget_toggle_btn, toggleIntent)
                    setOnClickPendingIntent(R.id.widget_refresh_btn, refreshIntent)
                }
                mgr.updateAppWidget(id, rv)
            }
        }
    }
}
