package com.psthetech.swara.voice.audio;

/** Decides frame by frame whether someone is speaking. */
public interface SpeechDetector {
    boolean isSpeech(float[] frame);
}
