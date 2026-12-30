package io.github.npv2k1.openskpower.protocol

import java.util.Locale

sealed class ProtectionCode(val code: Int, val shortName: String, val descriptionVi: String) {
    data object None : ProtectionCode(0, "OK", "Bình thường")
    data object Ovp : ProtectionCode(1, "OVP", "Quá áp đầu ra (OVP)")
    data object Ocp : ProtectionCode(2, "OCP", "Quá dòng đầu ra (OCP)")
    data object Opp : ProtectionCode(3, "OPP", "Quá công suất (OPP)")
    data object Lvp : ProtectionCode(4, "LVP", "Áp đầu vào thấp (LVP)")
    data object Oah : ProtectionCode(5, "OAH", "Đạt giới hạn điện lượng (OAH)")
    data object Ohp : ProtectionCode(6, "OHP", "Đạt giới hạn thời gian chạy (OHP)")
    data object Otp : ProtectionCode(7, "OTP", "Quá nhiệt bên trong (OTP)")
    data object Oep : ProtectionCode(8, "OEP", "Quá nhiệt đầu dò ngoài (OEP)")
    data object Owh : ProtectionCode(9, "OWH", "Đạt giới hạn năng lượng (OWH)")
    data object Icp : ProtectionCode(10, "ICP", "Bảo vệ đầu vào / ngược cực (ICP)")
    data object Etp : ProtectionCode(11, "ETP", "Bảo vệ nhiệt độ ngoài (ETP)")
    data class Unknown(val rawCode: Int) : ProtectionCode(rawCode, "CODE $rawCode", "Mã bảo vệ lạ ($rawCode)")

    val isTripped: Boolean get() = code != 0

    companion object {
        fun fromCode(code: Int): ProtectionCode = when (code) {
            0 -> None
            1 -> Ovp
            2 -> Ocp
            3 -> Opp
            4 -> Lvp
            5 -> Oah
            6 -> Ohp
            7 -> Otp
            8 -> Oep
            9 -> Owh
            10 -> Icp
            11 -> Etp
            else -> Unknown(code)
        }
    }
}

enum class OutputMode(val label: String) {
    CV("CV"),
    CC("CC")
}

enum class TempUnit(val rawValue: Int, val symbol: String) {
    CELSIUS(0, "°C"),
    FAHRENHEIT(1, "°F");

    companion object {
        fun fromRaw(raw: Int): TempUnit = if (raw == 1) FAHRENHEIT else CELSIUS
    }
}

data class PowerScaleAnomaly(
    val reportedWatts: Double,
    val computedWatts: Double,
    val ratio: Double
)

data class DeviceStatus(
    val setVoltageV: Double,
    val setCurrentA: Double,
    val outputVoltageV: Double,
    val outputCurrentA: Double,
    val outputPowerW: Double,
    val inputVoltageV: Double,
    val capacityMah: Long,
    val energyMwh: Long,
    val runHours: Int,
    val runMinutes: Int,
    val runSeconds: Int,
    val internalTemp: Double,
    val externalTemp: Double?, // null when raw == 8888 (no probe)
    val keyLocked: Boolean,
    val protection: ProtectionCode,
    val mode: OutputMode,
    val outputEnabled: Boolean,
    val tempUnit: TempUnit,
    val backlight: Int,
    val sleepMinutes: Int,
    val modelCode: Int,
    val firmwareVersion: Int,
    val tempIntCal: Double,
    val tempExtCal: Double,
    val buzzerEnabled: Boolean,
    val activeMemoryGroup: Int
) {
    val runTimeFormatted: String
        get() = String.format(Locale.US, "%d:%02d:%02d", runHours, runMinutes, runSeconds)

    val computedPowerW: Double
        get() = outputVoltageV * outputCurrentA

    /**
     * Detects significant mismatch (e.g. ~10x scale difference) between register 0x04
     * and V*I when under load. Never silently alters outputPowerW.
     */
    fun detectPowerScaleAnomaly(): PowerScaleAnomaly? {
        if (!outputEnabled || outputVoltageV < 0.5 || outputCurrentA < 0.05) return null
        val computed = computedPowerW
        if (computed <= 0.1 || outputPowerW <= 0.0) return null
        val ratio = outputPowerW / computed
        return if (ratio > 5.0 || ratio < 0.2) {
            PowerScaleAnomaly(outputPowerW, computed, ratio)
        } else null
    }
}

data class ExtendedSettings(
    val mpptEnabled: Boolean,
    val mpptFactor: Double,
    val legacyCutoffCurrentA: Double, // 0x21 read-only reference
    val cpEnabled: Boolean,
    val cpPowerW: Double,
    val bchEnabled: Boolean,
    val bchThresholdV: Double,
    val btfEnabled: Boolean,
    val btfCutoffCurrentA: Double,
    val clofEnabled: Boolean
)

data class MemoryGroup(
    val groupIndex: Int,
    val setVoltageV: Double,
    val setCurrentA: Double,
    val lvpV: Double,
    val ovpV: Double,
    val ocpA: Double,
    val oppW: Double,
    val ohpHours: Int,
    val ohpMinutes: Int,
    val oahMah: Long,
    val owh10mWh: Long, // Unit from unverified reference table: 10 mWh
    val otpDeg: Int,
    val powerOnOutput: Boolean,
    val extTempProtectionRaw: Int // Offset 14, read-only (unknown scale)
) {
    /**
     * Returns the 14 writable registers (offsets 0..13) for FC 0x10 save.
     * Offset 14 is intentionally excluded.
     */
    fun toWritableRegisters(): List<Int> {
        val (oahLow, oahHigh) = ScaleUtils.splitLowHighWords(oahMah)
        val (owhLow, owhHigh) = ScaleUtils.splitLowHighWords(owh10mWh)
        return listOf(
            ScaleUtils.voltsToRaw(setVoltageV),
            ScaleUtils.ampsToRaw(setCurrentA),
            ScaleUtils.voltsToRaw(lvpV),
            ScaleUtils.voltsToRaw(ovpV),
            ScaleUtils.ampsToRaw(ocpA),
            ScaleUtils.powerTenthsToRaw(oppW),
            ohpHours.coerceIn(0, 0xFFFF),
            ohpMinutes.coerceIn(0, 59),
            oahLow,
            oahHigh,
            owhLow,
            owhHigh,
            otpDeg.coerceIn(0, 0xFFFF),
            if (powerOnOutput) 1 else 0
        )
    }
}

object DeviceDecoder {
    fun decodeStatusBlock(regs: List<Int>): DeviceStatus {
        require(regs.size >= RegisterMap.STATUS_BLOCK_COUNT) {
            "Expected at least ${RegisterMap.STATUS_BLOCK_COUNT} status registers, got ${regs.size}"
        }
        val extTempRaw = regs[RegisterMap.REG_TEMP_EXT] and 0xFFFF
        return DeviceStatus(
            setVoltageV = ScaleUtils.rawToVolts(regs[RegisterMap.REG_V_SET]),
            setCurrentA = ScaleUtils.rawToAmps(regs[RegisterMap.REG_I_SET]),
            outputVoltageV = ScaleUtils.rawToVolts(regs[RegisterMap.REG_V_OUT]),
            outputCurrentA = ScaleUtils.rawToAmps(regs[RegisterMap.REG_I_OUT]),
            outputPowerW = ScaleUtils.power04RawToWatts(regs[RegisterMap.REG_POWER]),
            inputVoltageV = ScaleUtils.rawToVolts(regs[RegisterMap.REG_V_IN]),
            capacityMah = ScaleUtils.combineLowHighWords(
                regs[RegisterMap.REG_AH_LOW],
                regs[RegisterMap.REG_AH_HIGH]
            ),
            energyMwh = ScaleUtils.combineLowHighWords(
                regs[RegisterMap.REG_WH_LOW],
                regs[RegisterMap.REG_WH_HIGH]
            ),
            runHours = regs[RegisterMap.REG_RUN_HOURS] and 0xFFFF,
            runMinutes = regs[RegisterMap.REG_RUN_MINUTES] and 0xFFFF,
            runSeconds = regs[RegisterMap.REG_RUN_SECONDS] and 0xFFFF,
            internalTemp = ScaleUtils.rawSignedToTempTenths(regs[RegisterMap.REG_TEMP_INT]),
            externalTemp = if (extTempRaw == RegisterMap.NO_EXTERNAL_PROBE_RAW) {
                null
            } else {
                ScaleUtils.rawSignedToTempTenths(extTempRaw)
            },
            keyLocked = (regs[RegisterMap.REG_KEY_LOCK] and 0xFFFF) != 0,
            protection = ProtectionCode.fromCode(regs[RegisterMap.REG_PROTECT] and 0xFFFF),
            mode = if ((regs[RegisterMap.REG_CV_CC] and 0xFFFF) == 1) OutputMode.CC else OutputMode.CV,
            outputEnabled = (regs[RegisterMap.REG_OUTPUT_ENABLE] and 0xFFFF) != 0,
            tempUnit = TempUnit.fromRaw(regs[RegisterMap.REG_TEMP_UNIT] and 0xFFFF),
            backlight = regs[RegisterMap.REG_BACKLIGHT] and 0xFFFF,
            sleepMinutes = regs[RegisterMap.REG_SLEEP_MIN] and 0xFFFF,
            modelCode = regs[RegisterMap.REG_MODEL] and 0xFFFF,
            firmwareVersion = regs[RegisterMap.REG_FIRMWARE] and 0xFFFF,
            tempIntCal = ScaleUtils.rawSignedToTempTenths(regs[RegisterMap.REG_TEMP_INT_CAL]),
            tempExtCal = ScaleUtils.rawSignedToTempTenths(regs[RegisterMap.REG_TEMP_EXT_CAL]),
            buzzerEnabled = (regs[RegisterMap.REG_BUZZER] and 0xFFFF) != 0,
            activeMemoryGroup = regs[RegisterMap.REG_MEMORY_GROUP] and 0xFFFF
        )
    }

    /**
     * block1: 5 registers from 0x001F..0x0023
     * block2: 5 registers from 0x0029..0x002D
     */
    fun decodeExtendedBlocks(block1: List<Int>, block2: List<Int>): ExtendedSettings {
        require(block1.size >= RegisterMap.EXT_BLOCK1_COUNT) {
            "Expected ${RegisterMap.EXT_BLOCK1_COUNT} regs in block1, got ${block1.size}"
        }
        require(block2.size >= RegisterMap.EXT_BLOCK2_COUNT) {
            "Expected ${RegisterMap.EXT_BLOCK2_COUNT} regs in block2, got ${block2.size}"
        }
        return ExtendedSettings(
            mpptEnabled = (block1[0] and 0xFFFF) != 0,
            mpptFactor = ScaleUtils.rawToMpptFactor(block1[1]),
            legacyCutoffCurrentA = ScaleUtils.rawToAmps(block1[2]),
            cpEnabled = (block1[3] and 0xFFFF) != 0,
            cpPowerW = ScaleUtils.rawToPowerTenths(block1[4]),
            bchEnabled = (block2[0] and 0xFFFF) != 0,
            bchThresholdV = ScaleUtils.rawToVolts(block2[1]),
            btfEnabled = (block2[2] and 0xFFFF) != 0,
            btfCutoffCurrentA = ScaleUtils.rawToAmps(block2[3]),
            clofEnabled = (block2[4] and 0xFFFF) != 0
        )
    }

    fun decodeMemoryGroup(groupIndex: Int, regs: List<Int>): MemoryGroup {
        require(groupIndex in RegisterMap.GROUP_MIN..RegisterMap.GROUP_MAX) {
            "Invalid group index: $groupIndex"
        }
        require(regs.size >= RegisterMap.MEMORY_GROUP_READ_REGS) {
            "Expected ${RegisterMap.MEMORY_GROUP_READ_REGS} group regs, got ${regs.size}"
        }
        return MemoryGroup(
            groupIndex = groupIndex,
            setVoltageV = ScaleUtils.rawToVolts(regs[0]),
            setCurrentA = ScaleUtils.rawToAmps(regs[1]),
            lvpV = ScaleUtils.rawToVolts(regs[2]),
            ovpV = ScaleUtils.rawToVolts(regs[3]),
            ocpA = ScaleUtils.rawToAmps(regs[4]),
            oppW = ScaleUtils.rawToPowerTenths(regs[5]),
            ohpHours = regs[6] and 0xFFFF,
            ohpMinutes = regs[7] and 0xFFFF,
            oahMah = ScaleUtils.combineLowHighWords(regs[8], regs[9]),
            owh10mWh = ScaleUtils.combineLowHighWords(regs[10], regs[11]),
            otpDeg = regs[12] and 0xFFFF,
            powerOnOutput = (regs[13] and 0xFFFF) != 0,
            extTempProtectionRaw = regs[14] and 0xFFFF
        )
    }
}
