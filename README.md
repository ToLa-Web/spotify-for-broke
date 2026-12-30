# Sonora — Personal Music Streaming & Playback Suite

**Sonora** is a personal, self-hosted music streaming and local playback application built with **Kotlin Multiplatform**, **Compose Multiplatform**, **Android Media3 ExoPlayer**, **Compose Desktop**, **Spring Boot**, and **PostgreSQL**.

- **Primary target**: Samsung Android phone (one-handed dark UX, Media3 `MediaSessionService` background playback, lock-screen controls, media notification, Bluetooth headphone AVRCP & becoming-noisy support).
- **Secondary target**: Windows PC (installable Compose Desktop app sharing business logic & UI, keyboard shortcuts, local + HTTP Range streaming audio engine for WAV, MP3, FLAC, and OGG).
- **Backend**: Spring Boot 3 REST API with JWT authentication, PostgreSQL + Flyway migrations, configurable filesystem/NAS audio directory, RFC 7233 HTTP Range streaming (`206 Partial Content`), and bidirectional cross-device sync.

## Project Structure

| Module | Description |
|---|---|
| `shared/core` | KMP shared domain models, SQLite local databases (Android & Desktop), `QueueManager`, `PlaybackCoordinator` (with last-position persistence), `LibraryRepository`, `SearchEngine`, Ktor API client, and `SyncEngine`. |
| `shared/ui` | Compose Multiplatform dark UI: adaptive compact Android + wide Windows desktop layout, dynamic-artwork full-screen Now Playing, mini-player, queue drawer, search, library, playlists, and sync settings. |
| `androidApp` | Native Android app with `SonoraPlaybackService` (Media3 ExoPlayer + `MediaSessionService`), MediaStore & SAF local importer, and adaptive launcher icon. |
| `desktopApp` | Windows desktop application with `JvmAudioEngine` (WAV/MP3/FLAC/OGG + HTTP streaming + seeking + volume), JAudioTagger folder/file importer, keyboard shortcuts, and `jpackage` Windows packaging. |
| `backend` | Spring Boot 3.4 REST API, PostgreSQL Flyway migrations, JWT auth, NAS/filesystem scanner & upload, HTTP Range streaming, and cross-device sync API. |

## Documentation

- [System Architecture & Technical Design](docs/ARCHITECTURE.md)
- [Installation, Hardware Testing & Deployment Guide](docs/DEPLOYMENT.md)

## Quick Commands

```powershell
# Run all automated tests (KMP Core + Desktop Audio Engine + Spring Boot Integration Tests)
.\gradlew.bat :shared:core:desktopTest :desktopApp:test :backend:test

# Build Android APK for Samsung phone
.\gradlew.bat :androidApp:assembleDebug

# Run Windows desktop app
.\gradlew.bat :desktopApp:run

# Build standalone Windows desktop app bundle (Sonora.exe)
.\gradlew.bat :desktopApp:createDistributable

# Start PostgreSQL + Spring Boot backend via Docker Compose
Copy-Item .env.example .env
docker compose up -d --build
```
