package com.psthetech.swara.listenbrainz;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ListenOccurrenceTest {

    @Test
    public void halfDurationCountsOnlyActualPlayingAcrossPauses() {
        ListenOccurrence listen = new ListenOccurrence();
        listen.update(0, true);
        listen.update(29_000, false);
        listen.update(180_000, true);
        listen.update(180_999, true);
        assertFalse(listen.submitIfQualified(60_000));
        listen.update(181_000, false);
        assertTrue(listen.submitIfQualified(60_000));
        listen.update(190_000, true);
        listen.update(250_000, false);
        assertFalse(listen.submitIfQualified(60_000));
    }

    @Test
    public void longAndUnknownDurationsUseFourMinutes() {
        for (long duration : new long[]{900_000, -1}) {
            ListenOccurrence listen = new ListenOccurrence();
            listen.update(100, true);
            listen.update(240_099, true);
            assertFalse(listen.submitIfQualified(duration));
            listen.update(240_100, true);
            assertTrue(listen.submitIfQualified(duration));
        }
    }

    @Test
    public void repeatedQueueOccurrenceQualifiesIndependently() {
        ListenOccurrence first = new ListenOccurrence();
        first.update(0, true);
        first.update(20_000, false);
        assertTrue(first.submitIfQualified(20_000));

        ListenOccurrence repeat = new ListenOccurrence();
        repeat.update(20_000, true);
        assertFalse(repeat.submitIfQualified(20_000));
        repeat.update(30_000, false);
        assertTrue(repeat.submitIfQualified(20_000));
    }
}
