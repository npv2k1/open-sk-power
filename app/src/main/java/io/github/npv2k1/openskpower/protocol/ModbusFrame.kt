package io.github.npv2k1.openskpower.protocol

class DisallowedWriteException(message: String) : IllegalArgumentException(message)

enum class FrameErrorReason(val descriptionVi: String) {
    TOO_SHORT("Khung phản hồi quá ngắn"),
    BAD_CRC("Sai mã kiểm tra CRC16"),
    WRONG_SLAVE("Sai địa chỉ slave"),
    WRONG_FUNCTION("Sai mã hàm Modbus"),
    WRONG_BYTE_COUNT("Sai số byte dữ liệu"),
    UNEXPECTED_LENGTH("Độ dài khung không khớp"),
    ECHO_MISMATCH("Phản hồi ghi không khớp với yêu cầu"),
    UNSOLICITED_JSON("Gói JSON tự đẩy từ nguồn")
}

sealed class ModbusParseResult<out T> {
    data class Success<T>(val value: T) : ModbusParseResult<T>()
    data class ExceptionResponse(val functionCode: Int, val exceptionCode: Int) : ModbusParseResult<Nothing>() {
        val descriptionVi: String get() = ModbusFrame.modbusExceptionDescriptionVi(exceptionCode)
    }
    data class InvalidFrame(val reason: FrameErrorReason) : ModbusParseResult<Nothing>()
}

/**
 * Pure Kotlin Modbus RTU frame builder and parser (wrapped over UDP).
 * No MBAP header (TCP framing is not answered by XY-SK200W).
 */
object ModbusFrame {
    const val FC_READ_HOLDING = 0x03
    const val FC_WRITE_SINGLE = 0x06
    const val FC_WRITE_MULTIPLE = 0x10

    /**
     * XY-WFPOW periodically pushes unsolicited JSON packets (starting with '{',
     * e.g. {"method":"pw_return",...}) on the same UDP socket. Ignore them and keep waiting.
     */
    fun isUnsolicitedJsonPacket(bytes: ByteArray, length: Int = bytes.size): Boolean {
        val limit = length.coerceAtMost(bytes.size)
        for (i in 0 until limit) {
            val b = bytes[i].toInt() and 0xFF
            if (b == ' '.code || b == '\t'.code || b == '\r'.code || b == '\n'.code) continue
            return b == '{'.code
        }
        return false
    }

    fun buildReadHoldingFrame(slave: Int, startAddress: Int, count: Int): ByteArray {
        require(slave in 1..247) { "Invalid slave address: $slave" }
        require(startAddress in 0..0xFFFF) { "Invalid start address: $startAddress" }
        require(count in 1..125) { "Invalid register count: $count" }
        val payload = byteArrayOf(
            slave.toByte(),
            FC_READ_HOLDING.toByte(),
            ((startAddress ushr 8) and 0xFF).toByte(),
            (startAddress and 0xFF).toByte(),
            ((count ushr 8) and 0xFF).toByte(),
            (count and 0xFF).toByte()
        )
        return Crc16Modbus.appendCrc(payload)
    }

    fun buildWriteSingleFrame(slave: Int, address: Int, value: Int): ByteArray {
        require(slave in 1..247) { "Invalid slave address: $slave" }
        RegisterMap.validateWrite(address, value)
        val payload = byteArrayOf(
            slave.toByte(),
            FC_WRITE_SINGLE.toByte(),
            ((address ushr 8) and 0xFF).toByte(),
            (address and 0xFF).toByte(),
            ((value ushr 8) and 0xFF).toByte(),
            (value and 0xFF).toByte()
        )
        return Crc16Modbus.appendCrc(payload)
    }

    fun buildWriteMultipleFrame(slave: Int, startAddress: Int, values: List<Int>): ByteArray {
        require(slave in 1..247) { "Invalid slave address: $slave" }
        require(values.isNotEmpty() && values.size <= 123) { "Invalid values count: ${values.size}" }
        // Validate EVERY register in the write block before building the frame
        for (i in values.indices) {
            RegisterMap.validateWrite(startAddress + i, values[i])
        }
        val count = values.size
        val byteCount = count * 2
        val payload = ByteArray(7 + byteCount)
        payload[0] = slave.toByte()
        payload[1] = FC_WRITE_MULTIPLE.toByte()
        payload[2] = ((startAddress ushr 8) and 0xFF).toByte()
        payload[3] = (startAddress and 0xFF).toByte()
        payload[4] = ((count ushr 8) and 0xFF).toByte()
        payload[5] = (count and 0xFF).toByte()
        payload[6] = byteCount.toByte()
        for (i in values.indices) {
            val v = values[i]
            payload[7 + i * 2] = ((v ushr 8) and 0xFF).toByte()
            payload[8 + i * 2] = (v and 0xFF).toByte()
        }
        return Crc16Modbus.appendCrc(payload)
    }

    fun parseReadResponse(
        frame: ByteArray,
        length: Int = frame.size,
        expectedSlave: Int,
        expectedCount: Int
    ): ModbusParseResult<List<Int>> {
        if (isUnsolicitedJsonPacket(frame, length)) {
            return ModbusParseResult.InvalidFrame(FrameErrorReason.UNSOLICITED_JSON)
        }
        if (length < 5) {
            return ModbusParseResult.InvalidFrame(FrameErrorReason.TOO_SHORT)
        }
        if (!Crc16Modbus.verifyCrc(frame, length)) {
            return ModbusParseResult.InvalidFrame(FrameErrorReason.BAD_CRC)
        }
        val slave = frame[0].toInt() and 0xFF
        if (slave != expectedSlave) {
            return ModbusParseResult.InvalidFrame(FrameErrorReason.WRONG_SLAVE)
        }
        val func = frame[1].toInt() and 0xFF
        if (func == (FC_READ_HOLDING or 0x80)) {
            if (length != 5) return ModbusParseResult.InvalidFrame(FrameErrorReason.UNEXPECTED_LENGTH)
            return ModbusParseResult.ExceptionResponse(func, frame[2].toInt() and 0xFF)
        }
        if (func != FC_READ_HOLDING) {
            return ModbusParseResult.InvalidFrame(FrameErrorReason.WRONG_FUNCTION)
        }
        val byteCount = frame[2].toInt() and 0xFF
        val expectedBytes = expectedCount * 2
        if (byteCount != expectedBytes) {
            return ModbusParseResult.InvalidFrame(FrameErrorReason.WRONG_BYTE_COUNT)
        }
        if (length != 3 + expectedBytes + 2) {
            return ModbusParseResult.InvalidFrame(FrameErrorReason.UNEXPECTED_LENGTH)
        }
        val regs = ArrayList<Int>(expectedCount)
        for (i in 0 until expectedCount) {
            val hi = frame[3 + i * 2].toInt() and 0xFF
            val lo = frame[4 + i * 2].toInt() and 0xFF
            regs.add((hi shl 8) or lo)
        }
        return ModbusParseResult.Success(regs)
    }

    fun parseWriteSingleResponse(
        frame: ByteArray,
        length: Int = frame.size,
        expectedSlave: Int,
        expectedAddress: Int,
        expectedValue: Int
    ): ModbusParseResult<Unit> {
        if (isUnsolicitedJsonPacket(frame, length)) {
            return ModbusParseResult.InvalidFrame(FrameErrorReason.UNSOLICITED_JSON)
        }
        if (length < 5) {
            return ModbusParseResult.InvalidFrame(FrameErrorReason.TOO_SHORT)
        }
        if (!Crc16Modbus.verifyCrc(frame, length)) {
            return ModbusParseResult.InvalidFrame(FrameErrorReason.BAD_CRC)
        }
        val slave = frame[0].toInt() and 0xFF
        if (slave != expectedSlave) {
            return ModbusParseResult.InvalidFrame(FrameErrorReason.WRONG_SLAVE)
        }
        val func = frame[1].toInt() and 0xFF
        if (func == (FC_WRITE_SINGLE or 0x80)) {
            if (length != 5) return ModbusParseResult.InvalidFrame(FrameErrorReason.UNEXPECTED_LENGTH)
            return ModbusParseResult.ExceptionResponse(func, frame[2].toInt() and 0xFF)
        }
        if (func != FC_WRITE_SINGLE) {
            return ModbusParseResult.InvalidFrame(FrameErrorReason.WRONG_FUNCTION)
        }
        if (length != 8) {
            return ModbusParseResult.InvalidFrame(FrameErrorReason.UNEXPECTED_LENGTH)
        }
        val addr = ((frame[2].toInt() and 0xFF) shl 8) or (frame[3].toInt() and 0xFF)
        val value = ((frame[4].toInt() and 0xFF) shl 8) or (frame[5].toInt() and 0xFF)
        if (addr != expectedAddress || value != (expectedValue and 0xFFFF)) {
            return ModbusParseResult.InvalidFrame(FrameErrorReason.ECHO_MISMATCH)
        }
        return ModbusParseResult.Success(Unit)
    }

    fun parseWriteMultipleResponse(
        frame: ByteArray,
        length: Int = frame.size,
        expectedSlave: Int,
        expectedAddress: Int,
        expectedCount: Int
    ): ModbusParseResult<Unit> {
        if (isUnsolicitedJsonPacket(frame, length)) {
            return ModbusParseResult.InvalidFrame(FrameErrorReason.UNSOLICITED_JSON)
        }
        if (length < 5) {
            return ModbusParseResult.InvalidFrame(FrameErrorReason.TOO_SHORT)
        }
        if (!Crc16Modbus.verifyCrc(frame, length)) {
            return ModbusParseResult.InvalidFrame(FrameErrorReason.BAD_CRC)
        }
        val slave = frame[0].toInt() and 0xFF
        if (slave != expectedSlave) {
            return ModbusParseResult.InvalidFrame(FrameErrorReason.WRONG_SLAVE)
        }
        val func = frame[1].toInt() and 0xFF
        if (func == (FC_WRITE_MULTIPLE or 0x80)) {
            if (length != 5) return ModbusParseResult.InvalidFrame(FrameErrorReason.UNEXPECTED_LENGTH)
            return ModbusParseResult.ExceptionResponse(func, frame[2].toInt() and 0xFF)
        }
        if (func != FC_WRITE_MULTIPLE) {
            return ModbusParseResult.InvalidFrame(FrameErrorReason.WRONG_FUNCTION)
        }
        if (length != 8) {
            return ModbusParseResult.InvalidFrame(FrameErrorReason.UNEXPECTED_LENGTH)
        }
        val addr = ((frame[2].toInt() and 0xFF) shl 8) or (frame[3].toInt() and 0xFF)
        val count = ((frame[4].toInt() and 0xFF) shl 8) or (frame[5].toInt() and 0xFF)
        if (addr != expectedAddress || count != expectedCount) {
            return ModbusParseResult.InvalidFrame(FrameErrorReason.ECHO_MISMATCH)
        }
        return ModbusParseResult.Success(Unit)
    }

    fun modbusExceptionDescriptionVi(code: Int): String = when (code) {
        0x01 -> "Mã hàm không được hỗ trợ (0x01)"
        0x02 -> "Địa chỉ thanh ghi không hợp lệ (0x02)"
        0x03 -> "Giá trị dữ liệu không hợp lệ (0x03)"
        0x04 -> "Thiết bị gặp lỗi khi xử lý (0x04)"
        0x05 -> "Đã nhận lệnh, đang xử lý (0x05)"
        0x06 -> "Thiết bị đang bận (0x06)"
        0x08 -> "Lỗi bộ nhớ (0x08)"
        0x0A -> "Đường dẫn gateway không khả dụng (0x0A)"
        0x0B -> "Thiết bị đích không phản hồi (0x0B)"
        else -> "Lỗi Modbus không rõ (0x${code.toString(16).padStart(2, '0').uppercase()})"
    }
}
