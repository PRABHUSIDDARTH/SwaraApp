package com.psthetech.swara.korokae.v2;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;

import com.psthetech.swara.domain.model.Song;

/** Runs {@link KorokaeSeparationWorker} as unique work and relays its progress. Main thread. */
public final class WorkSeparator implements KorokaeController.Separator {

    private final Context context;
    @Nullable private LiveData<WorkInfo> observed;
    @Nullable private Observer<WorkInfo> observer;

    public WorkSeparator(@NonNull Context context) {
        this.context = context.getApplicationContext();
    }

    /** Drops a job left over from an earlier process, and what it had written. Main thread. */
    public void cancelLeftovers(@NonNull java.util.concurrent.Executor background) {
        cancel();
        background.execute(() -> KorokaeSeparationWorker.ifIdle(
                () -> KorokaeV2.cache(context).deleteOrphans()));
    }

    @Override
    public void start(@NonNull Song song, @NonNull KorokaeController.SeparationListener listener) {
        stopObserving();
        // No constraints: they would leave the user watching 0% with no reason shown. The worker
        // checks storage and memory itself.
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(KorokaeSeparationWorker.class)
                .setInputData(new Data.Builder()
                        .putLong(KorokaeSeparationWorker.KEY_SONG_ID, song.getId())
                        .putLong(KorokaeSeparationWorker.KEY_DURATION_MS, song.getDuration())
                        .build())
                .build();
        WorkManager work = WorkManager.getInstance(context);
        work.enqueueUniqueWork(KorokaeSeparationWorker.UNIQUE_NAME, ExistingWorkPolicy.REPLACE,
                request);
        observed = work.getWorkInfoByIdLiveData(request.getId());
        observer = info -> relay(info, listener);
        observed.observeForever(observer);
    }

    private void relay(@Nullable WorkInfo info, KorokaeController.SeparationListener listener) {
        if (info == null) return;
        Data output = info.getOutputData();
        if (info.getState() == WorkInfo.State.SUCCEEDED) {
            stopObserving();
            listener.onDone(output.getString(KorokaeSeparationWorker.KEY_PATH));
        } else if (info.getState().isFinished()) {
            stopObserving();
            listener.onFailed(KorokaeFailure.fromName(
                    output.getString(KorokaeSeparationWorker.KEY_FAILURE)));
        } else if (info.getState() == WorkInfo.State.ENQUEUED && info.getRunAttemptCount() > 0) {
            cancel(); // stopped by the system
            listener.onFailed(KorokaeFailure.INTERRUPTED);
        } else {
            listener.onProgress(info.getProgress().getInt(KorokaeSeparationWorker.KEY_PERCENT, 0));
        }
    }

    @Override
    public void cancel() {
        stopObserving();
        WorkManager.getInstance(context).cancelUniqueWork(KorokaeSeparationWorker.UNIQUE_NAME);
    }

    private void stopObserving() {
        if (observed != null && observer != null) observed.removeObserver(observer);
        observed = null;
        observer = null;
    }
}
