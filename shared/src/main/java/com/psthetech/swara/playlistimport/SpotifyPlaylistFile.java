package com.psthetech.swara.playlistimport;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Reads the music rows from Spotify's Playlist and YourLibrary account-data files. */
public final class SpotifyPlaylistFile {
    private static final int MAX_JSON_DEPTH = 32;

    public static final class Playlist {
        public final String name;
        public final List<PlaylistImporter.Entry> entries;

        private Playlist(String name, List<PlaylistImporter.Entry> entries) {
            this.name = name;
            this.entries = Collections.unmodifiableList(entries);
        }
    }

    private SpotifyPlaylistFile() {}

    public static List<Playlist> read(Reader source, String likedSongsName) throws IOException {
        String json = readDocument(source);
        try {
            JSONObject document = new JSONObject(json);
            JSONArray lists = document.optJSONArray("playlists");
            List<Playlist> playlists = new ArrayList<>();
            int entryCount = 0;
            if (lists != null) {
                for (int i = 0; i < lists.length(); i++) {
                    JSONObject playlist = lists.optJSONObject(i);
                    if (playlist == null) continue;
                    JSONArray items = playlist.optJSONArray("items");
                    if (items == null) continue;
                    entryCount = checkSize(entryCount, items);
                    List<PlaylistImporter.Entry> entries = new ArrayList<>();
                    for (int j = 0; j < items.length(); j++) {
                        JSONObject row = items.optJSONObject(j);
                        if (row == null) continue;
                        JSONObject track = row.optJSONObject("track");
                        if (track != null) {
                            add(entries, text(track, "trackName"), text(track, "artistName"),
                                    text(track, "albumName"), track.optLong("durationMs", -1));
                        } else {
                            add(entries, text(row, "localTrack"), "", "", -1);
                        }
                    }
                    if (!entries.isEmpty()) playlists.add(new Playlist(text(playlist, "name"), entries));
                }
                return playlists;
            }
            JSONArray tracks = document.optJSONArray("tracks");
            if (tracks == null) throw new IOException("Missing Spotify playlists or saved tracks");
            checkSize(0, tracks);
            List<PlaylistImporter.Entry> entries = new ArrayList<>();
            for (int j = 0; j < tracks.length(); j++) {
                JSONObject track = tracks.optJSONObject(j);
                if (track != null) add(entries, text(track, "track"), text(track, "artist"),
                        text(track, "album"), track.optLong("duration_ms", -1));
            }
            return entries.isEmpty() ? Collections.emptyList()
                    : Collections.singletonList(new Playlist(likedSongsName, entries));
        } catch (JSONException failure) {
            throw new IOException("Invalid Spotify playlist JSON", failure);
        }
    }

    private static int checkSize(int previous, JSONArray rows) throws IOException {
        if (rows.length() > PlaylistImporter.MAX_ENTRIES - previous) {
            throw new PlaylistImporter.PlaylistTooLargeException();
        }
        return previous + rows.length();
    }

    private static void add(List<PlaylistImporter.Entry> entries, String title, String artist,
                            String album, long duration) {
        if (!title.isEmpty()) entries.add(new PlaylistImporter.Entry(title, artist, album, "", duration));
    }

    private static String text(JSONObject object, String key) {
        Object value = object.opt(key);
        return value instanceof String ? ((String) value).trim() : "";
    }

    private static String readDocument(Reader source) throws IOException {
        Reader input = PlaylistImporter.boundedReader(source);
        StringBuilder result = new StringBuilder();
        char[] buffer = new char[4096];
        boolean inString = false;
        boolean escape = false;
        int depth = 0;
        for (int count; (count = input.read(buffer)) >= 0;) {
            for (int i = 0; i < count; i++) {
                char c = buffer[i];
                if (inString) {
                    if (escape) escape = false;
                    else if (c == '\\') escape = true;
                    else if (c == '"') inString = false;
                } else if (c == '"') inString = true;
                else if (c == '{' || c == '[') {
                    if (++depth > MAX_JSON_DEPTH) throw new IOException("Playlist JSON is too deeply nested");
                } else if (c == '}' || c == ']') {
                    if (--depth < 0) throw new IOException("Unbalanced playlist JSON");
                } else if (c == '\'' || c == '#' || c == '/') {
                    throw new IOException("Invalid playlist JSON");
                }
            }
            result.append(buffer, 0, count);
        }
        if (inString || depth != 0) throw new IOException("Incomplete playlist JSON");
        if (result.length() > 0 && result.charAt(0) == '\uFEFF') result.deleteCharAt(0);
        return result.toString();
    }
}
