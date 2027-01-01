package com.psthetech.swara.vibe;

import com.psthetech.swara.data.db.entity.ListenEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Pure logic: builds the "For you" mixes from a candidate pool. Every method returns at most
 * {@code size} song ids, always the same ones for the same {@link MixDay}.
 */
public final class MixBuilder {

    public static final int MIN_MIX_SIZE = 10;
    public static final int DEFAULT_SIZE = 25;

    private static final double FEEL_GOOD_VALENCE = 0.65;
    private static final double FEEL_GOOD_TASTE = 0.5;
    private static final double REDISCOVER_TASTE = 0.6;
    private static final long DAY_MS = 24L * 60 * 60 * 1000;
    /** A play counts half as much after three weeks. */
    private static final double HALF_LIFE_DAYS = 21;
    /** What is left of a song's chance the day after it was in the mix. */
    private static final double YESTERDAY = 0.2;

    private MixBuilder() {
    }

    /** 5-11 -> 0 (morning), 12-16 -> 1 (afternoon), 17-21 -> 2 (evening), otherwise 3. */
    public static int hourBucket(int hour) {
        if (hour >= 5 && hour <= 11) return 0;
        if (hour >= 12 && hour <= 16) return 1;
        if (hour >= 17 && hour <= 21) return 2;
        return 3;
    }

    /** Mix key prefix for the per-bucket time-of-day mixes. */
    public static final String TIME_OF_DAY_PREFIX = "time_of_day_";
    public static final int BUCKET_COUNT = 4;

    /** Mix key of the time-of-day mix for {@code bucket} (0..3). */
    public static String timeOfDayKey(int bucket) {
        return TIME_OF_DAY_PREFIX + bucket;
    }

    /**
     * Whether a stored mix should be shown on Home at {@code hour}: every non time-of-day mix,
     * plus only the time-of-day mix of the current hour's bucket.
     */
    public static boolean isVisibleAtHour(String mixKey, int hour) {
        if (mixKey == null) return false;
        if (mixKey.startsWith(TIME_OF_DAY_PREFIX)) {
            return mixKey.equals(timeOfDayKey(hourBucket(hour)));
        }
        return !mixKey.startsWith("time_of_day");
    }

    /**
     * Songs for this part of the day: mostly ones played at that time before, recent weeks counting
     * most, and some by the same artists that have not been played then. Empty when nothing was ever
     * played at that time.
     */
    public static List<Long> timeOfDay(List<Candidate> pool, TasteProfile t, List<ListenEvent> events,
                                       int bucket, MixDay day, int size) {
        Map<Long, Double> liking = new HashMap<>();
        for (ListenEvent e : events) {
            if (hourBucket(e.hourOfDay) != bucket) continue;
            double ageDays = Math.max(0, day.startMs - e.timestamp) / (double) DAY_MS;
            liking.merge(e.songId, signal(e.type) * Math.pow(0.5, ageDays / HALF_LIFE_DAYS), Double::sum);
        }
        Map<String, Double> artists = new HashMap<>();
        Map<Long, Double> heard = new HashMap<>(), fresh = new HashMap<>();
        for (Candidate c : pool) {
            Double l = liking.get(c.songId);
            if (l == null || l <= 0) continue;
            heard.put(c.songId, l * (0.5 + t.combined(c.songId)));
            if (c.artistKey != null) artists.merge(c.artistKey, l, Double::sum);
        }
        for (Candidate c : pool) {
            Double artist = c.artistKey == null ? null : artists.get(c.artistKey);
            if (artist == null || liking.containsKey(c.songId) || t.combined(c.songId) < 0.5) continue;
            fresh.put(c.songId, Math.sqrt(artist) * t.combined(c.songId));
        }
        String salt = timeOfDayKey(bucket);
        // Leaves some of the known songs out even when there are few, or every day would be the same.
        int known = Math.min(size * 4 / 5, (int) Math.ceil(heard.size() * 0.75));
        List<Long> second = pick(fresh, size - known, day, salt + "_fresh");
        List<Long> first = pick(heard, size - second.size(), day, salt);
        return mingle(first, second);
    }

    /** Upbeat-valence songs the user likes. */
    public static List<Long> feelGood(List<Candidate> pool, TasteProfile t, MixDay day, int size) {
        Map<Long, Double> weights = new HashMap<>();
        for (Candidate c : pool) {
            double comb = t.combined(c.songId);
            if (c.mood != null && c.mood[0] >= FEEL_GOOD_VALENCE && comb >= FEEL_GOOD_TASTE) {
                weights.put(c.songId, comb * comb * c.mood[0]);
            }
        }
        return pick(weights, size, day, "feel_good");
    }

    /**
     * Loved songs not played for 30 days. When those are too few for a mix, the wait gets shorter,
     * then liked songs count too, and last come songs never played, so there is always something.
     */
    public static List<Long> rediscover(List<Candidate> pool, TasteProfile t, MixDay day, int size) {
        int[] minDays = {30, 14, 7, 7};
        double[] minTaste = {REDISCOVER_TASTE, REDISCOVER_TASTE, REDISCOVER_TASTE, 0.5};
        List<Long> out = new ArrayList<>();
        for (int tier = 0; tier <= minDays.length && (tier == 0 || out.size() < MIN_MIX_SIZE); tier++) {
            boolean neverPlayed = tier == minDays.length;
            Map<Long, Double> weights = new HashMap<>();
            for (Candidate c : pool) {
                double s = t.song(c.songId);
                if (out.contains(c.songId)) continue;
                if (neverPlayed ? c.lastPlayedMs != 0 || s < 0.5
                        : day.startMs - c.lastPlayedMs < minDays[tier] * DAY_MS || s < minTaste[tier]
                                || c.lastPlayedMs == 0 && s <= 0.5) continue;
                weights.put(c.songId, s * t.combined(c.songId));
            }
            out.addAll(pick(weights, (tier == 0 ? size : Math.min(size, MIN_MIX_SIZE)) - out.size(), day, "rediscover"));
        }
        return out;
    }

    private static double signal(int type) {
        switch (type) {
            case ListenEvent.TYPE_PLAY: return 1;
            case ListenEvent.TYPE_FINISH: return 0.5;
            case ListenEvent.TYPE_REPEAT: return 1;
            case ListenEvent.TYPE_SKIP: return -1.5;
            default: return 0;
        }
    }

    /**
     * Draws {@code n} songs, heavier ones more often. The same all day, different the next, and
     * yesterday's songs are held back so that others get a turn.
     */
    private static List<Long> pick(Map<Long, Double> weights, int n, MixDay day, String salt) {
        if (n <= 0) return new ArrayList<>();
        List<Long> mix = new ArrayList<>();
        // What yesterday's mix was depends on the day before; a few days back it no longer matters.
        for (long d = weights.size() > n ? day.number - 6 : day.number; d <= day.number; d++) {
            Map<Long, Double> left = new HashMap<>(weights);
            for (long id : mix) left.merge(id, YESTERDAY, (w, y) -> w * y);
            mix = draw(left, n, d, salt);
        }
        return mix;
    }

    private static List<Long> draw(Map<Long, Double> weights, int n, long day, String salt) {
        Map<Long, Double> keys = new HashMap<>();
        for (Map.Entry<Long, Double> e : weights.entrySet()) {
            Random random = new Random((day * 1_000_003L + salt.hashCode()) * 1_000_003L + e.getKey());
            random.nextLong(); // the first number of near-equal seeds is alike
            keys.put(e.getKey(), Math.log(1 - random.nextDouble()) / Math.max(1e-9, e.getValue()));
        }
        List<Long> ids = new ArrayList<>(keys.keySet());
        ids.sort((a, b) -> {
            int c = Double.compare(keys.get(b), keys.get(a));
            return c != 0 ? c : Long.compare(a, b);
        });
        return new ArrayList<>(ids.subList(0, Math.min(n, ids.size())));
    }

    /** Spreads the shorter list evenly through the longer one, keeping both orders. */
    private static List<Long> mingle(List<Long> a, List<Long> b) {
        List<Long> out = new ArrayList<>(a.size() + b.size());
        int i = 0, j = 0;
        while (i < a.size() || j < b.size()) {
            if (j >= b.size() || i < a.size() && (long) i * b.size() <= (long) j * a.size()) out.add(a.get(i++));
            else out.add(b.get(j++));
        }
        return out;
    }
}
