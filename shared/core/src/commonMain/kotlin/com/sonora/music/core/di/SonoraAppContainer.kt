package com.sonora.music.core.di

import com.sonora.music.core.library.LibraryRepository
import com.sonora.music.core.library.LocalAudioImporter
import com.sonora.music.core.model.Track
import com.sonora.music.core.network.SonoraApiClient
import com.sonora.music.core.platform.readLocalFileBytes
import com.sonora.music.core.player.AudioPlayerController
import com.sonora.music.core.player.PlaybackCoordinator
import com.sonora.music.core.storage.LocalDatabase
import com.sonora.music.core.storage.SettingsStore
import com.sonora.music.core.sync.SyncEngine

class SonoraAppContainer(
    val database: LocalDatabase,
    val settingsStore: SettingsStore,
    val playerController: AudioPlayerController,
    val localImporter: LocalAudioImporter,
    val apiClient: SonoraApiClient = SonoraApiClient(),
) {
    val libraryRepository: LibraryRepository = LibraryRepository(database)

    val playbackCoordinator: PlaybackCoordinator = PlaybackCoordinator(
        playerController = playerController,
        database = database,
        settingsStore = settingsStore,
        libraryRepository = libraryRepository,
        coverArtLoader = { track -> loadCoverArtBytes(track) },
    )

    val syncEngine: SyncEngine = SyncEngine(
        apiClient = apiClient,
        database = database,
        settingsStore = settingsStore,
        libraryRepository = libraryRepository,
        playbackCoordinator = playbackCoordinator,
    )

    suspend fun loadCoverArtBytes(track: Track): ByteArray? {
        val path = track.coverArtPath ?: return null
        return if (path.startsWith("http://") || path.startsWith("https://")) {
            apiClient.fetchCoverArt(path, settingsStore.loadSession().accessToken)
        } else {
            readLocalFileBytes(path)
        }
    }

    fun shutdown() {
        playbackCoordinator.shutdown()
    }
}
