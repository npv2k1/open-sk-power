package io.github.npv2k1.openskpower.ui.screens

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.npv2k1.openskpower.data.AppSettings
import io.github.npv2k1.openskpower.data.PowerSupplyUiState
import io.github.npv2k1.openskpower.protocol.MemoryGroup
import io.github.npv2k1.openskpower.protocol.RegisterMap
import io.github.npv2k1.openskpower.ui.components.ConfirmPowerActionDialog
import io.github.npv2k1.openskpower.ui.components.NoticeBanner
import io.github.npv2k1.openskpower.ui.theme.LocalSkColors
import java.util.Locale

@Composable
fun MemoryProtectionScreen(
    uiState: PowerSupplyUiState,
    settings: AppSettings,
    onReadGroup: (Int) -> Unit,
    onRecallGroup: (Int) -> Unit,
    onSaveGroup: (MemoryGroup) -> Unit,
    onClearProtection: () -> Unit,
    modifier: Modifier = Modifier
) {
    val skColors = LocalSkColors.current
    val status = uiState.status
    val canWrite = uiState.isConnectedFresh && !uiState.isBusyWriting

    var selectedGroup by remember { mutableIntStateOf(status?.activeMemoryGroup ?: 0) }
    var showConfirmRecall by remember { mutableStateOf(false) }

    val loadedGroup = uiState.memoryGroups[selectedGroup]

    // Form fields
    var vSet by remember { mutableStateOf("") }
    var iSet by remember { mutableStateOf("") }
    var lvp by remember { mutableStateOf("") }
    var ovp by remember { mutableStateOf("") }
    var ocp by remember { mutableStateOf("") }
    var opp by remember { mutableStateOf("") }
    var ohpH by remember { mutableStateOf("") }
    var ohpM by remember { mutableStateOf("") }
    var oah by remember { mutableStateOf("") }
    var owh by remember { mutableStateOf("") }
    var otp by remember { mutableStateOf("") }
    var powerOnOutput by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(selectedGroup, uiState.connectionState) {
        if (uiState.isConnectedFresh) {
            onReadGroup(selectedGroup)
        }
    }

    LaunchedEffect(loadedGroup) {
        if (loadedGroup != null) {
            vSet = String.format(Locale.US, "%.2f", loadedGroup.setVoltageV)
            iSet = String.format(Locale.US, "%.3f", loadedGroup.setCurrentA)
            lvp = String.format(Locale.US, "%.2f", loadedGroup.lvpV)
            ovp = String.format(Locale.US, "%.2f", loadedGroup.ovpV)
            ocp = String.format(Locale.US, "%.3f", loadedGroup.ocpA)
            opp = String.format(Locale.US, "%.1f", loadedGroup.oppW)
            ohpH = loadedGroup.ohpHours.toString()
            ohpM = loadedGroup.ohpMinutes.toString()
            oah = loadedGroup.oahMah.toString()
            owh = loadedGroup.owh10mWh.toString()
            otp = loadedGroup.otpDeg.toString()
            powerOnOutput = loadedGroup.powerOnOutput
            formError = null
        }
    }

    fun validateAndSave() {
        fun d(s: String, label: String, min: Double, max: Double): Double? {
            val v = s.trim().replace(',', '.').toDoubleOrNull()
            if (v == null || !v.isFinite() || v < min || v > max) {
                formError = "$label không hợp lệ (cần $min – $max)"
                return null
            }
            return v
        }
        fun i(s: String, label: String, min: Int, max: Int): Int? {
            val v = s.trim().toIntOrNull()
            if (v == null || v < min || v > max) {
                formError = "$label không hợp lệ (cần $min – $max)"
                return null
            }
            return v
        }
        fun l(s: String, label: String, min: Long, max: Long): Long? {
            val v = s.trim().toLongOrNull()
            if (v == null || v < min || v > max) {
                formError = "$label không hợp lệ (cần $min – $max)"
                return null
            }
            return v
        }

        val vVal = d(vSet, "Áp đặt", RegisterMap.V_SET_MIN, RegisterMap.V_SET_MAX) ?: return
        val iVal = d(iSet, "Dòng đặt", RegisterMap.I_SET_MIN, RegisterMap.I_SET_MAX) ?: return
        val lvpVal = d(lvp, "LVP", RegisterMap.LVP_MIN, RegisterMap.LVP_MAX) ?: return
        val ovpVal = d(ovp, "OVP", RegisterMap.OVP_MIN, RegisterMap.OVP_MAX) ?: return
        val ocpVal = d(ocp, "OCP", RegisterMap.OCP_MIN, RegisterMap.OCP_MAX) ?: return
        val oppVal = d(opp, "OPP", RegisterMap.OPP_MIN, RegisterMap.OPP_MAX) ?: return
        val hVal = i(ohpH, "OHP giờ", 0, RegisterMap.OHP_HOURS_MAX) ?: return
        val mVal = i(ohpM, "OHP phút", 0, RegisterMap.OHP_MINUTES_MAX) ?: return
        val oahVal = l(oah, "OAH (mAh)", 0L, RegisterMap.MAX_UINT32) ?: return
        val owhVal = l(owh, "OWH (10 mWh)", 0L, RegisterMap.MAX_UINT32) ?: return
        val otpVal = i(otp, "OTP", RegisterMap.OTP_MIN, RegisterMap.OTP_MAX) ?: return

        formError = null
        onSaveGroup(
            MemoryGroup(
                groupIndex = selectedGroup,
                setVoltageV = vVal,
                setCurrentA = iVal,
                lvpV = lvpVal,
                ovpV = ovpVal,
                ocpA = ocpVal,
                oppW = oppVal,
                ohpHours = hVal,
                ohpMinutes = mVal,
                oahMah = oahVal,
                owh10mWh = owhVal,
                otpDeg = otpVal,
                powerOnOutput = powerOnOutput,
                extTempProtectionRaw = loadedGroup?.extTempProtectionRaw ?: 0
            )
        )
    }

    if (showConfirmRecall) {
        val warnOn = if (status?.outputEnabled == true) {
            "\n\n⚠ CẢNH BÁO: Đầu ra đang BẬT! Đổi nhóm nhớ có thể đổi điện áp ngay lập tức lên tải."
        } else ""
        val targetInfo = loadedGroup?.let {
            String.format(Locale.US, "Áp %.2f V / Dòng %.3f A", it.setVoltageV, it.setCurrentA)
        } ?: "Chưa đọc được thông số nhóm M$selectedGroup"
        ConfirmPowerActionDialog(
            title = "Gọi nhóm nhớ M$selectedGroup",
            message = "Áp dụng nhóm M$selectedGroup ($targetInfo) làm nhóm đang hoạt động?$warnOn",
            confirmLabel = "Gọi M$selectedGroup",
            onConfirm = {
                showConfirmRecall = false
                onRecallGroup(selectedGroup)
            },
            onDismiss = { showConfirmRecall = false }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Active protection card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Trạng thái bảo vệ",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = status?.protection?.descriptionVi ?: "Chưa đọc được",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (status?.protection?.isTripped == true) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Button(
                    onClick = onClearProtection,
                    enabled = canWrite && (status?.protection?.isTripped == true)
                ) {
                    Text("Xóa mã")
                }
            }
        }

        // Note on unverified registers
        NoticeBanner(
            title = "Lưu ý kiểm chứng",
            message = "Một số repo chỉ đọc chứ chưa ghi LVP/OVP; đơn vị OWH (10 mWh) cũng chưa xác nhận trên SK200W. App luôn đọc lại sau khi ghi và báo ngay nếu lệch.",
            containerColor = skColors.warningContainer,
            contentColor = skColors.warning
        )

        // Memory group selector M0..M9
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
                    Text(
                        "Nhóm nhớ M0 – M9",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    OutlinedButton(
                        onClick = { onReadGroup(selectedGroup) },
                        enabled = uiState.isConnectedFresh
                    ) {
                        Text("Đọc lại M$selectedGroup")
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (g in 0..9) {
                        val isActive = status?.activeMemoryGroup == g
                        FilterChip(
                            selected = selectedGroup == g,
                            onClick = { selectedGroup = g },
                            label = {
                                Text(if (isActive) "M$g ★" else "M$g")
                            }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            if (settings.confirmRecallGroup) showConfirmRecall = true
                            else onRecallGroup(selectedGroup)
                        },
                        enabled = canWrite,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Gọi M$selectedGroup")
                    }
                    OutlinedButton(
                        onClick = {
                            if (status != null) {
                                vSet = String.format(Locale.US, "%.2f", status.setVoltageV)
                                iSet = String.format(Locale.US, "%.3f", status.setCurrentA)
                            }
                        },
                        enabled = status != null,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Chép V/I đang dùng")
                    }
                }
            }
        }

        // Editable parameters for selected group (offsets 0..13)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Thông số & Bảo vệ — M$selectedGroup",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                if (loadedGroup == null) {
                    Text(
                        "Chưa có dữ liệu nhóm M$selectedGroup. Hãy kết nối nguồn và bấm Đọc lại.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GroupField("Áp đặt (V, 0–40)", vSet, { vSet = it }, canWrite, Modifier.weight(1f))
                    GroupField("Dòng đặt (A, 0–9.1)", iSet, { iSet = it }, canWrite, Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GroupField("LVP áp vào thấp (V)", lvp, { lvp = it }, canWrite, Modifier.weight(1f))
                    GroupField("OVP quá áp (V, 0–41)", ovp, { ovp = it }, canWrite, Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GroupField("OCP quá dòng (A, 0–9.2)", ocp, { ocp = it }, canWrite, Modifier.weight(1f))
                    GroupField("OPP quá CS (W, 0–200)", opp, { opp = it }, canWrite, Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GroupField("OHP giờ (0–999)", ohpH, { ohpH = it }, canWrite, Modifier.weight(1f), decimal = false)
                    GroupField("OHP phút (0–59)", ohpM, { ohpM = it }, canWrite, Modifier.weight(1f), decimal = false)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GroupField("OAH (mAh)", oah, { oah = it }, canWrite, Modifier.weight(1f), decimal = false)
                    GroupField("OWH (10 mWh)", owh, { owh = it }, canWrite, Modifier.weight(1f), decimal = false)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GroupField("OTP (°C/°F)", otp, { otp = it }, canWrite, Modifier.weight(1f), decimal = false)
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Bảo vệ đầu dò ngoài (chỉ đọc)", style = MaterialTheme.typography.labelSmall)
                        Text(
                            text = loadedGroup?.extTempProtectionRaw?.toString() ?: "—",
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Bật đầu ra khi cấp điện lại (offset 13)")
                    Switch(
                        checked = powerOnOutput,
                        onCheckedChange = { powerOnOutput = it },
                        enabled = canWrite
                    )
                }

                if (formError != null) {
                    Text(formError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }

                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = { validateAndSave() },
                    enabled = canWrite && loadedGroup != null,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Lưu vào M$selectedGroup (ghi offset 0–13 & đọc lại)", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun GroupField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    decimal: Boolean = true
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number
        ),
        modifier = modifier
    )
}
