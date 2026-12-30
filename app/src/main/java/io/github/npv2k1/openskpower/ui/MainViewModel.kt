package io.github.npv2k1.openskpower.ui

import android.app.Application
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.npv2k1.openskpower.OpenSkPowerApp
import io.github.npv2k1.openskpower.data.AlertThresholds
import io.github.npv2k1.openskpower.data.DeviceProfile
import io.github.npv2k1.openskpower.data.ScheduleRule
import io.github.npv2k1.openskpower.data.SweepStepConfig
import io.github.npv2k1.openskpower.data.ThemeMode
import io.github.npv2k1.openskpower.protocol.MemoryGroup
import io.github.npv2k1.openskpower.protocol.TempUnit
import io.github.npv2k1.openskpower.service.MonitorForegroundService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as OpenSkPowerApp
    val repository = app.repository
    val timerController = app.timerController
    val sweepController = app.sweepController

    val uiState = repository.state
    val settings = repository.settings
    val telemetryLogs = repository.logStore.telemetryFlow
    val commandLogs = repository.logStore.commandsFlow
    val storageBytes = repository.logStore.storageBytesFlow
    val timerState = timerController.state
    val sweepState = sweepController.state

    fun refreshNow() = viewModelScope.launch { repository.refreshNow(includeExtended = true) }
    fun clearNotice() = repository.clearNotice()

    fun setOutput(on: Boolean) = viewModelScope.launch { repository.setOutput(on) }
    fun setVoltage(v: Double) = viewModelScope.launch { repository.setVoltage(v) }
    fun setCurrent(a: Double) = viewModelScope.launch { repository.setCurrent(a) }
    fun setCpEnabled(on: Boolean) = viewModelScope.launch { repository.setCpEnabled(on) }
    fun setCpPower(w: Double) = viewModelScope.launch { repository.setCpPower(w) }
    fun clearProtection() = viewModelScope.launch { repository.clearProtection() }

    fun readMemoryGroup(g: Int) = viewModelScope.launch { repository.readMemoryGroup(g) }
    fun recallMemoryGroup(g: Int) = viewModelScope.launch { repository.recallMemoryGroup(g) }
    fun saveMemoryGroup(group: MemoryGroup) = viewModelScope.launch { repository.saveMemoryGroup(group) }

    fun setMpptEnabled(on: Boolean) = viewModelScope.launch { repository.setMpptEnabled(on) }
    fun setMpptFactor(k: Double) = viewModelScope.launch { repository.setMpptFactor(k) }
    fun setBchEnabled(on: Boolean) = viewModelScope.launch { repository.setBchEnabled(on) }
    fun setBchThreshold(v: Double) = viewModelScope.launch { repository.setBchThreshold(v) }
    fun setBtfEnabled(on: Boolean) = viewModelScope.launch { repository.setBtfEnabled(on) }
    fun setBtfCutoff(a: Double) = viewModelScope.launch { repository.setBtfCutoff(a) }
    fun setClofEnabled(on: Boolean) = viewModelScope.launch { repository.setClofEnabled(on) }

    fun setKeyLock(locked: Boolean) = viewModelScope.launch { repository.setKeyLock(locked) }
    fun setBuzzer(on: Boolean) = viewModelScope.launch { repository.setBuzzer(on) }
    fun setBacklight(lvl: Int) = viewModelScope.launch { repository.setBacklight(lvl) }
    fun setSleepMinutes(min: Int) = viewModelScope.launch { repository.setSleepMinutes(min) }
    fun setTempUnit(unit: TempUnit) = viewModelScope.launch { repository.setTempUnit(unit) }
    fun setTempCalibration(internal: Boolean, offset: Double) = viewModelScope.launch {
        repository.setTempCalibration(internal, offset)
    }

    fun selectDevice(id: String) = viewModelScope.launch { repository.settingsStore.setActiveDevice(id) }
    fun saveDevices(list: List<DeviceProfile>, activeId: String) = viewModelScope.launch {
        repository.settingsStore.saveDevices(list, activeId)
    }
    fun setPollInterval(sec: Int) = viewModelScope.launch { repository.settingsStore.setPollIntervalSeconds(sec) }
    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { repository.settingsStore.setThemeMode(mode) }
    fun setConfirmOutputOn(on: Boolean) = viewModelScope.launch { repository.settingsStore.setConfirmOutputOn(on) }
    fun setConfirmRecallGroup(on: Boolean) = viewModelScope.launch { repository.settingsStore.setConfirmRecallGroup(on) }
    fun setAlertThresholds(t: AlertThresholds) = viewModelScope.launch { repository.settingsStore.setAlertThresholds(t) }
    fun setBackgroundService(enabled: Boolean) = viewModelScope.launch {
        repository.settingsStore.setBackgroundServiceEnabled(enabled)
        if (enabled) MonitorForegroundService.start(app) else MonitorForegroundService.stop(app)
    }

    fun saveSchedules(list: List<ScheduleRule>) = viewModelScope.launch {
        repository.settingsStore.saveSchedules(list)
    }
    fun saveSweepProfile(steps: List<SweepStepConfig>, repeat: Int) = viewModelScope.launch {
        repository.settingsStore.saveSweepProfile(steps, repeat)
    }

    fun clearLogs() = viewModelScope.launch { repository.logStore.clearAll() }

    fun exportTelemetryCsv(onReadyIntent: (Intent) -> Unit) = viewModelScope.launch {
        val file = withContext(Dispatchers.IO) {
            val out = File(app.cacheDir, "exports/open-sk-power-telemetry.csv")
            repository.logStore.exportTelemetryCsv(out)
        }
        onReadyIntent(buildShareCsvIntent(file, "Xuất CSV số đo open-sk-power"))
    }

    fun exportCommandsCsv(onReadyIntent: (Intent) -> Unit) = viewModelScope.launch {
        val file = withContext(Dispatchers.IO) {
            val out = File(app.cacheDir, "exports/open-sk-power-commands.csv")
            repository.logStore.exportCommandsCsv(out)
        }
        onReadyIntent(buildShareCsvIntent(file, "Xuất CSV nhật ký lệnh open-sk-power"))
    }

    private fun buildShareCsvIntent(file: File, title: String): Intent {
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
