package io.github.npv2k1.openskpower.data

import io.github.npv2k1.openskpower.data.network.DeviceEndpoint
import io.github.npv2k1.openskpower.data.network.TransportResult
import io.github.npv2k1.openskpower.data.network.UdpModbusClient
import io.github.npv2k1.openskpower.data.network.VerifiedWriteResult
import io.github.npv2k1.openskpower.protocol.DeviceDecoder
import io.github.npv2k1.openskpower.protocol.DeviceStatus
import io.github.npv2k1.openskpower.protocol.ExtendedSettings
import io.github.npv2k1.openskpower.protocol.MemoryGroup
import io.github.npv2k1.openskpower.protocol.RegisterMap
import io.github.npv2k1.openskpower.protocol.ScaleUtils
import io.github.npv2k1.openskpower.protocol.TempUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

enum class ConnectionState(val labelVi: String) {
    DISCONNECTED("Chưa kết nối"),
    CONNECTING("Đang kết nối…"),
    CONNECTED("Đã kết nối"),
    STALE("Mất kết nối (số cũ)")
}

data class ChartPoint(
    val timestampMs: Long,
    val voltageV: Double,
    val currentA: Double,
    val powerW: Double
)

data class PowerSupplyUiState(
    val activeDevice: DeviceProfile = AppSettings.defaultDevice(),
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val lastUpdatedMs: Long? = null,
    val lastLatencyMs: Long? = null,
    val lastError: String? = null,
    val status: DeviceStatus? = null,
    val extended: ExtendedSettings? = null,
    val memoryGroups: Map<Int, MemoryGroup> = emptyMap(),
    val chartPoints: List<ChartPoint> = emptyList(),
    val isBusyWriting: Boolean = false,
    val activeAlertTypes: Set<AlertType> = emptySet(),
    val lastNotice: String? = null
) {
    val isConnectedFresh: Boolean
        get() = connectionState == ConnectionState.CONNECTED && status != null

    val powerScaleAnomaly
        get() = status?.detectPowerScaleAnomaly()
}

/**
 * Single shared repository for the entire app (UI, automation, foreground service, widget, tile).
 *
 * Guarantees:
 * - Never auto-sends any write command on startup, reconnect, or boot.
 * - All writes go through UdpModbusClient (Mutex single-flight + whitelist + read-before-retry + read-back).
 * - Always displays actual hardware values read back from the device, never optimistically displays sent values.
 * - Logs every write (old, requested, actual, outcome) into TelemetryLogStore.
 */
class PowerSupplyRepository(
    val settingsStore: SettingsStore,
    val logStore: TelemetryLogStore,
    private val client: UdpModbusClient = UdpModbusClient(),
    private val alertEvaluator: AlertEvaluator = AlertEvaluator()
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(PowerSupplyUiState())
    val state: StateFlow<PowerSupplyUiState> = _state.asStateFlow()

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _alertEvents = MutableSharedFlow<AlertEvent>(extraBufferCapacity = 16)
    val alertEvents: SharedFlow<AlertEvent> = _alertEvents.asSharedFlow()

    private val _onStateSnapshotChanged = MutableSharedFlow<PowerSupplyUiState>(extraBufferCapacity = 4)
    val onStateSnapshotChanged: SharedFlow<PowerSupplyUiState> = _onStateSnapshotChanged.asSharedFlow()

    private var pollingJob: Job? = null
    private var pollCount = 0
    private var activeConsumers = 0
    private val consumerLock = Any()

    init {
        scope.launch {
            settingsStore.settingsFlow.collect { newSettings ->
                val prevDevice = _settings.value.activeDevice
                _settings.value = newSettings
                _state.update { it.copy(activeDevice = newSettings.activeDevice) }
                if (prevDevice.toEndpoint() != newSettings.activeDevice.toEndpoint()) {
                    alertEvaluator.reset()
                    pollCount = 0
                    _state.update {
                        it.copy(
                            connectionState = ConnectionState.CONNECTING,
                            status = null,
                            extended = null,
                            memoryGroups = emptyMap(),
                            chartPoints = emptyList(),
                            lastUpdatedMs = null,
                            lastError = null,
                            activeAlertTypes = emptySet()
                        )
                    }
                    // Immediately trigger a read-only refresh if polling is active
                    if (pollingJob?.isActive == true) {
                        scope.launch { pollOnce(includeExtended = true) }
                    }
                }
            }
        }
    }

    fun acquirePolling() {
        synchronized(consumerLock) {
            activeConsumers++
            if (pollingJob?.isActive != true) {
                startPollingInternal()
            }
        }
    }

    fun releasePolling() {
        synchronized(consumerLock) {
            activeConsumers = (activeConsumers - 1).coerceAtLeast(0)
            if (activeConsumers == 0) {
                pollingJob?.cancel()
                pollingJob = null
            }
        }
    }

    private fun startPollingInternal() {
        pollingJob = scope.launch {
            _state.update {
                if (it.status == null) it.copy(connectionState = ConnectionState.CONNECTING) else it
            }
            while (isActive) {
                val includeExt = (pollCount % 2 == 0) || _state.value.extended == null
                pollOnce(includeExtended = includeExt)
                pollCount++
                val intervalMs = (_settings.value.pollIntervalSeconds.coerceIn(1, 60)) * 1000L
                delay(intervalMs)
            }
        }
    }

    suspend fun refreshNow(includeExtended: Boolean = true) {
        pollOnce(includeExtended)
    }

    private suspend fun pollOnce(includeExtended: Boolean) {
        val currentSettings = _settings.value
        val endpoint = currentSettings.activeDevice.toEndpoint()

        when (val res = client.readHoldingRegisters(endpoint, RegisterMap.STATUS_BLOCK_START, RegisterMap.STATUS_BLOCK_COUNT)) {
            is TransportResult.Success -> {
                val now = System.currentTimeMillis()
                val decoded = DeviceDecoder.decodeStatusBlock(res.data)
                var ext = _state.value.extended
                if (includeExtended) {
                    ext = readExtendedInternal(endpoint) ?: ext
                }
                logStore.recordTelemetry(decoded, now)
                val newEvents = alertEvaluator.evaluate(
                    status = decoded,
                    connected = true,
                    thresholds = currentSettings.alertThresholds,
                    nowMs = now
                )
                val updated = _state.updateAndGet { cur ->
                    val newPoints = (cur.chartPoints + ChartPoint(
                        timestampMs = now,
                        voltageV = decoded.outputVoltageV,
                        currentA = decoded.outputCurrentA,
                        powerW = decoded.outputPowerW
                    )).takeLast(MAX_CHART_POINTS)
                    cur.copy(
                        connectionState = ConnectionState.CONNECTED,
                        lastUpdatedMs = now,
                        lastLatencyMs = res.latencyMs,
                        lastError = null,
                        status = decoded,
                        extended = ext,
                        chartPoints = newPoints,
                        activeAlertTypes = alertEvaluator.currentActiveTypes()
                    )
                }
                newEvents.forEach { _alertEvents.tryEmit(it) }
                _onStateSnapshotChanged.tryEmit(updated)
            }
            is TransportResult.ModbusError,
            is TransportResult.Timeout,
            is TransportResult.CorruptResponse,
            is TransportResult.NetworkError -> {
                val now = System.currentTimeMillis()
                val newEvents = alertEvaluator.evaluate(
                    status = _state.value.status,
                    connected = false,
                    thresholds = currentSettings.alertThresholds,
                    nowMs = now
                )
                val updated = _state.updateAndGet { cur ->
                    val nextConn = if (cur.status != null) ConnectionState.STALE else ConnectionState.DISCONNECTED
                    cur.copy(
                        connectionState = nextConn,
                        lastError = res.describeVi(),
                        activeAlertTypes = alertEvaluator.currentActiveTypes()
                    )
                }
                newEvents.forEach { _alertEvents.tryEmit(it) }
                _onStateSnapshotChanged.tryEmit(updated)
            }
        }
    }

    private suspend fun readExtendedInternal(endpoint: DeviceEndpoint): ExtendedSettings? {
        val b1 = client.readHoldingRegisters(endpoint, RegisterMap.EXT_BLOCK1_START, RegisterMap.EXT_BLOCK1_COUNT)
        val b2 = client.readHoldingRegisters(endpoint, RegisterMap.EXT_BLOCK2_START, RegisterMap.EXT_BLOCK2_COUNT)
        return if (b1 is TransportResult.Success && b2 is TransportResult.Success) {
            DeviceDecoder.decodeExtendedBlocks(b1.data, b2.data)
        } else null
    }

    fun emitAutomationAlert(title: String, message: String) {
        _alertEvents.tryEmit(
            AlertEvent(
                type = AlertType.AUTOMATION_STOPPED,
                title = title,
                message = message,
                timestampMs = System.currentTimeMillis()
            )
        )
        _state.update { it.copy(lastNotice = "$title: $message") }
    }

    fun clearNotice() {
        _state.update { it.copy(lastNotice = null) }
    }

    suspend fun readMemoryGroup(groupIndex: Int): Result<MemoryGroup> {
        val endpoint = _settings.value.activeDevice.toEndpoint()
        val start = RegisterMap.memoryGroupStart(groupIndex)
        return when (val res = client.readHoldingRegisters(endpoint, start, RegisterMap.MEMORY_GROUP_READ_REGS)) {
            is TransportResult.Success -> {
                val group = DeviceDecoder.decodeMemoryGroup(groupIndex, res.data)
                _state.update { cur ->
                    cur.copy(memoryGroups = cur.memoryGroups + (groupIndex to group))
                }
                Result.success(group)
            }
            else -> {
                val msg = res.describeVi()
                _state.update { it.copy(lastNotice = "Không đọc được nhóm M$groupIndex: $msg") }
                Result.failure(IllegalStateException(msg))
            }
        }
    }

    // --- Verified Write Commands (always read back actual hardware values) ---

    suspend fun setOutput(enabled: Boolean): VerifiedWriteResult {
        val oldVal = _state.value.status?.outputEnabled?.let { if (it) "BẬT" else "TẮT" } ?: "—"
        return writeSingleAndRefresh(
            action = if (enabled) "Bật đầu ra" else "Tắt đầu ra",
            address = RegisterMap.REG_OUTPUT_ENABLE,
            rawValue = if (enabled) 1 else 0,
            oldValueStr = oldVal,
            requestedStr = if (enabled) "BẬT" else "TẮT",
            formatActual = { if (it == 1) "BẬT" else "TẮT" },
            refreshExtended = false
        )
    }

    suspend fun setVoltage(volts: Double): VerifiedWriteResult {
        require(volts in RegisterMap.V_SET_MIN..RegisterMap.V_SET_MAX) {
            "Điện áp phải trong khoảng ${RegisterMap.V_SET_MIN}..${RegisterMap.V_SET_MAX} V"
        }
        val oldVal = _state.value.status?.let { String.format(Locale.US, "%.2f V", it.setVoltageV) } ?: "—"
        val raw = ScaleUtils.voltsToRaw(volts)
        return writeSingleAndRefresh(
            action = "Đặt điện áp",
            address = RegisterMap.REG_V_SET,
            rawValue = raw,
            oldValueStr = oldVal,
            requestedStr = String.format(Locale.US, "%.2f V", raw / 100.0),
            formatActual = { String.format(Locale.US, "%.2f V", ScaleUtils.rawToVolts(it)) },
            refreshExtended = false
        )
    }

    suspend fun setCurrent(amps: Double): VerifiedWriteResult {
        require(amps in RegisterMap.I_SET_MIN..RegisterMap.I_SET_MAX) {
            "Dòng điện phải trong khoảng ${RegisterMap.I_SET_MIN}..${RegisterMap.I_SET_MAX} A"
        }
        val oldVal = _state.value.status?.let { String.format(Locale.US, "%.3f A", it.setCurrentA) } ?: "—"
        val raw = ScaleUtils.ampsToRaw(amps)
        return writeSingleAndRefresh(
            action = "Đặt dòng điện",
            address = RegisterMap.REG_I_SET,
            rawValue = raw,
            oldValueStr = oldVal,
            requestedStr = String.format(Locale.US, "%.3f A", raw / 1000.0),
            formatActual = { String.format(Locale.US, "%.3f A", ScaleUtils.rawToAmps(it)) },
            refreshExtended = false
        )
    }

    suspend fun clearProtection(): VerifiedWriteResult {
        val oldVal = _state.value.status?.protection?.shortName ?: "—"
        return writeSingleAndRefresh(
            action = "Xóa mã bảo vệ",
            address = RegisterMap.REG_PROTECT,
            rawValue = 0,
            oldValueStr = oldVal,
            requestedStr = "0 (OK)",
            formatActual = { if (it == 0) "0 (OK)" else "Mã $it" },
            refreshExtended = false
        )
    }

    suspend fun recallMemoryGroup(groupIndex: Int): VerifiedWriteResult {
        val oldVal = _state.value.status?.let { "M${it.activeMemoryGroup}" } ?: "—"
        val res = writeSingleAndRefresh(
            action = "Gọi nhóm nhớ",
            address = RegisterMap.REG_MEMORY_GROUP,
            rawValue = groupIndex,
            oldValueStr = oldVal,
            requestedStr = "M$groupIndex",
            formatActual = { "M$it" },
            refreshExtended = false
        )
        if (res is VerifiedWriteResult.Confirmed || res is VerifiedWriteResult.Mismatch) {
            readMemoryGroup(groupIndex)
        }
        return res
    }

    suspend fun saveMemoryGroup(group: MemoryGroup): VerifiedWriteResult {
        val endpoint = _settings.value.activeDevice.toEndpoint()
        val start = RegisterMap.memoryGroupStart(group.groupIndex)
        val values = group.toWritableRegisters()
        val oldGroup = _state.value.memoryGroups[group.groupIndex]
        val oldStr = oldGroup?.let { String.format(Locale.US, "%.2fV/%.3fA", it.setVoltageV, it.setCurrentA) } ?: "—"
        val reqStr = String.format(
            Locale.US,
            "%.2fV/%.3fA LVP=%.2f OVP=%.2f OCP=%.3f OPP=%.1f OTP=%d",
            group.setVoltageV, group.setCurrentA, group.lvpV, group.ovpV, group.ocpA, group.oppW, group.otpDeg
        )
        _state.update { it.copy(isBusyWriting = true) }
        val result = try {
            client.writeMultipleVerified(endpoint, start, values)
        } catch (e: Exception) {
            logStore.recordCommand(
                CommandLogEntry(
                    timestampMs = System.currentTimeMillis(),
                    action = "Lưu nhóm M${group.groupIndex}",
                    registerHex = hexAddr(start),
                    oldValue = oldStr,
                    requestedValue = reqStr,
                    actualValue = "—",
                    outcome = "BLOCKED",
                    detail = e.message ?: "Bị chặn"
                )
            )
            _state.update { it.copy(isBusyWriting = false, lastNotice = e.message) }
            return VerifiedWriteResult.Failed(TransportResult.NetworkError(e.message ?: "Bị chặn"))
        }

        val now = System.currentTimeMillis()
        when (result) {
            is VerifiedWriteResult.Confirmed -> {
                val msg = if (result.confirmedAfterTimeout) {
                    "Đã lưu M${group.groupIndex} (xác nhận lại sau timeout, không gửi trùng)"
                } else {
                    "Đã lưu & đọc lại khớp nhóm M${group.groupIndex}"
                }
                logStore.recordCommand(
                    CommandLogEntry(now, "Lưu nhóm M${group.groupIndex}", hexAddr(start), oldStr, reqStr, "Khớp 14 thanh ghi", if (result.confirmedAfterTimeout) "OK_AFTER_TIMEOUT" else "OK", msg)
                )
                _state.update { it.copy(isBusyWriting = false, lastNotice = msg) }
            }
            is VerifiedWriteResult.Mismatch -> {
                val diffIndices = result.requestedValues.indices.filter {
                    result.requestedValues[it] != result.actualValues.getOrNull(it)
                }
                val diffDetail = diffIndices.joinToString(", ") { idx ->
                    "off$idx: gửi=${result.requestedValues[idx]} đọc=${result.actualValues.getOrNull(idx)}"
                }
                val msg = "Lưu M${group.groupIndex} đọc lại KHÔNG khớp ($diffDetail)"
                logStore.recordCommand(
                    CommandLogEntry(now, "Lưu nhóm M${group.groupIndex}", hexAddr(start), oldStr, reqStr, diffDetail, "MISMATCH", msg)
                )
                _state.update { it.copy(isBusyWriting = false, lastNotice = msg) }
            }
            is VerifiedWriteResult.Failed -> {
                val msg = "Lưu M${group.groupIndex} thất bại: ${result.error.describeVi()}"
                logStore.recordCommand(
                    CommandLogEntry(now, "Lưu nhóm M${group.groupIndex}", hexAddr(start), oldStr, reqStr, "—", "FAILED", msg)
                )
                _state.update { it.copy(isBusyWriting = false, lastNotice = msg) }
            }
        }
        readMemoryGroup(group.groupIndex)
        pollOnce(includeExtended = false)
        return result
    }

    suspend fun setCpEnabled(enabled: Boolean): VerifiedWriteResult = writeSingleAndRefresh(
        action = "Bật/tắt CP",
        address = RegisterMap.REG_CP_ENABLE,
        rawValue = if (enabled) 1 else 0,
        oldValueStr = _state.value.extended?.cpEnabled?.let { if (it) "BẬT" else "TẮT" } ?: "—",
        requestedStr = if (enabled) "BẬT" else "TẮT",
        formatActual = { if (it == 1) "BẬT" else "TẮT" },
        refreshExtended = true
    )

    suspend fun setCpPower(watts: Double): VerifiedWriteResult {
        val raw = ScaleUtils.powerTenthsToRaw(watts)
        return writeSingleAndRefresh(
            action = "Đặt công suất CP",
            address = RegisterMap.REG_CP_POWER,
            rawValue = raw,
            oldValueStr = _state.value.extended?.let { String.format(Locale.US, "%.1f W", it.cpPowerW) } ?: "—",
            requestedStr = String.format(Locale.US, "%.1f W", raw / 10.0),
            formatActual = { String.format(Locale.US, "%.1f W", ScaleUtils.rawToPowerTenths(it)) },
            refreshExtended = true
        )
    }

    suspend fun setMpptEnabled(enabled: Boolean): VerifiedWriteResult = writeSingleAndRefresh(
        action = "Bật/tắt MPPT",
        address = RegisterMap.REG_MPPT_ENABLE,
        rawValue = if (enabled) 1 else 0,
        oldValueStr = _state.value.extended?.mpptEnabled?.let { if (it) "BẬT" else "TẮT" } ?: "—",
        requestedStr = if (enabled) "BẬT" else "TẮT",
        formatActual = { if (it == 1) "BẬT" else "TẮT" },
        refreshExtended = true
    )

    suspend fun setMpptFactor(factor: Double): VerifiedWriteResult {
        val raw = ScaleUtils.mpptFactorToRaw(factor)
        return writeSingleAndRefresh(
            action = "Đặt hệ số MPPT",
            address = RegisterMap.REG_MPPT_FACTOR,
            rawValue = raw,
            oldValueStr = _state.value.extended?.let { String.format(Locale.US, "%.2f", it.mpptFactor) } ?: "—",
            requestedStr = String.format(Locale.US, "%.2f", raw / 100.0),
            formatActual = { String.format(Locale.US, "%.2f", ScaleUtils.rawToMpptFactor(it)) },
            refreshExtended = true
        )
    }

    suspend fun setBchEnabled(enabled: Boolean): VerifiedWriteResult = writeSingleAndRefresh(
        action = "Tự sạc pin (BCH)",
        address = RegisterMap.REG_BCH_ENABLE,
        rawValue = if (enabled) 1 else 0,
        oldValueStr = _state.value.extended?.bchEnabled?.let { if (it) "BẬT" else "TẮT" } ?: "—",
        requestedStr = if (enabled) "BẬT" else "TẮT",
        formatActual = { if (it == 1) "BẬT" else "TẮT" },
        refreshExtended = true
    )

    suspend fun setBchThreshold(volts: Double): VerifiedWriteResult {
        val raw = ScaleUtils.voltsToRaw(volts)
        return writeSingleAndRefresh(
            action = "Ngưỡng áp pin thấp",
            address = RegisterMap.REG_BCH_THRESHOLD,
            rawValue = raw,
            oldValueStr = _state.value.extended?.let { String.format(Locale.US, "%.2f V", it.bchThresholdV) } ?: "—",
            requestedStr = String.format(Locale.US, "%.2f V", raw / 100.0),
            formatActual = { String.format(Locale.US, "%.2f V", ScaleUtils.rawToVolts(it)) },
            refreshExtended = true
        )
    }

    suspend fun setBtfEnabled(enabled: Boolean): VerifiedWriteResult = writeSingleAndRefresh(
        action = "Ngắt khi đầy (BTF)",
        address = RegisterMap.REG_BTF_ENABLE,
        rawValue = if (enabled) 1 else 0,
        oldValueStr = _state.value.extended?.btfEnabled?.let { if (it) "BẬT" else "TẮT" } ?: "—",
        requestedStr = if (enabled) "BẬT" else "TẮT",
        formatActual = { if (it == 1) "BẬT" else "TẮT" },
        refreshExtended = true
    )

    suspend fun setBtfCutoff(amps: Double): VerifiedWriteResult {
        val raw = ScaleUtils.ampsToRaw(amps)
        return writeSingleAndRefresh(
            action = "Dòng cắt khi đầy",
            address = RegisterMap.REG_BTF_CUTOFF,
            rawValue = raw,
            oldValueStr = _state.value.extended?.let { String.format(Locale.US, "%.3f A", it.btfCutoffCurrentA) } ?: "—",
            requestedStr = String.format(Locale.US, "%.3f A", raw / 1000.0),
            formatActual = { String.format(Locale.US, "%.3f A", ScaleUtils.rawToAmps(it)) },
            refreshExtended = true
        )
    }

    suspend fun setClofEnabled(enabled: Boolean): VerifiedWriteResult = writeSingleAndRefresh(
        action = "Tắt đầu ra khi đổi nhóm",
        address = RegisterMap.REG_CLOF_ENABLE,
        rawValue = if (enabled) 1 else 0,
        oldValueStr = _state.value.extended?.clofEnabled?.let { if (it) "BẬT" else "TẮT" } ?: "—",
        requestedStr = if (enabled) "BẬT" else "TẮT",
        formatActual = { if (it == 1) "BẬT" else "TẮT" },
        refreshExtended = true
    )

    suspend fun setKeyLock(locked: Boolean): VerifiedWriteResult = writeSingleAndRefresh(
        action = "Khóa phím",
        address = RegisterMap.REG_KEY_LOCK,
        rawValue = if (locked) 1 else 0,
        oldValueStr = _state.value.status?.keyLocked?.let { if (it) "KHÓA" else "MỞ" } ?: "—",
        requestedStr = if (locked) "KHÓA" else "MỞ",
        formatActual = { if (it == 1) "KHÓA" else "MỞ" },
        refreshExtended = false
    )

    suspend fun setBuzzer(enabled: Boolean): VerifiedWriteResult = writeSingleAndRefresh(
        action = "Còi",
        address = RegisterMap.REG_BUZZER,
        rawValue = if (enabled) 1 else 0,
        oldValueStr = _state.value.status?.buzzerEnabled?.let { if (it) "BẬT" else "TẮT" } ?: "—",
        requestedStr = if (enabled) "BẬT" else "TẮT",
        formatActual = { if (it == 1) "BẬT" else "TẮT" },
        refreshExtended = false
    )

    suspend fun setBacklight(level: Int): VerifiedWriteResult = writeSingleAndRefresh(
        action = "Đèn nền",
        address = RegisterMap.REG_BACKLIGHT,
        rawValue = level,
        oldValueStr = _state.value.status?.backlight?.toString() ?: "—",
        requestedStr = level.toString(),
        formatActual = { it.toString() },
        refreshExtended = false
    )

    suspend fun setSleepMinutes(minutes: Int): VerifiedWriteResult = writeSingleAndRefresh(
        action = "Chờ tắt màn hình",
        address = RegisterMap.REG_SLEEP_MIN,
        rawValue = minutes,
        oldValueStr = _state.value.status?.sleepMinutes?.let { "$it phút" } ?: "—",
        requestedStr = "$minutes phút",
        formatActual = { "$it phút" },
        refreshExtended = false
    )

    suspend fun setTempUnit(unit: TempUnit): VerifiedWriteResult = writeSingleAndRefresh(
        action = "Đơn vị nhiệt độ",
        address = RegisterMap.REG_TEMP_UNIT,
        rawValue = unit.rawValue,
        oldValueStr = _state.value.status?.tempUnit?.symbol ?: "—",
        requestedStr = unit.symbol,
        formatActual = { TempUnit.fromRaw(it).symbol },
        refreshExtended = false
    )

    suspend fun setTempCalibration(internal: Boolean, offsetDeg: Double): VerifiedWriteResult {
        val addr = if (internal) RegisterMap.REG_TEMP_INT_CAL else RegisterMap.REG_TEMP_EXT_CAL
        val raw = ScaleUtils.tempTenthsToRawSigned(offsetDeg)
        val oldVal = _state.value.status?.let {
            String.format(Locale.US, "%+.1f", if (internal) it.tempIntCal else it.tempExtCal)
        } ?: "—"
        return writeSingleAndRefresh(
            action = if (internal) "Hiệu chỉnh nhiệt trong" else "Hiệu chỉnh nhiệt ngoài",
            address = addr,
            rawValue = raw,
            oldValueStr = oldVal,
            requestedStr = String.format(Locale.US, "%+.1f", ScaleUtils.rawSignedToTempTenths(raw)),
            formatActual = { String.format(Locale.US, "%+.1f", ScaleUtils.rawSignedToTempTenths(it)) },
            refreshExtended = false
        )
    }

    private suspend fun writeSingleAndRefresh(
        action: String,
        address: Int,
        rawValue: Int,
        oldValueStr: String,
        requestedStr: String,
        formatActual: (Int) -> String,
        refreshExtended: Boolean
    ): VerifiedWriteResult {
        val endpoint = _settings.value.activeDevice.toEndpoint()
        _state.update { it.copy(isBusyWriting = true) }

        val result = try {
            client.writeSingleVerified(endpoint, address, rawValue)
        } catch (e: Exception) {
            logStore.recordCommand(
                CommandLogEntry(
                    timestampMs = System.currentTimeMillis(),
                    action = action,
                    registerHex = hexAddr(address),
                    oldValue = oldValueStr,
                    requestedValue = requestedStr,
                    actualValue = "—",
                    outcome = "BLOCKED",
                    detail = e.message ?: "Bị chặn"
                )
            )
            _state.update { it.copy(isBusyWriting = false, lastNotice = e.message) }
            return VerifiedWriteResult.Failed(TransportResult.NetworkError(e.message ?: "Bị chặn"))
        }

        val now = System.currentTimeMillis()
        when (result) {
            is VerifiedWriteResult.Confirmed -> {
                val actualStr = formatActual(result.actualValues.first())
                val outcome = if (result.confirmedAfterTimeout) "OK_AFTER_TIMEOUT" else "OK"
                val detail = if (result.confirmedAfterTimeout) {
                    "$action: mạch đã nhận $actualStr (xác nhận lại sau timeout, không gửi lại)"
                } else {
                    "$action: đã ghi và đọc lại khớp $actualStr"
                }
                logStore.recordCommand(
                    CommandLogEntry(now, action, hexAddr(address), oldValueStr, requestedStr, actualStr, outcome, detail)
                )
                _state.update { it.copy(isBusyWriting = false, lastNotice = detail) }
            }
            is VerifiedWriteResult.Mismatch -> {
                val actualStr = result.actualValues.firstOrNull()?.let(formatActual) ?: "—"
                val detail = "$action KHÔNG khớp! Gửi $requestedStr nhưng đọc lại từ mạch là $actualStr."
                logStore.recordCommand(
                    CommandLogEntry(now, action, hexAddr(address), oldValueStr, requestedStr, actualStr, "MISMATCH", detail)
                )
                _state.update { it.copy(isBusyWriting = false, lastNotice = detail) }
            }
            is VerifiedWriteResult.Failed -> {
                val detail = "$action thất bại: ${result.error.describeVi()}"
                logStore.recordCommand(
                    CommandLogEntry(now, action, hexAddr(address), oldValueStr, requestedStr, "—", "FAILED", detail)
                )
                _state.update { it.copy(isBusyWriting = false, lastNotice = detail) }
            }
        }
        // Always refresh real device state after a write
        pollOnce(includeExtended = refreshExtended)
        return result
    }

    private fun hexAddr(addr: Int): String = "0x${addr.toString(16).padStart(4, '0').uppercase()}"

    companion object {
        const val MAX_CHART_POINTS = 180
    }
}
