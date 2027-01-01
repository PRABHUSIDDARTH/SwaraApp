package com.psthetech.swara.korokae.v2;

import android.content.Context;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.SystemClock;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** Decodes a whole song to 44.1 kHz stereo floats, holding only the block being read. */
final class SongDecoder implements KorokaeV2Engine.Source, AutoCloseable {

    private static final long TIMEOUT_US = 10_000;
    private static final long STALL_LIMIT_MS = 15_000;
    private static final long MAX_LEAD_IN_US = 10_000_000;

    private final BooleanSupplier cancelled;
    private final MediaExtractor extractor = new MediaExtractor();
    private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
    private MediaCodec codec;
    private long durationUs;
    private long leadInUs;

    private int rate;
    private int channels;
    private int encoding = AudioFormat.ENCODING_PCM_16BIT;
    private StereoResampler resampler;
    private int resamplerRate;
    private float[] scratch = new float[0];
    private float[] stereo = new float[0];
    private boolean inputDone;
    private boolean outputDone;

    SongDecoder(Context context, Uri uri, BooleanSupplier cancelled) throws KorokaeException {
        this.cancelled = cancelled;
        try {
            extractor.setDataSource(context, uri, null);
            MediaFormat format = selectAudioTrack();
            durationUs = format.containsKey(MediaFormat.KEY_DURATION)
                    ? format.getLong(MediaFormat.KEY_DURATION) : 0;
            // A track that starts late plays late too, so the gap is kept as silence.
            leadInUs = Math.max(0, extractor.getSampleTime());
            // The extractor's format carries the encoder delay and padding, which the platform
            // decoder trims just as the player does for the original.
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            codec.configure(format, null, null, 0);
            codec.start();
            rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
        } catch (KorokaeException e) {
            close();
            throw e;
        } catch (java.io.FileNotFoundException | SecurityException e) {
            close();
            throw new KorokaeException(KorokaeFailure.SOURCE_MISSING, "cannot open song", e);
        } catch (IOException | RuntimeException e) {
            close();
            throw new KorokaeException(KorokaeFailure.UNSUPPORTED_FORMAT, "cannot decode song", e);
        }
    }

    private MediaFormat selectAudioTrack() throws KorokaeException {
        for (int i = 0; i < extractor.getTrackCount(); i++) {
            MediaFormat f = extractor.getTrackFormat(i);
            String mime = f.getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith("audio/")) {
                extractor.selectTrack(i);
                return f;
            }
        }
        throw new KorokaeException(KorokaeFailure.UNSUPPORTED_FORMAT, "no audio track");
    }

    /** The container's duration, or 0 when it does not say. */
    long durationUs() {
        return durationUs;
    }

    @Override
    public int read(float[] dst, int maxFrames) throws Exception {
        long lastProgress = SystemClock.elapsedRealtime();
        while (true) {
            int n = resampler == null ? 0 : resampler.read(dst, maxFrames);
            if (n > 0 || outputDone) return n;
            if (cancelled.getAsBoolean()) throw new CancellationException("Korokae cancelled");
            boolean moved;
            try {
                moved = pump();
            } catch (IllegalStateException e) { // includes MediaCodec.CodecException
                throw new KorokaeException(KorokaeFailure.UNSUPPORTED_FORMAT, "decoder failed", e);
            }
            long now = SystemClock.elapsedRealtime();
            if (moved) {
                lastProgress = now;
            } else if (now - lastProgress > STALL_LIMIT_MS) {
                throw new KorokaeException(KorokaeFailure.UNSUPPORTED_FORMAT, "decoder stalled");
            }
        }
    }

    private boolean pump() throws KorokaeException {
        boolean fed = false;
        while (!inputDone) {
            int in = codec.dequeueInputBuffer(0);
            if (in < 0) break;
            ByteBuffer buffer = codec.getInputBuffer(in);
            int size = extractor.readSampleData(buffer, 0);
            if (size < 0) {
                codec.queueInputBuffer(in, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                inputDone = true;
            } else {
                codec.queueInputBuffer(in, 0, size, extractor.getSampleTime(), 0);
                extractor.advance();
            }
            fed = true;
        }
        int out = codec.dequeueOutputBuffer(info, fed ? 0 : TIMEOUT_US);
        if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
            // HE-AAC reports its real rate and channel count only here.
            MediaFormat f = codec.getOutputFormat();
            rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            encoding = f.containsKey("pcm-encoding")
                    ? f.getInteger("pcm-encoding") : AudioFormat.ENCODING_PCM_16BIT;
            return true;
        }
        if (out < 0) return fed;
        ByteBuffer buffer = codec.getOutputBuffer(out);
        if (buffer != null && info.size > 0) {
            buffer.position(info.offset);
            buffer.limit(info.offset + info.size);
            accept(buffer.slice().order(ByteOrder.nativeOrder()));
        }
        codec.releaseOutputBuffer(out, false);
        if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
            outputDone = true;
            if (resampler != null) resampler.finish();
        }
        return true;
    }

    private void accept(ByteBuffer pcm) throws KorokaeException {
        int bytes = PcmStereo.bytesPerSample(encoding);
        if (bytes == 0 || channels < 1 || rate < 1) {
            throw new KorokaeException(KorokaeFailure.UNSUPPORTED_FORMAT,
                    "PCM encoding " + encoding + ", " + channels + " channels, " + rate + " Hz");
        }
        if (resampler == null) {
            resampler = new StereoResampler(rate, KorokaeV2Engine.SAMPLE_RATE);
            resamplerRate = rate;
            if (leadInUs < MAX_LEAD_IN_US) {
                resampler.writeSilence((int) (leadInUs * rate / 1_000_000));
            }
        } else if (rate != resamplerRate) {
            throw new KorokaeException(KorokaeFailure.UNSUPPORTED_FORMAT, "rate changes mid-song");
        }
        int frames = pcm.remaining() / (bytes * channels);
        if (scratch.length < frames * channels) scratch = new float[frames * channels];
        if (stereo.length < frames * 2) stereo = new float[frames * 2];
        PcmStereo.convert(pcm, encoding, channels, frames, scratch, stereo);
        resampler.write(stereo, frames);
    }

    @Override
    public void close() {
        if (codec != null) {
            try { codec.stop(); } catch (RuntimeException ignored) { }
            codec.release();
            codec = null;
        }
        extractor.release();
    }
}
