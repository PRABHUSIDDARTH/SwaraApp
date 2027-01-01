package com.psthetech.swara.voice.wake;

import org.json.JSONException;
import org.json.JSONObject;

/** wakeword.json, written by ml/wakeword/wakeword/export.py next to the model. */
public final class WakeConfig {
    private static final int SAMPLES_PER_MS = 16;

    public final double threshold;
    public final int consecutiveHops;
    public final int refractoryMs;
    public final int window;
    public final int hop;

    public WakeConfig(double threshold, int consecutiveHops, int refractoryMs, int window, int hop) {
        if (!(threshold > 0 && threshold <= 1) || consecutiveHops < 1 || refractoryMs < 0
                || hop < 1 || window < hop) throw new IllegalArgumentException("bad wake-word settings");
        this.threshold = threshold;
        this.consecutiveHops = consecutiveHops;
        this.refractoryMs = refractoryMs;
        this.window = window;
        this.hop = hop;
    }

    public static WakeConfig parse(String json) throws JSONException {
        JSONObject o = new JSONObject(json);
        return new WakeConfig(o.getDouble("threshold"), o.getInt("consecutive_hops"),
                o.getInt("refractory_ms"), o.getInt("window"), o.getInt("hop"));
    }

    public WakeGate newGate() {
        return new WakeGate(threshold, consecutiveHops, refractoryMs * SAMPLES_PER_MS / hop);
    }
}
