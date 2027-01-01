package com.psthetech.swara.download;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;

import androidx.annotation.RequiresApi;

import com.psthetech.swara.BuildConfig;
import com.psthetech.swara.data.repository.MusicRepository;
import com.psthetech.swara.domain.model.Song;
import com.yausername.ffmpeg.FFmpeg;
import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLException;
import com.yausername.youtubedl_android.YoutubeDLRequest;
import com.yausername.youtubedl_android.YoutubeDLResponse;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;

import kotlin.Unit;

@RequiresApi(Build.VERSION_CODES.Q)
final class LinkAudioDownload {
    private static final String TAG = "LinkAudioDownload";
    private static final int DOWNLOADING = 0;
    private static final int CANCELLED = 1;
    private static final int PUBLISHING = 2;
    private static final long MAX_BYTES = 100L * 1024 * 1024;

    private final AtomicInteger phase = new AtomicInteger(DOWNLOADING);
    private Thread worker;

    synchronized boolean cancel() {
        if (!phase.compareAndSet(DOWNLOADING, CANCELLED)) return false;
        if (worker != null) worker.interrupt();
        return true;
    }

    boolean isCancelled() {
        return phase.get() == CANCELLED;
    }

    interface MediaCheckpoint {
        void record(Uri media) throws IOException;
    }

    Song save(Context context, String url, IntConsumer progress, Runnable saving, Runnable finishing,
              MediaCheckpoint checkpoint) throws Exception {
        synchronized (this) {
            checkCancelled();
            worker = Thread.currentThread();
        }
        try {
            YoutubeDL downloader = YoutubeDL.getInstance();
            try {
                initializeExtractor(context, downloader);
                FFmpeg.getInstance().init(context);
            } catch (Exception | LinkageError e) {
                throw new DownloadException(Failure.ENGINE);
            }
            checkCancelled();
            File directory;
            try {
                directory = Files.createTempDirectory(context.getCacheDir().toPath(), "link-audio-").toFile();
            } catch (IOException e) {
                throw new DownloadException(Failure.STORAGE);
            }
            try {
                YoutubeDLResponse response;
                try {
                    response = downloader.execute(request(url, directory), null, (percent, eta, line) -> {
                        progress.accept(percent < 0 ? -1 : Math.min(100, Math.round(percent)));
                        return Unit.INSTANCE;
                    });
                } catch (YoutubeDLException e) {
                    throw new DownloadException(Failure.fromDiagnostic(e.getMessage()));
                }
                checkCancelled();
                File[] tracks = directory.listFiles(file -> file.isFile() && file.getName().endsWith(".mp3"));
                if (tracks == null || tracks.length != 1 || tracks[0].length() == 0) {
                    Failure reported = Failure.fromDiagnostic(response.getOut());
                    throw new DownloadException(reported == Failure.UNKNOWN ? Failure.CONVERSION : reported);
                }
                if (tracks[0].length() > MAX_BYTES) throw new DownloadException(Failure.LIMIT);
                saving.run();
                return publish(context, tracks[0], finishing, checkpoint);
            } finally {
                File[] files = directory.listFiles();
                if (files != null) for (File file : files) deleteStaged(file);
                deleteStaged(directory);
            }
        } finally {
            synchronized (this) {
                worker = null;
                if (isCancelled()) Thread.interrupted();
            }
        }
    }

    private static void initializeExtractor(Context context, YoutubeDL downloader) throws Exception {
        SharedPreferences settings = context.getSharedPreferences("link_audio", Context.MODE_PRIVATE);
        String version = settings.getString("extractor_version", "");
        if (!BuildConfig.YT_DLP_VERSION.equals(version)) {
            // The wrapper extracts its resource only when this cached copy is absent.
            File home = new File(context.getNoBackupFilesDir(), YoutubeDL.baseName);
            File scripts = new File(home, YoutubeDL.ytdlpDirName);
            Files.deleteIfExists(new File(scripts, YoutubeDL.ytdlpBin).toPath());
        }
        downloader.init(context);
        if (!BuildConfig.YT_DLP_VERSION.equals(version)) {
            settings.edit().putString("extractor_version", BuildConfig.YT_DLP_VERSION).apply();
        }
    }

    static YoutubeDLRequest request(String url, File directory) {
        return new YoutubeDLRequest(url)
                .addOption("--ignore-config")
                .addOption("--no-cache-dir")
                .addOption("--no-playlist")
                .addOption("--no-remote-components")
                .addOption("--match-filters", "!is_live & duration <= 1800")
                .addOption("--max-filesize", "100M")
                .addOption("--socket-timeout", 15)
                .addOption("--retries", 2)
                .addOption("--fragment-retries", 2)
                .addOption("--format", "bestaudio")
                .addOption("--extract-audio")
                .addOption("--audio-format", "mp3")
                .addOption("--audio-quality", 2)
                .addOption("--embed-metadata")
                .addOption("--windows-filenames")
                .addOption("--newline")
                .addOption("--progress-delta", "0.5")
                .addOption("--output", new File(directory, "%(title).100B [%(id)s].%(ext)s").getAbsolutePath());
    }

    private Song publish(Context context, File track, Runnable finishing, MediaCheckpoint checkpoint)
            throws IOException, InterruptedException {
        String title;
        String artist;
        long duration;
        try (MediaMetadataRetriever metadata = new MediaMetadataRetriever()) {
            metadata.setDataSource(track.getAbsolutePath());
            if (!"yes".equals(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))) {
                throw new IOException("MP3 contains no playable audio");
            }
            duration = Long.parseLong(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            if (duration <= 0) throw new IOException("MP3 contains no playable audio");
            title = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
            artist = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
        } catch (IOException | RuntimeException error) {
            throw new DownloadException(Failure.CONVERSION);
        }
        if (title == null || title.isEmpty()) title = track.getName().substring(0, track.getName().length() - 4);
        checkCancelled();
        ContentResolver resolver = context.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.Audio.Media.DISPLAY_NAME, track.getName());
        values.put(MediaStore.Audio.Media.MIME_TYPE, "audio/mpeg");
        values.put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/Swara/");
        values.put(MediaStore.Audio.Media.IS_PENDING, 1);
        Uri uri;
        try {
            uri = resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
        } catch (RuntimeException error) {
            throw new DownloadException(Failure.STORAGE);
        }
        if (uri == null) throw new DownloadException(Failure.STORAGE);
        boolean published = false;
        try {
            checkpoint.record(uri);
            try (FileInputStream input = new FileInputStream(track);
                 OutputStream output = resolver.openOutputStream(uri, "w")) {
                if (output == null) throw new IOException("Could not open library entry");
                byte[] buffer = new byte[32 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    checkCancelled();
                    output.write(buffer, 0, count);
                }
            }
            if (!phase.compareAndSet(DOWNLOADING, PUBLISHING)) throw new InterruptedException();
            finishing.run();
            values.clear();
            values.put(MediaStore.Audio.Media.IS_PENDING, 0);
            if (resolver.update(uri, values, null, null) != 1) throw new IOException("Could not publish library entry");
            published = true;
        } catch (IOException | RuntimeException error) {
            throw new DownloadException(Failure.STORAGE);
        } finally {
            if (!published) {
                try {
                    resolver.delete(uri, null, null);
                } catch (RuntimeException e) {
                    Log.w(TAG, "Could not remove incomplete download");
                }
            }
        }

        long id = ContentUris.parseId(uri);
        try {
            Song indexed = new MusicRepository(context).getSongById(id);
            if (indexed != null && indexed.getDuration() > 0) return indexed;
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not read the indexed download");
        }
        return new Song(id, title, artist, null, 0, duration, 0, 0, System.currentTimeMillis() / 1000);
    }

    private void checkCancelled() throws InterruptedException {
        if (isCancelled()) throw new InterruptedException();
    }

    private static void deleteStaged(File file) {
        if (!file.delete() && file.exists()) Log.w(TAG, "Could not remove staged download");
    }

    enum Failure {
        ENGINE, LIMIT, UNAVAILABLE, NETWORK, CONVERSION, STORAGE, UNKNOWN;

        static Failure fromDiagnostic(String details) {
            String text = details == null ? "" : details.toLowerCase(Locale.ROOT);
            if (text.contains("no space left") || text.contains("disk full")) return STORAGE;
            if (text.contains("does not pass filter") || text.contains("larger than max-filesize")
                    || text.contains("maximum file size")) return LIMIT;
            if (text.contains("timed out") || text.contains("temporary failure in name resolution")
                    || text.contains("unable to resolve") || text.contains("network is unreachable")) return NETWORK;
            if (text.contains("postprocessing:") || text.contains("ffmpeg exited")) return CONVERSION;
            if (text.contains("video unavailable") || text.contains("private video")
                    || text.contains("sign in") || text.contains("requested format is not available")) return UNAVAILABLE;
            return UNKNOWN;
        }
    }

    static final class DownloadException extends IOException {
        final Failure failure;

        DownloadException(Failure failure) {
            super(failure.name());
            this.failure = failure;
        }
    }
}
