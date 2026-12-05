package com.example.media

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.example.data.db.LocalTrackEntity

data class LibraryScanState(
    val isScanning: Boolean = false,
    val hasAudioPermission: Boolean = false,
    val hasScannedOnce: Boolean = false,
    val scannedCount: Int = 0
)

/**
 * Automatically discovers all local audio files stored on the device via Android MediaStore
 * using audio-only permission (READ_MEDIA_AUDIO on Android 13+), without forcing users to
 * leave the app or pick files one by one.
 */
object LocalAudioScanner {

    fun hasAudioPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun scanDeviceAudio(context: Context): List<LocalTrackEntity> {
        val resolver = context.contentResolver
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.DATE_ADDED
        )

        val selection = "${MediaStore.Audio.Media.DURATION} >= ?"
        val selectionArgs = arrayOf("1500")
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

        val discovered = mutableListOf<LocalTrackEntity>()

        runCatching {
            resolver.query(
                collection,
                projection,
                selection,
                selectionArgs,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                val displayCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                val durationCol = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
                val mimeCol = cursor.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
                val dateCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        id
                    )

                    val rawTitle = if (titleCol >= 0) cursor.getString(titleCol) else null
                    val rawDisplay = if (displayCol >= 0) cursor.getString(displayCol) else null
                    val cleanTitle = when {
                        !rawTitle.isNullOrBlank() -> rawTitle.trim()
                        !rawDisplay.isNullOrBlank() -> rawDisplay.substringBeforeLast('.').trim()
                        else -> "Audio Track #$id"
                    }

                    val rawArtist = if (artistCol >= 0) cursor.getString(artistCol) else null
                    val cleanArtist = if (rawArtist.isNullOrBlank() || rawArtist == "<unknown>") {
                        "Local Audio"
                    } else {
                        rawArtist.trim()
                    }

                    val rawAlbum = if (albumCol >= 0) cursor.getString(albumCol) else null
                    val cleanAlbum = if (rawAlbum.isNullOrBlank() || rawAlbum == "<unknown>") {
                        "Device Storage"
                    } else {
                        rawAlbum.trim()
                    }

                    val durationMs = if (durationCol >= 0) cursor.getLong(durationCol).coerceAtLeast(0L) else 0L
                    val mime = (if (mimeCol >= 0) cursor.getString(mimeCol) else null) ?: "audio/*"
                    val dateAdded = if (dateCol >= 0) cursor.getLong(dateCol) * 1000L else System.currentTimeMillis()

                    discovered.add(
                        LocalTrackEntity(
                            uriString = contentUri.toString(),
                            title = cleanTitle,
                            artist = cleanArtist,
                            album = cleanAlbum,
                            durationMs = durationMs,
                            mimeType = mime,
                            dateAdded = dateAdded
                        )
                    )
                }
            }
        }

        return discovered
    }
}
