package com.psthetech.swara.ui.lyrics;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.AtomicFile;

import com.psthetech.swara.data.repository.ArtworkRepository;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

final class LyricsStore {
    private static final int MAX_TEXT_BYTES = 1024 * 1024;
    private final Context context;
    private final SharedPreferences preferences;

    LyricsStore(Context context) {
        this.context = context.getApplicationContext();
        preferences = this.context.getSharedPreferences("lyrics", Context.MODE_PRIVATE);
    }

    static String trackKey(long id) {
        return Long.toString(id);
    }

    int adjustment(String key) {
        return preferences.getInt("offset_" + key, 0);
    }

    void setAdjustment(String key, int milliseconds) {
        preferences.edit().putInt("offset_" + key, milliseconds).apply();
    }

    Lyrics importFile(String key, Uri uri) throws IOException {
        byte[] bytes;
        try (InputStream source = context.getContentResolver().openInputStream(uri)) {
            bytes = readBytes(source, MAX_TEXT_BYTES);
        }
        return saveLocal(key, bytes);
    }

    Lyrics importText(String key, String text) throws IOException {
        return saveLocal(key, text.getBytes(StandardCharsets.UTF_8));
    }

    void saveLookup(String key, String lyrics) throws IOException {
        save(file(key + "-lrclib"), lyrics.getBytes(StandardCharsets.UTF_8));
        preferences.edit().putBoolean("prefer_lookup_" + key, true).apply();
    }

    void savePrevious(String key, String text) throws IOException {
        save(previousFile(key), text.getBytes(StandardCharsets.UTF_8));
    }

    boolean hasPrevious(String key) {
        return previousFile(key).getBaseFile().isFile();
    }

    Lyrics restorePrevious(String key) throws IOException {
        String previous;
        try (InputStream in = previousFile(key).openRead()) {
            previous = new String(readBytes(in, MAX_TEXT_BYTES), StandardCharsets.UTF_8);
        }
        Lyrics restored = saveLocal(key, previous.getBytes(StandardCharsets.UTF_8));
        previousFile(key).delete();
        return restored;
    }

    private Lyrics saveLocal(String key, byte[] bytes) throws IOException {
        Lyrics lyrics = save(file(key), bytes);
        preferences.edit().remove("prefer_lookup_" + key).apply();
        return lyrics;
    }

    String readLocalText(String key) throws IOException {
        try (InputStream in = file(key).openRead()) {
            return new String(readBytes(in, MAX_TEXT_BYTES), StandardCharsets.UTF_8);
        }
    }

    private static Lyrics save(AtomicFile destination, byte[] bytes) throws IOException {
        if (bytes.length > MAX_TEXT_BYTES) throw new IOException("Lyrics file is too large");
        Lyrics lyrics = parse(bytes);
        if (!lyrics.hasText()) throw new IOException("Empty lyrics");
        FileOutputStream output = destination.startWrite();
        try {
            output.write(bytes);
            destination.finishWrite(output);
        } catch (IOException exception) {
            destination.failWrite(output);
            throw exception;
        }
        return lyrics;
    }

    Result read(String key, long id) throws IOException {
        if (preferences.getBoolean("prefer_lookup_" + key, false)) {
            Lyrics preferred = readSaved(file(key + "-lrclib"));
            if (preferred != null) return new Result(preferred, Origin.LRCLIB);
        }
        Lyrics imported = readSaved(file(key));
        if (imported != null) return new Result(imported, Origin.FILE);

        Uri uri = ArtworkRepository.getSongUri(id);
        if (uri != null) {
            try (InputStream audio = context.getContentResolver().openInputStream(uri)) {
                Lyrics embedded = audio == null ? null : EmbeddedLyrics.read(audio);
                if (embedded != null) return new Result(embedded, Origin.EMBEDDED);
            } catch (IOException | RuntimeException ignored) {
                // A missing or unreadable audio tag still permits a previously downloaded lyric.
            }
        }
        Lyrics cached = readSaved(file(key + "-lrclib"));
        return new Result(cached, cached == null ? Origin.NONE : Origin.LRCLIB);
    }

    private static Lyrics readSaved(AtomicFile file) throws IOException {
        try (InputStream in = file.openRead()) {
            return parse(readBytes(in, MAX_TEXT_BYTES));
        } catch (FileNotFoundException ignored) {
            return null;
        }
    }

    void remove(String key, Origin origin) {
        if (origin == Origin.FILE) file(key).delete();
        if (origin == Origin.LRCLIB) {
            file(key + "-lrclib").delete();
            preferences.edit().remove("prefer_lookup_" + key).apply();
        }
    }

    private AtomicFile file(String key) {
        return new AtomicFile(new File(new File(context.getFilesDir(), "lyrics"), key + ".lrc"));
    }

    private AtomicFile previousFile(String key) {
        return new AtomicFile(new File(new File(context.getFilesDir(), "lyrics"), key + "-previous.lrc"));
    }

    static byte[] readBytes(InputStream in, int limit) throws IOException {
        if (in == null) throw new IOException("Cannot open lyrics file");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) != -1) {
            if (bytes.size() + read > limit) throw new IOException("Lyrics file is too large");
            bytes.write(buffer, 0, read);
        }
        return bytes.toByteArray();
    }

    private static Lyrics parse(byte[] bytes) throws IOException {
        return Lyrics.parse(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString());
    }

    enum Origin { NONE, FILE, EMBEDDED, LRCLIB }

    static final class Result {
        final Lyrics lyrics;
        final Origin origin;

        Result(Lyrics lyrics, Origin origin) {
            this.lyrics = lyrics;
            this.origin = origin;
        }
    }
}
