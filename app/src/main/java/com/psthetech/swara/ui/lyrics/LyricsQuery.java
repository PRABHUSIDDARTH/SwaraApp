package com.psthetech.swara.ui.lyrics;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.psthetech.swara.util.ArtistIdentityHelper;
import com.psthetech.swara.util.TagNoise;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Cleans download-site noise from tags and picks the matching record from search results. */
final class LyricsQuery {
    private static final int DURATION_TOLERANCE_S = 3;
    private static final Pattern BRACKETED_SITE = Pattern.compile(
            "(?i)\\s*[(\\[][^)\\]]*(?:\\.(?:com|net|org|in|dev|io|me)\\b|masstamilan|isaimini|kbps)[^)\\]]*[)\\]]");
    private static final Pattern BRACKETED_FILM = Pattern.compile(
            "(?i)\\s*[(\\[][^)\\]]*\\b(?:from|original|motion picture|soundtrack|ost)\\b[^)\\]]*[)\\]]");
    private static final Pattern DASH_FROM = Pattern.compile("(?i)\\s+-\\s+from\\s+.*$");
    private static final Pattern BITRATE = Pattern.compile("(?i)[\\s-]*\\b\\d{2,3}\\s*kbps\\b");
    private static final Pattern TRACK_NUMBER = Pattern.compile("^\\d{1,3}\\s*[-.)]\\s+");
    private static final Pattern TRAILING_EDITION = Pattern.compile("[(\\[]([^)\\]]+)[)\\]]\\s*$");
    private static final Pattern NOT_WORD = Pattern.compile("[^\\p{L}\\p{M}\\p{N}]+");
    private static final String VIDEO_LABEL = "(?:official(?:\\s+(?:music|lyric))?\\s+(?:video|audio)|(?:music|lyrics?|full|4k|hd)\\s+video|video\\s+song|lyrical(?:\\s+video)?|full\\s+song)";
    private static final Pattern VIDEO_LABEL_SEGMENT = Pattern.compile("(?i)\\b" + VIDEO_LABEL + "\\b");
    private static final Pattern BRACKETED_VIDEO_LABEL = Pattern.compile(
            "(?i)\\s*[\\[(]\\s*" + VIDEO_LABEL + "\\s*[\\])]");

    private LyricsQuery() {}

    @NonNull
    static String cleanTitle(@Nullable String title) {
        if (title == null) return "";
        String s = title.replace('_', ' ');
        s = BITRATE.matcher(s).replaceAll("");
        s = BRACKETED_SITE.matcher(s).replaceAll("");
        s = DASH_FROM.matcher(s).replaceAll("");
        s = TagNoise.JUNK_TAGS_PATTERN.matcher(s).replaceAll("");
        s = BRACKETED_FILM.matcher(s).replaceAll("").trim();
        s = TRACK_NUMBER.matcher(s).replaceFirst("");
        return s.isEmpty() ? title.trim() : s;
    }

    /** Also drops an edition word the album repeats in brackets: "Aeroplane Indie" / "(Indie)". */
    @NonNull
    static String cleanTitle(@Nullable String title, @Nullable String album) {
        String cleaned = cleanTitle(title);
        if (album == null) return cleaned;
        Matcher edition = TRAILING_EDITION.matcher(album);
        if (!edition.find()) return cleaned;
        String suffix = " " + edition.group(1).trim();
        int cut = cleaned.length() - suffix.length();
        return cut > 0 && cleaned.regionMatches(true, cut, suffix, 0, suffix.length())
                ? cleaned.substring(0, cut).trim() : cleaned;
    }

    /** First credited artist, or "" when the tag carries none. */
    @NonNull
    static String primaryArtist(@Nullable String artist) {
        String first = ArtistIdentityHelper.extractArtists(
                artist == null ? null : BRACKETED_SITE.matcher(artist).replaceAll("")).get(0);
        return first.equalsIgnoreCase("Unknown Artist") ? "" : first;
    }

    static String searchTitle(String title, String album, String artist) {
        String cleaned = cleanTitle(title, album);
        int pipe = cleaned.indexOf('|');
        if (pipe > 0 && VIDEO_LABEL_SEGMENT.matcher(cleaned.substring(pipe + 1)).find()) {
            cleaned = cleaned.substring(0, pipe);
        }
        cleaned = BRACKETED_VIDEO_LABEL.matcher(cleaned).replaceAll("").trim();
        int dash = cleaned.indexOf(" - ");
        if (dash > 0 && !artist.isEmpty() && key(cleaned.substring(0, dash)).equals(key(artist))) {
            cleaned = cleaned.substring(dash + 3).trim();
        }
        return cleaned.isEmpty() ? cleanTitle(title, album) : cleaned;
    }

    /**
     * Returns lyrics only when the recording can be matched by title and its available credits.
     */
    @Nullable
    static String pick(@NonNull JSONArray results, @NonNull String title, @NonNull String artist,
                       long seconds) {
        String wantedTitle = key(title);
        String wantedArtist = key(artist);
        String best = null;
        String matchedArtist = null;
        int bestScore = -1;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (int i = 0; i < results.length(); i++) {
            JSONObject record = results.optJSONObject(i);
            if (record == null || record.optBoolean("instrumental")) continue;
            if (!key(cleanTitle(record.optString("trackName"))).equals(wantedTitle)) continue;
            boolean sameArtist = !wantedArtist.isEmpty() && ArtistIdentityHelper
                    .extractArtists(record.optString("artistName")).stream()
                    .anyMatch(credit -> wantedArtist.equals(key(credit)));
            if (!wantedArtist.isEmpty() && !sameArtist) continue;
            double length = record.optDouble("duration", 0);
            boolean lengthKnown = seconds > 0 && length > 0;
            if (lengthKnown ? Math.abs(length - seconds) > DURATION_TOLERANCE_S : !sameArtist) continue;

            String synced = text(record, "syncedLyrics");
            String lyrics = synced != null ? synced : text(record, "plainLyrics");
            if (lyrics == null) continue;
            String creditedArtist = key(record.optString("artistName"));
            if (wantedArtist.isEmpty() && matchedArtist != null && !matchedArtist.equals(creditedArtist)) return null;
            matchedArtist = creditedArtist;
            double distance = lengthKnown ? Math.abs(length - seconds) : Double.POSITIVE_INFINITY;
            int score = synced != null ? 1 : 0;
            if (score > bestScore || score == bestScore && distance < bestDistance) {
                best = lyrics;
                bestScore = score;
                bestDistance = distance;
            }
        }
        return best;
    }

    @Nullable
    static String text(@NonNull JSONObject record, @NonNull String field) {
        Object value = record.opt(field);
        return value instanceof String && Lyrics.parse((String) value).hasText() ? (String) value : null;
    }

    static List<Candidate> candidates(JSONArray records) {
        List<Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < records.length(); i++) {
            JSONObject record = records.optJSONObject(i);
            if (record == null || record.optBoolean("instrumental")) continue;
            String title = record.optString("trackName").trim();
            if (title.isEmpty()) continue;
            String synced = text(record, "syncedLyrics");
            String plain = text(record, "plainLyrics");
            if (synced != null || plain != null) candidates.add(new Candidate(title,
                    record.optString("artistName"), record.optString("albumName"),
                    record.optLong("duration"), synced, plain));
        }
        return candidates;
    }

    static final class Candidate {
        final String title;
        final String artist;
        final String album;
        final long seconds;
        private final String synced;
        private final String plain;

        Candidate(String title, String artist, String album, long seconds, String synced, String plain) {
            this.title = title;
            this.artist = artist;
            this.album = album;
            this.seconds = seconds;
            this.synced = synced;
            this.plain = plain;
        }

        String lyricsFor(long trackSeconds) {
            if (canSync(trackSeconds)) return synced;
            if (plain != null) return plain;
            StringBuilder text = new StringBuilder();
            for (Lyrics.Line line : Lyrics.parse(synced).lines) text.append(line.text).append('\n');
            return text.toString();
        }

        boolean canSync(long trackSeconds) {
            return synced != null && trackSeconds > 0 && seconds > 0
                    && Math.abs(seconds - trackSeconds) <= DURATION_TOLERANCE_S;
        }
    }

    private static String key(String value) {
        String s = Normalizer.normalize(value.toLowerCase(Locale.ROOT), Normalizer.Form.NFC);
        return NOT_WORD.matcher(s).replaceAll("");
    }
}
