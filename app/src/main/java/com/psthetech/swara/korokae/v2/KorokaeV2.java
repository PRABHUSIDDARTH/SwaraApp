package com.psthetech.swara.korokae.v2;

import android.content.Context;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.system.ErrnoException;
import android.system.Os;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.psthetech.swara.data.repository.ArtworkRepository;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** The bundled model and the instrumental cache. Absent or ungated model files leave v2 off. */
public final class KorokaeV2 {

    private static final String MODEL_ASSET = "models/korokae_v2.onnx";
    private static final String MANIFEST_ASSET = "models/korokae_v2.json";
    private static final String DIRECTORY = "korokae_v2";

    private static KorokaeCache cache;

    private final Context context;
    private final KorokaeManifest manifest;

    private KorokaeV2(Context context, KorokaeManifest manifest) {
        this.context = context;
        this.manifest = manifest;
    }

    /** Null when this build has no approved v2 model. Reads one tiny asset. */
    @Nullable
    public static KorokaeV2 find(@NonNull Context context) {
        Context app = context.getApplicationContext();
        try (InputStream json = app.getAssets().open(MANIFEST_ASSET);
             InputStream model = app.getAssets().open(MODEL_ASSET)) {
            ByteArrayOutputStream text = new ByteArrayOutputStream();
            copy(json, text, null);
            KorokaeManifest manifest = KorokaeManifest.parse(text.toString("UTF-8"));
            return manifest == null ? null : new KorokaeV2(app, manifest);
        } catch (IOException e) {
            return null;
        }
    }

    @NonNull
    public static synchronized KorokaeCache cache(@NonNull Context context) {
        if (cache == null) {
            cache = new KorokaeCache(new File(context.getApplicationContext().getFilesDir(), DIRECTORY),
                    KorokaeCache.DEFAULT_MAX_BYTES, System::currentTimeMillis);
        }
        return cache;
    }

    /**
     * The model as a file ONNX Runtime can open, copied and checked against its hash on first use.
     * Blocking.
     */
    @NonNull
    public synchronized File installModel() throws IOException {
        File dir = new File(context.getNoBackupFilesDir(), DIRECTORY);
        File model = new File(dir, manifest.sha256 + ".onnx");
        if (model.length() > 0) return model;
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot create " + dir);
        File[] old = dir.listFiles();
        if (old != null) for (File f : old) f.delete();
        File temp = new File(dir, "model.tmp");
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            try (InputStream in = context.getAssets().open(MODEL_ASSET);
                 FileOutputStream out = new FileOutputStream(temp)) {
                copy(in, out, sha);
                out.getFD().sync();
            }
            StringBuilder hex = new StringBuilder();
            for (byte b : sha.digest()) hex.append(String.format("%02x", b));
            if (!hex.toString().equals(manifest.sha256)) throw new IOException("model hash mismatch");
            if (!temp.renameTo(model)) throw new IOException("cannot rename model");
            return model;
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        } finally {
            temp.delete();
        }
    }

    /** The song's cache key as the file is now; null when it cannot be opened. Blocking. */
    @Nullable
    public String keyFor(long songId) {
        Uri uri = ArtworkRepository.getSongUri(songId);
        if (uri == null) return null;
        // MediaStore's size and date can lag behind a tag edit; the open file's cannot.
        try (ParcelFileDescriptor fd = context.getContentResolver().openFileDescriptor(uri, "r")) {
            if (fd == null) return null;
            return KorokaeCache.key(songId, fd.getStatSize(),
                    Os.fstat(fd.getFileDescriptor()).st_mtime, manifest.cacheVersion());
        } catch (IOException | ErrnoException | RuntimeException e) {
            return null;
        }
    }

    private static void copy(InputStream in, OutputStream out, @Nullable MessageDigest digest)
            throws IOException {
        byte[] buffer = new byte[1 << 16];
        for (int n; (n = in.read(buffer)) > 0; ) {
            out.write(buffer, 0, n);
            if (digest != null) digest.update(buffer, 0, n);
        }
    }
}
