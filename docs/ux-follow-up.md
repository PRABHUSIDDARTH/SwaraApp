# Swara UX follow-up

Updated 2027-01-01.

## Completed

- Added a dedicated Downloads screen for imported and LAN audio, with transfer state and playback/edit actions.
- Grouped Now Playing playback controls and verified the main output, equalizer, and sleep timer paths on a Galaxy S21+.
- Added album context to local song search results.
- Added album to Swara's LAN catalog labels and duration to paired-peer catalog rows when the peer exposes optional song details. Older peers remain usable with their catalog labels.
- Added a lyrics preview and explicit confirmation before saved lyrics are replaced. Previews identify plain or synced lyrics.
- Saved the previous lyrics before a replacement and added a restore action in the lyrics sheet. Restored synced lyrics retain line timing.
- Installed the latest debug build in place on the connected phone.

## Remaining

- Add album and duration context to LAN catalog results where peers provide the metadata. Older peers must remain supported.
- Complete the device/accessibility pass for large text, landscape, TalkBack, Bluetooth, and widget layouts; record any fixes here.

## Verification recorded

- Targeted lyrics and search unit tests passed.
- `:app:assembleDebug` and `:app:lintDebug` passed.
- Follow-up LAN, lyrics, and search unit tests passed with the rebuilt debug APK and lint.
- Lyrics restore follow-up tests, build, and lint passed.
- The updated app launched on the phone; the recent log check found no fatal app crash.
- LAN metadata rendering has not yet been exercised against a second device. Broad desktop and accessibility hardware checks remain unverified.
