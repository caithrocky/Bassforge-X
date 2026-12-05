package com.example.domain.model

data class ProtectionConfig(
    val limiterEnabled: Boolean = true,
    val limiterCeilingDb: Float = -0.4f,       // -3.0f to -0.2f dBFS
    val compressionRatio: Float = 2.4f,        // 1.5f to 8.0f
    val bassEnergyLimitRatio: Float = 0.85f,   // 0.4f to 0.95f
    val dcOffsetFilterEnabled: Boolean = true,
    val autoGainRecovery: Boolean = true,
    val overloadWarningEnabled: Boolean = true
)

data class ProtectionTelemetry(
    val inputPeakDb: Float = -60f,
    val outputPeakDb: Float = -60f,
    val gainReductionDb: Float = 0f,
    val bassEnergyLoad: Float = 0f,
    val isLimiting: Boolean = false,
    val isClipWarning: Boolean = false,
    val clipEventCount: Int = 0,
    val dcOffsetRemoved: Float = 0f,
    val protectionStatusText: String = "Nominal • Headroom Clear"
)

data class VolumeEngineState(
    val normalGainPercent: Int = 100,         // 0..100% digital trim
    val enhancedGainDb: Float = 5.0f,         // 0.0..24.0 dB Volume Enhancer boost
    val volumeBoosterPercent: Int = 100,      // 0..200% (100% = system max, 101..200% = active Volume + Bass Booster)
    val dynamicLoudnessEnabled: Boolean = true,
    val autoLevelBalanceEnabled: Boolean = true,
    val compressionAmount: Float = 0.42f,     // 0.0..1.0
    val systemVolumeCurrent: Int = 0,
    val systemVolumeMax: Int = 15,
    val effectiveOutputHeadroomDb: Float = 0f
)
