package com.psthetech.swara.korokae.v2;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.net.Uri;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The shipping pipeline on a phone: decode, separate, AAC, cache. Uses generated audio, the
 * untrained test model and its own directory, never the app's songs or Korokae cache.
 */
@RunWith(AndroidJUnit4.class)
public class KorokaeV2PipelineTest {

    private static final int SECONDS = 240;
    private static final int SOURCE_RATE = 48000; // so the resampler is measured too

    private Context app;
    private File dir;

    @Before
    public void setUp() {
        app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        dir = new File(app.getCacheDir(), "korokae_pipeline_test");
        deleteDir();
        assertTrue(dir.mkdirs());
    }

    @After
    public void deleteDir() {
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) f.delete();
        dir.delete();
    }

    @Test
    public void fourMinuteSongWithinTimeAndMemory() throws Exception {
        File song = new File(dir, "song.wav");
        writeSweepWav(song, SECONDS);
        File model = TestAssets.copyToCache(app, "korokae_v2_4_96.onnx");
        KorokaeCache cache = new KorokaeCache(dir, KorokaeCache.DEFAULT_MAX_BYTES, System::currentTimeMillis);
        AtomicInteger percent = new AtomicInteger();

        long baseMb = statusKb("VmRSS:") / 1024;
        try (FileWriter w = new FileWriter("/proc/self/clear_refs")) {
            w.write("5"); // resets VmHWM
        }
        int priority = Process.getThreadPriority(Process.myTid());
        // korokaePriority compares other values with the worker's.
        int used = Integer.parseInt(InstrumentationRegistry.getArguments().getString("korokaePriority",
                String.valueOf(KorokaeSeparationWorker.THREAD_PRIORITY)));
        Process.setThreadPriority(used);
        long start = SystemClock.elapsedRealtime();
        File done;
        try {
            File temp = cache.newTemp();
            SongSeparator.separate(app, Uri.fromFile(song), 0, model, temp, percent::set, () -> false);
            done = cache.commit(temp, "1_2_3_test");
        } finally {
            Process.setThreadPriority(priority);
        }
        long ms = SystemClock.elapsedRealtime() - start;
        long peakMb = statusKb("VmHWM:") / 1024;

        float[] audio = decode(Uri.fromFile(done));
        int frames = audio.length / 2;
        int early = Sweep.lateness(audio, frames, 44100, 10 * 44100);
        int late = Sweep.lateness(audio, frames, 44100, 230 * 44100);
        Log.i("KorokaeV2", "pipeline priority=" + used + " ms=" + ms + " peakMB=" + peakMb + " baseMB=" + baseMb
                + " bytes=" + done.length() + " frames=" + frames + " lateAt10s=" + early
                + " lateAt230s=" + late);
        assertEquals(100, percent.get());
        assertEquals(done, cache.get("1_2_3_test"));
        assertTrue("extra frames", frames >= SECONDS * 44100 && frames < SECONDS * 44100 + 1024);
        assertTrue("lateness " + early + ", " + late, Math.abs(early) <= 2 && Math.abs(late) <= 2);
        assertTrue("took " + ms + " ms", ms <= 60_000);
        assertTrue("peak " + peakMb + " MB", peakMb <= 500);
    }

    /** Encoder, muxer and decoder alone, with nothing in between to blur the measurement. */
    @Test
    public void aacRoundTripIsSampleAligned() throws Exception {
        int frames = 6 * 44100 + 333;
        File file = new File(dir, "round_trip.m4a");
        writeSweepM4a(file, frames);
        float[] audio = decode(Uri.fromFile(file));
        int first = Sweep.lateness(audio, audio.length / 2, 44100, 4500);
        int last = Sweep.lateness(audio, audio.length / 2, 44100, 5 * 44100);
        Log.i("KorokaeV2", "roundTrip codecDelay=" + InstrumentalWriter.codecDelay()
                + " lateStart=" + first + " lateEnd=" + last + " extraFrames="
                + (audio.length / 2 - frames));
        assertEquals(0, first);
        assertEquals(0, last);
        assertEquals(AacAlignment.unitsFor(frames) * AacAlignment.UNIT, audio.length / 2);
    }

    public static void writeSweepM4a(File file, int frames) throws IOException {
        float[] block = new float[2 * 4096];
        try (InstrumentalWriter writer = new InstrumentalWriter(file)) {
            for (int at = 0; at < frames; at += 4096) {
                int n = Math.min(4096, frames - at);
                for (int i = 0; i < n; i++) {
                    block[2 * i] = Sweep.left((at + i) / 44100.0);
                    block[2 * i + 1] = 0.8f * block[2 * i];
                }
                writer.write(block, n);
            }
            writer.finish(frames);
        }
    }

    /** The whole file as Korokae's own decoder hears it: 44.1 kHz stereo. */
    public static float[] decode(Uri uri) throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        float[] all = new float[1 << 20];
        float[] block = new float[2 * 8192];
        int size = 0;
        try (SongDecoder decoder = new SongDecoder(app, uri, () -> false)) {
            for (int n; (n = decoder.read(block, 8192)) > 0; size += 2 * n) {
                if (size + 2 * n > all.length) all = Arrays.copyOf(all, 2 * all.length);
                System.arraycopy(block, 0, all, size, 2 * n);
            }
        }
        return Arrays.copyOf(all, size);
    }

    static void writeSweepWav(File file, int seconds) throws IOException {
        int frames = seconds * SOURCE_RATE;
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(file), 1 << 16)) {
            ByteBuffer h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
            h.put("RIFF".getBytes()).putInt(36 + frames * 4).put("WAVEfmt ".getBytes()).putInt(16)
                    .putShort((short) 1).putShort((short) 2).putInt(SOURCE_RATE)
                    .putInt(SOURCE_RATE * 4).putShort((short) 4).putShort((short) 16)
                    .put("data".getBytes()).putInt(frames * 4);
            out.write(h.array());
            for (int i = 0; i < frames; i++) {
                float v = Sweep.left(i / (double) SOURCE_RATE);
                int l = AacEncoder.toPcm16(v);
                int r = AacEncoder.toPcm16(0.8f * v);
                out.write(l);
                out.write(l >> 8);
                out.write(r);
                out.write(r >> 8);
            }
        }
    }

    private static long statusKb(String key) throws IOException {
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/self/status"))) {
            for (String line; (line = r.readLine()) != null; ) {
                if (line.startsWith(key)) return Long.parseLong(line.replaceAll("[^0-9]", ""));
            }
        }
        throw new IOException("no " + key);
    }
}
