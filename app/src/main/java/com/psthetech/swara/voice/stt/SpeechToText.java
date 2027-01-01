package com.psthetech.swara.voice.stt;

/** Offline speech-to-text. Call {@link #transcribe} off the main thread. */
public interface SpeechToText extends AutoCloseable {

    /**
     * Transcribes 16 kHz mono float PCM in [-1, 1]; returns "" when nothing was recognised.
     * Other guesses, if the engine has any, follow the best one on separate lines.
     */
    String transcribe(float[] audio16k) throws Exception;
}
