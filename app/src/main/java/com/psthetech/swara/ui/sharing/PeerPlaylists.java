package com.psthetech.swara.ui.sharing;

import com.psthetech.swara.SwaraApplication;
import com.psthetech.swara.data.db.AppDatabase;
import com.psthetech.swara.data.db.entity.FavoriteSong;
import com.psthetech.swara.data.db.entity.Playlist;
import com.psthetech.swara.data.db.entity.PlaylistSong;
import com.psthetech.swara.data.repository.PlaylistArtworkStore;
import com.psthetech.swara.data.repository.PlaylistRepository;
import com.psthetech.swara.domain.model.Song;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Playlist operations from a paired PC. Writes go through {@link PlaylistRepository}, so the phone's
 * screens update by themselves.
 */
final class PeerPlaylists {
    private PeerPlaylists() {}

    /** Runs on a sharing thread. */
    static String apply(String request, Map<String, Song> songs) throws IOException {
        try {
            JSONObject operation = new JSONObject(request);
            AppDatabase db = AppDatabase.getInstance(SwaraApplication.getInstance());
            PlaylistRepository repository = new PlaylistRepository(db);
            String op = operation.getString("op");
            long id = operation.optLong("id");
            String name = operation.optString("name").trim();
            if (name.length() > 100) name = name.substring(0, 100);
            // Only songs this phone is sharing can be added.
            Song song = songs.get(operation.optString("song"));
            switch (op) {
                case "create":
                    if (name.isEmpty()) break;
                    if (song == null) repository.createPlaylist(name, null);
                    else repository.createPlaylistAndAddSong(name, song, null);
                    break;
                case "rename":
                    if (!name.isEmpty()) repository.renamePlaylist(id, name);
                    break;
                case "delete":
                    repository.deletePlaylistWithArtwork(id,
                            new PlaylistArtworkStore(SwaraApplication.getInstance()));
                    break;
                case "add":
                    // The playlist may have been deleted on the phone since the PC last looked.
                    if (song != null && exists(db, id)) repository.addSongToPlaylistChecked(id, "", song, null);
                    break;
                case "remove":
                    long songId = Long.parseLong(operation.getString("song"));
                    repository.removeSongFromPlaylist(id, songId);
                    break;
                case "favorite":
                    if (song != null) SwaraApplication.getInstance().getDbExecutor().execute(() -> {
                        if (!db.favoriteDao().isFavorite(song.getId())) {
                            db.favoriteDao().addFavorite(new FavoriteSong(song.getId(), song.getTitle(),
                                    song.getArtist(), song.getAlbum(), song.getAlbumId(), song.getDuration(),
                                    System.currentTimeMillis()));
                        }
                    });
                    break;
                case "unfavorite":
                    long favorite = Long.parseLong(operation.getString("song"));
                    SwaraApplication.getInstance().getDbExecutor()
                            .execute(() -> db.favoriteDao().removeFavoriteById(favorite));
                    break;
                case "list":
                    break;
                default:
                    throw new IOException("Unknown playlist operation.");
            }
            // The database executor is single-threaded, so this read follows the write above.
            return SwaraApplication.getInstance().getDbExecutor().submit(() -> list(db)).get(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted.", e);
        } catch (JSONException | ExecutionException | TimeoutException | NumberFormatException e) {
            throw new IOException("Playlist request failed.", e);
        }
    }

    private static boolean exists(AppDatabase db, long id)
            throws InterruptedException, ExecutionException, TimeoutException {
        return SwaraApplication.getInstance().getDbExecutor()
                .submit(() -> db.playlistDao().getPlaylistById(id) != null).get(10, TimeUnit.SECONDS);
    }

    private static String list(AppDatabase db) throws JSONException {
        JSONArray playlists = new JSONArray();
        for (Playlist playlist : db.playlistDao().getAllPlaylists()) {
            JSONArray ids = new JSONArray();
            for (PlaylistSong item : db.playlistDao().getPlaylistSongs(playlist.id)) {
                ids.put(Long.toString(item.songId));
            }
            playlists.put(new JSONObject().put("id", playlist.id).put("name", playlist.name).put("songs", ids));
        }
        JSONArray favorites = new JSONArray();
        for (FavoriteSong item : db.favoriteDao().getAllFavorites()) favorites.put(Long.toString(item.id));
        return new JSONObject().put("playlists", playlists).put("favorites", favorites).toString();
    }
}
