package com.psthetech.swara.voice.wake;

/**
 * Turns per-hop probabilities into triggers. Must stay identical to WakeGate in
 * ml/wakeword/wakeword/evaluate.py: the threshold in wakeword.json was chosen with those rules.
 */
public final class WakeGate {
    private final double threshold;
    private final int consecutive;
    private final int refractoryHops;
    private int run;
    private int cool;

    public WakeGate(double threshold, int consecutive, int refractoryHops) {
        this.threshold = threshold;
        this.consecutive = consecutive;
        this.refractoryHops = refractoryHops;
    }

    /** True when a trigger fires on this hop. */
    public boolean step(float prob) {
        if (cool > 0) {
            cool--;
            run = 0;
            return false;
        }
        if (prob >= threshold) {
            if (++run >= consecutive) {
                run = 0;
                cool = refractoryHops;
                return true;
            }
        } else {
            run = 0;
        }
        return false;
    }

    public void reset() {
        run = 0;
        cool = 0;
    }
}
