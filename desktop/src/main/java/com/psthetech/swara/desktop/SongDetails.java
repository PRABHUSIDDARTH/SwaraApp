package com.psthetech.swara.desktop;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.json.JSONObject;

/** What the song list can be ordered by. Zero or blank means unknown, and sorts last. */
record SongDetails(long added, long bytes, long durationMs, String artist, String title, String album) {
    SongDetails(long added, long bytes, long durationMs, String artist) {
        this(added, bytes, durationMs, artist, "", "");
    }
    static final SongDetails UNKNOWN = new SongDetails(0, 0, 0, "");

    enum Order {
        TITLE("Title (A–Z)"), TITLE_DESC("Title (Z–A)"), ARTIST("Artist (A–Z)"), ADDED("Recently added"),
        DURATION("Duration (shortest)"), SIZE("Size (largest)");

        final String label;
        Order(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    static <T> Comparator<T> comparator(Order order, Function<T, String> title, Function<T, SongDetails> details) {
        Comparator<T> byTitle = Comparator.comparing(title, String.CASE_INSENSITIVE_ORDER);
        Comparator<T> first = switch (order) {
            case TITLE -> byTitle;
            case TITLE_DESC -> byTitle.reversed();
            case ARTIST -> Comparator.comparing((T t) -> details.apply(t).artist().isBlank())
                    .thenComparing(t -> details.apply(t).artist(), String.CASE_INSENSITIVE_ORDER);
            case ADDED -> Comparator.comparingLong((T t) -> -details.apply(t).added());
            case DURATION -> Comparator.comparingLong((T t) -> {
                long length = details.apply(t).durationMs();
                return length > 0 ? length : Long.MAX_VALUE;
            });
            case SIZE -> Comparator.comparingLong((T t) -> -details.apply(t).bytes());
        };
        return first.thenComparing(byTitle);
    }

    /** The value being sorted by, to show beside each song. */
    String describe(Order order) {
        if (order == Order.ADDED && added > 0) {
            return "Added " + DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
                    .format(Instant.ofEpochMilli(added).atZone(ZoneId.systemDefault()));
        }
        if (order == Order.DURATION && durationMs > 0) {
            return String.format(Locale.ROOT, "%d:%02d", durationMs / 60000, durationMs / 1000 % 60);
        }
        if (order == Order.SIZE && bytes > 0) return String.format(Locale.ROOT, "%.1f MB", bytes / 1_048_576.0);
        return "";
    }

    /** Date and size, which cost almost nothing. A file's modified time stands in for the date added. */
    static SongDetails quick(Path file) {
        try {
            return new SongDetails(Files.getLastModifiedTime(file).toMillis(), Files.size(file), 0, "");
        } catch (IOException e) {
            return UNKNOWN;
        }
    }

    /** Adds length and artist using ffprobe, which has to open the file. */
    SongDetails probe(Path file) throws InterruptedException {
        Path output = null;
        try {
            output = Files.createTempFile("swara-probe-", ".json");
            Process process = new ProcessBuilder("ffprobe", "-v", "error", "-show_entries",
                    "format=duration:format_tags=artist,title,album", "-of", "json", file.toString())
                    .redirectOutput(output.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            if (!process.waitFor(10, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return this;
            }
            JSONObject format = new JSONObject(Files.readString(output)).optJSONObject("format");
            if (format == null) return this;
            JSONObject tags = format.optJSONObject("tags");
            return new SongDetails(added, bytes, Math.round(format.optDouble("duration", 0) * 1000),
                    tag(tags, "artist"), tag(tags, "title"), tag(tags, "album"));
        } catch (IOException | org.json.JSONException e) {
            return this;
        } finally {
            if (output != null) output.toFile().delete();
        }
    }

    private static String tag(JSONObject tags, String key) {
        return tags == null ? "" : tags.optString(key, tags.optString(key.toUpperCase(Locale.ROOT)));
    }
}
