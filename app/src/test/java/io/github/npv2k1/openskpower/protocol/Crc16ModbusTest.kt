package io.github.npv2k1.openskpower.protocol

import io.github.npv2k1.openskpower.protocol.Crc16Modbus.toHexString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Crc16ModbusTest {
    @Test
    fun verifyKnownSampleFrames() {
        val frames = listOf(
            "01030000001ec5c2",
            "01033c019d238c019d0000000007d50000000000000000000000260010016f22b8000000000000000100000005000059570092000100060000000000010001c461",
            "01030060000f05d0",
            "010600120001E80F",
            "0106000009608FB2"
        )
        for (hex in frames) {
            val bytes = Crc16Modbus.hexToBytes(hex)
            assertTrue("CRC should be valid for $hex", Crc16Modbus.verifyCrc(bytes))
        }
    }

    @Test
    fun appendCrcMatchesLittleEndianOrder() {
        val payload = Crc16Modbus.hexToBytes("01030000001e")
        val full = Crc16Modbus.appendCrc(payload)
        assertEquals("01030000001ec5c2", full.toHexString())
    }

    @Test
    fun detectCorruptedCrcAndShortFrame() {
        val valid = Crc16Modbus.hexToBytes("010600120001E80F")
        val bad = valid.copyOf().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 0x01).toByte() }
        assertFalse(Crc16Modbus.verifyCrc(bad))
        assertFalse(Crc16Modbus.verifyCrc(byteArrayOf(0x01, 0x03, 0x00), 3))
    }
}
