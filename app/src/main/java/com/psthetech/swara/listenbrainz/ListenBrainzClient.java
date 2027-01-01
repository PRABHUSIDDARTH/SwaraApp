package com.psthetech.swara.listenbrainz;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import javax.net.ssl.HttpsURLConnection;

public final class ListenBrainzClient {
    public enum Validation { VALID, INVALID, UNAVAILABLE }

    private static final String API = "https://api.listenbrainz.org/1/";
    private static final ExecutorService NETWORK = Executors.newSingleThreadExecutor();
    private static final int TIMEOUT_MS = 8000;

    private ListenBrainzClient() {}

    public static void validate(String token, ListenBrainzSettings.Credential saved,
                                Consumer<Validation> result) {
        NETWORK.execute(() -> {
            String candidate = saved != null ? saved.token : token;
            Validation validation = validateToken(candidate);
            new Handler(Looper.getMainLooper()).post(() -> result.accept(validation));
        });
    }

    static void submit(ListenBrainzSettings settings, ListenBrainzSettings.Credential credential,
                       String title, String artist, String album, long startedAtSeconds) {
        NETWORK.execute(() -> {
            if (settings.credential() != credential) return;
            HttpsURLConnection connection = null;
            try {
                byte[] payload = payload(title, artist, album, startedAtSeconds)
                        .toString().getBytes(StandardCharsets.UTF_8);
                connection = connect("submit-listens", credential.token);
                connection.setRequestMethod("POST");
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setFixedLengthStreamingMode(payload.length);
                if (settings.credential() != credential) return;
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(payload);
                }
                connection.getResponseCode();
            } catch (IOException | JSONException ignored) {
                // A listen gets one submission attempt; re-sending after a timeout can duplicate it.
            } finally {
                if (connection != null) connection.disconnect();
            }
        });
    }

    static JSONObject payload(String title, String artist, String album, long startedAtSeconds)
            throws JSONException {
        JSONObject metadata = new JSONObject().put("track_name", title).put("artist_name", artist);
        if (album != null && !album.isEmpty()) metadata.put("release_name", album);
        JSONObject listen = new JSONObject().put("listened_at", startedAtSeconds)
                .put("track_metadata", metadata);
        return new JSONObject().put("listen_type", "single").put("payload", new JSONArray().put(listen));
    }

    private static Validation validateToken(String token) {
        if (!ListenBrainzSettings.isToken(token)) return Validation.INVALID;
        HttpsURLConnection connection = null;
        try {
            connection = connect("validate-token", token);
            int status = connection.getResponseCode();
            if (status == 401) return Validation.INVALID;
            if (status != 200) return Validation.UNAVAILABLE;
            try (InputStream input = connection.getInputStream()) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                byte[] buffer = new byte[1024];
                for (int count; (count = input.read(buffer)) != -1; ) {
                    if (bytes.size() + count > 8192) return Validation.UNAVAILABLE;
                    bytes.write(buffer, 0, count);
                }
                JSONObject response = new JSONObject(bytes.toString("UTF-8"));
                return response.getBoolean("valid") ? Validation.VALID : Validation.INVALID;
            }
        } catch (IOException | JSONException ignored) {
            return Validation.UNAVAILABLE;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static HttpsURLConnection connect(String path, String token) throws IOException {
        HttpsURLConnection connection = (HttpsURLConnection) new URL(API + path).openConnection();
        connection.setConnectTimeout(TIMEOUT_MS);
        connection.setReadTimeout(TIMEOUT_MS);
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        connection.setRequestProperty("Authorization", "Token " + token);
        return connection;
    }
}
