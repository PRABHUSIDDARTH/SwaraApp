package com.psthetech.swara.voice.wake;

/** Scores how likely it is that a stretch of sound ends in "Hey Swara". */
public interface WakeDetector extends AutoCloseable {
    WakeConfig config();

    /** @param window the last {@code config().window} samples at 16 kHz; not kept. */
    float probability(float[] window) throws Exception;

    @Override void close();
}
