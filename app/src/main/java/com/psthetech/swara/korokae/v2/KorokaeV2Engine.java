package com.psthetech.swara.korokae.v2;

import java.util.Arrays;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/**
 * Separates a whole song into its instrumental with a {@link MaskModel}.
 *
 * <p>Mirrors {@code dsp.separate} in {@code ml/korokae_v2}: 8 s windows with 1 s overlap and
 * linear crossfades; per window STFT -> complex vocal mask M -> instrumental X - M*X -> iSTFT.
 * The two crossfade weights in each overlap sum to exactly 1, so windows are added straight into
 * the output without a separate weight-sum buffer.
 *
 * <p>Audio is pulled from a {@link Source} and pushed to a {@link Sink} one window at a time, so
 * memory does not grow with song length.
 */
public final class KorokaeV2Engine {

    public static final int SAMPLE_RATE = 44100;
    public static final int WINDOW = 8 * SAMPLE_RATE;
    public static final int OVERLAP = SAMPLE_RATE;
    static final int STEP = WINDOW - OVERLAP;
    private static final int READ_FRAMES = 8192;

    /** Receives 0..100 as windows complete. */
    public interface ProgressListener {
        void onProgress(int percent);
    }

    /** Interleaved 44.1 kHz stereo input. */
    public interface Source {
        /** Reads up to {@code maxFrames} frames into {@code dst}; returns 0 or less at the end. */
        int read(float[] dst, int maxFrames) throws Exception;
    }

    /** Interleaved 44.1 kHz stereo output. {@code samples} is reused after the call returns. */
    public interface Sink {
        void write(float[] samples, int frames) throws Exception;
    }

    private final MaskModel model;

    public KorokaeV2Engine(MaskModel model) {
        this.model = model;
    }

    /**
     * @param interleavedStereo {@code frames * 2} samples, L/R interleaved, 44.1 kHz
     * @return the instrumental, interleaved, exactly {@code frames * 2} samples
     * @throws CancellationException when {@code cancelled} is true at a window boundary
     */
    public float[] separate(float[] interleavedStereo, int frames, ProgressListener progress,
                            BooleanSupplier cancelled) throws Exception {
        float[] out = new float[frames * 2];
        int[] read = {0};
        int[] written = {0};
        separate((dst, max) -> {
            int n = Math.min(max, frames - read[0]);
            System.arraycopy(interleavedStereo, 2 * read[0], dst, 0, 2 * n);
            read[0] += n;
            return n;
        }, (samples, n) -> {
            System.arraycopy(samples, 0, out, 2 * written[0], 2 * n);
            written[0] += n;
        }, frames, progress, cancelled);
        return out;
    }

    /**
     * Streams a song of any length. The sink receives exactly as many frames as the source gave.
     *
     * @param expectedFrames the likely length, used only for progress
     * @return the number of frames separated
     * @throws CancellationException when {@code cancelled} is true at a window boundary
     */
    public long separate(Source source, Sink sink, long expectedFrames, ProgressListener progress,
                         BooleanSupplier cancelled) throws Exception {
        int t = Stft.frameCount(WINDOW);
        int plane = Stft.BINS * t;
        long expectedWindows = 1;
        while (expectedWindows * STEP < expectedFrames) expectedWindows++;

        Stft.Workspace ws = new Stft.Workspace();
        float[][] in = new float[2][WINDOW];
        float[] block = new float[2 * READ_FRAMES];
        float[] spec = new float[4 * plane];
        float[] mono = new float[WINDOW];
        float[] out = new float[2 * WINDOW];
        float[] tail = new float[2 * OVERLAP];

        int have = 0;
        boolean ended = false;
        long total = 0;
        for (long k = 0; ; k++) {
            if (cancelled.getAsBoolean()) throw new CancellationException("Korokae cancelled");
            while (have < WINDOW && !ended) {
                int n = source.read(block, Math.min(READ_FRAMES, WINDOW - have));
                if (n <= 0) {
                    ended = true;
                    break;
                }
                for (int i = 0; i < n; i++) {
                    in[0][have + i] = block[2 * i];
                    in[1][have + i] = block[2 * i + 1];
                }
                have += n;
            }
            for (int c = 0; c < 2; c++) {
                Arrays.fill(in[c], have, WINDOW, 0f);
                Stft.forward(in[c], WINDOW, spec, 2 * c * plane, spec, (2 * c + 1) * plane, ws);
            }

            float[] mask = model.run(spec, t);

            // A later window exists only when this one reaches past its own step.
            boolean first = k == 0;
            boolean last = have <= STEP;
            System.arraycopy(tail, 0, out, 0, tail.length);
            Arrays.fill(out, tail.length, out.length, 0f);
            for (int c = 0; c < 2; c++) {
                int re = 2 * c * plane;
                int im = re + plane;
                for (int i = 0; i < plane; i++) {
                    float xr = spec[re + i];
                    float xi = spec[im + i];
                    float mr = mask[re + i];
                    float mi = mask[im + i];
                    float vr = mr * xr - mi * xi;
                    float vi = mr * xi + mi * xr;
                    spec[re + i] = xr - vr;
                    spec[im + i] = xi - vi;
                }
                Stft.inverse(spec, re, spec, im, t, WINDOW, mono, ws);
                for (int i = 0; i < have; i++) {
                    out[2 * i + c] += mono[i] * weight(i, first, last);
                }
            }

            int ready = last ? have : STEP;
            if (ready > 0) sink.write(out, ready);
            total += ready;
            progress.onProgress(last ? 100 : (int) Math.min(99, (k + 1) * 100 / expectedWindows));
            if (last) return total;

            System.arraycopy(out, 2 * STEP, tail, 0, tail.length);
            for (float[] channel : in) System.arraycopy(channel, STEP, channel, 0, OVERLAP);
            have -= STEP;
        }
    }

    /** Crossfade weight of window sample {@code i}: fade-in x fade-out (see dsp._crossfade). */
    static float weight(int i, boolean first, boolean last) {
        double in = first ? 1.0 : Math.min(1.0, (i + 1) / (double) (OVERLAP + 1));
        double out = last ? 1.0 : Math.min(1.0, (WINDOW - i) / (double) (OVERLAP + 1));
        return (float) (in * out);
    }
}
