package com.psthetech.swara.korokae.v2;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;

public class StereoResamplerTest {

    private static float[] convert(float[] in, int inRate, int outRate, int blockFrames) {
        StereoResampler r = new StereoResampler(inRate, outRate);
        float[] out = new float[0];
        float[] block = new float[2 * 1000];
        int frames = in.length / 2;
        for (int at = 0; at <= frames; at += blockFrames) {
            int n = Math.min(blockFrames, frames - at);
            r.write(Arrays.copyOfRange(in, 2 * at, 2 * (at + n)), n);
            if (at + blockFrames > frames) r.finish();
            for (int got; (got = r.read(block, 1000)) > 0; ) {
                int old = out.length;
                out = Arrays.copyOf(out, old + 2 * got);
                System.arraycopy(block, 0, out, old, 2 * got);
            }
        }
        return out;
    }

    private static float[] sine(double hz, int rate, int frames) {
        float[] x = new float[2 * frames];
        for (int i = 0; i < frames; i++) {
            x[2 * i] = (float) (0.5 * Math.sin(2 * Math.PI * hz * i / rate));
            x[2 * i + 1] = -x[2 * i];
        }
        return x;
    }

    /** The output is the same sine sampled at the same instants: right pitch, gain and time. */
    private static void assertSine(double hz, int inRate) {
        int frames = inRate / 4;
        float[] got = convert(sine(hz, inRate, frames), inRate, 44100, 1111);
        int outFrames = (int) Math.ceil(frames * 44100.0 / inRate);
        assertEquals(inRate + " Hz length", outFrames, got.length / 2);
        float[] want = sine(hz, 44100, outFrames);
        for (int i = 2 * 300; i < got.length - 2 * 300; i++) {
            assertEquals(inRate + " Hz at " + i, want[i], got[i], 5e-4f);
        }
    }

    @Test
    public void keepsPitchGainAndTiming() {
        for (int rate : new int[]{8000, 11025, 22050, 32000, 48000, 88200, 96000, 192000}) {
            assertSine(1000, rate);
        }
        assertSine(15000, 48000);
        assertSine(15000, 96000);
    }

    @Test
    public void primeRateUsesSharedPhases() {
        int frames = 44101 / 4;
        float[] got = convert(sine(1000, 44101, frames), 44101, 44100, 500);
        float[] want = sine(1000, 44100, got.length / 2);
        for (int i = 600; i < got.length - 600; i++) assertEquals(want[i], got[i], 1e-3f);
    }

    @Test
    public void removesWhatWouldAlias() {
        float[] got = convert(sine(30000, 96000, 24000), 96000, 44100, 4096);
        float peak = 0;
        for (int i = 600; i < got.length - 600; i++) peak = Math.max(peak, Math.abs(got[i]));
        assertTrue("alias " + peak, peak < 0.5f * 0.001f);
    }

    @Test
    public void blockSizeDoesNotMatter() {
        float[] x = sine(440, 48000, 9000);
        assertArrayEquals(convert(x, 48000, 44100, 9000), convert(x, 48000, 44100, 7), 0f);
    }

    @Test
    public void equalRatesPassThrough() {
        float[] x = sine(440, 44100, 5000);
        assertArrayEquals(x, convert(x, 44100, 44100, 333), 0f);
    }
}
