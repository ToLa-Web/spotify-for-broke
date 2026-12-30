# Sonora — System Architecture & Technical Design

**Sonora** is a personal, self-hosted music streaming and local playback ecosystem built with **Kotlin Multiplatform**, **Compose Multiplatform**, **Android Media3 ExoPlayer**, **Spring Boot**, and **PostgreSQL**.

---

## 1. Brand & UX Identity

- **Brand Name**: Sonora (100% original branding; no Spotify logos, wordmarks, or proprietary assets).
- **Package / Application ID**: `com.sonora.music`
- **Visual Language**: Deep obsidian dark palette (`#0A0B0F` background, `#12141C` primary surface, `#1A1D28` elevated cards, `#00D4AA` Aurora Teal primary accent, `#7C6CFF` Electric Violet secondary accent).
- **Dynamic Now Playing**: Extracts dominant palette colors from the active track's album artwork to paint a subtle atmospheric radial backdrop behind controls.
- **Adaptive Form Factors**:
  - **Android (Samsung Galaxy — Primary)**: One-handed thumb-first layout with bottom navigation bar, persistent docked mini-player above the nav bar, full-screen Now Playing sheet with bottom-clustered transport controls, and modal bottom sheets for Queue, Playlist selection, and Track actions.
  - **Windows Desktop (Secondary)**: Left sidebar navigation + pinned playlists, responsive grid & dense track tables, full-width bottom playback bar with inline volume control, collapsible right-hand Queue drawer, expandable Theater/Full-Screen Now Playing view, and comprehensive keyboard shortcuts.

---

## 2. High-Level Architecture

```
┌────────────────────────────────────────────────────────────────────────────┐
│                            SHARED KMP CORE                                 │
│  (:shared:core)                                                            │
│  Domain Models • SQLite Local DB • PlaybackCoordinator & QueueManager      │
│  LibraryRepository • SearchEngine • Ktor API Client • LWW SyncEngine       │
└───────────────────┬────────────────────────────────────┬───────────────────┘
                    │                                    │
┌───────────────────▼────────────────────┐  ┌────────────▼───────────────────┐
│         SHARED COMPOSE UI              │  │       SHARED COMPOSE UI        │
│  (:shared:ui — Adaptive Compact Mode)  │  │  (:shared:ui — Adaptive Wide)  │
└───────────────────┬────────────────────┘  └────────────┬───────────────────┘
                    │                                    │
┌───────────────────▼────────────────────┐  ┌────────────▼───────────────────┐
│       ANDROID APP (:androidApp)        │  │     WINDOWS APP (:desktopApp)  │
│  • Media3 ExoPlayer                    │  │  • JvmAudioEngine              │
│  • MediaSessionService (FGS)           │  │    (WAV/MP3/FLAC/OGG + HTTP)   │
│  • Lock-screen & Media Notification    │  │  • Keyboard Shortcuts          │
│  • Bluetooth AVRCP & Becoming Noisy    │  │  • JAudioTagger Folder Import  │
│  • MediaStore + SAF Audio Importer     │  │  • jpackage Windows Installer  │
└───────────────────┬────────────────────┘  └────────────┬───────────────────┘
                    │          HTTPS / REST + JWT        │
                    │     HTTP Range (206) Streaming     │
                    └─────────────────┬──────────────────┘
                                      │
┌─────────────────────────────────────▼──────────────────────────────────────┐
│                   SPRING BOOT REST API (:backend)                          │
│  • Spring Security 6 + Stateless JWT Auth (BCrypt)                         │
│  • RFC 7233 HTTP Range Streaming (/api/stream/{trackId})                   │
│  • Library Scanner & Audio Upload (JAudioTagger metadata + cover art)      │
│  • Delta Cross-Device Sync API (/api/sync)                                 │
│  • Flyway-managed PostgreSQL Schema                                        │
└───────────────────┬────────────────────────────────────┬───────────────────┘
                    │                                    │
       ┌────────────▼────────────┐          ┌────────────▼────────────┐
       │     PostgreSQL 16       │          │  Filesystem / NAS Mount │
       │  Users, Tracks, Likes,  │          │  SONORA_MEDIA_DIR       │
       │  Playlists, History,    │          │  (MP3, FLAC, WAV, OGG,  │
       │  Playback State         │          │   M4A + Cover Art Cache)│
       └─────────────────────────┘          └─────────────────────────┘
```

---

## 3. Module Breakdown

| Module | Targets | Responsibility |
|---|---|---|
| `:shared:core` | Android, JVM Desktop | Immutable domain models, cross-platform SQLite persistence (`LocalDatabase`), `QueueManager`, `PlaybackCoordinator` (state machine + position persistence), `LibraryRepository`, `SearchEngine`, `SonoraApiClient` (Ktor), `SyncEngine`. |
| `:shared:ui` | Android, JVM Desktop | Compose Multiplatform dark design system, original vector logo & icons, artwork decoding + dynamic palette extractor, adaptive layout shell, Home, Search, Library, Album/Artist/Playlist detail views, Full-Screen Now Playing, Queue, and Settings/Sync screens. |
| `:androidApp` | Android (minSdk 26, targetSdk 35) | `SonoraPlaybackService` (`MediaSessionService` + `ExoPlayer`), `AndroidAudioPlayerController` (`MediaController` bridge), `AndroidLocalAudioImporter` (MediaStore + SAF), runtime permissions, Samsung One UI media notification & Bluetooth controls. |
| `:desktopApp` | Windows JVM (JDK 21) | Compose Desktop window host, global keyboard shortcuts, `JvmAudioEngine` (WAV, MP3, FLAC, OGG local & HTTP Range streaming with seeking & volume), `DesktopLocalAudioImporter` (recursive folder/file picker + JAudioTagger), Windows installer packaging (`packageMsi`/`packageExe`/`createDistributable`). |
| `:backend` | JVM (Spring Boot 3.4, JDK 21) | REST API, JWT authentication & authorization, Flyway PostgreSQL schema, configurable filesystem/NAS audio scanner & upload, RFC 7233 HTTP Range streaming (`206 Partial Content`), cover art endpoint, and cross-device sync endpoint. |

---

## 4. Data Model

### Core Entities
- **Track**: `id`, `remoteId`, `title`, `artist`, `album`, `albumArtist`, `genre`, `trackNumber`, `year`, `durationMs`, `format` (`MP3`, `FLAC`, `WAV`, `OGG`, `M4A`), `bitrateKbps`, `sampleRateHz`, `sourceType` (`LOCAL`, `REMOTE`), `localUri`, `streamUrl`, `coverArtPath`, `contentHash`, `addedAt`, `fileSizeBytes`.
- **Album / Artist**: Derived views aggregated from tracks (with artwork inheritance and track/duration totals).
- **Playlist**: `id`, `name`, `description`, `trackIds` (ordered), `createdAt`, `updatedAt`, `deletedAt` (tombstone).
- **LikedTrack**: `trackId`, `likedAt`, `updatedAt`, `deletedAt` (tombstone for cross-device unlikes).
- **PlaybackHistoryEntry**: `id`, `trackId`, `playedAt`.
- **PersistedPlaybackState**: `currentTrackId`, `queueTrackIds`, `positionMs`, `shuffleEnabled`, `repeatMode`, `volume`, `updatedAt`, `deviceId`.

---

## 5. Audio Playback & State Lifecycle

1. **Unified Coordinator (`PlaybackCoordinator`)**:
   - Owns the reactive `StateFlow<PlaybackSnapshot>` consumed by `:shared:ui`.
   - Manages ordered queue, shuffle permutation (preserving original queue order so turning shuffle off restores order), repeat modes (`OFF`, `ALL`, `ONE`), and history logging.
   - Delegates actual audio decoding and output to the platform `AudioPlayerController`.
   - Periodically snapshots playback position (every 5 seconds while playing, plus immediately on pause, seek, track change, and app shutdown) into local SQLite so playback resumes seamlessly.
2. **Android Background Playback (`SonoraPlaybackService`)**:
   - Extends `androidx.media3.session.MediaSessionService` declared with `android:foregroundServiceType="mediaPlayback"`.
   - Builds `ExoPlayer` with `AudioAttributes(USAGE_MEDIA, CONTENT_TYPE_MUSIC)`, `handleAudioFocus = true`, and `handleAudioBecomingNoisy = true`.
   - Uses a custom `DefaultHttpDataSource.Factory` that attaches the authenticated `Authorization: Bearer <jwt>` header for remote tracks while seamlessly playing local `content://` and `file://` URIs.
   - Exposes `MediaSession` so Samsung lock screen, One UI Now Bar / media notification, Android Auto, and Bluetooth headset AVRCP buttons control playback natively even when the Activity is closed.
3. **Windows Desktop Playback (`JvmAudioEngine`)**:
   - Decodes audio to 16-bit signed stereo PCM and writes to `javax.sound.sampled.SourceDataLine`.
   - Supports **WAV** (native Java Sound), **MP3** (`mp3spi`), **FLAC** (`jflac-codec`), and **OGG Vorbis** (`vorbisspi`).
   - Streams remote tracks via authenticated HTTP requests supporting `Range: bytes=...` into a local seekable ring/temp stream cache so seeking and scrubbing work smoothly over LAN/NAS.
   - Implements real-time smooth volume attenuation (`0.0f..1.0f`) and mute directly on the PCM sample pipeline (guarantees volume works across all Windows audio drivers).

---

## 6. REST API & Cross-Device Synchronization

### Endpoints
| Method & Path | Auth | Purpose |
|---|---|---|
| `POST /api/auth/register` | Public | Register a personal account and receive JWT |
| `POST /api/auth/login` | Public | Authenticate with username/email + password |
| `GET /api/auth/me` | Bearer | Fetch current user profile |
| `GET /api/tracks` | Bearer | List user's server library tracks (with optional `?q=` search) |
| `POST /api/tracks/upload` | Bearer | Upload audio file (MP3/FLAC/WAV/OGG/M4A) to NAS/filesystem & index metadata |
| `POST /api/library/scan` | Bearer | Scan configured `SONORA_MEDIA_DIR` filesystem/NAS directory for new/updated tracks |
| `GET /api/stream/{trackId}` | Bearer | Stream audio with full HTTP `Range` (`206 Partial Content` / `200 OK`) support |
| `GET /api/tracks/{trackId}/cover` | Bearer | Retrieve extracted/cached cover artwork image |
| `GET /api/playlists` | Bearer | List active playlists |
| `POST /api/playlists` | Bearer | Create playlist |
| `PUT /api/playlists/{id}` | Bearer | Update playlist metadata or ordered tracks |
| `DELETE /api/playlists/{id}` | Bearer | Soft-delete playlist (tombstone propagated via sync) |
| `POST /api/sync` | Bearer | Bidirectional delta sync for liked songs, playlists, history, playback state, and server tracks |
| `GET /api/health` | Public | Container healthcheck endpoint |

### Conflict Resolution Strategy
- **Liked Songs**: Last-Write-Wins (LWW) using UTC epoch milliseconds (`updatedAt`). Unliking sets `deletedAt = updatedAt`, ensuring an unlike on Android removes the like on Windows (and vice versa).
- **Playlists**: LWW on `updatedAt` per playlist UUID, including `deletedAt` tombstones and ordered `trackIds`.
- **Playback History**: Append-only set deduplicated by `(trackId, playedAt)`.
- **Last Playback Position**: LWW on `updatedAt` across devices so pausing on Samsung Android and syncing on Windows lets you resume where you left off.
- **Track Matching**: Local and remote tracks link via `remoteId` or SHA-256 `contentHash`, enabling playlists and likes to work seamlessly across local copies and streamed server tracks.
