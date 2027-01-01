package com.psthetech.swara.korokae.v2;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.os.SystemClock;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** AAC-LC 256 kbps, 44.1 kHz stereo. Hands out raw access units of 1024 frames each. */
final class AacEncoder implements AutoCloseable {

    interface Output {
        void onFormat(MediaFormat format) throws IOException;

        void onUnit(ByteBuffer unit) throws IOException;
    }

    static final int BIT_RATE = 256_000;
    private static final int RATE = KorokaeV2Engine.SAMPLE_RATE;
    private static final long TIMEOUT_US = 10_000;
    private static final long INPUT_WAIT_US = 2_000;
    private static final long STALL_LIMIT_MS = 15_000;

    private final Output output;
    private final MediaCodec codec;
    private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
    private short[] pcm = new short[0];
    private long framesFed;
    private boolean ended;

    AacEncoder(Output output) throws IOException {
        this.output = output;
        codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
        try {
            MediaFormat f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 2);
            f.setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE);
            f.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();
        } catch (RuntimeException e) {
            codec.release();
            throw e;
        }
    }

    /** Encodes frames {@code [from, to)} of {@code samples}; null samples mean silence. */
    void write(float[] samples, int from, int to) throws IOException {
        while (from < to) {
            int index = awaitInput();
            ByteBuffer in = codec.getInputBuffer(index);
            in.clear();
            in.order(ByteOrder.nativeOrder());
            int n = Math.min(to - from, in.remaining() / 4);
            if (samples == null) {
                for (int i = 0; i < n; i++) in.putInt(0);
            } else {
                if (pcm.length < 2 * n) pcm = new short[2 * n];
                for (int i = 0; i < 2 * n; i++) pcm[i] = toPcm16(samples[2 * from + i]);
                in.asShortBuffer().put(pcm, 0, 2 * n);
            }
            codec.queueInputBuffer(index, 0, n * 4, timeUs(framesFed), 0);
            framesFed += n;
            from += n;
            drain(0);
        }
    }

    /** Flushes the encoder; every remaining unit reaches the output before this returns. */
    void finish() throws IOException {
        codec.queueInputBuffer(awaitInput(), 0, 0, timeUs(framesFed),
                MediaCodec.BUFFER_FLAG_END_OF_STREAM);
        long deadline = SystemClock.elapsedRealtime() + STALL_LIMIT_MS;
        while (!ended) {
            if (drain(TIMEOUT_US)) {
                deadline = SystemClock.elapsedRealtime() + STALL_LIMIT_MS;
            } else if (SystemClock.elapsedRealtime() > deadline) {
                throw new IOException("AAC encoder did not finish");
            }
        }
    }

    private int awaitInput() throws IOException {
        long deadline = SystemClock.elapsedRealtime() + STALL_LIMIT_MS;
        while (true) {
            // Waits on the input side: output is often not due until more input is in.
            int index = codec.dequeueInputBuffer(INPUT_WAIT_US);
            if (index >= 0) return index;
            if (!drain(0) && SystemClock.elapsedRealtime() > deadline) {
                throw new IOException("AAC encoder stalled");
            }
        }
    }

    private boolean drain(long timeoutUs) throws IOException {
        boolean moved = false;
        while (!ended) {
            int index = codec.dequeueOutputBuffer(info, moved ? 0 : timeoutUs);
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                output.onFormat(codec.getOutputFormat());
            } else if (index >= 0) {
                boolean config = (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0;
                if (info.size > 0 && !config) {
                    ByteBuffer unit = codec.getOutputBuffer(index);
                    unit.position(info.offset);
                    unit.limit(info.offset + info.size);
                    output.onUnit(unit);
                }
                codec.releaseOutputBuffer(index, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) ended = true;
            } else {
                return moved;
            }
            moved = true;
        }
        return moved;
    }

    static short toPcm16(float v) {
        return (short) Math.round(Math.max(-1f, Math.min(32767f / 32768f, v)) * 32768f);
    }

    static long timeUs(long frames) {
        return frames * 1_000_000L / RATE;
    }

    @Override
    public void close() {
        try { codec.stop(); } catch (RuntimeException ignored) { }
        codec.release();
    }
}
