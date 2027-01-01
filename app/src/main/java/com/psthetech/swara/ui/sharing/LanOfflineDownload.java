package com.psthetech.swara.ui.sharing;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.provider.MediaStore;
import android.util.Log;

import androidx.annotation.RequiresApi;

import com.psthetech.swara.lan.LanLibrary;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongConsumer;

final class LanOfflineDownload {
    private static final String TAG = "LanOfflineDownload";
    private static final int COPYING = 0;
    private static final int CANCELLED = 1;
    private static final int PUBLISHING = 2;
    private static final long STALE_CACHE_MS = 24 * 60 * 60 * 1000L;
    private static final int SAF_TEMP_FLAGS = Document.FLAG_SUPPORTS_DELETE | Document.FLAG_SUPPORTS_RENAME;

    private final AtomicInteger state = new AtomicInteger(COPYING);

    boolean cancel() {
        return state.compareAndSet(COPYING, CANCELLED);
    }

    boolean isCancelled() {
        return state.get() == CANCELLED;
    }

    Uri save(Context context, LanLibrary.Peer peer, LanLibrary.Track track, Uri folder,
              LongConsumer progress) throws IOException {
        return save(context, peer, track, folder, progress, uri -> { });
    }

    interface PendingMedia {
        void record(Uri uri) throws IOException;
    }

    Uri save(Context context, LanLibrary.Peer peer, LanLibrary.Track track, Uri folder,
             LongConsumer progress, PendingMedia pendingMedia) throws IOException {
        checkCancelled();
        File directory = new File(context.getCacheDir(), "lan-offline");
        if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) {
            throw new IOException("Could not create download cache.");
        }
        File[] stale = directory.listFiles(file -> file.lastModified() < System.currentTimeMillis() - STALE_CACHE_MS);
        if (stale != null) {
            for (File file : stale) deleteCacheFile(file);
        }
        File staged = File.createTempFile("track-", ".partial", directory);
        try {
            receive(peer, track, staged, progress);
            checkCancelled();
            AudioFormat format = AudioFormat.read(staged);
            String name = fileName(track.title, format.extension);
            if (folder == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                return publishToMusic(context.getContentResolver(), staged, name, format.mime, pendingMedia);
            }
            if (folder != null) return publishToFolder(context.getContentResolver(), folder, staged, name, format.mime);
            throw new IOException("A save folder is required.");
        } finally {
            deleteCacheFile(staged);
        }
    }

    private void receive(LanLibrary.Peer peer, LanLibrary.Track track, File staged, LongConsumer progress)
            throws IOException {
        try (FileOutputStream file = new FileOutputStream(staged)) {
            peer.copy(track, new OutputStream() {
                private long bytes;
                private long lastUpdate;

                @Override public void write(int value) throws IOException {
                    write(new byte[]{(byte) value}, 0, 1);
                }

                @Override public void write(byte[] buffer, int offset, int length) throws IOException {
                    checkCancelled();
                    file.write(buffer, offset, length);
                    bytes += length;
                    long now = SystemClock.elapsedRealtime();
                    if (now - lastUpdate >= 250) {
                        progress.accept(bytes);
                        lastUpdate = now;
                    }
                }
            });
        }
        if (staged.length() == 0) throw new IOException("The peer sent an empty track.");
        progress.accept(staged.length());
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private Uri publishToMusic(ContentResolver resolver, File staged, String name, String mime, PendingMedia pendingMedia)
            throws IOException {
        checkCancelled();
        ContentValues entry = new ContentValues();
        entry.put(MediaStore.Audio.Media.DISPLAY_NAME, name);
        entry.put(MediaStore.Audio.Media.MIME_TYPE, mime);
        entry.put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/Swara");
        entry.put(MediaStore.Audio.Media.IS_PENDING, 1);
        Uri uri = resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), entry);
        if (uri == null) throw new IOException("Could not create a pending library entry.");
        boolean published = false;
        try {
            pendingMedia.record(uri);
            writeStaged(resolver, uri, staged);
            beginPublishing();
            ContentValues complete = new ContentValues();
            complete.put(MediaStore.Audio.Media.IS_PENDING, 0);
            if (resolver.update(uri, complete, null, null) != 1) {
                throw new IOException("Could not publish the library entry.");
            }
            published = true;
            return uri;
        } finally {
            if (!published) deleteIncomplete(resolver, uri, false);
        }
    }

    private Uri publishToFolder(ContentResolver resolver, Uri folder, File staged, String name, String mime)
            throws IOException {
        checkCancelled();
        String parentId = DocumentsContract.getTreeDocumentId(folder);
        Uri parent = DocumentsContract.buildDocumentUriUsingTree(folder, parentId);
        Uri temporary = DocumentsContract.createDocument(resolver, parent, mime,
                ".swara-" + UUID.randomUUID() + ".partial");
        if (temporary == null) throw new IOException("Could not create a temporary document.");
        boolean published = false;
        try {
            try (Cursor cursor = resolver.query(temporary, new String[]{Document.COLUMN_FLAGS}, null, null, null)) {
                if (cursor == null || !cursor.moveToFirst() || (cursor.getInt(0) & SAF_TEMP_FLAGS) != SAF_TEMP_FLAGS) {
                    throw new IOException("The selected folder does not support finalizing temporary documents.");
                }
            }
            writeStaged(resolver, temporary, staged);
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(folder, parentId);
            String availableName = availableDocumentName(resolver, children, name);
            beginPublishing();
            Uri completed = DocumentsContract.renameDocument(resolver, temporary, availableName);
            if (completed == null) {
                throw new IOException("Could not finalize the downloaded document.");
            }
            published = true;
            return completed;
        } finally {
            if (!published) deleteIncomplete(resolver, temporary, true);
        }
    }

    private static String availableDocumentName(ContentResolver resolver, Uri children, String desired)
            throws IOException {
        Set<String> existing = new HashSet<>();
        try (Cursor cursor = resolver.query(children, new String[]{Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            if (cursor == null) throw new IOException("Could not list the selected folder.");
            while (cursor.moveToNext()) {
                String name = cursor.getString(0);
                if (name != null) existing.add(name.toLowerCase(Locale.ROOT));
            }
        }
        if (!existing.contains(desired.toLowerCase(Locale.ROOT))) return desired;
        int dot = desired.lastIndexOf('.');
        String base = desired.substring(0, dot);
        String suffix = desired.substring(dot);
        String candidate = desired;
        for (int copy = 2; existing.contains(candidate.toLowerCase(Locale.ROOT)); copy++) {
            candidate = base + " (" + copy + ")" + suffix;
        }
        return candidate;
    }

    private void writeStaged(ContentResolver resolver, Uri uri, File staged) throws IOException {
        checkCancelled();
        try (FileInputStream input = new FileInputStream(staged);
             OutputStream output = resolver.openOutputStream(uri, "w")) {
            if (output == null) throw new IOException("Could not open the download destination.");
            byte[] buffer = new byte[32 * 1024];
            int size;
            while ((size = input.read(buffer)) != -1) {
                checkCancelled();
                output.write(buffer, 0, size);
            }
        }
    }

    private void checkCancelled() throws InterruptedIOException {
        if (isCancelled()) throw new InterruptedIOException("Download cancelled.");
    }

    private void beginPublishing() throws InterruptedIOException {
        if (!state.compareAndSet(COPYING, PUBLISHING)) {
            throw new InterruptedIOException("Download cannot be published.");
        }
    }

    private static void deleteCacheFile(File file) {
        if (!file.delete() && file.exists()) Log.w(TAG, "Could not remove staged audio.");
    }

    private static void deleteIncomplete(ContentResolver resolver, Uri uri, boolean document) {
        try {
            boolean deleted = document ? DocumentsContract.deleteDocument(resolver, uri)
                    : resolver.delete(uri, null, null) > 0;
            if (!deleted) Log.w(TAG, "Could not remove incomplete audio.");
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Could not remove incomplete audio.", e);
        }
    }

    static String fileName(String title, String extension) {
        String name = title.replaceAll("[\\p{Cntrl}\\\\/:*?\"<>|]", "_")
                .trim().replaceAll("^[. ]+|[. ]+$", "");
        int count = name.codePointCount(0, name.length());
        if (count > 60) name = name.substring(0, name.offsetByCodePoints(0, 60)).trim();
        if (name.isEmpty()) name = "Swara track";
        String suffix = "." + extension;
        return name.toLowerCase(Locale.ROOT).endsWith(suffix) ? name : name + suffix;
    }

    private static final class AudioFormat {
        final String mime;
        final String extension;

        AudioFormat(String mime, String extension) {
            this.mime = mime;
            this.extension = extension;
        }

        static AudioFormat read(File file) throws IOException {
            MediaMetadataRetriever metadata = new MediaMetadataRetriever();
            try (FileInputStream input = new FileInputStream(file)) {
                // A descriptor lets Android inspect the original container before the file has an extension.
                metadata.setDataSource(input.getFD());
                String mime = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE);
                if (!"yes".equals(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
                        || "yes".equals(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO))) {
                    throw new IOException("The peer did not send an audio file.");
                }
                return fromMime(mime);
            } finally {
                metadata.release();
            }
        }

        private static AudioFormat fromMime(String mime) throws IOException {
            if (mime == null) throw new IOException("Unknown audio container.");
            switch (mime) {
                case "audio/mpeg": return new AudioFormat("audio/mpeg", "mp3");
                case "audio/mp4":
                case "video/mp4": return new AudioFormat("audio/mp4", "m4a");
                case "audio/aac":
                case "audio/aac-adts": return new AudioFormat("audio/aac", "aac");
                case "audio/flac":
                case "audio/x-flac": return new AudioFormat("audio/flac", "flac");
                case "application/ogg":
                case "audio/ogg": return new AudioFormat("audio/ogg", "ogg");
                case "audio/opus": return new AudioFormat("audio/ogg", "opus");
                case "audio/wav":
                case "audio/x-wav":
                case "audio/vnd.wave": return new AudioFormat("audio/x-wav", "wav");
                case "audio/webm":
                case "video/webm": return new AudioFormat("audio/webm", "webm");
                case "audio/x-matroska":
                case "video/x-matroska": return new AudioFormat("audio/x-matroska", "mka");
                case "audio/3gpp":
                case "video/3gpp": return new AudioFormat("audio/3gpp", "3gp");
                case "audio/amr": return new AudioFormat("audio/amr", "amr");
                case "audio/amr-wb": return new AudioFormat("audio/amr-wb", "awb");
                case "audio/aiff":
                case "audio/x-aiff": return new AudioFormat("audio/x-aiff", "aiff");
                default: throw new IOException("Unsupported audio container.");
            }
        }
    }
}
