package com.psthetech.swara.data.db;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

import com.psthetech.swara.data.db.dao.ArtistAliasDao;
import com.psthetech.swara.data.db.dao.FavoriteDao;
import com.psthetech.swara.data.db.dao.ListenEventDao;
import com.psthetech.swara.data.db.dao.MixDao;
import com.psthetech.swara.data.db.dao.MoodDao;
import com.psthetech.swara.data.db.dao.MoodOverrideDao;
import com.psthetech.swara.data.db.dao.PlayHistoryDao;
import com.psthetech.swara.data.db.dao.PlaylistDao;
import com.psthetech.swara.data.db.dao.WrappedDao;
import com.psthetech.swara.data.db.entity.ArtistAlias;
import com.psthetech.swara.data.db.entity.ListenDaily;
import com.psthetech.swara.data.db.entity.ListenHourly;
import com.psthetech.swara.data.db.entity.Recap;
import com.psthetech.swara.data.db.entity.SongSnapshot;
import com.psthetech.swara.data.db.entity.FavoriteSong;
import com.psthetech.swara.data.db.entity.ListenEvent;
import com.psthetech.swara.data.db.entity.Mix;
import com.psthetech.swara.data.db.entity.MoodOverride;
import com.psthetech.swara.data.db.entity.PlayHistory;
import com.psthetech.swara.data.db.entity.Playlist;
import com.psthetech.swara.data.db.entity.PlaylistSong;
import com.psthetech.swara.data.db.entity.SongMood;

/**
 * Swara V2 Room database.
 *
 * Version history:
 *  1  — Initial schema (placeholder)
 *  2  — Added albumId to FavoriteSong, Playlist, PlaylistSong, PlayHistory entities.
 *  3  — Added artworkPath column to playlists table (nullable, default NULL).
 *  4  — Added song_mood, listen_events and mixes tables (Vibe Mode recommender).
 *  5  — Added mood_override table (user mood corrections).
 *  6  — Added listen_daily, listen_hourly, song_snapshot and recap tables (Swara Wrapped).
 *  7  — Added artist_alias table (manual artist-credit merge overrides).
 *  8  — Gave playlist entries individual occurrence IDs.
 *
 * NO allowMainThreadQueries — all access must be on a background thread via ExecutorService.
 *
 * Singleton pattern with double-checked locking.
 */
@Database(
    entities = {FavoriteSong.class, Playlist.class, PlaylistSong.class, PlayHistory.class,
            SongMood.class, ListenEvent.class, Mix.class, MoodOverride.class,
            ListenDaily.class, ListenHourly.class, SongSnapshot.class, Recap.class, ArtistAlias.class},
    version = 8,
    exportSchema = true
)
public abstract class AppDatabase extends RoomDatabase {

    public abstract FavoriteDao favoriteDao();
    public abstract PlaylistDao playlistDao();
    public abstract PlayHistoryDao playHistoryDao();
    public abstract MoodDao moodDao();
    public abstract ListenEventDao listenEventDao();
    public abstract MixDao mixDao();
    public abstract MoodOverrideDao moodOverrideDao();
    public abstract WrappedDao wrappedDao();
    public abstract ArtistAliasDao artistAliasDao();

    // ===== Migrations =====

    /**
     * V2 → V3: Add nullable artworkPath column to playlists.
     * Safe ALTER TABLE — no data loss.
     */
    static final Migration MIGRATION_2_3 = new Migration(2, 3) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase database) {
            boolean hasColumn = false;
            try (android.database.Cursor cursor = database.query("PRAGMA table_info(playlists)")) {
                int nameIndex = cursor.getColumnIndex("name");
                while (cursor.moveToNext()) {
                    if ("artworkPath".equals(cursor.getString(nameIndex))) {
                        hasColumn = true;
                        break;
                    }
                }
            }
            if (!hasColumn) {
                database.execSQL("ALTER TABLE playlists ADD COLUMN artworkPath TEXT");
            }
        }
    };

    /** V3 -> V4: add song_mood, listen_events and mixes tables. */
    public static final Migration MIGRATION_3_4 = new Migration(3, 4) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS `song_mood` (`songId` INTEGER NOT NULL, `valence` REAL NOT NULL, `energy` REAL NOT NULL, `tempoBpm` REAL NOT NULL, `rawFeatures` BLOB, `scorerVersion` INTEGER NOT NULL, `status` INTEGER NOT NULL, `analyzedAt` INTEGER NOT NULL, PRIMARY KEY(`songId`))");
            database.execSQL("CREATE TABLE IF NOT EXISTS `listen_events` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `songId` INTEGER NOT NULL, `type` INTEGER NOT NULL, `positionMs` INTEGER NOT NULL, `timestamp` INTEGER NOT NULL, `hourOfDay` INTEGER NOT NULL)");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_listen_events_songId` ON `listen_events` (`songId`)");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_listen_events_timestamp` ON `listen_events` (`timestamp`)");
            database.execSQL("CREATE TABLE IF NOT EXISTS `mixes` (`mixKey` TEXT NOT NULL, `title` TEXT, `songIds` TEXT, `builtAt` INTEGER NOT NULL, PRIMARY KEY(`mixKey`))");
        }
    };

    /** V4 -> V5: add the mood_override table. */
    public static final Migration MIGRATION_4_5 = new Migration(4, 5) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS `mood_override` (`songId` INTEGER NOT NULL, `label` TEXT NOT NULL, `setAt` INTEGER NOT NULL, PRIMARY KEY(`songId`))");
        }
    };

    /** V5 -> V6: Swara Wrapped aggregates (never trimmed) and stored recaps. */
    public static final Migration MIGRATION_5_6 = new Migration(5, 6) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase database) {
            // SQL copied from schemas/.../6.json
            database.execSQL("CREATE TABLE IF NOT EXISTS `listen_daily` (`day` INTEGER NOT NULL, `songId` INTEGER NOT NULL, `playedMs` INTEGER NOT NULL, `plays` INTEGER NOT NULL, `finishes` INTEGER NOT NULL, `skips` INTEGER NOT NULL, `repeats` INTEGER NOT NULL, `vibeStarts` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`day`, `songId`))");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_listen_daily_songId` ON `listen_daily` (`songId`)");
            database.execSQL("CREATE TABLE IF NOT EXISTS `listen_hourly` (`day` INTEGER NOT NULL, `hour` INTEGER NOT NULL, `playedMs` INTEGER NOT NULL, PRIMARY KEY(`day`, `hour`))");
            database.execSQL("CREATE TABLE IF NOT EXISTS `song_snapshot` (`songId` INTEGER NOT NULL, `title` TEXT, `artist` TEXT, `artistKey` TEXT, `album` TEXT, `albumId` INTEGER NOT NULL, `firstHeardDay` INTEGER NOT NULL, PRIMARY KEY(`songId`))");
            database.execSQL("CREATE TABLE IF NOT EXISTS `recap` (`recapKey` TEXT NOT NULL, `periodStart` INTEGER NOT NULL, `periodEnd` INTEGER NOT NULL, `statsJson` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `seen` INTEGER NOT NULL, `bannerDismissed` INTEGER NOT NULL, PRIMARY KEY(`recapKey`))");
        }
    };

    /** V6 -> V7: manual artist alias overrides. */
    public static final Migration MIGRATION_6_7 = new Migration(6, 7) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS `artist_alias` (`from_key` TEXT NOT NULL, `to_key` TEXT, `created_at` INTEGER NOT NULL, PRIMARY KEY(`from_key`))");
        }
    };

    /** V7 -> V8: preserve existing rows while allowing a recording to occur more than once. */
    public static final Migration MIGRATION_7_8 = new Migration(7, 8) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE `playlist_songs_new` (`occurrenceId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `playlistId` INTEGER NOT NULL, `songId` INTEGER NOT NULL, `position` INTEGER NOT NULL, `title` TEXT, `artist` TEXT, `album` TEXT, `albumId` INTEGER NOT NULL, `duration` INTEGER NOT NULL, FOREIGN KEY(`playlistId`) REFERENCES `playlists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)");
            database.execSQL("INSERT INTO `playlist_songs_new` (`playlistId`, `songId`, `position`, `title`, `artist`, `album`, `albumId`, `duration`) "
                    + "SELECT `playlistId`, `songId`, `position`, `title`, `artist`, `album`, `albumId`, `duration` FROM `playlist_songs` ORDER BY `playlistId`, `position`, `rowid`");
            database.execSQL("DROP TABLE `playlist_songs`");
            database.execSQL("ALTER TABLE `playlist_songs_new` RENAME TO `playlist_songs`");
            database.execSQL("CREATE INDEX `index_playlist_songs_playlistId_position` ON `playlist_songs` (`playlistId`, `position`)");
            database.execSQL("CREATE INDEX `index_playlist_songs_songId_playlistId` ON `playlist_songs` (`songId`, `playlistId`)");
        }
    };

    // ===== Singleton =====

    private static volatile AppDatabase INSTANCE;

    public static AppDatabase getInstance(Context context) {
        if (INSTANCE == null) {
            synchronized (AppDatabase.class) {
                if (INSTANCE == null) {
                    INSTANCE = Room.databaseBuilder(
                                    context.getApplicationContext(),
                                    AppDatabase.class,
                                    "swara_v2.db"
                            )
                            .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8)
                            // Destructive fallback only for schema versions before v2
                            .fallbackToDestructiveMigrationFrom(1)
                            .fallbackToDestructiveMigrationOnDowngrade()
                            .build();
                }
            }
        }
        return INSTANCE;
    }
}
