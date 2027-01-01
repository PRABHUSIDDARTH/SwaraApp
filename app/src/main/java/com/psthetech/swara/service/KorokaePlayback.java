package com.psthetech.swara.service;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;

import com.psthetech.swara.R;
import com.psthetech.swara.SwaraApplication;
import com.psthetech.swara.data.repository.ArtworkRepository;
import com.psthetech.swara.data.repository.MusicRepository;
import com.psthetech.swara.domain.model.KorokaeState;
import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.korokae.v2.KorokaeController;
import com.psthetech.swara.korokae.v2.KorokaeFailure;
import com.psthetech.swara.korokae.v2.KorokaeV2;
import com.psthetech.swara.korokae.v2.WorkSeparator;
import com.psthetech.swara.util.KorokaeMatcher;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

/**
 * Connects {@link KorokaeController} to the service's player. A swap changes what
 * {@link KorokaeSource} reads and re-prepares the player in one main-thread turn, which sends no
 * item transition or seek, and which Media3 reports to controllers and the notification only as
 * buffering. Main thread only.
 */
@UnstableApi
final class KorokaePlayback implements KorokaeController.Host, KorokaeController.MainThread {

    private static final String TAG = "KorokaePlayback";

    private final Context context;
    private final Player player;
    private final KorokaeSource source;
    private final Handler handler;
    private final Consumer<KorokaeState> onState;
    private final ExecutorService io = SwaraApplication.getInstance().getIoExecutor();
    private final KorokaeController controller;

    /** The original whose audio is currently replaced. */
    @Nullable private Uri swapped;
    private boolean swapping;
    /** The loaded audio is out of date, but now was not the time to re-open it. */
    private boolean reloadPending;
    private boolean released;

    private KorokaePlayback(Context context, Player player, KorokaeSource source, Handler handler,
                            Consumer<KorokaeState> onState, KorokaeV2 v2) {
        this.context = context.getApplicationContext();
        this.player = player;
        this.source = source;
        this.handler = handler;
        this.onState = onState;
        WorkSeparator separator = new WorkSeparator(this.context);
        separator.cancelLeftovers(io);
        controller = new KorokaeController(this, this::libraryKaraoke, song -> {
            String key = v2.keyFor(song.getId());
            File file = key == null ? null : KorokaeV2.cache(this.context).get(key);
            return file == null ? null : file.getAbsolutePath();
        }, separator, io, this, this::message);
    }

    /**
     * Checks and installs the bundled model in the background, then hands over a ready instance,
     * or null when the model is unusable and the real-time path must serve instead.
     */
    static void prepare(@NonNull Context context, @NonNull Player player,
                        @NonNull KorokaeSource source, @NonNull Handler handler,
                        @NonNull KorokaeV2 v2, @NonNull Consumer<KorokaeState> onState,
                        @NonNull Consumer<KorokaePlayback> ready) {
        SwaraApplication.getInstance().getIoExecutor().execute(() -> {
            boolean usable = false;
            try {
                v2.installModel();
                usable = true;
            } catch (IOException e) {
                Log.e(TAG, "Korokae v2 model unusable; keeping the real-time path", e);
            }
            final boolean ok = usable;
            handler.post(() -> ready.accept(ok
                    ? new KorokaePlayback(context, player, source, handler, onState, v2) : null));
        });
    }

    @NonNull
    KorokaeState getState() {
        return controller.getState();
    }

    boolean isOn() {
        return controller.isOn();
    }

    void setEnabled(boolean enabled) {
        controller.setEnabled(enabled);
    }

    /** True while a swap is stopping and re-preparing the player: not a pause by the user. */
    boolean isSwapping() {
        return swapping;
    }

    void onMediaItemChanged(@Nullable MediaItem item) {
        reloadPending = false; // it was for the previous item
        controller.onSongChanged(MediaItemFactory.toSong(item));
    }

    /** The queue was replayed, or a call or spoken prompt gave the audio back. */
    void onPlaybackStateOrSuppressionChanged() {
        if (!reloadPending || mustWait()) return;
        // Not from inside a player callback: the events must reach listeners in order.
        handler.post(() -> {
            if (reloadPending) reload();
        });
    }

    /**
     * Re-preparing at the end would replay the last moment. While another app briefly holds audio
     * focus it would ask for focus again: playing over a navigation prompt, or being refused
     * during a call and staying paused after it.
     */
    private boolean mustWait() {
        return player.getPlaybackState() == Player.STATE_ENDED
                || player.getPlaybackSuppressionReason() != Player.PLAYBACK_SUPPRESSION_REASON_NONE;
    }

    /** True when the failed audio was a swapped-in file; the original is then ready to prepare. */
    boolean recoverFromError() {
        if (swapped == null || !swapped.equals(currentUri())) return false;
        String path = controller.getState().getInstrumentalPath();
        if (path != null) io.execute(() -> KorokaeV2.cache(context).remove(new File(path)));
        controller.onInstrumentalUnplayable();
        return true;
    }

    void release() {
        released = true; // first, so that the player is not re-prepared on its way out
        controller.release();
        source.set(null, null);
        KorokaeV2.cache(context).setInUse(null);
    }

    // ===== KorokaeController.Host =====

    @Override
    public void playInstrumental(@NonNull Song song, @NonNull String uri) {
        Uri original = ArtworkRepository.getSongUri(song.getId());
        if (released || original == null) return;
        boolean file = uri.startsWith("/");
        KorokaeV2.cache(context).setInUse(file ? new File(uri) : null);
        source.set(original, file ? Uri.fromFile(new File(uri)) : Uri.parse(uri));
        swapped = original;
        reload();
    }

    @Override
    public void playOriginal() {
        if (released || swapped == null) return;
        boolean loaded = swapped.equals(currentUri());
        source.set(null, null);
        swapped = null;
        KorokaeV2.cache(context).setInUse(null);
        if (loaded) reload();
    }

    @Override
    public void onStateChanged(@NonNull KorokaeState state) {
        if (!released) onState.accept(state);
    }

    /** Re-opens the current item at the same position, keeping play or pause as it is. */
    private void reload() {
        if (released) return;
        reloadPending = false;
        // When idle, the next prepare() reads the new audio anyway.
        if (player.getPlaybackState() == Player.STATE_IDLE) return;
        if (mustWait()) {
            reloadPending = true;
            return;
        }
        swapping = true;
        try {
            player.stop();
            player.prepare();
        } finally {
            swapping = false;
        }
    }

    @Nullable
    private Uri currentUri() {
        MediaItem item = player.getCurrentMediaItem();
        return item == null || item.localConfiguration == null ? null : item.localConfiguration.uri;
    }

    // ===== KorokaeController.MainThread =====

    @Override
    public void execute(@NonNull Runnable task) {
        handler.post(task);
    }

    @Override
    public void executeDelayed(@NonNull Runnable task, long delayMs) {
        handler.postDelayed(task, delayMs);
    }

    // ===== Lookups (background) and messages =====

    @Nullable
    private String libraryKaraoke(@NonNull Song song) {
        List<Song> songs = MusicRepository.getCachedLibrarySongs();
        if (songs == null || songs.isEmpty()) songs = new MusicRepository(context).loadAllSongsBlocking();
        Song match = KorokaeMatcher.findAlignedMatch(song, songs);
        Uri uri = match == null ? null : ArtworkRepository.getSongUri(match.getId());
        return uri == null ? null : uri.toString();
    }

    private String message(KorokaeFailure failure) {
        return context.getString(messageId(failure));
    }

    @StringRes
    private static int messageId(KorokaeFailure failure) {
        switch (failure) {
            case NOT_LIBRARY_SONG: return R.string.korokae_error_not_library;
            case SOURCE_MISSING: return R.string.korokae_error_missing;
            case UNSUPPORTED_FORMAT: return R.string.korokae_error_format;
            case TOO_LONG: return R.string.korokae_error_too_long;
            case INTERRUPTED: return R.string.korokae_error_interrupted;
            case PLAYBACK: return R.string.korokae_error_playback;
            case LOW_STORAGE: return R.string.korokae_error_storage;
            case LOW_MEMORY: return R.string.korokae_error_memory;
            case MODEL: return R.string.korokae_error_model;
            default: return R.string.korokae_error_unknown;
        }
    }
}
