package io.github.npv2k1.openskpower.automation

import io.github.npv2k1.openskpower.data.ScheduleRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Calendar

data class TimerState(
    val countdownActive: Boolean = false,
    val countdownTurnOn: Boolean = false,
    val countdownRemainingSec: Int = 0,
    val cycleActive: Boolean = false,
    val cycleIsOnPhase: Boolean = false,
    val cyclePhaseRemainingSec: Int = 0,
    val cycleCurrent: Int = 0,
    val cycleTotal: Int = 0, // 0 = infinite
    val lastStatusMessage: String? = null
)

/**
 * App-side countdown, weekly schedule, and on/off cycle controller.
 * Stops immediately and invokes [onStoppedAlert] if connection is lost while running.
 */
class TimerController(
    private val scope: CoroutineScope,
    private val isConnected: () -> Boolean,
    private val setOutput: suspend (Boolean) -> Boolean,
    private val getSchedules: () -> List<ScheduleRule>,
    private val onStoppedAlert: (title: String, message: String) -> Unit,
    private val tickIntervalMs: Long = 1000L,
    private val clockNow: () -> Calendar = { Calendar.getInstance() }
) {
    private val _state = MutableStateFlow(TimerState())
    val state: StateFlow<TimerState> = _state.asStateFlow()

    private var countdownJob: Job? = null
    private var cycleJob: Job? = null
    private var scheduleJob: Job? = null
    private val firedScheduleMinuteKeys = mutableSetOf<String>()

    fun startScheduleMonitor() {
        if (scheduleJob?.isActive == true) return
        scheduleJob = scope.launch {
            while (isActive) {
                evaluateSchedulesOnce()
                delay(tickIntervalMs)
            }
        }
    }

    fun stopScheduleMonitor() {
        scheduleJob?.cancel()
        scheduleJob = null
    }

    internal suspend fun evaluateSchedulesOnce() {
        val cal = clockNow()
        val dow = cal.get(Calendar.DAY_OF_WEEK) // 1=Sun..7=Sat
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        val dateKey = "${cal.get(Calendar.YEAR)}-${cal.get(Calendar.DAY_OF_YEAR)}-$hour:$minute"

        for (rule in getSchedules()) {
            if (!rule.enabled || dow !in rule.daysOfWeek) continue
            if (rule.hour == hour && rule.minute == minute) {
                val fireKey = "${rule.id}@$dateKey"
                if (firedScheduleMinuteKeys.add(fireKey)) {
                    if (!isConnected()) {
                        onStoppedAlert("Lịch hẹn bị bỏ qua", "Không thể chạy '${rule.label}' vì mất kết nối nguồn.")
                        _state.update { it.copy(lastStatusMessage = "Bỏ qua '${rule.label}': mất kết nối") }
                        continue
                    }
                    val ok = setOutput(rule.turnOn)
                    val act = if (rule.turnOn) "BẬT" else "TẮT"
                    _state.update {
                        it.copy(
                            lastStatusMessage = if (ok) "Lịch '${rule.label}': đã gửi $act" else "Lịch '${rule.label}': gửi $act thất bại"
                        )
                    }
                }
            }
        }
        // Keep key set bounded
        if (firedScheduleMinuteKeys.size > 200) {
            firedScheduleMinuteKeys.clear()
        }
    }

    fun startCountdown(durationSeconds: Int, turnOn: Boolean) {
        require(durationSeconds > 0) { "Thời gian đếm ngược phải > 0 giây" }
        countdownJob?.cancel()
        _state.update {
            it.copy(
                countdownActive = true,
                countdownTurnOn = turnOn,
                countdownRemainingSec = durationSeconds,
                lastStatusMessage = "Đang đếm ngược $durationSeconds giây để ${if (turnOn) "BẬT" else "TẮT"}."
            )
        }
        countdownJob = scope.launch {
            var remaining = durationSeconds
            while (remaining > 0 && isActive) {
                delay(tickIntervalMs)
                if (!isConnected()) {
                    stopCountdownInternal("Hẹn giờ đã dừng", "Mất kết nối với nguồn trong khi đếm ngược.")
                    return@launch
                }
                remaining--
                _state.update { it.copy(countdownRemainingSec = remaining) }
            }
            if (!isActive) return@launch
            if (!isConnected()) {
                stopCountdownInternal("Hẹn giờ đã dừng", "Mất kết nối trước khi thực thi lệnh hẹn giờ.")
                return@launch
            }
            val ok = setOutput(turnOn)
            _state.update {
                it.copy(
                    countdownActive = false,
                    countdownRemainingSec = 0,
                    lastStatusMessage = if (ok) {
                        "Hoàn tất đếm ngược: đã ${if (turnOn) "BẬT" else "TẮT"} đầu ra."
                    } else {
                        "Đếm ngược kết thúc nhưng lệnh ${if (turnOn) "BẬT" else "TẮT"} thất bại."
                    }
                )
            }
        }
    }

    fun cancelCountdown() {
        countdownJob?.cancel()
        countdownJob = null
        _state.update {
            it.copy(
                countdownActive = false,
                countdownRemainingSec = 0,
                lastStatusMessage = "Đã hủy đếm ngược."
            )
        }
    }

    fun startCycle(onSeconds: Int, offSeconds: Int, totalCycles: Int) {
        require(onSeconds > 0 && offSeconds > 0) { "Thời gian BẬT và TẮT phải > 0 giây" }
        require(totalCycles >= 0) { "Số chu kỳ phải >= 0" }
        cycleJob?.cancel()
        cycleJob = scope.launch {
            var cycle = 1
            while (isActive && (totalCycles == 0 || cycle <= totalCycles)) {
                if (!isConnected()) {
                    stopCycleInternal("Chu kỳ đã dừng", "Mất kết nối với nguồn.")
                    return@launch
                }
                val onOk = setOutput(true)
                if (!onOk) {
                    stopCycleInternal("Chu kỳ đã dừng", "Không thể bật đầu ra ở chu kỳ $cycle.")
                    return@launch
                }
                if (!runPhase(cycle, totalCycles, isOn = true, seconds = onSeconds)) return@launch

                if (!isConnected()) {
                    stopCycleInternal("Chu kỳ đã dừng", "Mất kết nối với nguồn.")
                    return@launch
                }
                val offOk = setOutput(false)
                if (!offOk) {
                    stopCycleInternal("Chu kỳ đã dừng", "Không thể tắt đầu ra ở chu kỳ $cycle.")
                    return@launch
                }
                if (!runPhase(cycle, totalCycles, isOn = false, seconds = offSeconds)) return@launch
                cycle++
            }
            _state.update {
                it.copy(
                    cycleActive = false,
                    cyclePhaseRemainingSec = 0,
                    lastStatusMessage = "Đã hoàn tất $totalCycles chu kỳ."
                )
            }
        }
    }

    private suspend fun runPhase(cycle: Int, total: Int, isOn: Boolean, seconds: Int): Boolean {
        var remaining = seconds
        _state.update {
            it.copy(
                cycleActive = true,
                cycleCurrent = cycle,
                cycleTotal = total,
                cycleIsOnPhase = isOn,
                cyclePhaseRemainingSec = remaining
            )
        }
        while (remaining > 0) {
            delay(tickIntervalMs)
            if (!isConnected()) {
                stopCycleInternal("Chu kỳ đã dừng", "Mất kết nối với nguồn trong pha ${if (isOn) "BẬT" else "TẮT"}.")
                return false
            }
            remaining--
            _state.update { it.copy(cyclePhaseRemainingSec = remaining) }
        }
        return true
    }

    fun cancelCycle() {
        cycleJob?.cancel()
        cycleJob = null
        _state.update {
            it.copy(
                cycleActive = false,
                cyclePhaseRemainingSec = 0,
                lastStatusMessage = "Đã dừng chạy theo chu kỳ."
            )
        }
    }

    private fun stopCountdownInternal(title: String, message: String) {
        _state.update {
            it.copy(countdownActive = false, countdownRemainingSec = 0, lastStatusMessage = message)
        }
        onStoppedAlert(title, message)
    }

    private fun stopCycleInternal(title: String, message: String) {
        _state.update {
            it.copy(cycleActive = false, cyclePhaseRemainingSec = 0, lastStatusMessage = message)
        }
        onStoppedAlert(title, message)
    }
}
