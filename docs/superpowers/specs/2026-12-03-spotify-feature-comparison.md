# Spotify and Swara, feature by feature

Basis: Spotify's user-visible features from general knowledge (not checked one by one; availability varies by
country, plan and date, and this list may miss items). Swara's status from its README and a code search.
No Spotify code or private system was examined.

Status: Yes / Part / No / N/A (needs licensed catalog, accounts or servers). Priority: P1 next, P2 later, P3 optional.

## Playback
| Feature | Swara | Upgrade | Pri |
|---|---|---|---|
| Play, pause, seek, next, previous | Yes | | |
| Shuffle, repeat one/all | Yes | | |
| Smart shuffle (adds suggestions) | No | Mix Vibe picks into shuffle | P2 |
| Queue: reorder, remove, play next | Phone yes, PC part | PC drag and drop | P1 |
| Restore queue and position | Phone yes, PC no | Persist on PC | P1 |
| Gapless | Not found | Verify Media3 behaviour; mpv --gapless-audio with one long-lived mpv | P1 |
| Crossfade, automix | No | Dual player or audio processor fade | P2 |
| Volume normalisation | No | ReplayGain tags, else on-device loudness scan | P1 |
| Equalizer | Yes | | |
| Playback speed | No | Media3 PlaybackParameters, mpv speed | P2 |
| Sleep timer | Yes | | |
| Autoplay when queue ends | Phone yes, PC no | Port refill to PC | P2 |
| Streaming quality, data saver, lossless | N/A | Local files play as they are | |
| Offline downloads | Yes by design | | |
| Video, Canvas loops | No | | P3 |

## Library and playlists
| Feature | Swara | Upgrade | Pri |
|---|---|---|---|
| Songs, albums, artists | Phone yes, PC songs only | PC reads tags, adds album and artist views | P1 |
| Liked songs | Yes, separate per device | Sync favorites | P1 |
| Playlists: create, edit, reorder, cover | Phone yes, PC basic | Two-way sync (approved) | P1 |
| Playlist folders, pinning, descriptions | No | | P3 |
| Sort and filter | Phone sort, PC search only | PC sort | P2 |
| Smart/auto playlists | Part (mixes) | Rules on plays, date added, mood | P2 |
| Import/export playlists | No | M3U import and export | P2 |
| Local files | Yes | | |
| Edit tags and artwork | Phone yes | PC editor | P3 |
| Recently played | Yes | Sync | P2 |
| Collaborative playlists, Blend | No | LAN-only shared playlist | P3 |

## Search
| Feature | Swara | Upgrade | Pri |
|---|---|---|---|
| Instant search across songs, albums, artists, playlists | Phone yes, PC titles/folders | PC full search | P1 |
| Typo tolerance | Voice only (phonetic) | Reuse PhoneticKey and edit distance for typing | P1 |
| Search history, top result | No | Add | P2 |
| Filters (year, genre, mood) | No | Add from tags and mood scores | P2 |
| Search by lyrics | No | After local lyrics | P3 |
| Browse genres and moods | Part | Genre pages from tags | P2 |

## Recommendation
Spotify (public descriptions): combines many users' behaviour, audio analysis, text about music, and context.
Swara: on-device mood and audio features, listen events, taste profile, mixes, Vibe, autoplay.
Swara has one user, so it cannot learn from other listeners.

| Feature | Swara | Upgrade | Pri |
|---|---|---|---|
| Home personalisation | Part | Time-of-day rows from hourly history | P2 |
| Discover Weekly | No catalog | "Rediscover" weekly mix of neglected songs | P1 |
| Release Radar | N/A | "Recently added" mix | P2 |
| Daily Mixes | Part ("For you") | Cluster library by audio features and artist | P1 |
| daylist | No | Mix named by time and mood | P2 |
| Radio from song or artist | Part (Vibe) | "Start radio" action | P1 |
| Learning from skips and repeats | Yes (events) | Time decay, then evaluate offline: skip rate before and after | P1 |
| Not interested / hide song | No | Add; feed the ranker | P1 |
| Exclude from taste profile | No | Add per playlist | P2 |
| Prompted AI playlists, DJ commentary | No | Rule-based text prompts first; DJ voice via system TTS | P3 |

## Voice assistant
Spotify's voice features depend on market and platform. Swara runs on-device (Moonshine English; Whisper for
Indian English, Hindi, Tamil, Telugu, Kannada, Malayalam), with intents: play song, artist, album, any, pause,
resume, next, previous. PC has voice too.

| Upgrade | Pri |
|---|---|
| Intents: shuffle, repeat, volume, seek, like, add to playlist, play playlist, play mood, sleep timer, what is playing | P1 |
| Spoken confirmation on PC | P2 |
| Measure accuracy on a fixed command set per language | P1 |
| Optional wake word (battery and privacy cost) | P3 |
| Google Assistant / system media search integration | P2 |

## Wrapped and stats
| Feature | Swara | Upgrade | Pri |
|---|---|---|---|
| Yearly and monthly recap, stats any time | Phone yes, PC basic | PC story slides | P1 |
| Minutes, top songs, artists, album, habits, personality | Phone yes | PC artists and albums | P1 |
| Share images and video | Phone yes, PC no | PC image export | P2 |
| Cross-device totals | New, untested on device | Add skips, artists; sync automatically | P1 |
| Top genres | No | From tags | P2 |

## Devices and system integration
| Feature | Swara | Upgrade | Pri |
|---|---|---|---|
| Connect: choose output device | Part (LAN) | Remote queue and transport control | P1 |
| Resume across devices | No | Sync queue and position | P1 |
| Auto-discovery of devices | No (IP and code) | mDNS discovery, remember pairing | P1 |
| Group session (Jam) | No, on hold | Needs research | P3 |
| Bluetooth and headset controls, output picker | Yes | | |
| Lock screen and notification | Yes | | |
| Home-screen widgets | Yes; PC mini player | | |
| PC media keys, desktop media panel | No | MPRIS on Linux, SMTC on Windows | P1 |
| Android Auto | Manifest mentions it; unverified | Test, add browse tree | P2 |
| Wear OS, TV | No | | P3 |
| Chromecast, AirPlay, speakers | No | Cast | P3 |
| Car mode | No | Large-button screen | P3 |
| App shortcuts | Not found | Add | P3 |
| Set as ringtone | No | Add | P3 |

## Lyrics, content, social, account
| Feature | Swara | Upgrade | Pri |
|---|---|---|---|
| Synced lyrics, lyric sharing | No | Local .lrc and embedded lyrics | P1 |
| Karaoke / vocal removal | Yes (Korokae) | Commercially licensed model before release | P1 |
| Song share card | Yes | | |
| Podcasts | No | RSS client, optional, needs internet | P3 |
| Audiobooks | Part (plays files) | Resume position, speed, chapters | P3 |
| Friend activity, follow, profiles, messages | N/A | Conflicts with offline, private design | |
| Artist pages, concerts, merch, credits | N/A or No | Show credits from tags | P3 |
| Accounts, plans, ads, parental controls | N/A | | |
| Themes | Yes (8) | Bring themes to PC | P2 |
| Languages | Voice only multilingual | Translate the interface | P2 |
| Accessibility | Part | Screen reader and keyboard audit | P1 |
| Privacy controls, data export | Part (history backup) | Clear history, export all | P2 |

## Architecture upgrade
1. One event log (play, skip, finish, like, hide) with device id and event id; Wrapped, mixes and search ranking read it.
2. One sync protocol over the existing LAN pairing: events, favorites, playlists, queue.
3. Shared Java module for ranking, search and intents, used by phone and PC.
4. One long-lived player process on PC (needed for gapless and media controls).

## Suggested order
1. Test and commit current work.
2. Sync: discovery, favorites, playlists, queue.
3. PC library with tags, search with typo tolerance.
4. Gapless, normalisation, media keys, lyrics.
5. Recommendation and voice upgrades, each measured before and after.
