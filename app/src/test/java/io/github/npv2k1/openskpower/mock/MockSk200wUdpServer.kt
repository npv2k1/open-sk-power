package io.github.npv2k1.openskpower.mock

import io.github.npv2k1.openskpower.protocol.Crc16Modbus
import io.github.npv2k1.openskpower.protocol.ModbusFrame
import io.github.npv2k1.openskpower.protocol.RegisterMap
import io.github.npv2k1.openskpower.protocol.ScaleUtils
import java.io.Closeable
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min
import kotlin.math.sqrt

/**
 * In-process mock Sinilink XY-SK200W UDP server for automated tests.
 * Initialized from the exact real SK200W sample response frame.
 */
class MockSk200wUdpServer(
    val slaveId: Int = 1,
    bindPort: Int = 0
) : Closeable {
    private val socket = DatagramSocket(bindPort, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = socket.localPort

    private val running = AtomicBoolean(true)
    private val registers = ConcurrentHashMap<Int, Int>()

    // Simulation state
    @Volatile var loadOhms: Double? = null
    @Volatile var powerScaleMultiplier: Double = 1.0 // Set to 10.0 to simulate anomalous 0x04 scale

    // Fault injection controls
    val dropNextPackets = AtomicInteger(0)
    val responseDelayMs = AtomicLong(0L)
    val corruptNextCrcCount = AtomicInteger(0)
    val injectJsonBeforeNextReply = AtomicInteger(0)
    val applyWriteButDropReplyCount = AtomicInteger(0)
    val sendWrongSlaveBeforeReal = AtomicInteger(0)
    val sendTruncatedNextCount = AtomicInteger(0)
    val sendStalePacketBeforeReal = AtomicInteger(0)
    @Volatile var forceExceptionCode: Int? = null
    val clampRegisterWrites = ConcurrentHashMap<Int, Int>() // addr -> max raw value

    // Telemetry counters for assertions
    val receivedReadCount = AtomicInteger(0)
    val receivedWriteCount = AtomicInteger(0)

    private val serverThread: Thread

    init {
        initFromSampleFrame()
        serverThread = Thread(::runLoop, "mock-sk200w-udp").apply {
            isDaemon = true
            start()
        }
    }

    private fun initFromSampleFrame() {
        val sample = Crc16Modbus.hexToBytes(SAMPLE_STATUS_RESPONSE_HEX)
        // Byte 0=slave, 1=0x03, 2=0x3C (60 bytes = 30 regs)
        for (i in 0 until 30) {
            val hi = sample[3 + i * 2].toInt() and 0xFF
            val lo = sample[4 + i * 2].toInt() and 0xFF
            registers[i] = (hi shl 8) or lo
        }
        // Extended registers (defaults matching reference docs)
        registers[RegisterMap.REG_MPPT_ENABLE] = 0
        registers[RegisterMap.REG_MPPT_FACTOR] = 80 // 0.80
        registers[RegisterMap.REG_LEGACY_BTF] = 100 // 0.100 A
        registers[RegisterMap.REG_CP_ENABLE] = 0
        registers[RegisterMap.REG_CP_POWER] = 500 // 50.0 W
        registers[RegisterMap.REG_BCH_ENABLE] = 0
        registers[RegisterMap.REG_BCH_THRESHOLD] = 1200 // 12.00 V
        registers[RegisterMap.REG_BTF_ENABLE] = 0
        registers[RegisterMap.REG_BTF_CUTOFF] = 150 // 0.150 A
        registers[RegisterMap.REG_CLOF_ENABLE] = 1

        // Memory groups M0..M9 (15 regs each)
        for (g in 0..9) {
            val base = RegisterMap.memoryGroupStart(g)
            registers[base + 0] = if (g == 1) registers[0]!! else 1200 // V-SET
            registers[base + 1] = if (g == 1) registers[1]!! else 3000 // I-SET
            registers[base + 2] = 1800 // LVP 18.00 V
            registers[base + 3] = 4100 // OVP 41.00 V
            registers[base + 4] = 9200 // OCP 9.200 A
            registers[base + 5] = 2000 // OPP 200.0 W
            registers[base + 6] = 0    // OHP H
            registers[base + 7] = 0    // OHP M
            registers[base + 8] = 0    // OAH L
            registers[base + 9] = 0    // OAH H
            registers[base + 10] = 0   // OWH L
            registers[base + 11] = 0   // OWH H
            registers[base + 12] = 95  // OTP 95 °C (per prompt real reading)
            registers[base + 13] = 0   // Power-on output OFF
            registers[base + 14] = 110 // ETP raw (read-only)
        }
        updateSimulation()
    }

    fun getRegister(addr: Int): Int = registers[addr] ?: 0
    fun setRegister(addr: Int, value: Int) {
        registers[addr] = value and 0xFFFF
    }

    @Synchronized
    fun updateSimulation() {
        val outputOn = getRegister(RegisterMap.REG_OUTPUT_ENABLE) != 0
        val vSet = ScaleUtils.rawToVolts(getRegister(RegisterMap.REG_V_SET))
        val iSet = ScaleUtils.rawToAmps(getRegister(RegisterMap.REG_I_SET))
        val vin = ScaleUtils.rawToVolts(getRegister(RegisterMap.REG_V_IN))
        val activeGroup = getRegister(RegisterMap.REG_MEMORY_GROUP).coerceIn(0, 9)
        val gBase = RegisterMap.memoryGroupStart(activeGroup)

        val lvp = ScaleUtils.rawToVolts(getRegister(gBase + 2))
        val ovp = ScaleUtils.rawToVolts(getRegister(gBase + 3))
        val ocp = ScaleUtils.rawToAmps(getRegister(gBase + 4))
        val opp = ScaleUtils.rawToPowerTenths(getRegister(gBase + 5))
        val otp = getRegister(gBase + 12)
        val tIn = ScaleUtils.rawSignedToTempTenths(getRegister(RegisterMap.REG_TEMP_INT))

        // Check protection trips
        if (outputOn) {
            when {
                lvp > 0.0 && vin < lvp -> trip(4) // LVP
                ovp > 0.0 && vSet > ovp -> trip(1) // OVP
                otp > 0 && tIn > otp -> trip(7) // OTP
            }
        }

        val stillOn = getRegister(RegisterMap.REG_OUTPUT_ENABLE) != 0
        if (!stillOn) {
            registers[RegisterMap.REG_V_OUT] = 0
            registers[RegisterMap.REG_I_OUT] = 0
            registers[RegisterMap.REG_POWER] = 0
            registers[RegisterMap.REG_CV_CC] = 0
            return
        }

        val r = loadOhms
        if (r == null || r <= 0.0) {
            registers[RegisterMap.REG_V_OUT] = ScaleUtils.voltsToRaw(vSet)
            registers[RegisterMap.REG_I_OUT] = 0
            registers[RegisterMap.REG_POWER] = 0
            registers[RegisterMap.REG_CV_CC] = 0
            return
        }

        val cpEnabled = getRegister(RegisterMap.REG_CP_ENABLE) != 0
        val cpTargetW = ScaleUtils.rawToPowerTenths(getRegister(RegisterMap.REG_CP_POWER))

        var vLimit = vSet
        if (cpEnabled && cpTargetW > 0.0) {
            vLimit = min(vLimit, sqrt(cpTargetW * r))
        }
        val iAtV = vLimit / r
        val isCc = iAtV > iSet
        val iOut = if (isCc) iSet else iAtV
        val vOut = if (isCc) iSet * r else vLimit
        val powerW = vOut * iOut

        if (ovp > 0.0 && vOut > ovp) {
            trip(1); return
        }
        if (ocp > 0.0 && iOut > ocp) {
            trip(2); return
        }
        if (opp > 0.0 && powerW > opp) {
            trip(3); return
        }

        registers[RegisterMap.REG_V_OUT] = ScaleUtils.voltsToRaw(vOut)
        registers[RegisterMap.REG_I_OUT] = ScaleUtils.ampsToRaw(iOut)
        registers[RegisterMap.REG_POWER] = ScaleUtils.voltsToRaw(powerW * powerScaleMultiplier)
        registers[RegisterMap.REG_CV_CC] = if (isCc) 1 else 0
    }

    private fun trip(code: Int) {
        registers[RegisterMap.REG_PROTECT] = code
        registers[RegisterMap.REG_OUTPUT_ENABLE] = 0
        registers[RegisterMap.REG_V_OUT] = 0
        registers[RegisterMap.REG_I_OUT] = 0
        registers[RegisterMap.REG_POWER] = 0
        registers[RegisterMap.REG_CV_CC] = 0
    }

    private fun runLoop() {
        val buf = ByteArray(1024)
        while (running.get()) {
            val packet = DatagramPacket(buf, buf.size)
            try {
                socket.receive(packet)
            } catch (_: SocketException) {
                break
            }
            if (packet.length < 4 || !Crc16Modbus.verifyCrc(packet.data, packet.length)) {
                continue
            }
            val reqSlave = packet.data[0].toInt() and 0xFF
            if (reqSlave != slaveId) continue

            val func = packet.data[1].toInt() and 0xFF
            val drop = dropNextPackets.getAndUpdate { if (it > 0) it - 1 else 0 }
            if (drop > 0) {
                if (func == ModbusFrame.FC_READ_HOLDING) receivedReadCount.incrementAndGet()
                if (func == ModbusFrame.FC_WRITE_SINGLE || func == ModbusFrame.FC_WRITE_MULTIPLE) {
                    receivedWriteCount.incrementAndGet()
                }
                continue
            }

            val delay = responseDelayMs.get()
            if (delay > 0) {
                Thread.sleep(delay)
            }

            val forcedErr = forceExceptionCode
            if (forcedErr != null) {
                forceExceptionCode = null
                sendReply(packet, buildException(func, forcedErr))
                continue
            }

            val reply = when (func) {
                ModbusFrame.FC_READ_HOLDING -> handleRead(packet.data, packet.length)
                ModbusFrame.FC_WRITE_SINGLE -> handleWriteSingle(packet.data, packet.length)
                ModbusFrame.FC_WRITE_MULTIPLE -> handleWriteMultiple(packet.data, packet.length)
                else -> buildException(func, 0x01)
            }

            if (reply != null) {
                sendReply(packet, reply)
            }
        }
    }

    private fun handleRead(data: ByteArray, length: Int): ByteArray {
        receivedReadCount.incrementAndGet()
        if (length != 8) return buildException(ModbusFrame.FC_READ_HOLDING, 0x03)
        val start = ((data[2].toInt() and 0xFF) shl 8) or (data[3].toInt() and 0xFF)
        val count = ((data[4].toInt() and 0xFF) shl 8) or (data[5].toInt() and 0xFF)
        if (count !in 1..125) return buildException(ModbusFrame.FC_READ_HOLDING, 0x03)
        updateSimulation()
        val payload = ByteArray(3 + count * 2)
        payload[0] = slaveId.toByte()
        payload[1] = ModbusFrame.FC_READ_HOLDING.toByte()
        payload[2] = (count * 2).toByte()
        for (i in 0 until count) {
            val v = getRegister(start + i)
            payload[3 + i * 2] = ((v ushr 8) and 0xFF).toByte()
            payload[4 + i * 2] = (v and 0xFF).toByte()
        }
        return Crc16Modbus.appendCrc(payload)
    }

    private fun handleWriteSingle(data: ByteArray, length: Int): ByteArray? {
        receivedWriteCount.incrementAndGet()
        if (length != 8) return buildException(ModbusFrame.FC_WRITE_SINGLE, 0x03)
        val addr = ((data[2].toInt() and 0xFF) shl 8) or (data[3].toInt() and 0xFF)
        var value = ((data[4].toInt() and 0xFF) shl 8) or (data[5].toInt() and 0xFF)
        val clamp = clampRegisterWrites[addr]
        if (clamp != null && value > clamp) {
            value = clamp
        }
        applyRegisterWrite(addr, value)
        updateSimulation()

        val dropAfterApply = applyWriteButDropReplyCount.getAndUpdate { if (it > 0) it - 1 else 0 }
        if (dropAfterApply > 0) {
            return null
        }
        return data.copyOf(8)
    }

    private fun handleWriteMultiple(data: ByteArray, length: Int): ByteArray? {
        receivedWriteCount.incrementAndGet()
        if (length < 9) return buildException(ModbusFrame.FC_WRITE_MULTIPLE, 0x03)
        val start = ((data[2].toInt() and 0xFF) shl 8) or (data[3].toInt() and 0xFF)
        val count = ((data[4].toInt() and 0xFF) shl 8) or (data[5].toInt() and 0xFF)
        val byteCount = data[6].toInt() and 0xFF
        if (byteCount != count * 2 || length != 9 + byteCount) {
            return buildException(ModbusFrame.FC_WRITE_MULTIPLE, 0x03)
        }
        for (i in 0 until count) {
            val addr = start + i
            var value = ((data[7 + i * 2].toInt() and 0xFF) shl 8) or (data[8 + i * 2].toInt() and 0xFF)
            val clamp = clampRegisterWrites[addr]
            if (clamp != null && value > clamp) value = clamp
            applyRegisterWrite(addr, value)
        }
        updateSimulation()

        val dropAfterApply = applyWriteButDropReplyCount.getAndUpdate { if (it > 0) it - 1 else 0 }
        if (dropAfterApply > 0) {
            return null
        }
        val payload = byteArrayOf(
            slaveId.toByte(),
            ModbusFrame.FC_WRITE_MULTIPLE.toByte(),
            ((start ushr 8) and 0xFF).toByte(),
            (start and 0xFF).toByte(),
            ((count ushr 8) and 0xFF).toByte(),
            (count and 0xFF).toByte()
        )
        return Crc16Modbus.appendCrc(payload)
    }

    private fun applyRegisterWrite(addr: Int, value: Int) {
        if (addr == RegisterMap.REG_PROTECT) {
            if (value == 0) registers[addr] = 0
            return
        }
        registers[addr] = value and 0xFFFF
        val activeGroup = getRegister(RegisterMap.REG_MEMORY_GROUP).coerceIn(0, 9)
        val gBase = RegisterMap.memoryGroupStart(activeGroup)
        when (addr) {
            RegisterMap.REG_V_SET -> registers[gBase + 0] = value and 0xFFFF
            RegisterMap.REG_I_SET -> registers[gBase + 1] = value and 0xFFFF
            RegisterMap.REG_MEMORY_GROUP -> {
                val target = value.coerceIn(0, 9)
                val targetBase = RegisterMap.memoryGroupStart(target)
                registers[RegisterMap.REG_V_SET] = getRegister(targetBase + 0)
                registers[RegisterMap.REG_I_SET] = getRegister(targetBase + 1)
                if (getRegister(RegisterMap.REG_CLOF_ENABLE) != 0) {
                    registers[RegisterMap.REG_OUTPUT_ENABLE] = 0
                }
            }
        }
    }

    private fun buildException(func: Int, code: Int): ByteArray {
        val payload = byteArrayOf(slaveId.toByte(), (func or 0x80).toByte(), code.toByte())
        return Crc16Modbus.appendCrc(payload)
    }

    private fun sendReply(req: DatagramPacket, reply: ByteArray) {
        val jsonCount = injectJsonBeforeNextReply.getAndUpdate { if (it > 0) it - 1 else 0 }
        if (jsonCount > 0) {
            val json = """{"method":"pw_return","params":{"status":"ok"}}""".toByteArray(Charsets.UTF_8)
            socket.send(DatagramPacket(json, json.size, req.address, req.port))
        }

        val wrongSlave = sendWrongSlaveBeforeReal.getAndUpdate { if (it > 0) it - 1 else 0 }
        if (wrongSlave > 0) {
            val fake = Crc16Modbus.appendCrc(byteArrayOf(0x09, 0x03, 0x02, 0x00, 0x01))
            socket.send(DatagramPacket(fake, fake.size, req.address, req.port))
        }

        val staleCount = sendStalePacketBeforeReal.getAndUpdate { if (it > 0) it - 1 else 0 }
        if (staleCount > 0) {
            // Valid CRC echo of a completely different address (0x0099)
            val stale = Crc16Modbus.appendCrc(byteArrayOf(slaveId.toByte(), 0x06, 0x00, 0x99.toByte(), 0x12, 0x34))
            socket.send(DatagramPacket(stale, stale.size, req.address, req.port))
        }

        val trunc = sendTruncatedNextCount.getAndUpdate { if (it > 0) it - 1 else 0 }
        if (trunc > 0) {
            val short = reply.copyOf(3)
            socket.send(DatagramPacket(short, short.size, req.address, req.port))
            return
        }

        val badCrc = corruptNextCrcCount.getAndUpdate { if (it > 0) it - 1 else 0 }
        val toSend = if (badCrc > 0) {
            reply.copyOf().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 0xFF).toByte() }
        } else {
            reply
        }
        socket.send(DatagramPacket(toSend, toSend.size, req.address, req.port))
    }

    override fun close() {
        running.set(false)
        socket.close()
        serverThread.join(1000)
    }

    companion object {
        const val SAMPLE_STATUS_RESPONSE_HEX =
            "01033c019d238c019d0000000007d50000000000000000000000260010016f22b8000000000000000100000005000059570092000100060000000000010001c461"
    }
}
