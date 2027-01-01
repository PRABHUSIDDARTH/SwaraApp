package com.psthetech.swara.voice;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;
import androidx.room.InvalidationTracker;

import com.psthetech.swara.R;
import com.psthetech.swara.data.db.AppDatabase;
import com.psthetech.swara.data.db.entity.FavoriteSong;
import com.psthetech.swara.data.db.entity.Mix;
import com.psthetech.swara.data.db.entity.Playlist;
import com.psthetech.swara.data.db.entity.PlaylistSong;
import com.psthetech.swara.data.repository.ArtistAliasRepository;
import com.psthetech.swara.data.repository.MusicRepository;
import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.ui.adapter.MixAdapter;
import com.psthetech.swara.voice.match.LibraryIndex;
import com.psthetech.swara.voice.match.PhoneticKey;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Everything voice can be asked to play, shared by the mic button and "Hey Swara". */
public final class VoiceLibrary {
    private static volatile VoiceLibrary instance;

    private final Context app;
    private volatile boolean listsChanged = true;
    @Nullable private volatile LibraryIndex index;
    @Nullable private LibraryIndex songs; // the index without playlists, which change more often
    private int songsVersion;
    private long aliasVersion;

    private VoiceLibrary(Context app) {
        this.app = app;
    }

    @NonNull
    public static VoiceLibrary get(@NonNull Context context) {
        synchronized (VoiceLibrary.class) {
            if (instance == null) instance = new VoiceLibrary(context.getApplicationContext());
            return instance;
        }
    }

    /** The last one built, or null. Never waits. */
    @Nullable
    public LibraryIndex cached() {
        return index;
    }

    /** Up to date; rebuilds only what changed. Null while the library has not been loaded. */
    @Nullable
    @WorkerThread
    public synchronized LibraryIndex index() {
        int version = MusicRepository.getLibraryCacheVersion();
        ArtistAliasRepository.Snapshot aliases = ArtistAliasRepository.get(app).snapshot();
        boolean stale = songs == null || version != songsVersion || aliases.version != aliasVersion;
        if (!stale && !listsChanged) return index;
        if (stale) {
            List<Song> library = MusicRepository.getCachedLibrarySongs();
            if (library.isEmpty()) return index;
            songs = LibraryIndex.build(library, aliases.resolver);
            songsVersion = version;
            aliasVersion = aliases.version;
        }
        AppDatabase db = AppDatabase.getInstance(app);
        if (index == null) watch(db);
        listsChanged = false; // before reading, so a change made meanwhile is not lost
        return index = songs.withLists(lists(db));
    }

    private void watch(AppDatabase db) {
        db.getInvalidationTracker().addObserver(
                new InvalidationTracker.Observer("playlists", "playlist_songs", "favorites", "mixes") {
                    @Override public void onInvalidated(@NonNull Set<String> tables) {
                        listsChanged = true;
                    }
                });
    }

    private List<LibraryIndex.SongList> lists(AppDatabase db) {
        List<LibraryIndex.SongList> lists = new ArrayList<>();
        Set<String> own = new HashSet<>();
        for (Playlist p : db.playlistDao().getAllPlaylists()) {
            own.add(spoken(p.name));
            List<Long> ids = new ArrayList<>();
            for (PlaylistSong s : db.playlistDao().getPlaylistSongs(p.id)) ids.add(s.songId);
            lists.add(list("playlist:" + p.id, Collections.singletonList(p.name), ids));
        }
        List<Long> favorites = new ArrayList<>();
        for (FavoriteSong f : db.favoriteDao().getAllFavorites()) favorites.add(f.id);
        lists.add(list("favorites", Arrays.asList("Favourites", "Favorites", "Favourite", "Liked"), favorites));
        for (Mix m : db.mixDao().all()) {
            if (own.contains(spoken(m.title))) continue; // saved as a playlist, which is then the one meant
            lists.add(list("mix:" + m.mixKey, Arrays.asList(m.title, m.title + " mix"), MixAdapter.parseIds(m.songIds)));
        }
        return lists;
    }

    private static String spoken(String name) {
        return PhoneticKey.joined(PhoneticKey.of(name));
    }

    /** Songs that are no longer on the phone are left out. */
    private LibraryIndex.SongList list(String key, List<String> names, List<Long> ids) {
        List<Song> found = new ArrayList<>();
        for (Long id : ids) {
            Song song = MusicRepository.getCanonicalSong(id);
            if (song != null) found.add(song);
        }
        String detail = app.getResources().getQuantityString(R.plurals.mix_song_count, found.size(), found.size());
        return new LibraryIndex.SongList(key, names, detail, found);
    }
}
