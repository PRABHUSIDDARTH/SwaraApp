package com.psthetech.swara.voice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.psthetech.swara.voice.wake.WakePhrase;

import org.junit.Test;

public class WakePhraseTest {
    @Test public void takesTheCommandAfterTheName() {
        assertEquals("play lottery", WakePhrase.command("Hey Swara, play Lottery."));
        assertEquals("next", WakePhrase.command("hey Sarah next"));
        assertEquals("", WakePhrase.command("hey sweeter"));
        assertEquals("", WakePhrase.command("Hey Swara"));
        assertEquals("pause", WakePhrase.command("Swara pause"));
    }

    @Test public void ignoresEverythingElse() {
        assertNull(WakePhrase.command("play lottery"));
        assertNull(WakePhrase.command("I said hey swara yesterday"));
        assertNull(WakePhrase.command("Sara is here"));
        assertNull(WakePhrase.command(""));
        assertNull(WakePhrase.command("okay Sarah, I'm coming"));
        assertNull(WakePhrase.command("ok Shweta"));
    }
}
