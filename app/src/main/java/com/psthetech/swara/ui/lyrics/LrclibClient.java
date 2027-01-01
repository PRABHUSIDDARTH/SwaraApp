package com.psthetech.swara.ui.lyrics;

import android.content.Context;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

final class LrclibClient {
    private static final int MAX_RESPONSE_BYTES = 4 * 1024 * 1024;
    private static long nextRequestMs;
    private static long blockedUntilMs;

    private LrclibClient() {}

    // Calls run serially on the dialog's dedicated network executor.
    // Tries the exact record first, then searches with and without the artist, because
    // download-site tags rarely match LRCLIB's album and credit strings.
    static Result lookup(Context context, String title, String artist, String album, long seconds)
            throws IOException, JSONException {
        if (SystemClock.elapsedRealtime() < blockedUntilMs) throw new RetryLaterException();
        List<LyricsQuery.Candidate> alternatives = Collections.emptyList();
        if (!artist.isEmpty()) {
            Uri.Builder exact = endpoint("get").appendQueryParameter("track_name", title)
                    .appendQueryParameter("artist_name", artist);
            if (!album.isEmpty()) exact.appendQueryParameter("album_name", album);
            if (seconds > 0) exact.appendQueryParameter("duration", Long.toString(seconds));
            String body = fetch(context, exact.build());
            if (body != null) {
                JSONObject record = new JSONObject(body);
                JSONArray exactRecord = new JSONArray().put(record);
                String matched = LyricsQuery.pick(exactRecord, title, artist, seconds);
                if (matched != null) return new Result(matched, alternatives);
                alternatives = LyricsQuery.candidates(exactRecord);
            }
            JSONArray results = search(context, endpoint("search")
                    .appendQueryParameter("track_name", title)
                    .appendQueryParameter("artist_name", artist).build());
            String found = LyricsQuery.pick(results, title, artist, seconds);
            if (found != null) return new Result(found, alternatives);
            if (results.length() > 0) alternatives = LyricsQuery.candidates(results);
        }
        if (!alternatives.isEmpty()) return new Result(null, alternatives);
        JSONArray results = search(context, endpoint("search").appendQueryParameter("track_name", title).build());
        String found = LyricsQuery.pick(results, title, artist, seconds);
        return new Result(found, found == null ? LyricsQuery.candidates(results) : alternatives);
    }

    private static Uri.Builder endpoint(String name) {
        return Uri.parse("https://lrclib.net/api/" + name).buildUpon();
    }

    private static JSONArray search(Context context, Uri uri)
            throws IOException, JSONException {
        String body = fetch(context, uri);
        return body == null ? new JSONArray() : new JSONArray(body);
    }

    /** JSON body of one request, or null when LRCLIB has no such record. */
    private static String fetch(Context context, Uri uri) throws IOException {
        long wait = nextRequestMs - SystemClock.elapsedRealtime();
        if (wait > 0) SystemClock.sleep(wait);
        HttpURLConnection connection = (HttpURLConnection) new URL(uri.toString()).openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(6000);
        connection.setReadTimeout(10000);
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("User-Agent", "Swara/" + version(context)
                + " (https://github.com/PRABHUSIDDARTH/SwaraApp)");
        try {
            int status = connection.getResponseCode();
            if (status == HttpURLConnection.HTTP_NOT_FOUND) return null;
            if (status == 429 || status == HttpURLConnection.HTTP_UNAVAILABLE) {
                long delay = retryDelayMs(connection.getHeaderField("Retry-After"));
                blockedUntilMs = SystemClock.elapsedRealtime() + delay
                        + ThreadLocalRandom.current().nextLong(delay / 5 + 1);
                throw new RetryLaterException();
            }
            String type = connection.getContentType();
            if (status != HttpURLConnection.HTTP_OK || type == null
                    || !type.toLowerCase(Locale.ROOT).startsWith("application/json")) {
                android.util.Log.w("SwaraLyrics", "Unexpected LRCLIB response, HTTP " + status);
                throw new IOException("Unexpected LRCLIB response");
            }
            try (InputStream stream = connection.getInputStream()) {
                return new String(LyricsStore.readBytes(stream, MAX_RESPONSE_BYTES),
                        StandardCharsets.UTF_8);
            }
        } finally {
            nextRequestMs = SystemClock.elapsedRealtime() + 300;
            connection.disconnect();
        }
    }

    static long retryDelayMs(String retryAfter) {
        if (retryAfter != null) {
            try {
                long seconds = Long.parseLong(retryAfter.trim());
                if (seconds >= 0 && seconds < (Long.MAX_VALUE / 2048)) {
                    return Math.max(1000, seconds * 1000);
                }
            } catch (NumberFormatException ignored) {
                // LRCLIB documents delta seconds. Use a quiet period if the header is malformed.
            }
        }
        return 60_000;
    }

    private static String version(Context context) {
        try {
            return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
            return "Android";
        }
    }

    static final class RetryLaterException extends IOException {}

    static final class Result {
        final String matched;
        final List<LyricsQuery.Candidate> alternatives;

        Result(String matched, List<LyricsQuery.Candidate> alternatives) {
            this.matched = matched;
            this.alternatives = alternatives;
        }
    }
}
