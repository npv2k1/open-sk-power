package io.github.npv2k1.openskpower.protocol

/**
 * Single source of truth for Sinilink XY-SK200W Modbus registers, full device ranges,
 * and strict write whitelist enforcement.
 */
object RegisterMap {
    const val DEFAULT_PORT = 1024
    const val DEFAULT_SLAVE_ID = 1
    const val DEFAULT_HOST = "192.168.1.34"

    // Status block (read 30 registers starting at 0x0000)
    const val STATUS_BLOCK_START = 0x0000
    const val STATUS_BLOCK_COUNT = 30

    const val REG_V_SET = 0x0000          // R/W, /100 V
    const val REG_I_SET = 0x0001          // R/W, /1000 A
    const val REG_V_OUT = 0x0002          // R, /100 V
    const val REG_I_OUT = 0x0003          // R, /1000 A
    const val REG_POWER = 0x0004          // R, /100 W (unverified under load on SK200W)
    const val REG_V_IN = 0x0005           // R, /100 V
    const val REG_AH_LOW = 0x0006         // R, mAh low word
    const val REG_AH_HIGH = 0x0007        // R, mAh high word
    const val REG_WH_LOW = 0x0008         // R, mWh low word
    const val REG_WH_HIGH = 0x0009        // R, mWh high word
    const val REG_RUN_HOURS = 0x000A      // R, hours
    const val REG_RUN_MINUTES = 0x000B    // R, minutes
    const val REG_RUN_SECONDS = 0x000C    // R, seconds
    const val REG_TEMP_INT = 0x000D       // R, /10 °C or °F
    const val REG_TEMP_EXT = 0x000E       // R, /10; 8888 = no probe
    const val REG_KEY_LOCK = 0x000F       // R/W, 0/1
    const val REG_PROTECT = 0x0010        // R/W (write 0 only to clear protection)
    const val REG_CV_CC = 0x0011          // R, 0 = CV, 1 = CC
    const val REG_OUTPUT_ENABLE = 0x0012  // R/W, 0/1
    const val REG_TEMP_UNIT = 0x0013      // R/W, 0 = °C, 1 = °F
    const val REG_BACKLIGHT = 0x0014      // R/W, 0..5
    const val REG_SLEEP_MIN = 0x0015      // R/W, 0..9 minutes
    const val REG_MODEL = 0x0016          // R (SK200W = 22871 / 0x5957)
    const val REG_FIRMWARE = 0x0017       // R (SK200W = 146)
    const val REG_TEMP_INT_CAL = 0x001A   // R/W, /10 signed
    const val REG_TEMP_EXT_CAL = 0x001B   // R/W, /10 signed
    const val REG_BUZZER = 0x001C         // R/W, 0/1
    const val REG_MEMORY_GROUP = 0x001D   // R/W, 0..9 (active group / recall)

    // Forbidden / out-of-scope registers (NEVER write)
    const val REG_SLAVE_ADDR = 0x0018
    const val REG_BAUD_RATE = 0x0019
    const val REG_LEGACY_BTF = 0x0021     // Read-only reference
    const val REG_FACTORY_RESET = 0x0025  // ABSOLUTELY FORBIDDEN
    const val REG_WIFI_START = 0x0030
    const val REG_WIFI_END = 0x0034

    // Extended blocks (split so we never even scan across 0x0025)
    const val EXT_BLOCK1_START = 0x001F
    const val EXT_BLOCK1_COUNT = 5        // 0x1F..0x23
    const val EXT_BLOCK2_START = 0x0029
    const val EXT_BLOCK2_COUNT = 5        // 0x29..0x2D

    const val REG_MPPT_ENABLE = 0x001F    // R/W, 0/1
    const val REG_MPPT_FACTOR = 0x0020    // R/W, /100
    const val REG_CP_ENABLE = 0x0022      // R/W, 0/1
    const val REG_CP_POWER = 0x0023       // R/W, /10 W
    const val REG_BCH_ENABLE = 0x0029     // R/W, 0/1
    const val REG_BCH_THRESHOLD = 0x002A  // R/W, /100 V
    const val REG_BTF_ENABLE = 0x002B     // R/W, 0/1
    const val REG_BTF_CUTOFF = 0x002C     // R/W, /1000 A
    const val REG_CLOF_ENABLE = 0x002D    // R/W, 0/1

    // Memory groups M0..M9: base = 0x50 + group * 0x10, 15 registers (offsets 0..13 writable, 14 RO)
    const val MEMORY_GROUP_BASE = 0x0050
    const val MEMORY_GROUP_STRIDE = 0x0010
    const val MEMORY_GROUP_COUNT = 10
    const val MEMORY_GROUP_READ_REGS = 15
    const val MEMORY_GROUP_WRITE_REGS = 14

    const val NO_EXTERNAL_PROBE_RAW = 8888

    // Full hardware ranges (NO artificial lower app caps)
    const val V_SET_MIN = 0.0
    const val V_SET_MAX = 40.00
    const val I_SET_MIN = 0.0
    const val I_SET_MAX = 9.100
    const val CP_POWER_MIN = 0.0
    const val CP_POWER_MAX = 200.0
    const val OVP_MIN = 0.0
    const val OVP_MAX = 41.00
    const val LVP_MIN = 0.0
    const val LVP_MAX = 41.00
    const val OCP_MIN = 0.0
    const val OCP_MAX = 9.200
    const val OPP_MIN = 0.0
    const val OPP_MAX = 200.0
    const val BACKLIGHT_MIN = 0
    const val BACKLIGHT_MAX = 5
    const val SLEEP_MIN = 0
    const val SLEEP_MAX = 9
    const val GROUP_MIN = 0
    const val GROUP_MAX = 9
    const val MPPT_FACTOR_MIN = 0.0
    const val MPPT_FACTOR_MAX = 1.00
    const val BCH_THRESHOLD_MIN = 0.0
    const val BCH_THRESHOLD_MAX = 40.00
    const val BTF_CUTOFF_MIN = 0.0
    const val BTF_CUTOFF_MAX = 9.100
    const val OTP_MIN = 0
    const val OTP_MAX = 200
    const val TEMP_CAL_MIN = -9.9
    const val TEMP_CAL_MAX = 9.9
    const val OHP_HOURS_MAX = 999
    const val OHP_MINUTES_MAX = 59
    const val MAX_UINT32 = 0xFFFFFFFFL

    private val WRITABLE_SINGLE_REGISTERS = setOf(
        REG_V_SET,
        REG_I_SET,
        REG_KEY_LOCK,
        REG_PROTECT,
        REG_OUTPUT_ENABLE,
        REG_TEMP_UNIT,
        REG_BACKLIGHT,
        REG_SLEEP_MIN,
        REG_TEMP_INT_CAL,
        REG_TEMP_EXT_CAL,
        REG_BUZZER,
        REG_MEMORY_GROUP,
        // Extended block (explicitly excluding 0x21 and 0x25)
        REG_MPPT_ENABLE,
        REG_MPPT_FACTOR,
        REG_CP_ENABLE,
        REG_CP_POWER,
        REG_BCH_ENABLE,
        REG_BCH_THRESHOLD,
        REG_BTF_ENABLE,
        REG_BTF_CUTOFF,
        REG_CLOF_ENABLE
    )

    fun memoryGroupStart(groupIndex: Int): Int {
        require(groupIndex in GROUP_MIN..GROUP_MAX) { "Invalid group index: $groupIndex" }
        return MEMORY_GROUP_BASE + groupIndex * MEMORY_GROUP_STRIDE
    }

    fun isWritableRegister(address: Int): Boolean {
        if (address == REG_FACTORY_RESET || address == REG_LEGACY_BTF) return false
        if (address in WRITABLE_SINGLE_REGISTERS) return true
        val memEnd = MEMORY_GROUP_BASE + (MEMORY_GROUP_COUNT - 1) * MEMORY_GROUP_STRIDE + (MEMORY_GROUP_WRITE_REGS - 1)
        if (address in MEMORY_GROUP_BASE..memEnd) {
            val offset = (address - MEMORY_GROUP_BASE) % MEMORY_GROUP_STRIDE
            return offset in 0 until MEMORY_GROUP_WRITE_REGS
        }
        return false
    }

    /**
     * Enforces whitelist and per-register value constraints at the protocol boundary.
     */
    fun validateWrite(address: Int, rawValue: Int) {
        if (address == REG_FACTORY_RESET) {
            throw DisallowedWriteException("Tuyệt đối cấm ghi thanh ghi khôi phục cài đặt gốc (0x0025)")
        }
        if (!isWritableRegister(address)) {
            throw DisallowedWriteException("Thanh ghi 0x${address.toString(16).padStart(4, '0')} không nằm trong danh sách trắng ghi")
        }
        if (rawValue !in 0..0xFFFF) {
            throw DisallowedWriteException("Giá trị thô vượt ngoài phạm vi 16-bit (0..65535): $rawValue")
        }
        when (address) {
            REG_PROTECT -> if (rawValue != 0) {
                throw DisallowedWriteException("Thanh ghi bảo vệ (0x0010) chỉ cho phép ghi 0 để xóa mã")
            }
            REG_BACKLIGHT -> if (rawValue !in BACKLIGHT_MIN..BACKLIGHT_MAX) {
                throw DisallowedWriteException("Đèn nền (0x0014) chỉ cho phép $BACKLIGHT_MIN..$BACKLIGHT_MAX, nhận $rawValue")
            }
            REG_SLEEP_MIN -> if (rawValue !in SLEEP_MIN..SLEEP_MAX) {
                throw DisallowedWriteException("Thời gian chờ tắt màn hình (0x0015) chỉ cho phép $SLEEP_MIN..$SLEEP_MAX phút, nhận $rawValue")
            }
            REG_MEMORY_GROUP -> if (rawValue !in GROUP_MIN..GROUP_MAX) {
                throw DisallowedWriteException("Nhóm nhớ (0x001D) chỉ cho phép $GROUP_MIN..$GROUP_MAX, nhận $rawValue")
            }
            REG_KEY_LOCK, REG_OUTPUT_ENABLE, REG_TEMP_UNIT, REG_BUZZER,
            REG_MPPT_ENABLE, REG_CP_ENABLE, REG_BCH_ENABLE, REG_BTF_ENABLE, REG_CLOF_ENABLE -> {
                if (rawValue != 0 && rawValue != 1) {
                    throw DisallowedWriteException("Thanh ghi bật/tắt 0x${address.toString(16)} chỉ nhận 0 hoặc 1, nhận $rawValue")
                }
            }
        }
    }
}
