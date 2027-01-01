package com.psthetech.swara.playlistimport;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Reads public playlist metadata through YouTube Data API v3. */
public final class YouTubePlaylist {
    private static final String API = "https://youtube.googleapis.com/youtube/v3/";
    private static final int MAX_PAGE_CHARACTERS = 524_288;

    public final String title;
    public final List<PlaylistImporter.Entry> entries;

    private YouTubePlaylist(String title, List<PlaylistImporter.Entry> entries) {
        this.title = title;
        this.entries = entries;
    }

    public static String playlistId(String input) {
        String candidate = input.trim();
        if (candidate.matches("[A-Za-z0-9_-]{10,100}")) return candidate;
        try {
            URI link = URI.create(candidate);
            if (!"https".equalsIgnoreCase(link.getScheme()) || link.getHost() == null
                    || link.getUserInfo() != null || link.getPort() != -1) return "";
            String host = link.getHost().toLowerCase(Locale.ROOT);
            if (!(host.equals("youtube.com") || host.equals("www.youtube.com")
                    || host.equals("m.youtube.com") || host.equals("music.youtube.com")
                    || host.equals("youtu.be"))) return "";
            String query = link.getRawQuery();
            if (query == null) return "";
            for (String param : query.split("&")) {
                if (param.startsWith("list=")) {
                    String id = param.substring(5);
                    return id.matches("[A-Za-z0-9_-]{10,100}") ? id : "";
                }
            }
        } catch (IllegalArgumentException invalidLink) {
            return "";
        }
        return "";
    }

    public static YouTubePlaylist load(String id, String key) throws IOException {
        if (!id.matches("[A-Za-z0-9_-]{10,100}") || !key.matches("[A-Za-z0-9_-]{12,150}")) {
            throw new IOException("Invalid YouTube Data API key or playlist ID");
        }
        JSONObject metadata = fetch("playlists", "part=snippet&id=" + id + "&fields=items(snippet(title))", key);
        JSONArray descriptions = metadata.optJSONArray("items");
        JSONObject playlist = descriptions == null ? null : descriptions.optJSONObject(0);
        JSONObject snippet = playlist == null ? null : playlist.optJSONObject("snippet");
        String title = snippet == null ? "" : snippet.optString("title", "").trim();
        List<PlaylistImporter.Entry> entries = new ArrayList<>();
        Set<String> pageTokens = new HashSet<>();
        String pageToken = "";
        do {
            String fields = "nextPageToken,items(snippet(title,videoOwnerChannelTitle,resourceId(videoId)))";
            JSONObject page = fetch("playlistItems", "part=snippet&maxResults=50&playlistId=" + id
                    + "&fields=" + encode(fields) + "&pageToken=" + encode(pageToken), key);
            entries.addAll(entriesFromPage(page));
            if (entries.size() > PlaylistImporter.MAX_ENTRIES) {
                throw new PlaylistImporter.PlaylistTooLargeException();
            }
            pageToken = page.optString("nextPageToken", "");
            if (pageToken.isEmpty()) break;
            if (pageTokens.size() >= 200 || !pageTokens.add(pageToken)) {
                throw new IOException("YouTube playlist pagination was interrupted");
            }
        } while (true);
        return new YouTubePlaylist(title, entries);
    }

    static List<PlaylistImporter.Entry> entriesFromPage(JSONObject page) {
        List<PlaylistImporter.Entry> entries = new ArrayList<>();
        JSONArray items = page.optJSONArray("items");
        if (items == null) return entries;
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            JSONObject snippet = item == null ? null : item.optJSONObject("snippet");
            if (snippet == null) continue;
            String title = snippet.optString("title", "").trim();
            if (title.isEmpty() || title.equals("Private video") || title.equals("Deleted video")) continue;
            String owner = snippet.optString("videoOwnerChannelTitle", "");
            String artist = owner.endsWith(" - Topic") ? owner.substring(0, owner.length() - 8) : "";
            int split = title.indexOf(" - ");
            if (artist.isEmpty() && split > 0) {
                artist = title.substring(0, split);
                title = title.substring(split + 3);
            }
            JSONObject resource = snippet.optJSONObject("resourceId");
            String videoId = resource == null ? "" : resource.optString("videoId", "");
            String link = videoId.matches("[A-Za-z0-9_-]{11}")
                    ? "https://music.youtube.com/watch?v=" + videoId : "";
            entries.add(new PlaylistImporter.Entry(title, artist, "", link, -1));
        }
        return entries;
    }

    private static JSONObject fetch(String endpoint, String params, String key) throws IOException {
        HttpURLConnection client = (HttpURLConnection) new URL(API + endpoint + "?" + params).openConnection();
        client.setConnectTimeout(10_000);
        client.setReadTimeout(10_000);
        client.setInstanceFollowRedirects(false);
        client.setRequestProperty("Accept", "application/json");
        client.setRequestProperty("X-Goog-Api-Key", key);
        try {
            int status = client.getResponseCode();
            if (status != 200) throw new IOException("YouTube Data API HTTP " + status);
            try (InputStream body = client.getInputStream();
                 InputStreamReader json = new InputStreamReader(body, StandardCharsets.UTF_8)) {
                StringBuilder text = new StringBuilder();
                char[] buffer = new char[4096];
                for (int count; (count = json.read(buffer)) >= 0;) {
                    if (count > MAX_PAGE_CHARACTERS - text.length()) throw new IOException("Playlist page too large");
                    text.append(buffer, 0, count);
                }
                return new JSONObject(text.toString());
            } catch (JSONException malformed) {
                throw new IOException("Invalid YouTube playlist response", malformed);
            }
        } finally {
            client.disconnect();
        }
    }

    private static String encode(String value) throws IOException {
        return URLEncoder.encode(value, StandardCharsets.UTF_8.name());
    }
}
