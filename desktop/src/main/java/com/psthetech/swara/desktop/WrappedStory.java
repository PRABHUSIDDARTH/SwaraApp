package com.psthetech.swara.desktop;

import com.psthetech.swara.lan.ListeningKey;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Turns listening rows into Wrapped pages. A page appears only when there is data behind it. */
final class WrappedStory {
    /** One song on one day, from either device. Artist and album may be blank. */
    record Row(int day, String title, String artist, String album, double seconds, int plays, long first) {}
    record Page(String seed, String heading, String big, List<String> lines) {}

    private static final class Total {
        String name = "";
        double seconds;
        int plays;
        int firstDay = Integer.MAX_VALUE;
        final java.util.Set<String> songs = new java.util.HashSet<>();

        void add(String label, Row row) {
            if (name.isEmpty()) name = label;
            seconds += row.seconds();
            plays += row.plays();
            firstDay = Math.min(firstDay, row.day());
            songs.add(ListeningKey.of(row.title()));
        }
    }

    private WrappedStory() {}

    /** Download sites append their name to tags; it is not part of the song. */
    static String clean(String value) {
        return value == null ? "" : value.replaceAll("(?i)\\s*[-–|]?\\s*mass\\s*tamilan(\\.[a-z]{2,4})?", "").trim();
    }

    static List<Page> pages(List<Row> all, Map<String, String> knownArtists, int year,
                            double phoneSeconds, int peakHour) {
        Map<String, String> artistOf = new HashMap<>(knownArtists);
        for (Row row : all) {
            if (!row.artist().isBlank()) artistOf.put(ListeningKey.of(clean(row.title())), row.artist());
        }
        List<Row> rows = all.stream().filter(row -> row.day() / 10000 == year).toList();
        List<Page> pages = new ArrayList<>();
        if (rows.isEmpty()) return pages;

        Map<String, Total> songs = new HashMap<>(), artists = new HashMap<>(), albums = new HashMap<>();
        Map<Integer, Double> days = new HashMap<>();
        double total = 0;
        for (Row row : rows) {
            String title = clean(row.title());
            String key = ListeningKey.of(title);
            total += row.seconds();
            days.merge(row.day(), row.seconds(), Double::sum);
            songs.computeIfAbsent(key, k -> new Total()).add(title, row);
            for (String name : clean(artistOf.getOrDefault(key, "")).split("\\s*[,&;]\\s*")) {
                if (!name.isBlank()) artists.computeIfAbsent(ListeningKey.of(name), k -> new Total()).add(name, row);
            }
            String album = clean(row.album());
            if (!album.isBlank()) albums.computeIfAbsent(ListeningKey.of(album), k -> new Total()).add(album, row);
        }
        List<Total> topSongs = ranked(songs), topArtists = ranked(artists), topAlbums = ranked(albums);
        Total first = topSongs.isEmpty() ? null : songs.values().stream()
                .min(Comparator.<Total>comparingInt(t -> t.firstDay).thenComparing(t -> t.name)).orElse(null);
        long earliest = rows.stream().filter(r -> r.day() == first.firstDay && r.first() > 0)
                .mapToLong(Row::first).min().orElse(0);
        String intro = earliest == 0 ? first.name : rows.stream().filter(r -> r.first() == earliest)
                .map(r -> clean(r.title())).findFirst().orElse(first.name);

        pages.add(new Page("intro" + year, "Your intro track", intro,
                List.of("Among the first songs Swara recorded this year, on " + date(first.firstDay) + ".")));

        var biggest = days.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow();
        List<String> receipt = new ArrayList<>();
        receipt.add("Days with music: " + days.size());
        receipt.add("Different songs: " + songs.size());
        receipt.add("Biggest day: " + date(biggest.getKey()) + ", " + minutes(biggest.getValue()));
        if (phoneSeconds > 0) {
            receipt.add("On your phone: " + minutes(phoneSeconds));
            receipt.add("On this PC: " + minutes(Math.max(0, total - phoneSeconds)));
        }
        pages.add(new Page("minutes" + year, "You listened for", minutes(total), receipt));

        for (int i = Math.min(3, topSongs.size()) - 1; i >= 0; i--) {
            Total song = topSongs.get(i);
            pages.add(new Page("song" + song.name, "Song journey, number " + (i + 1), song.name,
                    List.of("Played " + times(song.plays), minutes(song.seconds) + " in total",
                            "First heard " + date(song.firstDay))));
        }
        pages.add(new Page("songs" + year, "Your top songs", "", list(topSongs)));

        if (!topArtists.isEmpty()) {
            for (int i = 0; i < Math.min(3, topArtists.size()); i++) {
                Total artist = topArtists.get(i);
                pages.add(new Page("artist" + artist.name, "Artist card " + (i + 1), artist.name,
                        List.of(minutes(artist.seconds), artist.songs.size() == 1 ? "1 song" : artist.songs.size() + " different songs",
                                "With you since " + date(artist.firstDay))));
            }
            pages.add(new Page("artists" + year, "Your top artists", "", list(topArtists)));
        }
        if (!topAlbums.isEmpty()) pages.add(new Page("albums" + year, "Your album crate", "", list(topAlbums)));

        String status = status(total, topSongs, topArtists);
        String[] parts = status.split("\\|");
        pages.add(new Page("status" + parts[0], "Your sound status", parts[0], List.of(parts[1])));

        if (peakHour >= 0) {
            pages.add(new Page("hour" + peakHour, "Your listening hour",
                    String.format(Locale.ROOT, "%02d:00", peakHour), List.of("More music happened here than at any other hour.")));
            String time = peakHour < 5 ? "Midnight" : peakHour < 12 ? "Morning" : peakHour < 17 ? "Afternoon"
                    : peakHour < 21 ? "Evening" : "Night";
            pages.add(new Page("book" + year, "Your year as a book", "The " + time + " " + parts[0],
                    List.of("A story in " + songs.size() + " songs, starring " + topSongs.get(0).name + ".")));
        }

        TreeMap<Integer, Double> years = new TreeMap<>();
        for (Row row : all) years.merge(row.day() / 10000, row.seconds(), Double::sum);
        if (years.size() > 1) {
            List<String> lines = new ArrayList<>();
            years.descendingMap().forEach((y, seconds) -> lines.add(y + ": " + minutes(seconds)));
            pages.add(new Page("time" + year, "Time machine", "", lines));
        }

        Map<String, String> summary = new LinkedHashMap<>();
        summary.put("Listening", minutes(total));
        summary.put("Top song", topSongs.get(0).name);
        if (!topArtists.isEmpty()) summary.put("Top artist", topArtists.get(0).name);
        summary.put("Status", parts[0]);
        pages.add(new Page("summary" + year, "Your " + year, "",
                summary.entrySet().stream().map(e -> e.getKey() + ": " + e.getValue()).toList()));
        return pages;
    }

    private static String status(double total, List<Total> songs, List<Total> artists) {
        if (!artists.isEmpty() && artists.get(0).seconds >= total * .5) {
            return "Devotee|Half or more of your time went to " + artists.get(0).name + ".";
        }
        if (artists.size() > 1 && artists.get(0).seconds + artists.get(1).seconds >= total * .6) {
            return "Double Feature|" + artists.get(0).name + " and " + artists.get(1).name + " shared your year.";
        }
        if (!songs.isEmpty() && songs.get(0).seconds >= total * .25) {
            return "Repeater|A quarter or more of your time was one song.";
        }
        return songs.size() >= 50 ? "Explorer|" + songs.size() + " different songs, and you kept moving."
                : "Free Spirit|No single song or artist took over.";
    }

    private static List<Total> ranked(Map<String, Total> totals) {
        return totals.values().stream().sorted(Comparator.<Total>comparingDouble(t -> -t.seconds)
                .thenComparing(t -> t.name)).toList();
    }

    private static List<String> list(List<Total> totals) {
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < Math.min(5, totals.size()); i++) {
            lines.add((i + 1) + ".  " + totals.get(i).name + "  (" + minutes(totals.get(i).seconds) + ")");
        }
        return lines;
    }

    private static String minutes(double seconds) {
        long value = Math.max(1, Math.round(seconds / 60));
        return value + (value == 1 ? " minute" : " minutes");
    }

    private static String times(int plays) {
        return plays == 1 ? "1 time" : plays + " times";
    }

    private static String date(int day) {
        return LocalDate.of(day / 10000, day / 100 % 100, day % 100)
                .format(DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH));
    }
}
