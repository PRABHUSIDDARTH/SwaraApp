package com.psthetech.swara.korokae.v2;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;

/** Hands each block to a {@link KorokaeV2Engine.Sink} on another thread, one block at a time. */
final class WriteBehind implements KorokaeV2Engine.Sink, AutoCloseable {

    private final KorokaeV2Engine.Sink sink;
    private final ExecutorService thread;
    private float[] block = new float[0];
    private Future<?> writing;

    WriteBehind(KorokaeV2Engine.Sink sink, ThreadFactory threads) {
        this.sink = sink;
        thread = Executors.newSingleThreadExecutor(threads);
    }

    @Override
    public void write(float[] samples, int frames) throws Exception {
        flush();
        if (block.length < 2 * frames) block = new float[2 * frames];
        System.arraycopy(samples, 0, block, 0, 2 * frames);
        writing = thread.submit(() -> {
            sink.write(block, frames);
            return null;
        });
    }

    /** Waits for the last block and reports any failure to write it. */
    void flush() throws Exception {
        Future<?> last = writing;
        writing = null;
        if (last != null) ReadAhead.await(last);
    }

    @Override
    public void close() {
        ReadAhead.shutDown(thread);
    }
}
