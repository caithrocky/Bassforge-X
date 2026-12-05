package com.example.domain.model

enum class OutputDeviceType(val displayName: String, val recommendedHighPassHz: Float, val maxSafeBassGainDb: Float) {
    BLUETOOTH_SPEAKER("Bluetooth Speaker", 52f, 9.5f),
    BLUETOOTH_HEADPHONES("Bluetooth Headphones", 28f, 11.0f),
    WIRED_HEADPHONES("Wired Headphones", 24f, 11.5f),
    USB_AUDIO("USB DAC / Audio", 22f, 12.0f),
    PHONE_SPEAKER("Phone Speaker", 105f, 4.5f),
    UNKNOWN("Audio Output", 55f, 8.0f)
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
    val bassIntensityPercent: Int = 65,
    val enhancedGainDb: Float = 2.0f,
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
    val safeHighPassHz: Float = deviceType.recommendedHighPassHz,
    val lastUsedTimestamp: Long = System.currentTimeMillis()
)
