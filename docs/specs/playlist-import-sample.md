# Android playlist import sample

This is the first implementation slice of [the Swara upgrade plan](../../plan-2.md). It is based on 19010e0 and ships through Playlists → Import playlist on Android.

## Requirements

1. Pick one local M3U, M3U8, or CSV document using the system document picker. Read UTF-8, with a BOM allowed. Never open a path or URL from inside a playlist. File linkage is a comparison against indexed local tracks.
2. Accept M3U paths and optional EXTINF title, artist, and duration. CSV has a header with title or path and optional artist, album, and duration_ms columns. Handle quoted commas and embedded quotes. Keep source order and repeated entries. Reject documents exceeding 10,000 entries or two million decoded characters with an error that explains how to retry.
3. Prefer a unique indexed path match, then a confident metadata match. Distinguish identical titles by artist, album, and duration when supplied. Keep ambiguous and missing rows visible. Let the user select a different local recording or skip any row. Choices apply to individual entries, including repeats.
4. Suggest the document basename as the playlist title. Show matched, ambiguous, missing, and skipped counts. Save only selected tracks in source order in one transaction. Disable saving with a blank title or no selected tracks. Open the saved playlist after confirmation.
5. Preserve existing playlists, duplicate prevention for normal add operations, and compatibility with existing peers. Imported repeat occurrences have separate identities so moving or removing one on Android leaves its siblings in place. Peer clients with recording IDs can list repeats in order and remove the first occurrence of a recording.

## Implementation

- A pure Java parser and matcher in shared source. Indexed tracks carry Swara's song ID and local metadata. The matcher returns candidates and an automatic selection where it has a unique confident match.
- An Android document import screen and view model. Parse and index in the background, keep preview decisions through configuration changes, and expose actionable read and save errors. The sample keeps unmatched decisions in the preview. It does not persist them after the user saves or leaves.
- A Room migration with an occurrence key and a dedicated atomic import method. The migration preserves existing song fields and positions. Playlist detail uses occurrence-aware removal and reordering.

## Verification

- Parse and match a playlist containing two occurrences of one recording, a title collision, and a missing track. Correct one occurrence without affecting the other and verify the saved order.
- Verify migration from the previous schema and exercise occurrence-aware edits, atomic saves, and existing normal-add duplicate behavior.
- Run focused and full Android JVM tests, assemble a debug APK, and run manifest checks. Exercise import through the running app if an Android device is available.

Desktop UI, export, provider accounts, external downloads, and background refresh are later slices.
