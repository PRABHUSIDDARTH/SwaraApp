package com.psthetech.swara.vibe.android;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.psthetech.swara.R;
import com.psthetech.swara.data.db.AppDatabase;
import com.psthetech.swara.data.db.entity.Mix;
import com.psthetech.swara.vibe.MixBuilder;
import com.psthetech.swara.vibe.MixDay;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Rebuilds the "For you" mixes from listening history and stored moods. */
public class MixRefreshWorker extends Worker {
    public static final String UNIQUE_NAME = "mix_refresh_daily";
    /** Ran at whatever time of day the app was first opened. */
    private static final String OLD_UNIQUE_NAME = "mix_refresh";
    public static final String UNIQUE_NAME_NOW = "mix_refresh_now";

    public MixRefreshWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    /** Daily refresh as the {@link MixDay} begins; keeps an already scheduled request. */
    public static void enqueuePeriodic(Context ctx) {
        PeriodicWorkRequest req = new PeriodicWorkRequest.Builder(
                MixRefreshWorker.class, 1, TimeUnit.DAYS)
                .setInitialDelay(MixDay.today().endMs - System.currentTimeMillis() + 60_000, TimeUnit.MILLISECONDS)
                .build();
        WorkManager manager = WorkManager.getInstance(ctx.getApplicationContext());
        manager.cancelUniqueWork(OLD_UNIQUE_NAME);
        manager.enqueueUniquePeriodicWork(UNIQUE_NAME, ExistingPeriodicWorkPolicy.KEEP, req);
    }

    /** Whether these were made on an earlier day; Android may run the daily refresh hours late. */
    public static boolean isStale(@NonNull List<Mix> mixes) {
        long start = MixDay.today().startMs;
        for (Mix m : mixes) if (m.builtAt < start) return true;
        return mixes.isEmpty();
    }

    /** Runs one refresh immediately. */
    public static void refreshNow(Context ctx) {
        OneTimeWorkRequest req = new OneTimeWorkRequest.Builder(MixRefreshWorker.class).build();
        WorkManager.getInstance(ctx.getApplicationContext())
                .enqueueUniqueWork(UNIQUE_NAME_NOW, ExistingWorkPolicy.REPLACE, req);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context ctx = getApplicationContext();
        // Knows only what was played before today, so running it again changes nothing until tomorrow.
        MixDay day = MixDay.today();
        try {
            RecommendationService.Pool pool =
                    new RecommendationService(ctx).loadPool(null, false, day.startMs);
            if (pool.taste == null || pool.candidates().isEmpty()) {
                AppDatabase.getInstance(ctx).mixDao().deleteAll();
                return Result.success();
            }
            long now = System.currentTimeMillis();
            int size = MixBuilder.DEFAULT_SIZE;

            int[] titles = {R.string.mix_morning, R.string.mix_afternoon,
                    R.string.mix_evening, R.string.mix_late_night};
            List<Mix> mixes = new ArrayList<>();
            // All four buckets are built; Home shows only the one for the current hour.
            for (int b = 0; b < MixBuilder.BUCKET_COUNT; b++) {
                addIfBigEnough(mixes, MixBuilder.timeOfDayKey(b), ctx.getString(titles[b]),
                        MixBuilder.timeOfDay(pool.candidates(), pool.taste, pool.events, b, day, size), now);
            }
            addIfBigEnough(mixes, "feel_good", ctx.getString(R.string.mix_feel_good),
                    MixBuilder.feelGood(pool.candidates(), pool.taste, day, size), now);
            // Always there, however few songs there are.
            List<Long> rediscover = MixBuilder.rediscover(pool.candidates(), pool.taste, day, size);
            if (!rediscover.isEmpty()) {
                add(mixes, "rediscover", ctx.getString(R.string.mix_rediscover), rediscover, now);
            }

            AppDatabase db = AppDatabase.getInstance(ctx);
            db.runInTransaction(() -> {
                db.mixDao().deleteAll();
                for (Mix m : mixes) db.mixDao().upsert(m);
            });
            return Result.success();
        } catch (RuntimeException e) {
            android.util.Log.w("MixRefreshWorker", "Mix refresh failed", e);
            return Result.success();
        }
    }

    private static void addIfBigEnough(List<Mix> out, String key, String title,
                                       List<Long> ids, long now) {
        if (ids.size() >= MixBuilder.MIN_MIX_SIZE) add(out, key, title, ids, now);
    }

    private static void add(List<Mix> out, String key, String title, List<Long> ids, long now) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(ids.get(i));
        }
        Mix m = new Mix();
        m.mixKey = key;
        m.title = title;
        m.songIds = sb.toString();
        m.builtAt = now;
        out.add(m);
    }
}
