package com.psthetech.swara.data.db.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;
import androidx.room.Update;

import com.psthetech.swara.data.db.entity.Playlist;
import com.psthetech.swara.data.db.entity.PlaylistSong;

import java.util.List;

@Dao
public interface PlaylistDao {

    /**
     * Lightweight projection used to efficiently retrieve song counts per playlist
     * without loading all PlaylistSong rows.
     */
    class PlaylistSongCount {
        public long playlistId;
        public int count;
    }

    // ===== Playlist operations =====

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    long createPlaylist(Playlist playlist);

    @Update
    void updatePlaylist(Playlist playlist);

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    void deletePlaylist(long playlistId);

    @Query("UPDATE playlists SET name = :name, modifiedAt = :modifiedAt WHERE id = :playlistId")
    void renamePlaylist(long playlistId, String name, long modifiedAt);

    @Query("UPDATE playlists SET modifiedAt = :modifiedAt WHERE id = :playlistId")
    void updateModifiedAt(long playlistId, long modifiedAt);

    /** LiveData for reactive playlist list */
    @Query("SELECT * FROM playlists ORDER BY modifiedAt DESC")
    LiveData<List<Playlist>> getAllPlaylistsLive();

    @Query("SELECT * FROM playlists ORDER BY modifiedAt DESC")
    List<Playlist> getAllPlaylists();

    @Query("SELECT * FROM playlists WHERE id = :playlistId")
    Playlist getPlaylistById(long playlistId);

    /** Updates the artworkPath for a playlist (called after saving custom artwork). */
    @Query("UPDATE playlists SET artworkPath = :path WHERE id = :playlistId")
    void updateArtworkPath(long playlistId, String path);

    /** Clears the artworkPath (user removed custom artwork). */
    @Query("UPDATE playlists SET artworkPath = NULL WHERE id = :playlistId")
    void clearArtworkPath(long playlistId);

    // ===== PlaylistSong operations =====

    @Transaction
    default void addSongToPlaylist(PlaylistSong song) {
        if (!isSongInPlaylist(song.playlistId, song.songId)) {
            insertOccurrences(java.util.Collections.singletonList(song));
        }
    }

    @Insert
    void insertOccurrences(List<PlaylistSong> songs);

    @Query("SELECT DISTINCT songId FROM playlist_songs WHERE playlistId = :playlistId")
    List<Long> getExistingSongIds(long playlistId);

    @Query("SELECT COALESCE(MAX(position) + 1, 0) FROM playlist_songs WHERE playlistId = :playlistId")
    int getNextSongPosition(long playlistId);

    @Query("DELETE FROM playlist_songs WHERE playlistId = :playlistId AND occurrenceId = :occurrenceId")
    int removeOccurrence(long playlistId, long occurrenceId);

    /** Legacy peers address a song by recording ID, so remove its first occurrence. */
    @Query("DELETE FROM playlist_songs WHERE occurrenceId = (SELECT occurrenceId FROM playlist_songs "
            + "WHERE playlistId = :playlistId AND songId = :songId ORDER BY position, occurrenceId LIMIT 1)")
    int removeFirstSongOccurrence(long playlistId, long songId);

    @Query("DELETE FROM playlist_songs WHERE songId = :songId")
    void deleteSongFromAllPlaylists(long songId);

    /** All songs in playlist ordered by position */
    @Query("SELECT * FROM playlist_songs WHERE playlistId = :playlistId ORDER BY position ASC, occurrenceId ASC")
    LiveData<List<PlaylistSong>> getPlaylistSongsLive(long playlistId);

    @Query("SELECT * FROM playlist_songs WHERE playlistId = :playlistId ORDER BY position ASC, occurrenceId ASC")
    List<PlaylistSong> getPlaylistSongs(long playlistId);

    class OccurrencePosition {
        public long occurrenceId;
        public int position;
    }

    @Query("SELECT occurrenceId, position FROM playlist_songs WHERE playlistId = :playlistId "
            + "ORDER BY position ASC, occurrenceId ASC")
    List<OccurrencePosition> getOccurrencePositions(long playlistId);

    @Query("UPDATE playlist_songs SET position = :position WHERE occurrenceId = :occurrenceId")
    void updateOccurrencePosition(long occurrenceId, int position);

    /** Move the selected occurrence to the position occupied by the target. */
    @Transaction
    default void moveOccurrence(long playlistId, long occurrenceId, long targetOccurrenceId) {
        if (occurrenceId == targetOccurrenceId) return;
        List<OccurrencePosition> positions = getOccurrencePositions(playlistId);
        int from = -1;
        int to = -1;
        for (int i = 0; i < positions.size(); i++) {
            long id = positions.get(i).occurrenceId;
            if (id == occurrenceId) from = i;
            if (id == targetOccurrenceId) to = i;
        }
        if (from == -1 || to == -1) return;

        positions.add(to, positions.remove(from));
        for (int i = 0; i < positions.size(); i++) {
            OccurrencePosition row = positions.get(i);
            if (row.position != i) updateOccurrencePosition(row.occurrenceId, i);
        }
    }

    @Query("SELECT COUNT(*) FROM playlist_songs WHERE playlistId = :playlistId")
    int getSongCount(long playlistId);

    @Query("SELECT COUNT(*) FROM playlist_songs WHERE playlistId = :playlistId")
    LiveData<Integer> getSongCountLive(long playlistId);

    /** Returns song count for every playlist — used to populate counts in the list view. */
    @Query("SELECT playlistId, COUNT(*) AS count FROM playlist_songs GROUP BY playlistId")
    LiveData<List<PlaylistSongCount>> getSongCountsLive();

    @Query("SELECT EXISTS(SELECT 1 FROM playlist_songs WHERE playlistId = :playlistId AND songId = :songId)")
    boolean isSongInPlaylist(long playlistId, long songId);

    @Query("UPDATE playlist_songs SET title = :title, artist = :artist, album = :album WHERE songId = :songId")
    void updateSongMetadata(long songId, String title, String artist, String album);
}
