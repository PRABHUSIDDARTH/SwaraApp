package com.psthetech.swara;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.database.Cursor;

import androidx.room.testing.MigrationTestHelper;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory;
import androidx.test.platform.app.InstrumentationRegistry;

import com.psthetech.swara.data.db.AppDatabase;

import org.junit.Rule;
import org.junit.Test;

import java.io.IOException;
import java.util.Collections;

public class MigrationV8Test {
    private static final String DB = "migration-v8-test";

    @Rule
    public MigrationTestHelper helper = new MigrationTestHelper(
            InstrumentationRegistry.getInstrumentation(), AppDatabase.class,
            Collections.emptyList(), new FrameworkSQLiteOpenHelperFactory());

    @Test
    public void keepsPlaylistAndEveryEntryFieldAndPermitsRepeats() throws IOException {
        SupportSQLiteDatabase v7 = helper.createDatabase(DB, 7);
        v7.execSQL("INSERT INTO playlists VALUES (10, 'Road trip', 1, 2, 'cover.png')");
        v7.execSQL("INSERT INTO playlist_songs VALUES (10, 7, 4, 'T', 'A', 'Al', 3, 180000)");
        v7.execSQL("INSERT INTO playlist_songs VALUES (10, 6, 4, NULL, NULL, NULL, 0, 0)");
        v7.close();

        SupportSQLiteDatabase v8 = helper.runMigrationsAndValidate(DB, 8, true, AppDatabase.MIGRATION_7_8);
        try (Cursor playlist = v8.query("SELECT * FROM playlists WHERE id = 10")) {
            assertTrue(playlist.moveToFirst());
            assertEquals("Road trip", playlist.getString(1));
            assertEquals(1L, playlist.getLong(2));
            assertEquals(2L, playlist.getLong(3));
            assertEquals("cover.png", playlist.getString(4));
        }
        try (Cursor tracks = v8.query("SELECT occurrenceId, playlistId, songId, position, title, "
                + "artist, album, albumId, duration FROM playlist_songs ORDER BY position, occurrenceId")) {
            assertTrue(tracks.moveToFirst());
            long first = tracks.getLong(0);
            assertTrue(first > 0);
            assertEquals(10L, tracks.getLong(1));
            assertEquals(7L, tracks.getLong(2));
            assertEquals(4, tracks.getInt(3));
            assertEquals("T", tracks.getString(4));
            assertEquals("A", tracks.getString(5));
            assertEquals("Al", tracks.getString(6));
            assertEquals(3L, tracks.getLong(7));
            assertEquals(180000L, tracks.getLong(8));

            assertTrue(tracks.moveToNext());
            assertTrue(tracks.getLong(0) > first);
            assertEquals(10L, tracks.getLong(1));
            assertEquals(6L, tracks.getLong(2));
            assertEquals(4, tracks.getInt(3));
            assertNull(tracks.getString(4));
            assertNull(tracks.getString(5));
            assertNull(tracks.getString(6));
            assertEquals(0L, tracks.getLong(7));
            assertEquals(0L, tracks.getLong(8));
            assertFalse(tracks.moveToNext());
        }
        v8.execSQL("INSERT INTO playlist_songs (playlistId, songId, position, albumId, duration) "
                + "VALUES (10, 7, 5, 0, 0)");
        try (Cursor count = v8.query("SELECT COUNT(DISTINCT occurrenceId) FROM playlist_songs "
                + "WHERE playlistId = 10 AND songId = 7")) {
            assertTrue(count.moveToFirst());
            assertEquals(2, count.getInt(0));
        }
    }
}
