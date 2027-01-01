package com.psthetech.swara.desktop;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

final class DesktopLibraryState {
    private final Path file = Path.of(System.getProperty("user.home"), ".swara", "library.json");
    private final Set<String> favorites = new LinkedHashSet<>();
    private final List<String> recent = new ArrayList<>();
    private final Map<String, List<String>> playlists = new LinkedHashMap<>();
    private String folder;
    private int volume = 85;
    private double speed = 1;
    private boolean favoritesMerged;
    private JSONObject session;

    DesktopLibraryState() {
        if (!Files.isRegularFile(file)) return;
        try {
            JSONObject data = new JSONObject(Files.readString(file));
            folder = data.optString("folder", null);
            volume = Math.max(0, Math.min(100, data.optInt("volume", 85)));
            double storedSpeed = data.optDouble("speed", 1);
            if (storedSpeed >= 0.5 && storedSpeed <= 2) speed = storedSpeed;
            favorites.addAll(strings(data.optJSONArray("favorites")));
            favoritesMerged = data.optBoolean("favoritesMerged");
            session = data.optJSONObject("session");
            recent.addAll(strings(data.optJSONArray("recent")));
            JSONObject lists = data.optJSONObject("playlists");
            if (lists != null) lists.keySet().forEach(name -> playlists.put(name, strings(lists.optJSONArray(name))));
        } catch (IOException | org.json.JSONException ignored) { }
    }

    private static List<String> strings(JSONArray array) {
        List<String> values = new ArrayList<>();
        if (array != null) for (int i = 0; i < array.length(); i++) {
            String value = array.optString(i, "");
            if (!value.isEmpty()) values.add(value);
        }
        return values;
    }

    Set<String> favorites() { return favorites; }
    List<String> recent() { return recent; }
    Map<String, List<String>> playlists() { return playlists; }
    String folder() { return folder; }
    int volume() { return volume; }
    double speed() { return speed; }
    void folder(Path path) { folder = path.toString(); save(); }
    void volume(int value) { volume = value; save(); }
    boolean speed(double value) { speed = value; return save(); }

    boolean favoritesMerged() { return favoritesMerged; }
    void favoritesMerged(boolean value) { favoritesMerged = value; save(); }
    /** The queue as it was last left, or null. */
    JSONObject session() { return session; }
    boolean session(JSONObject value) { session = value; return save(); }

    boolean addImportedPlaylist(String name, List<String> tracks) {
        if (playlists.putIfAbsent(name, tracks) != null) return false;
        if (save()) return true;
        playlists.remove(name);
        return false;
    }

    void played(String key) {
        recent.remove(key);
        recent.add(0, key);
        if (recent.size() > 30) recent.remove(recent.size() - 1);
        save();
    }

    boolean save() {
        Path temp = null;
        try {
            Files.createDirectories(file.getParent());
            temp = Files.createTempFile(file.getParent(), "library-", ".json");
            Files.writeString(temp, new JSONObject().put("folder", folder).put("favorites", favorites)
                    .put("recent", recent).put("playlists", playlists).put("volume", volume).put("speed", speed)
                    .put("favoritesMerged", favoritesMerged).put("session", session).toString(2));
            try {
                Files.move(temp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(temp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException ignored) {
            if (temp != null) try { Files.deleteIfExists(temp); } catch (IOException ignoredCleanup) { }
            return false;
        }
    }
}
