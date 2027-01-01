package com.psthetech.swara;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;

import android.database.sqlite.SQLiteConstraintException;

import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;

import com.psthetech.swara.data.db.AppDatabase;
import com.psthetech.swara.data.db.dao.PlaylistDao;
import com.psthetech.swara.data.db.entity.PlaylistSong;
import com.psthetech.swara.data.repository.PlaylistRepository;
import com.psthetech.swara.domain.model.Song;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

public class PlaylistImportPersistenceTest {
    private AppDatabase db;
    private PlaylistDao dao;
    private PlaylistRepository repository;

    @Before
    public void createDb() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase.class)
                .build();
        dao = db.playlistDao();
        repository = new PlaylistRepository(db);
    }

    @After
    public void closeDb() {
        db.close();
    }

    @Test
    public void savesRepeatsAndEditsOccurrencesIndividually() throws Exception {
        Song repeat = song(11);
        long playlist = repository.importPlaylistBlocking(" Road trip ", Arrays.asList(repeat, song(22), repeat));
        assertEquals("Road trip", dao.getPlaylistById(playlist).name);
        List<PlaylistSong> entries = dao.getPlaylistSongs(playlist);
        assertEquals(Arrays.asList(11L, 22L, 11L), songIds(entries));
        assertEquals(Arrays.asList(0, 1, 2), entries.stream().map(row -> row.position).collect(Collectors.toList()));
        long first = entries.get(0).occurrenceId;
        long middle = entries.get(1).occurrenceId;
        long last = entries.get(2).occurrenceId;
        assertNotEquals(first, last);

        repository.moveOccurrence(playlist, last, first);
        awaitPlaylistWrites();
        assertEquals(Arrays.asList(last, first, middle), occurrenceIds(dao.getPlaylistSongs(playlist)));

        repository.removeOccurrence(playlist, first);
        awaitPlaylistWrites();
        assertEquals(Arrays.asList(last, middle), occurrenceIds(dao.getPlaylistSongs(playlist)));

        long secondPlaylist = repository.importPlaylistBlocking("Other", Arrays.asList(repeat, repeat));
        repository.deleteSongFromAllPlaylists(repeat.getId());
        awaitPlaylistWrites();
        assertEquals(Collections.singletonList(middle), occurrenceIds(dao.getPlaylistSongs(playlist)));
        assertEquals(0, dao.getSongCount(secondPlaylist));
    }

    @Test
    public void normalAppendsStillSkipRepeatsAndAppendAfterGaps() throws Exception {
        Song repeat = song(11);
        Song fresh = song(44);
        long playlist = repository.importPlaylistBlocking("Road trip", Arrays.asList(repeat, song(22), repeat));
        repository.removeOccurrence(playlist, dao.getPlaylistSongs(playlist).get(1).occurrenceId);
        repository.addSongToPlaylist(playlist, repeat);
        repository.addSongsToPlaylist(playlist, Arrays.asList(fresh, repeat, fresh));
        repository.addSongToPlaylist(playlist, fresh);
        awaitPlaylistWrites();
        List<PlaylistSong> entries = dao.getPlaylistSongs(playlist);
        assertEquals(Arrays.asList(11L, 11L, 44L), songIds(entries));
        assertEquals(Arrays.asList(0, 2, 3), entries.stream().map(row -> row.position).collect(Collectors.toList()));
    }

    @Test
    public void bulkAddReportsCommittedCountsAndMissingPlaylistAsFailure() throws Exception {
        long playlist = repository.importPlaylistBlocking("Road trip", Collections.singletonList(song(11)));
        CompletableFuture<List<Integer>> result = new CompletableFuture<>();
        repository.addSongsToPlaylist(playlist, Arrays.asList(song(11), song(22), song(22)),
                new PlaylistRepository.BulkAddCallback() {
                    @Override public void onResult(int added, int skipped) {
                        result.complete(Arrays.asList(added, skipped));
                    }

                    @Override public void onError() {
                        result.completeExceptionally(new AssertionError("Existing playlist should be writable"));
                    }
                });
        assertEquals(Arrays.asList(1, 2), result.get(10, TimeUnit.SECONDS));
        assertEquals(Arrays.asList(11L, 22L), songIds(dao.getPlaylistSongs(playlist)));

        CompletableFuture<Boolean> failed = new CompletableFuture<>();
        repository.addSongsToPlaylist(-1, Collections.singletonList(song(33)),
                new PlaylistRepository.BulkAddCallback() {
                    @Override public void onResult(int added, int skipped) {
                        failed.complete(false);
                    }

                    @Override public void onError() {
                        failed.complete(true);
                    }
                });
        assertEquals(true, failed.get(10, TimeUnit.SECONDS));
    }

    @Test
    public void recordingIdRemovalForOlderPeersKeepsLaterOccurrences() throws Exception {
        Song repeat = song(11);
        long playlist = repository.importPlaylistBlocking("Road trip", Arrays.asList(repeat, song(22), repeat));
        repository.removeSongFromPlaylist(playlist, repeat.getId());
        awaitPlaylistWrites();
        assertEquals(Arrays.asList(22L, 11L), songIds(dao.getPlaylistSongs(playlist)));
    }

    @Test
    public void failedSecondInsertRollsBackTheHeaderAndFirstOccurrence() {
        db.getOpenHelper().getWritableDatabase().execSQL(
                "CREATE TRIGGER fail_second BEFORE INSERT ON playlist_songs "
                        + "WHEN NEW.position = 1 BEGIN SELECT RAISE(ABORT, 'test failure'); END");
        assertThrows(SQLiteConstraintException.class, () -> repository.importPlaylistBlocking(
                "Road trip", Arrays.asList(song(11), song(22))));
        assertEquals(0, dao.getAllPlaylists().size());
    }

    private static void awaitPlaylistWrites() throws Exception {
        SwaraApplication.getInstance().getDbExecutor().submit(() -> {}).get(10, TimeUnit.SECONDS);
    }

    private static List<Long> occurrenceIds(List<PlaylistSong> entries) {
        return entries.stream().map(row -> row.occurrenceId).collect(Collectors.toList());
    }

    private static List<Long> songIds(List<PlaylistSong> entries) {
        return entries.stream().map(row -> row.songId).collect(Collectors.toList());
    }

    private static Song song(long id) {
        return new Song(id, "Track " + id, "Artist", "Album", 1, 180000, 0, 0, 0);
    }
}
