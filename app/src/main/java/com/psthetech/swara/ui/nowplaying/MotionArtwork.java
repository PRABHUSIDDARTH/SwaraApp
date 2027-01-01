package com.psthetech.swara.ui.nowplaying;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.net.Uri;
import android.util.AtomicFile;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;

import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.ui.glass.LiquidGlassRenderer;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Optional muted video backdrop for the standard Now Playing sheet. */
final class MotionArtwork implements TextureView.SurfaceTextureListener {
    private static final long MAX_BYTES = 24L * 1024 * 1024;
    private static final long MAX_DURATION_MS = 60_000;

    private final TextureView view;
    private File clip;
    private MediaPlayer player;
    private Surface surface;
    private boolean hostStarted;
    private boolean musicPlaying;
    private boolean prepared;
    private boolean pendingStart;

    MotionArtwork(FrameLayout parent, View scrim) {
        view = new TextureView(parent.getContext());
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        view.setAlpha(0f);
        view.setSurfaceTextureListener(this);
        view.setVisibility(View.GONE);
        parent.addView(view, parent.indexOfChild(scrim), new FrameLayout.LayoutParams(-1, -1));
    }

    static File file(Context context, String trackKey) {
        return new File(new File(context.getNoBackupFilesDir(), "motion_artwork"), trackKey + ".video");
    }

    static String key(Song song) {
        return Long.toString(song.getId());
    }

    static void copy(Context context, Uri uri, String trackKey) throws IOException {
        File destination = file(context, trackKey);
        File folder = destination.getParentFile();
        if (folder == null || (!folder.isDirectory() && !folder.mkdirs())) {
            throw new IOException("Could not prepare motion artwork storage");
        }
        File staging = File.createTempFile("motion-", ".video", folder);
        try {
            try (InputStream input = context.getContentResolver().openInputStream(uri);
                 FileOutputStream staged = new FileOutputStream(staging)) {
                if (input == null) throw new IOException("Missing video");
                transfer(input, staged);
            }
            MediaMetadataRetriever metadata = new MediaMetadataRetriever();
            try {
                metadata.setDataSource(staging.getAbsolutePath());
                String video = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO);
                String duration = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                if (!"yes".equals(video) || duration == null || Long.parseLong(duration) > MAX_DURATION_MS) {
                    throw new IOException("Unsupported motion artwork");
                }
            } finally {
                metadata.release();
            }
            AtomicFile output = new AtomicFile(destination);
            FileOutputStream write = output.startWrite();
            try (InputStream staged = new java.io.FileInputStream(staging)) {
                transfer(staged, write);
                output.finishWrite(write);
            } catch (IOException | RuntimeException failure) {
                output.failWrite(write);
                throw failure;
            }
        } finally {
            staging.delete();
        }
    }

    private static void transfer(InputStream input, FileOutputStream output) throws IOException {
        byte[] bytes = new byte[16_384];
        long total = 0;
        for (int count; (count = input.read(bytes)) != -1;) {
            total += count;
            if (total > MAX_BYTES) throw new IOException("Motion artwork exceeds its size limit");
            output.write(bytes, 0, count);
        }
    }

    void setSong(Song song) {
        File next = song == null || song.getId() <= 0 ? null : file(view.getContext(), key(song));
        if (next != null && !next.isFile()) next = null;
        if (java.util.Objects.equals(clip, next)) return;
        clip = next;
        releasePlayer();
        refresh();
    }

    void reload(Song song) {
        clip = null;
        releasePlayer();
        setSong(song);
        refresh();
    }

    void setPlaying(boolean musicPlaying) {
        this.musicPlaying = musicPlaying;
        refresh();
    }

    void setHostStarted(boolean hostStarted) {
        this.hostStarted = hostStarted;
        refresh();
    }

    private void refresh() {
        if (clip == null || !hostStarted || LiquidGlassRenderer.isReducedMotion(view.getContext())) {
            releasePlayer();
            view.setVisibility(View.GONE);
            return;
        }
        view.setVisibility(View.VISIBLE);
        if (surface == null) return;
        if (player == null && musicPlaying) open();
        if (player != null && prepared) {
            if (musicPlaying && !player.isPlaying()) player.start();
            else if (!musicPlaying && player.isPlaying()) player.pause();
        }
    }

    private void open() {
        if (pendingStart) return;
        MediaPlayer next = new MediaPlayer();
        player = next;
        pendingStart = true;
        view.setAlpha(0f);
        try {
            next.setDataSource(clip.getAbsolutePath());
            next.setSurface(surface);
            next.setVolume(0, 0);
            next.setLooping(true);
            next.setOnPreparedListener(ready -> {
                if (player != ready) return;
                pendingStart = false;
                prepared = true;
                crop();
                refresh();
            });
            next.setOnVideoSizeChangedListener((source, width, height) -> crop());
            next.setOnInfoListener((source, type, extra) -> {
                if (player == source && type == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    view.setAlpha(1f);
                }
                return false;
            });
            next.setOnErrorListener((source, what, extra) -> {
                if (player == source) discardPlayback();
                return true;
            });
            next.prepareAsync();
        } catch (IOException | RuntimeException failure) {
            discardPlayback();
        }
    }

    private void discardPlayback() {
        clip = null;
        releasePlayer();
        view.setVisibility(View.GONE);
    }

    private void crop() {
        if (player == null || !prepared) return;
        int width = view.getWidth();
        int height = view.getHeight();
        int videoWidth = player.getVideoWidth();
        int videoHeight = player.getVideoHeight();
        if (width == 0 || height == 0 || videoWidth == 0 || videoHeight == 0) return;
        float target = Math.max((float) width / videoWidth, (float) height / videoHeight);
        Matrix crop = new Matrix();
        crop.setScale(target * videoWidth / width, target * videoHeight / height, width / 2f, height / 2f);
        view.setTransform(crop);
    }

    private void releasePlayer() {
        if (player != null) player.release();
        player = null;
        prepared = false;
        pendingStart = false;
    }

    void close() {
        releasePlayer();
        if (surface != null) surface.release();
        surface = null;
        view.setSurfaceTextureListener(null);
    }

    @Override public void onSurfaceTextureAvailable(@NonNull SurfaceTexture texture, int width, int height) {
        surface = new Surface(texture);
        refresh();
    }

    @Override public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture texture, int width, int height) {
        crop();
    }

    @Override public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture texture) {
        releasePlayer();
        if (surface != null) surface.release();
        surface = null;
        return true;
    }

    @Override public void onSurfaceTextureUpdated(@NonNull SurfaceTexture texture) {}
}
