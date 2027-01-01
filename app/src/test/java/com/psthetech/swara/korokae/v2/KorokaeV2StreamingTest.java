package com.psthetech.swara.korokae.v2;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

public class KorokaeV2StreamingTest {

    /** A mask that varies by bin and frame, so window handling cannot hide behind a constant. */
    private static MaskModel patternedMask() {
        return new MaskModel() {
            @Override public float[] run(float[] spec, int frames) {
                float[] m = new float[spec.length];
                for (int i = 0; i < m.length; i++) m[i] = ((i * 31) % 97) / 97f;
                return m;
            }
            @Override public void close() {}
        };
    }

    private static float[] noise(int frames) {
        Random r = new Random(9);
        float[] x = new float[frames * 2];
        for (int i = 0; i < x.length; i++) x[i] = (float) (r.nextGaussian() * 0.2);
        return x;
    }

    /** The engine as it was before streaming: the whole song in memory. */
    private static float[] reference(MaskModel model, float[] x, int frames) throws Exception {
        float[] out = new float[frames * 2];
        int window = KorokaeV2Engine.WINDOW;
        int step = window - KorokaeV2Engine.OVERLAP;
        int windows = 1;
        while ((long) (windows - 1) * step + step < frames) windows++;
        int t = Stft.frameCount(window);
        int plane = Stft.BINS * t;
        for (int k = 0; k < windows; k++) {
            int start = k * step;
            int n = Math.min(window, frames - start);
            float[][] re = new float[2][plane];
            float[][] im = new float[2][plane];
            float[] spec = new float[4 * plane];
            for (int c = 0; c < 2; c++) {
                float[] in = new float[window];
                for (int i = 0; i < n; i++) in[i] = x[2 * (start + i) + c];
                Stft.forward(in, window, re[c], im[c]);
                System.arraycopy(re[c], 0, spec, 2 * c * plane, plane);
                System.arraycopy(im[c], 0, spec, (2 * c + 1) * plane, plane);
            }
            float[] mask = model.run(spec, t);
            for (int c = 0; c < 2; c++) {
                float[] instRe = new float[plane];
                float[] instIm = new float[plane];
                for (int i = 0; i < plane; i++) {
                    float mr = mask[2 * c * plane + i];
                    float mi = mask[(2 * c + 1) * plane + i];
                    instRe[i] = re[c][i] - (mr * re[c][i] - mi * im[c][i]);
                    instIm[i] = im[c][i] - (mr * im[c][i] + mi * re[c][i]);
                }
                float[] mono = new float[window];
                Stft.inverse(instRe, instIm, t, window, mono);
                for (int i = 0; i < n; i++) {
                    out[2 * (start + i) + c] += mono[i]
                            * KorokaeV2Engine.weight(i, k == 0, k == windows - 1);
                }
            }
        }
        return out;
    }

    @Test
    public void bitIdenticalToWholeSongProcessing() throws Exception {
        int step = KorokaeV2Engine.WINDOW - KorokaeV2Engine.OVERLAP;
        for (int frames : new int[]{step, step + 1, KorokaeV2Engine.WINDOW, 2 * step + 12_345}) {
            float[] x = noise(frames);
            float[] got = new KorokaeV2Engine(patternedMask()).separate(x, frames, p -> {}, () -> false);
            assertArrayEquals("frames " + frames, reference(patternedMask(), x, frames), got, 0f);
        }
    }

    @Test
    public void unevenReadsGiveEveryFrameOnce() throws Exception {
        int frames = KorokaeV2Engine.WINDOW * 2 + 77;
        long[] written = {0};
        int[] left = {frames};
        Random r = new Random(1);
        long total = new KorokaeV2Engine(patternedMask()).separate((dst, max) -> {
            int n = Math.min(left[0], 1 + r.nextInt(max));
            left[0] -= n;
            return n;
        }, (s, n) -> written[0] += n, 0, p -> assertTrue(p >= 0 && p <= 100), () -> false);
        assertEquals(frames, total);
        assertEquals(frames, written[0]);
    }

    @Test
    public void emptySourceWritesNothing() throws Exception {
        long total = new KorokaeV2Engine(patternedMask()).separate((d, m) -> -1,
                (s, n) -> { throw new AssertionError(); }, 0, p -> {}, () -> false);
        assertEquals(0, total);
    }
}
