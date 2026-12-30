package io.github.npv2k1.openskpower.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.github.npv2k1.openskpower.OpenSkPowerApp
import io.github.npv2k1.openskpower.data.ConnectionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

class OutputQuickTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
        val app = application as OpenSkPowerApp
        scope.launch {
            app.repository.refreshNow(includeExtended = false)
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val app = application as OpenSkPowerApp
        val state = app.repository.state.value
        val outputOn = state.status?.outputEnabled == true

        if (outputOn) {
            scope.launch {
                app.repository.setOutput(false)
                updateTile()
            }
            return
        }

        if (state.connectionState != ConnectionState.CONNECTED) {
            scope.launch {
                app.repository.refreshNow(includeExtended = false)
                updateTile()
            }
            return
        }

        if (app.repository.settings.value.confirmOutputOn) {
            val confirmIntent = Intent(this, ConfirmActionActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            launchConfirmActivity(confirmIntent)
        } else {
            scope.launch {
                app.repository.setOutput(true)
                updateTile()
            }
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun launchConfirmActivity(confirmIntent: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                PendingIntent.getActivity(
                    this,
                    401,
                    confirmIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(confirmIntent)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val app = application as OpenSkPowerApp
        val state = app.repository.state.value
        val status = state.status
        tile.label = "open-sk-power"
        when {
            state.connectionState != ConnectionState.CONNECTED || status == null -> {
                tile.state = Tile.STATE_UNAVAILABLE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = state.connectionState.labelVi
                }
            }
            status.outputEnabled -> {
                tile.state = Tile.STATE_ACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = String.format(Locale.US, "BẬT %.2fV %.2fA", status.outputVoltageV, status.outputCurrentA)
                }
            }
            else -> {
                tile.state = Tile.STATE_INACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = String.format(Locale.US, "TẮT (đặt %.2fV)", status.setVoltageV)
                }
            }
        }
        tile.updateTile()
    }
}
