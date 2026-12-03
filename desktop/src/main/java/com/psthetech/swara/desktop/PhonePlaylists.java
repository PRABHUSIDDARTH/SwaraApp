package com.psthetech.swara.desktop;

import com.psthetech.swara.lan.LanLibrary;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The paired phone's playlists. The phone owns them: every change is sent as one operation and the
 * reply replaces this copy. Requests run one at a time, so an older reply never overwrites a newer one.
 */
final class PhonePlaylists {
    record Playlist(long id, String name, List<String> songs) {}

    private final Supplier<LanLibrary.Peer> peer;
    private final Runnable changed;
    private final java.util.function.Consumer<String> problem;
    private final ExecutorService io = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "swara-playlists");
        thread.setDaemon(true);
        return thread;
    });
    private final Timer poll = new Timer(10_000, event -> refresh());
    private List<Playlist> playlists = List.of();
    /** Receives the phone's favorite song ids after every reply that has them. */
    java.util.function.Consumer<java.util.Set<String>> favorites = ids -> {};

    PhonePlaylists(Supplier<LanLibrary.Peer> peer, Runnable changed, java.util.function.Consumer<String> problem) {
        this.peer = peer;
        this.changed = changed;
        this.problem = problem;
    }

    List<Playlist> all() { return playlists; }

    Playlist get(long id) {
        return playlists.stream().filter(p -> p.id() == id).findFirst().orElse(null);
    }

    void start() { poll.start(); refresh(); }

    void stop() { poll.stop(); io.shutdownNow(); }

    void refresh() { send(new JSONObject().put("op", "list"), false); }

    void create(String name, String song) {
        send(new JSONObject().put("op", "create").put("name", name).put("song", song), true);
    }

    void rename(long id, String name) { send(new JSONObject().put("op", "rename").put("id", id).put("name", name), true); }
    void delete(long id) { send(new JSONObject().put("op", "delete").put("id", id), true); }
    void add(long id, String song) { send(new JSONObject().put("op", "add").put("id", id).put("song", song), true); }
    void remove(long id, String song) { send(new JSONObject().put("op", "remove").put("id", id).put("song", song), true); }

    void favorite(String song, boolean on) {
        send(new JSONObject().put("op", on ? "favorite" : "unfavorite").put("song", song), true);
    }

    private void send(JSONObject operation, boolean userAction) {
        LanLibrary.Peer target = peer.get();
        if (target == null || io.isShutdown()) return;
        io.execute(() -> {
            try {
                String reply = target.playlists(operation.toString());
                List<Playlist> fresh = parse(reply);
                JSONArray liked = new JSONObject(reply).optJSONArray("favorites");
                SwingUtilities.invokeLater(() -> {
                    if (liked != null) {
                        java.util.Set<String> ids = new java.util.HashSet<>();
                        for (int i = 0; i < liked.length(); i++) ids.add(liked.getString(i));
                        favorites.accept(ids);
                    }
                    if (!fresh.equals(playlists)) {
                        playlists = fresh;
                        changed.run();
                    }
                });
            } catch (IOException | org.json.JSONException e) {
                // A missed background read is retried in ten seconds; a lost change must be reported.
                if (userAction) SwingUtilities.invokeLater(() ->
                        problem.accept("The phone did not save that change. Keep sharing on and update the phone app."));
            }
        });
    }

    private static List<Playlist> parse(String reply) {
        JSONArray list = new JSONObject(reply).getJSONArray("playlists");
        List<Playlist> result = new ArrayList<>();
        for (int i = 0; i < list.length(); i++) {
            JSONObject item = list.getJSONObject(i);
            JSONArray ids = item.getJSONArray("songs");
            List<String> songs = new ArrayList<>();
            for (int j = 0; j < ids.length(); j++) songs.add(ids.getString(j));
            result.add(new Playlist(item.getLong("id"), item.getString("name"), List.copyOf(songs)));
        }
        return List.copyOf(result);
    }
}
