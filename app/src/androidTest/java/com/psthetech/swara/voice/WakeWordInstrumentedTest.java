package com.psthetech.swara.voice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeNotNull;

import android.content.res.AssetManager;
import android.os.Bundle;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.psthetech.swara.voice.audio.MicSource;
import com.psthetech.swara.voice.wake.WakeNetDetector;
import com.psthetech.swara.voice.wake.WakePipeline;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Locale;
import java.util.Random;

/**
 * Speed, CPU cost and correctness of the wake-word model on a real phone. Uses recorded and
 * synthetic sound only: no microphone, no app data. Skipped when the build has no model.
 *
 * <pre>adb shell am instrument -w -e class com.psthetech.swara.voice.WakeWordInstrumentedTest \
 *     com.psthetech.swara.test/androidx.test.runner.AndroidJUnitRunner</pre>
 *
 * Results are printed there and logged under the tag "WakeBench".
 */
@RunWith(AndroidJUnit4.class)
public class WakeWordInstrumentedTest {
    private static final String TAG = "WakeBench";
    private static final int HOP = MicSource.FRAME;
    private static final int RATE = MicSource.SAMPLE_RATE;
    private static final int HOPS_PER_MINUTE = 60 * RATE / HOP;
    private static final String PARITY = "voice/wakeword_parity.bin";
    private static final float PARITY_TOLERANCE = 1e-3f;

    private WakeNetDetector detector;

    @Before public void load() {
        detector = WakeNetDetector.load(
                InstrumentationRegistry.getInstrumentation().getTargetContext().getAssets());
        assumeNotNull(detector);
    }

    @After public void close() {
        if (detector != null) detector.close();
    }

    @Test public void inferenceTimePerHop() throws Exception {
        float[] window = new float[detector.config().window];
        Random random = new Random(1);
        for (int i = 0; i < window.length; i++) window[i] = 0.1f * (random.nextFloat() * 2 - 1);
        for (int i = 0; i < 50; i++) detector.probability(window);
        long[] ns = new long[500];
        for (int i = 0; i < ns.length; i++) {
            long t0 = System.nanoTime();
            detector.probability(window);
            ns[i] = System.nanoTime() - t0;
        }
        Arrays.sort(ns);
        report("inference ms/hop: median=%.3f p95=%.3f max=%.3f",
                ns[ns.length / 2] / 1e6, ns[ns.length * 95 / 100] / 1e6, ns[ns.length - 1] / 1e6);
        assertTrue("slower than real time", ns[ns.length / 2] < 80_000_000L);
    }

    /** Audio is fed as fast as it is taken, so this is CPU work done, not a share of one core. */
    @Test public void cpuPerMinuteOfAudio() throws Exception {
        float[] silence = new float[RATE * 60];
        Random random = new Random(2);
        for (int i = 0; i < silence.length; i++) silence[i] = 0.001f * (random.nextFloat() * 2 - 1);
        measure("silence", silence);
        measure("speech", speech());
        measure("music", music());
    }

    private void measure(String name, float[] minute) {
        int[] triggers = {0}, utterances = {0};
        WakePipeline pipeline = new WakePipeline(detector, HOP, new WakePipeline.Listener() {
            @Override public void onTriggered() { triggers[0]++; }
            @Override public void onUtterance(@NonNull float[] audio, boolean triggered) { utterances[0]++; }
        });
        float[] frame = new float[HOP];
        int minutes = 5;
        feed(pipeline, minute, frame); // warm-up
        long inferences = pipeline.inferences();
        int triggered = triggers[0], heard = utterances[0];
        long cpu = Process.getElapsedCpuTime(), wall = SystemClock.elapsedRealtime();
        for (int m = 0; m < minutes; m++) feed(pipeline, minute, frame);
        cpu = Process.getElapsedCpuTime() - cpu;
        wall = SystemClock.elapsedRealtime() - wall;
        report("%s, per minute of audio: cpu=%.1f ms (%.3f%% of a core) wall=%.1f ms model ran on %.0f%% of hops"
                        + " triggers=%.1f recogniser calls=%.1f",
                name, cpu / (double) minutes, cpu / (minutes * 600.0), wall / (double) minutes,
                100.0 * (pipeline.inferences() - inferences) / (minutes * HOPS_PER_MINUTE),
                (triggers[0] - triggered) / (double) minutes, (utterances[0] - heard) / (double) minutes);
    }

    private static void feed(WakePipeline pipeline, float[] audio, float[] frame) {
        for (int at = 0; at + HOP <= audio.length; at += HOP) {
            System.arraycopy(audio, at, frame, 0, HOP);
            pipeline.push(frame);
        }
    }

    /** A minute of the LibriSpeech test clips with 2 s of quiet between them. */
    private static float[] speech() throws IOException {
        float[] out = new float[RATE * 60];
        String[] clips = {"1272-135031-0011", "1272-135031-0008", "1272-135031-0004", "1272-141231-0000"};
        int at = 0;
        for (int k = 0; at < out.length; k++) {
            float[] clip = MoonshineSttInstrumentedTest.readWav(clips[k % clips.length]);
            int n = Math.min(clip.length, out.length - at);
            System.arraycopy(clip, 0, out, at, n);
            at += n + 2 * RATE;
        }
        return out;
    }

    /** A chord that changes every two seconds, with a drum at 120 beats a minute. */
    private static float[] music() {
        float[] out = new float[RATE * 60];
        double[] roots = {220.0, 174.6, 261.6, 196.0};
        Random random = new Random(3);
        for (int i = 0; i < out.length; i++) {
            double t = i / (double) RATE, root = roots[(int) (t / 2) % roots.length], v = 0;
            for (double ratio : new double[]{1, 1.25, 1.5, 2}) v += Math.sin(2 * Math.PI * root * ratio * t);
            double beat = Math.exp(-12 * (t % 0.5));
            out[i] = (float) (0.04 * v + 0.2 * beat * (random.nextFloat() * 2 - 1));
        }
        return out;
    }

    /**
     * Compares with probabilities computed in Python. Little-endian: int32 n, then n * window
     * float32 samples, then n float32 probabilities.
     */
    @Test public void matchesPythonProbabilities() throws Exception {
        AssetManager assets = InstrumentationRegistry.getInstrumentation().getContext().getAssets();
        InputStream file = null;
        try {
            file = assets.open(PARITY);
        } catch (FileNotFoundException absent) {
            Log.i(TAG, "no " + PARITY);
        }
        assumeNotNull(file);
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(file, 1 << 16))) {
            int n = floatsOrInt(in, 1).getInt();
            assertTrue("n=" + n, n > 0);
            int size = detector.config().window;
            float[] window = new float[size], actual = new float[n];
            for (int k = 0; k < n; k++) {
                floatsOrInt(in, size).asFloatBuffer().get(window);
                actual[k] = detector.probability(window);
            }
            ByteBuffer expected = floatsOrInt(in, n);
            float worst = 0;
            for (int k = 0; k < n; k++) worst = Math.max(worst, Math.abs(actual[k] - expected.getFloat()));
            report("parity: %d windows, largest difference %.6f", n, worst);
            assertTrue("largest difference " + worst, worst <= PARITY_TOLERANCE);
        }
    }

    private static ByteBuffer floatsOrInt(DataInputStream in, int count) throws IOException {
        byte[] bytes = new byte[count * 4];
        in.readFully(bytes);
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static void report(String format, Object... args) {
        String line = String.format(Locale.ROOT, format, args);
        Log.i(TAG, line);
        Bundle status = new Bundle();
        status.putString("stream", "\n" + line);
        InstrumentationRegistry.getInstrumentation().sendStatus(2, status);
    }
}
