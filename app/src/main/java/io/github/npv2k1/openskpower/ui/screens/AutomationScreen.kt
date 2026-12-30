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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import io.github.npv2k1.openskpower.automation.SweepRunStatus
import io.github.npv2k1.openskpower.automation.SweepState
import io.github.npv2k1.openskpower.automation.TimerState
import io.github.npv2k1.openskpower.data.AppSettings
import io.github.npv2k1.openskpower.data.PowerSupplyUiState
import io.github.npv2k1.openskpower.data.ScheduleRule
import io.github.npv2k1.openskpower.data.SweepStepConfig
import io.github.npv2k1.openskpower.protocol.RegisterMap
import io.github.npv2k1.openskpower.ui.components.NoticeBanner
import io.github.npv2k1.openskpower.ui.theme.LocalSkColors
import java.util.Calendar
import java.util.Locale

@Composable
fun AutomationScreen(
    uiState: PowerSupplyUiState,
    settings: AppSettings,
    timerState: TimerState,
    sweepState: SweepState,
    onStartCountdown: (seconds: Int, turnOn: Boolean) -> Unit,
    onCancelCountdown: () -> Unit,
    onStartCycle: (onSec: Int, offSec: Int, cycles: Int) -> Unit,
    onCancelCycle: () -> Unit,
    onSaveSchedules: (List<ScheduleRule>) -> Unit,
    onStartSweep: (steps: List<SweepStepConfig>, repeat: Int) -> Unit,
    onPauseSweep: () -> Unit,
    onResumeSweep: () -> Unit,
    onStopSweep: (turnOff: Boolean) -> Unit,
    onSaveSweepProfile: (List<SweepStepConfig>, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var tabIndex by remember { mutableIntStateOf(0) }
    Column(modifier = modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tabIndex) {
            Tab(selected = tabIndex == 0, onClick = { tabIndex = 0 }, text = { Text("Hẹn giờ") })
            Tab(selected = tabIndex == 1, onClick = { tabIndex = 1 }, text = { Text("Quét áp/dòng") })
        }
        when (tabIndex) {
            0 -> TimersTab(
                canWrite = uiState.isConnectedFresh,
                timerState = timerState,
                schedules = settings.schedules,
                onStartCountdown = onStartCountdown,
                onCancelCountdown = onCancelCountdown,
                onStartCycle = onStartCycle,
                onCancelCycle = onCancelCycle,
                onSaveSchedules = onSaveSchedules
            )
            1 -> SweepTab(
                canWrite = uiState.isConnectedFresh,
                sweepState = sweepState,
                savedSteps = settings.sweepSteps,
                savedRepeat = settings.sweepRepeatCount,
                onStartSweep = onStartSweep,
                onPauseSweep = onPauseSweep,
                onResumeSweep = onResumeSweep,
                onStopSweep = onStopSweep,
                onSaveSweepProfile = onSaveSweepProfile
            )
        }
    }
}

@Composable
private fun TimersTab(
    canWrite: Boolean,
    timerState: TimerState,
    schedules: List<ScheduleRule>,
    onStartCountdown: (Int, Boolean) -> Unit,
    onCancelCountdown: () -> Unit,
    onStartCycle: (Int, Int, Int) -> Unit,
    onCancelCycle: () -> Unit,
    onSaveSchedules: (List<ScheduleRule>) -> Unit
) {
    val skColors = LocalSkColors.current
    var countdownSec by remember { mutableStateOf("60") }
    var countdownTurnOn by remember { mutableStateOf(false) }

    var cycleOnSec by remember { mutableStateOf("10") }
    var cycleOffSec by remember { mutableStateOf("10") }
    var cycleCount by remember { mutableStateOf("3") }

    var newLabel by remember { mutableStateOf("Tắt buổi tối") }
    var newHour by remember { mutableStateOf("22") }
    var newMin by remember { mutableStateOf("0") }
    var newTurnOn by remember { mutableStateOf(false) }
    var newDays by remember { mutableStateOf(setOf(1, 2, 3, 4, 5, 6, 7)) }
    var errMsg by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        NoticeBanner(
            title = "Chạy trên điện thoại/máy tính bảng",
            message = "Hẹn giờ và chu kỳ do app tự gửi qua mạng LAN, nên máy phải bật và ở trong cùng WiFi. Để nguồn tự tắt độc lập (không cần điện thoại), hãy dùng giới hạn thời gian chạy (OHP) trong mục Nhóm & Bảo vệ.",
            containerColor = skColors.warningContainer,
            contentColor = skColors.warning
        )

        if (timerState.lastStatusMessage != null) {
            NoticeBanner(
                title = "Trạng thái hẹn giờ",
                message = timerState.lastStatusMessage,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }

        // Countdown card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Đếm ngược bật/tắt", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (timerState.countdownActive) {
                    Text(
                        "Còn ${timerState.countdownRemainingSec} giây → ${if (timerState.countdownTurnOn) "BẬT" else "TẮT"}",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Button(onClick = onCancelCountdown, colors = ButtonDefaults.buttonColors(containerColor = skColors.outputOff)) {
                        Text("Hủy đếm ngược")
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = countdownSec,
                            onValueChange = { countdownSec = it },
                            label = { Text("Số giây") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = !countdownTurnOn,
                            onClick = { countdownTurnOn = false },
                            label = { Text("TẮT") }
                        )
                        FilterChip(
                            selected = countdownTurnOn,
                            onClick = { countdownTurnOn = true },
                            label = { Text("BẬT") }
                        )
                    }
                    Button(
                        onClick = {
                            val sec = countdownSec.trim().toIntOrNull()
                            if (sec == null || sec <= 0) {
                                errMsg = "Số giây đếm ngược phải > 0"
                                return@Button
                            }
                            errMsg = null
                            onStartCountdown(sec, countdownTurnOn)
                        },
                        enabled = canWrite,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Bắt đầu đếm ngược")
                    }
                }
            }
        }

        // Cycle runner card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Chạy theo chu kỳ bật/tắt", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (timerState.cycleActive) {
                    val totalText = if (timerState.cycleTotal == 0) "∞" else timerState.cycleTotal.toString()
                    Text(
                        "Chu kỳ ${timerState.cycleCurrent}/$totalText • Pha ${if (timerState.cycleIsOnPhase) "BẬT" else "TẮT"} • còn ${timerState.cyclePhaseRemainingSec}s",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Button(onClick = onCancelCycle, colors = ButtonDefaults.buttonColors(containerColor = skColors.outputOff)) {
                        Text("Dừng chu kỳ")
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = cycleOnSec,
                            onValueChange = { cycleOnSec = it },
                            label = { Text("BẬT (s)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = cycleOffSec,
                            onValueChange = { cycleOffSec = it },
                            label = { Text("TẮT (s)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = cycleCount,
                            onValueChange = { cycleCount = it },
                            label = { Text("Số vòng (0=∞)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Button(
                        onClick = {
                            val onS = cycleOnSec.trim().toIntOrNull()
                            val offS = cycleOffSec.trim().toIntOrNull()
                            val cnt = cycleCount.trim().toIntOrNull()
                            if (onS == null || onS <= 0 || offS == null || offS <= 0 || cnt == null || cnt < 0) {
                                errMsg = "Thông số chu kỳ không hợp lệ"
                                return@Button
                            }
                            errMsg = null
                            onStartCycle(onS, offS, cnt)
                        },
                        enabled = canWrite,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Chạy chu kỳ")
                    }
                }
            }
        }

        // Weekly schedule card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Lịch theo ngày trong tuần", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                schedules.forEach { rule ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(rule.label, fontWeight = FontWeight.Medium)
                            Text(
                                String.format(
                                    Locale.US,
                                    "%02d:%02d • %s • %s",
                                    rule.hour,
                                    rule.minute,
                                    if (rule.turnOn) "BẬT" else "TẮT",
                                    formatDays(rule.daysOfWeek)
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = rule.enabled,
                            onCheckedChange = { en ->
                                onSaveSchedules(schedules.map { if (it.id == rule.id) it.copy(enabled = en) else it })
                            }
                        )
                        IconButton(onClick = { onSaveSchedules(schedules.filterNot { it.id == rule.id }) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Xóa lịch")
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))
                OutlinedTextField(
                    value = newLabel,
                    onValueChange = { newLabel = it },
                    label = { Text("Tên lịch mới") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newHour,
                        onValueChange = { newHour = it },
                        label = { Text("Giờ (0–23)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = newMin,
                        onValueChange = { newMin = it },
                        label = { Text("Phút (0–59)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(selected = !newTurnOn, onClick = { newTurnOn = false }, label = { Text("TẮT") })
                    FilterChip(selected = newTurnOn, onClick = { newTurnOn = true }, label = { Text("BẬT") })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val dayLabels = listOf(
                        Calendar.MONDAY to "T2",
                        Calendar.TUESDAY to "T3",
                        Calendar.WEDNESDAY to "T4",
                        Calendar.THURSDAY to "T5",
                        Calendar.FRIDAY to "T6",
                        Calendar.SATURDAY to "T7",
                        Calendar.SUNDAY to "CN"
                    )
                    dayLabels.forEach { (d, lbl) ->
                        FilterChip(
                            selected = d in newDays,
                            onClick = {
                                newDays = if (d in newDays) newDays - d else newDays + d
                            },
                            label = { Text(lbl) }
                        )
                    }
                }
                if (errMsg != null) {
                    Text(errMsg!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                OutlinedButton(
                    onClick = {
                        val h = newHour.trim().toIntOrNull()
                        val m = newMin.trim().toIntOrNull()
                        if (h == null || h !in 0..23 || m == null || m !in 0..59 || newDays.isEmpty()) {
                            errMsg = "Giờ/phút hoặc ngày không hợp lệ"
                            return@OutlinedButton
                        }
                        errMsg = null
                        onSaveSchedules(
                            schedules + ScheduleRule(
                                label = newLabel.ifBlank { "Lịch hẹn" },
                                daysOfWeek = newDays,
                                hour = h,
                                minute = m,
                                turnOn = newTurnOn,
                                enabled = true
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Thêm lịch hẹn")
                }
            }
        }
    }
}

@Composable
private fun SweepTab(
    canWrite: Boolean,
    sweepState: SweepState,
    savedSteps: List<SweepStepConfig>,
    savedRepeat: Int,
    onStartSweep: (List<SweepStepConfig>, Int) -> Unit,
    onPauseSweep: () -> Unit,
    onResumeSweep: () -> Unit,
    onStopSweep: (Boolean) -> Unit,
    onSaveSweepProfile: (List<SweepStepConfig>, Int) -> Unit
) {
    val skColors = LocalSkColors.current
    var steps by remember(savedSteps) { mutableStateOf(savedSteps) }
    var repeatText by remember(savedRepeat) { mutableStateOf(savedRepeat.toString()) }
    var newV by remember { mutableStateOf("5.0") }
    var newI by remember { mutableStateOf("1.0") }
    var newHold by remember { mutableStateOf("5") }
    var errMsg by remember { mutableStateOf<String?>(null) }

    val runningOrPaused = sweepState.status == SweepRunStatus.RUNNING || sweepState.status == SweepRunStatus.PAUSED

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
                Text(
                    "Trạng thái quét: ${sweepState.status.labelVi}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                if (sweepState.totalLoops > 0) {
                    Text(
                        "Vòng ${sweepState.currentLoop}/${sweepState.totalLoops} • Bước ${sweepState.currentStepIndex + 1}/${sweepState.totalSteps} • còn ${sweepState.stepRemainingSec}s",
                        fontFamily = FontFamily.Monospace
                    )
                }
                if (sweepState.message != null) {
                    Text(sweepState.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!runningOrPaused) {
                        Button(
                            onClick = {
                                val rep = repeatText.trim().toIntOrNull()
                                if (steps.isEmpty() || rep == null || rep < 1) {
                                    errMsg = "Cần ít nhất 1 bước và số vòng lặp >= 1"
                                    return@Button
                                }
                                errMsg = null
                                onSaveSweepProfile(steps, rep)
                                onStartSweep(steps, rep)
                            },
                            enabled = canWrite,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Bắt đầu quét")
                        }
                    } else {
                        if (sweepState.status == SweepRunStatus.RUNNING) {
                            OutlinedButton(onClick = onPauseSweep, modifier = Modifier.weight(1f)) {
                                Text("Tạm dừng")
                            }
                        } else {
                            Button(onClick = onResumeSweep, modifier = Modifier.weight(1f)) {
                                Text("Tiếp tục")
                            }
                        }
                        Button(
                            onClick = { onStopSweep(false) },
                            colors = ButtonDefaults.buttonColors(containerColor = skColors.warning),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Dừng ngay")
                        }
                        Button(
                            onClick = { onStopSweep(true) },
                            colors = ButtonDefaults.buttonColors(containerColor = skColors.outputOff)
                        ) {
                            Text("Dừng + TẮT")
                        }
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Danh sách bước quét", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = repeatText,
                    onValueChange = { repeatText = it },
                    label = { Text("Số vòng lặp") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                steps.forEachIndexed { idx, step ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            String.format(Locale.US, "Bước %d: %.2f V | %.3f A | giữ %d s", idx + 1, step.voltageV, step.currentA, step.holdSeconds),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        IconButton(onClick = { steps = steps.filterIndexed { i, _ -> i != idx } }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Xóa bước")
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newV,
                        onValueChange = { newV = it },
                        label = { Text("Áp (V)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = newI,
                        onValueChange = { newI = it },
                        label = { Text("Dòng (A)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = newHold,
                        onValueChange = { newHold = it },
                        label = { Text("Giữ (s)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (errMsg != null) {
                    Text(errMsg!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                OutlinedButton(
                    onClick = {
                        val v = newV.trim().replace(',', '.').toDoubleOrNull()
                        val i = newI.trim().replace(',', '.').toDoubleOrNull()
                        val h = newHold.trim().toIntOrNull()
                        if (v == null || v !in RegisterMap.V_SET_MIN..RegisterMap.V_SET_MAX ||
                            i == null || i !in RegisterMap.I_SET_MIN..RegisterMap.I_SET_MAX ||
                            h == null || h <= 0
                        ) {
                            errMsg = "Giá trị bước không hợp lệ (V: 0–40, A: 0–9.1, giữ > 0 s)"
                            return@OutlinedButton
                        }
                        errMsg = null
                        val updated = steps + SweepStepConfig(v, i, h)
                        steps = updated
                        onSaveSweepProfile(updated, repeatText.toIntOrNull()?.coerceAtLeast(1) ?: 1)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Thêm bước")
                }
            }
        }
    }
}

private fun formatDays(days: Set<Int>): String {
    if (days.size == 7) return "Hàng ngày"
    val map = mapOf(
        Calendar.MONDAY to "T2",
        Calendar.TUESDAY to "T3",
        Calendar.WEDNESDAY to "T4",
        Calendar.THURSDAY to "T5",
        Calendar.FRIDAY to "T6",
        Calendar.SATURDAY to "T7",
        Calendar.SUNDAY to "CN"
    )
    return listOf(2, 3, 4, 5, 6, 7, 1).filter { it in days }.joinToString(",") { map[it] ?: "" }
}
