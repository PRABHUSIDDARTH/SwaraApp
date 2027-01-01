package com.psthetech.swara.voice.audio;

/**
 * Finds the end of a command whose start is already known. Compares with how loud the speaker has
 * just been instead of with a noise floor: the music was ducked a moment ago, so a floor learned
 * before that would call the rest of the command silence.
 */
public final class EndpointVad implements SpeechDetector {
    private static final float SHARE_OF_PEAK = 0.25f;
    private static final float MIN_RMS = 0.006f;
    private static final float DECAY = 0.97f; // halves in about 1.8 s

    private float peak;

    /** @param level how loud the wake phrase was (RMS). */
    public EndpointVad(float level) {
        peak = level;
    }

    @Override public boolean isSpeech(float[] frame) {
        float rms = EnergyVad.rms(frame);
        peak = Math.max(rms, peak * DECAY);
        return rms > MIN_RMS && rms > peak * SHARE_OF_PEAK;
    }
}
