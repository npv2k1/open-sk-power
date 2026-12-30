package io.github.npv2k1.openskpower.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.npv2k1.openskpower.data.network.DeviceEndpoint
import io.github.npv2k1.openskpower.protocol.RegisterMap
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "open_sk_power_settings")

enum class ThemeMode(val labelVi: String) {
    SYSTEM("Theo hệ thống"),
    LIGHT("Sáng"),
    DARK("Tối")
}

data class DeviceProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "XY-SK200W",
    val host: String = RegisterMap.DEFAULT_HOST,
    val port: Int = RegisterMap.DEFAULT_PORT,
    val slaveId: Int = RegisterMap.DEFAULT_SLAVE_ID
) {
    fun toEndpoint(): DeviceEndpoint = DeviceEndpoint(host.trim(), port, slaveId)
}

data class ScheduleRule(
    val id: String = UUID.randomUUID().toString(),
    val label: String = "Lịch hẹn",
    val daysOfWeek: Set<Int> = setOf(1, 2, 3, 4, 5, 6, 7), // Calendar: 1=CN, 2=T2..7=T7
    val hour: Int = 8,
    val minute: Int = 0,
    val turnOn: Boolean = true,
    val enabled: Boolean = true
)

data class SweepStepConfig(
    val voltageV: Double,
    val currentA: Double,
    val holdSeconds: Int
)

data class AppSettings(
    val devices: List<DeviceProfile> = listOf(defaultDevice()),
    val activeDeviceId: String = DEFAULT_DEVICE_ID,
    val pollIntervalSeconds: Int = 2,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val confirmOutputOn: Boolean = true,
    val confirmRecallGroup: Boolean = true,
    val alertThresholds: AlertThresholds = AlertThresholds(),
    val backgroundServiceEnabled: Boolean = false,
    val schedules: List<ScheduleRule> = emptyList(),
    val sweepSteps: List<SweepStepConfig> = listOf(
        SweepStepConfig(5.0, 2.0, 5),
        SweepStepConfig(12.0, 2.0, 5)
    ),
    val sweepRepeatCount: Int = 1
) {
    val activeDevice: DeviceProfile
        get() = devices.firstOrNull { it.id == activeDeviceId } ?: devices.firstOrNull() ?: defaultDevice()

    companion object {
        const val DEFAULT_DEVICE_ID = "default-sk200w"
        fun defaultDevice() = DeviceProfile(
            id = DEFAULT_DEVICE_ID,
            name = "SK200W Chính",
            host = RegisterMap.DEFAULT_HOST,
            port = RegisterMap.DEFAULT_PORT,
            slaveId = RegisterMap.DEFAULT_SLAVE_ID
        )
    }
}

class SettingsStore(private val context: Context) {
    private object Keys {
        val DEVICES_JSON = stringPreferencesKey("devices_json")
        val ACTIVE_DEVICE_ID = stringPreferencesKey("active_device_id")
        val POLL_INTERVAL_SEC = intPreferencesKey("poll_interval_sec")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val CONFIRM_OUTPUT_ON = booleanPreferencesKey("confirm_output_on")
        val CONFIRM_RECALL_GROUP = booleanPreferencesKey("confirm_recall_group")
        val ALERTS_ENABLED = booleanPreferencesKey("alerts_enabled")
        val LOW_VIN_THRESHOLD = doublePreferencesKey("low_vin_threshold")
        val LOW_CURRENT_CC_ALERT = booleanPreferencesKey("low_current_cc_alert")
        val BACKGROUND_SERVICE = booleanPreferencesKey("background_service_enabled")
        val SCHEDULES_JSON = stringPreferencesKey("schedules_json")
        val SWEEP_STEPS_JSON = stringPreferencesKey("sweep_steps_json")
        val SWEEP_REPEAT = intPreferencesKey("sweep_repeat")
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        val devices = decodeDevices(prefs[Keys.DEVICES_JSON]).ifEmpty { listOf(AppSettings.defaultDevice()) }
        val activeId = prefs[Keys.ACTIVE_DEVICE_ID] ?: devices.first().id
        val themeName = prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name
        val theme = ThemeMode.entries.firstOrNull { it.name == themeName } ?: ThemeMode.SYSTEM
        val defaultSteps = listOf(
            SweepStepConfig(5.0, 2.0, 5),
            SweepStepConfig(12.0, 2.0, 5)
        )
        AppSettings(
            devices = devices,
            activeDeviceId = activeId,
            pollIntervalSeconds = (prefs[Keys.POLL_INTERVAL_SEC] ?: 2).coerceIn(1, 60),
            themeMode = theme,
            confirmOutputOn = prefs[Keys.CONFIRM_OUTPUT_ON] ?: true,
            confirmRecallGroup = prefs[Keys.CONFIRM_RECALL_GROUP] ?: true,
            alertThresholds = AlertThresholds(
                enabled = prefs[Keys.ALERTS_ENABLED] ?: true,
                lowInputVoltageV = prefs[Keys.LOW_VIN_THRESHOLD] ?: 19.0,
                lowCurrentCcAlert = prefs[Keys.LOW_CURRENT_CC_ALERT] ?: true
            ),
            backgroundServiceEnabled = prefs[Keys.BACKGROUND_SERVICE] ?: false,
            schedules = decodeSchedules(prefs[Keys.SCHEDULES_JSON]),
            sweepSteps = decodeSweepSteps(prefs[Keys.SWEEP_STEPS_JSON]).ifEmpty { defaultSteps },
            sweepRepeatCount = (prefs[Keys.SWEEP_REPEAT] ?: 1).coerceIn(1, 999)
        )
    }

    suspend fun saveDevices(devices: List<DeviceProfile>, activeDeviceId: String) {
        val safeList = devices.ifEmpty { listOf(AppSettings.defaultDevice()) }
        val safeActive = if (safeList.any { it.id == activeDeviceId }) activeDeviceId else safeList.first().id
        context.dataStore.edit {
            it[Keys.DEVICES_JSON] = encodeDevices(safeList)
            it[Keys.ACTIVE_DEVICE_ID] = safeActive
        }
    }

    suspend fun setActiveDevice(deviceId: String) {
        context.dataStore.edit { it[Keys.ACTIVE_DEVICE_ID] = deviceId }
    }

    suspend fun setPollIntervalSeconds(seconds: Int) {
        context.dataStore.edit { it[Keys.POLL_INTERVAL_SEC] = seconds.coerceIn(1, 60) }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setConfirmOutputOn(enabled: Boolean) {
        context.dataStore.edit { it[Keys.CONFIRM_OUTPUT_ON] = enabled }
    }

    suspend fun setConfirmRecallGroup(enabled: Boolean) {
        context.dataStore.edit { it[Keys.CONFIRM_RECALL_GROUP] = enabled }
    }

    suspend fun setAlertThresholds(thresholds: AlertThresholds) {
        context.dataStore.edit {
            it[Keys.ALERTS_ENABLED] = thresholds.enabled
            it[Keys.LOW_VIN_THRESHOLD] = thresholds.lowInputVoltageV.coerceIn(0.0, 45.0)
            it[Keys.LOW_CURRENT_CC_ALERT] = thresholds.lowCurrentCcAlert
        }
    }

    suspend fun setBackgroundServiceEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.BACKGROUND_SERVICE] = enabled }
    }

    suspend fun saveSchedules(schedules: List<ScheduleRule>) {
        context.dataStore.edit { it[Keys.SCHEDULES_JSON] = encodeSchedules(schedules) }
    }

    suspend fun saveSweepProfile(steps: List<SweepStepConfig>, repeatCount: Int) {
        context.dataStore.edit {
            it[Keys.SWEEP_STEPS_JSON] = encodeSweepSteps(steps)
            it[Keys.SWEEP_REPEAT] = repeatCount.coerceIn(1, 999)
        }
    }

    private fun encodeDevices(list: List<DeviceProfile>): String {
        val arr = JSONArray()
        list.forEach { d ->
            arr.put(
                JSONObject()
                    .put("id", d.id)
                    .put("name", d.name)
                    .put("host", d.host)
                    .put("port", d.port)
                    .put("slaveId", d.slaveId)
            )
        }
        return arr.toString()
    }

    private fun decodeDevices(json: String?): List<DeviceProfile> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                DeviceProfile(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    name = o.optString("name", "SK200W"),
                    host = o.optString("host", RegisterMap.DEFAULT_HOST),
                    port = o.optInt("port", RegisterMap.DEFAULT_PORT).coerceIn(1, 65535),
                    slaveId = o.optInt("slaveId", RegisterMap.DEFAULT_SLAVE_ID).coerceIn(1, 247)
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun encodeSchedules(list: List<ScheduleRule>): String {
        val arr = JSONArray()
        list.forEach { s ->
            val days = JSONArray()
            s.daysOfWeek.sorted().forEach { days.put(it) }
            arr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("label", s.label)
                    .put("days", days)
                    .put("hour", s.hour)
                    .put("minute", s.minute)
                    .put("turnOn", s.turnOn)
                    .put("enabled", s.enabled)
            )
        }
        return arr.toString()
    }

    private fun decodeSchedules(json: String?): List<ScheduleRule> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                val dArr = o.optJSONArray("days")
                val days = mutableSetOf<Int>()
                if (dArr != null) {
                    for (j in 0 until dArr.length()) {
                        val day = dArr.optInt(j)
                        if (day in 1..7) days.add(day)
                    }
                }
                ScheduleRule(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    label = o.optString("label", "Lịch hẹn"),
                    daysOfWeek = days,
                    hour = o.optInt("hour", 8).coerceIn(0, 23),
                    minute = o.optInt("minute", 0).coerceIn(0, 59),
                    turnOn = o.optBoolean("turnOn", true),
                    enabled = o.optBoolean("enabled", true)
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun encodeSweepSteps(list: List<SweepStepConfig>): String {
        val arr = JSONArray()
        list.forEach { st ->
            arr.put(
                JSONObject()
                    .put("v", st.voltageV)
                    .put("i", st.currentA)
                    .put("hold", st.holdSeconds)
            )
        }
        return arr.toString()
    }

    private fun decodeSweepSteps(json: String?): List<SweepStepConfig> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                SweepStepConfig(
                    voltageV = o.optDouble("v", 5.0).coerceIn(RegisterMap.V_SET_MIN, RegisterMap.V_SET_MAX),
                    currentA = o.optDouble("i", 1.0).coerceIn(RegisterMap.I_SET_MIN, RegisterMap.I_SET_MAX),
                    holdSeconds = o.optInt("hold", 5).coerceIn(1, 3600)
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
