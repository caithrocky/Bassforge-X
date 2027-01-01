package com.example.domain.model

enum class OutputDeviceType(val displayName: String, val recommendedHighPassHz: Float, val maxSafeBassGainDb: Float) {
    BLUETOOTH_SPEAKER("Bluetooth Speaker", 22f, 26.0f),
    BLUETOOTH_HEADPHONES("Bluetooth Headphones", 18f, 24.5f),
    WIRED_HEADPHONES("Wired Headphones", 18f, 24.5f),
    USB_AUDIO("USB DAC / Audio", 18f, 25.0f),
    PHONE_SPEAKER("Phone Speaker", 28f, 23.0f),
    UNKNOWN("Audio Output", 28f, 20.0f)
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
    val bassIntensityPercent: Int = 90,
    val enhancedGainDb: Float = 6.0f,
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
    val wooferCoreEnabled: Boolean = true,
    val wooferProjectionPercent: Int = 85,
    val selectedCenterHz: Float = 55f,
    val safeHighPassHz: Float = deviceType.recommendedHighPassHz,
    val audioSplitEnabled: Boolean = false,
    val lastUsedTimestamp: Long = System.currentTimeMillis()
)
