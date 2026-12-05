package com.example.audio

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager as AndroidBluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class BluetoothConnectionState(
    val isBluetoothEnabled: Boolean = false,
    val isA2dpConnected: Boolean = false,
    val connectedDeviceName: String? = null,
    val connectedDeviceAddress: String? = null,
    val hasBluetoothPermission: Boolean = false,
    val manualOverrideEnabled: Boolean = false,
    val lastEventMessage: String = "Monitoring Bluetooth audio connections"
)

/**
 * Intelligent Bluetooth Monitoring Engine.
 * Respects Android 12+ BLUETOOTH_CONNECT and pre-12 BLUETOOTH permissions,
 * detects A2DP connections/disconnections, and triggers routing refreshes safely.
 */
class BluetoothManager(
    private val context: Context,
    private val routingManager: AudioRoutingManager
) {
    private val appContext = context.applicationContext
    private val btAdapter: BluetoothAdapter? =
        (appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? AndroidBluetoothManager)?.adapter

    private val _state = MutableStateFlow(BluetoothConnectionState())
    val state: StateFlow<BluetoothConnectionState> = _state.asStateFlow()

    private var a2dpProxy: BluetoothA2dp? = null
    private var isStarted = false
    private var onBluetoothAudioBecameNoisy: (() -> Unit)? = null
    private var onBluetoothConnectedCallback: ((name: String?, address: String?) -> Unit)? = null

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (profile == BluetoothProfile.A2DP && proxy is BluetoothA2dp) {
                a2dpProxy = proxy
                inspectConnectedA2dp()
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile == BluetoothProfile.A2DP) {
                a2dpProxy = null
                refreshState()
            }
        }
    }

    private val btReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED -> {
                    val stateExtra = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, BluetoothProfile.STATE_DISCONNECTED)
                    val device = getParcelableDevice(intent)
                    val devName = safeDeviceName(device)
                    val devAddr = safeDeviceAddress(device)

                    when (stateExtra) {
                        BluetoothProfile.STATE_CONNECTED -> {
                            _state.value = _state.value.copy(
                                isA2dpConnected = true,
                                connectedDeviceName = devName,
                                connectedDeviceAddress = devAddr,
                                lastEventMessage = "Connected to ${devName ?: "Bluetooth Speaker"}"
                            )
                            routingManager.refreshDevices(devName, devAddr)
                            onBluetoothConnectedCallback?.invoke(devName, devAddr)
                        }
                        BluetoothProfile.STATE_DISCONNECTED -> {
                            _state.value = _state.value.copy(
                                isA2dpConnected = false,
                                connectedDeviceName = null,
                                connectedDeviceAddress = null,
                                lastEventMessage = "Disconnected from ${devName ?: "Bluetooth device"}"
                            )
                            routingManager.refreshDevices()
                        }
                    }
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    refreshState()
                }
                AudioManager.ACTION_AUDIO_BECOMING_NOISY -> {
                    _state.value = _state.value.copy(
                        lastEventMessage = "Audio route disconnected — pausing safely"
                    )
                    routingManager.refreshDevices()
                    onBluetoothAudioBecameNoisy?.invoke()
                }
            }
        }
    }

    fun hasRequiredBluetoothPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun start(
        onNoisyDisconnect: () -> Unit,
        onConnected: (name: String?, address: String?) -> Unit
    ) {
        onBluetoothAudioBecameNoisy = onNoisyDisconnect
        onBluetoothConnectedCallback = onConnected
        if (!isStarted) {
            val filter = IntentFilter().apply {
                addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.registerReceiver(btReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                appContext.registerReceiver(btReceiver, filter)
            }
            isStarted = true
        }
        refreshState()
    }

    fun stop() {
        if (isStarted) {
            runCatching { appContext.unregisterReceiver(btReceiver) }
            isStarted = false
        }
        a2dpProxy?.let { proxy ->
            runCatching { btAdapter?.closeProfileProxy(BluetoothProfile.A2DP, proxy) }
        }
        a2dpProxy = null
    }

    fun setManualOverride(enabled: Boolean) {
        _state.value = _state.value.copy(manualOverrideEnabled = enabled)
    }

    fun refreshState() {
        val permitted = hasRequiredBluetoothPermission()
        val btOn = runCatching { btAdapter?.isEnabled == true }.getOrDefault(false)
        _state.value = _state.value.copy(
            isBluetoothEnabled = btOn,
            hasBluetoothPermission = permitted
        )
        if (permitted && btOn && a2dpProxy == null) {
            runCatching {
                btAdapter?.getProfileProxy(appContext, profileListener, BluetoothProfile.A2DP)
            }
        } else {
            inspectConnectedA2dp()
        }
    }

    @SuppressLint("MissingPermission")
    private fun inspectConnectedA2dp() {
        val permitted = hasRequiredBluetoothPermission()
        val routeSnapshot = routingManager.activeDevice.value
        if (permitted && a2dpProxy != null) {
            val connected = runCatching { a2dpProxy?.connectedDevices.orEmpty() }.getOrDefault(emptyList())
            val primary = connected.firstOrNull()
            if (primary != null) {
                val name = safeDeviceName(primary)
                val addr = safeDeviceAddress(primary)
                _state.value = _state.value.copy(
                    isA2dpConnected = true,
                    connectedDeviceName = name,
                    connectedDeviceAddress = addr,
                    hasBluetoothPermission = true,
                    lastEventMessage = "Active A2DP: ${name ?: "Bluetooth Audio"}"
                )
                routingManager.refreshDevices(name, addr)
                return
            }
        }

        // Even without BLUETOOTH_CONNECT, AudioDeviceCallback reports if a Bluetooth sink is active
        val routeIsBt = routeSnapshot.isBluetooth
        _state.value = _state.value.copy(
            isA2dpConnected = routeIsBt,
            connectedDeviceName = if (routeIsBt) routeSnapshot.deviceName else null,
            hasBluetoothPermission = permitted
        )
    }

    @SuppressLint("MissingPermission")
    private fun safeDeviceName(device: BluetoothDevice?): String? {
        if (device == null || !hasRequiredBluetoothPermission()) return null
        return runCatching { device.name }.getOrNull()
    }

    private fun safeDeviceAddress(device: BluetoothDevice?): String? {
        if (device == null || !hasRequiredBluetoothPermission()) return null
        return runCatching { device.address }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun getParcelableDevice(intent: Intent): BluetoothDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
    }
}
