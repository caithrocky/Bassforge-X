package com.example.domain.model

enum class VisualizerSource(val label: String) {
    SYSTEM_VISUALIZER("LIVE SPECTRUM"),
    IDLE("IDLE • NO SIGNAL")
}

data class VisualizerFrame(
    val spectrumBands: List<Float> = List(24) { 0f },
    val waveform: List<Float> = List(64) { 0f },
    val bassLevel: Float = 0f,
    val midLevel: Float = 0f,
    val trebleLevel: Float = 0f,
    val outputLevelDb: Float = -60f,
    val isSignalActive: Boolean = false,
    val source: VisualizerSource = VisualizerSource.IDLE
)
