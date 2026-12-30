package io.github.npv2k1.openskpower.protocol

/**
 * Modbus RTU CRC-16 calculator (init 0xFFFF, reflected polynomial 0xA001).
 * Transmitted little-endian (low byte first, high byte second).
 */
object Crc16Modbus {
    fun compute(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Int {
        require(offset >= 0 && length >= 0 && offset + length <= data.size) {
            "Invalid slice: offset=$offset, length=$length, size=${data.size}"
        }
        var crc = 0xFFFF
        for (i in offset until offset + length) {
            crc = crc xor (data[i].toInt() and 0xFF)
            repeat(8) {
                crc = if ((crc and 0x0001) != 0) {
                    (crc ushr 1) xor 0xA001
                } else {
                    crc ushr 1
                }
            }
        }
        return crc and 0xFFFF
    }

    fun appendCrc(payload: ByteArray): ByteArray {
        val crc = compute(payload)
        val out = ByteArray(payload.size + 2)
        payload.copyInto(out)
        out[payload.size] = (crc and 0xFF).toByte()
        out[payload.size + 1] = ((crc ushr 8) and 0xFF).toByte()
        return out
    }

    fun verifyCrc(frame: ByteArray, length: Int = frame.size): Boolean {
        if (length < 4 || length > frame.size) return false
        val expected = compute(frame, 0, length - 2)
        val low = frame[length - 2].toInt() and 0xFF
        val high = frame[length - 1].toInt() and 0xFF
        val actual = low or (high shl 8)
        return expected == actual
    }

    fun ByteArray.toHexString(length: Int = this.size): String {
        val sb = StringBuilder(length * 2)
        for (i in 0 until length.coerceAtMost(this.size)) {
            val v = this[i].toInt() and 0xFF
            sb.append("0123456789abcdef"[v ushr 4])
            sb.append("0123456789abcdef"[v and 0x0F])
        }
        return sb.toString()
    }

    fun hexToBytes(hex: String): ByteArray {
        val clean = hex.replace(" ", "").replace("\n", "").replace("\r", "")
        require(clean.length % 2 == 0) { "Hex string must have even length" }
        val result = ByteArray(clean.length / 2)
        for (i in result.indices) {
            result[i] = clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return result
    }
}
