package com.example.domain.model

data class EffectCapabilityItem(
    val name: String,
    val uuid: String,
    val implementor: String,
    val isAvailable: Boolean,
    val attachedToSession: Boolean,
    val notes: String
)

data class AudioCompatibilityReport(
    val deviceManufacturer: String = "",
    val deviceModel: String = "",
    val androidVersion: String = "",
    val apiLevel: Int = 0,
    val processingMode: AudioProcessingMode = AudioProcessingMode.GLOBAL_MIX_EFFECT,
    val bassBoostSupported: Boolean = false,
    val equalizerSupported: Boolean = false,
    val equalizerBandCount: Int = 0,
    val loudnessEnhancerSupported: Boolean = false,
    val dynamicsProcessingSupported: Boolean = false,
    val visualizerSupported: Boolean = false,
    val virtualizerSupported: Boolean = false,
    val globalMixAttachable: Boolean = false,
    val effects: List<EffectCapabilityItem> = emptyList(),
    val summaryNote: String = ""
)
