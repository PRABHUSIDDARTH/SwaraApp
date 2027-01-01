package com.psthetech.swara.korokae.v2;

import android.content.Context;
import android.net.Uri;
import android.os.Process;
import android.system.ErrnoException;
import android.system.OsConstants;

import ai.onnxruntime.OrtException;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ThreadFactory;
import java.util.function.BooleanSupplier;

/** One song, start to finish: decode, separate, encode. Blocking; memory use is constant. */
final class SongSeparator {

    /** Longer files are mixes and recordings that would outlast WorkManager's ten minutes. */
    static final long MAX_DURATION_MS = 20 * 60_000L;
    private static final long STORAGE_MARGIN = 100L << 20;

    private SongSeparator() {
    }

    /**
     * Writes the instrumental of {@code song} to {@code target}.
     *
     * @param durationMs the library's duration, or 0 when unknown
     */
    static void separate(Context context, Uri song, long durationMs, File model, File target,
                         KorokaeV2Engine.ProgressListener progress, BooleanSupplier cancelled)
            throws KorokaeException {
        File dir = target.getParentFile();
        try (SongDecoder decoder = new SongDecoder(context, song, cancelled)) {
            long ms = decoder.durationUs() > 0 ? decoder.durationUs() / 1000 : durationMs;
            if (ms > MAX_DURATION_MS) throw new KorokaeException(KorokaeFailure.TOO_LONG, ms + " ms");
            if (dir.getUsableSpace() < ms * AacEncoder.BIT_RATE / 8000 + STORAGE_MARGIN) {
                throw new KorokaeException(KorokaeFailure.LOW_STORAGE, "not enough free space");
            }
            int threads = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() - 1));
            ThreadFactory helpers = helperThreads();
            // Decoding and encoding overlap the network, which would otherwise wait for both.
            try (ReadAhead source = new ReadAhead(decoder, KorokaeV2Engine.STEP, helpers);
                 OnnxMaskModel network = OnnxMaskModel.open(model, threads);
                 InstrumentalWriter writer = new InstrumentalWriter(target);
                 WriteBehind sink = new WriteBehind(writer, helpers)) {
                long expected = ms * KorokaeV2Engine.SAMPLE_RATE / 1000;
                long frames = new KorokaeV2Engine(network)
                        .separate(source, sink, expected, progress, cancelled);
                sink.flush();
                // A decoder that gives up early would otherwise cache a song that stops half way.
                if (frames == 0 || frames < expected / 2) {
                    throw new KorokaeException(KorokaeFailure.UNSUPPORTED_FORMAT,
                            "decoded " + frames + " of about " + expected + " frames");
                }
                writer.finish(frames);
            }
        } catch (CancellationException | KorokaeException e) {
            throw e;
        } catch (OutOfMemoryError e) {
            throw new KorokaeException(KorokaeFailure.LOW_MEMORY, "out of memory", e);
        } catch (OrtException e) {
            throw new KorokaeException(KorokaeFailure.MODEL, "model failed", e);
        } catch (Exception e) {
            boolean full = dir.getUsableSpace() < STORAGE_MARGIN / 10 || isDiskFull(e);
            throw new KorokaeException(full ? KorokaeFailure.LOW_STORAGE : KorokaeFailure.UNKNOWN,
                    "separation failed", e);
        }
    }

    /** Threads at the caller's priority, which a new Java thread does not inherit. */
    private static ThreadFactory helperThreads() {
        int priority = Process.getThreadPriority(Process.myTid());
        return task -> new Thread(() -> {
            Process.setThreadPriority(priority);
            task.run();
        }, "korokae-io");
    }

    private static boolean isDiskFull(Throwable e) {
        for (; e != null; e = e.getCause()) {
            if (e instanceof ErrnoException && ((ErrnoException) e).errno == OsConstants.ENOSPC) {
                return true;
            }
        }
        return false;
    }
}
