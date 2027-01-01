package com.psthetech.swara.voice.wake;

/**
 * Opens the wake-word model when the sound rises above what has been usual lately, and holds it
 * open long enough to see a whole phrase. The usual level follows music up as well as down, so a
 * steady loud background closes it again. Leans towards open: a needless look costs one small
 * inference, a missed one costs the user a wake.
 */
final class WakeVad {
    private static final float MIN_RMS = 0.004f;
    /** A voice 5 dB under steady music, the hardest mix the model is trained on, adds this much. */
    private static final float RISE = 1.14f;
    private static final float ALPHA_UP = 0.03f;   // about 2.5 s
    private static final float ALPHA_DOWN = 0.1f;
    /** More than the 1.5 s window, so every window that still holds the phrase is looked at. */
    static final int HANGOVER_HOPS = 21;

    private float usual = MIN_RMS;
    private int open;

    boolean isOpen(float rms) {
        boolean rise = rms > MIN_RMS && rms > usual * RISE;
        usual += (rms > usual ? ALPHA_UP : ALPHA_DOWN) * (rms - usual);
        if (rise) open = HANGOVER_HOPS;
        else if (open > 0) open--;
        return open > 0;
    }

    void close() {
        open = 0;
    }
}
