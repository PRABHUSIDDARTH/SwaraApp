package com.psthetech.swara.voice.stt;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class SecondListenerTest {
    private int whisperCalls;

    private SecondListener with(String moonshine, String whisper) {
        return new SecondListener(() -> fake(moonshine, false), () -> fake(whisper, true));
    }

    private SpeechToText fake(String says, boolean counts) {
        return new SpeechToText() {
            @Override public String transcribe(float[] audio) {
                if (says == null) throw new IllegalStateException("broken model");
                if (counts) whisperCalls++;
                return says;
            }
            @Override public void close() {}
        };
    }

    private static final float[] AUDIO = new float[16000];

    @Test public void slowModelIsOnlyAskedWhenTheQuickOneFails() {
        assertEquals("play x\nplay sahana", with("play sahana", "no").addTo("play x", AUDIO, g -> g.contains("sahana")));
        assertEquals(0, whisperCalls);
        assertEquals("play x\nplay sana\nplay sahana",
                with("play sana", "play sahana").addTo("play x", AUDIO, g -> g.contains("sahana")));
        assertEquals(1, whisperCalls);
    }

    @Test public void soundWithoutACommandStaysSilence() {
        assertEquals("", with("Thank you.", "you").addTo("", AUDIO, g -> false));
    }

    @Test public void aBrokenModelIsSkipped() {
        assertEquals("play sahana", with(null, "play sahana").addTo("", AUDIO, g -> true));
    }
}
