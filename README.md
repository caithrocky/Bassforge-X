# BASSFORGE X

**BASSFORGE X** is a 100% offline-first, native Android (Kotlin + Jetpack Compose + Material 3) bass enhancement, speaker protection, and Bluetooth audio processing system.

## Core Modules & Architecture

- **`dsp/BiquadFilter.kt`**: 64-bit floating-point Direct Form II Transposed IIR filters (Subsonic Butterworth High-Pass, Low-Shelf, Parametric Peaking, Low-Pass) with sample-rate awareness and exact transfer function plotting.
- **`dsp/BassDSPProcessor.kt`**: 8 acoustic bass profiles (*Deep Bass [Default]*, *Ultra Deep*, *Punch Bass*, *Soft Bass*, *Cinema Bass*, *Club Bass*, *Balanced Bass*, *Custom Bass*), psychoacoustic harmonic sub-bass synthesis, Smart Bass Adaptation, Smart Vocal Clarity, Cinema Mode, and Night Mode.
- **`dsp/EqualizerProcessor.kt`**: 5-band, 10-band, and 20-band graphic equalizer (**OFF by default**), 11 presets, and low-frequency Conflict Guard preventing double-stacking with the Bass Engine.
- **`dsp/SpeakerProtectionEngine.kt`**: DC offset blocker, low-frequency bass energy manager, soft-knee RMS compressor, fast peak limiter, soft-clipping guard, overload detection, and gradual gain recovery.
- **`dsp/VolumeEnhancementEngine.kt`**: Normal trim, internal enhanced loudness gain, Fletcher-Munson dynamic loudness, and auto-level balancing—clearly separated from Android system `STREAM_MUSIC` volume.
- **`dsp/BassCalibrationToneGenerator.kt`**: Generates pure calibrated low-frequency test tones (`30Hz–120Hz`) and logarithmic sweeps (`28Hz–130Hz`) through the protection engine to determine your speaker's safe subsonic cutoff.
- **`media/OfflineMusicPlayer.kt`**: Native `MediaExtractor` + `MediaCodec` -> raw PCM -> BASSFORGE X DSP pipeline -> `AudioTrack`, supporting local audio files and folders via Android's zero-permission Storage Access Framework (SAF).
- **`media/BassMediaSessionManager.kt` & `BassForgeNotificationListenerService.kt`**: Discovers active external music apps (Spotify, YouTube Music, VLC, Poweramp, etc.) and provides transport controls.
- **`audio/AudioCompatibilityManager.kt`**: Real-time hardware & OS compatibility probe (`AudioEffect.queryEffects()`), honestly distinguishing Internal 64-bit PCM DSP from global session `0` HAL restrictions on Android OEMs (e.g., Tecno Pop 9).
- **`audio/BluetoothManager.kt` & `AudioRoutingManager.kt`**: `AudioDeviceCallback` + Android 12+ permission-safe Bluetooth A2DP monitoring with automatic per-speaker profile restoration (e.g., `C15` Bluetooth speaker vs `Phone Speaker`).
- **`data/db/BassForgeDatabase.kt` & `SpeakerProfileManager.kt`**: Offline Room + DataStore persistence for speaker profiles, local audio library, playlists, and preferences.

## Testing & Verification

Run the JVM unit and Robolectric Compose UI integration test suite:

```bash
gradle :app:testDebugUnitTest
```

Build an installable debug or release APK:

```bash
gradle :app:assembleDebug
```

### Physical Device Validation Checklist (Tecno Pop 9 + C15 Bluetooth Speaker)
1. Install the generated APK and launch **BASSFORGE X** offline.
2. Verify **Deep Bass** is active by default and **Equalizer** starts **OFF**.
3. Grant **Bluetooth** permission in **Settings** and connect the **C15** speaker; verify **Devices** detects `C15` and loads/restores its profile.
4. Import local `.mp3`/`.flac`/`.wav` tracks in **Player** and confirm live spectrum + waveform + bass profile switching measurably alter the audio and **Speaker Protection** guards extreme gain without clipping.
5. Check **Settings -> Real-Time Compatibility Report** to inspect device HAL `AudioEffect` support and external session behavior.
