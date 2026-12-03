# Swara compared with Spotify: what to build

Sources: general public knowledge of Spotify plus its engineering blog (engineering.atspotify.com: batch data
pipelines with Luigi/Flo, A/B experimentation platform, privacy infrastructure). Only search excerpts were read.
Private systems and code were not inspected. The outline below is high level, not a verified internal design.

## Spotify in outline, and Swara's equivalent
| Spotify layer | Swara equivalent |
|---|---|
| Licensed catalog, cloud storage, CDN | The user's own files; LAN sharing |
| Accounts, subscriptions, ads | None (offline, free) |
| Backend microservices | None needed |
| Event logging and batch pipelines | On-device listen events |
| Recommendations from many users and audio analysis | On-device audio similarity (Vibe) and taste profile |
| Wrapped computed from yearly event data | Android Wrapped engine; new simple PC Wrapped |
| Connect (control across devices) | LAN pairing and Output |

Not replaceable without licences and servers: the streaming catalog, social charts, podcasts at scale.
Position Swara as the best player for music you own, not as a Spotify catalog replacement.

## Roadmap, in order
1. Merged Wrapped: phone and PC listening combined. Needs a LAN sync request, a shared event format,
   song matching by title/artist/duration, and de-duplication by device and event id.
2. Two-way phone playlists (approved design).
3. PC Wrapped parity with the phone: story slides, top artists and albums (needs tag reading),
   streaks, monthly view, shareable image.
4. Daily mixes from listening history plus Vibe.
5. Resume across devices (hand off queue and position).
6. Synced lyrics from local .lrc files; gapless playback and crossfade; smart playlists.
7. Media keys and desktop media controls (MPRIS).

Avoid: Spotify's name, art, or Wrapped branding in Swara. Use "Swara Wrapped" with its own visuals.
