package io.github.npv2k1.openskpower.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.npv2k1.openskpower.data.AppSettings
import io.github.npv2k1.openskpower.data.ConnectionState
import io.github.npv2k1.openskpower.data.PowerSupplyUiState
import io.github.npv2k1.openskpower.protocol.OutputMode
import io.github.npv2k1.openskpower.protocol.RegisterMap
import io.github.npv2k1.openskpower.ui.components.ConfirmPowerActionDialog
import io.github.npv2k1.openskpower.ui.components.LiveTelemetryChart
import io.github.npv2k1.openskpower.ui.components.NoticeBanner
import io.github.npv2k1.openskpower.ui.components.SetpointControlCard
import io.github.npv2k1.openskpower.ui.theme.LocalSkColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DashboardScreen(
    uiState: PowerSupplyUiState,
    settings: AppSettings,
    onSetOutput: (Boolean) -> Unit,
    onSetVoltage: (Double) -> Unit,
    onSetCurrent: (Double) -> Unit,
    onSetCpEnabled: (Boolean) -> Unit,
    onSetCpPower: (Double) -> Unit,
    onClearProtection: () -> Unit,
    modifier: Modifier = Modifier
) {
    val skColors = LocalSkColors.current
    val status = uiState.status
    val extended = uiState.extended
    val canWrite = uiState.isConnectedFresh && !uiState.isBusyWriting
    val outputOn = status?.outputEnabled == true

    var showConfirmOn by remember { mutableStateOf(false) }

    if (showConfirmOn && status != null) {
        ConfirmPowerActionDialog(
            title = "Xác nhận bật đầu ra",
            message = String.format(
                Locale.US,
                "Bạn sắp BẬT đầu ra nguồn %s với:\n• Áp đặt: %.2f V\n• Dòng đặt: %.3f A\n• Nhóm nhớ: M%d\n\nKiểm tra tải trước khi cấp điện.",
                uiState.activeDevice.name,
                status.setVoltageV,
                status.setCurrentA,
                status.activeMemoryGroup
            ),
            confirmLabel = "Bật đầu ra",
            onConfirm = {
                showConfirmOn = false
                onSetOutput(true)
            },
            onDismiss = { showConfirmOn = false }
        )
    }

    val scrollState = rememberScrollState()
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isWide = maxWidth >= 840.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Connection / Stale banner
            if (uiState.connectionState != ConnectionState.CONNECTED) {
                val timeStr = uiState.lastUpdatedMs?.let {
                    SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(it))
                }
                val message = when (uiState.connectionState) {
                    ConnectionState.CONNECTING -> "Đang đọc dữ liệu từ ${uiState.activeDevice.host}:${uiState.activeDevice.port}…"
                    ConnectionState.STALE -> "Đang hiển thị SỐ CŨ lúc ${timeStr ?: "—"}. ${uiState.lastError ?: ""} Các nút ghi bị khóa, nút TẮT đầu ra vẫn bấm được."
                    ConnectionState.DISCONNECTED -> "Chưa đọc được từ ${uiState.activeDevice.host}:${uiState.activeDevice.port}. ${uiState.lastError ?: "Không hiển thị 0 thay cho lỗi."}"
                    ConnectionState.CONNECTED -> ""
                }
                NoticeBanner(
                    title = uiState.connectionState.labelVi,
                    message = message,
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                )
            }

            // Protection tripped banner
            if (status != null && status.protection.isTripped) {
                NoticeBanner(
                    title = "Bảo vệ kích hoạt: ${status.protection.shortName}",
                    message = status.protection.descriptionVi,
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    actionLabel = "Xóa mã",
                    onAction = if (canWrite) onClearProtection else null
                )
            }

            // Power scale anomaly warning (0x04 vs V*I)
            val anomaly = uiState.powerScaleAnomaly
            if (anomaly != null) {
                NoticeBanner(
                    title = "Cảnh báo lệch thang công suất 0x04",
                    message = String.format(
                        Locale.US,
                        "Thanh ghi 0x04 báo %.2f W nhưng áp × dòng = %.2f W (tỷ lệ %.1f×). App không tự sửa số gốc.",
                        anomaly.reportedWatts,
                        anomaly.computedWatts,
                        anomaly.ratio
                    ),
                    containerColor = skColors.warningContainer,
                    contentColor = skColors.warning
                )
            }

            val readoutCard: @Composable () -> Unit = {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StatusBadge(
                                    text = status?.let { if (it.outputEnabled) "ĐANG BẬT" else "ĐANG TẮT" } ?: "—",
                                    color = when {
                                        status == null -> MaterialTheme.colorScheme.outline
                                        status.outputEnabled -> skColors.outputOn
                                        else -> skColors.outputOff
                                    }
                                )
                                StatusBadge(
                                    text = status?.mode?.label ?: "—",
                                    color = when (status?.mode) {
                                        OutputMode.CV -> skColors.cvBadge
                                        OutputMode.CC -> skColors.ccBadge
                                        null -> MaterialTheme.colorScheme.outline
                                    }
                                )
                                if (extended?.cpEnabled == true) {
                                    StatusBadge(text = "CP", color = skColors.cpBadge)
                                }
                            }
                            StatusBadge(
                                text = status?.let { "M${it.activeMemoryGroup}" } ?: "M—",
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Spacer(Modifier.height(14.dp))

                        // Big Voltage / Current / Power readouts
                        MetricHeroRow(
                            label = "ĐIỆN ÁP RA",
                            value = status?.let { String.format(Locale.US, "%.2f", it.outputVoltageV) } ?: "—",
                            unit = "V",
                            color = skColors.voltage
                        )
                        Spacer(Modifier.height(6.dp))
                        MetricHeroRow(
                            label = "DÒNG ĐIỆN RA",
                            value = status?.let { String.format(Locale.US, "%.3f", it.outputCurrentA) } ?: "—",
                            unit = "A",
                            color = skColors.current
                        )
                        Spacer(Modifier.height(6.dp))
                        MetricHeroRow(
                            label = "CÔNG SUẤT",
                            value = status?.let { String.format(Locale.US, "%.2f", it.outputPowerW) } ?: "—",
                            unit = "W",
                            color = skColors.power
                        )

                        Spacer(Modifier.height(16.dp))

                        // Output Toggle Button:
                        // - OFF action is ALWAYS 1-tap and ALWAYS enabled (even if stale/disconnected!)
                        // - ON action requires fresh connection and asks confirmation unless disabled
                        if (outputOn) {
                            Button(
                                onClick = { onSetOutput(false) },
                                enabled = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = skColors.outputOff)
                            ) {
                                Icon(Icons.Filled.PowerSettingsNew, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("TẮT ĐẦU RA (1 chạm)", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        if (settings.confirmOutputOn && status != null) {
                                            showConfirmOn = true
                                        } else {
                                            onSetOutput(true)
                                        }
                                    },
                                    enabled = canWrite,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(54.dp),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = skColors.outputOn)
                                ) {
                                    Icon(Icons.Filled.Bolt, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("BẬT ĐẦU RA", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                }
                                // Keep emergency OFF always accessible even when state is stale/unknown
                                if (uiState.connectionState != ConnectionState.CONNECTED) {
                                    Button(
                                        onClick = { onSetOutput(false) },
                                        enabled = true,
                                        modifier = Modifier.height(54.dp),
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = skColors.outputOff)
                                    ) {
                                        Text("Gửi TẮT", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val telemetryGrid: @Composable () -> Unit = {
                val unitSym = status?.tempUnit?.symbol ?: "°C"
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            "Thông số đo & trạng thái",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            MiniStat(
                                "Áp đặt",
                                status?.let { String.format(Locale.US, "%.2f V", it.setVoltageV) } ?: "—",
                                Modifier.weight(1f)
                            )
                            MiniStat(
                                "Dòng đặt",
                                status?.let { String.format(Locale.US, "%.3f A", it.setCurrentA) } ?: "—",
                                Modifier.weight(1f)
                            )
                            MiniStat(
                                "Áp vào",
                                status?.let { String.format(Locale.US, "%.2f V", it.inputVoltageV) } ?: "—",
                                Modifier.weight(1f)
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            MiniStat(
                                "Nhiệt trong",
                                status?.let { String.format(Locale.US, "%.1f %s", it.internalTemp, unitSym) } ?: "—",
                                Modifier.weight(1f)
                            )
                            MiniStat(
                                "Đầu dò ngoài",
                                when {
                                    status == null -> "—"
                                    status.externalTemp == null -> "Không có"
                                    else -> String.format(Locale.US, "%.1f %s", status.externalTemp, unitSym)
                                },
                                Modifier.weight(1f)
                            )
                            MiniStat(
                                "Thời gian chạy",
                                status?.runTimeFormatted ?: "—",
                                Modifier.weight(1f)
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            MiniStat(
                                "Điện lượng (mAh)",
                                status?.let { "${it.capacityMah} mAh" } ?: "—",
                                Modifier.weight(1f)
                            )
                            MiniStat(
                                "Năng lượng (mWh)",
                                status?.let { "${it.energyMwh} mWh" } ?: "—",
                                Modifier.weight(1f)
                            )
                            MiniStat(
                                "Độ trễ UDP",
                                uiState.lastLatencyMs?.let { "$it ms" } ?: "—",
                                Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            val controlsColumn: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SetpointControlCard(
                        title = "Đặt điện áp (V-SET)",
                        unit = "V",
                        currentValue = status?.setVoltageV,
                        minValue = RegisterMap.V_SET_MIN,
                        maxValue = RegisterMap.V_SET_MAX,
                        decimals = 2,
                        stepSmall = 0.1,
                        stepLarge = 1.0,
                        accentColor = skColors.voltage,
                        enabled = canWrite,
                        onApply = onSetVoltage
                    )
                    SetpointControlCard(
                        title = "Đặt dòng điện (I-SET)",
                        unit = "A",
                        currentValue = status?.setCurrentA,
                        minValue = RegisterMap.I_SET_MIN,
                        maxValue = RegisterMap.I_SET_MAX,
                        decimals = 3,
                        stepSmall = 0.1,
                        stepLarge = 0.5,
                        accentColor = skColors.current,
                        enabled = canWrite,
                        onApply = onSetCurrent
                    )
                    // Constant Power (CP) card
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        "Công suất không đổi (CP)",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        "Thanh ghi 0x22 / 0x23 (chưa kiểm chứng trên SK200W)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = extended?.cpEnabled == true,
                                    onCheckedChange = onSetCpEnabled,
                                    enabled = canWrite
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            SetpointControlCard(
                                title = "Mức công suất CP",
                                unit = "W",
                                currentValue = extended?.cpPowerW,
                                minValue = RegisterMap.CP_POWER_MIN,
                                maxValue = RegisterMap.CP_POWER_MAX,
                                decimals = 1,
                                stepSmall = 1.0,
                                stepLarge = 10.0,
                                accentColor = skColors.cpBadge,
                                enabled = canWrite,
                                onApply = onSetCpPower
                            )
                        }
                    }
                }
            }

            if (isWide) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(
                        modifier = Modifier.weight(1.05f),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        readoutCard()
                        telemetryGrid()
                        LiveTelemetryChart(points = uiState.chartPoints)
                    }
                    Column(modifier = Modifier.weight(0.95f)) {
                        controlsColumn()
                    }
                }
            } else {
                readoutCard()
                controlsColumn()
                telemetryGrid()
                LiveTelemetryChart(points = uiState.chartPoints)
            }
        }
    }
}

@Composable
private fun StatusBadge(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.16f)
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            color = color,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun MetricHeroRow(
    label: String,
    value: String,
    unit: String,
    color: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 6.dp)
        )
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                color = color,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 40.sp,
                lineHeight = 44.sp
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = unit,
                color = color.copy(alpha = 0.85f),
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                fontSize = 20.sp,
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
