package com.psthetech.swara.playlistimport;

import java.io.BufferedReader;
import java.io.FilterReader;
import java.io.IOException;
import java.io.PushbackReader;
import java.io.Reader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.URISyntaxException;
import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

public final class PlaylistImporter {
    private static final long UNKNOWN_DURATION = -1;
    private static final long DURATION_TOLERANCE_MS = 2_000;
    private static final int MAX_CHARACTERS = 2_000_000;
    static final int MAX_ENTRIES = 10_000;
    private static final Pattern WHITESPACE = Pattern.compile("[\\p{Z}\\s]+");
    private static final Pattern URI_SCHEME = Pattern.compile("^[a-zA-Z][a-zA-Z0-9+.-]*:");
    private static final Pattern DURATION = Pattern.compile("[+-]?[0-9]{1,19}(?:\\.[0-9]{1,9})?");
    private static final Pattern DRIVE_PATH = Pattern.compile("^[a-zA-Z]:/");

    private PlaylistImporter() {}

    public static final class PlaylistTooLargeException extends IOException {
        PlaylistTooLargeException() {
            super("Playlist exceeds the import size limit.");
        }
    }

    public static final class Entry {
        public final String title;
        public final String artist;
        public final String album;
        public final String path;
        public final long durationMs;

        public Entry(String title, String artist, String album, String path, long durationMs) {
            this.title = title;
            this.artist = artist;
            this.album = album;
            this.path = path;
            this.durationMs = durationMs;
        }
    }

    public static final class Track {
        public final long id;
        public final String title;
        public final String artist;
        public final String album;
        public final long durationMs;
        private final List<String> paths;

        public Track(long id, String title, String artist, String album, long durationMs,
                List<String> paths) {
            this.id = id;
            this.title = title;
            this.artist = artist;
            this.album = album;
            this.durationMs = durationMs;
            this.paths = new ArrayList<>(paths);
        }
    }

    public static final class Match {
        public final Entry entry;
        public final List<Track> candidates;
        public final Track selected;

        private Match(Entry entry, List<Track> candidates, Track selected) {
            this.entry = entry;
            this.candidates = Collections.unmodifiableList(candidates);
            this.selected = selected;
        }
    }

    /** The caller owns the reader. */
    public static List<Entry> parse(Reader reader, String filename) throws IOException {
        PushbackReader input = new PushbackReader(new BufferedReader(boundedReader(reader)));
        int first = input.read();
        if (first != -1 && first != '\uFEFF') {
            input.unread(first);
        }

        String name = filename.toLowerCase(Locale.ROOT);
        if (name.endsWith(".csv")) {
            return parseCsv(input);
        }
        if (name.endsWith(".m3u") || name.endsWith(".m3u8")) {
            return parseM3u(new BufferedReader(input));
        }
        throw new IOException("Choose an M3U, M3U8, or CSV playlist.");
    }

    static Reader boundedReader(Reader reader) {
        return new FilterReader(reader) {
            private int charactersRead;

            @Override
            public int read(char[] buffer, int offset, int length) throws IOException {
                int count = super.read(buffer, offset, length);
                if (count > 0 && (charactersRead += count) > MAX_CHARACTERS) {
                    throw new PlaylistTooLargeException();
                }
                return count;
            }
        };
    }

    private static List<Entry> parseM3u(BufferedReader input) throws IOException {
        List<Entry> entries = new ArrayList<>();
        String title = "";
        String artist = "";
        long durationMs = UNKNOWN_DURATION;
        String line;
        while ((line = input.readLine()) != null) {
            line = line.trim();
            if (line.isEmpty()) {
                continue;
            }
            if (line.startsWith("#EXTINF:")) {
                int comma = line.indexOf(',', 8);
                durationMs = duration(line.substring(8, comma < 0 ? line.length() : comma), 3);
                title = comma < 0 ? "" : line.substring(comma + 1).trim();
                artist = "";
                int separator = title.indexOf(" - ");
                if (separator >= 0) {
                    artist = title.substring(0, separator).trim();
                    title = title.substring(separator + 3).trim();
                }
            } else if (!line.startsWith("#")) {
                append(entries, new Entry(title, artist, "", line, durationMs));
                title = "";
                artist = "";
                durationMs = UNKNOWN_DURATION;
            }
        }
        return entries;
    }

    private static List<Entry> parseCsv(PushbackReader input) throws IOException {
        List<String> header;
        do {
            header = readCsvRow(input);
        } while (header != null && isBlankRow(header));

        Map<String, Integer> columns = new HashMap<>();
        if (header != null) {
            for (int i = 0; i < header.size(); i++) {
                columns.putIfAbsent(normalize(header.get(i)), i);
            }
        }
        if (!columns.containsKey("title") && !columns.containsKey("path")) {
            throw new IOException("The CSV needs a title or path column.");
        }

        List<Entry> entries = new ArrayList<>();
        List<String> row;
        while ((row = readCsvRow(input)) != null) {
            if (!isBlankRow(row)) {
                append(entries, new Entry(field(row, columns, "title"), field(row, columns, "artist"),
                        field(row, columns, "album"), field(row, columns, "path"),
                        duration(field(row, columns, "duration_ms"), 0)));
            }
        }
        return entries;
    }

    private static void append(List<Entry> entries, Entry entry) throws PlaylistTooLargeException {
        if (entries.size() == MAX_ENTRIES) throw new PlaylistTooLargeException();
        entries.add(entry);
    }

    private static boolean isBlankRow(List<String> row) {
        return row.stream().allMatch(value -> value.trim().isEmpty());
    }

    private static String field(List<String> row, Map<String, Integer> columns, String name) {
        Integer index = columns.get(name);
        return index == null || index >= row.size() ? "" : row.get(index).trim();
    }

    private static List<String> readCsvRow(PushbackReader input) throws IOException {
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        boolean closedQuote = false;
        int next;
        while ((next = input.read()) != -1) {
            char character = (char) next;
            if (quoted) {
                if (character == '"') {
                    int following = input.read();
                    if (following == '"') {
                        field.append('"');
                    } else {
                        quoted = false;
                        closedQuote = true;
                        if (following != -1) {
                            input.unread(following);
                        }
                    }
                } else {
                    field.append(character);
                }
            } else if (character == ',' || character == '\r' || character == '\n') {
                row.add(field.toString());
                if (character != ',') {
                    if (character == '\r') {
                        int following = input.read();
                        if (following != -1 && following != '\n') {
                            input.unread(following);
                        }
                    }
                    return row;
                }
                field.setLength(0);
                closedQuote = false;
            } else if (character == '"' && field.length() == 0 && !closedQuote) {
                quoted = true;
            } else if (closedQuote || character == '"') {
                throw new IOException("A CSV field has invalid quotes.");
            } else {
                field.append(character);
            }
        }
        if (quoted) {
            throw new IOException("A quoted CSV field is incomplete.");
        }
        if (row.isEmpty() && field.length() == 0 && !closedQuote) {
            return null;
        }
        row.add(field.toString());
        return row;
    }

    private static long duration(String value, int millisecondShift) {
        value = value.trim();
        if (!DURATION.matcher(value).matches()) {
            return UNKNOWN_DURATION;
        }
        try {
            BigDecimal number = new BigDecimal(value);
            if (number.signum() >= 0) {
                return number.movePointRight(millisecondShift).setScale(0, RoundingMode.HALF_UP)
                        .longValueExact();
            }
        } catch (ArithmeticException | NumberFormatException ignored) {
            // Invalid duration metadata does not prevent matching by other fields.
        }
        return UNKNOWN_DURATION;
    }

    public static List<Match> match(List<Entry> entries, List<Track> tracks) {
        Map<String, Map<Long, Track>> byPath = new HashMap<>();
        Map<String, Map<Long, Track>> byBasename = new HashMap<>();
        Map<String, Map<Long, Track>> byTitle = new HashMap<>();
        for (Track track : tracks) {
            index(byTitle, normalize(track.title), track);
            for (String rawPath : track.paths) {
                String contentUri = contentUri(rawPath);
                if (!contentUri.isEmpty()) {
                    index(byPath, contentUri, track);
                    continue;
                }
                String path = localPath(rawPath);
                if (!path.isEmpty()) {
                    index(byPath, path, track);
                    index(byBasename, normalize(basename(path)), track);
                }
            }
        }

        List<Match> matches = new ArrayList<>(entries.size());
        for (Entry entry : entries) {
            String path = localPath(entry.path);
            String filename = basename(path);
            String title = normalize(entry.title);
            String contentUri = contentUri(entry.path);
            String fullPath = contentUri.isEmpty() ? path : contentUri;
            List<Track> exact = candidates(byPath, fullPath);
            if (!exact.isEmpty() && fullPath.contains("/")) {
                matches.add(exact.size() == 1 ? new Match(entry, exact, exact.get(0))
                        : matchMetadata(entry, exact, title, true));
                continue;
            }

            List<Track> filenames = candidates(byBasename, normalize(filename));
            if (!isAbsolute(path) && path.contains("/")) {
                List<Track> relative = new ArrayList<>();
                for (Track track : filenames) {
                    if (hasPathSuffix(track, path)) {
                        relative.add(track);
                    }
                }
                if (!relative.isEmpty()) {
                    matches.add(relative.size() == 1 ? new Match(entry, relative, relative.get(0))
                            : matchMetadata(entry, relative, title, true));
                    continue;
                }
            }

            if (title.isEmpty()) {
                matches.add(filenames.isEmpty()
                        ? matchMetadata(entry, candidates(byTitle, normalize(stem(filename))), "", false)
                        : matchMetadata(entry, filenames, "", false));
                continue;
            }

            // An explicit playlist title must agree before a filename can pick a recording.
            Match titleMatch = matchMetadata(entry, candidates(byTitle, title), "", false);
            if (titleMatch.candidates.size() < 2 || filenames.isEmpty()) {
                matches.add(titleMatch);
                continue;
            }
            List<Track> matchingFilename = new ArrayList<>();
            for (Track track : titleMatch.candidates) {
                if (filenames.contains(track)) {
                    matchingFilename.add(track);
                }
            }
            matches.add(matchingFilename.size() == 1
                    ? new Match(entry, matchingFilename, matchingFilename.get(0)) : titleMatch);
        }
        return matches;
    }

    private static Match matchMetadata(Entry entry, List<Track> candidates, String title,
            boolean keepPathMatches) {
        List<Track> best = new ArrayList<>();
        int bestScore = -1;
        for (Track track : candidates) {
            int score = metadataScore(entry, track, title);
            if (score < 0) {
                continue;
            }
            if (score > bestScore) {
                best.clear();
                bestScore = score;
            }
            if (score == bestScore) {
                best.add(track);
            }
        }

        if (best.isEmpty() && keepPathMatches) {
            return new Match(entry, candidates, null);
        }
        return new Match(entry, best, best.size() == 1 ? best.get(0) : null);
    }

    private static int metadataScore(Entry entry, Track track, String title) {
        int titleScore = compare(title, normalize(track.title));
        int artistScore = compare(normalize(entry.artist), normalize(track.artist));
        int albumScore = compare(normalize(entry.album), normalize(track.album));
        int durationScore = 0;
        if (entry.durationMs >= 0 && track.durationMs > 0) {
            long difference = Math.abs(entry.durationMs - track.durationMs);
            if (difference > DURATION_TOLERANCE_MS) {
                return -1;
            }
            durationScore = difference == 0 ? 2 : 1;
        }
        if (titleScore < 0 || artistScore < 0 || albumScore < 0 || durationScore < 0) {
            return -1;
        }
        return titleScore + artistScore + albumScore + durationScore;
    }

    private static int compare(String requested, String indexed) {
        if (requested.isEmpty() || indexed.isEmpty()) {
            return 0;
        }
        return requested.equals(indexed) ? 3 : -1;
    }

    private static void index(Map<String, Map<Long, Track>> index, String key, Track track) {
        if (!key.isEmpty()) {
            index.computeIfAbsent(key, ignored -> new LinkedHashMap<>()).putIfAbsent(track.id, track);
        }
    }

    private static List<Track> candidates(Map<String, Map<Long, Track>> index, String key) {
        Map<Long, Track> tracks = index.get(key);
        return tracks == null ? Collections.emptyList() : new ArrayList<>(tracks.values());
    }

    private static boolean hasPathSuffix(Track track, String relative) {
        for (String rawPath : track.paths) {
            if (localPath(rawPath).endsWith("/" + relative)) {
                return true;
            }
        }
        return false;
    }

    private static String normalize(String value) {
        if (value == null) {
            return "";
        }
        return WHITESPACE.matcher(Normalizer.normalize(value, Normalizer.Form.NFC))
                .replaceAll(" ").trim().toLowerCase(Locale.ROOT);
    }

    private static String contentUri(String value) {
        if (value == null) {
            return "";
        }
        String uri = value.trim();
        return uri.startsWith("content://") ? uri : "";
    }

    private static String localPath(String value) {
        if (value == null) {
            return "";
        }
        String path = value.trim().replace('\\', '/');
        if (path.regionMatches(true, 0, "file:", 0, 5)) {
            try {
                URI uri = new URI(path);
                if (uri.getAuthority() != null || uri.getQuery() != null || uri.getFragment() != null
                        || uri.getPath() == null) {
                    return "";
                }
                path = uri.getPath().replace('\\', '/');
            } catch (URISyntaxException ignored) {
                return "";
            }
        } else if (URI_SCHEME.matcher(path).find() && !DRIVE_PATH.matcher(path).find()) {
            return "";
        }

        if (path.startsWith("//") || path.endsWith("/") || path.indexOf('\0') >= 0) {
            return "";
        }
        String root = "";
        if (path.startsWith("/")) {
            root = "/";
        } else if (DRIVE_PATH.matcher(path).find()) {
            root = path.substring(0, 3);
        }
        Deque<String> components = new ArrayDeque<>();
        for (String component : path.substring(root.length()).split("/")) {
            if (component.isEmpty() || component.equals(".")) {
                continue;
            }
            if (component.equals("..")) {
                if (components.isEmpty()) {
                    return "";
                }
                components.removeLast();
            } else {
                components.addLast(component);
            }
        }
        return components.isEmpty() ? "" : root + String.join("/", components);
    }

    private static boolean isAbsolute(String path) {
        return path.startsWith("/") || DRIVE_PATH.matcher(path).find();
    }

    private static String basename(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private static String stem(String filename) {
        int extension = filename.lastIndexOf('.');
        return extension > 0 ? filename.substring(0, extension) : filename;
    }
}
