package com.example.domain.model

enum class OutputDeviceType(val displayName: String, val recommendedHighPassHz: Float, val maxSafeBassGainDb: Float) {
    BLUETOOTH_SPEAKER("Bluetooth Speaker", 28f, 22.5f),
    BLUETOOTH_HEADPHONES("Bluetooth Headphones", 20f, 23.0f),
    WIRED_HEADPHONES("Wired Headphones", 20f, 23.5f),
    USB_AUDIO("USB DAC / Audio", 20f, 24.0f),
    PHONE_SPEAKER("Phone Speaker", 48f, 18.0f),
    UNKNOWN("Audio Output", 30f, 21.5f)
}

data class AudioDeviceSnapshot(
    val deviceKey: String,
    val deviceName: String,
    val deviceType: OutputDeviceType,
    val isBluetooth: Boolean,
    val address: String? = null,
    val sampleRates: List<Int> = emptyList(),
    val isActiveRoute: Boolean = true
)

data class SpeakerProfile(
    val deviceKey: String,
    val deviceName: String,
    val deviceType: OutputDeviceType,
    val bassEnabled: Boolean = true,
    val bassProfile: BassProfile = BassProfile.DEEP_BASS,
    val bassIntensityPercent: Int = 75,
    val enhancedGainDb: Float = 5.0f,
    val volumeBoosterPercent: Int = 100,
    val normalGainPercent: Int = 100,
    val eqEnabled: Boolean = false,
    val eqPreset: EqPreset = EqPreset.FLAT,
    val eqBandMode: EqBandMode = EqBandMode.TEN_BAND,
    val eqGainsDb: List<Float> = List(10) { 0f },
    val protectionConfig: ProtectionConfig = ProtectionConfig(),
    val smartBassAdaptation: Boolean = true,
    val smartVocalClarity: Boolean = true,
    val cinemaMode: Boolean = false,
    val nightMode: Boolean = false,
    val groundShakerMode: Boolean = false,
    val selectedCenterHz: Float = 70f,
    val safeHighPassHz: Float = deviceType.recommendedHighPassHz,
    val lastUsedTimestamp: Long = System.currentTimeMillis()
)
