package io.github.npv2k1.openskpower.data

import android.content.Context
import io.github.npv2k1.openskpower.protocol.DeviceStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class TelemetryLogEntry(
    val timestampMs: Long,
    val vSet: Double,
    val iSet: Double,
    val vOut: Double,
    val iOut: Double,
    val powerW: Double,
    val vIn: Double,
    val tempInt: Double,
    val mode: String,
    val outputOn: Boolean,
    val protectCode: Int,
    val activeGroup: Int
)

data class CommandLogEntry(
    val timestampMs: Long,
    val action: String,
    val registerHex: String,
    val oldValue: String,
    val requestedValue: String,
    val actualValue: String,
    val outcome: String, // OK, OK_AFTER_TIMEOUT, MISMATCH, FAILED, BLOCKED
    val detail: String
)

/**
 * Bounded persistent log store for telemetry readings and every write command.
 * Enforces strict row and file-size caps so logs cannot grow unbounded.
 */
class TelemetryLogStore(context: Context) {
    private val logsDir = File(context.filesDir, "logs").apply { mkdirs() }
    private val telemetryFile = File(logsDir, "telemetry.csv")
    private val commandsFile = File(logsDir, "commands.csv")

    private val lock = Any()
    private val telemetryList = ArrayDeque<TelemetryLogEntry>(256)
    private val commandList = ArrayDeque<CommandLogEntry>(128)

    private val _telemetryFlow = MutableStateFlow<List<TelemetryLogEntry>>(emptyList())
    val telemetryFlow: StateFlow<List<TelemetryLogEntry>> = _telemetryFlow.asStateFlow()

    private val _commandsFlow = MutableStateFlow<List<CommandLogEntry>>(emptyList())
    val commandsFlow: StateFlow<List<CommandLogEntry>> = _commandsFlow.asStateFlow()

    private val _storageBytesFlow = MutableStateFlow(0L)
    val storageBytesFlow: StateFlow<Long> = _storageBytesFlow.asStateFlow()

    init {
        loadExisting()
    }

    fun recordTelemetry(status: DeviceStatus, timestampMs: Long = System.currentTimeMillis()) {
        val entry = TelemetryLogEntry(
            timestampMs = timestampMs,
            vSet = status.setVoltageV,
            iSet = status.setCurrentA,
            vOut = status.outputVoltageV,
            iOut = status.outputCurrentA,
            powerW = status.outputPowerW,
            vIn = status.inputVoltageV,
            tempInt = status.internalTemp,
            mode = status.mode.label,
            outputOn = status.outputEnabled,
            protectCode = status.protection.code,
            activeGroup = status.activeMemoryGroup
        )
        synchronized(lock) {
            telemetryList.addFirst(entry)
            while (telemetryList.size > MAX_MEMORY_TELEMETRY) {
                telemetryList.removeLast()
            }
            appendCsvLine(
                file = telemetryFile,
                header = TELEMETRY_HEADER,
                line = formatTelemetryLine(entry),
                maxFileBytes = MAX_TELEMETRY_BYTES,
                maxLines = MAX_FILE_TELEMETRY_ROWS
            )
            _telemetryFlow.value = telemetryList.toList()
            _storageBytesFlow.value = currentSizeBytes()
        }
    }

    fun recordCommand(entry: CommandLogEntry) {
        synchronized(lock) {
            commandList.addFirst(entry)
            while (commandList.size > MAX_MEMORY_COMMANDS) {
                commandList.removeLast()
            }
            appendCsvLine(
                file = commandsFile,
                header = COMMAND_HEADER,
                line = formatCommandLine(entry),
                maxFileBytes = MAX_COMMANDS_BYTES,
                maxLines = MAX_FILE_COMMAND_ROWS
            )
            _commandsFlow.value = commandList.toList()
            _storageBytesFlow.value = currentSizeBytes()
        }
    }

    fun exportTelemetryCsv(targetFile: File): File {
        synchronized(lock) {
            targetFile.parentFile?.mkdirs()
            targetFile.writeText(buildString {
                append('\uFEFF') // UTF-8 BOM for Excel Vietnamese compatibility
                append(TELEMETRY_HEADER).append('\n')
                if (telemetryFile.exists()) {
                    telemetryFile.forEachLine { line ->
                        if (line.isNotBlank() && line != TELEMETRY_HEADER) {
                            append(line).append('\n')
                        }
                    }
                }
            }, Charsets.UTF_8)
        }
        return targetFile
    }

    fun exportCommandsCsv(targetFile: File): File {
        synchronized(lock) {
            targetFile.parentFile?.mkdirs()
            targetFile.writeText(buildString {
                append('\uFEFF')
                append(COMMAND_HEADER).append('\n')
                if (commandsFile.exists()) {
                    commandsFile.forEachLine { line ->
                        if (line.isNotBlank() && line != COMMAND_HEADER) {
                            append(line).append('\n')
                        }
                    }
                }
            }, Charsets.UTF_8)
        }
        return targetFile
    }

    fun clearAll() {
        synchronized(lock) {
            telemetryList.clear()
            commandList.clear()
            telemetryFile.delete()
            commandsFile.delete()
            _telemetryFlow.value = emptyList()
            _commandsFlow.value = emptyList()
            _storageBytesFlow.value = 0L
        }
    }

    private fun loadExisting() {
        synchronized(lock) {
            if (commandsFile.exists()) {
                val lines = runCatching { commandsFile.readLines(Charsets.UTF_8) }.getOrDefault(emptyList())
                lines.asReversed().forEach { line ->
                    if (commandList.size >= MAX_MEMORY_COMMANDS) return@forEach
                    if (line.isBlank() || line == COMMAND_HEADER) return@forEach
                    val parts = parseSimpleCsv(line)
                    if (parts.size >= 8) {
                        val ts = parts[0].toLongOrNull() ?: 0L
                        commandList.addLast(
                            CommandLogEntry(ts, parts[1], parts[2], parts[3], parts[4], parts[5], parts[6], parts[7])
                        )
                    }
                }
                _commandsFlow.value = commandList.toList()
            }
            if (telemetryFile.exists()) {
                val lines = runCatching { telemetryFile.readLines(Charsets.UTF_8) }.getOrDefault(emptyList())
                lines.asReversed().forEach { line ->
                    if (telemetryList.size >= MAX_MEMORY_TELEMETRY) return@forEach
                    if (line.isBlank() || line == TELEMETRY_HEADER) return@forEach
                    val parts = parseSimpleCsv(line)
                    if (parts.size >= 12) {
                        telemetryList.addLast(
                            TelemetryLogEntry(
                                timestampMs = parts[0].toLongOrNull() ?: 0L,
                                vSet = parts[2].toDoubleOrNull() ?: 0.0,
                                iSet = parts[3].toDoubleOrNull() ?: 0.0,
                                vOut = parts[4].toDoubleOrNull() ?: 0.0,
                                iOut = parts[5].toDoubleOrNull() ?: 0.0,
                                powerW = parts[6].toDoubleOrNull() ?: 0.0,
                                vIn = parts[7].toDoubleOrNull() ?: 0.0,
                                tempInt = parts[8].toDoubleOrNull() ?: 0.0,
                                mode = parts[9],
                                outputOn = parts[10] == "1",
                                protectCode = parts[11].toIntOrNull() ?: 0,
                                activeGroup = parts.getOrNull(12)?.toIntOrNull() ?: 0
                            )
                        )
                    }
                }
                _telemetryFlow.value = telemetryList.toList()
            }
            _storageBytesFlow.value = currentSizeBytes()
        }
    }

    private fun appendCsvLine(
        file: File,
        header: String,
        line: String,
        maxFileBytes: Long,
        maxLines: Int
    ) {
        try {
            if (!file.exists() || file.length() == 0L) {
                file.writeText("$header\n", Charsets.UTF_8)
            }
            file.appendText("$line\n", Charsets.UTF_8)
            if (file.length() > maxFileBytes) {
                val lines = file.readLines(Charsets.UTF_8).filter { it.isNotBlank() && it != header }
                val keepCount = (maxLines * 3 / 4).coerceAtLeast(100)
                val trimmed = if (lines.size > keepCount) lines.takeLast(keepCount) else lines
                file.writeText(buildString {
                    append(header).append('\n')
                    trimmed.forEach { append(it).append('\n') }
                }, Charsets.UTF_8)
            }
        } catch (_: Exception) {
            // Avoid crashing polling loop if storage is full
        }
    }

    private fun currentSizeBytes(): Long =
        (if (telemetryFile.exists()) telemetryFile.length() else 0L) +
            (if (commandsFile.exists()) commandsFile.length() else 0L)

    private fun formatTelemetryLine(e: TelemetryLogEntry): String {
        val iso = dateFormat.get()!!.format(Date(e.timestampMs))
        return listOf(
            e.timestampMs.toString(),
            iso,
            String.format(Locale.US, "%.2f", e.vSet),
            String.format(Locale.US, "%.3f", e.iSet),
            String.format(Locale.US, "%.2f", e.vOut),
            String.format(Locale.US, "%.3f", e.iOut),
            String.format(Locale.US, "%.2f", e.powerW),
            String.format(Locale.US, "%.2f", e.vIn),
            String.format(Locale.US, "%.1f", e.tempInt),
            e.mode,
            if (e.outputOn) "1" else "0",
            e.protectCode.toString(),
            e.activeGroup.toString()
        ).joinToString(",")
    }

    private fun formatCommandLine(e: CommandLogEntry): String =
        listOf(
            e.timestampMs.toString(),
            csvEscape(e.action),
            csvEscape(e.registerHex),
            csvEscape(e.oldValue),
            csvEscape(e.requestedValue),
            csvEscape(e.actualValue),
            csvEscape(e.outcome),
            csvEscape(e.detail)
        ).joinToString(",")

    private fun csvEscape(raw: String): String {
        val sanitized = raw.replace('\n', ' ').replace('\r', ' ')
        return if (sanitized.contains(',') || sanitized.contains('"')) {
            "\"" + sanitized.replace("\"", "\"\"") + "\""
        } else sanitized
    }

    private fun parseSimpleCsv(line: String): List<String> {
        val result = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' && inQuotes && i + 1 < line.length && line[i + 1] == '"' -> {
                    cur.append('"')
                    i++
                }
                c == '"' -> inQuotes = !inQuotes
                c == ',' && !inQuotes -> {
                    result.add(cur.toString())
                    cur.clear()
                }
                else -> cur.append(c)
            }
            i++
        }
        result.add(cur.toString())
        return result
    }

    companion object {
        private const val TELEMETRY_HEADER =
            "timestamp_ms,time,v_set,i_set,v_out,i_out,power_w,v_in,temp_int,mode,output_on,protect_code,group"
        private const val COMMAND_HEADER =
            "timestamp_ms,action,register,old_value,requested_value,actual_value,outcome,detail"

        const val MAX_MEMORY_TELEMETRY = 300
        const val MAX_MEMORY_COMMANDS = 300
        const val MAX_FILE_TELEMETRY_ROWS = 10_000
        const val MAX_FILE_COMMAND_ROWS = 2_000
        const val MAX_TELEMETRY_BYTES = 3L * 1024L * 1024L // 3 MB
        const val MAX_COMMANDS_BYTES = 2L * 1024L * 1024L  // 2 MB
        const val TOTAL_CAP_BYTES = MAX_TELEMETRY_BYTES + MAX_COMMANDS_BYTES

        private val dateFormat = object : ThreadLocal<SimpleDateFormat>() {
            override fun initialValue(): SimpleDateFormat =
                SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        }
    }
}
