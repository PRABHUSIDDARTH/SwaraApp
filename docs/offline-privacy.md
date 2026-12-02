# Offline privacy

Local playback and voice commands run offline. Optional cross-platform sharing uses an encrypted
connection between paired devices over local Wi-Fi or a phone hotspot. The Android
`INTERNET` permission allows the IP sockets used by this feature. A router with an internet
connection, mobile data, and a cloud service are unnecessary for local sharing.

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
