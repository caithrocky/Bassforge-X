package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.OpenableColumns
import com.example.audio.AudioVisualizer
import com.example.domain.model.InternalPlayerState
import com.example.domain.model.LocalTrack
import com.example.dsp.BassDSPProcessor
import com.example.dsp.EqualizerProcessor
import com.example.dsp.SpeakerProtectionEngine
import com.example.dsp.VolumeEnhancementEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/**
 * Fully functional Offline Music Player with real MediaExtractor + MediaCodec decoding
 * feeding raw PCM frames directly through BassDSPProcessor -> EqualizerProcessor ->
 * VolumeEnhancementEngine -> SpeakerProtectionEngine -> AudioVisualizer -> AudioTrack.
 */
class OfflineMusicPlayer(
    private val context: Context,
    private val bassDspProcessor: BassDSPProcessor,
    private val equalizerProcessor: EqualizerProcessor,
    private val volumeEngine: VolumeEnhancementEngine,
    private val protectionEngine: SpeakerProtectionEngine,
    private val visualizer: AudioVisualizer,
    private val scope: CoroutineScope
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
    private var wakeLock: PowerManager.WakeLock? = null

    private val _state = MutableStateFlow(InternalPlayerState())
    val state: StateFlow<InternalPlayerState> = _state.asStateFlow()

    private var playbackJob: Job? = null
    @Volatile
    private var pausedFlag = false
    @Volatile
    private var pendingSeekMs: Long = -1L

    private var onPlaybackStateChanged: ((isPlaying: Boolean) -> Unit)? = null

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> pause()
            AudioManager.AUDIOFOCUS_GAIN -> resume()
        }
    }

    private val focusRequest: AudioFocusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
        )
        .setOnAudioFocusChangeListener(audioFocusListener)
        .build()

    fun setOnPlaybackStateChangedListener(listener: (isPlaying: Boolean) -> Unit) {
        onPlaybackStateChanged = listener
    }

    fun extractTrackMetadata(uri: Uri): LocalTrack {
        val mmr = MediaMetadataRetriever()
        var title = queryDisplayName(uri) ?: "Audio Track"
        var artist = "Local Library"
        var album = "Offline Storage"
        var duration = 0L
        var mime = appContext.contentResolver.getType(uri) ?: "audio/*"

        runCatching {
            mmr.setDataSource(appContext, uri)
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }?.let {
                title = it
            }
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }?.let {
                artist = it
            }
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() }?.let {
                album = it
            }
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let {
                duration = it
            }
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)?.takeIf { it.isNotBlank() }?.let {
                mime = it
            }
        }
        runCatching { mmr.release() }

        return LocalTrack(
            uriString = uri.toString(),
            title = title.substringBeforeLast('.').ifBlank { title },
            artist = artist,
            album = album,
            durationMs = duration,
            mimeType = mime
        )
    }

    private fun extractAlbumArt(uri: Uri): Bitmap? {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(appContext, uri)
            val bytes = mmr.embeddedPicture
            if (bytes != null) BitmapFactory.decodeByteArray(bytes, 0, bytes.size) else null
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
    }

    fun setQueueAndPlay(queue: List<LocalTrack>, startIndex: Int = 0) {
        if (queue.isEmpty()) return
        val safeIdx = startIndex.coerceIn(0, queue.lastIndex)
        _state.value = _state.value.copy(queue = queue, currentIndex = safeIdx, errorMessage = null)
        playTrackAt(safeIdx)
    }

    fun playTrack(track: LocalTrack, allTracks: List<LocalTrack>) {
        val queue = if (allTracks.any { it.uriString == track.uriString }) allTracks else listOf(track) + allTracks
        val idx = queue.indexOfFirst { it.uriString == track.uriString }.coerceAtLeast(0)
        setQueueAndPlay(queue, idx)
    }

    fun togglePlayPause() {
        val st = _state.value
        if (st.currentTrack == null) {
            if (st.queue.isNotEmpty()) playTrackAt(0)
            return
        }
        if (st.isPlaying) pause() else resume()
    }

    fun pause() {
        pausedFlag = true
        releaseWakeLock()
        _state.value = _state.value.copy(isPlaying = false)
        visualizer.emitIdle()
        onPlaybackStateChanged?.invoke(false)
    }

    fun resume() {
        if (playbackJob?.isActive == true) {
            requestFocus()
            acquireWakeLock()
            pausedFlag = false
            _state.value = _state.value.copy(isPlaying = true, errorMessage = null)
            onPlaybackStateChanged?.invoke(true)
        } else {
            val st = _state.value
            val idx = st.currentIndex
            if (idx in st.queue.indices) {
                playTrackAt(idx)
            }
        }
    }

    fun seekTo(positionMs: Long) {
        pendingSeekMs = positionMs.coerceAtLeast(0L)
        _state.value = _state.value.copy(positionMs = pendingSeekMs)
    }

    fun skipNext() {
        val st = _state.value
        if (st.queue.isEmpty()) return
        val next = (st.currentIndex + 1) % st.queue.size
        playTrackAt(next)
    }

    fun skipPrevious() {
        val st = _state.value
        if (st.queue.isEmpty()) return
        if (st.positionMs > 3000L) {
            seekTo(0L)
            return
        }
        val prev = if (st.currentIndex <= 0) st.queue.lastIndex else st.currentIndex - 1
        playTrackAt(prev)
    }

    fun stop() {
        playbackJob?.cancel()
        playbackJob = null
        pausedFlag = false
        releaseWakeLock()
        runCatching { audioManager.abandonAudioFocusRequest(focusRequest) }
        _state.value = _state.value.copy(isPlaying = false, positionMs = 0L)
        visualizer.emitIdle()
        onPlaybackStateChanged?.invoke(false)
    }

    private fun acquireWakeLock() {
        runCatching {
            if (wakeLock == null) {
                wakeLock = powerManager.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "BassForgeX::AudioPlaybackWakeLock"
                ).apply { setReferenceCounted(false) }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(4 * 60 * 60 * 1000L)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
    }

    private fun requestFocus(): Boolean {
        val res = runCatching { audioManager.requestAudioFocus(focusRequest) }
            .getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        return res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun playTrackAt(index: Int) {
        val queue = _state.value.queue
        if (index !in queue.indices) return
        val track = queue[index]

        playbackJob?.cancel()
        pausedFlag = false
        pendingSeekMs = -1L
        requestFocus()
        acquireWakeLock()

        val art = extractAlbumArt(Uri.parse(track.uriString))
        _state.value = _state.value.copy(
            currentTrack = track,
            currentIndex = index,
            isPlaying = true,
            positionMs = 0L,
            durationMs = track.durationMs,
            albumArt = art,
            codecMime = track.mimeType,
            errorMessage = null
        )
        onPlaybackStateChanged?.invoke(true)

        playbackJob = scope.launch(Dispatchers.Default) {
            val completedNaturally = decodeAndPlayUri(track)
            if (completedNaturally && isActive) {
                val curQueue = _state.value.queue
                if (curQueue.isNotEmpty() && index + 1 < curQueue.size) {
                    playTrackAt(index + 1)
                } else {
                    releaseWakeLock()
                    _state.value = _state.value.copy(isPlaying = false, positionMs = 0L)
                    visualizer.emitIdle()
                    onPlaybackStateChanged?.invoke(false)
                }
            }
        }
    }

    private fun decodeAndPlayUri(track: LocalTrack): Boolean {
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) }
        val uri = Uri.parse(track.uriString)
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var audioTrack: AudioTrack? = null

        try {
            extractor.setDataSource(appContext, uri, null)
            var audioTrackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    format = f
                    break
                }
            }

            if (audioTrackIndex < 0 || format == null) {
                _state.value = _state.value.copy(
                    isPlaying = false,
                    errorMessage = "Unsupported audio file or missing audio track."
                )
                onPlaybackStateChanged?.invoke(false)
                return false
            }

            extractor.selectTrack(audioTrackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: "audio/mpeg"
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION)
            } else {
                track.durationMs * 1000L
            }

            configureSampleRateForPipeline(sampleRate)
            audioTrack = createStereoAudioTrack(sampleRate)

            val sessionId = audioTrack.audioSessionId
            _state.value = _state.value.copy(
                sampleRateHz = sampleRate,
                channelCount = channels,
                durationMs = durationUs / 1000L,
                audioSessionId = sessionId,
                codecMime = mime
            )

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            audioTrack.play()

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT

            var leftBuf = DoubleArray(4096)
            var rightBuf = DoubleArray(4096)
            var outFloats = FloatArray(8192)
            var lastUiPosUpdate = 0L

            while (scope.isActive && playbackJob?.isActive == true && !outputDone) {
                if (pausedFlag) {
                    if (audioTrack?.playState == AudioTrack.PLAYSTATE_PLAYING) {
                        audioTrack?.pause()
                    }
                    Thread.sleep(25)
                    continue
                } else if (audioTrack?.playState != AudioTrack.PLAYSTATE_PLAYING) {
                    audioTrack?.play()
                }

                val seekTarget = pendingSeekMs
                if (seekTarget >= 0L) {
                    pendingSeekMs = -1L
                    extractor.seekTo(seekTarget * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    codec.flush()
                    bassDspProcessor.resetFilterStates()
                    equalizerProcessor.resetFilterStates()
                    protectionEngine.resetState()
                    audioTrack?.pause()
                    audioTrack?.flush()
                    audioTrack?.play()
                    inputDone = false
                }

                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(8000)
                    if (inIdx >= 0) {
                        val inputBuf = codec.getInputBuffer(inIdx)
                        if (inputBuf != null) {
                            val sampleSize = extractor.readSampleData(inputBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(
                                    inIdx, 0, 0, 0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(
                                    inIdx, 0, sampleSize, extractor.sampleTime, 0
                                )
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 8000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        val newSr = if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        } else sampleRate
                        channels = if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        } else channels
                        pcmEncoding = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                            outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)
                        ) {
                            outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        } else {
                            AudioFormat.ENCODING_PCM_16BIT
                        }

                        if (newSr != sampleRate) {
                            sampleRate = newSr
                            configureSampleRateForPipeline(sampleRate)
                            runCatching { audioTrack?.stop() }
                            runCatching { audioTrack?.release() }
                            audioTrack = createStereoAudioTrack(sampleRate)
                            audioTrack.play()
                            _state.value = _state.value.copy(
                                sampleRateHz = sampleRate,
                                channelCount = channels,
                                audioSessionId = audioTrack.audioSessionId
                            )
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)

                            val frameCount = extractStereoDoubles(
                                outBuf, bufferInfo.size, channels, pcmEncoding,
                                ensureCapacity = { needed ->
                                    if (leftBuf.size < needed) {
                                        leftBuf = DoubleArray(needed)
                                        rightBuf = DoubleArray(needed)
                                        outFloats = FloatArray(needed * 2)
                                    }
                                    leftBuf to rightBuf
                                }
                            )

                            if (frameCount > 0) {
                                // REAL-TIME NATIVE 64-BIT DSP PIPELINE -> 32-BIT FLOAT AUDIOTRACK
                                bassDspProcessor.processStereoBuffer(leftBuf, rightBuf, frameCount)
                                equalizerProcessor.processStereoBuffer(leftBuf, rightBuf, frameCount)
                                volumeEngine.processStereoBuffer(leftBuf, rightBuf, frameCount)
                                protectionEngine.processStereoBuffer(leftBuf, rightBuf, frameCount)
                                visualizer.processInternalPcmFrame(leftBuf, rightBuf, frameCount, sampleRate)

                                for (i in 0 until frameCount) {
                                    outFloats[i * 2] = leftBuf[i].coerceIn(-1.0, 1.0).toFloat()
                                    outFloats[i * 2 + 1] = rightBuf[i].coerceIn(-1.0, 1.0).toFloat()
                                }
                                audioTrack?.write(outFloats, 0, frameCount * 2, AudioTrack.WRITE_BLOCKING)
                            }

                            val nowMs = bufferInfo.presentationTimeUs / 1000L
                            if (kotlin.math.abs(nowMs - lastUiPosUpdate) >= 180L) {
                                lastUiPosUpdate = nowMs
                                _state.value = _state.value.copy(positionMs = nowMs.coerceAtLeast(0L))
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }
            return outputDone
        } catch (t: Throwable) {
            _state.value = _state.value.copy(
                isPlaying = false,
                errorMessage = "Playback failed: ${t.localizedMessage ?: "Unsupported file"}"
            )
            onPlaybackStateChanged?.invoke(false)
            return false
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
            runCatching { audioTrack?.stop() }
            runCatching { audioTrack?.release() }
            if (!_state.value.isPlaying) {
                releaseWakeLock()
            }
        }
    }

    private fun configureSampleRateForPipeline(sampleRate: Int) {
        bassDspProcessor.configureSampleRate(sampleRate)
        bassDspProcessor.resetFilterStates()
        equalizerProcessor.configureSampleRate(sampleRate)
        equalizerProcessor.resetFilterStates()
        volumeEngine.configureSampleRate(sampleRate)
        volumeEngine.resetState()
        protectionEngine.configureSampleRate(sampleRate)
        protectionEngine.resetState()
    }

    private fun createStereoAudioTrack(sampleRate: Int): AudioTrack {
        val minBytes = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_FLOAT
        )
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBytes * 4, 32768))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }

    private fun extractStereoDoubles(
        buf: ByteBuffer,
        sizeBytes: Int,
        channels: Int,
        pcmEncoding: Int,
        ensureCapacity: (Int) -> Pair<DoubleArray, DoubleArray>
    ): Int {
        val ch = channels.coerceAtLeast(1)
        buf.order(ByteOrder.LITTLE_ENDIAN)
        return if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
            val totalFloats = sizeBytes / 4
            val frames = totalFloats / ch
            if (frames <= 0) return 0
            val (left, right) = ensureCapacity(frames)
            val fb = buf.asFloatBuffer()
            for (i in 0 until frames) {
                val l = fb.get().toDouble()
                val r = if (ch >= 2) fb.get().toDouble() else l
                for (skip in 2 until ch) fb.get()
                left[i] = l
                right[i] = r
            }
            frames
        } else {
            val totalShorts = sizeBytes / 2
            val frames = totalShorts / ch
            if (frames <= 0) return 0
            val (left, right) = ensureCapacity(frames)
            val sb = buf.asShortBuffer()
            val inv = 1.0 / 32768.0
            for (i in 0 until frames) {
                val l = sb.get().toDouble() * inv
                val r = if (ch >= 2) sb.get().toDouble() * inv else l
                for (skip in 2 until ch) sb.get()
                left[i] = l
                right[i] = r
            }
            frames
        }
    }
}
