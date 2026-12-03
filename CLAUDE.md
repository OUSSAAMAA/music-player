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
- `data/` — `MediaStoreRepository` queries the device's `MediaStore` for audio files, handles deletion, and saves downloads into `Music/MusicPlayer`. Its `songs` `SharedFlow` re-queries automatically via a `ContentObserver` (downloads, deletions, permission grant via `refresh()`). Uses `Dispatchers.IO` for all queries.
  - `data/db/` — Room DB (v2): playlists + `favorites` (keyed by MediaStore `_ID`). `MIGRATION_1_2` adds favorites; add a new migration for every schema change.
  - `FavoritesRepository` — heart toggle + `favoriteSongs` (favorite ids joined with the live song list).
  - `data/youtube/` — YouTube audio download via NewPipeExtractor (JitPack). `YouTubeAudioSource` is pure JVM (extract best M4A stream, ranged chunk download) and unit-testable; `YouTubeDownloadRepository` is the app-wide download queue/state.
- `player/` — `MusicService` extends `MediaSessionService` (Media3). It runs as a foreground service (`foregroundServiceType="mediaPlayback"`) and **creates and releases its own `ExoPlayer`** (do not make it a DI singleton: a destroyed service would hand a released player to the next instance, so playback silently fails until the process dies).
- `di/` — single Hilt module (`AppModule`) providing the Room DB and `OkHttpClient`.
- `ui/` — Jetpack Compose UI split into:
  - `ui/library/` — song list with multi-select, delete, favorite. `LibraryViewModel` owns selection state and delegates delete to the repository.
  - `ui/favorites/`, `ui/download/` — Favorites tab and YouTube download tab.
  - `ui/player/` — `PlayerViewModel` connects to `MusicService` via `MediaController` (the client-side Media3 IPC handle). `NowPlayingSheet` is the full-screen player overlay; `MiniPlayer` is the persistent bottom bar shown when a song is loaded.
  - `ui/theme/` — dark-only Material3 color scheme (purple accent on black/near-black surfaces).
  - `ui/components/` — shared composables (`AlbumArt` via Coil; `SongRow` with heart + now-playing bars; `PlayShuffleHeader`; `EmptyState`).
- `MainActivity` — single activity (`singleTask`); owns the `PlayerViewModel`, 4 bottom tabs (Library, Favorites, Playlists, Download), `MiniPlayer` + `NowPlayingSheet` via `showFullPlayer` state. Handles `ACTION_SEND` text ("Share → Music Player" from YouTube) by enqueueing a download and switching to the Download tab.

**Key interaction between player and UI:**

`PlayerViewModel` does NOT inject `ExoPlayer` directly. Instead it builds a `MediaController` that connects to `MusicService` over IPC. Every command goes through `withController {}`, which suspends until the controller is connected and reconnects if the service died, so taps are never dropped. The controller's `Player.Listener.onEvents` drives `PlayerState` (a `StateFlow`) via `syncFrom()`, which also restores the UI when reopening the app mid-playback. Callers pass the queue explicitly (`playSong(song, queue)`). `MediaItem.mediaId` is the MediaStore id; the service's `onAddMediaItems` rebuilds the URI from `requestMetadata` because Media3 strips `localConfiguration` over IPC. Playback position is polled every 500 ms while playing.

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
| NewPipeExtractor (JitPack) + OkHttp | YouTube stream extraction & download |
| desugar_jdk_libs_nio | Core library desugaring required by NewPipeExtractor |

## Runtime Permissions

- API ≥ 33: `READ_MEDIA_AUDIO`
- API 26–32: `READ_EXTERNAL_STORAGE`
- `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_MEDIA_PLAYBACK` for background playback

- `INTERNET` for YouTube downloads; `WRITE_EXTERNAL_STORAGE` (maxSdk 28) to save downloads on Android 8–9 (requested from the Download screen)

`MainActivity` requests the read permission on launch if missing; the grant callback calls `LibraryViewModel.loadSongs()` → `MediaStoreRepository.refresh()`.

## Known limitations

- Downloaded files carry no embedded tags, so MediaStore reports their artist as `<unknown>` (title is right because it's the file name). Fix would be writing an MP4 `udta/meta/ilst` box into the moov before saving.
- Downloads run in a singleton coroutine scope, not a foreground service: they stop if Android kills the process.
- YouTube changes break extractors periodically; bump `newpipeExtractor` in `libs.versions.toml` (match the version the NewPipe app uses).
