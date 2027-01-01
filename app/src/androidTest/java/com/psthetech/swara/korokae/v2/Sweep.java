package com.psthetech.swara.korokae.v2;

/** The generated test signal: a sweep that repeats every 1.7 s, defined at any sample rate. */
public final class Sweep {

    private Sweep() {}

    public static float left(double seconds) {
        double t = seconds % 1.7;
        return (float) (0.4 * Math.sin(2 * Math.PI * (200 * t + 2400 / 1.7 * t * t)));
    }

    /**
     * Samples by which the left channel of {@code heard} is late against the sweep around frame
     * {@code at} (negative: early). Fails when the sweep is not there.
     */
    public static int lateness(float[] heard, int frames, int rate, int at) {
        int length = 8192;
        int reach = 4500;
        float[] want = new float[length];
        double wantEnergy = 0;
        for (int i = 0; i < length; i++) {
            want[i] = left((at + i) / (double) rate);
            wantEnergy += want[i] * want[i];
        }
        double best = 0;
        int lateness = 0;
        for (int lag = -reach; lag <= reach; lag++) {
            if (at + lag < 0 || at + lag + length > frames) continue;
            double dot = 0;
            double energy = 1e-9;
            for (int i = 0; i < length; i++) {
                float y = heard[2 * (at + lag + i)];
                dot += want[i] * y;
                energy += y * y;
            }
            double score = Math.abs(dot) / Math.sqrt(energy * wantEnergy);
            if (score > best) {
                best = score;
                lateness = lag;
            }
        }
        if (best < 0.5) throw new AssertionError("sweep not found near frame " + at + ": " + best);
        return lateness;
    }
}
