package com.psthetech.swara.voice.stt;

import java.util.Arrays;

/** Whisper's 16 kHz log-mel front end, including its fixed 30-second padded input. */
final class WhisperFeatures {
    static final int MEL_BINS = 80;
    static final int FRAMES = 3000;
    private static final int WINDOW = 400;
    private static final int HOP = 160;
    private static final int BINS = WINDOW / 2 + 1;
    private static final double[] HANN = new double[WINDOW];
    private static final double[][] REAL = new double[BINS][WINDOW];
    private static final double[][] IMAGINARY = new double[BINS][WINDOW];
    private static final float[][] FILTERS = createFilters();

    static {
        for (int i = 0; i < WINDOW; i++) HANN[i] = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / WINDOW);
        for (int bin = 0; bin < BINS; bin++) {
            for (int i = 0; i < WINDOW; i++) {
                double phase = 2 * Math.PI * bin * i / WINDOW;
                REAL[bin][i] = Math.cos(phase) * HANN[i];
                IMAGINARY[bin][i] = Math.sin(phase) * HANN[i];
            }
        }
    }

    private WhisperFeatures() {}

    static float[] extract(float[] samples) {
        float[] result = new float[MEL_BINS * FRAMES];
        Arrays.fill(result, -10f);
        double[] signal = new double[WINDOW];
        double[] power = new double[BINS];
        int nonSilentFrames = Math.min(FRAMES, (samples.length + WINDOW / 2 + HOP - 1) / HOP);
        float maximum = -10f;
        for (int frame = 0; frame < nonSilentFrames; frame++) {
            for (int i = 0; i < WINDOW; i++) {
                int index = Math.abs(frame * HOP - WINDOW / 2 + i);
                signal[i] = index < samples.length ? samples[index] : 0;
            }
            for (int bin = 0; bin < BINS; bin++) {
                double real = 0;
                double imaginary = 0;
                double[] cos = REAL[bin];
                double[] sin = IMAGINARY[bin];
                for (int i = 0; i < WINDOW; i++) {
                    real += signal[i] * cos[i];
                    imaginary += signal[i] * sin[i];
                }
                power[bin] = real * real + imaginary * imaginary;
            }
            for (int mel = 0; mel < MEL_BINS; mel++) {
                double energy = 0;
                for (int bin = 0; bin < BINS; bin++) energy += power[bin] * FILTERS[mel][bin];
                float value = (float) Math.log10(Math.max(1e-10, energy));
                result[mel * FRAMES + frame] = value;
                maximum = Math.max(maximum, value);
            }
        }
        for (int i = 0; i < result.length; i++) result[i] = (Math.max(result[i], maximum - 8) + 4) / 4;
        return result;
    }

    private static float[][] createFilters() {
        double logStep = Math.log(6.4) / 27;
        double maxMel = 15 + Math.log(8) / logStep;
        double[] edges = new double[MEL_BINS + 2];
        for (int i = 0; i < edges.length; i++) {
            double mel = maxMel * i / (edges.length - 1);
            edges[i] = mel < 15 ? mel * 200 / 3 : 1000 * Math.exp(logStep * (mel - 15));
        }
        float[][] filters = new float[MEL_BINS][BINS];
        for (int mel = 0; mel < MEL_BINS; mel++) {
            double left = edges[mel];
            double center = edges[mel + 1];
            double right = edges[mel + 2];
            for (int bin = 0; bin < BINS; bin++) {
                double hz = bin * 40.0;
                double slope = Math.min((hz - left) / (center - left), (right - hz) / (right - center));
                filters[mel][bin] = (float) (Math.max(0, slope) * 2 / (right - left));
            }
        }
        return filters;
    }
}
