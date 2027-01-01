# Swara upgrade plan

Baseline reviewed on 2026-12-10 at Swara commit 19010e0. Scope covers Android and the Java desktop app. BitChord commit 06b6585 is a behavior reference for imports, downloads, and playback.

## Target experience

Bring a playlist into Swara, review how it maps to your library, keep songs from your own devices or servers offline, follow synced lyrics in Korokae, and hand off a queue between phone and PC. Local playback, voice, playlists, favorites, Vibe, and Wrapped work offline without an account. Online features are enabled individually.

## Starting point

| Area | Existing foundation | Upgrade |
| --- | --- | --- |
| Android | Java, Media3, Room, a playback service, Korokae, and audio spectrum analysis | Add import, offline transfers, lyrics, and playback controls through the existing player and library |
| Desktop | Java 17, Swing, mpv, FFmpeg, ReplayGain, queue restore, playlist editing, and Linux media keys | Add matching library tools, improve transitions, and verify packaged builds |
| Shared | Encrypted LAN pairing, audio streaming, playback commands, paired playlists, and listening history exchange | Add portable track references, full queue handoff, and synchronized sessions |
| Privacy | Local processing and Android manifest and telemetry checks | Document and gate each new external data flow |

Reuse the [playlist repository](app/src/main/java/com/psthetech/swara/data/repository/PlaylistRepository.java), [history matcher](app/src/main/java/com/psthetech/swara/wrapped/backup/SongMatcher.java), [Android playback service](app/src/main/java/com/psthetech/swara/service/SwaraPlaybackService.java), [desktop mpv session](desktop/src/main/java/com/psthetech/swara/desktop/MpvSession.java), and [LAN protocol](shared/src/main/java/com/psthetech/swara/lan/LanLibrary.java).

## 1. Playlist import, export, and library upgrades

- [ ] Add M3U/M3U8 and documented CSV import on Android and desktop. Add Spotify account-data playlist JSON and a versioned Swara format for round trips.
- [ ] Read entry order, title, artist, album, duration, path, and provider link where available. Match accessible paths or known Swara tracks first, then normalize and compare metadata. Use album and duration to distinguish recordings. Offer a folder remap when paths change across devices.
- [ ] Preview matched, ambiguous, and missing entries. Preserve order and intentional repeats. Let the user choose alternate matches and retain unresolved entries in the import record for later review.
- [ ] Save accepted matches in one transaction through the playlist layer. Support retry and cancellation. Give the user an explicit choice when reimporting into an existing playlist.
- [ ] Add playlist export, smart playlists based on favorites, recency, history and Vibe, and user-controlled backup of playlists, favorites, and library references. Keep compatibility with Wrapped history restore and LAN playlist editing.

**Acceptance.** Round-trip a playlist with non-ASCII text, intentional repeats, missing files, and alternate recordings. Cancellation or a failed commit leaves no partial playlist. Existing playlists and peer edits still work after upgrade.

## 2. Lyrics, playback controls, and audio details

- [ ] Deliver local LRC and supported embedded lyrics, line sync, tap-to-seek, and per-track offset. Highlight words when timing is present. Offer plain lyrics when only text is available.
- [ ] Connect lyrics to the playback clock and verify the Korokae path through pause, seek, speed changes, and repeat.
- [ ] Add playback speed and skip silence where supported. Add optional Android gain normalization, using desktop ReplayGain as a reference. Keep audio format and quality indicators tied to measured data and report source and output properties separately.
- [ ] Add artwork-derived colors and optional local motion artwork with reduced-motion support. Extend the existing Swara interface and desktop mini player.
- [ ] Verify gapless playback for supported local and LAN tracks before adding crossfade. Use known seamless audio fixtures and record behavior by output route.

**Acceptance.** Lyrics remain synchronized through playback changes. Seamless fixtures play without duplicated or dropped passages on verified routes. Korokae, audio focus, media keys, widgets, queue restore, and Wrapped recording continue to work.

## 3. Offline downloads and personal streaming

- [ ] Add **Keep offline** for individual tracks and playlists from paired Swara devices. Expose progress, cancel, retry, Wi-Fi-only transfer, and storage usage.
- [ ] Reuse authorized LAN audio transfers. Preserve the original container, tags, and artwork where available. Stage incomplete files separately, verify completion, and publish one finished library entry. Handle reconnect, process death, disk limits, and name collisions.
- [ ] Offer an app-managed copy and a user-selected export destination. Use the Android file picker or shared audio collection where appropriate. On desktop, let the user choose a folder. Make deletion target the downloaded copy.
- [ ] Add a read-only WebDAV or self-hosted library connector. Define a shared source interface around browse, open, range/seek, and offline-copy support based on the connector's actual capabilities. Store credentials with platform-backed protection and let users disconnect the source.
- [ ] Keep lossless formats when served. Add Wi-Fi and mobile quality controls for sources that offer multiple renditions. Add optional downloaded-playlist updates after single-track and manual playlist transfers are stable.

**Acceptance.** Saved music plays after the source disconnects. Interrupted transfers produce no broken library entries. Retries do not create duplicates. Deleting a copy leaves the original intact. A full disk or expired credential produces an actionable error.

## 4. Phone–PC handoff and Listen Together

- [ ] Extend encrypted LAN pairing with a versioned queue handoff. Include ordered tracks, current occurrence, position, playback state, and repeat or shuffle settings. Resolve tracks on the destination or stream them from the paired source.
- [ ] Confirm destination playback before stopping the source. If handoff fails, keep the source playing. Verify compatibility with older clients.
- [ ] Extend playlists, favorites, and Wrapped sync where parity is missing. Keep local edits available during disconnection, deduplicate history by stable event identity, and surface meaningful conflicts.
- [ ] Add LAN Listen Together after handoff. Synchronize a track reference, queue state, effective playback time, and playback position. Correct drift and restore state when a listener rejoins.
- [ ] Evaluate internet rooms after verifying LAN behavior. A hosted relay would coordinate room state and invitations. Each listener would obtain audio from a source they can access.

**Acceptance.** Handoff preserves the correct track occurrence and near-current position. A failed move leaves the source playing. Revoked devices cannot reconnect, and rejoining listeners recover the room state and queue.

## 5. Provider imports and online integrations

| Integration | Scope and dependency |
| --- | --- |
| Spotify | Publish local account-data JSON import first. Pilot OAuth import of the user's own playlists after verifying developer tier and playlist access. Spotify Personal serves up to five users. A public connector depends on Business-tier access. |
| YouTube Music | Accept supported playlist URLs and read metadata through the YouTube Data API where lists are exposed. Handle pagination, authorization for private lists, and unavailable tracks. Offer provider links for unmatched entries. |
| Apple Music and other services | Support playlist exports through CSV and M3U. Evaluate a user-authorized MusicKit connector if direct library access is needed. |
| Online lyrics, translation, and artwork | Add individually enabled providers and disclose which track metadata they receive. Keep local lyrics and artwork independent of provider availability. |
| Scrobbling and now-playing status | Reuse listening events for Last.fm and ListenBrainz and deduplicate retries. Offer pause and disconnect. Evaluate Discord presence through documented integrations on supported platforms. |

BitChord's Spotify feature retrieves metadata, then matches it to YouTube Music. Its downloads use YouTube or a configured source. Swara should match imported entries to local or authorized personal-library audio, or open them in the provider. YouTube's developer policies restrict audio separation, offline copying, and background playback through its API integrations. Use original Java code for Swara's Apache-2.0 distribution. BitChord is GPLv3. [BitChord importer](https://github.com/kushagrasinghx/BitChord/blob/06b658585891248bb7dafa117000b22540a96673/shared/src/jvmSharedMain/kotlin/com/music/bitchord/data/spotify/SpotifyImporter.kt#L158) · [BitChord license](https://github.com/kushagrasinghx/BitChord/blob/06b658585891248bb7dafa117000b22540a96673/LICENSE) · [Spotify developer tiers](https://developer.spotify.com/blog/2026-12-08-updates-to-spotify-for-developers) · [YouTube playlist API](https://developers.google.com/youtube/data/reference/rest/v3/playlistItems/list) · [YouTube policies](https://developers.google.com/youtube/terms/developer-policies-guide)

**Acceptance.** A declined or revoked login leaves offline playback usable. Verify expiry, rate limits, stale playlists, unsupported list types, and provider outages. Credentials and signed media URLs stay out of diagnostics and build constants.

## 6. Advanced audio and additional clients

- [ ] Add adjustable crossfade once gapless playback is verified. Start with local files and verify two-stream gain, clipping, queue edits, restart, audio focus, and EQ/Korokae behavior during overlap. Treat Android Media3 and desktop mpv as separate implementations.
- [ ] Prototype Automix using Vibe's BPM estimates, then add beat grids, mix points, and tempo stretching. Use a conventional transition when confidence is low. Measure battery, CPU use, and underruns on a lower-end phone and the Linux desktop.
- [ ] Prototype bit-perfect USB output on a small DAC matrix. Verify the actual route and sample format. Show what happens to Korokae, EQ, and volume processing while an exclusive path is active.
- [ ] Evaluate Cast or a receiver for audio it can reach. Add a Wear OS controller before standalone playback. Scope TV and browser clients as separate products with their own playback and library access.
- [ ] Validate Windows packaging, file paths, pairing, mpv/FFmpeg discovery, media keys, and updates. Continue packaged Linux checks.

**Acceptance.** Playback remains responsive with experimental features disabled. Advanced modes can be turned off during playback. Publish a tested platform and device list for hardware-specific routes.

## Rollout and release checks

1. **Player and library release** covers milestones 1 and 2. Upgrade representative Android and desktop user profiles and document import and lyrics formats.
2. **Personal library release** covers milestones 3 and 4. Verify both transfer directions, restart, old/new client combinations, revoked pairings, and an internet-free LAN.
3. **Integration and advanced audio releases** ship milestones 5 and 6 incrementally, after provider access and device behavior are verified.

Run Android unit tests, the merged-manifest privacy check, debug build, and lint. Run desktop tests and smoke-test the packaged release. Add focused coverage for playlist and database migrations, interrupted transfers, and protocol compatibility. Test Android API 24, API 29, and a current Android version, plus physical-device checks for Bluetooth/USB, audio focus, background sessions, and sharing. Verify offline first launch and each newly enabled network feature. Update [offline privacy](docs/offline-privacy.md) and [release notes](docs/release-notes.md) to reflect verified behavior.

## First implementation slice

Ship M3U/M3U8 and CSV import into an ordinary Android playlist with a match preview and manual correction. Use a fixture with intentional duplicates, alternate recordings, and missing tracks. Share the parsing and matching logic with desktop, then add Spotify JSON and export. This validates playlist portability before the player or service integrations change.
