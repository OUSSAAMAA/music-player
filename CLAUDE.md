# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Build & Run

**Build debug APK** (uses a pre-configured script that sets `JAVA_HOME` and `ANDROID_HOME`):
```bash
./build-debug.sh
```
Output: `app/build/outputs/apk/debug/app-debug.apk`

**Direct Gradle commands** (requires `JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64` and `ANDROID_HOME=$HOME/Android/Sdk`):
```bash
./gradlew :app:assembleDebug        # debug APK
./gradlew :app:assembleRelease      # release APK (minified via R8)
./gradlew :app:connectedDebugAndroidTest  # instrumented tests (device required)
./gradlew :app:testDebugUnitTest    # unit tests
./gradlew :app:lintDebug            # lint
```

**Install on connected device:**
```bash
adb install app/build/outputs/apk/debug/app-debug.apk
```

## Architecture

Single-module Android app. Package root: `com.musicplayer`.

**Layer overview:**

- `domain/model/` — plain data classes (`Song`). No Android dependencies.
- `data/` — `MediaStoreRepository` queries the device's `MediaStore` for audio files and handles deletion. Uses `Dispatchers.IO` for all queries.
- `player/` — `MusicService` extends `MediaSessionService` (Media3). It runs as a foreground service (`foregroundServiceType="mediaPlayback"`) and holds an injected `ExoPlayer` singleton. This keeps playback alive when the app is backgrounded.
- `di/` — single Hilt module (`AppModule`) providing the `ExoPlayer` singleton into `SingletonComponent`.
- `ui/` — Jetpack Compose UI split into:
  - `ui/library/` — song list with multi-select and delete. `LibraryViewModel` owns selection state and delegates delete to the repository.
  - `ui/player/` — `PlayerViewModel` connects to `MusicService` via `MediaController` (the client-side Media3 IPC handle). `NowPlayingSheet` is the full-screen player overlay; `MiniPlayer` is the persistent bottom bar shown when a song is loaded.
  - `ui/theme/` — dark-only Material3 color scheme (purple accent on black/near-black surfaces).
  - `ui/components/` — shared composables (e.g., `AlbumArt` via Coil).
- `MainActivity` — single activity; owns the `PlayerViewModel`, orchestrates `LibraryScreen` + `MiniPlayer` + `NowPlayingSheet` via `showFullPlayer` state.

**Key interaction between player and UI:**

`PlayerViewModel` does NOT inject `ExoPlayer` directly. Instead it builds a `MediaController` that connects to `MusicService` over IPC. The controller's `Player.Listener` drives `PlayerState` (a `StateFlow`). Playback position is polled every 500 ms via a coroutine loop because Media3 does not emit position as a flow.

**Delete flow on API 30+:**

`MediaStoreRepository.deleteSongs()` returns an `IntentSender`. `LibraryViewModel` emits it as a `LibraryEvent.RequestSystemDelete` one-shot event (via `SharedFlow`). `LibraryScreen` collects this and launches the system confirmation dialog via `ActivityResultContracts.StartIntentSenderForResult`.

## Key Dependencies

| Dependency | Purpose |
|---|---|
| Media3 ExoPlayer + Session | Audio playback & background service |
| Hilt | Dependency injection |
| KSP | Annotation processing for Hilt |
| Jetpack Compose + Material3 | UI |
| Coil | Album art image loading |

## Runtime Permissions

- API ≥ 33: `READ_MEDIA_AUDIO`
- API 26–32: `READ_EXTERNAL_STORAGE`
- `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_MEDIA_PLAYBACK` for background playback

`MainActivity` requests the appropriate permission on launch; `LibraryViewModel.loadSongs()` is called once at init and must be re-triggered manually after permission is granted (currently relies on the user tapping a song or re-opening the app).
