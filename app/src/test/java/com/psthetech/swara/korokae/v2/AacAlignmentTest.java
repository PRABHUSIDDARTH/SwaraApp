package com.psthetech.swara.korokae.v2;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

public class AacAlignmentTest {

    /** Runs a song through a lossless codec that only delays, as {@link InstrumentalWriter} does. */
    private static int[] play(int delay, int songFrames, int blockFrames) {
        AacAlignment a = new AacAlignment(delay);
        int[] fed = new int[songFrames + 4 * delay + 8192];
        int n = 0;
        for (int at = 0; at < songFrames; at += blockFrames) {
            int block = Math.min(blockFrames, songFrames - at);
            for (int i = a.skip(block); i < block; i++) fed[n++] = at + i + 1;
        }
        n += (int) a.padding(songFrames);
        long units = AacAlignment.unitsFor(songFrames);
        assertTrue("encoder was fed enough", n / AacAlignment.UNIT >= units);
        int[] heard = new int[(int) units * AacAlignment.UNIT];
        for (int i = delay; i < heard.length; i++) heard[i] = fed[i - delay];
        return heard;
    }

    @Test
    public void everyFrameAfterTheDelayPlaysAtItsOwnTime() {
        for (int delay : new int[]{0, 1600, 2048, 2112}) {
            for (int block : new int[]{100, 5000}) {
                int[] heard = play(delay, 20_001, block);
                assertTrue(heard.length - 20_001 < AacAlignment.UNIT);
                for (int i = delay; i < 20_001; i++) assertEquals(i + 1, heard[i]);
            }
        }
    }

    @Test
    public void songShorterThanTheDelay() {
        assertEquals(1024, play(2048, 500, 100).length);
    }

    @Test
    public void probeFindsTheDelayThroughNoiseAndGain() {
        float[] probe = AacAlignment.probeSignal();
        float[] decoded = new float[probe.length + 8000];
        Random r = new Random(3);
        for (int i = 0; i < decoded.length; i++) decoded[i] = (float) (r.nextGaussian() * 0.01);
        for (int i = 0; i < probe.length; i++) decoded[2112 + i] += 0.8f * probe[i];
        assertEquals(2112, AacAlignment.findDelay(probe, decoded, decoded.length));
    }

    @Test
    public void probeRejectsOtherAudio() {
        float[] decoded = new float[16_000];
        Random r = new Random(4);
        for (int i = 0; i < decoded.length; i++) decoded[i] = (float) r.nextGaussian();
        assertEquals(-1, AacAlignment.findDelay(AacAlignment.probeSignal(), decoded, decoded.length));
        assertEquals(-1, AacAlignment.findDelay(AacAlignment.probeSignal(), new float[16_000], 16_000));
    }
}
