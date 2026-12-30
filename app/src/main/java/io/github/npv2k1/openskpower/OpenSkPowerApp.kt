package io.github.npv2k1.openskpower

import android.app.Application
import io.github.npv2k1.openskpower.automation.SweepController
import io.github.npv2k1.openskpower.automation.TimerController
import io.github.npv2k1.openskpower.data.ConnectionState
import io.github.npv2k1.openskpower.data.PowerSupplyRepository
import io.github.npv2k1.openskpower.data.SettingsStore
import io.github.npv2k1.openskpower.data.TelemetryLogStore
import io.github.npv2k1.openskpower.data.network.VerifiedWriteResult
import io.github.npv2k1.openskpower.service.PowerWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class OpenSkPowerApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var settingsStore: SettingsStore
        private set
    lateinit var logStore: TelemetryLogStore
        private set
    lateinit var repository: PowerSupplyRepository
        private set
    lateinit var timerController: TimerController
        private set
    lateinit var sweepController: SweepController
        private set

    override fun onCreate() {
        super.onCreate()
        settingsStore = SettingsStore(this)
        logStore = TelemetryLogStore(this)
        repository = PowerSupplyRepository(settingsStore = settingsStore, logStore = logStore)

        timerController = TimerController(
            scope = appScope,
            isConnected = { repository.state.value.connectionState == ConnectionState.CONNECTED },
            setOutput = { on -> repository.setOutput(on) is VerifiedWriteResult.Confirmed },
            getSchedules = { repository.settings.value.schedules },
            onStoppedAlert = { title, msg -> repository.emitAutomationAlert(title, msg) }
        )
        timerController.startScheduleMonitor()

        sweepController = SweepController(
            scope = appScope,
            isConnected = { repository.state.value.connectionState == ConnectionState.CONNECTED },
            applyStep = { v, i ->
                val vr = repository.setVoltage(v)
                val ir = repository.setCurrent(i)
                vr is VerifiedWriteResult.Confirmed && ir is VerifiedWriteResult.Confirmed
            },
            setOutputOff = { repository.setOutput(false) is VerifiedWriteResult.Confirmed },
            onStoppedAlert = { title, msg -> repository.emitAutomationAlert(title, msg) }
        )

        // Update home screen widgets whenever live state changes
        appScope.launch {
            repository.onStateSnapshotChanged.collect {
                PowerWidgetProvider.refreshWidgets(this@OpenSkPowerApp)
            }
        }
    }
}
