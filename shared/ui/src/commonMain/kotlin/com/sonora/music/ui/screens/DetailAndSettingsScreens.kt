package com.sonora.music.ui.screens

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonora.music.core.model.PlaybackSnapshot
import com.sonora.music.core.model.Playlist
import com.sonora.music.core.model.SyncStatus
import com.sonora.music.core.model.SyncSummary
import com.sonora.music.core.model.Track
import com.sonora.music.core.model.UserSession
import com.sonora.music.ui.components.ArtworkBox
import com.sonora.music.ui.components.TrackRow
import com.sonora.music.ui.state.PlatformUiCallbacks
import com.sonora.music.ui.state.SonoraUiController
import com.sonora.music.ui.theme.SonoraColors
import com.sonora.music.ui.theme.SonoraRadii
import com.sonora.music.ui.theme.SonoraSizes
import com.sonora.music.ui.theme.formatDuration
import kotlinx.coroutines.launch

@Composable
fun CollectionDetailScreen(
    title: String,
    subtitle: String,
    coverArtPath: String?,
    coverSeed: String,
    tracks: List<Track>,
    snapshot: PlaybackSnapshot,
    uiController: SonoraUiController,
    onBack: () -> Unit,
    playlistActions: Playlist? = null,
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().widthIn(max = SonoraSizes.contentMaxWidth),
        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = SonoraColors.TextPrimary)
                }
                if (playlistActions != null) {
                    Row {
                        IconButton(onClick = { uiController.openRenamePlaylist(playlistActions) }) {
                            Icon(Icons.Filled.Edit, contentDescription = "Rename playlist", tint = SonoraColors.TextSecondary)
                        }
                        IconButton(onClick = { uiController.deletePlaylist(playlistActions.id) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete playlist", tint = SonoraColors.ErrorRed)
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ArtworkBox(
                    coverArtPath = coverArtPath,
                    seed = coverSeed,
                    uiController = uiController,
                    modifier = Modifier.size(116.dp),
                    cornerRadius = 16.dp,
                )
                Spacer(Modifier.width(18.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineMedium,
                        color = SonoraColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = SonoraColors.TextSecondary,
                    )
                    val totalMs = remember(tracks) { tracks.sumOf { it.durationMs } }
                    Text(
                        text = "${tracks.size} songs · ${formatDuration(totalMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = SonoraColors.TextMuted,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                if (tracks.isNotEmpty()) {
                                    uiController.container.playbackCoordinator.playTracks(tracks, 0)
                                }
                            },
                            enabled = tracks.isNotEmpty(),
                            shape = RoundedCornerShape(SonoraRadii.pill),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = Color(0xFF0A0B0F),
                            ),
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Play", fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            onClick = {
                                if (tracks.isNotEmpty()) {
                                    if (!snapshot.shuffleEnabled) {
                                        uiController.container.playbackCoordinator.toggleShuffle()
                                    }
                                    uiController.container.playbackCoordinator.playTracks(tracks, 0)
                                }
                            },
                            enabled = tracks.isNotEmpty(),
                            shape = RoundedCornerShape(SonoraRadii.pill),
                        ) {
                            Icon(Icons.Filled.Shuffle, contentDescription = null, tint = SonoraColors.TextPrimary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Shuffle", color = SonoraColors.TextPrimary)
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = SonoraColors.Divider)
        }

        if (tracks.isEmpty()) {
            item {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("No songs here yet.", color = SonoraColors.TextMuted)
                }
            }
        } else {
            itemsIndexed(tracks, key = { idx, t -> "${t.id}_$idx" }) { index, track ->
                TrackRow(
                    track = track,
                    isCurrentTrack = snapshot.currentTrack?.id == track.id,
                    isPlaying = snapshot.isPlaying,
                    uiController = uiController,
                    indexLabel = "${index + 1}",
                    onClick = { uiController.container.playbackCoordinator.playTracks(tracks, index) },
                    onToggleLike = { uiController.toggleLikeTrack(track) },
                    onMoreClick = { uiController.openTrackOptions(track, playlistContextId = playlistActions?.id) },
                )
            }
        }
    }
    }
}

@Composable
fun SettingsSyncScreen(
    session: UserSession,
    syncSummary: SyncSummary,
    uiController: SonoraUiController,
    callbacks: PlatformUiCallbacks,
) {
    val scope = rememberCoroutineScope()
    var serverUrl by remember(session.serverUrl) { mutableStateOf(session.serverUrl) }
    var isRegisterMode by remember { mutableStateOf(false) }
    var username by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var isSubmitting by remember { mutableStateOf(false) }
    var serverStatus by remember { mutableStateOf<String?>(null) }

    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = SonoraColors.AuroraTeal,
        unfocusedBorderColor = SonoraColors.Divider,
        focusedContainerColor = SonoraColors.SurfaceCard,
        unfocusedContainerColor = SonoraColors.SurfaceCard,
        focusedTextColor = SonoraColors.TextPrimary,
        unfocusedTextColor = SonoraColors.TextPrimary,
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Text("Sync & Settings", style = MaterialTheme.typography.headlineLarge, color = SonoraColors.TextPrimary)
            Text(
                text = "Connect your self-hosted Sonora Spring Boot server to stream audio and sync playlists, liked songs, and playback position across Android & Windows.",
                style = MaterialTheme.typography.bodyMedium,
                color = SonoraColors.TextSecondary,
            )
        }

        // Server connection & auth card
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SonoraColors.SurfaceElevated,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(
                            imageVector = if (session.isAuthenticated) Icons.Filled.CloudDone else Icons.Filled.CloudSync,
                            contentDescription = null,
                            tint = if (session.isAuthenticated) SonoraColors.AuroraTeal else SonoraColors.ElectricViolet,
                        )
                        Text(
                            text = if (session.isAuthenticated) "Connected Account" else "Sonora Personal Server",
                            style = MaterialTheme.typography.titleLarge,
                            color = SonoraColors.TextPrimary,
                        )
                    }

                    OutlinedTextField(
                        value = serverUrl,
                        onValueChange = { serverUrl = it },
                        label = { Text("Server URL (e.g. http://192.168.1.100:8080)") },
                        singleLine = true,
                        colors = textFieldColors,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                uiController.container.syncEngine.updateServerUrl(serverUrl)
                                scope.launch {
                                    serverStatus = "Checking server..."
                                    val ok = uiController.container.apiClient.healthCheck(serverUrl).getOrDefault(false)
                                    serverStatus = if (ok) "Server online and reachable" else "Could not reach $serverUrl/api/health"
                                }
                            },
                        ) {
                            Text("Test Connection", color = SonoraColors.AuroraTeal)
                        }
                        if (serverStatus != null) {
                            Text(
                                text = serverStatus!!,
                                style = MaterialTheme.typography.bodyMedium,
                                color = SonoraColors.TextSecondary,
                                modifier = Modifier.align(Alignment.CenterVertically),
                            )
                        }
                    }

                    if (session.isAuthenticated) {
                        HorizontalDivider(color = SonoraColors.Divider)
                        Text(
                            text = "Signed in as ${session.username ?: "User"} (${session.email ?: ""})",
                            style = MaterialTheme.typography.titleMedium,
                            color = SonoraColors.AuroraTeal,
                        )
                        Text(
                            text = "Device ID: ${session.deviceId}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SonoraColors.TextMuted,
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column {
                                Text("Auto-sync library changes", style = MaterialTheme.typography.titleMedium, color = SonoraColors.TextPrimary)
                                Text("Sync likes and playlists right after changes", style = MaterialTheme.typography.bodyMedium, color = SonoraColors.TextSecondary)
                            }
                            Switch(
                                checked = session.autoSyncEnabled,
                                onCheckedChange = { uiController.container.syncEngine.setAutoSync(it) },
                                colors = SwitchDefaults.colors(checkedTrackColor = SonoraColors.AuroraTeal),
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    scope.launch {
                                        val res = uiController.container.syncEngine.syncNow()
                                        res.onSuccess { uiController.showMessage(it.message) }
                                            .onFailure { uiController.showMessage(it.message ?: "Sync failed") }
                                    }
                                },
                                enabled = syncSummary.status != SyncStatus.SYNCING,
                                colors = ButtonDefaults.buttonColors(containerColor = SonoraColors.AuroraTeal, contentColor = Color(0xFF041A15)),
                            ) {
                                if (syncSummary.status == SyncStatus.SYNCING) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color(0xFF041A15))
                                    Spacer(Modifier.width(8.dp))
                                } else {
                                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text("Sync Now", fontWeight = FontWeight.SemiBold)
                            }

                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        uiController.container.syncEngine.scanServerLibrary()
                                            .onSuccess { uiController.showMessage(it) }
                                            .onFailure { uiController.showMessage(it.message ?: "Server scan failed") }
                                    }
                                },
                            ) {
                                Text("Scan Server NAS", color = SonoraColors.TextPrimary)
                            }

                            TextButton(onClick = { uiController.container.syncEngine.logout() }) {
                                Text("Sign Out", color = SonoraColors.ErrorRed)
                            }
                        }

                        if (syncSummary.message.isNotBlank()) {
                            Text(
                                text = syncSummary.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (syncSummary.status == SyncStatus.ERROR) SonoraColors.ErrorRed else SonoraColors.AuroraTealBright,
                            )
                        }
                    } else {
                        HorizontalDivider(color = SonoraColors.Divider)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { isRegisterMode = false }) {
                                Text(
                                    "Sign In",
                                    color = if (!isRegisterMode) SonoraColors.AuroraTeal else SonoraColors.TextMuted,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            TextButton(onClick = { isRegisterMode = true }) {
                                Text(
                                    "Create Account",
                                    color = if (isRegisterMode) SonoraColors.AuroraTeal else SonoraColors.TextMuted,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }

                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = { Text(if (isRegisterMode) "Username" else "Username or Email") },
                            singleLine = true,
                            colors = textFieldColors,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (isRegisterMode) {
                            OutlinedTextField(
                                value = email,
                                onValueChange = { email = it },
                                label = { Text("Email") },
                                singleLine = true,
                                colors = textFieldColors,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Password") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            colors = textFieldColors,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = {
                                scope.launch {
                                    isSubmitting = true
                                    val result = if (isRegisterMode) {
                                        uiController.container.syncEngine.register(serverUrl, username, email, password)
                                    } else {
                                        uiController.container.syncEngine.login(serverUrl, username, password)
                                    }
                                    isSubmitting = false
                                    result.onSuccess {
                                        uiController.showMessage("Signed in as ${it.username}")
                                        uiController.container.syncEngine.syncNow()
                                        uiController.loadDiscoverSections(forceRefresh = true)
                                    }.onFailure {
                                        uiController.showMessage(it.message ?: "Authentication failed")
                                    }
                                }
                            },
                            enabled = !isSubmitting && username.isNotBlank() && password.isNotBlank() && (!isRegisterMode || email.isNotBlank()),
                            colors = ButtonDefaults.buttonColors(containerColor = SonoraColors.AuroraTeal, contentColor = Color(0xFF041A15)),
                        ) {
                            Text(if (isRegisterMode) "Create Account & Sync" else "Sign In & Sync", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        // Local audio import card
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SonoraColors.SurfaceElevated,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Filled.FolderOpen, contentDescription = null, tint = SonoraColors.AuroraTeal)
                        Text("Local Music Library", style = MaterialTheme.typography.titleLarge, color = SonoraColors.TextPrimary)
                    }
                    Text(
                        text = "Supported formats: MP3, FLAC, WAV, OGG Vorbis, M4A/AAC. Embedded ID3/Vorbis/FLAC tags and album artwork are imported automatically.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SonoraColors.TextSecondary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = callbacks.onImportFilesOrFolder,
                            colors = ButtonDefaults.buttonColors(containerColor = SonoraColors.AuroraTeal, contentColor = Color(0xFF041A15)),
                        ) {
                            Text("Import Files / Folder", fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(onClick = callbacks.onScanDefaultLibrary) {
                            Text("Scan Device Music", color = SonoraColors.TextPrimary)
                        }
                    }
                }
            }
        }

        // Windows Desktop keyboard shortcuts reference
        if (callbacks.isDesktop) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = SonoraColors.SurfaceElevated,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Filled.Keyboard, contentDescription = null, tint = SonoraColors.ElectricViolet)
                            Text("Desktop Keyboard Shortcuts", style = MaterialTheme.typography.titleLarge, color = SonoraColors.TextPrimary)
                        }
                        val shortcuts = listOf(
                            "Space" to "Play / Pause",
                            "Ctrl + Right / Left" to "Next / Previous track",
                            "Right / Left Arrow" to "Seek +5s / -5s",
                            "Up / Down Arrow" to "Volume +5% / -5%",
                            "M" to "Mute / Unmute",
                            "S / R" to "Toggle Shuffle / Cycle Repeat",
                            "L" to "Like / Unlike current song",
                            "Q" to "Toggle Up Next Queue panel",
                            "F / Esc" to "Toggle / Close Full-Screen Now Playing",
                            "Ctrl + K" to "Jump to Search",
                        )
                        shortcuts.forEach { (key, desc) ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(desc, style = MaterialTheme.typography.bodyMedium, color = SonoraColors.TextSecondary)
                                Surface(shape = RoundedCornerShape(6.dp), color = SonoraColors.SurfaceHighlight) {
                                    Text(
                                        text = key,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SonoraColors.AuroraTealBright,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
