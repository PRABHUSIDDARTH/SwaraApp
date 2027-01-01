package com.psthetech.swara.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.net.Uri;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioSink;
import androidx.media3.exoplayer.audio.TeeAudioProcessor;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.psthetech.swara.korokae.v2.KorokaeV2PipelineTest;
import com.psthetech.swara.korokae.v2.Sweep;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** The swap and its timing on a real ExoPlayer, at volume 0 and with generated audio only. */
@RunWith(AndroidJUnit4.class)
public class KorokaeSwapDeviceTest {

    private Context app;
    private File dir;
    private ExoPlayer player;
    private KorokaeSource source;
    private final ByteArrayOutputStream heard = new ByteArrayOutputStream();

    @Before
    public void setUp() throws Exception {
        app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        dir = new File(app.getCacheDir(), "korokae_swap_test");
        deleteDir();
        assertTrue(dir.mkdirs());
        source = new KorokaeSource(new DefaultDataSource.Factory(app));
        onMain(() -> {
            TeeAudioProcessor tee = new TeeAudioProcessor(new TeeAudioProcessor.AudioBufferSink() {
                @Override public void flush(int rate, int channels, int encoding) { }

                @Override public void handleBuffer(@NonNull ByteBuffer buffer) {
                    byte[] bytes = new byte[buffer.remaining()];
                    buffer.get(bytes);
                    synchronized (heard) { heard.write(bytes, 0, bytes.length); }
                }
            });
            player = new ExoPlayer.Builder(app, new DefaultRenderersFactory(app) {
                @Override
                protected AudioSink buildAudioSink(@NonNull Context context, boolean floatOutput,
                                                   boolean playbackParams) {
                    return new DefaultAudioSink.Builder(context)
                            .setAudioProcessors(new AudioProcessor[]{tee}).build();
                }
            }).setMediaSourceFactory(new DefaultMediaSourceFactory(source)).build();
            player.setVolume(0f);
        });
    }

    @After
    public void tearDown() throws Exception {
        onMain(() -> player.release());
        deleteDir();
    }

    private void deleteDir() {
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) f.delete();
        dir.delete();
    }

    /** Lyrics stay in sync only if Korokae's decoder and the player agree on where time 0 is. */
    @Test
    public void decoderAndPlayerAgreeOnTimeZero() throws Exception {
        StringBuilder report = new StringBuilder("time zero, samples late (player/Korokae):");
        int worst = 0;
        for (String name : new String[]{"sweep.mp3", "sweep.m4a", "sweep.ogg", "sweep.flac"}) {
            File file = asset(name);
            float[] ours = KorokaeV2PipelineTest.decode(Uri.fromFile(file));
            float[] played = play(file);
            int a = Sweep.lateness(played, played.length / 2, 44100, 2 * 44100);
            int b = Sweep.lateness(ours, ours.length / 2, 44100, 2 * 44100);
            report.append(' ').append(name).append(' ').append(a).append('/').append(b);
            worst = Math.max(worst, Math.abs(a - b));
        }
        Log.i("KorokaeV2", report.toString());
        assertTrue(report.toString(), worst <= 1152); // at most one codec frame
    }

    @Test
    public void instrumentalPlaysAlignedInTheRealPlayer() throws Exception {
        File file = new File(dir, "instrumental.m4a");
        KorokaeV2PipelineTest.writeSweepM4a(file, 6 * 44100);
        float[] played = play(file);
        int late = Sweep.lateness(played, played.length / 2, 44100, 3 * 44100);
        Log.i("KorokaeV2", "instrumental in ExoPlayer late=" + late);
        assertEquals(0, late);
    }

    @Test
    public void swapKeepsItemAndPositionAndSendsNoTransition() throws Exception {
        Uri original = Uri.fromFile(asset("sweep.flac"));
        File instrumental = new File(dir, "instrumental.m4a");
        KorokaeV2PipelineTest.writeSweepM4a(instrumental, 6 * 44100);
        List<String> events = Collections.synchronizedList(new ArrayList<>());
        onMain(() -> {
            player.setMediaItems(Arrays.asList(item("1", original), item("2", original)));
            player.prepare();
            player.play();
        });
        waitFor(() -> player.isPlaying() && player.getCurrentPosition() > 1000);
        onMain(() -> player.addListener(new Player.Listener() {
            @Override public void onMediaItemTransition(MediaItem item, int reason) {
                events.add("transition");
            }
            @Override public void onPositionDiscontinuity(@NonNull Player.PositionInfo a,
                    @NonNull Player.PositionInfo b, int reason) {
                events.add("discontinuity " + reason);
            }
            @Override public void onTimelineChanged(@NonNull androidx.media3.common.Timeline t, int reason) {
                if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) events.add("playlist");
            }
        }));
        for (boolean on : new boolean[]{true, false}) {
            long[] before = new long[1];
            long start = SystemClock.elapsedRealtime();
            onMain(() -> {
                before[0] = player.getCurrentPosition();
                source.set(original, on ? Uri.fromFile(instrumental) : null);
                player.stop();
                player.prepare();
            });
            waitFor(() -> player.isPlaying());
            long gap = SystemClock.elapsedRealtime() - start;
            long[] after = new long[1];
            String[] mime = new String[1];
            onMain(() -> {
                after[0] = player.getCurrentPosition();
                mime[0] = player.getAudioFormat() == null ? null : player.getAudioFormat().sampleMimeType;
                assertEquals("1", player.getCurrentMediaItem().mediaId);
            });
            Log.i("KorokaeV2", "swap on=" + on + " gapMs=" + gap + " before=" + before[0]
                    + " after=" + after[0] + " format=" + mime[0] + " events=" + events);
            assertEquals(on ? "audio/mp4a-latm" : "audio/flac", mime[0]);
            assertTrue("moved " + (after[0] - before[0]), Math.abs(after[0] - before[0]) <= gap + 50);
            SystemClock.sleep(500);
        }
        assertTrue(events.toString(), events.isEmpty());
    }

    private static MediaItem item(String id, Uri uri) {
        return new MediaItem.Builder().setMediaId(id).setUri(uri).build();
    }

    private File asset(String name) throws Exception {
        File file = new File(dir, name);
        try (InputStream in = InstrumentationRegistry.getInstrumentation().getContext().getAssets()
                .open("korokae/" + name); FileOutputStream out = new FileOutputStream(file)) {
            byte[] buffer = new byte[1 << 16];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
        }
        return file;
    }

    /** Plays a file to its end and returns the 16-bit stereo audio the player put out. */
    private float[] play(File file) throws Exception {
        synchronized (heard) { heard.reset(); }
        onMain(() -> {
            player.setMediaItem(item("1", Uri.fromFile(file)));
            player.prepare();
            player.play();
        });
        waitFor(() -> player.getPlaybackState() == Player.STATE_ENDED);
        ByteBuffer raw;
        synchronized (heard) {
            raw = ByteBuffer.wrap(heard.toByteArray()).order(ByteOrder.nativeOrder());
        }
        float[] out = new float[raw.remaining() / 2];
        for (int i = 0; i < out.length; i++) out[i] = raw.getShort() / 32768f;
        return out;
    }

    private interface Check { boolean ok(); }

    private void waitFor(Check check) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + 20_000;
        boolean[] ok = new boolean[1];
        while (true) {
            onMain(() -> {
                if (player.getPlayerError() != null) throw new AssertionError(player.getPlayerError());
                ok[0] = check.ok();
            });
            if (ok[0]) return;
            if (SystemClock.elapsedRealtime() > deadline) throw new AssertionError("timed out");
            SystemClock.sleep(5);
        }
    }

    private static void onMain(Runnable task) throws Exception {
        AtomicReference<Throwable> error = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            try { task.run(); } catch (Throwable t) { error.set(t); } finally { done.countDown(); }
        });
        assertTrue(done.await(20, TimeUnit.SECONDS));
        if (error.get() != null) throw new AssertionError(error.get());
    }
}
