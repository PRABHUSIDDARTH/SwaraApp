# Desktop redesign and two-way phone playlists (draft for approval)

## A. Desktop redesign (desktop only)
- Left sidebar: Home, Library, Search, Favorites, Queue; then "PC playlists" and "Phone playlists";
  connection status and Open folder / Connect phone / Share at the bottom.
- Centre: page title, search, song table (artwork, title, artist, source, favorite).
- Bottom bar, full width: artwork + title | transport + seek | volume, EQ, Korokae, sleep, output.
- Narrow window: sidebar shrinks to icons; the bar wraps to two rows.
- Keeps colours, text scaling and zoom. Pop-up chains for playlists become sidebar entries and right-click menus.
- Split SwaraDesktop.java into Sidebar, TrackTable and PlayerBar.

## B. Two-way phone playlists (needs a new phone build)
- New protocol requests: list playlists (with song ids), create, rename, delete, add song, remove song.
- Only for a paired PC (session secret). Stream-only grants never get them.
- Phone writes go through PlaylistRepository, so the phone UI updates live.
- Only songs that are on the phone can be added to a phone playlist.
- Delete asks for confirmation on the PC.
- Changes are applied one operation at a time; no whole-playlist overwrite, so phone edits are not lost.
- PC re-reads playlists after each change, when a playlist is opened, and every 10 s while connected.
- Older phone app: PC shows "update the phone app" and songs keep working.

## C. Connection reliability
- Retry a failed request once; show Connected / Reconnecting / Disconnected.
- Pairing still ends when sharing stops (unchanged). Phone address change needs re-pairing.

## Order
A, then B, then C; each tested before the next. Reordering songs and playlist artwork are out of scope.

## Open
Tester has no sound: waiting for ~/.cache/swara/mpv.log from swara 1.2.
