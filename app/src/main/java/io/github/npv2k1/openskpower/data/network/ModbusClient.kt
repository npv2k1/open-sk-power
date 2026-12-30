package io.github.npv2k1.openskpower.data.network

import io.github.npv2k1.openskpower.protocol.FrameErrorReason
import io.github.npv2k1.openskpower.protocol.ModbusFrame
import io.github.npv2k1.openskpower.protocol.ModbusParseResult
import io.github.npv2k1.openskpower.protocol.RegisterMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException

data class DeviceEndpoint(
    val host: String,
    val port: Int = RegisterMap.DEFAULT_PORT,
    val slaveId: Int = RegisterMap.DEFAULT_SLAVE_ID
)

sealed class TransportResult<out T> {
    data class Success<T>(val data: T, val latencyMs: Long) : TransportResult<T>()
    data class ModbusError(
        val functionCode: Int,
        val exceptionCode: Int,
        val messageVi: String
    ) : TransportResult<Nothing>()

    data class Timeout(val attempts: Int) : TransportResult<Nothing>()
    data class CorruptResponse(val reason: FrameErrorReason) : TransportResult<Nothing>()
    data class NetworkError(val message: String) : TransportResult<Nothing>()

    fun describeVi(): String = when (this) {
        is Success -> "Thành công (${latencyMs} ms)"
        is ModbusError -> "Lỗi thiết bị: $messageVi"
        is Timeout -> "Hết thời gian chờ sau $attempts lần thử"
        is CorruptResponse -> "Phản hồi hỏng: ${reason.descriptionVi}"
        is NetworkError -> "Lỗi mạng: $message"
    }
}

sealed class VerifiedWriteResult {
    data class Confirmed(
        val actualValues: List<Int>,
        val confirmedAfterTimeout: Boolean = false,
        val latencyMs: Long = 0L
    ) : VerifiedWriteResult()

    data class Mismatch(
        val requestedValues: List<Int>,
        val actualValues: List<Int>,
        val confirmedAfterTimeout: Boolean = false
    ) : VerifiedWriteResult()

    data class Failed(val error: TransportResult<Nothing>) : VerifiedWriteResult()
}

/**
 * Single-flight Modbus RTU over UDP client using DatagramSocket on Dispatchers.IO.
 *
 * Key protocol guarantees:
 * 1. Protected by a Mutex — strictly one in-flight request at a time.
 * 2. Ignores unsolicited JSON packets ('{' ...) and continues waiting within remaining timeout.
 * 3. Ignores stale/mismatched valid-CRC replies from previous requests.
 * 4. Validates write whitelist before transmitting any FC 0x06 or FC 0x10 frame.
 * 5. On write timeout, ALWAYS reads back register(s) BEFORE deciding to retry.
 * 6. After every accepted write, reads back register(s) and reports actual hardware values.
 */
class UdpModbusClient(
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val maxRetries: Int = DEFAULT_MAX_RETRIES,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val mutex = Mutex()
    private var socket: DatagramSocket? = null
    private var activeEndpoint: DeviceEndpoint? = null
    private var resolvedAddress: InetAddress? = null

    suspend fun readHoldingRegisters(
        endpoint: DeviceEndpoint,
        startAddress: Int,
        count: Int
    ): TransportResult<List<Int>> = mutex.withLock {
        withContext(ioDispatcher) {
            readHoldingRegistersLocked(endpoint, startAddress, count)
        }
    }

    suspend fun writeSingleVerified(
        endpoint: DeviceEndpoint,
        address: Int,
        value: Int
    ): VerifiedWriteResult {
        // Throws DisallowedWriteException immediately if blocked by whitelist
        val frame = ModbusFrame.buildWriteSingleFrame(endpoint.slaveId, address, value)
        return mutex.withLock {
            withContext(ioDispatcher) {
                executeVerifiedWriteLocked(
                    endpoint = endpoint,
                    startAddress = address,
                    requestedValues = listOf(value and 0xFFFF),
                    requestFrame = frame
                ) { recv, len ->
                    ModbusFrame.parseWriteSingleResponse(
                        frame = recv,
                        length = len,
                        expectedSlave = endpoint.slaveId,
                        expectedAddress = address,
                        expectedValue = value
                    )
                }
            }
        }
    }

    suspend fun writeMultipleVerified(
        endpoint: DeviceEndpoint,
        startAddress: Int,
        values: List<Int>
    ): VerifiedWriteResult {
        // Throws DisallowedWriteException immediately if ANY register in range is blocked
        val frame = ModbusFrame.buildWriteMultipleFrame(endpoint.slaveId, startAddress, values)
        val normalized = values.map { it and 0xFFFF }
        return mutex.withLock {
            withContext(ioDispatcher) {
                executeVerifiedWriteLocked(
                    endpoint = endpoint,
                    startAddress = startAddress,
                    requestedValues = normalized,
                    requestFrame = frame
                ) { recv, len ->
                    ModbusFrame.parseWriteMultipleResponse(
                        frame = recv,
                        length = len,
                        expectedSlave = endpoint.slaveId,
                        expectedAddress = startAddress,
                        expectedCount = normalized.size
                    )
                }
            }
        }
    }

    fun close() {
        closeSocketQuietly()
    }

    private fun readHoldingRegistersLocked(
        endpoint: DeviceEndpoint,
        startAddress: Int,
        count: Int
    ): TransportResult<List<Int>> {
        val frame = ModbusFrame.buildReadHoldingFrame(endpoint.slaveId, startAddress, count)
        val totalAttempts = maxRetries + 1
        var lastError: TransportResult<Nothing> = TransportResult.Timeout(totalAttempts)

        for (attempt in 1..totalAttempts) {
            val result = sendAndReceiveLocked(endpoint, frame) { recv, len ->
                ModbusFrame.parseReadResponse(recv, len, endpoint.slaveId, count)
            }
            when (result) {
                is TransportResult.Success -> return result
                is TransportResult.ModbusError -> return result
                is TransportResult.Timeout -> lastError = TransportResult.Timeout(attempt)
                is TransportResult.CorruptResponse -> lastError = result
                is TransportResult.NetworkError -> {
                    closeSocketQuietly()
                    lastError = result
                }
            }
        }
        return lastError
    }

    private fun executeVerifiedWriteLocked(
        endpoint: DeviceEndpoint,
        startAddress: Int,
        requestedValues: List<Int>,
        requestFrame: ByteArray,
        parser: (ByteArray, Int) -> ModbusParseResult<Unit>
    ): VerifiedWriteResult {
        val totalAttempts = maxRetries + 1
        var lastError: TransportResult<Nothing> = TransportResult.Timeout(totalAttempts)

        for (attempt in 1..totalAttempts) {
            val startNanos = System.nanoTime()
            val writeResult = sendAndReceiveLocked(endpoint, requestFrame, parser)
            when (writeResult) {
                is TransportResult.Success -> {
                    val readBack = readHoldingRegistersLocked(endpoint, startAddress, requestedValues.size)
                    val totalMs = ((System.nanoTime() - startNanos) / 1_000_000L).coerceAtLeast(0L)
                    return when (readBack) {
                        is TransportResult.Success -> {
                            if (readBack.data == requestedValues) {
                                VerifiedWriteResult.Confirmed(readBack.data, false, totalMs)
                            } else {
                                VerifiedWriteResult.Mismatch(requestedValues, readBack.data, false)
                            }
                        }
                        is TransportResult.ModbusError -> VerifiedWriteResult.Failed(readBack)
                        is TransportResult.Timeout -> VerifiedWriteResult.Failed(readBack)
                        is TransportResult.CorruptResponse -> VerifiedWriteResult.Failed(readBack)
                        is TransportResult.NetworkError -> VerifiedWriteResult.Failed(readBack)
                    }
                }
                is TransportResult.ModbusError -> return VerifiedWriteResult.Failed(writeResult)
                is TransportResult.Timeout, is TransportResult.CorruptResponse -> {
                    // CRITICAL SAFETY: Before resending a write, read current state first
                    // in case the device already executed it and only the ACK was lost.
                    val checkRead = readHoldingRegistersLocked(endpoint, startAddress, requestedValues.size)
                    val totalMs = ((System.nanoTime() - startNanos) / 1_000_000L).coerceAtLeast(0L)
                    when (checkRead) {
                        is TransportResult.Success -> {
                            if (checkRead.data == requestedValues) {
                                return VerifiedWriteResult.Confirmed(
                                    actualValues = checkRead.data,
                                    confirmedAfterTimeout = true,
                                    latencyMs = totalMs
                                )
                            } else {
                                // Device did not apply the value yet; safe to retry if attempts remain
                                lastError = if (writeResult is TransportResult.Timeout) {
                                    TransportResult.Timeout(attempt)
                                } else {
                                    writeResult
                                }
                            }
                        }
                        is TransportResult.ModbusError -> return VerifiedWriteResult.Failed(checkRead)
                        is TransportResult.Timeout -> return VerifiedWriteResult.Failed(checkRead)
                        is TransportResult.CorruptResponse -> return VerifiedWriteResult.Failed(checkRead)
                        is TransportResult.NetworkError -> return VerifiedWriteResult.Failed(checkRead)
                    }
                }
                is TransportResult.NetworkError -> {
                    closeSocketQuietly()
                    lastError = writeResult
                }
            }
        }
        return VerifiedWriteResult.Failed(lastError)
    }

    private fun <T> sendAndReceiveLocked(
        endpoint: DeviceEndpoint,
        requestFrame: ByteArray,
        parser: (ByteArray, Int) -> ModbusParseResult<T>
    ): TransportResult<T> {
        val sock: DatagramSocket
        val addr: InetAddress
        try {
            val pair = ensureSocket(endpoint)
            sock = pair.first
            addr = pair.second
        } catch (e: IOException) {
            return TransportResult.NetworkError(e.message ?: e.javaClass.simpleName)
        } catch (e: IllegalArgumentException) {
            return TransportResult.NetworkError(e.message ?: "Địa chỉ IP không hợp lệ")
        }

        drainStalePackets(sock)

        val startNanos = System.nanoTime()
        try {
            val outPacket = DatagramPacket(requestFrame, requestFrame.size, addr, endpoint.port)
            sock.send(outPacket)
        } catch (e: IOException) {
            closeSocketQuietly()
            return TransportResult.NetworkError(e.message ?: e.javaClass.simpleName)
        }

        val deadlineNanos = startNanos + timeoutMs * 1_000_000L
        val buffer = ByteArray(1024)
        var lastCorrupt: FrameErrorReason? = null

        while (true) {
            val remainingMs = ((deadlineNanos - System.nanoTime()) / 1_000_000L).toInt()
            if (remainingMs <= 0) {
                return if (lastCorrupt != null) {
                    TransportResult.CorruptResponse(lastCorrupt)
                } else {
                    TransportResult.Timeout(1)
                }
            }

            try {
                sock.soTimeout = remainingMs
                val inPacket = DatagramPacket(buffer, buffer.size)
                sock.receive(inPacket)
                val parsed = parser(inPacket.data, inPacket.length)
                when (parsed) {
                    is ModbusParseResult.Success -> {
                        val elapsedMs = ((System.nanoTime() - startNanos) / 1_000_000L).coerceAtLeast(0L)
                        return TransportResult.Success(parsed.value, elapsedMs)
                    }
                    is ModbusParseResult.ExceptionResponse -> {
                        return TransportResult.ModbusError(
                            functionCode = parsed.functionCode,
                            exceptionCode = parsed.exceptionCode,
                            messageVi = parsed.descriptionVi
                        )
                    }
                    is ModbusParseResult.InvalidFrame -> {
                        when (parsed.reason) {
                            // Unsolicited JSON push or stale valid-CRC reply from an earlier request:
                            // ignore and keep waiting inside the remaining timeout window.
                            FrameErrorReason.UNSOLICITED_JSON,
                            FrameErrorReason.WRONG_SLAVE,
                            FrameErrorReason.WRONG_FUNCTION,
                            FrameErrorReason.WRONG_BYTE_COUNT,
                            FrameErrorReason.ECHO_MISMATCH -> continue
                            // Corrupted / truncated frame: remember it and keep listening briefly
                            // in case a good packet follows; otherwise report CorruptResponse.
                            FrameErrorReason.BAD_CRC,
                            FrameErrorReason.TOO_SHORT,
                            FrameErrorReason.UNEXPECTED_LENGTH -> {
                                lastCorrupt = parsed.reason
                                continue
                            }
                        }
                    }
                }
            } catch (_: SocketTimeoutException) {
                return if (lastCorrupt != null) {
                    TransportResult.CorruptResponse(lastCorrupt)
                } else {
                    TransportResult.Timeout(1)
                }
            } catch (e: IOException) {
                closeSocketQuietly()
                return TransportResult.NetworkError(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private fun ensureSocket(endpoint: DeviceEndpoint): Pair<DatagramSocket, InetAddress> {
        val current = socket
        val currentAddr = resolvedAddress
        if (current != null && !current.isClosed && currentAddr != null && activeEndpoint == endpoint) {
            return Pair(current, currentAddr)
        }
        closeSocketQuietly()
        val addr = InetAddress.getByName(endpoint.host.trim())
        val newSock = DatagramSocket()
        socket = newSock
        activeEndpoint = endpoint
        resolvedAddress = addr
        return Pair(newSock, addr)
    }

    private fun drainStalePackets(sock: DatagramSocket) {
        val discard = ByteArray(1024)
        val prevTimeout = try {
            sock.soTimeout
        } catch (_: IOException) {
            0
        }
        try {
            sock.soTimeout = 1
            repeat(16) {
                val p = DatagramPacket(discard, discard.size)
                sock.receive(p)
            }
        } catch (_: IOException) {
            // Queue drained or timed out as expected
        } finally {
            try {
                sock.soTimeout = prevTimeout
            } catch (_: IOException) {
                // Ignore
            }
        }
    }

    private fun closeSocketQuietly() {
        try {
            socket?.close()
        } catch (_: Exception) {
            // Ignore
        }
        socket = null
        activeEndpoint = null
        resolvedAddress = null
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 2000L
        const val DEFAULT_MAX_RETRIES = 2
    }
}
