# Swara UX follow-up

Updated 2027-01-01.

## Completed

- Added a dedicated Downloads screen for imported and LAN audio, with transfer state and playback/edit actions.
- Grouped Now Playing playback controls and verified the main output, equalizer, and sleep timer paths on a Galaxy S21+.
- Added album context to local song search results.
- Added a lyrics preview and explicit confirmation before saved lyrics are replaced. Previews identify plain or synced lyrics.
- Installed the latest debug build in place on the connected phone.

## Remaining

- Add album and duration context to LAN catalog results where peers provide the metadata. Older peers must remain supported.
- Keep a recoverable previous lyrics version and expose a revert action after replacement.
- Complete the device/accessibility pass for large text, landscape, TalkBack, Bluetooth, and widget layouts; record any fixes here.

## Verification recorded

- Targeted lyrics and search unit tests passed.
- `:app:assembleDebug` and `:app:lintDebug` passed.
- The updated app launched on the phone; the recent log check found no fatal app crash.
- Broad desktop, LAN metadata, and accessibility hardware checks remain unverified.
