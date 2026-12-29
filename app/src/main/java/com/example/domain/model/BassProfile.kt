package com.example.domain.model

enum class BassProfile(
    val displayName: String,
    val tagLine: String,
    val description: String,
    val shelfFreqHz: Float,
    val maxShelfGainDb: Float,
    val subHarmonicDrive: Float,
    val punchFreqHz: Float,
    val maxPunchGainDb: Float,
    val mudCutDb: Float,
    val defaultHighPassFloorHz: Float,
    val vocalClarityBoostDb: Float
) {
    DEEP_BASS(
        displayName = "Deep Bass",
        tagLine = "DEFAULT • SUBWOOFER PRO ENGINE",
        description = "Ultra-rich, deep subwoofer slam with 3D spatial separation, heavy sub-extension, and clear vocals.",
        shelfFreqHz = 48f,
        maxShelfGainDb = 28.0f,
        subHarmonicDrive = 1.0f,
        punchFreqHz = 64f,
        maxPunchGainDb = 8.4f,
        mudCutDb = -2.8f,
        defaultHighPassFloorHz = 20f,
        vocalClarityBoostDb = 1.05f
    ),
    ULTRA_DEEP(
        displayName = "Ultra Deep",
        tagLine = "SUB-BASS • HEAVY HARMONICS",
        description = "Maximum sub-bass rumble and deep harmonic synthesis for floor-shaking low end.",
        shelfFreqHz = 48f,
        maxShelfGainDb = 25.5f,
        subHarmonicDrive = 0.96f,
        punchFreqHz = 68f,
        maxPunchGainDb = 8.2f,
        mudCutDb = -2.4f,
        defaultHighPassFloorHz = 18f,
        vocalClarityBoostDb = 1.0f
    ),
    PUNCH_BASS(
        displayName = "Punch Bass",
        tagLine = "TRANSIENT • KICK & PERCUSSION",
        description = "Tight, fast high-impact slam targeting kick drums, bass guitar pluck, and percussion.",
        shelfFreqHz = 100f,
        maxShelfGainDb = 16.5f,
        subHarmonicDrive = 0.65f,
        punchFreqHz = 110f,
        maxPunchGainDb = 10.5f,
        mudCutDb = -1.9f,
        defaultHighPassFloorHz = 32f,
        vocalClarityBoostDb = 0.9f
    ),
    SOFT_BASS(
        displayName = "Soft Bass",
        tagLine = "WARM • ROUNDED LOW END",
        description = "Warm, fatigue-free low-frequency cushion ideal for late-night listening and acoustic warmth.",
        shelfFreqHz = 104f,
        maxShelfGainDb = 15.0f,
        subHarmonicDrive = 0.52f,
        punchFreqHz = 92f,
        maxPunchGainDb = 4.6f,
        mudCutDb = -1.0f,
        defaultHighPassFloorHz = 32f,
        vocalClarityBoostDb = 0.5f
    ),
    CINEMA_BASS(
        displayName = "Cinema Bass",
        tagLine = "LFE • THEATRE IMMERSION",
        description = "Expansive low-frequency LFE rumble with crisp dialogue intelligibility for films and scores.",
        shelfFreqHz = 86f,
        maxShelfGainDb = 20.5f,
        subHarmonicDrive = 0.86f,
        punchFreqHz = 92f,
        maxPunchGainDb = 7.5f,
        mudCutDb = -1.8f,
        defaultHighPassFloorHz = 25f,
        vocalClarityBoostDb = 1.4f
    ),
    CLUB_BASS(
        displayName = "Club Bass",
        tagLine = "HIGH ENERGY • EDM & DANCE",
        description = "Chest-thumping club low end with hard kick transient punch and forward presence.",
        shelfFreqHz = 96f,
        maxShelfGainDb = 20.0f,
        subHarmonicDrive = 0.88f,
        punchFreqHz = 112f,
        maxPunchGainDb = 9.5f,
        mudCutDb = -2.0f,
        defaultHighPassFloorHz = 30f,
        vocalClarityBoostDb = 1.0f
    ),
    BALANCED_BASS(
        displayName = "Balanced Bass",
        tagLine = "REFERENCE • NATURAL VOCALS",
        description = "Full, articulate bass weight calibrated to keep studio vocal tone and instrument separation clean.",
        shelfFreqHz = 90f,
        maxShelfGainDb = 13.5f,
        subHarmonicDrive = 0.44f,
        punchFreqHz = 98f,
        maxPunchGainDb = 4.5f,
        mudCutDb = -1.2f,
        defaultHighPassFloorHz = 30f,
        vocalClarityBoostDb = 0.7f
    ),
    CUSTOM_BASS(
        displayName = "Custom Bass",
        tagLine = "USER TUNED • PARAMETRIC",
        description = "Custom user-defined sub-bass shelf, punch frequency, harmonic drive, and subsonic cutoff.",
        shelfFreqHz = 90f,
        maxShelfGainDb = 22.0f,
        subHarmonicDrive = 0.78f,
        punchFreqHz = 102f,
        maxPunchGainDb = 7.5f,
        mudCutDb = -1.8f,
        defaultHighPassFloorHz = 30f,
        vocalClarityBoostDb = 0.9f
    )
}

enum class BassFrequencyBand(
    val label: String,
    val centerHz: Float
) {
    SUB_DEEP_BASS("Sub-Deep Bass", 40f),
    DEEP_BASS("Deep Bass", 70f),
    LOW_BASS("Low Bass", 100f),
    MID_BASS("Mid Bass", 150f),
    UPPER_BASS("Upper Bass", 220f),
    LOW_MID("Low-Mid", 300f),
    MID_RANGE("Mid Range", 500f),
    UPPER_MID("Upper Mid", 1000f),
    HIGH("High", 4000f);

    companion object {
        fun closestTo(hz: Float): BassFrequencyBand {
            return entries.minByOrNull { kotlin.math.abs(it.centerHz - hz) } ?: DEEP_BASS
        }
    }
}

data class CustomBassParams(
    val shelfFreqHz: Float = 88f,
    val shelfGainDb: Float = 15.0f,
    val punchFreqHz: Float = 105f,
    val punchGainDb: Float = 5.5f,
    val harmonicDrive: Float = 0.72f,
    val highPassCutoffHz: Float = 30f,
    val mudCutDb: Float = -2.0f
)

data class BassEngineState(
    val isEnabled: Boolean = true,
    val activeProfile: BassProfile = BassProfile.DEEP_BASS,
    val intensityPercent: Int = 90,
    val centerHz: Float = 55f,
    val customParams: CustomBassParams = CustomBassParams(),
    val smartBassAdaptation: Boolean = true,
    val smartVocalClarity: Boolean = true,
    val cinemaMode: Boolean = false,
    val nightMode: Boolean = false,
    val groundShakerMode: Boolean = false,
    val wooferCoreEnabled: Boolean = true,
    val wooferProjectionPercent: Int = 85,
    val safeHighPassHz: Float = 22f,
    val dynamicBassScale: Float = 1.0f
)
