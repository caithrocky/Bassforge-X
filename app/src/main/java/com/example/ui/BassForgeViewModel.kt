package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BassForgeApplication
import com.example.data.AppSettings
import com.example.data.db.LocalTrackEntity
import com.example.data.db.PlaylistEntity
import com.example.domain.model.AudioDeviceSnapshot
import com.example.domain.model.BassProfile
import com.example.domain.model.CustomBassParams
import com.example.domain.model.EqBandMode
import com.example.domain.model.EqPreset
import com.example.domain.model.LocalTrack
import com.example.domain.model.PlaylistItem
import com.example.domain.model.ProtectionConfig
import com.example.domain.model.SpeakerProfile
import com.example.media.LibraryScanState
import com.example.media.LocalAudioScanner
import com.example.service.BassForgeAudioService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class BassForgeViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as BassForgeApplication).container
    private val musicDao = container.database.musicLibraryDao()

    val bassState = container.bassDspProcessor.state
    val eqState = container.equalizerProcessor.state
    val volumeState = container.volumeEnhancementEngine.state
    val protectionConfig = container.speakerProtectionEngine.config
    val protectionTelemetry = container.speakerProtectionEngine.telemetry
    val calibrationState = container.calibrationToneGenerator.state

    val bluetoothState = container.bluetoothManager.state
    val connectedDevices = container.audioRoutingManager.connectedDevices
    val activeDevice = container.audioRoutingManager.activeDevice
    val compatibilityReport = container.audioCompatibilityManager.report
    val visualizerFrame = container.audioVisualizer.frame
    val externalMediaState = container.mediaSessionManager.state
    val internalPlayerState = container.offlineMusicPlayer.state
    val activeSpeakerProfile = container.speakerProfileManager.activeProfile

    val savedProfiles: StateFlow<List<SpeakerProfile>> = container.speakerProfileManager.allProfiles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val appSettings: StateFlow<AppSettings> = container.settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    val localTracks: StateFlow<List<LocalTrack>> = musicDao.observeAllTracks()
        .map { entities ->
            entities.map {
                LocalTrack(
                    uriString = it.uriString,
                    title = it.title,
                    artist = it.artist,
                    album = it.album,
                    durationMs = it.durationMs,
                    mimeType = it.mimeType,
                    dateAdded = it.dateAdded
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playlists: StateFlow<List<PlaylistItem>> = musicDao.observeAllPlaylists()
        .map { list ->
            list.map { entity ->
                PlaylistItem(
                    id = entity.id,
                    name = entity.name,
                    trackUris = if (entity.trackUrisJoined.isBlank()) emptyList() else entity.trackUrisJoined.split("|"),
                    createdAt = entity.createdAt
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _libraryScanState = MutableStateFlow(
        LibraryScanState(hasAudioPermission = LocalAudioScanner.hasAudioPermission(application))
    )
    val libraryScanState: StateFlow<LibraryScanState> = _libraryScanState.asStateFlow()

    var hasAutoPromptedAudioPermission: Boolean = false

    init {
        if (LocalAudioScanner.hasAudioPermission(application)) {
            scanDeviceAudioLibrary()
        }
    }

    fun scanDeviceAudioLibrary() {
        val app = getApplication<BassForgeApplication>()
        val hasPerm = LocalAudioScanner.hasAudioPermission(app)
        _libraryScanState.value = _libraryScanState.value.copy(
            isScanning = true,
            hasAudioPermission = hasPerm
        )
        viewModelScope.launch(Dispatchers.IO) {
            val scanned = LocalAudioScanner.scanDeviceAudio(app)
            if (scanned.isNotEmpty()) {
                musicDao.insertTracks(scanned)
            }
            _libraryScanState.value = LibraryScanState(
                isScanning = false,
                hasAudioPermission = hasPerm,
                hasScannedOnce = true,
                scannedCount = scanned.size
            )
        }
    }

    fun refreshSystemTelemetry() {
        val hasPerm = LocalAudioScanner.hasAudioPermission(getApplication())
        if (hasPerm != _libraryScanState.value.hasAudioPermission) {
            _libraryScanState.value = _libraryScanState.value.copy(hasAudioPermission = hasPerm)
            if (hasPerm) {
                scanDeviceAudioLibrary()
            }
        }
        container.volumeEnhancementEngine.refreshSystemVolume()
        container.bluetoothManager.refreshState()
        container.audioRoutingManager.refreshDevices(
            bluetoothState.value.connectedDeviceName,
            bluetoothState.value.connectedDeviceAddress
        )
        container.mediaSessionManager.refreshSessions()
        container.audioCompatibilityManager.refreshCapabilities(
            internalPlayerActive = internalPlayerState.value.isPlaying
        )
    }

    // --- Bass Engine ---
    fun toggleBass(enabled: Boolean) {
        container.toggleBassEnabled(enabled)
        if (appSettings.value.foregroundServiceEnabled) {
            BassForgeAudioService.startOrUpdate(getApplication())
        }
    }

    fun selectBassProfile(profile: BassProfile) = container.selectBassProfile(profile)
    fun setBassIntensity(percent: Int) = container.setBassIntensity(percent)
    fun updateCustomBass(params: CustomBassParams) = container.updateCustomBassParams(params)
    fun setSafeHighPassHz(hz: Float) = container.setSafeHighPassCutoff(hz)

    fun setSmartAdaptation(enabled: Boolean) = container.setSmartModes(adaptation = enabled)
    fun setSmartVocalClarity(enabled: Boolean) = container.setSmartModes(vocalClarity = enabled)
    fun setCinemaMode(enabled: Boolean) = container.setSmartModes(cinema = enabled)
    fun setNightMode(enabled: Boolean) = container.setSmartModes(night = enabled)

    // --- Equalizer ---
    fun setEqEnabled(enabled: Boolean) = container.setEqEnabled(enabled)
    fun setEqBandMode(mode: EqBandMode) = container.setEqBandMode(mode)
    fun selectEqPreset(preset: EqPreset) = container.selectEqPreset(preset)
    fun setEqBandGain(index: Int, gainDb: Float) = container.setEqBandGain(index, gainDb)

    // --- Volume & Protection ---
    fun setNormalGainPercent(percent: Int) = container.setNormalGainPercent(percent)
    fun setEnhancedGainDb(gainDb: Float) = container.setEnhancedVolumeGain(gainDb)
    fun setDynamicLoudness(enabled: Boolean) = container.volumeEnhancementEngine.setDynamicLoudness(enabled)
    fun setAutoLevelBalance(enabled: Boolean) = container.volumeEnhancementEngine.setAutoLevelBalance(enabled)
    fun setCompressionAmount(amount: Float) = container.volumeEnhancementEngine.setCompressionAmount(amount)
    fun updateProtectionConfig(config: ProtectionConfig) = container.updateProtectionConfig(config)
    fun resetProtectionCounters() = container.speakerProtectionEngine.resetCounters()

    // --- Calibration ---
    fun playCalibrationTone(freqHz: Float) = container.calibrationToneGenerator.playTestTone(freqHz)
    fun playCalibrationSweep() = container.calibrationToneGenerator.playLogSweep()
    fun stopCalibrationTone() = container.calibrationToneGenerator.stop()

    // --- Frequency Response Eval ---
    fun totalMagnitudeDbAt(freqHz: Double): Double {
        return container.bassDspProcessor.magnitudeDbAt(freqHz) +
            container.equalizerProcessor.magnitudeDbAt(freqHz)
    }

    // --- External & Internal Player ---
    fun toggleExternalPlayPause() = container.mediaSessionManager.togglePlayPause()
    fun externalNext() = container.mediaSessionManager.skipToNext()
    fun externalPrev() = container.mediaSessionManager.skipToPrevious()

    fun importAudioUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val app = getApplication<BassForgeApplication>()
        viewModelScope.launch(Dispatchers.IO) {
            val imported = uris.map { uri ->
                runCatching {
                    app.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
                val track = container.offlineMusicPlayer.extractTrackMetadata(uri)
                LocalTrackEntity(
                    uriString = track.uriString,
                    title = track.title,
                    artist = track.artist,
                    album = track.album,
                    durationMs = track.durationMs,
                    mimeType = track.mimeType,
                    dateAdded = track.dateAdded
                )
            }
            musicDao.insertTracks(imported)
        }
    }

    fun importAudioFolder(treeUri: Uri) {
        val app = getApplication<BassForgeApplication>()
        runCatching {
            app.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            val foundUris = mutableListOf<Uri>()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri,
                DocumentsContract.getTreeDocumentId(treeUri)
            )
            runCatching {
                app.contentResolver.query(
                    childrenUri,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_MIME_TYPE
                    ),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val docId = cursor.getString(0)
                        val mime = cursor.getString(1).orEmpty()
                        if (mime.startsWith("audio/")) {
                            foundUris.add(DocumentsContract.buildDocumentUriUsingTree(treeUri, docId))
                        }
                    }
                }
            }
            if (foundUris.isNotEmpty()) {
                val imported = foundUris.map { uri ->
                    val track = container.offlineMusicPlayer.extractTrackMetadata(uri)
                    LocalTrackEntity(
                        uriString = track.uriString,
                        title = track.title,
                        artist = track.artist,
                        album = track.album,
                        durationMs = track.durationMs,
                        mimeType = track.mimeType,
                        dateAdded = track.dateAdded
                    )
                }
                musicDao.insertTracks(imported)
            }
        }
    }

    fun removeLocalTrack(uriString: String) {
        viewModelScope.launch(Dispatchers.IO) {
            musicDao.deleteTrack(uriString)
        }
    }

    fun playLocalTrack(track: LocalTrack, queue: List<LocalTrack> = localTracks.value) {
        if (appSettings.value.foregroundServiceEnabled) {
            BassForgeAudioService.startOrUpdate(getApplication())
        }
        container.offlineMusicPlayer.playTrack(track, queue)
    }

    fun playAllLocalTracks(tracks: List<LocalTrack> = localTracks.value) {
        if (tracks.isEmpty()) return
        if (appSettings.value.foregroundServiceEnabled) {
            BassForgeAudioService.startOrUpdate(getApplication())
        }
        container.offlineMusicPlayer.setQueueAndPlay(tracks, 0)
    }

    fun playPlaylist(playlist: PlaylistItem) {
        val map = localTracks.value.associateBy { it.uriString }
        val tracks = playlist.trackUris.mapNotNull { map[it] }
        if (tracks.isNotEmpty()) {
            if (appSettings.value.foregroundServiceEnabled) {
                BassForgeAudioService.startOrUpdate(getApplication())
            }
            container.offlineMusicPlayer.setQueueAndPlay(tracks, 0)
        }
    }

    fun toggleInternalPlayPause() {
        if (appSettings.value.foregroundServiceEnabled) {
            BassForgeAudioService.startOrUpdate(getApplication())
        }
        container.offlineMusicPlayer.togglePlayPause()
    }

    fun internalNext() = container.offlineMusicPlayer.skipNext()
    fun internalPrev() = container.offlineMusicPlayer.skipPrevious()
    fun internalSeek(ms: Long) = container.offlineMusicPlayer.seekTo(ms)

    fun createPlaylist(name: String, trackUris: List<String>) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            musicDao.upsertPlaylist(
                PlaylistEntity(
                    name = trimmed,
                    trackUrisJoined = trackUris.joinToString("|"),
                    createdAt = System.currentTimeMillis()
                )
            )
        }
    }

    fun deletePlaylist(id: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            musicDao.deletePlaylist(id)
        }
    }

    // --- Devices & Profiles ---
    fun selectProfileManually(profile: SpeakerProfile) {
        viewModelScope.launch {
            val loaded = container.speakerProfileManager.selectProfileManually(profile)
            container.applyProfileToEngines(loaded)
        }
    }

    fun selectProfileForDevice(device: AudioDeviceSnapshot) {
        viewModelScope.launch {
            val loaded = container.speakerProfileManager.loadOrCreateForDevice(device)
            container.applyProfileToEngines(loaded)
        }
    }

    fun renameProfile(deviceKey: String, newName: String) {
        viewModelScope.launch {
            container.speakerProfileManager.renameProfile(deviceKey, newName)
        }
    }

    fun deleteProfile(deviceKey: String) {
        viewModelScope.launch {
            container.speakerProfileManager.deleteProfile(deviceKey)
        }
    }

    fun resetProfile(deviceKey: String) {
        viewModelScope.launch {
            val reset = container.speakerProfileManager.resetProfileToRecommended(deviceKey)
            if (reset != null && activeSpeakerProfile.value.deviceKey == deviceKey) {
                container.applyProfileToEngines(reset)
            }
        }
    }

    // --- Settings ---
    fun setAutoActivateOnBluetooth(enabled: Boolean) {
        viewModelScope.launch { container.settingsRepository.setAutoActivateOnBluetooth(enabled) }
    }

    fun setAutoRestoreSpeakerProfile(enabled: Boolean) {
        viewModelScope.launch { container.settingsRepository.setAutoRestoreSpeakerProfile(enabled) }
    }

    fun setForegroundServiceEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.settingsRepository.setForegroundServiceEnabled(enabled)
            if (enabled) {
                BassForgeAudioService.startOrUpdate(getApplication())
            } else {
                BassForgeAudioService.stopForegroundService(getApplication())
            }
        }
    }

    fun setManualOverride(enabled: Boolean) {
        container.bluetoothManager.setManualOverride(enabled)
        viewModelScope.launch { container.settingsRepository.setManualOverrideActive(enabled) }
    }

    fun setExternalVisualizerEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.settingsRepository.setExternalVisualizerEnabled(enabled)
            container.audioVisualizer.startExternalSessionVisualizer(enabled)
        }
    }

    fun hasRecordAudioPermission(): Boolean = container.audioVisualizer.hasRecordAudioPermission()

    fun resetAllAppSettings() {
        viewModelScope.launch {
            container.settingsRepository.resetDefaults()
            container.speakerProfileManager.resetAllProfiles()
            val fresh = container.speakerProfileManager.loadOrCreateForDevice(activeDevice.value)
            container.applyProfileToEngines(fresh)
        }
    }
}
