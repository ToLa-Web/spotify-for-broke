# Sonora — Personal Music Streaming & Playback Suite

**Sonora** is a personal, self-hosted music streaming and local playback application built with **Kotlin Multiplatform**, **Compose Multiplatform**, **Android Media3 ExoPlayer**, **Compose Desktop**, **Spring Boot 3.4**, and **PostgreSQL 16**.

- **Primary target**: Samsung Android phone — one-handed dark UX, Media3 `MediaSessionService` background playback, lock-screen controls, media notifications, Bluetooth headphone AVRCP & becoming-noisy support, and local/online playback.
- **Secondary target**: Windows PC — standalone Compose Desktop application (`Sonora.exe`) sharing business logic & UI, keyboard shortcuts, local + redirect-safe progressive HTTP audio playback (WAV, MP3, FLAC, OGG).
- **Online Music Catalog**: Integrated backend catalog supporting **Audius** (trending & search), **Jamendo** (Creative Commons music & licensing metadata), and **Internet Archive** (public live concert & audio collections), streamed directly from provider CDNs without ever leaking Sonora JWTs or exposing provider API keys to client apps.
- **Backend**: Spring Boot 3.4 REST API with JWT authentication, PostgreSQL 16 + Flyway V1/V2 migrations, configurable filesystem/NAS audio directory, RFC 7233 HTTP Range streaming (`206 Partial Content`), and bidirectional cross-device sync (playlists, liked songs, playback history, and last playback state).

---

## Project Structure

| Module | Description |
|---|---|
| `shared/core` | KMP shared domain models, SQLite V2 local databases (Android & Desktop), `CatalogApiClient`, `CatalogRepository`, `BackendOriginMatcher`, `QueueManager`, `PlaybackCoordinator`, `LibraryRepository`, `SearchEngine`, `SonoraApiClient`, and `SyncEngine`. |
| `shared/ui` | Compose Multiplatform dark UI: adaptive compact Android + wide Windows desktop layout, Discover (Audius Trending, Jamendo Popular, Internet Archive Collections with pagination), debounced multi-source Search, Your Library (Local, Online, Liked, Albums, Artists, Playlists), Track & Collection Details with clickable attribution/license links, full-screen Now Playing, mini-player, and queue panel. |
| `androidApp` | Native Android app with `SonoraPlaybackService` (Media3 ExoPlayer + `MediaSessionService` + `BackendScopedAuthHttpDataSource`), MediaStore & SAF local importer, and adaptive launcher icon. |
| `desktopApp` | Windows desktop application with `JvmAudioEngine` (WAV/MP3/FLAC/OGG + redirect-safe progressive HTTP streaming + seeking + volume), JAudioTagger folder/file importer, keyboard shortcuts, and `jpackage` Windows packaging. |
| `backend` | Spring Boot 3.4 REST API, PostgreSQL 16 Flyway migrations (`V1` + `V2`), Audius/Jamendo/Internet Archive provider clients, `CatalogService`/`CatalogController`, JWT auth, NAS/filesystem scanner & upload, async HTTP Range streaming, and cross-device sync API. |

---

## Documentation

- [System Architecture & Technical Design](docs/ARCHITECTURE.md)
- [Installation, Hardware Testing & Deployment Guide](docs/DEPLOYMENT.md)

---

## Prerequisites

- **JDK 21** (Eclipse Temurin 21 LTS; includes `jpackage` for Windows packaging)
- **Android SDK 35** + Build-Tools 35.0.0 + `adb` platform-tools
- **Docker Desktop / Docker Engine** with Docker Compose v2 (for PostgreSQL 16 + backend)

On Windows PowerShell (if JDK 21 / Android SDK are not on your global `PATH`):
```powershell
$env:JAVA_HOME = "$env:USERPROFILE\.jdks\temurin-21"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:PATH = "$env:JAVA_HOME\bin;$env:ANDROID_HOME\platform-tools;$env:PATH"
```

---

## 1. Backend & PostgreSQL 16 Deployment (Docker Compose)

### Configure Environment Variables
1. Copy `.env.example` to `.env` (`.env` is git-ignored and must never be committed):
   ```powershell
   Copy-Item .env.example .env
   ```
2. Edit `.env` and configure:
   - `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD` (use a strong password)
   - `SONORA_JWT_SECRET` (minimum 32+ random characters; 64 characters recommended)
   - `HOST_MEDIA_DIR` (path to your local music folder or mounted NAS share)
   - Provider credentials (stored **only** on the backend, never embedded in Android/Windows clients):
     - `SONORA_AUDIUS_APP_NAME`, `SONORA_AUDIUS_API_KEY`, `SONORA_AUDIUS_BEARER_TOKEN`
     - `SONORA_JAMENDO_CLIENT_ID`, `SONORA_JAMENDO_CLIENT_SECRET`
     - `SONORA_ARCHIVE_USER_AGENT`

### Back Up Existing Database Before Upgrading
If upgrading an existing PostgreSQL volume from V1 to V2:
```powershell
docker compose up -d postgres
docker exec sonora-postgres pg_dump -U sonora -d sonora --clean --if-exists > sonora_pre_v2_backup.sql
```

### Start Services
```powershell
docker compose up -d --build
```

Verify health:
```powershell
Invoke-RestMethod http://localhost:8080/api/health
```

> **LAN access for Samsung phone**: Allow inbound TCP port `8080` in Windows Firewall on your private home Wi-Fi network, find your PC's LAN IP via `ipconfig`, and connect the Android app to `http://<PC-LAN-IP>:8080` in **Sync & Settings**.

---

## 2. Android Build & Samsung Installation

### Debug APK (Development / Direct Sideload)
```powershell
.\gradlew.bat :androidApp:assembleDebug
```
Output: `androidApp/build/outputs/apk/debug/androidApp-debug.apk`

Install to a connected Samsung phone (with USB Debugging enabled):
```powershell
adb devices
adb install -r androidApp\build\outputs\apk\debug\androidApp-debug.apk
```

### Release APK
```powershell
.\gradlew.bat :androidApp:assembleRelease
```
Output (unsigned): `androidApp/build/outputs/apk/release/androidApp-release-unsigned.apk`

> **Signing for personal release install**: Android requires release APKs to be signed before installation. Generate your own personal keystore with `keytool` and sign with Android Build-Tools `apksigner` (do not commit keystores or passwords to Git):
> ```powershell
> keytool -genkeypair -v -keystore sonora-personal.jks -alias sonora -keyalg RSA -keysize 2048 -validity 10000
> & "$env:ANDROID_HOME\build-tools\35.0.0\apksigner.bat" sign --ks sonora-personal.jks --out androidApp\build\outputs\apk\release\sonora-release-signed.apk androidApp\build\outputs\apk\release\androidApp-release-unsigned.apk
> ```

---

## 3. Windows Desktop Build & Launch

### Build Standalone Windows Distributable (`Sonora.exe`)
```powershell
.\gradlew.bat :desktopApp:createDistributable
```
Output: `desktopApp/build/compose/binaries/main/app/Sonora/Sonora.exe`

Run directly from that folder or copy the entire `Sonora` folder anywhere on your PC (no separate Java installation required).

### Optional Windows `.msi` Installer (requires WiX Toolset v3)
```powershell
.\gradlew.bat :desktopApp:packageMsi
```
Output: `desktopApp/build/compose/binaries/main/msi/Sonora-1.0.0.msi`

### Run Directly During Development
```powershell
.\gradlew.bat :desktopApp:run
```

---

## 4. Automated Verification

Run the full multi-module test suite (Shared Core + Shared Compose UI + Android Unit Tests + Windows Audio Engine + Spring Boot Backend):
```powershell
.\gradlew.bat :shared:ui:desktopTest :shared:core:desktopTest :shared:core:testDebugUnitTest :androidApp:testDebugUnitTest :desktopApp:test :backend:test --no-daemon
```

Optional live provider & end-to-end tests:
- Backend live provider audio verification: set `SONORA_LIVE_PROVIDER_TESTS=true` with `.env` loaded and run `.\gradlew.bat :backend:test --tests "*LiveProviderVerificationTest*"`.
- Desktop live E2E verification (Discover, Search, TrackDetail, Sync, and live Windows playback across Audius, Jamendo, and Internet Archive): start the backend (`docker compose up -d`) and run `$env:SONORA_LIVE_E2E_URL="http://127.0.0.1:8080"; .\gradlew.bat :desktopApp:test --tests "*LiveDesktopEndToEndTest*"`.
