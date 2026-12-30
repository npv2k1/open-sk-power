package io.github.npv2k1.openskpower.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.npv2k1.openskpower.data.PowerSupplyUiState
import io.github.npv2k1.openskpower.protocol.RegisterMap
import io.github.npv2k1.openskpower.ui.components.NoticeBanner
import io.github.npv2k1.openskpower.ui.components.SetpointControlCard
import io.github.npv2k1.openskpower.ui.theme.LocalSkColors
import java.util.Locale

@Composable
fun BatterySolarScreen(
    uiState: PowerSupplyUiState,
    onSetMpptEnabled: (Boolean) -> Unit,
    onSetMpptFactor: (Double) -> Unit,
    onSetBchEnabled: (Boolean) -> Unit,
    onSetBchThreshold: (Double) -> Unit,
    onSetBtfEnabled: (Boolean) -> Unit,
    onSetBtfCutoff: (Double) -> Unit,
    modifier: Modifier = Modifier
) {
    val skColors = LocalSkColors.current
    val ext = uiState.extended
    val canWrite = uiState.isConnectedFresh && !uiState.isBusyWriting

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        NoticeBanner(
            title = "Thanh ghi mở rộng (chưa kiểm chứng trên SK200W)",
            message = "Địa chỉ 0x1F–0x2D lấy từ dự án mã mở SK120/SK150. Hãy thử với pin phù hợp sau cùng và dừng nếu đọc lại không khớp.",
            containerColor = skColors.warningContainer,
            contentColor = skColors.warning
        )

        // MPPT Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "MPPT — Pin mặt trời (0x1F / 0x20)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Điểm công suất tối đa = áp hở mạch tấm pin × hệ số MPPT. Nếu mạch khởi động lại liên tục thì tăng hệ số.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = ext?.mpptEnabled == true,
                        onCheckedChange = onSetMpptEnabled,
                        enabled = canWrite
                    )
                }
                Text(
                    "Khi dùng MPPT: đầu ra phải nối pin; đặt CV = áp đầy pin và CC = dòng sạc tối đa.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                SetpointControlCard(
                    title = "Hệ số MPPT",
                    unit = "",
                    currentValue = ext?.mpptFactor,
                    minValue = RegisterMap.MPPT_FACTOR_MIN,
                    maxValue = RegisterMap.MPPT_FACTOR_MAX,
                    decimals = 2,
                    stepSmall = 0.01,
                    stepLarge = 0.05,
                    accentColor = skColors.power,
                    enabled = canWrite,
                    onApply = onSetMpptFactor
                )
            }
        }

        // Battery Auto-Charge (BCH)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Tự sạc khi áp pin thấp — BCH (0x29 / 0x2A)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Khi áp pin xuống dưới ngưỡng đặt, mạch tự bật sạc.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = ext?.bchEnabled == true,
                        onCheckedChange = onSetBchEnabled,
                        enabled = canWrite
                    )
                }
                SetpointControlCard(
                    title = "Ngưỡng áp pin thấp",
                    unit = "V",
                    currentValue = ext?.bchThresholdV,
                    minValue = RegisterMap.BCH_THRESHOLD_MIN,
                    maxValue = RegisterMap.BCH_THRESHOLD_MAX,
                    decimals = 2,
                    stepSmall = 0.1,
                    stepLarge = 1.0,
                    accentColor = skColors.voltage,
                    enabled = canWrite,
                    onApply = onSetBchThreshold
                )
            }
        }

        // Battery Full Cutoff (BTF)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Ngắt sạc khi đầy — BTF (0x2B / 0x2C)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Khi dòng sạc nhỏ hơn dòng cắt, mạch coi là đầy và tắt đầu ra.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = ext?.btfEnabled == true,
                        onCheckedChange = onSetBtfEnabled,
                        enabled = canWrite
                    )
                }
                SetpointControlCard(
                    title = "Dòng cắt khi đầy",
                    unit = "A",
                    currentValue = ext?.btfCutoffCurrentA,
                    minValue = RegisterMap.BTF_CUTOFF_MIN,
                    maxValue = RegisterMap.BTF_CUTOFF_MAX,
                    decimals = 3,
                    stepSmall = 0.01,
                    stepLarge = 0.1,
                    accentColor = skColors.current,
                    enabled = canWrite,
                    onApply = onSetBtfCutoff
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "Dòng cắt kiểu cũ 0x21 (chỉ tham khảo, chặn ghi)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = ext?.let { String.format(Locale.US, "%.3f A", it.legacyCutoffCurrentA) } ?: "—",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
