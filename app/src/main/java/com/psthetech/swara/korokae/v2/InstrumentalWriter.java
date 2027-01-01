package com.psthetech.swara.korokae.v2;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/** Writes the instrumental to an M4A whose playback time matches the song; see {@link AacAlignment}. */
final class InstrumentalWriter implements KorokaeV2Engine.Sink, AutoCloseable {

    private static final String TAG = "KorokaeV2";
    private static volatile int measuredDelay = -1;

    private final File file;
    private final AacAlignment alignment;
    private final AacEncoder encoder;
    private MediaMuxer muxer;
    private int track = -1;
    private long units;
    private long unitLimit = Long.MAX_VALUE;

    InstrumentalWriter(File file) throws IOException {
        this.file = file;
        alignment = new AacAlignment(codecDelay());
        muxer = new MediaMuxer(file.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        try {
            encoder = new AacEncoder(new AacEncoder.Output() {
                @Override
                public void onFormat(MediaFormat format) {
                    if (track >= 0) return;
                    track = muxer.addTrack(plainFormat(format));
                    muxer.start();
                }

                @Override
                public void onUnit(ByteBuffer unit) throws IOException {
                    writeUnit(unit);
                }
            });
        } catch (IOException | RuntimeException e) {
            releaseMuxer();
            throw e;
        }
    }

    @Override
    public void write(float[] samples, int frames) throws IOException {
        encoder.write(samples, alignment.skip(frames), frames);
    }

    /** Completes a playable file of {@code frames} frames, synced to storage. */
    void finish(long frames) throws IOException {
        unitLimit = AacAlignment.unitsFor(frames);
        long padding = alignment.padding(frames);
        while (padding > 0) {
            int n = (int) Math.min(padding, 8192);
            encoder.write(null, 0, n);
            padding -= n;
        }
        encoder.finish();
        if (units < unitLimit) {
            throw new IOException("AAC encoder gave " + units + " of " + unitLimit + " units");
        }
        try {
            muxer.stop();
        } catch (IllegalStateException e) {
            throw new IOException("cannot complete M4A", e);
        } finally {
            releaseMuxer();
        }
        // Without this a power cut after the rename could leave a complete-looking empty file.
        try (RandomAccessFile f = new RandomAccessFile(file, "rw")) {
            f.getFD().sync();
        }
    }

    private void writeUnit(ByteBuffer unit) throws IOException {
        if (units >= unitLimit) return;
        if (track < 0) throw new IOException("AAC encoder gave no format");
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        info.set(unit.position(), unit.remaining(), AacEncoder.timeUs(units * AacAlignment.UNIT),
                MediaCodec.BUFFER_FLAG_KEY_FRAME);
        try {
            muxer.writeSampleData(track, unit, info);
        } catch (IllegalStateException e) {
            throw new IOException("cannot write M4A", e);
        }
        units++;
    }

    /** The encoder's format without delay or padding keys, so no muxer writes gapless metadata. */
    private static MediaFormat plainFormat(MediaFormat from) {
        MediaFormat f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC,
                KorokaeV2Engine.SAMPLE_RATE, 2);
        f.setInteger(MediaFormat.KEY_BIT_RATE, AacEncoder.BIT_RATE);
        f.setByteBuffer("csd-0", from.getByteBuffer("csd-0"));
        return f;
    }

    private void releaseMuxer() {
        if (muxer == null) return;
        try { muxer.release(); } catch (RuntimeException ignored) { }
        muxer = null;
    }

    @Override
    public void close() {
        encoder.close();
        releaseMuxer();
    }

    /** This phone's encoder plus decoder delay in samples, measured once per process. */
    static int codecDelay() {
        int delay = measuredDelay;
        if (delay >= 0) return delay;
        try {
            delay = measureDelay();
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "AAC delay probe failed", e);
        }
        if (delay < 0) delay = AacAlignment.DEFAULT_DELAY;
        Log.i(TAG, "AAC codec delay " + delay + " samples");
        measuredDelay = delay;
        return delay;
    }

    private static int measureDelay() throws IOException {
        float[] probe = AacAlignment.probeSignal();
        float[] stereo = new float[2 * probe.length];
        for (int i = 0; i < probe.length; i++) stereo[2 * i] = stereo[2 * i + 1] = probe[i];
        List<byte[]> encoded = new ArrayList<>();
        MediaFormat[] format = new MediaFormat[1];
        try (AacEncoder encoder = new AacEncoder(new AacEncoder.Output() {
            @Override
            public void onFormat(MediaFormat f) {
                format[0] = plainFormat(f);
            }

            @Override
            public void onUnit(ByteBuffer unit) {
                byte[] bytes = new byte[unit.remaining()];
                unit.get(bytes);
                encoded.add(bytes);
            }
        })) {
            encoder.write(stereo, 0, probe.length);
            encoder.write(null, 0, 8 * AacAlignment.UNIT);
            encoder.finish();
        }
        if (format[0] == null) return -1;
        float[] decoded = decode(format[0], encoded);
        return AacAlignment.findDelay(probe, decoded, decoded.length);
    }

    /** Decodes raw units with the decoder the player uses; returns the left channel. */
    private static float[] decode(MediaFormat format, List<byte[]> units) throws IOException {
        ByteArrayOutputStream left = new ByteArrayOutputStream();
        MediaCodec codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
        try {
            codec.configure(format, null, null, 0);
            codec.start();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int next = 0;
            int channels = 2;
            boolean done = false;
            for (int idle = 0; !done && idle < 200; idle++) {
                int in = next <= units.size() ? codec.dequeueInputBuffer(0) : -1;
                if (in >= 0) {
                    boolean end = next == units.size();
                    if (!end) codec.getInputBuffer(in).put(units.get(next));
                    codec.queueInputBuffer(in, 0, end ? 0 : units.get(next).length,
                            AacEncoder.timeUs((long) next * AacAlignment.UNIT),
                            end ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
                    next++;
                    idle = 0;
                }
                int out = codec.dequeueOutputBuffer(info, in >= 0 ? 0 : 10_000);
                if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    channels = codec.getOutputFormat().getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                }
                if (out < 0) continue;
                idle = 0;
                ByteBuffer pcm = codec.getOutputBuffer(out);
                for (int i = 0; i + 2 * channels <= info.size; i += 2 * channels) {
                    left.write(pcm.get(info.offset + i));
                    left.write(pcm.get(info.offset + i + 1));
                }
                codec.releaseOutputBuffer(out, false);
                done = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
            }
        } finally {
            codec.release();
        }
        ByteBuffer raw = ByteBuffer.wrap(left.toByteArray()).order(ByteOrder.nativeOrder());
        float[] samples = new float[raw.remaining() / 2];
        for (int i = 0; i < samples.length; i++) samples[i] = raw.getShort() / 32768f;
        return samples;
    }
}
