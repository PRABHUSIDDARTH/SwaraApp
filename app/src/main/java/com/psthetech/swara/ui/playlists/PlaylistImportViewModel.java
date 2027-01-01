package com.psthetech.swara.ui.playlists;

import android.app.Application;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.psthetech.swara.R;
import com.psthetech.swara.SwaraApplication;
import com.psthetech.swara.data.db.AppDatabase;
import com.psthetech.swara.data.repository.MusicRepository;
import com.psthetech.swara.data.repository.PlaylistRepository;
import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.playlistimport.PlaylistImporter;
import com.psthetech.swara.playlistimport.PlaylistImporter.Match;
import com.psthetech.swara.playlistimport.PlaylistImporter.Track;
import com.psthetech.swara.playlistimport.YouTubePlaylist;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class PlaylistImportViewModel extends AndroidViewModel {
    private static final Uri AUDIO = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;

    static final class Row {
        final Match match;
        Track selected;
        boolean skipped;

        Row(Match match) {
            this.match = match;
            selected = match.selected;
        }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final MutableLiveData<PlaylistImportViewModel> updates = new MutableLiveData<>(this);
    List<Row> rows = Collections.emptyList();
    List<Track> library = Collections.emptyList();
    private Map<Long, Song> songs = Collections.emptyMap();
    private Map<Long, String> fileLabels = Collections.emptyMap();
    String name = "";
    String sourceLink = "";
    String sourceKey = "";
    boolean loading;
    boolean saving;
    int error;
    long savedPlaylistId;
    private boolean cleared;

    public PlaylistImportViewModel(@NonNull Application application) {
        super(application);
    }

    LiveData<PlaylistImportViewModel> updates() {
        return updates;
    }

    void openYouTube(String link, String key) {
        if (loading || saving) return;
        String id = YouTubePlaylist.playlistId(link);
        if (id.isEmpty() || key.trim().isEmpty()) {
            error = R.string.playlist_import_youtube_invalid;
            publish();
            return;
        }
        sourceLink = link;
        sourceKey = key;
        beginRead();
        SwaraApplication.getInstance().getIoExecutor().execute(() -> {
            try {
                YouTubePlaylist playlist = YouTubePlaylist.load(id, key.trim());
                matchPlaylist(playlist.title, playlist.entries);
            } catch (PlaylistImporter.PlaylistTooLargeException failure) {
                readFailed(R.string.playlist_import_too_large);
            } catch (IOException | RuntimeException failure) {
                readFailed(R.string.playlist_import_youtube_error);
            }
        });
    }

    private void beginRead() {
        loading = true;
        error = 0;
        publish();
    }

    private void matchPlaylist(String playlistName, List<PlaylistImporter.Entry> entries) {
        try {
            if (entries.isEmpty()) {
                readFailed(R.string.playlist_import_empty);
                return;
            }
            ContentResolver resolver = getApplication().getContentResolver();
            Map<Long, Song> indexedSongs = new LinkedHashMap<>();
            for (Song song : new MusicRepository(getApplication()).loadAllSongsBlocking()) {
                indexedSongs.put(song.getId(), song);
            }
            Map<Long, String> labels = indexFileLabels(resolver, indexedSongs);
            Map<Long, String> absolutePaths = indexAbsolutePaths(resolver, indexedSongs);
            List<Track> tracks = new ArrayList<>(indexedSongs.size());
            for (Song song : indexedSongs.values()) {
                List<String> paths = new ArrayList<>(3);
                paths.add(ContentUris.withAppendedId(AUDIO, song.getId()).toString());
                String label = labels.get(song.getId());
                if (label != null) paths.add(label);
                String absolutePath = absolutePaths.get(song.getId());
                if (absolutePath != null) paths.add(absolutePath);
                tracks.add(new Track(song.getId(), song.getTitle(), song.getArtist(), song.getAlbum(),
                        song.getDuration(), paths));
            }
            List<Row> preview = new ArrayList<>(entries.size());
            for (Match match : PlaylistImporter.match(entries, tracks)) preview.add(new Row(match));
            main.post(() -> {
                if (cleared) return;
                String suggestedName = playlistName.trim();
                name = suggestedName.isEmpty()
                        ? getApplication().getString(R.string.playlist_import_fallback_title)
                        : suggestedName;
                songs = indexedSongs;
                fileLabels = labels;
                library = tracks;
                rows = preview;
                sourceLink = "";
                sourceKey = "";
                loading = false;
                publish();
            });
        } catch (RuntimeException failure) {
            readFailed(R.string.playlist_import_match_error);
        }
    }

    private void readFailed(int message) {
        main.post(() -> {
            if (cleared) return;
            loading = false;
            error = message;
            publish();
        });
    }

    void choose(Row row, Track track) {
        if (loading || saving || !rows.contains(row)) return;
        row.selected = track;
        row.skipped = track == null;
        error = 0;
        publish();
    }

    String fileLabel(Track track) {
        return fileLabels.get(track.id);
    }

    String durationLabel(Track track) {
        return songs.get(track.id).getFormattedDuration();
    }

    void save() {
        if (loading || saving || name.trim().isEmpty()) return;
        List<Song> selected = new ArrayList<>();
        for (Row row : rows) {
            if (row.selected != null) {
                Song song = songs.get(row.selected.id);
                if (song != null) selected.add(song);
            }
        }
        if (selected.isEmpty()) return;
        String title = name.trim();
        saving = true;
        error = 0;
        publish();
        SwaraApplication.getInstance().getDbExecutor().execute(() -> {
            long playlistId = 0;
            try {
                PlaylistRepository repository = new PlaylistRepository(AppDatabase.getInstance(getApplication()));
                playlistId = repository.importPlaylistBlocking(title, selected);
            } catch (RuntimeException failure) {
                // Keep the preview available for a retry.
            }
            long result = playlistId;
            main.post(() -> {
                if (cleared) return;
                saving = false;
                if (result > 0) savedPlaylistId = result;
                else error = R.string.playlist_import_save_error;
                publish();
            });
        });
    }

    private static Map<Long, String> indexFileLabels(ContentResolver resolver, Map<Long, Song> library) {
        Map<Long, String> labels = new HashMap<>();
        boolean relative = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q;
        String[] columns = relative
                ? new String[]{MediaStore.Audio.Media._ID, MediaStore.MediaColumns.DISPLAY_NAME,
                        MediaStore.MediaColumns.RELATIVE_PATH}
                : new String[]{MediaStore.Audio.Media._ID, MediaStore.MediaColumns.DISPLAY_NAME};
        try (Cursor cursor = resolver.query(AUDIO, columns, null, null, null)) {
            if (cursor == null) return labels;
            while (cursor.moveToNext()) {
                long id = cursor.getLong(0);
                if (!library.containsKey(id) || cursor.isNull(1)) continue;
                String folder = relative ? cursor.getString(2) : null;
                labels.put(id, (folder == null ? "" : folder) + cursor.getString(1));
            }
        } catch (RuntimeException unavailable) {
            // Some providers hide file names. Title and artist matching still works.
        }
        return labels;
    }

    @SuppressWarnings("deprecation")
    private static Map<Long, String> indexAbsolutePaths(ContentResolver resolver, Map<Long, Song> library) {
        Map<Long, String> paths = new HashMap<>();
        String[] columns = {MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DATA};
        try (Cursor cursor = resolver.query(AUDIO, columns, null, null, null)) {
            if (cursor == null) return paths;
            while (cursor.moveToNext()) {
                long id = cursor.getLong(0);
                if (library.containsKey(id) && !cursor.isNull(1)) paths.put(id, cursor.getString(1));
            }
        } catch (RuntimeException unavailable) {
            // Absolute paths are optional aliases for indexed songs and are never opened.
        }
        return paths;
    }

    private void publish() {
        updates.setValue(this);
    }

    @Override
    protected void onCleared() {
        cleared = true;
        sourceKey = "";
        super.onCleared();
    }
}
