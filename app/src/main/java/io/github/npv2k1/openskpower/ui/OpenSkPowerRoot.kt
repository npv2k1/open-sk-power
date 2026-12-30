package io.github.npv2k1.openskpower.ui

import android.content.Intent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.annotation.DrawableRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import io.github.npv2k1.openskpower.R
import io.github.npv2k1.openskpower.ui.screens.AutomationScreen
import io.github.npv2k1.openskpower.ui.screens.BatterySolarScreen
import io.github.npv2k1.openskpower.ui.screens.DashboardScreen
import io.github.npv2k1.openskpower.ui.screens.DeviceLogsScreen
import io.github.npv2k1.openskpower.ui.screens.MemoryProtectionScreen
import io.github.npv2k1.openskpower.ui.screens.SettingsScreen

enum class AppTab(
    val label: String,
    val vectorIcon: ImageVector? = null,
    @DrawableRes val drawableIcon: Int? = null
) {
    DASHBOARD("Điều khiển", drawableIcon = R.drawable.ic_nav_dashboard),
    MEMORY("Nhóm & BV", drawableIcon = R.drawable.ic_nav_memory),
    BATTERY("Pin & Solar", drawableIcon = R.drawable.ic_nav_solar),
    AUTOMATION("Tự động", drawableIcon = R.drawable.ic_nav_schedule),
    DEVICE_LOGS("TB & Nhật ký", vectorIcon = Icons.Filled.Build),
    SETTINGS("Cài đặt", vectorIcon = Icons.Filled.Settings)
}

@Composable
private fun AppTabIcon(tab: AppTab) {
    val vector = tab.vectorIcon
    val res = tab.drawableIcon
    if (vector != null) {
        Icon(vector, contentDescription = tab.label)
    } else if (res != null) {
        Icon(painterResource(res), contentDescription = tab.label)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpenSkPowerRoot(
    viewModel: MainViewModel,
    onRequestNotificationPermissionIfNeeded: () -> Unit,
    onShareIntent: (Intent) -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val telemetryLogs by viewModel.telemetryLogs.collectAsState()
    val commandLogs by viewModel.commandLogs.collectAsState()
    val storageBytes by viewModel.storageBytes.collectAsState()
    val timerState by viewModel.timerState.collectAsState()
    val sweepState by viewModel.sweepState.collectAsState()

    var currentTab by remember { mutableStateOf(AppTab.DASHBOARD) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.lastNotice) {
        val notice = uiState.lastNotice
        if (notice != null) {
            snackbarHostState.showSnackbar(notice)
            viewModel.clearNotice()
        }
    }

    val barTabs = listOf(
        AppTab.DASHBOARD,
        AppTab.MEMORY,
        AppTab.BATTERY,
        AppTab.AUTOMATION,
        AppTab.DEVICE_LOGS
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Text("open-sk-power — ${uiState.activeDevice.name}")
                    },
                    actions = {
                        IconButton(onClick = { viewModel.refreshNow() }) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Đọc lại ngay")
                        }
                        IconButton(onClick = { currentTab = AppTab.SETTINGS }) {
                            Icon(Icons.Filled.Settings, contentDescription = "Cài đặt")
                        }
                    }
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar {
                        barTabs.forEach { tab ->
                            NavigationBarItem(
                                selected = currentTab == tab,
                                onClick = { currentTab = tab },
                                icon = { AppTabIcon(tab) },
                                label = { Text(tab.label) }
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        AppTab.entries.forEach { tab ->
                            NavigationRailItem(
                                selected = currentTab == tab,
                                onClick = { currentTab = tab },
                                icon = { AppTabIcon(tab) },
                                label = { Text(tab.label) }
                            )
                        }
                    }
                }
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    when (currentTab) {
                        AppTab.DASHBOARD -> DashboardScreen(
                            uiState = uiState,
                            settings = settings,
                            onSetOutput = viewModel::setOutput,
                            onSetVoltage = viewModel::setVoltage,
                            onSetCurrent = viewModel::setCurrent,
                            onSetCpEnabled = viewModel::setCpEnabled,
                            onSetCpPower = viewModel::setCpPower,
                            onClearProtection = viewModel::clearProtection
                        )
                        AppTab.MEMORY -> MemoryProtectionScreen(
                            uiState = uiState,
                            settings = settings,
                            onReadGroup = viewModel::readMemoryGroup,
                            onRecallGroup = viewModel::recallMemoryGroup,
                            onSaveGroup = viewModel::saveMemoryGroup,
                            onClearProtection = viewModel::clearProtection
                        )
                        AppTab.BATTERY -> BatterySolarScreen(
                            uiState = uiState,
                            onSetMpptEnabled = viewModel::setMpptEnabled,
                            onSetMpptFactor = viewModel::setMpptFactor,
                            onSetBchEnabled = viewModel::setBchEnabled,
                            onSetBchThreshold = viewModel::setBchThreshold,
                            onSetBtfEnabled = viewModel::setBtfEnabled,
                            onSetBtfCutoff = viewModel::setBtfCutoff
                        )
                        AppTab.AUTOMATION -> AutomationScreen(
                            uiState = uiState,
                            settings = settings,
                            timerState = timerState,
                            sweepState = sweepState,
                            onStartCountdown = viewModel.timerController::startCountdown,
                            onCancelCountdown = viewModel.timerController::cancelCountdown,
                            onStartCycle = viewModel.timerController::startCycle,
                            onCancelCycle = viewModel.timerController::cancelCycle,
                            onSaveSchedules = viewModel::saveSchedules,
                            onStartSweep = viewModel.sweepController::start,
                            onPauseSweep = viewModel.sweepController::pause,
                            onResumeSweep = viewModel.sweepController::resume,
                            onStopSweep = viewModel.sweepController::stop,
                            onSaveSweepProfile = viewModel::saveSweepProfile
                        )
                        AppTab.DEVICE_LOGS -> DeviceLogsScreen(
                            uiState = uiState,
                            telemetryLogs = telemetryLogs,
                            commandLogs = commandLogs,
                            storageBytes = storageBytes,
                            onSetKeyLock = viewModel::setKeyLock,
                            onSetBuzzer = viewModel::setBuzzer,
                            onSetBacklight = viewModel::setBacklight,
                            onSetSleepMinutes = viewModel::setSleepMinutes,
                            onSetTempUnit = viewModel::setTempUnit,
                            onSetTempCalibration = viewModel::setTempCalibration,
                            onSetClofEnabled = viewModel::setClofEnabled,
                            onExportTelemetryCsv = { viewModel.exportTelemetryCsv(onShareIntent) },
                            onExportCommandsCsv = { viewModel.exportCommandsCsv(onShareIntent) },
                            onClearLogs = viewModel::clearLogs
                        )
                        AppTab.SETTINGS -> SettingsScreen(
                            settings = settings,
                            onSelectDevice = viewModel::selectDevice,
                            onSaveDevices = viewModel::saveDevices,
                            onSetPollInterval = viewModel::setPollInterval,
                            onSetThemeMode = viewModel::setThemeMode,
                            onSetConfirmOutputOn = viewModel::setConfirmOutputOn,
                            onSetConfirmRecallGroup = viewModel::setConfirmRecallGroup,
                            onSetAlertThresholds = viewModel::setAlertThresholds,
                            onSetBackgroundService = { enable ->
                                if (enable) onRequestNotificationPermissionIfNeeded()
                                viewModel.setBackgroundService(enable)
                            }
                        )
                    }
                }
            }
        }
    }
}
