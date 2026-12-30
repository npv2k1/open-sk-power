package io.github.npv2k1.openskpower.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.npv2k1.openskpower.data.CommandLogEntry
import io.github.npv2k1.openskpower.data.PowerSupplyUiState
import io.github.npv2k1.openskpower.data.TelemetryLogEntry
import io.github.npv2k1.openskpower.data.TelemetryLogStore
import io.github.npv2k1.openskpower.protocol.RegisterMap
import io.github.npv2k1.openskpower.protocol.TempUnit
import io.github.npv2k1.openskpower.ui.components.NoticeBanner
import io.github.npv2k1.openskpower.ui.components.SetpointControlCard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun DeviceLogsScreen(
    uiState: PowerSupplyUiState,
    telemetryLogs: List<TelemetryLogEntry>,
    commandLogs: List<CommandLogEntry>,
    storageBytes: Long,
    onSetKeyLock: (Boolean) -> Unit,
    onSetBuzzer: (Boolean) -> Unit,
    onSetBacklight: (Int) -> Unit,
    onSetSleepMinutes: (Int) -> Unit,
    onSetTempUnit: (TempUnit) -> Unit,
    onSetTempCalibration: (internal: Boolean, offsetDeg: Double) -> Unit,
    onSetClofEnabled: (Boolean) -> Unit,
    onExportTelemetryCsv: () -> Unit,
    onExportCommandsCsv: () -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    var tabIndex by remember { mutableIntStateOf(0) }

    Column(modifier = modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tabIndex) {
            Tab(selected = tabIndex == 0, onClick = { tabIndex = 0 }, text = { Text("Thiết bị") })
            Tab(selected = tabIndex == 1, onClick = { tabIndex = 1 }, text = { Text("Nhật ký lệnh") })
            Tab(selected = tabIndex == 2, onClick = { tabIndex = 2 }, text = { Text("Số đo") })
        }
        when (tabIndex) {
            0 -> DeviceTabContent(
                uiState = uiState,
                onSetKeyLock = onSetKeyLock,
                onSetBuzzer = onSetBuzzer,
                onSetBacklight = onSetBacklight,
                onSetSleepMinutes = onSetSleepMinutes,
                onSetTempUnit = onSetTempUnit,
                onSetTempCalibration = onSetTempCalibration,
                onSetClofEnabled = onSetClofEnabled
            )
            1 -> CommandLogTabContent(
                logs = commandLogs,
                storageBytes = storageBytes,
                onExportCsv = onExportCommandsCsv,
                onClearLogs = onClearLogs
            )
            2 -> TelemetryLogTabContent(
                logs = telemetryLogs,
                storageBytes = storageBytes,
                onExportCsv = onExportTelemetryCsv,
                onClearLogs = onClearLogs
            )
        }
    }
}

@Composable
private fun DeviceTabContent(
    uiState: PowerSupplyUiState,
    onSetKeyLock: (Boolean) -> Unit,
    onSetBuzzer: (Boolean) -> Unit,
    onSetBacklight: (Int) -> Unit,
    onSetSleepMinutes: (Int) -> Unit,
    onSetTempUnit: (TempUnit) -> Unit,
    onSetTempCalibration: (Boolean, Double) -> Unit,
    onSetClofEnabled: (Boolean) -> Unit
) {
    val status = uiState.status
    val ext = uiState.extended
    val canWrite = uiState.isConnectedFresh && !uiState.isBusyWriting

    var backlightSlider by remember { mutableFloatStateOf((status?.backlight ?: 0).toFloat()) }
    var backlightDragging by remember { mutableStateOf(false) }
    var sleepSlider by remember { mutableFloatStateOf((status?.sleepMinutes ?: 0).toFloat()) }
    var sleepDragging by remember { mutableStateOf(false) }

    LaunchedEffect(status?.backlight) {
        if (status != null && !backlightDragging) backlightSlider = status.backlight.toFloat()
    }
    LaunchedEffect(status?.sleepMinutes) {
        if (status != null && !sleepDragging) sleepSlider = status.sleepMinutes.toFloat()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Thông tin phần cứng (chỉ đọc)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                InfoRow("Model (0x16)", status?.modelCode?.let { "$it (0x${it.toString(16).uppercase()})" } ?: "—")
                InfoRow("Firmware (0x17)", status?.firmwareVersion?.toString() ?: "—")
                InfoRow("Nhóm đang dùng (0x1D)", status?.let { "M${it.activeMemoryGroup}" } ?: "—")
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Điều khiển thiết bị", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                ToggleRow("Khóa phím mặt trước (0x0F)", status?.keyLocked == true, canWrite, onSetKeyLock)
                ToggleRow("Còi báo (0x1C)", status?.buzzerEnabled == true, canWrite, onSetBuzzer)
                ToggleRow("Tắt đầu ra khi đổi nhóm (0x2D)", ext?.clofEnabled == true, canWrite, onSetClofEnabled)

                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Đơn vị nhiệt độ (0x13)")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = status?.tempUnit == TempUnit.CELSIUS,
                            onClick = { onSetTempUnit(TempUnit.CELSIUS) },
                            enabled = canWrite,
                            label = { Text("°C") }
                        )
                        FilterChip(
                            selected = status?.tempUnit == TempUnit.FAHRENHEIT,
                            onClick = { onSetTempUnit(TempUnit.FAHRENHEIT) },
                            enabled = canWrite,
                            label = { Text("°F") }
                        )
                    }
                }

                HorizontalDivider()
                Text("Đèn nền (0x14): ${backlightSlider.roundToInt()} / 5", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = backlightSlider,
                    onValueChange = {
                        backlightDragging = true
                        backlightSlider = it
                    },
                    onValueChangeFinished = {
                        backlightDragging = false
                        if (canWrite) onSetBacklight(backlightSlider.roundToInt().coerceIn(0, 5))
                    },
                    valueRange = 0f..5f,
                    steps = 4,
                    enabled = canWrite
                )

                Text(
                    "Chờ tắt màn hình (0x15): ${sleepSlider.roundToInt()} phút (0 = không tắt)",
                    style = MaterialTheme.typography.bodyMedium
                )
                Slider(
                    value = sleepSlider,
                    onValueChange = {
                        sleepDragging = true
                        sleepSlider = it
                    },
                    onValueChangeFinished = {
                        sleepDragging = false
                        if (canWrite) onSetSleepMinutes(sleepSlider.roundToInt().coerceIn(0, 9))
                    },
                    valueRange = 0f..9f,
                    steps = 8,
                    enabled = canWrite
                )
            }
        }

        SetpointControlCard(
            title = "Hiệu chỉnh nhiệt độ trong (0x1A)",
            unit = status?.tempUnit?.symbol ?: "°C",
            currentValue = status?.tempIntCal,
            minValue = RegisterMap.TEMP_CAL_MIN,
            maxValue = RegisterMap.TEMP_CAL_MAX,
            decimals = 1,
            stepSmall = 0.1,
            stepLarge = 1.0,
            accentColor = MaterialTheme.colorScheme.primary,
            enabled = canWrite,
            onApply = { onSetTempCalibration(true, it) }
        )

        SetpointControlCard(
            title = "Hiệu chỉnh nhiệt đầu dò ngoài (0x1B)",
            unit = status?.tempUnit?.symbol ?: "°C",
            currentValue = status?.tempExtCal,
            minValue = RegisterMap.TEMP_CAL_MIN,
            maxValue = RegisterMap.TEMP_CAL_MAX,
            decimals = 1,
            stepSmall = 0.1,
            stepLarge = 1.0,
            accentColor = MaterialTheme.colorScheme.primary,
            enabled = canWrite,
            onApply = { onSetTempCalibration(false, it) }
        )

        NoticeBanner(
            title = "Thanh ghi bị chặn vì an toàn",
            message = "App tuyệt đối không ghi 0x25 (khôi phục cài đặt gốc), cũng không ghi địa chỉ slave (0x18), baud (0x19) hay WiFi (0x30–0x34) để tránh mất kết nối.",
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun CommandLogTabContent(
    logs: List<CommandLogEntry>,
    storageBytes: Long,
    onExportCsv: () -> Unit,
    onClearLogs: () -> Unit
) {
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        LogActionsHeader(storageBytes, "Xuất CSV lệnh", onExportCsv, onClearLogs)
        Spacer(Modifier.height(10.dp))
        if (logs.isEmpty()) {
            Text("Chưa có lệnh ghi nào.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(logs) { entry ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "${entry.action} (${entry.registerHex})",
                                    fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = when (entry.outcome) {
                                        "OK", "OK_AFTER_TIMEOUT" -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.2f)
                                        else -> MaterialTheme.colorScheme.errorContainer
                                    }
                                ) {
                                    Text(
                                        entry.outcome,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Text(
                                "${timeFmt.format(Date(entry.timestampMs))} | Cũ: ${entry.oldValue} → Gửi: ${entry.requestedValue} → Đọc lại: ${entry.actualValue}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace
                            )
                            Text(
                                entry.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryLogTabContent(
    logs: List<TelemetryLogEntry>,
    storageBytes: Long,
    onExportCsv: () -> Unit,
    onClearLogs: () -> Unit
) {
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        LogActionsHeader(storageBytes, "Xuất CSV số đo", onExportCsv, onClearLogs)
        Spacer(Modifier.height(10.dp))
        if (logs.isEmpty()) {
            Text("Chưa có số đo nào được lưu.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(logs) { e ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                timeFmt.format(Date(e.timestampMs)),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                String.format(
                                    Locale.US,
                                    "%.2fV  %.3fA  %.2fW  %s  %s",
                                    e.vOut, e.iOut, e.powerW, e.mode, if (e.outputOn) "ON" else "OFF"
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LogActionsHeader(
    storageBytes: Long,
    exportLabel: String,
    onExportCsv: () -> Unit,
    onClearLogs: () -> Unit
) {
    val usedKb = storageBytes / 1024.0
    val capMb = TelemetryLogStore.TOTAL_CAP_BYTES / (1024.0 * 1024.0)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            String.format(Locale.US, "Dung lượng nhật ký: %.1f KB / giới hạn %.1f MB", usedKb, capMb),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onExportCsv, modifier = Modifier.weight(1f)) {
                Text(exportLabel)
            }
            OutlinedButton(onClick = onClearLogs) {
                Text("Xóa hết")
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}
