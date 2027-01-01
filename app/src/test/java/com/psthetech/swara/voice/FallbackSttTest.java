package com.psthetech.swara.voice;

import static org.junit.Assert.assertEquals;

import com.psthetech.swara.voice.stt.FallbackStt;
import com.psthetech.swara.voice.stt.SpeechToText;

import org.junit.Test;

public class FallbackSttTest {
    private static SpeechToText says(String text) {
        return new SpeechToText() {
            @Override public String transcribe(float[] audio) throws Exception {
                if (text == null) throw new Exception("no recogniser");
                return text;
            }

            @Override public void close() {}
        };
    }

    @Test public void usesTheBackupOnlyWhenThePrimaryFails() throws Exception {
        int[] loads = {0};
        FallbackStt working = new FallbackStt(says("system"), () -> { loads[0]++; return says("bundled"); });
        assertEquals("system", working.transcribe(new float[1]));
        assertEquals(0, loads[0]);

        FallbackStt broken = new FallbackStt(says(null), () -> { loads[0]++; return says("bundled"); });
        assertEquals("bundled", broken.transcribe(new float[1]));
        assertEquals("bundled", broken.transcribe(new float[1]));
        assertEquals(1, loads[0]);
    }
}
