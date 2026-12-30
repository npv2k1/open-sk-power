package io.github.npv2k1.openskpower.automation

import io.github.npv2k1.openskpower.data.SweepStepConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class SweepRunStatus(val labelVi: String) {
    IDLE("Sẵn sàng"),
    RUNNING("Đang chạy"),
    PAUSED("Tạm dừng"),
    COMPLETED("Hoàn tất"),
    STOPPED_ERROR("Dừng do lỗi")
}

data class SweepState(
    val status: SweepRunStatus = SweepRunStatus.IDLE,
    val currentLoop: Int = 0,
    val totalLoops: Int = 0,
    val currentStepIndex: Int = 0,
    val totalSteps: Int = 0,
    val stepRemainingSec: Int = 0,
    val message: String? = null
)

/**
 * Multi-step voltage/current sweep runner with pause, resume, immediate stop,
 * and strict disconnect/error abort.
 */
class SweepController(
    private val scope: CoroutineScope,
    private val isConnected: () -> Boolean,
    private val applyStep: suspend (voltageV: Double, currentA: Double) -> Boolean,
    private val setOutputOff: suspend () -> Boolean,
    private val onStoppedAlert: (title: String, message: String) -> Unit,
    private val tickIntervalMs: Long = 1000L
) {
    private val _state = MutableStateFlow(SweepState())
    val state: StateFlow<SweepState> = _state.asStateFlow()

    private var job: Job? = null
    @Volatile private var paused = false

    fun start(steps: List<SweepStepConfig>, repeatCount: Int) {
        require(steps.isNotEmpty()) { "Cần ít nhất 1 bước quét" }
        require(repeatCount >= 1) { "Số vòng lặp phải >= 1" }
        job?.cancel()
        paused = false
        job = scope.launch {
            for (loop in 1..repeatCount) {
                for ((idx, step) in steps.withIndex()) {
                    while (paused && isActive) {
                        delay(tickIntervalMs)
                    }
                    if (!isActive) return@launch
                    if (!isConnected()) {
                        abort("Mất kết nối nguồn ở vòng $loop, bước ${idx + 1}. Đã dừng quét.")
                        return@launch
                    }
                    val ok = applyStep(step.voltageV, step.currentA)
                    if (!ok) {
                        abort("Ghi thông số thất bại ở vòng $loop, bước ${idx + 1}. Đã dừng quét.")
                        return@launch
                    }
                    var remaining = step.holdSeconds.coerceAtLeast(1)
                    _state.value = SweepState(
                        status = SweepRunStatus.RUNNING,
                        currentLoop = loop,
                        totalLoops = repeatCount,
                        currentStepIndex = idx,
                        totalSteps = steps.size,
                        stepRemainingSec = remaining,
                        message = "Đang giữ ${step.voltageV} V / ${step.currentA} A"
                    )
                    while (remaining > 0 && isActive) {
                        delay(tickIntervalMs)
                        if (paused) {
                            _state.update { it.copy(status = SweepRunStatus.PAUSED, message = "Đang tạm dừng") }
                            continue
                        }
                        if (!isConnected()) {
                            abort("Mất kết nối nguồn trong khi giữ bước ${idx + 1}. Đã dừng quét.")
                            return@launch
                        }
                        remaining--
                        _state.update {
                            it.copy(
                                status = SweepRunStatus.RUNNING,
                                stepRemainingSec = remaining,
                                message = "Đang giữ ${step.voltageV} V / ${step.currentA} A"
                            )
                        }
                    }
                }
            }
            _state.value = SweepState(
                status = SweepRunStatus.COMPLETED,
                currentLoop = repeatCount,
                totalLoops = repeatCount,
                currentStepIndex = steps.size - 1,
                totalSteps = steps.size,
                stepRemainingSec = 0,
                message = "Đã hoàn tất $repeatCount vòng quét."
            )
        }
    }

    fun pause() {
        if (_state.value.status == SweepRunStatus.RUNNING) {
            paused = true
            _state.update { it.copy(status = SweepRunStatus.PAUSED, message = "Đang tạm dừng") }
        }
    }

    fun resume() {
        if (_state.value.status == SweepRunStatus.PAUSED) {
            paused = false
            _state.update { it.copy(status = SweepRunStatus.RUNNING, message = "Tiếp tục chạy quét") }
        }
    }

    fun stop(turnOffOutput: Boolean = false) {
        job?.cancel()
        job = null
        paused = false
        _state.value = SweepState(
            status = SweepRunStatus.IDLE,
            message = if (turnOffOutput) "Đã dừng quét và gửi lệnh TẮT đầu ra." else "Đã dừng chuỗi quét."
        )
        if (turnOffOutput) {
            scope.launch { setOutputOff() }
        }
    }

    private fun abort(reason: String) {
        paused = false
        _state.update {
            it.copy(status = SweepRunStatus.STOPPED_ERROR, message = reason)
        }
        onStoppedAlert("Chuỗi quét đã dừng", reason)
    }
}
