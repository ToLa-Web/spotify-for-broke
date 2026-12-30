package com.sonora.music.android

import android.app.Application
import com.sonora.music.android.playback.AndroidAudioPlayerController
import com.sonora.music.android.scanner.AndroidLocalAudioImporter
import com.sonora.music.core.di.SonoraAppContainer
import com.sonora.music.core.storage.AndroidLocalDatabase
import com.sonora.music.core.storage.AndroidSettingsStore
import com.sonora.music.ui.state.SonoraUiController

class SonoraApplication : Application() {
    lateinit var appContainer: SonoraAppContainer
        private set
    lateinit var uiController: SonoraUiController
        private set
    lateinit var androidImporter: AndroidLocalAudioImporter
        private set

    override fun onCreate() {
        super.onCreate()
        val database = AndroidLocalDatabase(this)
        val settingsStore = AndroidSettingsStore(this)
        val playerController = AndroidAudioPlayerController(this)
        androidImporter = AndroidLocalAudioImporter(this)

        appContainer = SonoraAppContainer(
            database = database,
            settingsStore = settingsStore,
            playerController = playerController,
            localImporter = androidImporter,
        )
        uiController = SonoraUiController(appContainer)
    }
}
