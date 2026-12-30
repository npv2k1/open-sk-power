package io.github.npv2k1.openskpower.protocol

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Deterministic scaling helpers using BigDecimal HALF_UP rounding to avoid
 * floating-point truncation bugs (e.g., 4.13 * 100 = 412.99999999999994).
 */
object ScaleUtils {
    private fun scaleHalfUp(value: Double, factor: Int): Int {
        require(value.isFinite()) { "Value must be finite: $value" }
        return BigDecimal.valueOf(value)
            .multiply(BigDecimal.valueOf(factor.toLong()))
            .setScale(0, RoundingMode.HALF_UP)
            .intValueExact()
    }

    fun voltsToRaw(volts: Double): Int = scaleHalfUp(volts, 100)
    fun rawToVolts(raw: Int): Double = (raw and 0xFFFF) / 100.0

    fun ampsToRaw(amps: Double): Int = scaleHalfUp(amps, 1000)
    fun rawToAmps(raw: Int): Double = (raw and 0xFFFF) / 1000.0

    /** Register 0x04 output power scale (/100 W). */
    fun power04RawToWatts(raw: Int): Double = (raw and 0xFFFF) / 100.0

    /** CP_SET (0x23) and OPP (memory offset 5) scale (/10 W). */
    fun powerTenthsToRaw(watts: Double): Int = scaleHalfUp(watts, 10)
    fun rawToPowerTenths(raw: Int): Double = (raw and 0xFFFF) / 10.0

    /** Signed temperature / calibration scale (/10). */
    fun tempTenthsToRawSigned(temp: Double): Int {
        val scaled = scaleHalfUp(temp, 10)
        return scaled and 0xFFFF
    }

    fun rawSignedToTempTenths(raw: Int): Double = (raw and 0xFFFF).toShort().toDouble() / 10.0

    /** MPPT factor scale (/100, range 0.00..1.00). */
    fun mpptFactorToRaw(factor: Double): Int = scaleHalfUp(factor, 100)
    fun rawToMpptFactor(raw: Int): Double = (raw and 0xFFFF) / 100.0

    /** Combines two unsigned 16-bit registers: low word first, then high word. */
    fun combineLowHighWords(low: Int, high: Int): Long {
        val lo = low.toLong() and 0xFFFFL
        val hi = high.toLong() and 0xFFFFL
        return lo or (hi shl 16)
    }

    /** Splits an unsigned 32-bit value into (lowWord, highWord). */
    fun splitLowHighWords(value: Long): Pair<Int, Int> {
        require(value in 0L..0xFFFFFFFFL) { "Value out of uint32 range: $value" }
        val lo = (value and 0xFFFFL).toInt()
        val hi = ((value ushr 16) and 0xFFFFL).toInt()
        return Pair(lo, hi)
    }
}
