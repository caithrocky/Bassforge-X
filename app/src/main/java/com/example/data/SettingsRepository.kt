package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.phantom.PhantomInactivityScheduler
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.bassForgeDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "bassforge_settings"
)

data class AppSettings(
    val autoActivateOnBluetooth: Boolean = false,
    val autoRestoreSpeakerProfile: Boolean = true,
    val foregroundServiceEnabled: Boolean = true,
    val externalVisualizerEnabled: Boolean = true,
    val manualOverrideActive: Boolean = false,
    val onboardingCompleted: Boolean = false,
    val compatibilitySafeMode: Boolean = false,
    val phantomHapticsEnabled: Boolean = true,
    val phantomSleepTriggerEnabled: Boolean = true,
    val phantomKeepTouchAwakeEnabled: Boolean = false,
    val phantomSensorWakeEnabled: Boolean = true,
    val phantomAutoInactivityEnabled: Boolean = true,
    val phantomInactivityTimeoutSeconds: Int = PhantomInactivityScheduler.DEFAULT_TIMEOUT_SECONDS
)

class SettingsRepository(context: Context) {
    private val dataStore = context.applicationContext.bassForgeDataStore

    private object Keys {
        val AUTO_ACTIVATE_BT = booleanPreferencesKey("auto_activate_bt")
        val AUTO_RESTORE_PROFILE = booleanPreferencesKey("auto_restore_profile")
        val FOREGROUND_SERVICE = booleanPreferencesKey("foreground_service")
        val EXTERNAL_VISUALIZER = booleanPreferencesKey("external_visualizer")
        val MANUAL_OVERRIDE = booleanPreferencesKey("manual_override")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val COMPATIBILITY_SAFE_MODE = booleanPreferencesKey("compatibility_safe_mode")
        val PHANTOM_HAPTICS = booleanPreferencesKey("phantom_haptics")
        val PHANTOM_SLEEP_TRIGGER = booleanPreferencesKey("phantom_sleep_trigger")
        val PHANTOM_KEEP_TOUCH_AWAKE = booleanPreferencesKey("phantom_keep_touch_awake")
        val PHANTOM_SENSOR_WAKE = booleanPreferencesKey("phantom_sensor_wake")
        val PHANTOM_AUTO_INACTIVITY = booleanPreferencesKey("phantom_auto_inactivity")
        val PHANTOM_INACTIVITY_TIMEOUT_SEC = intPreferencesKey("phantom_inactivity_timeout_sec")
    }

    val settingsFlow: Flow<AppSettings> = dataStore.data.map { prefs ->
        AppSettings(
            autoActivateOnBluetooth = prefs[Keys.AUTO_ACTIVATE_BT] ?: false,
            autoRestoreSpeakerProfile = prefs[Keys.AUTO_RESTORE_PROFILE] ?: true,
            foregroundServiceEnabled = prefs[Keys.FOREGROUND_SERVICE] ?: true,
            externalVisualizerEnabled = prefs[Keys.EXTERNAL_VISUALIZER] ?: true,
            manualOverrideActive = prefs[Keys.MANUAL_OVERRIDE] ?: false,
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            compatibilitySafeMode = prefs[Keys.COMPATIBILITY_SAFE_MODE] ?: false,
            phantomHapticsEnabled = prefs[Keys.PHANTOM_HAPTICS] ?: true,
            phantomSleepTriggerEnabled = prefs[Keys.PHANTOM_SLEEP_TRIGGER] ?: true,
            phantomKeepTouchAwakeEnabled = prefs[Keys.PHANTOM_KEEP_TOUCH_AWAKE] ?: false,
            phantomSensorWakeEnabled = prefs[Keys.PHANTOM_SENSOR_WAKE] ?: true,
            phantomAutoInactivityEnabled = prefs[Keys.PHANTOM_AUTO_INACTIVITY] ?: true,
            phantomInactivityTimeoutSeconds = PhantomInactivityScheduler.clampTimeout(
                prefs[Keys.PHANTOM_INACTIVITY_TIMEOUT_SEC] ?: PhantomInactivityScheduler.DEFAULT_TIMEOUT_SECONDS
            )
        )
    }

    suspend fun setAutoActivateOnBluetooth(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTO_ACTIVATE_BT] = enabled }
    }

    suspend fun setAutoRestoreSpeakerProfile(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTO_RESTORE_PROFILE] = enabled }
    }

    suspend fun setForegroundServiceEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.FOREGROUND_SERVICE] = enabled }
    }

    suspend fun setExternalVisualizerEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.EXTERNAL_VISUALIZER] = enabled }
    }

    suspend fun setManualOverrideActive(enabled: Boolean) {
        dataStore.edit { it[Keys.MANUAL_OVERRIDE] = enabled }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        dataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    suspend fun setCompatibilitySafeMode(enabled: Boolean) {
        dataStore.edit { it[Keys.COMPATIBILITY_SAFE_MODE] = enabled }
    }

    suspend fun setPhantomHapticsEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.PHANTOM_HAPTICS] = enabled }
    }

    suspend fun setPhantomSleepTriggerEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.PHANTOM_SLEEP_TRIGGER] = enabled }
    }

    suspend fun setPhantomKeepTouchAwakeEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.PHANTOM_KEEP_TOUCH_AWAKE] = enabled }
    }

    suspend fun setPhantomSensorWakeEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.PHANTOM_SENSOR_WAKE] = enabled }
    }

    suspend fun setPhantomAutoInactivityEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.PHANTOM_AUTO_INACTIVITY] = enabled }
    }

    suspend fun setPhantomInactivityTimeoutSeconds(seconds: Int) {
        dataStore.edit {
            it[Keys.PHANTOM_INACTIVITY_TIMEOUT_SEC] = PhantomInactivityScheduler.clampTimeout(seconds)
        }
    }

    suspend fun resetDefaults() {
        dataStore.edit { it.clear() }
    }
}
