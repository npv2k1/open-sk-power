package io.github.npv2k1.openskpower.service

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.lifecycleScope
import io.github.npv2k1.openskpower.OpenSkPowerApp
import io.github.npv2k1.openskpower.ui.components.ConfirmPowerActionDialog
import io.github.npv2k1.openskpower.ui.theme.OpenSkPowerTheme
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Lightweight dialog activity triggered by the Home Widget or Quick Settings Tile
 * when turning the power output ON requires user confirmation.
 */
class ConfirmActionActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as OpenSkPowerApp
        val state = app.repository.state.value
        val status = state.status
        val msg = if (status != null) {
            String.format(
                Locale.US,
                "Bạn sắp BẬT đầu ra nguồn %s với:\n• Áp đặt: %.2f V\n• Dòng đặt: %.3f A\n• Nhóm nhớ: M%d",
                state.activeDevice.name,
                status.setVoltageV,
                status.setCurrentA,
                status.activeMemoryGroup
            )
        } else {
            "Chưa đọc được thông số hiện tại của nguồn. Hãy mở app để kiểm tra trước khi bật đầu ra."
        }

        setContent {
            val settings by app.repository.settings.collectAsState()
            OpenSkPowerTheme(themeMode = settings.themeMode) {
                ConfirmPowerActionDialog(
                    title = "Xác nhận bật đầu ra",
                    message = msg,
                    confirmLabel = if (status != null) "Bật đầu ra" else "Đóng",
                    onConfirm = {
                        if (status != null) {
                            lifecycleScope.launch {
                                app.repository.setOutput(true)
                                PowerWidgetProvider.refreshWidgets(this@ConfirmActionActivity)
                                finish()
                            }
                        } else {
                            finish()
                        }
                    },
                    onDismiss = { finish() }
                )
            }
        }
    }
}
