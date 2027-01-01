package com.psthetech.swara.korokae.v2;

import com.psthetech.swara.vibe.dsp.Fft;

import java.util.Arrays;

/**
 * STFT / iSTFT for Korokae v2. Mirrors {@code ml/korokae_v2/korokae_v2/dsp.py} exactly:
 * sqrt-periodic-Hann analysis and synthesis windows, N_FFT 2048, hop 512, PAD = 1536 zeros on
 * the left, right padding so frames tile exactly, overlap-add divided by 2.0.
 *
 * <p>Spectra are laid out {@code [bin * frames + t]} with {@link #BINS} bins.
 */
public final class Stft {

    public static final int N_FFT = 2048;
    public static final int HOP = 512;
    public static final int BINS = N_FFT / 2 + 1;
    public static final int PAD = N_FFT - HOP;
    private static final double OLA_GAIN = 2.0;

    private static final double[] WINDOW = new double[N_FFT];

    static {
        for (int n = 0; n < N_FFT; n++) {
            WINDOW[n] = Math.sqrt(0.5 - 0.5 * Math.cos(2 * Math.PI * n / N_FFT));
        }
    }

    private Stft() {
    }

    /** Number of STFT frames for a signal of {@code length} samples. */
    public static int frameCount(int length) {
        int need = length + 2 * PAD;
        return (need - N_FFT + HOP - 1) / HOP + 1;
    }

    /** Scratch buffers for one thread, so a whole song needs no per-window allocation. */
    static final class Workspace {
        final double[] re = new double[N_FFT];
        final double[] im = new double[N_FFT];
        double[] acc = new double[0];
    }

    /** Samples {@code [0, length)} of {@code mono} -> {@code outRe/outIm[BINS * frameCount]}. */
    public static void forward(float[] mono, int length, float[] outRe, float[] outIm) {
        forward(mono, length, outRe, 0, outIm, 0, new Workspace());
    }

    static void forward(float[] mono, int length, float[] outRe, int reOffset, float[] outIm,
                        int imOffset, Workspace ws) {
        int frames = frameCount(length);
        double[] re = ws.re;
        double[] im = ws.im;
        for (int t = 0; t < frames; t++) {
            int origin = t * HOP - PAD; // index into mono of frame sample 0
            for (int n = 0; n < N_FFT; n++) {
                int i = origin + n;
                re[n] = (i >= 0 && i < length) ? mono[i] * WINDOW[n] : 0.0;
                im[n] = 0.0;
            }
            Fft.transform(re, im);
            for (int b = 0; b < BINS; b++) {
                outRe[reOffset + b * frames + t] = (float) re[b];
                outIm[imOffset + b * frames + t] = (float) im[b];
            }
        }
    }

    /** Inverse of {@link #forward}: writes {@code length} samples to {@code outMono}. */
    public static void inverse(float[] specRe, float[] specIm, int frames, int length, float[] outMono) {
        inverse(specRe, 0, specIm, 0, frames, length, outMono, new Workspace());
    }

    static void inverse(float[] specRe, int reOffset, float[] specIm, int imOffset, int frames,
                        int length, float[] outMono, Workspace ws) {
        int padded = (frames - 1) * HOP + N_FFT;
        if (ws.acc.length != padded) ws.acc = new double[padded];
        double[] acc = ws.acc;
        Arrays.fill(acc, 0.0);
        double[] re = ws.re;
        double[] im = ws.im;
        for (int t = 0; t < frames; t++) {
            // Conjugate of the Hermitian-extended spectrum; forward FFT; conjugate; / N.
            for (int b = 0; b < BINS; b++) {
                re[b] = specRe[reOffset + b * frames + t];
                im[b] = -specIm[imOffset + b * frames + t];
            }
            for (int b = BINS; b < N_FFT; b++) {
                int m = N_FFT - b;
                re[b] = specRe[reOffset + m * frames + t];
                im[b] = specIm[imOffset + m * frames + t];
            }
            Fft.transform(re, im);
            int origin = t * HOP;
            for (int n = 0; n < N_FFT; n++) {
                acc[origin + n] += (re[n] / N_FFT) * WINDOW[n];
            }
        }
        for (int i = 0; i < length; i++) {
            outMono[i] = (float) (acc[PAD + i] / OLA_GAIN);
        }
    }
}
