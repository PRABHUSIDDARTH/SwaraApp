package com.psthetech.swara.voice.stt;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.psthetech.swara.BuildConfig;

import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import ai.onnxruntime.OrtEnvironment;

/**
 * Listens to a command again with the models shipped in the app when the phone's recogniser gave
 * nothing that is in the library. That one often returns nothing at all for a Tamil name, where
 * these at least write down the sound of it. In memory only while in use and a minute after.
 */
public final class SecondListener {
    private static final long KEEP_S = 60;
    private static volatile SecondListener instance;

    private final Callable<SpeechToText> moonshine;
    private final Callable<SpeechToText> whisper;
    private final ScheduledExecutorService cleaner = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "second-listener");
        t.setDaemon(true);
        return t;
    });
    private final SpeechToText[] loaded = new SpeechToText[2];
    @Nullable private ScheduledFuture<?> cleaning;

    /** For tests; the app uses {@link #get}. */
    SecondListener(Callable<SpeechToText> moonshine, Callable<SpeechToText> whisper) {
        this.moonshine = moonshine;
        this.whisper = whisper;
    }

    @NonNull
    public static SecondListener get(@NonNull Context context) {
        synchronized (SecondListener.class) {
            if (instance == null) {
                Context app = context.getApplicationContext();
                OrtEnvironment env = OrtEnvironment.getEnvironment();
                instance = new SecondListener(
                        () -> new MoonshineStt(env, app.getAssets(), "voice/moonshine"),
                        () -> new WhisperStt(env, app.getAssets()::open, "en",
                                v -> android.util.Base64.decode(v, android.util.Base64.DEFAULT)));
            }
            return instance;
        }
    }

    /**
     * {@code heard} with further guesses added, one per line. The slower model is asked only when
     * the quick one names nothing either. What names nothing is dropped if {@code heard} is empty,
     * because then there may have been no speech at all. Never throws. Takes a second or so.
     */
    @NonNull
    public synchronized String addTo(@NonNull String heard, @NonNull float[] audio16k,
                                     @NonNull Predicate<String> namesSomething) {
        if (cleaning != null) cleaning.cancel(false);
        StringBuilder all = new StringBuilder(heard);
        for (int i = 0; i < loaded.length; i++) {
            String guess = "";
            try {
                if (loaded[i] == null) loaded[i] = (i == 0 ? moonshine : whisper).call();
                guess = loaded[i].transcribe(audio16k).replace('\n', ' ').trim();
            } catch (Exception failed) {
                if (BuildConfig.DEBUG) Log.d("SystemStt", "second listener failed", failed);
            }
            boolean useful = !guess.isEmpty() && namesSomething.test(guess);
            if (BuildConfig.DEBUG) Log.d("SystemStt", "second listener " + i + ": " + guess + " useful=" + useful);
            if (guess.isEmpty() || heard.isEmpty() && !useful) continue;
            if (all.length() > 0) all.append('\n');
            all.append(guess);
            if (useful) break;
        }
        cleaning = cleaner.schedule(this::release, KEEP_S, TimeUnit.SECONDS);
        return all.toString();
    }

    synchronized void release() {
        for (int i = 0; i < loaded.length; i++) {
            try {
                if (loaded[i] != null) loaded[i].close();
            } catch (Exception ignored) { }
            loaded[i] = null;
        }
    }
}
