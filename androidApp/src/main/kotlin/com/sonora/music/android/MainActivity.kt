package com.sonora.music.android

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.sonora.music.core.model.Track
import com.sonora.music.ui.SonoraApp
import com.sonora.music.ui.state.PlatformUiCallbacks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val sonoraApp: SonoraApplication
        get() = application as SonoraApplication

    private val audioFilesPicker = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNullOrEmpty()) return@registerForActivityResult
        lifecycleScope.launch {
            sonoraApp.uiController.setImporting(true)
            val imported = sonoraApp.androidImporter.importMultipleUris(uris)
            val count = sonoraApp.appContainer.libraryRepository.upsertImportedTracks(imported)
            sonoraApp.uiController.setImporting(false)
            sonoraApp.uiController.showMessage("Imported $count audio ${if (count == 1) "track" else "tracks"}")
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val audioGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            grants[Manifest.permission.READ_MEDIA_AUDIO] == true
        } else {
            grants[Manifest.permission.READ_EXTERNAL_STORAGE] == true
        }
        if (audioGranted) {
            performDeviceMusicScan()
        } else {
            sonoraApp.uiController.showMessage("Storage permission needed to scan device music, or use Import Files.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.parseColor("#11131B")),
        )

        requestNotificationPermissionIfNeeded()

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (!sonoraApp.uiController.navigateBack()) {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                        isEnabled = true
                    }
                }
            },
        )

        val callbacks = PlatformUiCallbacks(
            isDesktop = false,
            onImportFilesOrFolder = {
                audioFilesPicker.launch(
                    arrayOf(
                        "audio/*",
                        "application/ogg",
                        "application/octet-stream",
                    ),
                )
            },
            onScanDefaultLibrary = { requestAudioScanPermissionAndScan() },
            onUploadTrackToServer = { track -> uploadTrackToServer(track) },
        )

        setContent {
            SonoraApp(
                uiController = sonoraApp.uiController,
                callbacks = callbacks,
            )
        }
    }

    override fun onStop() {
        super.onStop()
        sonoraApp.appContainer.playbackCoordinator.persistPlaybackState()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            if (!granted) {
                permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            }
        }
    }

    private fun requestAudioScanPermissionAndScan() {
        val perms = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.READ_MEDIA_AUDIO)
                add(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }
        val audioPerm = perms.first()
        if (ContextCompat.checkSelfPermission(this, audioPerm) == PackageManager.PERMISSION_GRANTED) {
            performDeviceMusicScan()
        } else {
            permissionLauncher.launch(perms.toTypedArray())
        }
    }

    private fun performDeviceMusicScan() {
        lifecycleScope.launch {
            sonoraApp.uiController.setImporting(true)
            val scanned = sonoraApp.androidImporter.scanDefaultMusicFolders()
            val count = sonoraApp.appContainer.libraryRepository.upsertImportedTracks(scanned)
            sonoraApp.uiController.setImporting(false)
            sonoraApp.uiController.showMessage("Scanned $count songs from device storage")
        }
    }

    private fun uploadTrackToServer(track: Track) {
        val uriStr = track.localUri ?: return
        lifecycleScope.launch {
            sonoraApp.uiController.showMessage("Uploading \"${track.title}\"...")
            val payload = withContext(Dispatchers.IO) {
                sonoraApp.androidImporter.readBytesForUpload(uriStr)
            }
            if (payload == null) {
                sonoraApp.uiController.showMessage("Could not read local audio file")
                return@launch
            }
            sonoraApp.appContainer.syncEngine.uploadLocalTrack(payload.first, payload.second)
                .onSuccess { sonoraApp.uiController.showMessage(it) }
                .onFailure { sonoraApp.uiController.showMessage(it.message ?: "Upload failed") }
        }
    }
}
