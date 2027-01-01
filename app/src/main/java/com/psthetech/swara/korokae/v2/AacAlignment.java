package com.psthetech.swara.korokae.v2;

/**
 * Keeps an AAC file sample-aligned with its source without gapless metadata.
 *
 * <p>An AAC encoder and decoder together delay audio by a fixed number of samples. Gapless tags
 * that undo this are written and honoured differently across Android versions, so none are used:
 * the encoder is simply fed from {@code delay} frames into the song, and the codec delay moves
 * every later sample back to its own time. The cost is the first few hundredths of a second,
 * which play as the encoder's fade-in from silence.
 */
final class AacAlignment {

    static final int UNIT = 1024;
    /** What Android's software AAC-LC encoder and decoder measure; used if the probe fails. */
    static final int DEFAULT_DELAY = 2048;
    private static final int MAX_DELAY = 8192;
    private static final int PROBE_FRAMES = 8192;
    private static final double MIN_CORRELATION = 0.8;

    private final int delay;
    private long toSkip;
    private long fed;

    AacAlignment(int delay) {
        this.delay = delay;
        this.toSkip = delay;
    }

    /** Of the next {@code frames} song frames, how many leading ones the encoder must not get. */
    int skip(int frames) {
        int n = (int) Math.min(toSkip, frames);
        toSkip -= n;
        fed += frames - n;
        return n;
    }

    /** AAC units that cover {@code frames} of playback; any the encoder adds are dropped. */
    static long unitsFor(long frames) {
        return (frames + UNIT - 1) / UNIT;
    }

    /** Silence to feed after the song so that all of {@code frames} comes back out. */
    long padding(long frames) {
        return unitsFor(frames) * UNIT + delay - fed;
    }

    /** A chirp with one sharp autocorrelation peak, at the start of a longer silence. */
    static float[] probeSignal() {
        float[] x = new float[PROBE_FRAMES];
        for (int i = 0; i < x.length; i++) {
            double t = i / (double) KorokaeV2Engine.SAMPLE_RATE;
            double length = x.length / (double) KorokaeV2Engine.SAMPLE_RATE;
            double phase = 2 * Math.PI * (300 * t + (6000 - 300) * t * t / (2 * length));
            double window = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / (x.length - 1));
            x[i] = (float) (0.5 * window * Math.sin(phase));
        }
        return x;
    }

    /**
     * Finds how many samples late {@code probe} appears in {@code decoded}, or -1 when it is not
     * recognisably there.
     */
    static int findDelay(float[] probe, float[] decoded, int decodedLength) {
        double probeEnergy = 0;
        for (float v : probe) probeEnergy += v * v;
        int best = -1;
        double bestScore = 0;
        for (int lag = 0; lag <= MAX_DELAY && lag + probe.length <= decodedLength; lag++) {
            double dot = 0;
            double energy = 0;
            for (int i = 0; i < probe.length; i++) {
                float y = decoded[lag + i];
                dot += probe[i] * y;
                energy += y * y;
            }
            double score = energy <= 0 ? 0 : dot / Math.sqrt(energy * probeEnergy);
            if (score > bestScore) {
                bestScore = score;
                best = lag;
            }
        }
        return bestScore >= MIN_CORRELATION ? best : -1;
    }
}
