package com.psthetech.swara.korokae.v2;

import android.app.ActivityManager;
import android.content.Context;
import android.net.Uri;
import android.os.Process;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.Data;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.psthetech.swara.data.repository.ArtworkRepository;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/** Separates one song into the Korokae cache. Started by {@link WorkSeparator}. */
public class KorokaeSeparationWorker extends Worker {

    static final String UNIQUE_NAME = "korokae_separation";
    static final String KEY_SONG_ID = "song_id";
    static final String KEY_DURATION_MS = "duration_ms";
    static final String KEY_PERCENT = "percent";
    static final String KEY_PATH = "path";
    static final String KEY_FAILURE = "failure";

    private static final String TAG = "KorokaeV2";
    /**
     * Yields to the UI and audio. THREAD_PRIORITY_BACKGROUND would confine the job to the small
     * cores, where a song could take longer to separate than to play.
     */
    static final int THREAD_PRIORITY = 5;
    private static final long MEMORY_NEEDED = 350L << 20;
    /** A cancelled job stops at its next window, so its successor can start while it still runs. */
    private static final ReentrantLock ONE_AT_A_TIME = new ReentrantLock();

    public KorokaeSeparationWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        // A rerun means the system stopped the job or it took the process down; trying again
        // unasked could do the same forever.
        if (getRunAttemptCount() > 0) return failed(KorokaeFailure.INTERRUPTED);
        try {
            while (!ONE_AT_A_TIME.tryLock(200, TimeUnit.MILLISECONDS)) {
                if (isStopped()) return Result.failure();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Result.failure();
        }
        int priority = Process.getThreadPriority(Process.myTid());
        try {
            // Set before the model opens: ONNX Runtime's threads inherit it.
            Process.setThreadPriority(THREAD_PRIORITY);
            return Result.success(new Data.Builder().putString(KEY_PATH, separate()).build());
        } catch (CancellationException e) {
            return Result.failure();
        } catch (KorokaeException e) {
            Log.w(TAG, "Separation failed: " + e.failure, e);
            return failed(e.failure);
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Separation failed", e);
            return failed(KorokaeFailure.UNKNOWN);
        } finally {
            Process.setThreadPriority(priority);
            ONE_AT_A_TIME.unlock();
        }
    }

    private String separate() throws KorokaeException, IOException {
        Context context = getApplicationContext();
        long songId = getInputData().getLong(KEY_SONG_ID, -1);
        Uri song = ArtworkRepository.getSongUri(songId);
        KorokaeV2 v2 = KorokaeV2.find(context);
        if (v2 == null) throw new KorokaeException(KorokaeFailure.MODEL, "no bundled model");
        KorokaeCache cache = KorokaeV2.cache(context);
        cache.deleteOrphans();

        String key = v2.keyFor(songId);
        if (key == null) throw new KorokaeException(KorokaeFailure.SOURCE_MISSING, "song " + songId);
        File done = cache.get(key);
        if (done != null) return done.getAbsolutePath();

        ActivityManager.MemoryInfo memory = new ActivityManager.MemoryInfo();
        ((ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(memory);
        if (memory.lowMemory || memory.availMem - memory.threshold < MEMORY_NEEDED) {
            throw new KorokaeException(KorokaeFailure.LOW_MEMORY, "available " + memory.availMem);
        }
        File model;
        try {
            model = v2.installModel();
        } catch (IOException e) {
            throw new KorokaeException(KorokaeFailure.MODEL, "model not installed", e);
        }

        File temp = cache.newTemp();
        try {
            SongSeparator.separate(context, song, getInputData().getLong(KEY_DURATION_MS, 0), model,
                    temp, this::report, this::isStopped);
            if (isStopped()) throw new CancellationException();
            // Edited or deleted meanwhile: this result belongs to a file that no longer exists.
            if (!key.equals(v2.keyFor(songId))) {
                throw new KorokaeException(KorokaeFailure.SOURCE_MISSING, "song changed");
            }
            return cache.commit(temp, key).getAbsolutePath();
        } finally {
            temp.delete();
        }
    }

    private void report(int percent) {
        setProgressAsync(new Data.Builder().putInt(KEY_PERCENT, percent).build());
    }

    private static Result failed(KorokaeFailure failure) {
        return Result.failure(new Data.Builder().putString(KEY_FAILURE, failure.name()).build());
    }

    /** Runs {@code action} unless a job holds the lock. */
    static void ifIdle(Runnable action) {
        if (!ONE_AT_A_TIME.tryLock()) return;
        try {
            action.run();
        } finally {
            ONE_AT_A_TIME.unlock();
        }
    }
}
