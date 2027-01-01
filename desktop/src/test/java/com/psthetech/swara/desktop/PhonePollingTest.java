package com.psthetech.swara.desktop;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PhonePollingTest {
    private static final long IDLE = PhonePolling.IDLE_AFTER_MS + 1;

    @Test public void asksOftenerWhileThePhonePlays() {
        assertEquals(5_000, PhonePolling.interval(false, true, true, 0));
        assertEquals(15_000, PhonePolling.interval(false, true, false, 0));
    }

    @Test public void stopsWhenMinimised() {
        assertEquals(PhonePolling.STOP, PhonePolling.interval(true, false, true, 0));
    }

    @Test public void stopsWhenLeftAlone() {
        assertEquals(PhonePolling.STOP, PhonePolling.interval(false, true, false, IDLE));
        assertEquals(PhonePolling.STOP, PhonePolling.interval(false, false, true, IDLE));
    }

    @Test public void keepsFollowingThePhoneInAFocusedWindow() {
        assertEquals(5_000, PhonePolling.interval(false, true, true, IDLE));
    }
}
