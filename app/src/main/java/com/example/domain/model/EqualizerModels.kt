package com.example.domain.model

enum class EqBandMode(val bandCount: Int, val label: String, val frequenciesHz: List<Float>) {
    FIVE_BAND(
        bandCount = 5,
        label = "5-Band",
        frequenciesHz = listOf(60f, 230f, 910f, 3600f, 14000f)
    ),
    TEN_BAND(
        bandCount = 10,
        label = "10-Band",
        frequenciesHz = listOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
    ),
    TWENTY_BAND(
        bandCount = 20,
        label = "20-Band",
        frequenciesHz = listOf(
            25f, 32f, 40f, 50f, 63f, 80f, 100f, 125f, 160f, 200f,
            315f, 500f, 800f, 1250f, 2000f, 3150f, 5000f, 8000f, 12500f, 16000f
        )
    )
}

enum class EqPreset(val displayName: String) {
    FLAT("Flat"),
    ROCK("Rock"),
    POP("Pop"),
    HIP_HOP("Hip-Hop"),
    EDM("EDM"),
    JAZZ("Jazz"),
    CLASSICAL("Classical"),
    ACOUSTIC("Acoustic"),
    VOCAL("Vocal"),
    ELECTRONIC("Electronic"),
    CUSTOM("Custom");

    fun gainsForMode(mode: EqBandMode): List<Float> {
        val tenBandCurve = when (this) {
            FLAT -> listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)
            ROCK -> listOf(3.5f, 2.5f, 1.0f, -1.0f, -0.5f, 1.2f, 2.5f, 3.5f, 4.0f, 3.0f)
            POP -> listOf(-1.0f, 1.5f, 3.0f, 2.0f, 0.5f, -0.5f, 1.0f, 2.5f, 2.5f, 1.5f)
            HIP_HOP -> listOf(4.5f, 4.0f, 2.0f, 0.5f, -1.0f, -0.5f, 1.5f, 2.5f, 2.0f, 2.0f)
            EDM -> listOf(5.0f, 4.5f, 2.5f, -1.5f, -1.0f, 0.5f, 2.0f, 3.5f, 4.5f, 4.0f)
            JAZZ -> listOf(2.5f, 1.5f, 1.0f, 1.5f, -1.0f, -1.0f, 0.5f, 1.8f, 2.5f, 3.0f)
            CLASSICAL -> listOf(3.0f, 2.0f, 0.5f, 0.0f, -0.5f, -0.5f, 0.5f, 2.0f, 3.0f, 3.5f)
            ACOUSTIC -> listOf(2.0f, 2.5f, 1.5f, 0.5f, 1.0f, 1.5f, 2.5f, 3.0f, 2.5f, 1.5f)
            VOCAL -> listOf(-2.0f, -1.5f, -1.0f, 0.5f, 2.5f, 4.0f, 3.5f, 2.0f, 1.0f, 0.5f)
            ELECTRONIC -> listOf(4.2f, 3.8f, 1.8f, -1.0f, -0.8f, 1.0f, 2.2f, 3.5f, 4.2f, 4.5f)
            CUSTOM -> listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)
        }
        return when (mode) {
            EqBandMode.TEN_BAND -> tenBandCurve
            EqBandMode.FIVE_BAND -> listOf(
                (tenBandCurve[0] + tenBandCurve[1]) * 0.5f,
                tenBandCurve[3],
                tenBandCurve[5],
                tenBandCurve[7],
                (tenBandCurve[8] + tenBandCurve[9]) * 0.5f
            )
            EqBandMode.TWENTY_BAND -> mode.frequenciesHz.map { freq ->
                interpolateCurve(freq, EqBandMode.TEN_BAND.frequenciesHz, tenBandCurve)
            }
        }
    }

    private fun interpolateCurve(targetFreq: Float, refFreqs: List<Float>, refGains: List<Float>): Float {
        if (targetFreq <= refFreqs.first()) return refGains.first()
        if (targetFreq >= refFreqs.last()) return refGains.last()
        for (i in 0 until refFreqs.lastIndex) {
            val f0 = refFreqs[i]
            val f1 = refFreqs[i + 1]
            if (targetFreq in f0..f1) {
                val t = (kotlin.math.ln(targetFreq) - kotlin.math.ln(f0)) /
                    (kotlin.math.ln(f1) - kotlin.math.ln(f0))
                return refGains[i] + (refGains[i + 1] - refGains[i]) * t
            }
        }
        return 0f
    }
}

data class EqualizerState(
    val isEnabled: Boolean = false, // Strictly OFF by default
    val bandMode: EqBandMode = EqBandMode.TEN_BAND,
    val activePreset: EqPreset = EqPreset.FLAT,
    val bandGainsDb: List<Float> = List(10) { 0f },
    val conflictGuardActive: Boolean = false,
    val conflictCompensationDb: Float = 0f,
    val hardwareBandCount: Int = 5,
    val usingSoftwareDspCascade: Boolean = true
)
