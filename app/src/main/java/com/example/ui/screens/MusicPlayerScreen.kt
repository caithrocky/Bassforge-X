package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.InternalPlayerState
import com.example.domain.model.LocalTrack
import com.example.domain.model.PlaylistItem
import com.example.ui.components.BassForgePanel
import com.example.ui.theme.CardBorder
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.ElevatedPanel
import com.example.ui.theme.ObsidianBlack
import com.example.ui.theme.SignalRed
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun MusicPlayerScreen(
    playerState: InternalPlayerState,
    tracks: List<LocalTrack>,
    playlists: List<PlaylistItem>,
    onImportFiles: (List<Uri>) -> Unit,
    onImportFolder: (Uri) -> Unit,
    onPlayTrack: (LocalTrack) -> Unit,
    onRemoveTrack: (String) -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onSeek: (Long) -> Unit,
    onCreatePlaylist: (String, List<String>) -> Unit,
    onPlayPlaylist: (PlaylistItem) -> Unit,
    onDeletePlaylist: (Long) -> Unit
) {
    val filesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) onImportFiles(uris)
    }

    val folderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        uri?.let { onImportFolder(it) }
    }

    var showCreatePlaylist by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBlack),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Now Playing Deck
        item {
            BassForgePanel(highlighted = playerState.isPlaying) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("OFFLINE DSP PLAYER", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                    if (playerState.currentTrack != null) {
                        Text(
                            text = "${playerState.sampleRateHz / 1000f}kHz • SES#${playerState.audioSessionId}",
                            style = MaterialTheme.typography.labelSmall,
                            color = CyanAccent
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (playerState.albumArt != null) {
                        Image(
                            bitmap = playerState.albumArt.asImageBitmap(),
                            contentDescription = "Track artwork",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(72.dp)
                                .clip(RoundedCornerShape(14.dp))
                        )
                    } else {
                        Image(
                            painter = painterResource(id = R.drawable.default_album_art_1796455923186),
                            contentDescription = "Default track artwork",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(72.dp)
                                .clip(RoundedCornerShape(14.dp))
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = playerState.currentTrack?.title ?: "Select a local audio file",
                            style = MaterialTheme.typography.titleLarge,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = playerState.currentTrack?.artist ?: "Decoded locally via MediaCodec -> BASSFORGE DSP",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (playerState.codecMime.isNotBlank()) {
                            Text(
                                text = playerState.codecMime,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                    }
                }

                if (playerState.errorMessage != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = playerState.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = SignalRed
                    )
                }

                Spacer(Modifier.height(10.dp))

                val dur = playerState.durationMs.coerceAtLeast(1L)
                val pos = playerState.positionMs.coerceIn(0L, dur)
                Slider(
                    value = pos.toFloat(),
                    onValueChange = { onSeek(it.toLong()) },
                    valueRange = 0f..dur.toFloat(),
                    enabled = playerState.currentTrack != null,
                    colors = SliderDefaults.colors(thumbColor = CyanAccent, activeTrackColor = ElectricBlue)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(formatDurationMs(pos), style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    Text(formatDurationMs(playerState.durationMs), style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }

                Spacer(Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onPrev, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous track", tint = TextPrimary)
                    }
                    Spacer(Modifier.width(16.dp))
                    IconButton(
                        onClick = onTogglePlayPause,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(ElectricBlue)
                            .testTag("internal_player_play_pause")
                    ) {
                        Icon(
                            imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (playerState.isPlaying) "Pause" else "Play",
                            tint = ObsidianBlack,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    Spacer(Modifier.width(16.dp))
                    IconButton(onClick = onNext, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.SkipNext, contentDescription = "Next track", tint = TextPrimary)
                    }
                }
            }
        }

        // Storage Access Framework Import Bar (Zero broad permissions!)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { filesLauncher.launch(arrayOf("audio/*")) },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricBlue, contentColor = ObsidianBlack),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("import_audio_files_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Add Audio Files")
                }

                OutlinedButton(
                    onClick = { folderLauncher.launch(null) },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("import_audio_folder_button")
                ) {
                    Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, tint = CyanAccent)
                    Spacer(Modifier.width(6.dp))
                    Text("Add Folder", color = TextPrimary)
                }
            }
        }

        // Playlists Section
        item {
            BassForgePanel {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("OFFLINE PLAYLISTS", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                    TextButton(
                        onClick = { showCreatePlaylist = true },
                        enabled = tracks.isNotEmpty()
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, tint = CyanAccent)
                        Spacer(Modifier.width(4.dp))
                        Text("New Playlist", color = CyanAccent)
                    }
                }

                if (playlists.isEmpty()) {
                    Text(
                        text = if (tracks.isEmpty()) "Import local audio files first to build playlists." else "Tap 'New Playlist' to organize your offline library.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(playlists, key = { "playlist_${it.id}" }) { playlist ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = ObsidianBlack,
                                border = BorderStroke(1.dp, CardBorder),
                                modifier = Modifier.clickable { onPlayPlaylist(playlist) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, contentDescription = null, tint = ElectricBlue)
                                    Spacer(Modifier.width(8.dp))
                                    Column {
                                        Text(playlist.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                        Text("${playlist.trackUris.size} tracks", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                    }
                                    IconButton(onClick = { onDeletePlaylist(playlist.id) }) {
                                        Icon(Icons.Rounded.Delete, contentDescription = "Delete playlist", tint = TextMuted, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Local Tracks Library
        item {
            Text(
                text = "LOCAL AUDIO LIBRARY (${tracks.size})",
                style = MaterialTheme.typography.labelLarge,
                color = TextSecondary
            )
        }

        if (tracks.isEmpty()) {
            item {
                BassForgePanel {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Rounded.LibraryMusic,
                            contentDescription = null,
                            tint = ElectricBlue,
                            modifier = Modifier.size(42.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text("No Local Tracks Added Yet", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Tap 'Add Audio Files' or 'Add Folder' above to load MP3, FLAC, AAC, WAV, or OGG files via Android Storage Access Framework.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    }
                }
            }
        } else {
            items(tracks, key = { "track_${it.uriString}" }) { track ->
                val active = playerState.currentTrack?.uriString == track.uriString
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (active) ElectricBlue.copy(alpha = 0.14f) else ElevatedPanel,
                    border = BorderStroke(1.dp, if (active) ElectricBlue else CardBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPlayTrack(track) }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(ObsidianBlack),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = if (active) CyanAccent else ElectricBlue
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (active) CyanAccent else TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${track.artist} • ${formatDurationMs(track.durationMs)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { onRemoveTrack(track.uriString) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Remove track", tint = TextMuted)
                        }
                    }
                }
            }
        }
    }

    if (showCreatePlaylist) {
        var playlistName by remember { mutableStateOf("") }
        val selectedUris = remember { mutableStateListOf<String>() }
        AlertDialog(
            onDismissRequest = { showCreatePlaylist = false },
            title = { Text("Create Offline Playlist") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = playlistName,
                        onValueChange = { playlistName = it },
                        label = { Text("Playlist Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Select tracks:", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    tracks.take(8).forEach { track ->
                        val checked = track.uriString in selectedUris
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (checked) selectedUris.remove(track.uriString) else selectedUris.add(track.uriString)
                                },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    if (it) selectedUris.add(track.uriString) else selectedUris.remove(track.uriString)
                                }
                            )
                            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onCreatePlaylist(playlistName, selectedUris.toList())
                        showCreatePlaylist = false
                    },
                    enabled = playlistName.isNotBlank() && selectedUris.isNotEmpty()
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePlaylist = false }) { Text("Cancel") }
            }
        )
    }
}

private fun formatDurationMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format("%d:%02d", mins, secs)
}
