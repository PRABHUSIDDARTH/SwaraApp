package com.psthetech.swara.vibe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.psthetech.swara.data.db.entity.ListenEvent;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

public class MixBuilderTest {

    private static final long DAY = 24L * 60 * 60 * 1000;

    private static Candidate cand(long id, double valence, long lastPlayed) {
        return new Candidate(id, "a" + id, new double[]{valence, 0.5}, 0, lastPlayed, 0.5);
    }

    private static TasteProfile profile(List<ListenEvent> events, long... ids) {
        Map<Long, String> artists = new HashMap<>();
        Map<Long, Long> albums = new HashMap<>();
        for (long id : ids) {
            artists.put(id, "a" + id);
            albums.put(id, id);
        }
        return new TasteProfile(events, new HashSet<>(), artists, albums);
    }

    private static ListenEvent ev(long song, int type, int hour) {
        ListenEvent e = new ListenEvent();
        e.songId = song;
        e.type = type;
        e.hourOfDay = hour;
        return e;
    }

    @Test
    public void hourBuckets() {
        assertEquals(3, MixBuilder.hourBucket(4));
        assertEquals(0, MixBuilder.hourBucket(5));
        assertEquals(0, MixBuilder.hourBucket(11));
        assertEquals(1, MixBuilder.hourBucket(12));
        assertEquals(1, MixBuilder.hourBucket(16));
        assertEquals(2, MixBuilder.hourBucket(17));
        assertEquals(2, MixBuilder.hourBucket(21));
        assertEquals(3, MixBuilder.hourBucket(22));
        assertEquals(3, MixBuilder.hourBucket(0));
    }

    private static final TimeZone INDIA = TimeZone.getTimeZone("Asia/Kolkata");
    private static final long NOON = 1_797_921_000_000L; // 2026-12-22 12:00 in India

    private static MixDay day(int later) {
        return MixDay.at(NOON + later * DAY, INDIA);
    }

    private static ListenEvent ev(long song, int type, int hour, int daysAgo) {
        ListenEvent e = ev(song, type, hour);
        e.timestamp = day(0).startMs - daysAgo * DAY;
        return e;
    }

    private static long[] ids(int n) {
        long[] ids = new long[n];
        for (int i = 0; i < n; i++) ids[i] = i + 1;
        return ids;
    }

    private static int shared(List<Long> a, List<Long> b) {
        Set<Long> both = new HashSet<>(a);
        both.retainAll(b);
        return both.size();
    }

    @Test
    public void feelGood_filtersByValenceAndTaste() {
        List<ListenEvent> events = new ArrayList<>();
        for (int i = 0; i < 4; i++) events.add(ev(1, ListenEvent.TYPE_FINISH, 9));
        events.add(ev(2, ListenEvent.TYPE_SKIP, 9));
        events.add(ev(2, ListenEvent.TYPE_SKIP, 9));
        events.add(ev(4, ListenEvent.TYPE_FINISH, 9));
        TasteProfile t = profile(events, 1, 2, 3, 4);
        List<Candidate> pool = Arrays.asList(
                cand(1, 0.9, 0),   // happy, liked
                cand(2, 0.9, 0),   // happy, disliked
                cand(3, 0.2, 0),   // sad, neutral
                cand(4, 0.65, 0)); // boundary valence, mildly liked
        assertEquals(new HashSet<>(Arrays.asList(1L, 4L)), new HashSet<>(MixBuilder.feelGood(pool, t, day(0), 25)));
        assertEquals("works without any history", 3,
                MixBuilder.feelGood(pool, profile(Collections.emptyList(), 1, 2, 3, 4), day(0), 25).size());
    }

    /** 60 songs heard in the morning, 40 at night. */
    private static List<ListenEvent> history() {
        List<ListenEvent> events = new ArrayList<>();
        for (int i = 1; i <= 100; i++) events.add(ev(i, ListenEvent.TYPE_PLAY, i <= 60 ? 8 : 23, i % 30 + 1));
        return events;
    }

    private static List<Candidate> songs(int n) {
        List<Candidate> pool = new ArrayList<>();
        for (int i = 1; i <= n; i++) pool.add(cand(i, 0.9, 0));
        return pool;
    }

    @Test
    public void mixStaysAllDayAndChangesTheNext() {
        TasteProfile t = profile(history(), ids(100));
        for (int d = 0; d < 7; d++) {
            List<Long> today = MixBuilder.timeOfDay(songs(100), t, history(), 0, day(d), 25);
            assertEquals(25, today.size());
            assertEquals(25, new HashSet<>(today).size());
            assertEquals(today, MixBuilder.timeOfDay(songs(100), t, history(), 0,
                    MixDay.at(NOON + d * DAY + DAY / 4, INDIA), 25));
            int same = shared(today, MixBuilder.timeOfDay(songs(100), t, history(), 0, day(d + 1), 25));
            assertTrue("day " + d + " shares " + same, same <= 12);
            for (long id : today) assertTrue("night song in the morning: " + id, id <= 60);
            assertTrue(shared(MixBuilder.feelGood(songs(100), t, day(d), 25),
                    MixBuilder.feelGood(songs(100), t, day(d + 1), 25)) <= 12);
        }
    }

    @Test
    public void recentAndFrequentListeningCountsMost() {
        List<ListenEvent> events = new ArrayList<>();
        for (int i = 1; i <= 60; i++) {
            events.add(ev(i, ListenEvent.TYPE_PLAY, 18, 120));
            if (i <= 15) for (int d = 1; d <= 3; d++) events.add(ev(i, ListenEvent.TYPE_PLAY, 18, d));
        }
        TasteProfile t = profile(events, ids(60));
        int recent = 0;
        for (int d = 0; d < 10; d++) {
            for (long id : MixBuilder.timeOfDay(songs(60), t, events, 2, day(d), 15)) if (id <= 15) recent++;
        }
        assertTrue("recent songs: " + recent + " of 150", recent > 75);
    }

    @Test
    public void skippedSongsStayOutAndTheirArtistsOthersComeIn() {
        List<ListenEvent> events = new ArrayList<>(Arrays.asList(
                ev(1, ListenEvent.TYPE_PLAY, 9, 1), ev(2, ListenEvent.TYPE_PLAY, 9, 1), ev(2, ListenEvent.TYPE_SKIP, 9, 1)));
        List<Candidate> pool = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            pool.add(new Candidate(i, i == 4 ? "other" : "same", null, 0, 0, 0.5));
        }
        List<Long> mix = MixBuilder.timeOfDay(pool, profile(events, 1, 3, 4), events, 0, day(0), 25);
        assertEquals(new HashSet<>(Arrays.asList(1L, 3L)), new HashSet<>(mix));
        assertTrue(MixBuilder.timeOfDay(pool, profile(events, 1, 3, 4), events, 1, day(0), 25).isEmpty());
    }

    @Test
    public void rediscover_prefersLovedAndLongUnheard() {
        List<ListenEvent> events = new ArrayList<>();
        for (int i = 1; i <= 25; i++) {
            for (int k = 0; k < 3; k++) events.add(ev(i, ListenEvent.TYPE_FINISH, 9));
        }
        TasteProfile t = profile(events, ids(40));
        List<Candidate> pool = new ArrayList<>();
        for (int i = 1; i <= 40; i++) {
            pool.add(cand(i, 0.5, day(0).startMs - (i <= 12 ? 31 : i <= 25 ? 5 : 90) * DAY));
        }
        Set<Long> loved = new HashSet<>(MixBuilder.rediscover(pool, t, day(0), 25));
        assertEquals(12, loved.size());
        for (long id : loved) assertTrue(id <= 12);
    }

    @Test
    public void rediscover_isThereForNewListenersToo() {
        List<ListenEvent> events = new ArrayList<>();
        for (int i = 1; i <= 5; i++) for (int k = 0; k < 3; k++) events.add(ev(i, ListenEvent.TYPE_FINISH, 9));
        List<Candidate> pool = new ArrayList<>();
        // three loved songs last heard ten days ago, two yesterday, the rest never
        for (int i = 1; i <= 30; i++) {
            pool.add(cand(i, 0.5, i <= 3 ? day(0).startMs - 10 * DAY : i <= 5 ? day(0).startMs - DAY : 0));
        }
        List<Long> mix = MixBuilder.rediscover(pool, profile(events, ids(30)), day(0), 25);
        assertEquals(MixBuilder.MIN_MIX_SIZE, mix.size());
        assertTrue("loved ones first", mix.subList(0, 3).containsAll(Arrays.asList(1L, 2L, 3L)));
        assertFalse(mix.contains(4L));
    }

    @Test
    public void dayStartsAtFive() {
        MixDay noon = day(0);
        assertEquals(noon.number, MixDay.at(noon.startMs, INDIA).number);
        assertEquals("2 at night is still yesterday", noon.number, MixDay.at(noon.startMs + 21 * DAY / 24, INDIA).number);
        assertEquals(noon.number + 1, MixDay.at(noon.endMs, INDIA).number);
        assertEquals(noon.number - 1, MixDay.at(noon.startMs - 1, INDIA).number);
        assertEquals(DAY, noon.endMs - noon.startMs);
    }

    @Test
    public void visibleMixKeys_onlyCurrentBucket() {
        assertEquals(true, MixBuilder.isVisibleAtHour("feel_good", 3));
        assertEquals(true, MixBuilder.isVisibleAtHour("rediscover", 14));
        assertEquals(true, MixBuilder.isVisibleAtHour("time_of_day_0", 8));
        assertEquals(false, MixBuilder.isVisibleAtHour("time_of_day_3", 8));
        assertEquals(true, MixBuilder.isVisibleAtHour("time_of_day_1", 12));
        assertEquals(true, MixBuilder.isVisibleAtHour("time_of_day_2", 21));
        assertEquals(true, MixBuilder.isVisibleAtHour("time_of_day_3", 23));
        assertEquals(true, MixBuilder.isVisibleAtHour("time_of_day_3", 4));
        assertEquals(false, MixBuilder.isVisibleAtHour("time_of_day_0", 4));
        // legacy single time-of-day row is never shown
        assertEquals(false, MixBuilder.isVisibleAtHour("time_of_day", 8));
        assertEquals(false, MixBuilder.isVisibleAtHour(null, 8));
        assertEquals("time_of_day_2", MixBuilder.timeOfDayKey(2));
    }
}
