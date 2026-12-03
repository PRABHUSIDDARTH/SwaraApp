package com.psthetech.swara.lan;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

public class ListeningKeyTest {
    @Test public void fileNameMatchesTagTitle() {
        assertEquals(ListeningKey.of("Neon Raga"), ListeningKey.of("03 - neon_raga"));
    }

    @Test public void differentSongsStayApart() {
        assertNotEquals(ListeningKey.of("Neon Raga"), ListeningKey.of("Neon Rage"));
        assertNotEquals(ListeningKey.of("कल"), ListeningKey.of("काल"));
    }
}
