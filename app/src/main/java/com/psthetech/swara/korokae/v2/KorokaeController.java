package com.psthetech.swara.korokae.v2;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.psthetech.swara.domain.model.KorokaeState;
import com.psthetech.swara.domain.model.Song;

import java.util.concurrent.Executor;
import java.util.function.Function;

/**
 * Decides what Korokae plays: a karaoke track already in the library, else a cached instrumental,
 * else a new separation. The original keeps playing until one is ready and whenever one fails.
 *
 * <p>Korokae stays on across songs. Every request gets a generation number, and an answer that
 * arrives for an older one is dropped. All methods run on the main thread.
 */
public final class KorokaeController {

    /** The player side. */
    public interface Host {
        /** Continue {@code song} from the same position with the audio at {@code uri}. */
        void playInstrumental(@NonNull Song song, @NonNull String uri);

        /** Go back to the original audio at the same position. Harmless when already there. */
        void playOriginal();

        void onStateChanged(@NonNull KorokaeState state);
    }

    /** Looks for ready-made audio. Called off the main thread; null means none. */
    public interface Lookup {
        @Nullable String find(@NonNull Song song);
    }

    public interface Separator {
        void start(@NonNull Song song, @NonNull SeparationListener listener);

        void cancel();
    }

    /** Called on the main thread. */
    public interface SeparationListener {
        void onProgress(int percent);

        void onDone(@Nullable String uri);

        void onFailed(@NonNull KorokaeFailure failure);
    }

    public interface MainThread extends Executor {
        void executeDelayed(@NonNull Runnable task, long delayMs);
    }

    /** Skipping through a queue must not start a separation for every song passed. */
    static final long SETTLE_MS = 2_000;

    private final Host host;
    private final Lookup library;
    private final Lookup cache;
    private final Separator separator;
    private final Executor background;
    private final MainThread main;
    private final Function<KorokaeFailure, String> messages;

    private boolean enabled;
    private long generation;
    private boolean separating;
    @Nullable private Song song;
    /** Its library karaoke track would not play, so it is not offered again. */
    private long brokenLibraryMatch = -1;
    private boolean playingLibraryMatch;
    @NonNull private KorokaeState state = KorokaeState.off(null);

    public KorokaeController(@NonNull Host host, @NonNull Lookup library, @NonNull Lookup cache,
                             @NonNull Separator separator, @NonNull Executor background,
                             @NonNull MainThread main,
                             @NonNull Function<KorokaeFailure, String> messages) {
        this.host = host;
        this.library = library;
        this.cache = cache;
        this.separator = separator;
        this.background = background;
        this.main = main;
        this.messages = messages;
    }

    @NonNull
    public KorokaeState getState() {
        return state;
    }

    /** True while Korokae is working or playing; false when off or after a failure. */
    public boolean isOn() {
        return state.isProcessing() || state.isActive();
    }

    /** Turning on after a failure tries again. */
    public void setEnabled(boolean enable) {
        if (enable) {
            enabled = true;
            if (!isOn()) begin(0);
            return;
        }
        enabled = false;
        abandon();
        publish(KorokaeState.off(song));
    }

    /** The player moved to {@code next}; repeats and tag edits of the same song change nothing. */
    public void onSongChanged(@Nullable Song next) {
        boolean same = song != null && next != null && song.getId() == next.getId();
        song = next;
        if (same) return;
        abandon();
        if (enabled && next != null) {
            begin(SETTLE_MS);
        } else {
            publish(KorokaeState.off(next));
        }
    }

    /** The player could not play the instrumental it was given. */
    public void onInstrumentalUnplayable() {
        if (!state.isActive() || song == null) return;
        if (playingLibraryMatch) brokenLibraryMatch = song.getId();
        fail(KorokaeFailure.PLAYBACK);
    }

    public void release() {
        enabled = false;
        abandon();
    }

    private void begin(long settleMs) {
        final Song target = song;
        final long gen = ++generation;
        if (target == null) {
            publish(KorokaeState.off(null));
            return;
        }
        if (target.getId() <= 0) {
            fail(KorokaeFailure.NOT_LIBRARY_SONG);
            return;
        }
        publish(KorokaeState.processing(target, gen, 0));
        final boolean useLibrary = target.getId() != brokenLibraryMatch;
        background.execute(() -> {
            final String match = useLibrary ? find(library, target) : null;
            final String ready = match != null ? match : find(cache, target);
            main.execute(() -> {
                if (gen != generation) return;
                if (ready != null) {
                    playingLibraryMatch = match != null;
                    activate(target, gen, ready);
                } else if (settleMs > 0) {
                    main.executeDelayed(() -> separate(target, gen), settleMs);
                } else {
                    separate(target, gen);
                }
            });
        });
    }

    @Nullable
    private static String find(Lookup lookup, Song song) {
        try {
            return lookup.find(song);
        } catch (RuntimeException e) {
            return null; // e.g. media permission revoked; separation reports the real reason
        }
    }

    private void separate(Song target, long gen) {
        if (gen != generation) return;
        separating = true;
        separator.start(target, new SeparationListener() {
            @Override
            public void onProgress(int percent) {
                if (gen != generation) return;
                KorokaeState next = KorokaeState.processing(target, gen, percent);
                if (!next.equals(state)) publish(next);
            }

            @Override
            public void onDone(@Nullable String uri) {
                if (gen != generation) return;
                separating = false;
                if (uri == null) {
                    fail(KorokaeFailure.UNKNOWN);
                    return;
                }
                playingLibraryMatch = false;
                activate(target, gen, uri);
            }

            @Override
            public void onFailed(@NonNull KorokaeFailure failure) {
                if (gen != generation) return;
                separating = false;
                fail(failure);
            }
        });
    }

    private void activate(Song target, long gen, String uri) {
        host.playInstrumental(target, uri);
        publish(KorokaeState.active(target, gen, uri));
    }

    private void fail(KorokaeFailure failure) {
        if (failure.stopsMode) enabled = false;
        abandon();
        publish(KorokaeState.failed(song, messages.apply(failure)));
    }

    private void abandon() {
        generation++;
        if (separating) separator.cancel();
        separating = false;
        host.playOriginal();
    }

    private void publish(KorokaeState next) {
        state = next;
        host.onStateChanged(next);
    }
}
