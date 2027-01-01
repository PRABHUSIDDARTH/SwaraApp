package com.psthetech.swara.korokae.v2;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;

/** Fills the next block of a {@link KorokaeV2Engine.Source} while the current one is used. */
final class ReadAhead implements KorokaeV2Engine.Source, AutoCloseable {

    private final KorokaeV2Engine.Source source;
    private final int blockFrames;
    private final ExecutorService thread;
    private float[] current;
    private float[] next;
    private int position;
    private int available;
    private Future<Integer> filling;

    ReadAhead(KorokaeV2Engine.Source source, int blockFrames, ThreadFactory threads) {
        this.source = source;
        this.blockFrames = blockFrames;
        thread = Executors.newSingleThreadExecutor(threads);
        current = new float[2 * blockFrames];
        next = new float[2 * blockFrames];
        fill();
    }

    private void fill() {
        final float[] target = next;
        filling = thread.submit(() -> {
            float[] piece = new float[2 * 4096];
            int frames = 0;
            while (frames < blockFrames) {
                int n = source.read(piece, Math.min(4096, blockFrames - frames));
                if (n <= 0) break;
                System.arraycopy(piece, 0, target, 2 * frames, 2 * n);
                frames += n;
            }
            return frames;
        });
    }

    @Override
    public int read(float[] dst, int maxFrames) throws Exception {
        if (position == available) {
            if (filling == null) return -1;
            available = await(filling);
            filling = null;
            position = 0;
            float[] used = current;
            current = next;
            next = used;
            if (available < blockFrames) {
                if (available == 0) return -1;
            } else {
                fill();
            }
        }
        int n = Math.min(maxFrames, available - position);
        System.arraycopy(current, 2 * position, dst, 0, 2 * n);
        position += n;
        return n;
    }

    /** Waits for the thread to leave the source, which can then be closed safely. */
    @Override
    public void close() {
        shutDown(thread);
    }

    static <T> T await(Future<T> task) throws Exception {
        try {
            return task.get();
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Error) throw (Error) cause;
            throw (Exception) cause;
        }
    }

    static void shutDown(ExecutorService thread) {
        thread.shutdown();
        boolean interrupted = false;
        while (true) {
            try {
                if (thread.awaitTermination(1, java.util.concurrent.TimeUnit.MINUTES)) break;
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
    }
}
