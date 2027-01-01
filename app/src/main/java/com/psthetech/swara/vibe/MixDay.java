package com.psthetech.swara.vibe;

import java.util.Calendar;
import java.util.TimeZone;

/** A day of mixes. It starts at 5 in the morning, so a late night is not cut in two. */
public final class MixDay {
    private static final int FIRST_HOUR = 5;

    /** Goes up by one each day. */
    public final long number;
    public final long startMs;
    /** When the next one starts. */
    public final long endMs;

    private MixDay(long number, long startMs, long endMs) {
        this.number = number;
        this.startMs = startMs;
        this.endMs = endMs;
    }

    public static MixDay at(long nowMs, TimeZone zone) {
        Calendar c = Calendar.getInstance(zone);
        c.setTimeInMillis(nowMs);
        if (c.get(Calendar.HOUR_OF_DAY) < FIRST_HOUR) c.add(Calendar.DAY_OF_MONTH, -1);
        c.set(Calendar.HOUR_OF_DAY, FIRST_HOUR);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        long start = c.getTimeInMillis();
        c.add(Calendar.DAY_OF_MONTH, 1);
        return new MixDay(Math.floorDiv(start + zone.getOffset(start), 86_400_000L), start, c.getTimeInMillis());
    }

    public static MixDay today() {
        return at(System.currentTimeMillis(), TimeZone.getDefault());
    }
}
