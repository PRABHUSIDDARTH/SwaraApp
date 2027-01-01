package com.psthetech.swara.vibe.android;

import static org.junit.Assert.assertFalse;

import android.content.Context;
import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.psthetech.swara.data.db.AppDatabase;
import com.psthetech.swara.data.db.entity.Mix;
import com.psthetech.swara.vibe.MixBuilder;
import com.psthetech.swara.vibe.MixDay;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

/** How much the mixes change from day to day with this phone's own history. Logs numbers only. */
@RunWith(AndroidJUnit4.class)
public class DailyMixTest {
    private static final String TAG = "DailyMix";

    @Test public void changesEachDay() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        MixDay today = MixDay.today();
        RecommendationService.Pool pool = new RecommendationService(context).loadPool(null, false, today.startMs);
        Log.i(TAG, "songs=" + pool.candidates().size() + " events=" + pool.events.size());
        for (int mix = 0; mix < 6; mix++) {
            StringBuilder line = new StringBuilder(mix < 4 ? MixBuilder.timeOfDayKey(mix) : mix == 4 ? "feel_good" : "rediscover");
            List<Long> before = null;
            for (int d = 0; d < 6; d++) {
                MixDay day = MixDay.at(today.startMs + d * 86_400_000L + 3_600_000L, TimeZone.getDefault());
                List<Long> ids = mix < 4 ? MixBuilder.timeOfDay(pool.candidates(), pool.taste, pool.events, mix, day, 25)
                        : mix == 4 ? MixBuilder.feelGood(pool.candidates(), pool.taste, day, 25)
                        : MixBuilder.rediscover(pool.candidates(), pool.taste, day, 25);
                line.append(" | ").append(ids.size());
                if (before != null) {
                    List<Long> same = new ArrayList<>(ids);
                    same.retainAll(before);
                    line.append(" songs, ").append(same.size()).append(" repeated");
                }
                before = ids;
            }
            Log.i(TAG, line.toString());
        }

        long asked = System.currentTimeMillis();
        MixRefreshWorker.refreshNow(context);
        List<Mix> stored = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            Thread.sleep(500);
            stored = AppDatabase.getInstance(context).mixDao().all();
            if (!stored.isEmpty() && stored.get(0).builtAt >= asked) break;
        }
        for (Mix m : stored) Log.i(TAG, "stored " + m.mixKey + " " + m.songIds.split(",").length + " fresh=" + (m.builtAt >= asked));
        assertFalse(stored.isEmpty() || stored.get(0).builtAt < asked);
    }
}
