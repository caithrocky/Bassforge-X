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
        description = "Rich, deep and smooth bass with heavy low-end weight, controlled sub-extension, and balanced vocals.",
        shelfFreqHz = 92f,
        maxShelfGainDb = 16.0f,
        subHarmonicDrive = 0.72f,
        punchFreqHz = 98f,
        maxPunchGainDb = 5.0f,
        mudCutDb = -1.6f,
        defaultHighPassFloorHz = 30f,
        vocalClarityBoostDb = 1.0f
    ),
    ULTRA_DEEP(
        displayName = "Ultra Deep",
        tagLine = "SUB-BASS • HEAVY HARMONICS",
        description = "Maximum safe sub-bass rumble and deep harmonic synthesis for floor-shaking low end.",
        shelfFreqHz = 82f,
        maxShelfGainDb = 18.0f,
        subHarmonicDrive = 0.90f,
        punchFreqHz = 86f,
        maxPunchGainDb = 4.2f,
        mudCutDb = -1.8f,
        defaultHighPassFloorHz = 25f,
        vocalClarityBoostDb = 1.1f
    ),
    PUNCH_BASS(
        displayName = "Punch Bass",
        tagLine = "TRANSIENT • KICK & PERCUSSION",
        description = "Tight, fast high-impact slam targeting kick drums, bass guitar pluck, and percussion.",
        shelfFreqHz = 98f,
        maxShelfGainDb = 13.0f,
        subHarmonicDrive = 0.55f,
        punchFreqHz = 110f,
        maxPunchGainDb = 8.2f,
        mudCutDb = -1.8f,
        defaultHighPassFloorHz = 34f,
        vocalClarityBoostDb = 1.0f
    ),
    SOFT_BASS(
        displayName = "Soft Bass",
        tagLine = "WARM • ROUNDED LOW END",
        description = "Warm, fatigue-free low-frequency cushion ideal for late-night listening and acoustic warmth.",
        shelfFreqHz = 104f,
        maxShelfGainDb = 12.5f,
        subHarmonicDrive = 0.42f,
        punchFreqHz = 90f,
        maxPunchGainDb = 3.2f,
        mudCutDb = -0.8f,
        defaultHighPassFloorHz = 34f,
        vocalClarityBoostDb = 0.5f
    ),
    CINEMA_BASS(
        displayName = "Cinema Bass",
        tagLine = "LFE • THEATRE IMMERSION",
        description = "Expansive low-frequency LFE rumble with crisp dialogue intelligibility for films and scores.",
        shelfFreqHz = 84f,
        maxShelfGainDb = 16.8f,
        subHarmonicDrive = 0.78f,
        punchFreqHz = 90f,
        maxPunchGainDb = 5.2f,
        mudCutDb = -1.6f,
        defaultHighPassFloorHz = 27f,
        vocalClarityBoostDb = 1.6f
    ),
    CLUB_BASS(
        displayName = "Club Bass",
        tagLine = "HIGH ENERGY • EDM & DANCE",
        description = "Chest-thumping club low end with hard kick transient punch and forward presence.",
        shelfFreqHz = 94f,
        maxShelfGainDb = 16.5f,
        subHarmonicDrive = 0.80f,
        punchFreqHz = 114f,
        maxPunchGainDb = 7.2f,
        mudCutDb = -1.9f,
        defaultHighPassFloorHz = 32f,
        vocalClarityBoostDb = 1.2f
    ),
    BALANCED_BASS(
        displayName = "Balanced Bass",
        tagLine = "REFERENCE • NATURAL VOCALS",
        description = "Full, articulate bass weight calibrated to keep studio vocal tone and instrument separation clean.",
        shelfFreqHz = 88f,
        maxShelfGainDb = 11.0f,
        subHarmonicDrive = 0.36f,
        punchFreqHz = 98f,
        maxPunchGainDb = 3.5f,
        mudCutDb = -1.0f,
        defaultHighPassFloorHz = 32f,
        vocalClarityBoostDb = 0.8f
    ),
    CUSTOM_BASS(
        displayName = "Custom Bass",
        tagLine = "USER TUNED • PARAMETRIC",
        description = "Custom user-defined sub-bass shelf, punch frequency, harmonic drive, and subsonic cutoff.",
        shelfFreqHz = 88f,
        maxShelfGainDb = 16.5f,
        subHarmonicDrive = 0.65f,
        punchFreqHz = 102f,
        maxPunchGainDb = 5.5f,
        mudCutDb = -1.5f,
        defaultHighPassFloorHz = 32f,
        vocalClarityBoostDb = 1.0f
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
