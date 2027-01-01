package com.psthetech.swara.data.repository;

import android.os.Handler;
import android.os.Looper;

import androidx.lifecycle.LiveData;

import com.psthetech.swara.SwaraApplication;
import com.psthetech.swara.data.db.AppDatabase;
import com.psthetech.swara.data.db.dao.PlaylistDao;
import com.psthetech.swara.data.db.entity.Playlist;
import com.psthetech.swara.data.db.entity.PlaylistSong;
import com.psthetech.swara.domain.model.Song;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Repository for playlist CRUD and song management.
 *
 * Rules:
 *  - All reads that return LiveData are reactive (Room handles the bg thread).
 *  - Writes and blocking reads run off the main thread.
 *  - Results are posted back to the main thread via Handler.
 *  - NO allowMainThreadQueries.
 */
public class PlaylistRepository {

    private final AppDatabase db;
    private final PlaylistDao dao;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public PlaylistRepository(AppDatabase db) {
        this.db = db;
        this.dao = db.playlistDao();
    }

    // ===== Read (LiveData — reactive) =====

    public LiveData<List<Playlist>> getAllPlaylistsLive() {
        return dao.getAllPlaylistsLive();
    }

    public LiveData<List<PlaylistSong>> getPlaylistSongsLive(long playlistId) {
        return dao.getPlaylistSongsLive(playlistId);
    }

    public LiveData<Integer> getSongCountLive(long playlistId) {
        return dao.getSongCountLive(playlistId);
    }

    /** Reactive map of playlistId -> song count for all playlists */
    public LiveData<java.util.Map<Long, Integer>> getSongCountsMapLive() {
        return androidx.lifecycle.Transformations.map(dao.getSongCountsLive(), list -> {
            java.util.Map<Long, Integer> map = new java.util.HashMap<>();
            if (list != null) {
                for (PlaylistDao.PlaylistSongCount sc : list) {
                    map.put(sc.playlistId, sc.count);
                }
            }
            return map;
        });
    }

    // ===== Playlist CRUD =====

    public void createPlaylist(String name, CreateCallback callback) {
        SwaraApplication.getInstance().getDbExecutor().execute(() -> {
            long now = System.currentTimeMillis();
            Playlist playlist = new Playlist(name, now, now);
            long id = dao.createPlaylist(playlist);
            if (callback != null) {
                mainHandler.post(() -> callback.onCreated(id));
            }
        });
    }

    public void renamePlaylist(long playlistId, String newName) {
        SwaraApplication.getInstance().getDbExecutor().execute(() ->
                dao.renamePlaylist(playlistId, newName, System.currentTimeMillis()));
    }

    public void deletePlaylist(long playlistId) {
        SwaraApplication.getInstance().getDbExecutor().execute(() ->
                dao.deletePlaylist(playlistId));
    }

    /**
     * Deletes a playlist and its associated artwork files (custom + collage).
     * All operations run on the background executor.
     *
     * @param playlistId  ID of the playlist to delete.
     * @param artworkStore  PlaylistArtworkStore to clean up artwork files.
     */
    public void deletePlaylistWithArtwork(long playlistId, PlaylistArtworkStore artworkStore) {
        SwaraApplication.getInstance().getDbExecutor().execute(() -> {
            dao.deletePlaylist(playlistId);
            if (artworkStore != null) {
                artworkStore.deleteAllArtwork(playlistId);
            }
        });
    }

    // ===== Playlist Artwork =====

    /**
     * Updates the artworkPath column for a playlist after saving custom artwork.
     * Must be called AFTER the artwork file has already been written to disk.
     */
    public void setArtworkPath(long playlistId, String path) {
        SwaraApplication.getInstance().getDbExecutor().execute(() -> {
            dao.updateArtworkPath(playlistId, path);
            touchModifiedAt(playlistId);
        });
    }

    /**
     * Clears the artworkPath column for a playlist (user removed custom artwork).
     */
    public void clearArtworkPath(long playlistId) {
        SwaraApplication.getInstance().getDbExecutor().execute(() -> {
            dao.clearArtworkPath(playlistId);
            touchModifiedAt(playlistId);
        });
    }

    // ===== Song management =====

    public void addSongToPlaylist(long playlistId, Song song) {
        addSongToPlaylistChecked(playlistId, "", song, null);
    }

    /**
     * Adds a song only if it is not already in the playlist.
     * Calls back on the main thread with the result.
     */
    public void addSongToPlaylistChecked(long playlistId, String playlistName,
                                         Song song, AddSongCallback callback) {
        SwaraApplication.getInstance().getDbExecutor().execute(() -> {
            boolean added = db.runInTransaction(() -> {
                if (dao.isSongInPlaylist(playlistId, song.getId())) return false;
                PlaylistSong row = createPlaylistSongEntity(
                        playlistId, song, dao.getNextSongPosition(playlistId));
                dao.insertOccurrences(Collections.singletonList(row));
                touchModifiedAt(playlistId);
                return true;
            });
            if (callback != null) {
                mainHandler.post(() -> {
                    if (added) callback.onAdded(playlistName);
                    else callback.onDuplicate(playlistName);
                });
            }
        });
    }

    /** Creates a new playlist and immediately adds the given song. */
    public void createPlaylistAndAddSong(String name, Song song, CreateCallback callback) {
        createPlaylistWithSongs(name, Collections.singletonList(song), callback);
    }

    /**
     * Creates a playlist holding the songs in order, dropping repeated tracks.
     */
    public void createPlaylistWithSongs(String name, List<Song> songs, CreateCallback callback) {
        List<Song> snapshot = songs != null ? new ArrayList<>(songs) : Collections.emptyList();
        SwaraApplication.getInstance().getDbExecutor().execute(() -> {
            Set<Long> seen = new HashSet<>();
            List<Song> uniqueSongs = new ArrayList<>();
            for (Song song : snapshot) {
                if (song != null && seen.add(song.getId())) uniqueSongs.add(song);
            }
            long id = insertPlaylist(name, uniqueSongs);
            if (callback != null) {
                mainHandler.post(() -> callback.onCreated(id));
            }
        });
    }

    /** Saves the selected tracks in order, including repeats. Call off the main thread. */
    public long importPlaylistBlocking(String name, List<Song> songs) {
        String title = Objects.requireNonNull(name).trim();
        List<Song> snapshot = new ArrayList<>(songs);
        if (title.isEmpty() || snapshot.isEmpty()) {
            throw new IllegalArgumentException("An imported playlist needs a title and at least one track.");
        }
        return insertPlaylist(title, snapshot);
    }

    private long insertPlaylist(String name, List<Song> songs) {
        return db.runInTransaction(() -> {
            long now = System.currentTimeMillis();
            long id = dao.createPlaylist(new Playlist(name, now, now));
            List<PlaylistSong> rows = new ArrayList<>(songs.size());
            for (Song song : songs) {
                rows.add(createPlaylistSongEntity(id, song, rows.size()));
            }
            if (!rows.isEmpty()) dao.insertOccurrences(rows);
            return id;
        });
    }

    public interface BulkAddCallback {
        void onResult(int added, int skipped);
        void onError();
    }

    /** Bulk-adds all songs, skipping duplicates, preserving order. */
    public void addSongsToPlaylist(long playlistId, List<Song> songs) {
        addSongsToPlaylist(playlistId, songs, null);
    }

    public void addSongsToPlaylist(long playlistId, List<Song> songs, BulkAddCallback callback) {
        if (songs == null || songs.isEmpty()) {
            if (callback != null) mainHandler.post(() -> callback.onResult(0, 0));
            return;
        }
        List<Song> snapshot = new ArrayList<>(songs);
        SwaraApplication.getInstance().getDbExecutor().execute(() -> {
            try {
                int added = db.runInTransaction(() -> {
                    if (dao.getPlaylistById(playlistId) == null) {
                        throw new IllegalStateException("Playlist no longer exists");
                    }
                    Set<Long> existingIds = new HashSet<>(dao.getExistingSongIds(playlistId));
                    int nextPos = dao.getNextSongPosition(playlistId);
                    List<PlaylistSong> toInsert = new ArrayList<>();
                    for (Song song : snapshot) {
                        if (existingIds.add(song.getId())) {
                            toInsert.add(createPlaylistSongEntity(playlistId, song, nextPos++));
                        }
                    }
                    if (!toInsert.isEmpty()) {
                        dao.insertOccurrences(toInsert);
                        touchModifiedAt(playlistId);
                    }
                    return toInsert.size();
                });
                if (callback != null) mainHandler.post(() -> callback.onResult(added, snapshot.size() - added));
            } catch (RuntimeException failure) {
                android.util.Log.w("PlaylistRepository", "Could not bulk-add songs", failure);
                if (callback != null) mainHandler.post(callback::onError);
            }
        });
    }

    private PlaylistSong createPlaylistSongEntity(long playlistId, Song song, int position) {
        Song canonical = com.psthetech.swara.data.repository.MusicRepository.getCanonicalSong(song.getId());
        long duration = song.getDuration() > 0 ? song.getDuration() : (canonical != null ? canonical.getDuration() : 0);
        long albumId = song.getAlbumId() != 0 ? song.getAlbumId() : (canonical != null ? canonical.getAlbumId() : 0);
        return new PlaylistSong(
                playlistId, song.getId(), position,
                song.getTitle(), song.getArtist(), song.getAlbum(),
                albumId, duration);
    }

    /** The peer protocol identifies tracks by recording ID. */
    public void removeSongFromPlaylist(long playlistId, long songId) {
        SwaraApplication.getInstance().getDbExecutor().execute(() -> {
            if (dao.removeFirstSongOccurrence(playlistId, songId) != 0) touchModifiedAt(playlistId);
        });
    }

    public void removeOccurrence(long playlistId, long occurrenceId) {
        SwaraApplication.getInstance().getDbExecutor().execute(() -> db.runInTransaction(() -> {
            if (dao.removeOccurrence(playlistId, occurrenceId) != 0) touchModifiedAt(playlistId);
        }));
    }

    public void deleteSongFromAllPlaylists(long songId) {
        SwaraApplication.getInstance().getDbExecutor().execute(() ->
                dao.deleteSongFromAllPlaylists(songId));
    }

    public void moveOccurrence(long playlistId, long occurrenceId, long targetOccurrenceId) {
        SwaraApplication.getInstance().getDbExecutor().execute(() ->
                dao.moveOccurrence(playlistId, occurrenceId, targetOccurrenceId));
    }

    /** Blocking read for building playback queues (must be called off main thread). */
    public List<PlaylistSong> getPlaylistSongsBlocking(long playlistId) {
        return dao.getPlaylistSongs(playlistId);
    }

    /** Blocking read for all playlists (must be called off main thread). */
    public List<Playlist> getAllPlaylistsBlocking() {
        return dao.getAllPlaylists();
    }

    // ===== Internal helpers =====

    private void touchModifiedAt(long playlistId) {
        dao.updateModifiedAt(playlistId, System.currentTimeMillis());
    }

    // ===== Callbacks =====

    public interface CreateCallback {
        void onCreated(long playlistId);
    }

    public interface AddSongCallback {
        void onAdded(String playlistName);
        void onDuplicate(String playlistName);
    }
}
