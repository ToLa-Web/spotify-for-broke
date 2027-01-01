package com.sonora.music.desktop

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.sonora.music.core.di.SonoraAppContainer
import com.sonora.music.core.storage.DesktopLocalDatabase
import com.sonora.music.core.storage.DesktopSettingsStore
import com.sonora.music.desktop.playback.DesktopAudioPlayerController
import com.sonora.music.desktop.scanner.DesktopLocalAudioImporter
import com.sonora.music.ui.SonoraApp
import com.sonora.music.ui.state.NavRoute
import com.sonora.music.ui.state.PlatformUiCallbacks
import com.sonora.music.ui.state.SonoraUiController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image
import java.io.File

fun main() = application {
    val database = remember { DesktopLocalDatabase() }
    val settingsStore = remember { DesktopSettingsStore() }
    val playerController = remember { DesktopAudioPlayerController() }
    val importer = remember { DesktopLocalAudioImporter() }

    val container = remember {
        SonoraAppContainer(
            database = database,
            settingsStore = settingsStore,
            playerController = playerController,
            localImporter = importer,
        )
    }
    val uiController = remember { SonoraUiController(container) }
    val scope = rememberCoroutineScope()

    val windowIcon = remember {
        runCatching {
            val stream = Thread.currentThread().contextClassLoader.getResourceAsStream("sonora.png")
            stream?.use { BitmapPainter(Image.makeFromEncoded(it.readBytes()).toComposeImageBitmap()) }
        }.getOrNull()
    }

    val windowState = rememberWindowState(width = 1280.dp, height = 820.dp)

    Window(
        onCloseRequest = {
            container.shutdown()
            database.close()
            exitApplication()
        },
        state = windowState,
        title = "Sonora — Personal Music Player",
        icon = windowIcon,
        onPreviewKeyEvent = { event ->
            if (event.type != KeyEventType.KeyDown) return@Window false
            when {
                event.isCtrlPressed && event.key == Key.K -> {
                    uiController.navigateTo(NavRoute.Search)
                    true
                }
                event.isCtrlPressed && event.key == Key.DirectionRight -> {
                    container.playbackCoordinator.nextTrack()
                    true
                }
                event.isCtrlPressed && event.key == Key.DirectionLeft -> {
                    container.playbackCoordinator.previousTrack()
                    true
                }
                event.key == Key.Escape -> {
                    uiController.navigateBack()
                }
                else -> false
            }
        },
        onKeyEvent = { event ->
            if (event.type != KeyEventType.KeyDown) return@Window false
            when (event.key) {
                Key.Spacebar -> {
                    container.playbackCoordinator.togglePlayPause()
                    true
                }
                Key.DirectionRight -> {
                    container.playbackCoordinator.seekBy(5_000L)
                    true
                }
                Key.DirectionLeft -> {
                    container.playbackCoordinator.seekBy(-5_000L)
                    true
                }
                Key.DirectionUp -> {
                    container.playbackCoordinator.adjustVolume(0.05f)
                    true
                }
                Key.DirectionDown -> {
                    container.playbackCoordinator.adjustVolume(-0.05f)
                    true
                }
                Key.M -> {
                    container.playbackCoordinator.toggleMute()
                    true
                }
                Key.S -> {
                    container.playbackCoordinator.toggleShuffle()
                    true
                }
                Key.R -> {
                    container.playbackCoordinator.cycleRepeatMode()
                    true
                }
                Key.L -> {
                    container.playbackCoordinator.snapshot.value.currentTrack?.let {
                        uiController.toggleLikeTrack(it)
                    }
                    true
                }
                Key.Q -> {
                    uiController.toggleQueueVisible()
                    true
                }
                Key.F -> {
                    uiController.toggleNowPlayingExpanded()
                    true
                }
                else -> false
            }
        },
    ) {
        androidx.compose.runtime.LaunchedEffect(window) {
            window.minimumSize = java.awt.Dimension(960, 640)
            window.background = java.awt.Color(0x0A, 0x0B, 0x0F)
        }
        val callbacks = remember {
            PlatformUiCallbacks(
                isDesktop = true,
                onImportFilesOrFolder = {
                    scope.launch {
                        val picked = withContext(Dispatchers.IO) { importer.pickFilesOrFoldersInteractive() }
                        if (picked.isEmpty()) return@launch
                        uiController.setImporting(true)
                        val tracks = importer.importSelectedFiles(picked)
                        val count = container.libraryRepository.upsertImportedTracks(tracks)
                        uiController.setImporting(false)
                        uiController.showMessage("Imported $count audio ${if (count == 1) "track" else "tracks"}")
                    }
                },
                onScanDefaultLibrary = {
                    scope.launch {
                        uiController.setImporting(true)
                        val tracks = importer.scanDefaultMusicFolders()
                        val count = container.libraryRepository.upsertImportedTracks(tracks)
                        uiController.setImporting(false)
                        uiController.showMessage("Scanned $count tracks from your Music folder")
                    }
                },
                onUploadTrackToServer = { track ->
                    val path = track.localUri ?: return@PlatformUiCallbacks
                    scope.launch {
                        val file = File(path)
                        if (!file.exists()) {
                            uiController.showMessage("Local file not found")
                            return@launch
                        }
                        uiController.showMessage("Uploading \"${track.title}\"...")
                        val bytes = withContext(Dispatchers.IO) { file.readBytes() }
                        container.syncEngine.uploadLocalTrack(file.name, bytes)
                            .onSuccess { uiController.showMessage(it) }
                            .onFailure { uiController.showMessage(it.message ?: "Upload failed") }
                    }
                },
            )
        }

        SonoraApp(
            uiController = uiController,
            callbacks = callbacks,
        )
    }
}
