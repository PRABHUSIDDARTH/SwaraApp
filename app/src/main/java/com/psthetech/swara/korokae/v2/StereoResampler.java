package com.psthetech.swara.korokae.v2;

import java.util.Arrays;

/**
 * Streaming windowed-sinc (Kaiser, about 75 dB) sample rate converter for interleaved stereo.
 * Output frame {@code n} is the input at exactly {@code n * inRate / outRate}: the filter delay is
 * compensated, so nothing shifts in time. Equal rates pass through untouched.
 */
final class StereoResampler {

    private static final int HALF_WIDTH = 48;
    private static final double KAISER_BETA = 7.31;
    /** Transition band of that window, in cycles per sample times the number of taps. */
    private static final double TRANSITION = 4.67;
    /** Awkward rate pairs share this many phases; the rounding error is far below audibility. */
    private static final int MAX_PHASES = 2048;

    private final boolean passThrough;
    private final int up;
    private final int down;
    private final int taps;
    private final int half;
    private final int phases;
    private final float[] filter;

    private float[] buffer = new float[0];
    private int head;
    private int tail;
    private int phase;
    private boolean finished;

    StereoResampler(int inRate, int outRate) {
        if (inRate <= 0 || outRate <= 0) throw new IllegalArgumentException("bad sample rate");
        passThrough = inRate == outRate;
        int g = gcd(inRate, outRate);
        up = outRate / g;
        down = inRate / g;
        if (passThrough) {
            half = 0;
            taps = 1;
            phases = 1;
            filter = null;
            return;
        }
        half = (int) Math.ceil(HALF_WIDTH * Math.max(1.0, inRate / (double) outRate));
        taps = 2 * half;
        phases = Math.min(up, MAX_PHASES);
        filter = design(0.5 * Math.min(1.0, outRate / (double) inRate) - TRANSITION / taps / 2);
        // Silence before the first sample centres the filter on it.
        reserve(half - 1);
        tail = half - 1;
    }

    private float[] design(double cutoff) {
        float[] f = new float[phases * taps];
        double norm = bessel(KAISER_BETA);
        for (int p = 0; p < phases; p++) {
            double sum = 0;
            double[] row = new double[taps];
            for (int j = 0; j < taps; j++) {
                double x = j - half + 1 - p / (double) phases;
                double r = x / half;
                double window = bessel(KAISER_BETA * Math.sqrt(Math.max(0, 1 - r * r))) / norm;
                double angle = 2 * Math.PI * cutoff * x;
                row[j] = window * (Math.abs(angle) < 1e-12 ? 1 : Math.sin(angle) / angle);
                sum += row[j];
            }
            for (int j = 0; j < taps; j++) f[p * taps + j] = (float) (row[j] / sum);
        }
        return f;
    }

    void write(float[] interleaved, int frames) {
        if (finished) throw new IllegalStateException("already finished");
        reserve(frames);
        System.arraycopy(interleaved, 0, buffer, 2 * tail, 2 * frames);
        tail += frames;
    }

    void writeSilence(int frames) {
        reserve(frames);
        Arrays.fill(buffer, 2 * tail, 2 * (tail + frames), 0f);
        tail += frames;
    }

    /** No more input: lets the last output frames out. */
    void finish() {
        if (finished) return;
        writeSilence(half);
        finished = true;
    }

    /** Converts what is available, up to {@code maxFrames}; returns the frames written to dst. */
    int read(float[] dst, int maxFrames) {
        if (passThrough) {
            int n = Math.min(maxFrames, tail - head);
            System.arraycopy(buffer, 2 * head, dst, 0, 2 * n);
            head += n;
            return n;
        }
        int n = 0;
        while (n < maxFrames && tail - head >= taps) {
            int p = phases == up ? phase
                    : Math.min(phases - 1, (int) ((long) phase * phases / up));
            int f = p * taps;
            int b = 2 * head;
            float left = 0f;
            float right = 0f;
            for (int j = 0; j < taps; j++, b += 2) {
                float h = filter[f + j];
                left += h * buffer[b];
                right += h * buffer[b + 1];
            }
            dst[2 * n] = left;
            dst[2 * n + 1] = right;
            n++;
            phase += down;
            head += phase / up;
            phase %= up;
        }
        return n;
    }

    private void reserve(int frames) {
        if (2 * (tail + frames) <= buffer.length) return;
        int kept = Math.max(0, tail - head);
        // head may already point past tail when downsampling; keep that offset.
        int skip = Math.max(0, head - tail);
        float[] target = 2 * (kept + skip + frames) <= buffer.length / 2
                ? buffer : new float[Math.max(4096, 4 * (kept + skip + frames))];
        System.arraycopy(buffer, 2 * Math.min(head, tail), target, 0, 2 * kept);
        buffer = target;
        head = skip;
        tail = kept;
    }

    private static double bessel(double x) {
        double sum = 1;
        double term = 1;
        for (int k = 1; k < 40; k++) {
            term *= (x / (2 * k)) * (x / (2 * k));
            sum += term;
        }
        return sum;
    }

    private static int gcd(int a, int b) {
        return b == 0 ? a : gcd(b, a % b);
    }
}
