package io.github.npv2k1.openskpower.data

import io.github.npv2k1.openskpower.protocol.DeviceStatus
import io.github.npv2k1.openskpower.protocol.OutputMode
import java.util.Locale

enum class AlertType {
    LOW_INPUT_VOLTAGE,
    LOW_CURRENT_CC,
    PROTECTION_TRIPPED,
    CONNECTION_LOST,
    POWER_SCALE_ANOMALY,
    AUTOMATION_STOPPED
}

data class AlertEvent(
    val type: AlertType,
    val title: String,
    val message: String,
    val timestampMs: Long
)

data class AlertThresholds(
    val enabled: Boolean = true,
    val lowInputVoltageV: Double = 19.0,
    val lowCurrentCcAlert: Boolean = true,
    val lowCurrentCcThresholdA: Double = 0.02
)

/**
 * Deduplicated alert evaluator.
 * Each incident emits an AlertEvent ONCE when it enters the active condition
 * and does NOT emit again until the condition clears and later recurs.
 */
class AlertEvaluator {
    private val activeIncidents = mutableSetOf<AlertType>()

    fun evaluate(
        status: DeviceStatus?,
        connected: Boolean,
        thresholds: AlertThresholds,
        nowMs: Long = System.currentTimeMillis()
    ): List<AlertEvent> {
        if (!thresholds.enabled) {
            activeIncidents.clear()
            return emptyList()
        }
        val triggered = mutableListOf<AlertEvent>()

        // 1. Connection lost
        if (!connected) {
            if (activeIncidents.add(AlertType.CONNECTION_LOST)) {
                triggered += AlertEvent(
                    type = AlertType.CONNECTION_LOST,
                    title = "Mất kết nối nguồn",
                    message = "Không đọc được dữ liệu từ nguồn XY-SK200W. Các nút ghi đã bị khóa (trừ Tắt đầu ra).",
                    timestampMs = nowMs
                )
            }
            // Do not falsely clear device-side alerts while disconnected, nor re-fire them on stale data
            return triggered
        } else {
            activeIncidents.remove(AlertType.CONNECTION_LOST)
        }

        if (status == null) return triggered

        // 2. Input voltage below threshold
        if (status.inputVoltageV < thresholds.lowInputVoltageV) {
            if (activeIncidents.add(AlertType.LOW_INPUT_VOLTAGE)) {
                triggered += AlertEvent(
                    type = AlertType.LOW_INPUT_VOLTAGE,
                    title = "Áp đầu vào thấp",
                    message = String.format(
                        Locale.US,
                        "Áp vào hiện tại %.2f V thấp hơn ngưỡng %.2f V.",
                        status.inputVoltageV,
                        thresholds.lowInputVoltageV
                    ),
                    timestampMs = nowMs
                )
            }
        } else {
            activeIncidents.remove(AlertType.LOW_INPUT_VOLTAGE)
        }

        // 3. CC mode with very low current while output is ON
        val isLowCurrentCc = thresholds.lowCurrentCcAlert &&
            status.outputEnabled &&
            status.mode == OutputMode.CC &&
            status.outputCurrentA < thresholds.lowCurrentCcThresholdA
        if (isLowCurrentCc) {
            if (activeIncidents.add(AlertType.LOW_CURRENT_CC)) {
                triggered += AlertEvent(
                    type = AlertType.LOW_CURRENT_CC,
                    title = "Chế độ CC dòng rất thấp",
                    message = String.format(
                        Locale.US,
                        "Nguồn đang ở CC nhưng dòng ra chỉ %.3f A (< %.3f A).",
                        status.outputCurrentA,
                        thresholds.lowCurrentCcThresholdA
                    ),
                    timestampMs = nowMs
                )
            }
        } else {
            activeIncidents.remove(AlertType.LOW_CURRENT_CC)
        }

        // 4. Protection tripped
        if (status.protection.isTripped) {
            if (activeIncidents.add(AlertType.PROTECTION_TRIPPED)) {
                triggered += AlertEvent(
                    type = AlertType.PROTECTION_TRIPPED,
                    title = "Kích hoạt bảo vệ: ${status.protection.shortName}",
                    message = status.protection.descriptionVi,
                    timestampMs = nowMs
                )
            }
        } else {
            activeIncidents.remove(AlertType.PROTECTION_TRIPPED)
        }

        // 5. Register 0x04 power scale anomaly
        val anomaly = status.detectPowerScaleAnomaly()
        if (anomaly != null) {
            if (activeIncidents.add(AlertType.POWER_SCALE_ANOMALY)) {
                triggered += AlertEvent(
                    type = AlertType.POWER_SCALE_ANOMALY,
                    title = "Cảnh báo lệch thang công suất 0x04",
                    message = String.format(
                        Locale.US,
                        "Thanh ghi 0x04 báo %.2f W nhưng V×I là %.2f W (tỷ lệ %.1f×). App giữ nguyên số gốc để bạn kiểm tra.",
                        anomaly.reportedWatts,
                        anomaly.computedWatts,
                        anomaly.ratio
                    ),
                    timestampMs = nowMs
                )
            }
        } else {
            activeIncidents.remove(AlertType.POWER_SCALE_ANOMALY)
        }

        return triggered
    }

    fun currentActiveTypes(): Set<AlertType> = activeIncidents.toSet()

    fun reset() {
        activeIncidents.clear()
    }
}
