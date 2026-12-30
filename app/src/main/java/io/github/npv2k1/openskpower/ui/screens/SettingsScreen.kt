package io.github.npv2k1.openskpower.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.npv2k1.openskpower.data.AlertThresholds
import io.github.npv2k1.openskpower.data.AppSettings
import io.github.npv2k1.openskpower.data.DeviceProfile
import io.github.npv2k1.openskpower.data.ThemeMode
import io.github.npv2k1.openskpower.protocol.RegisterMap
import io.github.npv2k1.openskpower.ui.components.NoticeBanner
import java.util.Locale

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onSelectDevice: (String) -> Unit,
    onSaveDevices: (List<DeviceProfile>, String) -> Unit,
    onSetPollInterval: (Int) -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetConfirmOutputOn: (Boolean) -> Unit,
    onSetConfirmRecallGroup: (Boolean) -> Unit,
    onSetAlertThresholds: (AlertThresholds) -> Unit,
    onSetBackgroundService: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var newName by remember { mutableStateOf("") }
    var newHost by remember { mutableStateOf(RegisterMap.DEFAULT_HOST) }
    var newPort by remember { mutableStateOf(RegisterMap.DEFAULT_PORT.toString()) }
    var newSlave by remember { mutableStateOf(RegisterMap.DEFAULT_SLAVE_ID.toString()) }
    var deviceErr by remember { mutableStateOf<String?>(null) }

    var pollText by remember { mutableStateOf(settings.pollIntervalSeconds.toString()) }
    var lowVinText by remember { mutableStateOf(String.format(Locale.US, "%.1f", settings.alertThresholds.lowInputVoltageV)) }

    LaunchedEffect(settings.pollIntervalSeconds) { pollText = settings.pollIntervalSeconds.toString() }
    LaunchedEffect(settings.alertThresholds.lowInputVoltageV) {
        lowVinText = String.format(Locale.US, "%.1f", settings.alertThresholds.lowInputVoltageV)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Multi-device list
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Danh sách nguồn (LAN / UDP)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                settings.devices.forEach { dev ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = dev.id == settings.activeDeviceId,
                            onClick = { onSelectDevice(dev.id) }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(dev.name, fontWeight = FontWeight.Medium)
                            Text(
                                "${dev.host}:${dev.port} • slave ${dev.slaveId}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (settings.devices.size > 1) {
                            IconButton(onClick = {
                                val next = settings.devices.filterNot { it.id == dev.id }
                                val nextActive = if (settings.activeDeviceId == dev.id) next.first().id else settings.activeDeviceId
                                onSaveDevices(next, nextActive)
                            }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Xóa thiết bị")
                            }
                        }
                    }
                }
                HorizontalDivider()
                Text("Thêm nguồn mới", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Tên hiển thị") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newHost,
                        onValueChange = { newHost = it },
                        label = { Text("Địa chỉ IP") },
                        singleLine = true,
                        modifier = Modifier.weight(2f)
                    )
                    OutlinedTextField(
                        value = newPort,
                        onValueChange = { newPort = it },
                        label = { Text("Cổng") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = newSlave,
                        onValueChange = { newSlave = it },
                        label = { Text("Slave") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(0.9f)
                    )
                }
                if (deviceErr != null) {
                    Text(deviceErr!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                OutlinedButton(
                    onClick = {
                        val host = newHost.trim()
                        val port = newPort.trim().toIntOrNull()
                        val slave = newSlave.trim().toIntOrNull()
                        if (host.isEmpty() || port == null || port !in 1..65535 || slave == null || slave !in 1..247) {
                            deviceErr = "IP, cổng (1–65535) hoặc slave (1–247) không hợp lệ"
                            return@OutlinedButton
                        }
                        deviceErr = null
                        val added = DeviceProfile(
                            name = newName.trim().ifEmpty { "SK200W ($host)" },
                            host = host,
                            port = port,
                            slaveId = slave
                        )
                        onSaveDevices(settings.devices + added, added.id)
                        newName = ""
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Thêm & chọn nguồn")
                }
                Text(
                    "Gợi ý test với emulator + server giả: dùng IP 10.0.2.2, cổng 1024.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Polling & Theme
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Hiển thị & chu kỳ đọc", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = pollText,
                        onValueChange = { pollText = it },
                        label = { Text("Chu kỳ đọc (giây, tối thiểu 1)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = {
                        val s = pollText.trim().toIntOrNull() ?: return@Button
                        onSetPollInterval(s.coerceIn(1, 60))
                    }) {
                        Text("Lưu")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { onSetThemeMode(mode) },
                            label = { Text(mode.labelVi) }
                        )
                    }
                }
            }
        }

        // Safety confirmations & Background service
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("An toàn & chạy nền", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                SettingsSwitchRow(
                    title = "Hỏi xác nhận trước khi BẬT đầu ra",
                    subtitle = "Tắt đầu ra luôn chỉ cần 1 chạm.",
                    checked = settings.confirmOutputOn,
                    onCheckedChange = onSetConfirmOutputOn
                )
                SettingsSwitchRow(
                    title = "Hỏi xác nhận trước khi gọi nhóm nhớ",
                    subtitle = "Tránh đổi áp đột ngột khi đang cấp điện.",
                    checked = settings.confirmRecallGroup,
                    onCheckedChange = onSetConfirmRecallGroup
                )
                SettingsSwitchRow(
                    title = "Dịch vụ chạy nền (Foreground Service)",
                    subtitle = "Thông báo liên tục hiện áp/dòng và nút tắt nhanh đầu ra.",
                    checked = settings.backgroundServiceEnabled,
                    onCheckedChange = onSetBackgroundService
                )
            }
        }

        // Alert settings
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Cảnh báo (mỗi sự cố báo 1 lần)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                SettingsSwitchRow(
                    title = "Bật cảnh báo",
                    subtitle = "Báo khi mất kết nối, kích hoạt bảo vệ, áp vào thấp, CC dòng thấp.",
                    checked = settings.alertThresholds.enabled,
                    onCheckedChange = { onSetAlertThresholds(settings.alertThresholds.copy(enabled = it)) }
                )
                SettingsSwitchRow(
                    title = "Báo CC khi dòng dưới 0.02 A",
                    subtitle = "Chỉ báo khi đầu ra đang bật.",
                    checked = settings.alertThresholds.lowCurrentCcAlert,
                    onCheckedChange = { onSetAlertThresholds(settings.alertThresholds.copy(lowCurrentCcAlert = it)) }
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = lowVinText,
                        onValueChange = { lowVinText = it },
                        label = { Text("Ngưỡng áp vào thấp (V)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = {
                        val v = lowVinText.trim().replace(',', '.').toDoubleOrNull() ?: return@Button
                        onSetAlertThresholds(settings.alertThresholds.copy(lowInputVoltageV = v.coerceIn(0.0, 45.0)))
                    }) {
                        Text("Lưu")
                    }
                }
            }
        }

        NoticeBanner(
            title = "Về dự án & Bảo mật",
            message = "open-sk-power là dự án độc lập, KHÔNG liên kết với Sinilink. Hoàn toàn chạy LAN, không tài khoản, không cloud, không quảng cáo. Nguồn không xác thực lệnh qua UDP — tuyệt đối không mở cổng 1024 ra internet.",
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
