package com.psthetech.swara.desktop;

import com.psthetech.swara.lan.ListeningKey;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Listening history for Wrapped. "rows" and "hours" are what was heard on this PC; "phone" is the
 * latest copy received from the phone. A sync replaces that copy, so nothing is counted twice.
 */
final class Listening {
    record Top(String title, double seconds) {}
    record Summary(double seconds, double phoneSeconds, int days, int songs, int peakHour, List<Top> top) {}

    private final Path file;
    private JSONObject data = new JSONObject();
    private double unsaved;

    Listening(Path file) {
        this.file = file;
        try {
            if (Files.isRegularFile(file)) data = new JSONObject(Files.readString(file));
        } catch (IOException | org.json.JSONException ignored) { }
    }

    synchronized void add(String title, double seconds, boolean newPlay, LocalDate day, int hour) {
        add(title, "", "", seconds, newPlay, day, hour);
    }

    synchronized void add(String title, String artist, String album, double seconds, boolean newPlay,
                          LocalDate day, int hour) {
        int date = day.getYear() * 10000 + day.getMonthValue() * 100 + day.getDayOfMonth();
        JSONObject row = child(child(data, "rows"), date + "|" + title);
        row.put("day", date).put("title", title);
        if (!artist.isBlank()) row.put("artist", artist);
        if (!album.isBlank()) row.put("album", album);
        if (!row.has("first")) row.put("first", System.currentTimeMillis());
        row.put("ms", row.optLong("ms") + Math.round(seconds * 1000));
        row.put("plays", row.optInt("plays") + (newPlay ? 1 : 0));
        JSONObject slot = child(child(data, "hours"), date + "|" + hour);
        slot.put("day", date).put("hour", hour);
        slot.put("ms", slot.optLong("ms") + Math.round(seconds * 1000));
        unsaved += seconds;
        if (unsaved >= 15) save();
    }

    void add(String title, String artist, String album, double seconds, boolean newPlay) {
        add(title, artist, album, seconds, newPlay, LocalDate.now(), LocalTime.now().getHour());
    }

    /** Every recorded row from this PC and the phone, all years. */
    synchronized List<WrappedStory.Row> rows() {
        List<WrappedStory.Row> result = new ArrayList<>();
        JSONObject phone = data.optJSONObject("phone");
        for (JSONArray rows : new JSONArray[]{values("rows"), phone == null ? null : phone.optJSONArray("rows")}) {
            for (int i = 0; rows != null && i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                result.add(new WrappedStory.Row(row.getInt("day"), row.getString("title"),
                        row.optString("artist"), row.optString("album"), row.getLong("ms") / 1000.0,
                        row.optInt("plays"), row.optLong("first")));
            }
        }
        return result;
    }

    /** This PC's own history, in the format the phone understands. */
    synchronized String export() {
        return new JSONObject().put("v", 1).put("rows", values("rows")).put("hours", values("hours")).toString();
    }

    synchronized void receive(String fromPhone) {
        JSONObject phone = new JSONObject(fromPhone);
        if (phone.optInt("v") != 1) throw new org.json.JSONException("Unknown listening format.");
        data.put("phone", phone);
        save();
    }

    synchronized Summary summary(int year) {
        Map<String, Double> songs = new HashMap<>();
        Map<String, String> titles = new HashMap<>();
        Map<Integer, Double> hours = new HashMap<>();
        HashSet<Integer> days = new HashSet<>();
        JSONObject phone = data.optJSONObject("phone");
        double total = 0, fromPhone = 0;
        for (boolean remote : new boolean[]{false, true}) {
            JSONArray rows = remote ? phone == null ? null : phone.optJSONArray("rows") : values("rows");
            for (int i = 0; rows != null && i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                if (row.getInt("day") / 10000 != year) continue;
                double seconds = row.getLong("ms") / 1000.0;
                String key = ListeningKey.of(row.getString("title"));
                songs.merge(key, seconds, Double::sum);
                // Phone titles come from tags, so they win over file names.
                if (remote) titles.put(key, row.getString("title"));
                else titles.putIfAbsent(key, row.getString("title"));
                days.add(row.getInt("day"));
                total += seconds;
                if (remote) fromPhone += seconds;
            }
            JSONArray slots = remote ? phone == null ? null : phone.optJSONArray("hours") : values("hours");
            for (int i = 0; slots != null && i < slots.length(); i++) {
                JSONObject slot = slots.getJSONObject(i);
                if (slot.getInt("day") / 10000 == year) {
                    hours.merge(slot.getInt("hour"), (double) slot.getLong("ms"), Double::sum);
                }
            }
        }
        List<Top> top = new ArrayList<>();
        songs.forEach((key, seconds) -> top.add(new Top(titles.get(key), seconds)));
        top.sort((a, b) -> Double.compare(b.seconds(), a.seconds()));
        int peak = hours.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(-1);
        return new Summary(total, fromPhone, days.size(), songs.size(), peak,
                List.copyOf(top.subList(0, Math.min(5, top.size()))));
    }

    synchronized void save() {
        try {
            Files.createDirectories(file.getParent());
            Path temp = Files.createTempFile(file.getParent(), "listening-", ".json");
            Files.writeString(temp, data.toString());
            Files.move(temp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            unsaved = 0;
        } catch (IOException ignored) { }
    }

    private JSONArray values(String name) {
        JSONArray result = new JSONArray();
        JSONObject source = data.optJSONObject(name);
        if (source != null) source.keySet().forEach(key -> result.put(source.get(key)));
        return result;
    }

    private static JSONObject child(JSONObject parent, String key) {
        if (parent.optJSONObject(key) == null) parent.put(key, new JSONObject());
        return parent.getJSONObject(key);
    }
}
