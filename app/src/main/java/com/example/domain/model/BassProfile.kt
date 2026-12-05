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
        tagLine = "DEFAULT • SUBWOOFER EXTENSION",
        description = "Rich, deep and smooth bass with heavy low-end weight, controlled sub-extension, and clear vocals.",
        shelfFreqHz = 88f,
        maxShelfGainDb = 13.5f,
        subHarmonicDrive = 0.68f,
        punchFreqHz = 100f,
        maxPunchGainDb = 4.2f,
        mudCutDb = -2.2f,
        defaultHighPassFloorHz = 32f,
        vocalClarityBoostDb = 2.2f
    ),
    ULTRA_DEEP(
        displayName = "Ultra Deep",
        tagLine = "SUB-BASS • HEAVY HARMONICS",
        description = "Maximum safe sub-bass rumble and deep harmonic synthesis for floor-shaking low end.",
        shelfFreqHz = 74f,
        maxShelfGainDb = 15.0f,
        subHarmonicDrive = 0.85f,
        punchFreqHz = 85f,
        maxPunchGainDb = 3.2f,
        mudCutDb = -2.6f,
        defaultHighPassFloorHz = 26f,
        vocalClarityBoostDb = 2.5f
    ),
    PUNCH_BASS(
        displayName = "Punch Bass",
        tagLine = "TRANSIENT • KICK & PERCUSSION",
        description = "Tight, fast high-impact slam targeting kick drums, bass guitar pluck, and percussion.",
        shelfFreqHz = 96f,
        maxShelfGainDb = 10.5f,
        subHarmonicDrive = 0.48f,
        punchFreqHz = 112f,
        maxPunchGainDb = 7.8f,
        mudCutDb = -2.5f,
        defaultHighPassFloorHz = 36f,
        vocalClarityBoostDb = 2.0f
    ),
    SOFT_BASS(
        displayName = "Soft Bass",
        tagLine = "WARM • ROUNDED LOW END",
        description = "Warm, fatigue-free low-frequency cushion ideal for late-night listening and acoustic warmth.",
        shelfFreqHz = 102f,
        maxShelfGainDb = 10.0f,
        subHarmonicDrive = 0.36f,
        punchFreqHz = 92f,
        maxPunchGainDb = 2.4f,
        mudCutDb = -1.0f,
        defaultHighPassFloorHz = 35f,
        vocalClarityBoostDb = 1.2f
    ),
    CINEMA_BASS(
        displayName = "Cinema Bass",
        tagLine = "LFE • THEATRE IMMERSION",
        description = "Expansive low-frequency LFE rumble with crisp dialogue intelligibility for films and scores.",
        shelfFreqHz = 78f,
        maxShelfGainDb = 14.0f,
        subHarmonicDrive = 0.72f,
        punchFreqHz = 90f,
        maxPunchGainDb = 4.5f,
        mudCutDb = -2.4f,
        defaultHighPassFloorHz = 28f,
        vocalClarityBoostDb = 3.2f
    ),
    CLUB_BASS(
        displayName = "Club Bass",
        tagLine = "HIGH ENERGY • EDM & DANCE",
        description = "Chest-thumping club low end with hard kick transient punch and forward presence.",
        shelfFreqHz = 90f,
        maxShelfGainDb = 13.8f,
        subHarmonicDrive = 0.74f,
        punchFreqHz = 116f,
        maxPunchGainDb = 6.5f,
        mudCutDb = -2.8f,
        defaultHighPassFloorHz = 34f,
        vocalClarityBoostDb = 2.8f
    ),
    BALANCED_BASS(
        displayName = "Balanced Bass",
        tagLine = "REFERENCE • NATURAL VOCALS",
        description = "Full, articulate bass weight calibrated to keep studio vocal tone and instrument separation clean.",
        shelfFreqHz = 84f,
        maxShelfGainDb = 8.5f,
        subHarmonicDrive = 0.30f,
        punchFreqHz = 100f,
        maxPunchGainDb = 2.8f,
        mudCutDb = -1.2f,
        defaultHighPassFloorHz = 32f,
        vocalClarityBoostDb = 1.6f
    ),
    CUSTOM_BASS(
        displayName = "Custom Bass",
        tagLine = "USER TUNED • PARAMETRIC",
        description = "Custom user-defined sub-bass shelf, punch frequency, harmonic drive, and subsonic cutoff.",
        shelfFreqHz = 84f,
        maxShelfGainDb = 14.0f,
        subHarmonicDrive = 0.60f,
        punchFreqHz = 105f,
        maxPunchGainDb = 5.0f,
        mudCutDb = -2.0f,
        defaultHighPassFloorHz = 34f,
        vocalClarityBoostDb = 2.0f
    )
}

data class CustomBassParams(
    val shelfFreqHz: Float = 84f,
    val shelfGainDb: Float = 11.5f,
    val punchFreqHz: Float = 105f,
    val punchGainDb: Float = 4.0f,
    val harmonicDrive: Float = 0.58f,
    val highPassCutoffHz: Float = 34f,
    val mudCutDb: Float = -2.0f
)

data class BassEngineState(
    val isEnabled: Boolean = true,
    val activeProfile: BassProfile = BassProfile.DEEP_BASS,
    val intensityPercent: Int = 75,
    val customParams: CustomBassParams = CustomBassParams(),
    val smartBassAdaptation: Boolean = true,
    val smartVocalClarity: Boolean = true,
    val cinemaMode: Boolean = false,
    val nightMode: Boolean = false,
    val safeHighPassHz: Float = 34f,
    val dynamicBassScale: Float = 1.0f
)
