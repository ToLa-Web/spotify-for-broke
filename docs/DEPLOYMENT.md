# Sonora — Installation, Build & Deployment Guide

This guide covers building, installing, testing, and deploying **Sonora** across:
1. **Samsung Android Phone** (Primary target — Media3 ExoPlayer + MediaSessionService)
2. **Windows PC Desktop App** (Installable Compose Desktop app)
3. **Personal Spring Boot + PostgreSQL Backend** (Docker Compose + local/NAS audio storage)

---

## Prerequisites

| Component | Required For | Version |
|---|---|---|
| **JDK 21 (Eclipse Temurin)** | All Gradle builds & Windows `jpackage` | 21 LTS |
| **Android SDK (API 35)** | Android APK build & `adb` install | Platform 35, Build-Tools 35.0.0 |
| **Docker & Docker Compose** | Backend + PostgreSQL deployment | Docker Engine 24+ / Docker Desktop |
| **WiX Toolset v3** *(optional)* | Building Windows `.msi` / `.exe` installers | WiX 3.11+ (`createDistributable` works without WiX) |

> On this workstation, Temurin JDK 21 is installed at `%USERPROFILE%\.jdks\temurin-21` and Android SDK 35 is installed at `%LOCALAPPDATA%\Android\Sdk`.

Set your PowerShell session environment variables before running Gradle if not in global `PATH`:

```powershell
$env:JAVA_HOME = "$env:USERPROFILE\.jdks\temurin-21"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:PATH = "$env:JAVA_HOME\bin;$env:ANDROID_HOME\platform-tools;$env:PATH"
```

---

## 1. Deploy the Backend & PostgreSQL (Docker Compose)

### Configure your Audio Library / NAS Directory
1. Copy `.env.example` to `.env`:
   ```powershell
   Copy-Item .env.example .env
   ```
2. Edit `.env` and set:
   - `POSTGRES_PASSWORD` — a strong database password
   - `SONORA_JWT_SECRET` — a long random string (32+ characters)
   - `HOST_MEDIA_DIR` — path to your music folder or mounted NAS share (e.g. `D:/Music` on Windows, or `/mnt/nas/music` on Linux/TrueNAS/Synology).

### Start with Docker Compose
```powershell
docker compose up -d --build
```

Verify the server is healthy:
```powershell
curl.exe http://localhost:8080/api/health
```
Expected response:
```json
{"status":"UP","service":"sonora-backend","timestamp":...}
```

### Running the Backend Locally without Docker (Development)
If you already run PostgreSQL 16 locally:
```powershell
$env:SPRING_DATASOURCE_URL = "jdbc:postgresql://localhost:5432/sonora"
$env:SPRING_DATASOURCE_USERNAME = "sonora"
$env:SPRING_DATASOURCE_PASSWORD = "your_password"
$env:SONORA_MEDIA_DIR = "C:\Users\$env:USERNAME\Music"
.\gradlew.bat :backend:bootRun
```

> **LAN Firewall Note (for Samsung Phone streaming):** Allow inbound TCP port `8080` on your Windows/Linux host firewall so your Samsung phone on the same Wi-Fi network can reach `http://<YOUR-PC-LAN-IP>:8080`. Find your LAN IP on Windows with `ipconfig` (IPv4 Address).

---

## 2. Build & Install on Samsung Android Phone

### Build the APK
```powershell
.\gradlew.bat :androidApp:assembleDebug
```
Output APK:
`androidApp/build/outputs/apk/debug/androidApp-debug.apk`

For a signed release build, configure a keystore in `androidApp/build.gradle.kts` and run `.\gradlew.bat :androidApp:assembleRelease`.

### Install on Real Samsung Galaxy Hardware via USB (`adb`)
1. On your Samsung phone: **Settings → About phone → Software information → tap Build number 7 times** to enable **Developer options**.
2. Open **Settings → Developer options → enable USB debugging**.
3. Connect the phone to your Windows PC via USB and approve the RSA debugging prompt on the phone screen.
4. Verify connection and install:
   ```powershell
   adb devices
   adb install -r androidApp\build\outputs\apk\debug\androidApp-debug.apk
   ```
5. Launch **Sonora** on your Samsung phone.

### Android Hardware Verification Checklist
- **Local Import**: Open **Library → Import** to pick MP3/FLAC/WAV/OGG/M4A files via Android Storage Access Framework, or tap **Scan Device Music** to index your phone's MediaStore library with album cover art.
- **Background Playback**: Play a song, press the Home button or lock your screen. Audio continues smoothly via `SonoraPlaybackService` (`MediaSessionService` foreground service).
- **Samsung One UI Lock Screen & Media Notification**: Pull down the notification shade or wake the lock screen to verify album artwork, track title/artist, play/pause, previous/next, and scrubber work natively.
- **Bluetooth Headphones (Galaxy Buds / Over-Ear)**: Test headset play/pause, double-tap next, triple-tap previous, and confirm playback pauses automatically when Bluetooth headphones disconnect (`handleAudioBecomingNoisy`).
- **Position Persistence**: Pause mid-song, swipe Sonora away from Recents, reopen it — your exact track, queue, and timestamp are restored.
- **Cross-Device Sync**: Open **Sync**, enter `http://<YOUR-PC-LAN-IP>:8080`, sign in / create account, tap **Sync Now**, and stream songs stored on your server/NAS with full seeking (HTTP `206 Partial Content`).

---

## 3. Build & Install on Windows PC

### Run Directly During Development
```powershell
.\gradlew.bat :desktopApp:run
```

### Build Standalone Windows Application Bundle (`Sonora.exe` + Bundled Runtime)
```powershell
.\gradlew.bat :desktopApp:createDistributable
```
Output executable:
`desktopApp/build/compose/binaries/main/app/Sonora/Sonora.exe`

You can copy the entire `Sonora` folder anywhere (e.g., `%LOCALAPPDATA%\Programs\Sonora`) and pin `Sonora.exe` to your Windows Start Menu or Taskbar — no Java installation required on target PCs!

### Build Windows `.msi` or `.exe` Installer
1. Install **WiX Toolset v3** (`winget install WiXToolset.WiXToolset` or download from wixtoolset.org) and add it to `PATH`.
2. Build the installer:
   ```powershell
   .\gradlew.bat :desktopApp:packageMsi
   # or
   .\gradlew.bat :desktopApp:packageExe
   ```
   Output installer: `desktopApp/build/compose/binaries/main/msi/Sonora-1.0.0.msi`

### Windows Keyboard Shortcuts
| Shortcut | Action |
|---|---|
| `Space` | Play / Pause |
| `Ctrl + Right` / `Ctrl + Left` | Next / Previous track |
| `Right` / `Left` | Seek +5s / -5s |
| `Up` / `Down` | Volume +5% / -5% |
| `M` | Mute / Unmute |
| `S` / `R` | Toggle Shuffle / Cycle Repeat |
| `L` | Like / Unlike current song |
| `Q` | Toggle Up Next Queue drawer |
| `F` / `Esc` | Toggle / Exit Full-Screen Now Playing |
| `Ctrl + K` | Jump to Search |

---

## 4. Running Automated Tests

Run all unit & integration tests across KMP core, Windows audio engine, and Spring Boot backend:
```powershell
.\gradlew.bat :shared:core:desktopTest :desktopApp:test :backend:test
```
