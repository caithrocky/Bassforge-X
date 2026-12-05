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
        description = "Rich, deep and smooth bass with strong low-end presence, controlled extension, and clear vocals.",
        shelfFreqHz = 82f,
        maxShelfGainDb = 8.5f,
        subHarmonicDrive = 0.42f,
        punchFreqHz = 105f,
        maxPunchGainDb = 2.0f,
        mudCutDb = -2.2f,
        defaultHighPassFloorHz = 42f,
        vocalClarityBoostDb = 1.8f
    ),
    ULTRA_DEEP(
        displayName = "Ultra Deep",
        tagLine = "SUB-BASS • CONTROLLED HARMONICS",
        description = "Emphasizes the lowest safe frequencies your speaker can reproduce using controlled sub-bass synthesis.",
        shelfFreqHz = 68f,
        maxShelfGainDb = 10.5f,
        subHarmonicDrive = 0.65f,
        punchFreqHz = 85f,
        maxPunchGainDb = 1.5f,
        mudCutDb = -2.8f,
        defaultHighPassFloorHz = 36f,
        vocalClarityBoostDb = 2.2f
    ),
    PUNCH_BASS(
        displayName = "Punch Bass",
        tagLine = "TRANSIENT • KICK & PERCUSSION",
        description = "Tight, fast attack targeting kick drums, bass guitar pluck, and rhythmic percussion snap.",
        shelfFreqHz = 95f,
        maxShelfGainDb = 5.5f,
        subHarmonicDrive = 0.28f,
        punchFreqHz = 112f,
        maxPunchGainDb = 5.8f,
        mudCutDb = -2.5f,
        defaultHighPassFloorHz = 48f,
        vocalClarityBoostDb = 1.6f
    ),
    SOFT_BASS(
        displayName = "Soft Bass",
        tagLine = "WARM • ROUNDED LOW END",
        description = "Warm, fatigue-free low-frequency cushion ideal for late-night listening and acoustic warmth.",
        shelfFreqHz = 100f,
        maxShelfGainDb = 6.0f,
        subHarmonicDrive = 0.20f,
        punchFreqHz = 92f,
        maxPunchGainDb = 1.0f,
        mudCutDb = -1.0f,
        defaultHighPassFloorHz = 45f,
        vocalClarityBoostDb = 0.8f
    ),
    CINEMA_BASS(
        displayName = "Cinema Bass",
        tagLine = "LFE • THEATRE IMMERSION",
        description = "Expansive low-frequency rumble with preserved dialogue intelligibility for films and soundtracks.",
        shelfFreqHz = 74f,
        maxShelfGainDb = 9.0f,
        subHarmonicDrive = 0.50f,
        punchFreqHz = 90f,
        maxPunchGainDb = 3.0f,
        mudCutDb = -2.4f,
        defaultHighPassFloorHz = 38f,
        vocalClarityBoostDb = 2.8f
    ),
    CLUB_BASS(
        displayName = "Club Bass",
        tagLine = "HIGH ENERGY • EDM & DANCE",
        description = "Energetic club-tuned low end with crisp transient punch and forward midrange excitement.",
        shelfFreqHz = 86f,
        maxShelfGainDb = 8.8f,
        subHarmonicDrive = 0.52f,
        punchFreqHz = 118f,
        maxPunchGainDb = 4.6f,
        mudCutDb = -3.0f,
        defaultHighPassFloorHz = 44f,
        vocalClarityBoostDb = 2.4f
    ),
    BALANCED_BASS(
        displayName = "Balanced Bass",
        tagLine = "REFERENCE • NATURAL VOCALS",
        description = "Full, articulate bass weight calibrated to keep studio vocal tone and instrument separation neutral.",
        shelfFreqHz = 80f,
        maxShelfGainDb = 4.8f,
        subHarmonicDrive = 0.18f,
        punchFreqHz = 100f,
        maxPunchGainDb = 1.5f,
        mudCutDb = -1.2f,
        defaultHighPassFloorHz = 40f,
        vocalClarityBoostDb = 1.2f
    ),
    CUSTOM_BASS(
        displayName = "Custom Bass",
        tagLine = "USER TUNED • PARAMETRIC",
        description = "Custom user-defined sub-bass shelf, punch frequency, harmonic drive, and subsonic cutoff.",
        shelfFreqHz = 80f,
        maxShelfGainDb = 8.0f,
        subHarmonicDrive = 0.35f,
        punchFreqHz = 105f,
        maxPunchGainDb = 3.0f,
        mudCutDb = -2.0f,
        defaultHighPassFloorHz = 45f,
        vocalClarityBoostDb = 1.5f
    )
}

data class CustomBassParams(
    val shelfFreqHz: Float = 80f,
    val shelfGainDb: Float = 7.5f,
    val punchFreqHz: Float = 105f,
    val punchGainDb: Float = 2.5f,
    val harmonicDrive: Float = 0.38f,
    val highPassCutoffHz: Float = 45f,
    val mudCutDb: Float = -2.0f
)

data class BassEngineState(
    val isEnabled: Boolean = true,
    val activeProfile: BassProfile = BassProfile.DEEP_BASS,
    val intensityPercent: Int = 65,
    val customParams: CustomBassParams = CustomBassParams(),
    val smartBassAdaptation: Boolean = true,
    val smartVocalClarity: Boolean = true,
    val cinemaMode: Boolean = false,
    val nightMode: Boolean = false,
    val safeHighPassHz: Float = 45f,
    val dynamicBassScale: Float = 1.0f
)
