package com.example.audio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.example.domain.model.AudioDeviceSnapshot
import com.example.domain.model.SpeakerProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AudioSplitState(
    val activeDeviceKey: String = "phone_speaker",
    val activeDeviceName: String = "Phone Speaker",
    val isActiveDeviceBluetooth: Boolean = false,
    val isEnabledForActiveDevice: Boolean = false,
    val isCallActive: Boolean = false,
    val isSplitCurrentlyActive: Boolean = false,
    val earpieceAvailable: Boolean = true,
    val statusMessage: String = "Off for current device"
)

/**
 * Pure per-device decision policy for Call/Media Audio Split.
 * Strictly scopes split routing to the exact Bluetooth device where the user enabled it;
 * enabling split on Device A never affects Device B or non-Bluetooth outputs.
 */
object AudioSplitPolicy {
    fun shouldActivateSplit(
        activeDevice: AudioDeviceSnapshot,
        profileForActiveDevice: SpeakerProfile?,
        isCallAudioActive: Boolean
    ): Boolean {
        if (!activeDevice.isBluetooth) return false
        if (!isCallAudioActive) return false
        val profile = profileForActiveDevice ?: return false
        if (profile.deviceKey != activeDevice.deviceKey) return false
        return profile.audioSplitEnabled
    }

    fun isArmedForDevice(
        activeDevice: AudioDeviceSnapshot,
        profileForActiveDevice: SpeakerProfile?
    ): Boolean {
        if (!activeDevice.isBluetooth) return false
        val profile = profileForActiveDevice ?: return false
        return profile.deviceKey == activeDevice.deviceKey && profile.audioSplitEnabled
    }

    fun isCallMode(audioMode: Int): Boolean =
        audioMode == AudioManager.MODE_IN_CALL ||
            audioMode == AudioManager.MODE_IN_COMMUNICATION ||
            audioMode == AudioManager.MODE_RINGTONE
}

/**
 * Real Android per-device Call/Media Audio Split Engine.
 *
 * When a call arrives (MODE_RINGTONE / MODE_IN_CALL / MODE_IN_COMMUNICATION) and the
 * currently connected Bluetooth speaker has `audioSplitEnabled == true` in its saved
 * SpeakerProfile:
 * - Routes call audio to the phone's built-in earpiece (handset) via
 *   `AudioManager.setCommunicationDevice(TYPE_BUILTIN_EARPIECE)` on Android 12+ (API 31+)
 *   and disables Bluetooth SCO/HFP fallback on older APIs.
 * - Leaves Bluetooth A2DP connected so media/music playback stays on that Bluetooth speaker.
 *
 * Uses zero dangerous phone permissions (`OnModeChangedListener` on API 31+; lightweight
 * conditional polling on API 26-30 strictly while armed on a split-enabled BT device).
 *
 * Immediately clears/restores call routing when the call ends, the user disables split for
 * that device, or audio switches to any other Bluetooth device.
 */
class AudioSplitManager(context: Context) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(AudioSplitState())
    val state: StateFlow<AudioSplitState> = _state.asStateFlow()

    @Volatile
    private var currentDevice: AudioDeviceSnapshot = AudioDeviceSnapshot(
        deviceKey = "phone_speaker",
        deviceName = "Phone Speaker",
        deviceType = com.example.domain.model.OutputDeviceType.PHONE_SPEAKER,
        isBluetooth = false
    )

    @Volatile
    private var currentProfile: SpeakerProfile? = null

    @Volatile
    private var appliedForDeviceKey: String? = null

    private var modeListenerRegistered = false
    private var legacyPollRunning = false
    private var api31Listener: Any? = null

    private val legacyPollRunnable = object : Runnable {
        override fun run() {
            if (!legacyPollRunning) return
            evaluateAndApplyRouting(reassertIfNeeded = false)
            mainHandler.postDelayed(this, 1000L)
        }
    }

    private val reassertRunnable = Runnable {
        evaluateAndApplyRouting(reassertIfNeeded = true)
    }

    fun start() {
        registerModeListenerIfSupported()
        evaluateAndApplyRouting(reassertIfNeeded = false)
    }

    fun stop() {
        unregisterModeListener()
        stopLegacyPolling()
        mainHandler.removeCallbacks(reassertRunnable)
        restoreDefaultCallRouting()
    }

    fun updateContext(activeDevice: AudioDeviceSnapshot, profile: SpeakerProfile?) {
        val prevKey = currentDevice.deviceKey
        currentDevice = activeDevice
        currentProfile = profile

        if (appliedForDeviceKey != null && appliedForDeviceKey != activeDevice.deviceKey) {
            restoreDefaultCallRouting()
        }

        val armed = AudioSplitPolicy.isArmedForDevice(activeDevice, profile)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            if (armed) startLegacyPolling() else stopLegacyPolling()
        }

        if (prevKey != activeDevice.deviceKey || !armed) {
            mainHandler.removeCallbacks(reassertRunnable)
        }
        evaluateAndApplyRouting(reassertIfNeeded = false)
    }

    private fun registerModeListenerIfSupported() {
        if (modeListenerRegistered) return
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val listener = AudioManager.OnModeChangedListener { newMode ->
                evaluateAndApplyRouting(reassertIfNeeded = false)
                // Some OEM dialers briefly re-request BT HFP right when answering a ringing call.
                if (newMode == AudioManager.MODE_IN_CALL || newMode == AudioManager.MODE_IN_COMMUNICATION) {
                    mainHandler.removeCallbacks(reassertRunnable)
                    mainHandler.postDelayed(reassertRunnable, 450L)
                }
            }
            runCatching {
                am.addOnModeChangedListener(appContext.mainExecutor, listener)
                api31Listener = listener
                modeListenerRegistered = true
            }
        }
    }

    private fun unregisterModeListener() {
        if (!modeListenerRegistered) return
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (api31Listener as? AudioManager.OnModeChangedListener)?.let { listener ->
                runCatching { am.removeOnModeChangedListener(listener) }
            }
        }
        api31Listener = null
        modeListenerRegistered = false
    }

    private fun startLegacyPolling() {
        if (legacyPollRunning) return
        legacyPollRunning = true
        mainHandler.post(legacyPollRunnable)
    }

    private fun stopLegacyPolling() {
        if (!legacyPollRunning) return
        legacyPollRunning = false
        mainHandler.removeCallbacks(legacyPollRunnable)
    }

    private fun evaluateAndApplyRouting(reassertIfNeeded: Boolean) {
        val am = audioManager
        val device = currentDevice
        val profile = currentProfile
        val armed = AudioSplitPolicy.isArmedForDevice(device, profile)
        val audioMode = runCatching { am?.mode ?: AudioManager.MODE_NORMAL }.getOrDefault(AudioManager.MODE_NORMAL)
        val callActive = AudioSplitPolicy.isCallMode(audioMode)
        val shouldSplit = AudioSplitPolicy.shouldActivateSplit(device, profile, callActive)
        val hasEarpiece = isBuiltInEarpieceAvailable(am)

        if (!shouldSplit) {
            if (appliedForDeviceKey != null) {
                restoreDefaultCallRouting()
            }
            val msg = when {
                !device.isBluetooth -> "Connect a Bluetooth speaker to configure Audio Split"
                armed && !hasEarpiece -> "Armed for ${device.deviceName} (phone earpiece unavailable)"
                armed -> "Armed for ${device.deviceName} • Calls route to phone earpiece"
                else -> "Off for ${device.deviceName} (normal Bluetooth call routing)"
            }
            _state.value = AudioSplitState(
                activeDeviceKey = device.deviceKey,
                activeDeviceName = device.deviceName,
                isActiveDeviceBluetooth = device.isBluetooth,
                isEnabledForActiveDevice = armed,
                isCallActive = callActive,
                isSplitCurrentlyActive = false,
                earpieceAvailable = hasEarpiece,
                statusMessage = msg
            )
            return
        }

        // Only re-apply if not already applied for this device or reassert requested after call connect
        if (am != null && (appliedForDeviceKey != device.deviceKey || reassertIfNeeded)) {
            val routed = routeCallToPhoneEarpiece(am)
            if (routed) {
                appliedForDeviceKey = device.deviceKey
            }
            _state.value = AudioSplitState(
                activeDeviceKey = device.deviceKey,
                activeDeviceName = device.deviceName,
                isActiveDeviceBluetooth = true,
                isEnabledForActiveDevice = true,
                isCallActive = true,
                isSplitCurrentlyActive = routed,
                earpieceAvailable = hasEarpiece,
                statusMessage = if (routed) {
                    "Split Active: Call on Phone Earpiece • Media on ${device.deviceName}"
                } else {
                    "System dialer retained call audio route for ${device.deviceName}"
                }
            )
        }
    }

    private fun isBuiltInEarpieceAvailable(am: AudioManager?): Boolean {
        if (am == null) return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.availableCommunicationDevices.any { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
            } else {
                am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                    .any { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
            }
        }.getOrDefault(false)
    }

    private fun routeCallToPhoneEarpiece(am: AudioManager): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val earpiece = am.availableCommunicationDevices
                    .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
                    ?: return@runCatching false
                @Suppress("DEPRECATION")
                runCatching {
                    if (am.isBluetoothScoOn) {
                        am.isBluetoothScoOn = false
                        am.stopBluetoothSco()
                    }
                }
                am.setCommunicationDevice(earpiece)
            } else {
                @Suppress("DEPRECATION")
                run {
                    am.isBluetoothScoOn = false
                    am.stopBluetoothSco()
                    am.isSpeakerphoneOn = false
                    true
                }
            }
        }.getOrDefault(false)
    }

    private fun restoreDefaultCallRouting() {
        val hadApplied = appliedForDeviceKey != null
        appliedForDeviceKey = null
        if (!hadApplied) return
        val am = audioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.clearCommunicationDevice()
            }
        }
    }
}
