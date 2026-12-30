package io.github.npv2k1.openskpower.data

import io.github.npv2k1.openskpower.protocol.DeviceStatus
import io.github.npv2k1.openskpower.protocol.OutputMode
import io.github.npv2k1.openskpower.protocol.ProtectionCode
import io.github.npv2k1.openskpower.protocol.TempUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertEvaluatorTest {
    private fun baseStatus(
        vin: Double = 24.0,
        vout: Double = 12.0,
        iout: Double = 1.0,
        power: Double = 12.0,
        mode: OutputMode = OutputMode.CV,
        outputOn: Boolean = true,
        protection: ProtectionCode = ProtectionCode.None
    ) = DeviceStatus(
        setVoltageV = 12.0,
        setCurrentA = 2.0,
        outputVoltageV = vout,
        outputCurrentA = iout,
        outputPowerW = power,
        inputVoltageV = vin,
        capacityMah = 0,
        energyMwh = 0,
        runHours = 0,
        runMinutes = 1,
        runSeconds = 0,
        internalTemp = 35.0,
        externalTemp = null,
        keyLocked = false,
        protection = protection,
        mode = mode,
        outputEnabled = outputOn,
        tempUnit = TempUnit.CELSIUS,
        backlight = 5,
        sleepMinutes = 0,
        modelCode = 22871,
        firmwareVersion = 146,
        tempIntCal = 0.0,
        tempExtCal = 0.0,
        buzzerEnabled = true,
        activeMemoryGroup = 1
    )

    @Test
    fun alertsFireOncePerIncidentAndResetWhenCleared() {
        val eval = AlertEvaluator()
        val thresholds = AlertThresholds(enabled = true, lowInputVoltageV = 19.0, lowCurrentCcAlert = true)

        // Low Vin triggers once
        val ev1 = eval.evaluate(baseStatus(vin = 18.2), connected = true, thresholds = thresholds)
        assertEquals(listOf(AlertType.LOW_INPUT_VOLTAGE), ev1.map { it.type })

        // Consecutive poll while still low must NOT repeat
        val ev2 = eval.evaluate(baseStatus(vin = 18.0), connected = true, thresholds = thresholds)
        assertTrue(ev2.isEmpty())

        // Recover above threshold
        assertTrue(eval.evaluate(baseStatus(vin = 20.5), connected = true, thresholds = thresholds).isEmpty())

        // Drop again -> fires again
        val ev3 = eval.evaluate(baseStatus(vin = 18.5), connected = true, thresholds = thresholds)
        assertEquals(listOf(AlertType.LOW_INPUT_VOLTAGE), ev3.map { it.type })
    }

    @Test
    fun ccLowCurrentProtectionDisconnectAndPowerAnomalyDeduplicate() {
        val eval = AlertEvaluator()
        val thresholds = AlertThresholds(enabled = true, lowInputVoltageV = 19.0, lowCurrentCcAlert = true)

        val status = baseStatus(
            vin = 24.0,
            vout = 5.0,
            iout = 0.01,
            power = 5.0, // 100x computed 0.05W -> anomaly? computed <= 0.1 so test anomaly separately
            mode = OutputMode.CC,
            outputOn = true,
            protection = ProtectionCode.Ocp
        )
        val ev1 = eval.evaluate(status, connected = true, thresholds = thresholds).map { it.type }.toSet()
        assertEquals(setOf(AlertType.LOW_CURRENT_CC, AlertType.PROTECTION_TRIPPED), ev1)

        // Repeat -> empty
        assertTrue(eval.evaluate(status, connected = true, thresholds = thresholds).isEmpty())

        // Disconnect fires once
        val d1 = eval.evaluate(status, connected = false, thresholds = thresholds)
        assertEquals(listOf(AlertType.CONNECTION_LOST), d1.map { it.type })
        assertTrue(eval.evaluate(status, connected = false, thresholds = thresholds).isEmpty())

        // Reconnect with power scale anomaly (computed 12W, reported 120W = 10x)
        val anom = baseStatus(vout = 12.0, iout = 1.0, power = 120.0)
        val evAnom = eval.evaluate(anom, connected = true, thresholds = thresholds)
        assertEquals(listOf(AlertType.POWER_SCALE_ANOMALY), evAnom.map { it.type })
        assertTrue(eval.evaluate(anom, connected = true, thresholds = thresholds).isEmpty())
    }
}
