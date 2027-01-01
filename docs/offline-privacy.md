# Offline privacy

Local playback and voice commands run offline. On Android 13 and later, voice commands use the
phone's on-device speech recogniser when it has one, and give it the titles and artists in your
library so it can spell them; otherwise Swara's bundled model is used.

"Hey Swara" (Settings, off by default) keeps the microphone on, also with the screen off, behind a
permanent notification. Each thing it hears is read by the on-device recogniser and ignored unless it
starts with the wake phrase or follows it. Nothing is saved or sent. Optional cross-platform sharing uses an encrypted
connection between paired devices over local Wi-Fi or a phone hotspot. The Android
`INTERNET` permission allows the IP sockets used by sharing. A router with an internet
connection, mobile data, and a cloud service are unnecessary for local sharing.

The Lyrics screen can look up a track manually with LRCLIB. Swara asks before
sending the track's title, artist, and, when available, album and duration to
LRCLIB over HTTPS. This lookup does not require an account and only runs when
requested. Pasting or importing lyrics for a track stores them on the device for
offline use. Desktop playlist file import and playlist export are available offline.

Using **Import YouTube Music playlist link** sends the selected playlist ID and the
entered YouTube Data API key to Google. Swara uses the key in memory for that
import. Track matching runs locally. Opening an item in YouTube Music hands
the link to the user's chosen Android app.

ListenBrainz scrobbling is off initially. When enabled, Swara sends qualifying
local tracks' title, artist, optional album, and playback start time to
ListenBrainz. Those listens may appear publicly on the account. The token is
encrypted with Android Keystore and stored outside app backups. Validation and
listen submission send it only to the ListenBrainz API. Disabling scrobbling
removes the saved token and leaves Swara's local history available.

**Play HTTPS audio** connects to the destination selected by the user. Swara
keeps the URL in memory for that session and omits it from saved queues and
playback diagnostics. These streams do not contribute to local history or
ListenBrainz.

**Download from link** sends the selected video ID to YouTube through the
bundled yt-dlp engine when the user taps Download. Swara converts the audio on
the device and saves the MP3 in `Music/Swara` for offline playback.

Android libraries can add permissions and startup components through manifest merging. ONNX Runtime
previously added the internet permission and a startup component for Microsoft telemetry. Swara now
declares the socket permission itself for local sharing and keeps the telemetry safeguards below.

## Safeguards

| Safeguard | Where |
| --- | --- |
| Remove the ONNX Runtime telemetry provider and the unused `ACCESS_NETWORK_STATE` permission | `app/src/main/AndroidManifest.xml` |
| Set `ORT_DISABLE_TELEMETRY=1` before any ONNX Runtime code runs | `SwaraApplication.attachBaseContext` |
| Fail the build on an unapproved permission or any `ai.onnxruntime.` component | `verifyMergedManifests` Gradle task, also run in CI |
| Check the installed app's permissions and telemetry settings | `OfflinePrivacyTest` instrumented test |

## Android 10: restart after updating

This historical check applied to the previous build that removed the socket permission.

**What happens:** after updating from a version that had the internet permission, the app on
Android 10 can still open network connections until the device restarts. The updated app no longer
lists the permission. A likely explanation is that Android applies the removal only after a restart,
but we have not confirmed this.

**Tell users:** restart your phone after updating. This is an accepted, temporary limitation. In our
tests, the component stayed removed and the telemetry opt-out stayed set during this time. Neither
one blocks network access.

**How it was tested** (emulators, debug builds, November 2026). The test tried TCP connections from
inside the app's process.

| Android version | After an update, before restart | After restart | Fresh install |
| --- | --- | --- | --- |
| 10 (API 29) | **Connected** (2 trials) | Blocked (2 trials) | Blocked without a restart (1 trial, test server only) |
| 15 (API 35) | Blocked (1 trial) | Blocked (1 trial) | Not part of this check |
| 16 (API 36) | Blocked (1 trial) | Blocked (1 trial) | Not part of this check |
| 11 to 14 (API 30 to 34) | **Untested** | **Untested** | **Untested** |
| Real phones, any version | **Untested** | **Untested** | **Untested** |

This check has not been run on a release build.

**What this does not show:** these tests check whether the app could connect at the times tested.
They are not a claim that the app makes no network calls, and they do not show whether any earlier
version sent telemetry data.
