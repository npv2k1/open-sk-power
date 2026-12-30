package io.github.npv2k1.openskpower.protocol

import io.github.npv2k1.openskpower.protocol.Crc16Modbus.toHexString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModbusFrameTest {
    private val sampleResponseHex =
        "01033c019d238c019d0000000007d50000000000000000000000260010016f22b8000000000000000100000005000059570092000100060000000000010001c461"

    @Test
    fun buildReadSampleFrames() {
        assertEquals("01030000001ec5c2", ModbusFrame.buildReadHoldingFrame(1, 0x0000, 30).toHexString())
        assertEquals("01030060000f05d0", ModbusFrame.buildReadHoldingFrame(1, 0x0060, 15).toHexString())
    }

    @Test
    fun buildWriteSingleSampleFrames() {
        assertEquals(
            "010600120001e80f",
            ModbusFrame.buildWriteSingleFrame(1, RegisterMap.REG_OUTPUT_ENABLE, 1).toHexString()
        )
        assertEquals(
            "0106000009608fb2",
            ModbusFrame.buildWriteSingleFrame(1, RegisterMap.REG_V_SET, ScaleUtils.voltsToRaw(24.00)).toHexString()
        )
    }

    @Test
    fun buildAndParseWriteMultipleFrame() {
        val frame = ModbusFrame.buildWriteMultipleFrame(1, 0x0060, listOf(1200, 2500))
        assertEquals(0x10, frame[1].toInt() and 0xFF)
        assertEquals(4, frame[6].toInt() and 0xFF)
        assertTrue(Crc16Modbus.verifyCrc(frame))

        val ack = Crc16Modbus.appendCrc(byteArrayOf(0x01, 0x10, 0x00, 0x60, 0x00, 0x02))
        val parsed = ModbusFrame.parseWriteMultipleResponse(ack, ack.size, 1, 0x0060, 2)
        assertTrue(parsed is ModbusParseResult.Success)
    }

    @Test
    fun decodeRealSk200wSampleResponse() {
        val bytes = Crc16Modbus.hexToBytes(sampleResponseHex)
        val parsed = ModbusFrame.parseReadResponse(bytes, bytes.size, 1, 30)
        assertTrue(parsed is ModbusParseResult.Success)
        val status = DeviceDecoder.decodeStatusBlock((parsed as ModbusParseResult.Success).value)

        assertEquals(4.13, status.setVoltageV, 0.001)
        assertEquals(9.100, status.setCurrentA, 0.0001)
        assertEquals(4.13, status.outputVoltageV, 0.001)
        assertEquals(0.0, status.outputCurrentA, 0.0001)
        assertEquals(0.0, status.outputPowerW, 0.001)
        assertEquals(20.05, status.inputVoltageV, 0.001)
        assertEquals("0:38:16", status.runTimeFormatted)
        assertEquals(36.7, status.internalTemp, 0.01)
        assertNull("8888 raw external temp must decode as null (no probe)", status.externalTemp)
        assertEquals(OutputMode.CV, status.mode)
        assertTrue(status.outputEnabled)
        assertEquals(ProtectionCode.None, status.protection)
        assertEquals(1, status.activeMemoryGroup)
        assertEquals(22871, status.modelCode)
        assertEquals(146, status.firmwareVersion)
        assertTrue(status.buzzerEnabled)
        assertEquals(5, status.backlight)
    }

    @Test
    fun parseModbusExceptionResponse() {
        val errFrame = Crc16Modbus.appendCrc(byteArrayOf(0x01, 0x83.toByte(), 0x02))
        val parsed = ModbusFrame.parseReadResponse(errFrame, errFrame.size, 1, 30)
        assertTrue(parsed is ModbusParseResult.ExceptionResponse)
        val ex = parsed as ModbusParseResult.ExceptionResponse
        assertEquals(0x83, ex.functionCode)
        assertEquals(0x02, ex.exceptionCode)
    }

    @Test
    fun rejectCorruptShortWrongSlaveAndJson() {
        val valid = Crc16Modbus.hexToBytes(sampleResponseHex)
        val badCrc = valid.copyOf().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 0xFF).toByte() }
        assertEquals(
            ModbusParseResult.InvalidFrame(FrameErrorReason.BAD_CRC),
            ModbusFrame.parseReadResponse(badCrc, badCrc.size, 1, 30)
        )
        assertEquals(
            ModbusParseResult.InvalidFrame(FrameErrorReason.TOO_SHORT),
            ModbusFrame.parseReadResponse(byteArrayOf(0x01, 0x03, 0x04), 3, 1, 2)
        )
        assertEquals(
            ModbusParseResult.InvalidFrame(FrameErrorReason.WRONG_SLAVE),
            ModbusFrame.parseReadResponse(valid, valid.size, 2, 30)
        )
        val json = """  {"method":"pw_return","params":{}}""".toByteArray()
        assertTrue(ModbusFrame.isUnsolicitedJsonPacket(json, json.size))
        assertEquals(
            ModbusParseResult.InvalidFrame(FrameErrorReason.UNSOLICITED_JSON),
            ModbusFrame.parseReadResponse(json, json.size, 1, 30)
        )
    }

    @Test
    fun whitelistBlocksForbiddenRegisters() {
        val forbidden = listOf(
            RegisterMap.REG_FACTORY_RESET, // 0x25 MUST NEVER BE WRITTEN
            RegisterMap.REG_LEGACY_BTF,    // 0x21
            RegisterMap.REG_SLAVE_ADDR,    // 0x18
            RegisterMap.REG_BAUD_RATE,     // 0x19
            RegisterMap.REG_WIFI_START,    // 0x30
            RegisterMap.REG_WIFI_END,      // 0x34
            RegisterMap.REG_V_OUT,         // 0x02
            RegisterMap.REG_POWER,         // 0x04
            RegisterMap.REG_MODEL,         // 0x16
            0x005E,                        // M0 offset 14 (read-only)
            0x006E                         // M1 offset 14 (read-only)
        )
        for (addr in forbidden) {
            assertFalse("Register 0x${addr.toString(16)} must not be writable", RegisterMap.isWritableRegister(addr))
            var threw = false
            try {
                ModbusFrame.buildWriteSingleFrame(1, addr, 1)
            } catch (_: DisallowedWriteException) {
                threw = true
            }
            assertTrue("Expected DisallowedWriteException for 0x${addr.toString(16)}", threw)
        }

        // Write multiple spanning into offset 14 must throw
        var multiThrew = false
        try {
            ModbusFrame.buildWriteMultipleFrame(1, 0x005D, listOf(0, 100))
        } catch (_: DisallowedWriteException) {
            multiThrew = true
        }
        assertTrue(multiThrew)

        // Protection register allows ONLY 0
        var protThrew = false
        try {
            ModbusFrame.buildWriteSingleFrame(1, RegisterMap.REG_PROTECT, 1)
        } catch (_: DisallowedWriteException) {
            protThrew = true
        }
        assertTrue(protThrew)
        assertNotNull(ModbusFrame.buildWriteSingleFrame(1, RegisterMap.REG_PROTECT, 0))
    }

    @Test
    fun lowHighWordsAndRoundingEdgeCases() {
        val value = 0x0002_1234L
        val (lo, hi) = ScaleUtils.splitLowHighWords(value)
        assertEquals(0x1234, lo)
        assertEquals(0x0002, hi)
        assertEquals(value, ScaleUtils.combineLowHighWords(lo, hi))

        // Classic floating point pitfall checks
        assertEquals(413, ScaleUtils.voltsToRaw(4.13))
        assertEquals(1999, ScaleUtils.voltsToRaw(19.99))
        assertEquals(9100, ScaleUtils.ampsToRaw(9.100))
        assertEquals(2000, ScaleUtils.powerTenthsToRaw(200.0))
        assertEquals(0xFFF6, ScaleUtils.tempTenthsToRawSigned(-1.0))
        assertEquals(-1.0, ScaleUtils.rawSignedToTempTenths(0xFFF6), 0.001)
    }

    @Test
    fun unknownProtectionCodeKeepsRawNumber() {
        val p = ProtectionCode.fromCode(42)
        assertTrue(p.isTripped)
        assertTrue(p.descriptionVi.contains("42"))
    }
}
