package com.example.audio

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.example.domain.model.AudioDeviceSnapshot
import com.example.domain.model.OutputDeviceType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Monitors real Android audio output routing using AudioDeviceCallback.
 * Identifies active output devices (Bluetooth A2DP/BLE, Wired, USB, Phone Speaker)
 * and notifies listeners when routes change.
 */
class AudioRoutingManager(context: Context) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _connectedDevices = MutableStateFlow<List<AudioDeviceSnapshot>>(emptyList())
    val connectedDevices: StateFlow<List<AudioDeviceSnapshot>> = _connectedDevices.asStateFlow()

    private val _activeDevice = MutableStateFlow(
        AudioDeviceSnapshot(
            deviceKey = "phone_speaker",
            deviceName = "Phone Speaker (${Build.MODEL})",
            deviceType = OutputDeviceType.PHONE_SPEAKER,
            isBluetooth = false,
            isActiveRoute = true
        )
    )
    val activeDevice: StateFlow<AudioDeviceSnapshot> = _activeDevice.asStateFlow()

    private var onRouteChangedListener: ((AudioDeviceSnapshot) -> Unit)? = null

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshDevices()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshDevices()
        }
    }

    fun startMonitoring(onRouteChanged: (AudioDeviceSnapshot) -> Unit) {
        onRouteChangedListener = onRouteChanged
        runCatching {
            audioManager.registerAudioDeviceCallback(deviceCallback, mainHandler)
        }
        refreshDevices()
    }

    fun stopMonitoring() {
        runCatching {
            audioManager.unregisterAudioDeviceCallback(deviceCallback)
        }
        onRouteChangedListener = null
    }

    fun refreshDevices(overrideBluetoothName: String? = null, overrideBluetoothAddr: String? = null) {
        val rawDevices = runCatching {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        }.getOrNull() ?: emptyArray()

        val snapshots = rawDevices
            .filter { it.isSink }
            .mapNotNull { info -> toSnapshot(info, overrideBluetoothName, overrideBluetoothAddr) }
            .distinctBy { it.deviceKey }

        val resolvedActive = pickPrimaryRoute(snapshots)
        val updatedList = snapshots.map { it.copy(isActiveRoute = it.deviceKey == resolvedActive.deviceKey) }
            .ifEmpty { listOf(resolvedActive) }

        val previousKey = _activeDevice.value.deviceKey
        _connectedDevices.value = updatedList
        _activeDevice.value = resolvedActive

        if (previousKey != resolvedActive.deviceKey) {
            onRouteChangedListener?.invoke(resolvedActive)
        }
    }

    private fun toSnapshot(
        info: AudioDeviceInfo,
        overrideBtName: String?,
        overrideBtAddr: String?
    ): AudioDeviceSnapshot? {
        val productName = info.productName?.toString()?.trim().orEmpty()
        val rates = info.sampleRates?.toList().orEmpty()

        return when (info.type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_HEARING_AID -> {
                val resolvedName = when {
                    productName.isNotEmpty() && !productName.equals(Build.MODEL, ignoreCase = true) -> productName
                    !overrideBtName.isNullOrBlank() -> overrideBtName
                    else -> "Bluetooth Audio"
                }
                val isHeadphones = looksLikeHeadphones(resolvedName) ||
                    info.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                val type = if (isHeadphones) {
                    OutputDeviceType.BLUETOOTH_HEADPHONES
                } else {
                    OutputDeviceType.BLUETOOTH_SPEAKER
                }
                val hwAddress = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    runCatching { info.address }.getOrNull()
                        ?.takeIf { it.isNotBlank() && it != "02:00:00:00:00:00" }
                } else null
                val matchingOverrideAddr = if (
                    !overrideBtAddr.isNullOrBlank() &&
                    (overrideBtName.isNullOrBlank() || overrideBtName.equals(resolvedName, ignoreCase = true))
                ) {
                    overrideBtAddr
                } else null
                val resolvedAddr = hwAddress ?: matchingOverrideAddr
                val stableKey = "bt_${(resolvedAddr ?: resolvedName).lowercase().replace(Regex("[^a-z0-9]"), "_")}"
                AudioDeviceSnapshot(
                    deviceKey = stableKey,
                    deviceName = resolvedName,
                    deviceType = type,
                    isBluetooth = true,
                    address = resolvedAddr,
                    sampleRates = rates
                )
            }
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> {
                AudioDeviceSnapshot(
                    deviceKey = "wired_headphones",
                    deviceName = productName.ifEmpty { "Wired Headphones" },
                    deviceType = OutputDeviceType.WIRED_HEADPHONES,
                    isBluetooth = false,
                    sampleRates = rates
                )
            }
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE -> {
                AudioDeviceSnapshot(
                    deviceKey = "usb_${productName.lowercase().ifEmpty { "audio" }}",
                    deviceName = productName.ifEmpty { "USB Audio DAC" },
                    deviceType = OutputDeviceType.USB_AUDIO,
                    isBluetooth = false,
                    sampleRates = rates
                )
            }
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> {
                AudioDeviceSnapshot(
                    deviceKey = "phone_speaker",
                    deviceName = "Phone Speaker (${Build.MODEL})",
                    deviceType = OutputDeviceType.PHONE_SPEAKER,
                    isBluetooth = false,
                    sampleRates = rates
                )
            }
            else -> null
        }
    }

    private fun pickPrimaryRoute(devices: List<AudioDeviceSnapshot>): AudioDeviceSnapshot {
        return devices.firstOrNull { it.isBluetooth }
            ?: devices.firstOrNull { it.deviceType == OutputDeviceType.USB_AUDIO }
            ?: devices.firstOrNull { it.deviceType == OutputDeviceType.WIRED_HEADPHONES }
            ?: devices.firstOrNull { it.deviceType == OutputDeviceType.PHONE_SPEAKER }
            ?: AudioDeviceSnapshot(
                deviceKey = "phone_speaker",
                deviceName = "Phone Speaker (${Build.MODEL})",
                deviceType = OutputDeviceType.PHONE_SPEAKER,
                isBluetooth = false,
                isActiveRoute = true
            )
    }

    private fun looksLikeHeadphones(name: String): Boolean {
        val lower = name.lowercase()
        return listOf("buds", "airpods", "earbud", "headphone", "headset", "pods", "wh-", "wf-", "earphone")
            .any { lower.contains(it) }
    }
}
