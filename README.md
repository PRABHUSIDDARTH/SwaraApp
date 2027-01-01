<div align="center">

# Swara

**An offline-first music player for Android and desktop, with on-device vocal removal.**

[![Android CI](https://github.com/PRABHUSIDDARTH/SwaraApp/actions/workflows/gradle.yml/badge.svg)](https://github.com/PRABHUSIDDARTH/SwaraApp/actions/workflows/gradle.yml)
![Android](https://img.shields.io/badge/Android-7.0%2B%20(API%2024)-3DDC84?logo=android&logoColor=white)
![Version](https://img.shields.io/badge/version-2.1-informational)
[![License](https://img.shields.io/badge/license-Apache%202.0-blue.svg)](LICENSE)

</div>

---

## Overview

Swara plays the music already on your device without an account or an internet connection. Optional cross-platform access lets devices you authorize browse and play shared songs over local Wi-Fi. The repository contains the Android app, a desktop app, shared sharing code, and the vocal-removal model:

| Component | Path | Stack |
| --- | --- | --- |
| Android app | [`app/`](app) | Java (no Kotlin), Jetpack Media3, Room, Navigation, Glide |
| Desktop app | [`desktop/`](desktop) | Java 17, Swing, mpv, FFmpeg, ONNX Runtime |
| Shared code | [`shared/`](shared) | Java, the encrypted local-network protocol used by both apps |
| Korokae model | [`ml/korokae/`](ml/korokae) | PyTorch training and export of the on-device vocal-removal network |

## Features

- **Local library.** Songs, albums, and artists, indexed from MediaStore and refreshed automatically when files are added or removed. Clips under 30 seconds are hidden by default (configurable in Settings).
- **Korokae karaoke mode.** A small streaming neural network strips vocals in real time inside the audio pipeline. It renders no files and adds about 23 ms of latency.
- **Karaoke matching.** Swara detects when a library already contains a karaoke or instrumental version of a track.
- **Playlists.** Create, edit, and reorder playlists. Artwork comes from a custom photo or an automatic 2x2 collage of the playlist's songs.
- **Playlist portability.** On Android, match songs from a public or unlisted YouTube Music playlist to your local library using a YouTube Data API key. On desktop, import M3U, M3U8, CSV, or Spotify account-data exports with a match preview. Both can export playlists as CSV.
- **Downloads (Android 10+ preview).** In Library → Songs, tap the download icon to open Downloads. Use **New download** for a YouTube or YouTube Music video link for audio you own or have permission to download. Downloads shows the current transfer, retry options, and completed MP3s in `Music/Swara` with Play and Edit song info actions. The preview bundles the [yt-dlp Android wrapper and FFmpeg](https://github.com/yausername/youtubedl-android). Review the bundled components' distribution terms before releasing the preview APK publicly.
- **Queue and playback.** Drag to reorder, swipe to remove, play next, shuffle, repeat, and a sleep timer with presets or an end-of-song option. The queue and position are restored after the app is closed.
- **Lyrics and audio details.** Android Now Playing supports synced LRC and embedded lyrics, editable LRCLIB search, and lyrics pasted or imported for offline use. It also offers playback speed, silence skipping, and audio format diagnostics. The standard Now Playing screen can use a muted local video as motion artwork.
- **Favorites and history.** Favorites plus a recently played list.
- **Search.** Results update as you type and cover songs, albums, artists, and playlists.
- **Background playback.** Lock-screen, notification, and headset controls (Media3 `MediaSessionService`).
- **Home-screen widgets.** Horizontal and vertical player widgets with artwork, seek, and +/-15 s skip.
- **Themes.** Eight color themes (Swara, Midnight, Lavender, Champagne, Rose, Ocean, Forest, Off-White), each with light, dark, and system modes. Swara calls this design style "Liquid Glass".
- **Vibe Mode.** Starts from the mood of the song you're playing and lifts it gently, song by song. Mood is estimated on the device from the audio itself.
- **Autoplay.** When the queue runs out, Swara keeps the music going with songs from your library that fit what you're hearing.
- **"For you" mixes.** Mixes on Home built from your own library and listening habits. They are computed on the device, and nothing leaves it.
- **Swara Wrapped.** Monthly and yearly recaps of your listening: minutes, top songs, artists and album, mood mix, habits, discoveries, and a listening personality. The recaps play as story slides you can share as images or save as a short video. A stats screen on Home shows this month, this year, or all time whenever you like. Everything is counted on the device.
- **Listening history backup.** Settings can save your Wrapped history to a file and restore it on a new phone. Songs are matched by title and artist.
- **Metadata editing.** Edit song tags and artwork from inside the app.

## Desktop app

![Swara desktop library and player](website/assets/desktop-library.webp)

![A Wrapped page](website/assets/desktop-wrapped.webp)

- **Player.** Sidebar navigation, a bottom player bar with the phone app's icons, and an expanded view with a spinning artwork disc and progress ring. Esc closes it. Ctrl with `+`, `-` or `0` changes the text size.
- **Mini player.** A small floating window with seek and transport controls, and a pin that keeps it on every workspace (Hyprland, or X11 desktops with `wmctrl`).

  ![Mini player](website/assets/desktop-mini.webp)
- **Library.** Folder playback, search that tolerates typos, favorites, playlists, queue, equalizer, sleep timer, track-level ReplayGain, Vibe and Korokae.
- **Your phone from the PC.** After pairing once, **Connect phone** reconnects without a code. The sidebar shows what the phone is playing and controls it. PC playback stays independent.
- **Phone playlists.** View, create, rename, delete, and add or remove songs from the PC. Changes are saved on the phone.
- **Wrapped.** One page per story, moved through with arrows: intro track, minutes, song journeys, top songs, artists and albums where known, sound status, listening hour and a summary. Listening on the PC and a paired phone is combined.

## Architecture

The app uses MVVM with a repository layer. All playback state lives in one Media3 service, and the UI observes it through `LiveData`.

```
UI (Fragments, Adapters, Widgets)
        |  observes LiveData
ViewModels (Playback, Library, Playlist, Favorites)
        |                         |
MediaController            Repositories
        |                         |
SwaraPlaybackService       Room AppDatabase (schema v7)
(ExoPlayer + Korokae       MediaStore ContentResolver
 AudioProcessor)           Artwork stores
```

| Package | Responsibility |
| --- | --- |
| `data` | Room database, DAOs, repositories, preferences, artwork storage |
| `domain` | Models such as `Song`, `Album`, `Artist`, and `ColorTheme` |
| `service` | `SwaraPlaybackService` (Media3 `MediaSessionService`) |
| `korokae` | `KorokaeEngine`, model loader, and Media3 `AudioProcessor` |
| `ui` | Fragments, adapters, view models, and the theme system |
| `widget` | Home-screen App Widget providers |
| `util` | Shared helpers |

### Korokae model

| Item | Detail |
| --- | --- |
| Transform | STFT with an N_FFT of 1024, a hop of 512, and a sqrt-Hann window |
| Network | Linear 513 to 256 with ReLU, a two-layer causal GRU(256), then Linear 256 to 513 with a sigmoid mask |
| Asset | `app/src/main/assets/models/korokae_v1.bin`, a "KRK1" header followed by float32 LE weights |

[`MODEL_LICENSE.md`](app/src/main/assets/models/MODEL_LICENSE.md) covers the Korokae weights, which carry non-commercial MUSDB18 terms. The recommender behind Vibe Mode ships no trained weights; it adapts to your listening on the device.

A parity fixture lets the Java tests check that the engine matches PyTorch. To retrain the model, follow [ml/korokae/README.md](ml/korokae/README.md).

## Getting Started

### Prerequisites

| Target | Requirements |
| --- | --- |
| Android | JDK 17, Android SDK 36, and a device or emulator on API 24 or later |
| Desktop | JDK 17 or newer, `mpv`, `ffmpeg` |
| Model training | Python 3, `torch`, `numpy`, and `ffmpeg` |

### Build

```bash
git clone https://github.com/PRABHUSIDDARTH/SwaraApp.git
cd SwaraApp

./gradlew testDebugUnitTest      # run the JVM unit tests
./gradlew assembleDebug          # build the debug APK
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Linux and Windows

The desktop app is tested on Linux; the current version has not been tried on Windows. `desktop/install-linux.sh` installs it into your applications menu.

Install a JDK 17 or newer with `keytool` and add `mpv` and `ffmpeg` to PATH. Run `./gradlew :desktop:run` on Linux or `gradlew.bat :desktop:run` on Windows. `:desktop:installDist` generates launch scripts under `desktop/build/install/desktop/bin/`.

For testers, run `./gradlew :desktop:distZip` (or `gradlew.bat :desktop:distZip` on Windows) and share `desktop/build/distributions/desktop.zip`. Extract the whole ZIP, then run `desktop/bin/desktop` on Linux or `desktop\bin\desktop.bat` on Windows. Testers need the same Java, mpv, and FFmpeg prerequisites. Use a matching Android build when testing cross-platform playback.

- Open a music folder and double-click a track to play it. Select **Vibe** to queue songs that sound similar to the current or selected track.
- Connect both devices to the same local Wi-Fi network or a hotspot you have already started. On Android, open **Settings → Cross-platform access**. On either device, start sharing, pick its local IP address, and enter the displayed IP address and eight-digit pairing code in the other device’s **Browse phone library** or **Browse PC library** action. The session remains available until sharing stops. A computer paired with your phone can reconnect later without the code whenever sharing is on; **Forget computers** in the phone’s pairing dialog revokes all of them. After five failed attempts, restart sharing to generate a new code. Android sharing runs in the background until you select **Stop sharing** in the sharing notification or in Cross-platform access. Local playback on either device is independent of sharing.
- Choose a remote track to stream it as it arrives. Seek works when the source reports the audio size. Desktop Korokae still prepares a temporary audio file before playing. Android can also ask the PC to find similar songs in its shared library. Use **Output** on desktop or the Android volume output picker to play a shared song on its source device. To send a song stored on the current device, keep sharing enabled on both devices and pair with the destination. The local Wi-Fi mode operates without a cloud service or internet connection.

On desktop, click **Hey Swara** to give a voice command and right-click it to choose a speech language. For Android voice, **Settings → Voice recognition language** selects bundled Moonshine English or bundled Whisper for Indian English, Hindi, Tamil, Telugu, Kannada, or Malayalam. Both use on-device ONNX inference on supported Android versions and do not need a system language pack. Start a command by tapping the microphone.

## Testing and CI

| Workflow | Runner | Steps |
| --- | --- | --- |
| [`gradle.yml`](.github/workflows/gradle.yml) | Ubuntu, JDK 17 | Merged manifest privacy check, unit tests, debug APK, Android lint |

The tests cover queue and shuffle logic, search, playlists and artwork resolution, theme contrast, widgets, seek math, and Korokae engine parity.

## Project Structure

```
SwaraApp/
|-- app/src/
|   |-- main/             Java sources, resources, Korokae model asset
|   `-- test/             JVM unit tests and Korokae parity fixture
|-- desktop/              Desktop app
|-- shared/               Code used by both apps
|-- website/              Static project page
|-- gradle/               Gradle wrapper and version catalog
|-- ml/korokae/           Model training, data preparation, and export
|-- docs/                 Documentation assets
`-- .github/workflows/    Android CI
```

## Permissions

| Permission | Purpose |
| --- | --- |
| `READ_MEDIA_AUDIO` / `READ_EXTERNAL_STORAGE` | Read the local music library. Which one is used depends on the API level. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Keep playback running in the background |
| `POST_NOTIFICATIONS` | Show the media notification, and one notice when a new Wrapped recap is ready, on Android 13 and later |
| `WAKE_LOCK` | Keep playback going while the screen is off |

Local file playback requires no network. Android uses the `INTERNET` permission for local device sharing and when the user requests an online integration. See [Offline privacy](docs/offline-privacy.md) and the [release notes](docs/release-notes.md).

## Contributing

1. Fork the repository and create a feature branch.
2. Keep the code in Java.
3. Before opening a pull request, run `./gradlew testDebugUnitTest`.
4. Write commit messages in the [Conventional Commits](https://www.conventionalcommits.org/) format, for example `fix(player): ...` or `feat(widget): ...`.

## License

Swara is licensed under the [Apache License 2.0](LICENSE).

The Korokae model is trained on MUSDB18, which is licensed for research use only. Check its terms before you distribute a model trained on it for commercial use.
