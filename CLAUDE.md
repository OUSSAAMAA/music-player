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
  - `data/db/` — Room DB (v3): playlists, `favorites` and `play_stats` (all keyed by MediaStore `_ID`). `MIGRATION_1_2` adds favorites, `MIGRATION_2_3` play stats; add a new migration for every schema change. minSdk 26 has no SQLite UPSERT: use insert-ignore + update (`PlayStatsDao.recordPlay`).
  - `SmartListsRepository` — Recently added (MediaStore `dateAdded`), Most played, Recently played (from `play_stats`, filled by `MusicService`).
  - `FavoritesRepository` — heart toggle + `favoriteSongs` (favorite ids joined with the live song list).
  - `data/youtube/` — YouTube audio download via NewPipeExtractor (JitPack). `YouTubeAudioSource` is pure JVM (extract best M4A stream, ranged chunk download) and unit-testable; `YouTubeDownloadRepository` is the app-wide download queue/state, plus YouTube search (YouTube Music "songs" or plain videos) and playlist downloads (optionally into an in-app playlist, kept in YouTube order via `addedAt`). `DownloadService` is a `dataSync` foreground service that only *watches* the queue: it keeps the process alive and shows progress, then posts a summary and stops. NewPipe rejects `watch?v=…&list=…` as a video, so links go through `YouTubeAudioSource.canonicalVideoUrl()` first. `Mp4TaggingOutputStream` embeds title/artist/album + the video thumbnail (square-cropped by `CoverArt`) as iTunes tags while streaming, so MediaStore and other apps show the poster and artist. Album = song title on purpose: MediaStore groups artwork by album.
- `player/` — `MusicService` extends `MediaSessionService` (Media3). It runs as a foreground service (`foregroundServiceType="mediaPlayback"`) and **creates and releases its own `ExoPlayer`** (do not make it a DI singleton: a destroyed service would hand a released player to the next instance, so playback silently fails until the process dies). The service also owns what must work with the UI closed:
  - **Resume**: `PlaybackStateStore` (SharedPreferences) saves queue ids/position/shuffle/repeat; `onCreate` restores the queue paused, and `onPlaybackResumption` serves headset/widget/system "play" after a reboot (`MediaButtonReceiver` is in the manifest for that).
  - **Sleep timer**: custom session command `SleepTimer.ACTION` (minutes, `OFF`, `END_OF_SONG`); state goes back to controllers as session extras (`SleepTimerState.from`). Fades out over 8 s, then pauses. End-of-song uses `pauseAtEndOfMediaItems`.
  - **Play counts**: one play after 30 s (or half a short song) per item start.
  - **Widget** (`widget/NowPlayingWidget`, RemoteViews): the service pushes updates; when it isn't running the widget draws the last saved song. Media3's `MediaButtonReceiver` ignores everything but play/pause when the service may be stopped, so prev/next use a short-lived `MediaController`.
- `di/` — single Hilt module (`AppModule`) providing the Room DB and `OkHttpClient`.
- `ui/` — Jetpack Compose UI split into:
  - `ui/library/` — song list with multi-select, delete, favorite. `LibraryViewModel` owns selection state and delegates delete to the repository.
  - `ui/favorites/`, `ui/download/` — Favorites tab and YouTube download tab (one field: search text or a video/playlist link; `PlaylistSheet` to confirm playlist downloads).
  - `ui/playlists/` — user playlists, plus smart-list cards on top that open `SmartListScreen`.
  - `ui/player/` — `PlayerViewModel` connects to `MusicService` via `MediaController` (the client-side Media3 IPC handle). `NowPlayingSheet` is the full-screen player overlay (with `SleepTimerSheet`); `MiniPlayer` is the persistent bottom bar shown when a song is loaded.
  - `ui/theme/` — dark-only Material3 color scheme (purple accent on black/near-black surfaces).
  - `ui/components/` — shared composables (`AlbumArt` via Coil; `SongRow` with heart + now-playing bars; `PlayShuffleHeader`; `EmptyState`).
- `MainActivity` — single activity (`singleTask`); owns the `PlayerViewModel`, 4 bottom tabs (Library, Favorites, Playlists, Download), `MiniPlayer` + `NowPlayingSheet` via `showFullPlayer` state. Handles `ACTION_SEND` text ("Share → Music Player" from YouTube) via `handleSharedText` (video → queued; playlist → shown on the Download tab for confirmation), and `DownloadService.ACTION_OPEN_DOWNLOADS` from the download notification.

**Key interaction between player and UI:**

`PlayerViewModel` does NOT inject `ExoPlayer` directly. Instead it builds a `MediaController` that connects to `MusicService` over IPC. Every command goes through `withController {}`, which suspends until the controller is connected and reconnects if the service died, so taps are never dropped. The controller's `Player.Listener.onEvents` drives `PlayerState` (a `StateFlow`) via `syncFrom()`, which also restores the UI when reopening the app mid-playback. Callers pass the queue explicitly (`playSong(song, queue)`). `MediaItem.mediaId` is the MediaStore id; the service's `onAddMediaItems` rebuilds the URI from `requestMetadata` because Media3 strips `localConfiguration` over IPC. Playback position is polled every 500 ms while playing.

**Delete flow on API 30+:**

`MediaStoreRepository.deleteSongs()` returns an `IntentSender`. `LibraryViewModel` emits it as a `LibraryEvent.RequestSystemDelete` one-shot event (via `SharedFlow`). `LibraryScreen` collects this and launches the system confirmation dialog via `ActivityResultContracts.StartIntentSenderForResult`.

## Localization (English + Arabic)

- All UI text lives in `res/values/strings.xml`; Arabic in `res/values-ar/strings.xml` (keep both in sync — lint's MissingTranslation catches gaps). Never hardcode text in composables; view models return typed messages (`PlayerMessage`, `DownloadError`, `@StringRes` ints) that the UI resolves.
- Counts use `plurals` (Arabic has zero/one/two/few/many/other) via `songCountText()`; numbers are passed as `%1$s` strings so digits stay Latin everywhere.
- RTL is on (`supportsRtl`). Wrap media seek bars/controls in `ForceLtr` (time isn't mirrored); use `capsLetterSpacing()` instead of fixed letter spacing (it breaks Arabic letter joining).
- In-app language picker (globe icon in Library) uses `AppCompatDelegate.setApplicationLocales` — that's why `MainActivity` is an `AppCompatActivity` with an AppCompat theme. `res/xml/locales_config.xml` lists languages for Android 13+ system settings.

## Key Dependencies

| Dependency | Purpose |
|---|---|
| Media3 ExoPlayer + Session | Audio playback & background service |
| Hilt | Dependency injection |
| KSP | Annotation processing for Hilt |
| Jetpack Compose + Material3 | UI |
| Coil | Album art image loading |
| AppCompat | Per-app language switching on all Android versions |
| NewPipeExtractor (JitPack) + OkHttp | YouTube stream extraction & download |
| desugar_jdk_libs_nio | Core library desugaring required by NewPipeExtractor |

## Runtime Permissions

- API ≥ 33: `READ_MEDIA_AUDIO`
- API 26–32: `READ_EXTERNAL_STORAGE`
- `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_MEDIA_PLAYBACK` for background playback
- `FOREGROUND_SERVICE_DATA_SYNC` for `DownloadService`; `POST_NOTIFICATIONS` (API 33+, asked once before the first download) for its progress notification
- `INTERNET` for YouTube downloads; `WRITE_EXTERNAL_STORAGE` (maxSdk 28) to save downloads on Android 8–9 (requested from the Download screen)

`MainActivity` requests the read permission on launch if missing; the grant callback calls `LibraryViewModel.loadSongs()` → `MediaStoreRepository.refresh()`.

## Known limitations

- Downloads are not persisted: if the process dies anyway (force stop, Android 15's 6 h/day `dataSync` limit), the queue is lost and has to be restarted.
- Play counts start from this version: Most played / Recently played are empty until songs are listened to.
- YouTube changes break extractors periodically; bump `newpipeExtractor` in `libs.versions.toml` (match the version the NewPipe app uses).
