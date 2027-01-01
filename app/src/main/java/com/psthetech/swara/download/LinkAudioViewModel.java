package com.psthetech.swara.download;

import android.app.Application;
import android.content.ContentUris;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.RequiresApi;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;

import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.R;
import com.psthetech.swara.data.repository.MusicRepository;
import com.psthetech.swara.data.repository.TransferJournal;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@RequiresApi(Build.VERSION_CODES.Q)
public class LinkAudioViewModel extends AndroidViewModel {
    enum Stage { RESTORING, READY, DOWNLOADING, SAVING, FINISHING, CANCELLING, CANCELLED, INTERRUPTED, FAILED, SAVED }

    static final class State {
        final Stage stage;
        final int percent;
        final Song song;
        final LinkAudioDownload.Failure failure;

        State(Stage stage, int percent, Song song) {
            this(stage, percent, song, null);
        }

        State(Stage stage, int percent, Song song, LinkAudioDownload.Failure failure) {
            this.stage = stage;
            this.percent = percent;
            this.song = song;
            this.failure = failure;
        }

        boolean busy() {
            return stage == Stage.RESTORING || stage == Stage.DOWNLOADING || stage == Stage.SAVING || stage == Stage.FINISHING
                    || stage == Stage.CANCELLING;
        }
    }

    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final MutableLiveData<State> state = new MutableLiveData<>(new State(Stage.RESTORING, -1, null));
    private static LinkAudioDownload active;
    private static String lastLink = "";
    private static boolean initialized;
    private final TransferJournal journal;

    public LinkAudioViewModel(@NonNull Application application) {
        super(application);
        journal = new TransferJournal(application, "link-transfer");
        if (!initialized) {
            initialized = true;
            executor.execute(() -> restore(application));
        }
    }

    LiveData<State> state() {
        return state;
    }

    public LiveData<Integer> indicator() {
        return Transformations.map(state, current -> {
            if (current.busy()) return R.string.link_audio_active;
            if (current.stage == Stage.SAVED) return R.string.link_audio_complete;
            if (current.stage == Stage.FAILED) return R.string.link_audio_failed;
            if (current.stage == Stage.INTERRUPTED) return R.string.link_audio_interrupted;
            return 0;
        });
    }

    void start(String url) {
        if (state.getValue().busy() || active != null) return;
        lastLink = url;
        LinkAudioDownload download = new LinkAudioDownload();
        active = download;
        state.setValue(new State(Stage.DOWNLOADING, -1, null));
        executor.execute(() -> {
            Song saved = null;
            LinkAudioDownload.Failure failure = LinkAudioDownload.Failure.UNKNOWN;
            try {
                journal.write(checkpoint(url, null));
                saved = download.save(getApplication(), url, percent -> update(download, Stage.DOWNLOADING, percent),
                        () -> update(download, Stage.SAVING, -1), () -> update(download, Stage.FINISHING, -1),
                        media -> journal.write(checkpoint(url, media)));
            } catch (LinkAudioDownload.DownloadException e) {
                failure = e.failure;
                if (!download.isCancelled()) android.util.Log.w("LinkAudioViewModel", "Download failed: " + failure);
            } catch (IOException e) {
                failure = LinkAudioDownload.Failure.STORAGE;
            } catch (Exception | LinkageError e) {
                if (!download.isCancelled()) android.util.Log.w("LinkAudioViewModel", "Download stopped: " + e.getClass().getSimpleName());
            }
            if (download.isCancelled()) clearJournal();
            Song song = saved;
            LinkAudioDownload.Failure reason = failure;
            main.post(() -> {
                if (active != download) return;
                active = null;
                Stage stage = song != null ? Stage.SAVED : download.isCancelled() ? Stage.CANCELLED : Stage.FAILED;
                state.setValue(new State(stage, -1, song, stage == Stage.FAILED ? reason : null));
            });
        });
    }

    private void update(LinkAudioDownload download, Stage stage, int percent) {
        main.post(() -> {
            if (active == download && !download.isCancelled()) state.setValue(new State(stage, percent, null));
        });
    }

    void cancel() {
        if (active != null && active.cancel()) state.setValue(new State(Stage.CANCELLING, -1, null));
    }

    String lastLink() {
        return lastLink;
    }

    void reset() {
        if (active != null) return;
        lastLink = "";
        executor.execute(this::clearJournal);
        state.setValue(new State(Stage.READY, -1, null));
    }

    private void restore(Application app) {
        String link = "";
        Song saved = null;
        boolean error = false;
        try {
            JSONObject record = journal.read();
            String stored = record.optString("url");
            if (!stored.isEmpty()) link = YouTubeVideoLink.canonicalize(stored);
            String media = record.optString("media");
            if (!media.isEmpty()) {
                Uri uri = Uri.parse(media);
                if (TransferJournal.recoverMedia(app.getContentResolver(), uri)) {
                    saved = new MusicRepository(app).getSongById(ContentUris.parseId(uri));
                    // A published item with a delayed index should never be downloaded twice.
                    if (saved == null) link = "";
                } else {
                    journal.write(checkpoint(link, null));
                }
            }
        } catch (IOException | RuntimeException failure) {
            error = true;
            link = "";
        }
        String recoveredLink = link;
        Song recoveredSong = saved;
        boolean recoveryFailed = error;
        main.post(() -> {
            lastLink = recoveredLink;
            state.setValue(new State(recoveredSong != null ? Stage.SAVED : recoveryFailed ? Stage.FAILED
                    : recoveredLink.isEmpty() ? Stage.READY : Stage.INTERRUPTED, -1, recoveredSong,
                    recoveryFailed ? LinkAudioDownload.Failure.STORAGE : null));
        });
    }

    private void clearJournal() {
        try {
            journal.write(new JSONObject());
        } catch (IOException failure) {
            android.util.Log.w("LinkAudioViewModel", "Could not clear transfer checkpoint");
        }
    }

    private static JSONObject checkpoint(String link, Uri media) throws IOException {
        try {
            JSONObject result = new JSONObject().put("url", link);
            if (media != null) result.put("media", media.toString());
            return result;
        } catch (JSONException impossible) {
            throw new IOException(impossible);
        }
    }
}
