package com.psthetech.swara.ui.viewmodel;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.psthetech.swara.SwaraApplication;
import com.psthetech.swara.data.db.AppDatabase;
import com.psthetech.swara.data.db.entity.Playlist;
import com.psthetech.swara.data.repository.MusicRepository;
import com.psthetech.swara.data.repository.PlaylistRepository;
import com.psthetech.swara.domain.model.Album;
import com.psthetech.swara.domain.model.Artist;
import com.psthetech.swara.domain.model.SearchResults;
import com.psthetech.swara.domain.model.Song;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Debounces library search and publishes results for the latest input only. */
public class SearchViewModel extends AndroidViewModel {
    private static final int DEBOUNCE_MS = 300;

    private final MusicRepository musicRepository;
    private final PlaylistRepository playlistRepository;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final MutableLiveData<State> state = new MutableLiveData<>(
            new State("", false, false, SearchResults.empty()));
    private Request current;
    private Runnable pendingSearch;

    public SearchViewModel(@NonNull Application application) {
        super(application);
        musicRepository = new MusicRepository(application);
        playlistRepository = new PlaylistRepository(AppDatabase.getInstance(application));
    }

    public LiveData<State> getState() {
        return state;
    }

    public void search(String rawQuery) {
        String query = rawQuery == null ? "" : rawQuery.trim();
        State previous = state.getValue();
        if (previous != null && previous.query.equals(query)) return;
        submit(query, true);
    }

    public void searchNow(String rawQuery) {
        submit(rawQuery == null ? "" : rawQuery.trim(), false);
    }

    private void submit(String query, boolean debounce) {
        if (pendingSearch != null) main.removeCallbacks(pendingSearch);
        current = query.isEmpty() ? null : new Request(query);
        state.setValue(new State(query, current != null, false, SearchResults.empty()));
        if (current == null) return;
        Request request = current;
        if (debounce) {
            pendingSearch = () -> execute(request);
            main.postDelayed(pendingSearch, DEBOUNCE_MS);
        } else {
            execute(request);
        }
    }

    private void execute(Request request) {
        if (current != request) return;
        String lower = request.query.toLowerCase(Locale.getDefault());
        // MusicRepository calls back on the main thread.
        musicRepository.searchAllCategories(lower, new MusicRepository.SearchCallback() {
            @Override
            public void onResult(List<Song> songs, List<Album> albums, List<Artist> artists) {
                request.songs = songs;
                request.albums = albums;
                request.artists = artists;
                request.mediaStoreReady = true;
                publish(request);
            }

            @Override
            public void onError() {
                request.failed = true;
                request.mediaStoreReady = true;
                publish(request);
            }
        });

        SwaraApplication.getInstance().getDbExecutor().execute(() -> {
            List<Playlist> matches = new ArrayList<>();
            boolean failed = false;
            try {
                for (Playlist playlist : playlistRepository.getAllPlaylistsBlocking()) {
                    if (playlist.name != null && playlist.name.toLowerCase(Locale.getDefault()).contains(lower)) {
                        matches.add(playlist);
                    }
                }
            } catch (RuntimeException error) {
                android.util.Log.w("SwaraSearch", "Could not search playlists", error);
                failed = true;
            }
            boolean lookupFailed = failed;
            main.post(() -> {
                request.playlists = matches;
                request.failed |= lookupFailed;
                request.roomReady = true;
                publish(request);
            });
        });
    }

    private void publish(Request request) {
        if (request.canPublish(current)) {
            state.setValue(new State(request.query, false, request.failed,
                    new SearchResults(request.songs, request.albums, request.artists, request.playlists)));
        }
    }

    @Override
    protected void onCleared() {
        if (pendingSearch != null) main.removeCallbacks(pendingSearch);
        current = null;
    }

    public static final class State {
        public final String query;
        public final boolean loading;
        public final boolean failed;
        public final SearchResults results;

        State(String query, boolean loading, boolean failed, SearchResults results) {
            this.query = query;
            this.loading = loading;
            this.failed = failed;
            this.results = results;
        }
    }

    static final class Request {
        final String query;
        List<Song> songs = Collections.emptyList();
        List<Album> albums = Collections.emptyList();
        List<Artist> artists = Collections.emptyList();
        List<Playlist> playlists = Collections.emptyList();
        boolean mediaStoreReady;
        boolean roomReady;
        boolean failed;

        Request(String query) {
            this.query = query;
        }

        boolean canPublish(Request latest) {
            return this == latest && mediaStoreReady && roomReady;
        }
    }
}
