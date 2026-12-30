package io.github.npv2k1.openskpower.data.network

import io.github.npv2k1.openskpower.mock.MockSk200wUdpServer
import io.github.npv2k1.openskpower.protocol.DeviceDecoder
import io.github.npv2k1.openskpower.protocol.OutputMode
import io.github.npv2k1.openskpower.protocol.ProtectionCode
import io.github.npv2k1.openskpower.protocol.RegisterMap
import io.github.npv2k1.openskpower.protocol.ScaleUtils
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UdpModbusIntegrationTest {
    @Test
    fun ignoresUnsolicitedJsonAndStalePacketsBeforeRealReply() = runTest {
        MockSk200wUdpServer().use { server ->
            val client = UdpModbusClient(timeoutMs = 500, maxRetries = 0)
            val ep = DeviceEndpoint("127.0.0.1", server.port, 1)
            server.injectJsonBeforeNextReply.set(1)
            server.sendWrongSlaveBeforeReal.set(1)
            server.sendStalePacketBeforeReal.set(1)

            val res = client.readHoldingRegisters(ep, 0, 30)
            client.close()
            assertTrue("Expected Success, got $res", res is TransportResult.Success)
            val status = DeviceDecoder.decodeStatusBlock((res as TransportResult.Success).data)
            assertEquals(4.13, status.setVoltageV, 0.001)
        }
    }

    @Test
    fun readRetriesOnTimeoutAndSucceeds() = runTest {
        MockSk200wUdpServer().use { server ->
            val client = UdpModbusClient(timeoutMs = 200, maxRetries = 2)
            val ep = DeviceEndpoint("127.0.0.1", server.port, 1)
            server.dropNextPackets.set(2)

            val res = client.readHoldingRegisters(ep, 0, 30)
            client.close()
            assertTrue("Expected Success on 3rd attempt, got $res", res is TransportResult.Success)
            assertEquals(3, server.receivedReadCount.get())
        }
    }

    @Test
    fun readReportsTimeoutAfterMaxRetries() = runTest {
        MockSk200wUdpServer().use { server ->
            val client = UdpModbusClient(timeoutMs = 150, maxRetries = 1)
            val ep = DeviceEndpoint("127.0.0.1", server.port, 1)
            server.dropNextPackets.set(5)

            val res = client.readHoldingRegisters(ep, 0, 30)
            client.close()
            assertTrue("Expected Timeout, got $res", res is TransportResult.Timeout)
        }
    }

    @Test
    fun writeTimeoutChecksStateFirstAndDoesNotResendIfAlreadyApplied() = runTest {
        MockSk200wUdpServer().use { server ->
            val client = UdpModbusClient(timeoutMs = 250, maxRetries = 2)
            val ep = DeviceEndpoint("127.0.0.1", server.port, 1)
            server.applyWriteButDropReplyCount.set(1)

            val res = client.writeSingleVerified(ep, RegisterMap.REG_V_SET, ScaleUtils.voltsToRaw(12.34))
            client.close()
            assertTrue("Expected Confirmed, got $res", res is VerifiedWriteResult.Confirmed)
            val confirmed = res as VerifiedWriteResult.Confirmed
            assertTrue("Must flag confirmedAfterTimeout", confirmed.confirmedAfterTimeout)
            assertEquals(listOf(1234), confirmed.actualValues)
            assertEquals("Must NOT resend write if read-back already shows desired value", 1, server.receivedWriteCount.get())
        }
    }

    @Test
    fun writeTimeoutRetriesWhenDeviceDidNotApplyWrite() = runTest {
        MockSk200wUdpServer().use { server ->
            val client = UdpModbusClient(timeoutMs = 250, maxRetries = 2)
            val ep = DeviceEndpoint("127.0.0.1", server.port, 1)
            server.dropNextPackets.set(1) // drops the 1st write completely

            val res = client.writeSingleVerified(ep, RegisterMap.REG_V_SET, ScaleUtils.voltsToRaw(15.00))
            client.close()
            assertTrue("Expected Confirmed after retry, got $res", res is VerifiedWriteResult.Confirmed)
            val confirmed = res as VerifiedWriteResult.Confirmed
            assertFalse(confirmed.confirmedAfterTimeout)
            assertEquals(listOf(1500), confirmed.actualValues)
            assertEquals(2, server.receivedWriteCount.get())
        }
    }

    @Test
    fun writeReportsMismatchWhenDeviceClampsValue() = runTest {
        MockSk200wUdpServer().use { server ->
            val client = UdpModbusClient(timeoutMs = 300, maxRetries = 1)
            val ep = DeviceEndpoint("127.0.0.1", server.port, 1)
            server.clampRegisterWrites[RegisterMap.REG_V_SET] = 3000 // clamps to 30.00 V

            val res = client.writeSingleVerified(ep, RegisterMap.REG_V_SET, 4000)
            client.close()
            assertTrue("Expected Mismatch, got $res", res is VerifiedWriteResult.Mismatch)
            val mismatch = res as VerifiedWriteResult.Mismatch
            assertEquals(listOf(4000), mismatch.requestedValues)
            assertEquals(listOf(3000), mismatch.actualValues)
        }
    }

    @Test
    fun resistiveLoadCvCcSwitchProtectionTripAndPowerAnomaly() = runTest {
        MockSk200wUdpServer().use { server ->
            val client = UdpModbusClient(timeoutMs = 300, maxRetries = 1)
            val ep = DeviceEndpoint("127.0.0.1", server.port, 1)
            server.loadOhms = 2.0 // With Vset=4.13V -> 2.065A CV
            server.setRegister(RegisterMap.REG_I_SET, 1500) // Limit to 1.5A -> CC (3.0V, 1.5A, 4.5W)
            server.updateSimulation()

            val ccRes = client.readHoldingRegisters(ep, 0, 30) as TransportResult.Success
            val ccStatus = DeviceDecoder.decodeStatusBlock(ccRes.data)
            assertEquals(OutputMode.CC, ccStatus.mode)
            assertEquals(3.0, ccStatus.outputVoltageV, 0.01)
            assertEquals(1.5, ccStatus.outputCurrentA, 0.001)
            assertEquals(4.5, ccStatus.outputPowerW, 0.01)

            // Simulate 10x power register scale anomaly
            server.powerScaleMultiplier = 10.0
            val anomRes = client.readHoldingRegisters(ep, 0, 30) as TransportResult.Success
            val anomStatus = DeviceDecoder.decodeStatusBlock(anomRes.data)
            assertNotNull(anomStatus.detectPowerScaleAnomaly())
            server.powerScaleMultiplier = 1.0

            // Trip OVP by raising Vset above M1 OVP (41.00 V) via direct register
            server.setRegister(RegisterMap.REG_V_SET, 4200)
            server.updateSimulation()
            val tripRes = client.readHoldingRegisters(ep, 0, 30) as TransportResult.Success
            val tripStatus = DeviceDecoder.decodeStatusBlock(tripRes.data)
            assertEquals(ProtectionCode.Ovp, tripStatus.protection)
            assertFalse(tripStatus.outputEnabled)
            client.close()
        }
    }

    @Test
    fun writeMultipleMemoryGroupVerified() = runTest {
        MockSk200wUdpServer().use { server ->
            val client = UdpModbusClient(timeoutMs = 300, maxRetries = 1)
            val ep = DeviceEndpoint("127.0.0.1", server.port, 1)
            val m9Base = RegisterMap.memoryGroupStart(9)
            val values = listOf(1200, 3500, 1800, 3800, 5000, 1000, 1, 30, 5000, 0, 2000, 0, 85, 0)
            val res = client.writeMultipleVerified(ep, m9Base, values)
            client.close()
            assertTrue("Expected Confirmed, got $res", res is VerifiedWriteResult.Confirmed)
            assertEquals(values, (res as VerifiedWriteResult.Confirmed).actualValues)
        }
    }

    @Test
    fun modbusExceptionPropagatesClearly() = runTest {
        MockSk200wUdpServer().use { server ->
            val client = UdpModbusClient(timeoutMs = 300, maxRetries = 0)
            val ep = DeviceEndpoint("127.0.0.1", server.port, 1)
            server.forceExceptionCode = 0x02

            val res = client.readHoldingRegisters(ep, 0, 30)
            client.close()
            assertTrue(res is TransportResult.ModbusError)
            assertEquals(0x02, (res as TransportResult.ModbusError).exceptionCode)
        }
    }
}
