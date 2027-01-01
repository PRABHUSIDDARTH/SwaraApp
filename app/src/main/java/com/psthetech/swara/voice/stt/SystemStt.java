package com.psthetech.swara.voice.stt;

import android.content.Context;
import android.content.Intent;
import android.media.AudioFormat;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.RequiresApi;

import com.psthetech.swara.BuildConfig;
import com.psthetech.swara.voice.intent.VoiceLexicon;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * The phone's own on-device recogniser, fed the audio Swara already recorded. It handles Indian
 * accents and names far better than the bundled English model, and is told the library's titles
 * and artists. Audio stays on the device.
 */
@RequiresApi(33)
public final class SystemStt implements SpeechToText {
    private static final String TAG = "SystemStt";
    private static final int SAMPLE_RATE = 16000;
    private static final long TIMEOUT_S = 10;
    private static final int MAX_HINTS = 500;

    private final Context context;
    private final String language;
    private final Supplier<List<String>> hints;
    private final Handler main = new Handler(Looper.getMainLooper());

    public SystemStt(@NonNull Context context, @NonNull String language,
                     @NonNull Supplier<List<String>> hints) {
        this.context = context.getApplicationContext();
        this.language = language.isEmpty() ? "en-IN" : language;
        this.hints = hints;
    }

    private volatile boolean openedWithHey;

    /** Whether the last clip began with "hey", even if the final result dropped it. */
    public boolean openedWithHey() {
        return openedWithHey;
    }

    public static boolean isAvailable(@NonNull Context context) {
        return Build.VERSION.SDK_INT >= 33
                && SpeechRecognizer.isOnDeviceRecognitionAvailable(context);
    }

    /** Throws when the recogniser cannot serve this request, so the caller can fall back. */
    @Override
    public String transcribe(float[] audio16k) throws Exception {
        ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
        byte[] pcm = pcm16(audio16k);
        openedWithHey = false;
        long started = SystemClock.elapsedRealtime();
        long[] firstPartial = {-1};
        String[] lastPartial = {""};
        Thread writer = new Thread(() -> {
            try (OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])) {
                out.write(new byte[SAMPLE_RATE * 2]); // or the recogniser swallows the first word
                out.write(pcm);
                out.write(new byte[SAMPLE_RATE * 2]); // a second of silence closes the last word
            } catch (IOException ignored) {
                // The recogniser closed its end early.
            }
        }, "swara-stt-audio");

        CountDownLatch done = new CountDownLatch(1);
        List<String> text = new ArrayList<>();
        int[] error = {0};
        SpeechRecognizer[] recognizer = new SpeechRecognizer[1];
        Intent intent = intent(pipe[0]);
        main.post(() -> {
            try {
                recognizer[0] = SpeechRecognizer.createOnDeviceSpeechRecognizer(context);
                recognizer[0].setRecognitionListener(new Listener() {
                    @Override public void onResults(Bundle results) {
                        append(text, results);
                        done.countDown();
                    }

                    @Override public void onPartialResults(Bundle partial) {
                        if (firstPartial[0] < 0) firstPartial[0] = SystemClock.elapsedRealtime() - started;
                        ArrayList<String> heard =
                                partial.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                        if (heard == null || heard.isEmpty() || heard.get(0).isEmpty()) return;
                        lastPartial[0] = heard.get(0);
                        if (VoiceLexicon.isHey(heard.get(0))) openedWithHey = true;
                    }

                    @Override public void onSegmentResults(@NonNull Bundle results) {
                        append(text, results);
                    }

                    @Override public void onEndOfSegmentedSession() {
                        done.countDown();
                    }

                    @Override public void onError(int code) {
                        error[0] = code;
                        if (code == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE) {
                            recognizer[0].triggerModelDownload(intent);
                        }
                        done.countDown();
                    }
                });
                recognizer[0].startListening(intent);
            } catch (RuntimeException failure) {
                error[0] = SpeechRecognizer.ERROR_CLIENT;
                done.countDown();
            }
        });
        writer.start();
        try {
            boolean finished = done.await(TIMEOUT_S, TimeUnit.SECONDS);
            if (BuildConfig.DEBUG) {
                Log.d(TAG, "finished=" + finished + " error=" + error[0] + " language=" + language
                        + " audioMs=" + audio16k.length / (SAMPLE_RATE / 1000)
                        + " firstPartialMs=" + firstPartial[0]
                        + " tookMs=" + (SystemClock.elapsedRealtime() - started));
            }
            if (error[0] == SpeechRecognizer.ERROR_NO_MATCH
                    || error[0] == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                // It sometimes hears a short phrase and then ends with "no match" all the same.
                if (BuildConfig.DEBUG) Log.d(TAG, "lastPartial=" + lastPartial[0]);
                return lastPartial[0];
            }
            if (!finished || error[0] != 0) {
                throw new IOException("On-device recognition failed: " + error[0]);
            }
            return String.join("\n", text);
        } finally {
            main.post(() -> {
                if (recognizer[0] != null) recognizer[0].destroy();
            });
            pipe[0].close();
            writer.join(1000);
        }
    }

    private Intent intent(ParcelFileDescriptor audio) {
        List<String> words = hints.get();
        if (words.size() > MAX_HINTS) words = words.subList(0, MAX_HINTS);
        // Segmented mode is required: a plain request on recorded audio returns no final result.
        return new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION,
                        RecognizerIntent.EXTRA_AUDIO_SOURCE)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                // Or a name that sounds like an English swear word arrives as "p***".
                .putExtra(RecognizerIntent.EXTRA_MASK_OFFENSIVE_WORDS, false)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, audio)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, SAMPLE_RATE)
                .putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, new ArrayList<>(words));
    }

    /** Keeps every guess the recogniser offers: the right name is often not the first. */
    private static void append(List<String> text, Bundle results) {
        ArrayList<String> heard = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (heard == null || heard.isEmpty() || heard.get(0).isEmpty()) return;
        if (BuildConfig.DEBUG) Log.d(TAG, "alternatives=" + heard);
        if (text.isEmpty()) {
            text.addAll(heard);
        } else {
            for (int i = 0; i < text.size(); i++) text.set(i, text.get(i) + " " + heard.get(0));
        }
    }

    private static byte[] pcm16(float[] audio) {
        byte[] out = new byte[audio.length * 2];
        for (int i = 0; i < audio.length; i++) {
            int v = Math.round(Math.max(-1f, Math.min(1f, audio[i])) * 32767);
            out[i * 2] = (byte) v;
            out[i * 2 + 1] = (byte) (v >> 8);
        }
        return out;
    }

    @Override
    public void close() {}

    private abstract static class Listener implements RecognitionListener {
        @Override public void onReadyForSpeech(Bundle params) {}
        @Override public void onBeginningOfSpeech() {}
        @Override public void onRmsChanged(float rmsdB) {}
        @Override public void onBufferReceived(byte[] buffer) {}
        @Override public void onEndOfSpeech() {}
        @Override public void onPartialResults(Bundle partialResults) {}
        @Override public void onEvent(int eventType, Bundle params) {}
    }
}
