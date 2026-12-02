package com.psthetech.swara.ui.viewmodel;

import android.app.Application;
import android.content.ComponentName;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.session.MediaController;
import androidx.media3.session.SessionToken;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;
import com.psthetech.swara.R;
import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.service.SwaraPlaybackService;
import com.psthetech.swara.util.TimeFormatter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;

/**
 * PlaybackViewModel — the UI-facing playback state authority.
 *
 * Architecture:
 *  - ExoPlayer (in SwaraPlaybackService) is the actual state source
 *  - MediaController connects to MediaSession and implements Player
 *  - Player.Listener callbacks update MutableLiveData fields
 *  - All fragments observe this ViewModel (Activity-scoped)
 *  - This ViewModel survives configuration changes (rotation)
 *  - Controller is released in onCleared() when Activity is permanently destroyed
 *
 * This ViewModel does NOT compete with ExoPlayer as a state authority —
 * it is simply a bridge that converts Player.Listener events into LiveData.
 */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public class PlaybackViewModel extends AndroidViewModel {

    private static final String TAG = "PlaybackViewModel";

    // ===== Live Data (read-only public API) =====
    private final MutableLiveData<Song> currentSong = new MutableLiveData<>(null);
    private final MutableLiveData<Boolean> isPlaying = new MutableLiveData<>(false);
    private final MutableLiveData<Long> currentPositionMs = new MutableLiveData<>(0L);
    private final MutableLiveData<Long> durationMs = new MutableLiveData<>(0L);
    private final MutableLiveData<Boolean> shuffleEnabled = new MutableLiveData<>(false);
    private final MutableLiveData<Integer> repeatMode = new MutableLiveData<>(Player.REPEAT_MODE_OFF);
    private final MutableLiveData<List<Song>> currentQueue = new MutableLiveData<>(new ArrayList<>());
    private final MutableLiveData<Integer> currentQueueIndex = new MutableLiveData<>(-1);
    private final MutableLiveData<String> errorMessage = new MutableLiveData<>(null);
    private final MutableLiveData<com.psthetech.swara.domain.model.KorokaeState> korokaeState =
            new MutableLiveData<>(com.psthetech.swara.domain.model.KorokaeState.off(null));

    public LiveData<com.psthetech.swara.domain.model.KorokaeState> getKorokaeState() {
        return korokaeState;
    }

    private final MutableLiveData<Boolean> vibeActive = new MutableLiveData<>(false);

    /** True while the service's Vibe Mode is on (mirrored from the "vibe_active" session extra). */
    public LiveData<Boolean> getVibeActive() {
        return vibeActive;
    }

    // ===== Internal =====
    private ListenableFuture<MediaController> controllerFuture;
    @Nullable private MediaController controller;
    @Nullable private com.psthetech.swara.data.repository.QueueManager queueManager;
    private final Handler positionHandler = new Handler(Looper.getMainLooper());
    private final List<Song> queueSnapshot = new ArrayList<>(); // mirrors ExoPlayer queue


    private final Map<Long, Song> songCache = new java.util.concurrent.ConcurrentHashMap<>();

    // Position tracker runnable
    private final Runnable positionUpdater = new Runnable() {
        @Override
        public void run() {
            if (controller != null && controller.isPlaying()) {
                currentPositionMs.setValue(controller.getCurrentPosition());
                positionHandler.postDelayed(this, 500);
            }
        }
    };

    public PlaybackViewModel(@NonNull Application application) {
        super(application);
        connectToService();
    }

    // ===== Service Connection =====

    private void connectToService() {
        SessionToken sessionToken = new SessionToken(
                getApplication(),
                new ComponentName(getApplication(), SwaraPlaybackService.class)
        );
        controllerFuture = new MediaController.Builder(getApplication(), sessionToken)
                .setListener(new MediaController.Listener() {
                    @Override
                    public void onExtrasChanged(@NonNull MediaController c, @NonNull android.os.Bundle extras) {
                        applyKorokaeExtras(extras);
                        applyVibeExtras(extras);
                    }
                })
                .buildAsync();
        controllerFuture.addListener(() -> {
            try {
                controller = controllerFuture.get();
                controller.addListener(playerListener);

                queueManager = new com.psthetech.swara.data.repository.QueueManager(
                        new MediaControllerQueueAdapter(controller),
                        this::songToMediaItem
                );

                // Sync initial state in case service was already playing
                syncStateFromController();
                applyKorokaeExtras(controller.getSessionExtras());
                applyVibeExtras(controller.getSessionExtras());
                Log.d(TAG, "MediaController connected to SwaraPlaybackService");
            } catch (java.util.concurrent.ExecutionException | InterruptedException e) {
                Log.e(TAG, "Failed to connect MediaController", e);
                errorMessage.postValue("Failed to connect to playback service");
            }
        }, MoreExecutors.directExecutor());
    }

    private void syncStateFromController() {
        if (controller == null) return;
        boolean playing = controller.isPlaying();
        isPlaying.postValue(playing);
        shuffleEnabled.postValue(controller.getShuffleModeEnabled());
        repeatMode.postValue(controller.getRepeatMode());
        currentPositionMs.postValue(controller.getCurrentPosition());
        updateCurrentSongFromController();
        if (playing) {
            positionHandler.post(positionUpdater);
        }
    }

    private void updateCurrentSongFromController() {
        if (controller == null) return;
        MediaItem item = controller.getCurrentMediaItem();
        if (item != null) {
            Song song = mediaItemToSong(item);
            currentSong.postValue(song);
            updateDurationFromController(song);
        } else {
            currentSong.postValue(null);
            durationMs.postValue(0L);
        }
        currentQueueIndex.postValue(controller.getCurrentMediaItemIndex());
    }

    private void updateDurationFromController(@Nullable Song song) {
        if (controller == null) return;
        long dur = controller.getDuration();
        if (dur != androidx.media3.common.C.TIME_UNSET && dur > 0) {
            durationMs.postValue(dur);
        } else if (song != null && song.getDuration() > 0) {
            durationMs.postValue(song.getDuration());
        } else if (song != null) {
            Song canonical = com.psthetech.swara.data.repository.MusicRepository.getCanonicalSong(song.getId());
            if (canonical != null && canonical.getDuration() > 0) {
                durationMs.postValue(canonical.getDuration());
            } else {
                durationMs.postValue(0L);
            }
        } else {
            durationMs.postValue(0L);
        }
    }

    // ===== Player.Listener =====

    private final Player.Listener playerListener = new Player.Listener() {

        @Override
        public void onIsPlayingChanged(boolean playing) {
            isPlaying.postValue(playing);
            if (playing) {
                positionHandler.removeCallbacks(positionUpdater);
                positionHandler.post(positionUpdater);
            } else {
                positionHandler.removeCallbacks(positionUpdater);
                if (controller != null) {
                    currentPositionMs.postValue(controller.getCurrentPosition());
                }
                // Play history is recorded by SwaraPlaybackService, which also sees
                // automatic track transitions and keeps running without the UI.
            }
        }

        @Override
        public void onMediaItemTransition(@Nullable MediaItem mediaItem, int reason) {
            updateCurrentSongFromController();
            if (controller != null) {
                currentPositionMs.postValue(controller.getCurrentPosition());
            }
        }

        @Override
        public void onShuffleModeEnabledChanged(boolean shuffleModeEnabled) {
            shuffleEnabled.postValue(shuffleModeEnabled);
        }

        @Override
        public void onRepeatModeChanged(int mode) {
            repeatMode.postValue(mode);
        }

        @Override
        public void onPlaybackStateChanged(int playbackState) {
            if (playbackState == Player.STATE_READY) {
                updateDurationFromController(currentSong.getValue());
            }
        }

        @Override
        public void onTimelineChanged(androidx.media3.common.Timeline timeline, int reason) {
            // Rebuild queue snapshot from ExoPlayer's timeline
            rebuildQueueSnapshot();
        }

        @Override
        public void onPlayerError(androidx.media3.common.PlaybackException error) {
            Log.e(TAG, "Playback error: " + error.getMessage());
            errorMessage.postValue("Playback error: " + error.getMessage());
            // Recovery (skip + re-prepare) is handled in SwaraPlaybackService.
        }
    };

    // ===== Public Playback Commands =====
    // Delegated to QueueManager

    public void play(List<Song> songs, int startIndex) {
        if (queueManager != null) queueManager.play(songs, startIndex);
    }

    public void playNext(Song song) {
        if (queueManager != null) queueManager.playNext(song);
    }

    public void addToQueue(Song song) {
        if (queueManager != null) queueManager.addToQueue(song);
    }

    public void addAllToQueue(List<Song> songs) {
        if (queueManager != null) queueManager.addAllToQueue(songs);
    }

    public void playSharedTrack(android.net.Uri uri, String title, java.util.function.Consumer<Boolean> done) {
        if (controller == null) {
            done.accept(false);
            return;
        }
        android.os.Bundle args = new android.os.Bundle();
        args.putString(SwaraPlaybackService.EXTRA_SHARED_FILE, uri.toString());
        args.putString(SwaraPlaybackService.EXTRA_SHARED_TITLE, title);
        var result = controller.sendCustomCommand(
                new androidx.media3.session.SessionCommand(SwaraPlaybackService.COMMAND_PLAY_SHARED_TRACK,
                        android.os.Bundle.EMPTY), args);
        result.addListener(() -> {
            boolean played = false;
            try {
                played = result.get().resultCode == androidx.media3.session.SessionResult.RESULT_SUCCESS;
            } catch (ExecutionException | java.util.concurrent.CancellationException ignored) {
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            done.accept(played);
        }, androidx.core.content.ContextCompat.getMainExecutor(getApplication()));
    }

    @Nullable public com.psthetech.swara.ui.sharing.SharedAudioDataSource.Track currentSharedTrack() {
        if (controller == null) return null;
        MediaItem item = controller.getCurrentMediaItem();
        if (item == null) return null;
        android.net.Uri uri = item.localConfiguration == null ? item.requestMetadata.mediaUri : item.localConfiguration.uri;
        if (uri == null) uri = item.requestMetadata.mediaUri;
        return com.psthetech.swara.ui.sharing.SharedAudioDataSource.lookup(uri);
    }

    public void pause() {
        if (queueManager != null) queueManager.pause();
    }

    public void resume() {
        if (queueManager != null) queueManager.resume();
    }

    public void seekTo(long positionMs) {
        if (queueManager != null) {
            Long dur = durationMs.getValue();
            long safePos = Math.max(0, positionMs);
            if (dur != null && dur > 0) {
                safePos = Math.min(safePos, dur);
            }
            queueManager.seekTo(safePos);
            currentPositionMs.setValue(safePos);
        }
    }

    public void skipToNext() {
        if (queueManager != null) queueManager.skipToNext();
    }

    public void skipToPrevious() {
        if (queueManager != null) queueManager.skipToPrevious();
    }

    public void toggleShuffle() {
        if (queueManager != null) queueManager.toggleShuffle();
    }

    public void cycleRepeatMode() {
        if (queueManager != null) queueManager.cycleRepeatMode();
    }

    public void handleSongDeleted(long songId) {
        if (controller == null) return;
        List<Song> queue = currentQueue.getValue();
        if (queue == null || queue.isEmpty()) return;

        Song activeSong = currentSong.getValue();
        boolean isPlayingActive = activeSong != null && activeSong.getId() == songId;

        List<Integer> indicesToRemove = new ArrayList<>();
        for (int i = 0; i < queue.size(); i++) {
            if (queue.get(i).getId() == songId) {
                indicesToRemove.add(i);
            }
        }

        if (indicesToRemove.isEmpty()) return;

        if (isPlayingActive) {
            if (controller.hasNextMediaItem()) {
                controller.seekToNextMediaItem();
            } else {
                controller.stop();
                currentSong.postValue(null);
            }
        }

        for (int i = indicesToRemove.size() - 1; i >= 0; i--) {
            int idx = indicesToRemove.get(i);
            if (idx >= 0 && idx < controller.getMediaItemCount()) {
                controller.removeMediaItem(idx);
            }
        }

        rebuildQueueSnapshot();
    }

    public void removeFromQueue(int index) {
        if (queueManager != null) queueManager.removeFromQueue(index);
    }

    public void moveQueueItem(int fromIndex, int toIndex) {
        if (queueManager != null) queueManager.moveQueueItem(fromIndex, toIndex);
    }

    public void clearQueue() {
        if (queueManager != null) queueManager.clearQueue();
    }

    public void skipToQueueItem(int index) {
        if (queueManager != null) queueManager.skipToQueueItem(index);
    }

    // ===== Convenience Aliases for Fragments =====

    public void playSongs(List<Song> songs, int position) {
        play(songs, position);
    }

    public void playSong(Song song) {
        if (song != null) {
            List<Song> list = new ArrayList<>();
            list.add(song);
            play(list, 0);
        }
    }

    public void togglePlayPause() {
        if (Boolean.TRUE.equals(isPlaying.getValue())) {
            pause();
        } else {
            resume();
        }
    }

    // ===== Korokae Mode (Real-time on-device vocal removal) =====
    //
    // Vocal removal runs inside the playback service's audio pipeline (KorokaeAudioProcessor),
    // so the same MediaItem keeps playing and no files are generated. The ViewModel only sends
    // the SET_KOROKAE session command and mirrors the service's session extras into LiveData.

    private boolean korokaeRequested = false;

    public void toggleKorokaeMode() {
        if (controller == null) return;
        boolean enable = !korokaeRequested;
        korokaeRequested = enable;
        Song song = currentSong.getValue();
        korokaeState.setValue(enable
                ? com.psthetech.swara.domain.model.KorokaeState.processing(song, 0L, 0)
                : com.psthetech.swara.domain.model.KorokaeState.off(song));
        android.os.Bundle args = new android.os.Bundle();
        args.putBoolean(SwaraPlaybackService.EXTRA_KOROKAE_ENABLED, enable);
        controller.sendCustomCommand(
                new androidx.media3.session.SessionCommand(SwaraPlaybackService.COMMAND_SET_KOROKAE,
                        android.os.Bundle.EMPTY),
                args);
    }

    // ===== Vibe Mode (runs in the playback service; mirrored via session extras) =====

    /** Turns Vibe Mode on (starting from the current song) or off. */
    public void setVibeMode(boolean enabled) {
        sendVibeCommand(enabled, -1L);
    }

    /** Plays only {@code song} and starts Vibe Mode from its mood. */
    public void startVibeFrom(@NonNull Song song) {
        sendVibeCommand(true, song.getId());
    }

    private void sendVibeCommand(boolean enabled, long startSongId) {
        if (controller == null) return;
        vibeActive.setValue(enabled); // optimistic; the session extras confirm
        android.os.Bundle args = new android.os.Bundle();
        args.putBoolean(SwaraPlaybackService.EXTRA_VIBE_ENABLED, enabled);
        args.putLong(SwaraPlaybackService.EXTRA_VIBE_START_SONG_ID, startSongId);
        controller.sendCustomCommand(
                new androidx.media3.session.SessionCommand(SwaraPlaybackService.COMMAND_SET_VIBE,
                        android.os.Bundle.EMPTY),
                args);
    }

    /** Plays a voice-chosen artist/album queue; Vibe and Autoplay stay off until the user changes it. */
    public void playVoiceQueue(@NonNull List<Song> songs) {
        if (controller == null || songs.isEmpty()) return;
        long[] ids = new long[songs.size()];
        for (int i = 0; i < ids.length; i++) ids[i] = songs.get(i).getId();
        android.os.Bundle args = new android.os.Bundle();
        args.putLongArray(SwaraPlaybackService.EXTRA_VOICE_SONG_IDS, ids);
        vibeActive.setValue(false);
        controller.sendCustomCommand(
                new androidx.media3.session.SessionCommand(SwaraPlaybackService.COMMAND_VOICE_QUEUE,
                        android.os.Bundle.EMPTY),
                args);
        play(songs, 0);
    }

    /** Lowers playback volume while a voice command is being recorded. */
    public void duckForVoice() { sendSimple(SwaraPlaybackService.COMMAND_VOICE_DUCK); }

    public void unduckForVoice() { sendSimple(SwaraPlaybackService.COMMAND_VOICE_UNDUCK); }

    private void sendSimple(String action) {
        if (controller == null) return;
        controller.sendCustomCommand(
                new androidx.media3.session.SessionCommand(action, android.os.Bundle.EMPTY),
                android.os.Bundle.EMPTY);
    }

    private void applyVibeExtras(@Nullable android.os.Bundle extras) {
        if (extras == null) return;
        boolean active = extras.getBoolean(SwaraPlaybackService.SESSION_EXTRA_VIBE_ACTIVE, false);
        // Controller callbacks arrive on the main looper; setValue keeps ordering with the
        // optimistic update in sendVibeCommand.
        if (Looper.myLooper() == Looper.getMainLooper()) vibeActive.setValue(active);
        else vibeActive.postValue(active);
    }

    /** Maps the service's session extras onto the UI-facing KorokaeState. */
    private void applyKorokaeExtras(@Nullable android.os.Bundle extras) {
        Song song = currentSong.getValue();
        if (extras == null) return;
        audioSessionId = extras.getInt(SwaraPlaybackService.SESSION_EXTRA_AUDIO_SESSION_ID, audioSessionId);
        boolean enabled = extras.getBoolean("korokae_enabled", false);
        boolean active = extras.getBoolean(SwaraPlaybackService.SESSION_EXTRA_KOROKAE_ACTIVE, false);
        String error = extras.getString(SwaraPlaybackService.SESSION_EXTRA_KOROKAE_ERROR);
        korokaeRequested = enabled;
        com.psthetech.swara.domain.model.KorokaeState next;
        if (enabled && error != null) {
            next = com.psthetech.swara.domain.model.KorokaeState.failed(song, error);
        } else if (active) {
            next = com.psthetech.swara.domain.model.KorokaeState.active(song, 0L, "realtime");
        } else if (enabled) {
            next = com.psthetech.swara.domain.model.KorokaeState.processing(song, 0L, 0);
        } else {
            next = com.psthetech.swara.domain.model.KorokaeState.off(song);
        }
        korokaeState.postValue(next);
    }

    public void toggleRepeatMode() {
        cycleRepeatMode();
    }

    public LiveData<Long> getCurrentPosition() {
        return getCurrentPositionMs();
    }

    public LiveData<Boolean> getShuffleMode() {
        return getShuffleEnabled();
    }

    public LiveData<List<Song>> getQueue() {
        return getCurrentQueue();
    }

    // ===== LiveData getters =====

    public LiveData<Song> getCurrentSong() { return currentSong; }
    public LiveData<Boolean> getIsPlaying() { return isPlaying; }
    public LiveData<Long> getCurrentPositionMs() { return currentPositionMs; }
    public LiveData<Long> getDurationMs() { return durationMs; }
    public LiveData<Boolean> getShuffleEnabled() { return shuffleEnabled; }
    public LiveData<Integer> getRepeatMode() { return repeatMode; }
    public LiveData<List<Song>> getCurrentQueue() { return currentQueue; }
    public LiveData<Integer> getCurrentQueueIndex() { return currentQueueIndex; }
    public LiveData<String> getErrorMessage() { return errorMessage; }

    public void refreshCurrentSongArtwork() {
        Song song = currentSong.getValue();
        if (song != null) {
            currentSong.postValue(song);
        }
    }

    /**
     * Updates metadata for a song in-place across current playing state, ExoPlayer timeline,
     * MediaSession, and queue snapshot without interrupting playback or altering seek position.
     */
    public void updateSongMetadataInPlace(@NonNull Song updatedSong) {
        long id = updatedSong.getId();
        songCache.put(id, updatedSong);

        // 1. Update active currentSong if matching
        Song active = currentSong.getValue();
        if (active != null && active.getId() == id) {
            currentSong.setValue(updatedSong);

            if (controller != null) {
                int currentIndex = controller.getCurrentMediaItemIndex();
                if (currentIndex >= 0 && currentIndex < controller.getMediaItemCount()) {
                    MediaItem currentItem = controller.getMediaItemAt(currentIndex);
                    if (currentItem != null && String.valueOf(id).equals(currentItem.mediaId)) {
                        MediaItem newItem = songToMediaItem(updatedSong);
                        controller.replaceMediaItem(currentIndex, newItem);
                    }
                }
            }
        }

        // 2. Update queue snapshot
        boolean queueChanged = false;
        for (int i = 0; i < queueSnapshot.size(); i++) {
            Song s = queueSnapshot.get(i);
            if (s != null && s.getId() == id) {
                queueSnapshot.set(i, updatedSong);
                queueChanged = true;
                if (controller != null && i < controller.getMediaItemCount()) {
                    // Update timeline item in place if not current (current handled above)
                    if (active == null || active.getId() != id) {
                        MediaItem item = controller.getMediaItemAt(i);
                        if (item != null && String.valueOf(id).equals(item.mediaId)) {
                            controller.replaceMediaItem(i, songToMediaItem(updatedSong));
                        }
                    }
                }
            }
        }

        if (queueChanged) {
            currentQueue.setValue(new ArrayList<>(queueSnapshot));
        }
    }

    /**
     * Returns ExoPlayer's audio session ID for the system equalizer.
     * Returns AudioEffect.ERROR_BAD_VALUE (= -6) if the controller is not yet connected.
     */
    public int getAudioSessionId() {
        // Published by SwaraPlaybackService in the session extras.
        return audioSessionId;
    }

    private int audioSessionId = 0;

    // ===== Helpers =====

    private MediaItem songToMediaItem(Song song) {
        MediaItem item = com.psthetech.swara.service.MediaItemFactory.toMediaItem(getApplication(), song);
        Song encoded = com.psthetech.swara.service.MediaItemFactory.toSong(item);
        if (encoded != null) songCache.put(encoded.getId(), encoded);
        return item;
    }

    private List<MediaItem> songsToMediaItems(List<Song> songs) {
        List<MediaItem> items = new ArrayList<>();
        for (Song song : songs) items.add(songToMediaItem(song));
        return items;
    }

    private static class MediaControllerQueueAdapter implements com.psthetech.swara.data.repository.QueueManager.QueueController {
        private final MediaController controller;

        MediaControllerQueueAdapter(MediaController controller) {
            this.controller = controller;
        }

        @Override
        public void setMediaItems(List<MediaItem> items, int startIndex, long startPositionMs) {
            controller.setMediaItems(items, startIndex, startPositionMs);
        }

        @Override
        public void prepare() {
            controller.prepare();
        }

        @Override
        public void play() {
            controller.play();
        }

        @Override
        public void pause() {
            controller.pause();
        }

        @Override
        public void addMediaItem(MediaItem item) {
            controller.addMediaItem(item);
        }

        @Override
        public void addMediaItem(int index, MediaItem item) {
            controller.addMediaItem(index, item);
        }

        @Override
        public void removeMediaItem(int index) {
            controller.removeMediaItem(index);
        }

        @Override
        public void moveMediaItem(int currentIndex, int newIndex) {
            controller.moveMediaItem(currentIndex, newIndex);
        }

        @Override
        public void clearMediaItems() {
            controller.clearMediaItems();
        }

        @Override
        public void stop() {
            controller.stop();
        }

        @Override
        public void seekTo(long positionMs) {
            controller.seekTo(positionMs);
        }

        @Override
        public void seekTo(int mediaItemIndex, long positionMs) {
            controller.seekTo(mediaItemIndex, positionMs);
        }

        @Override
        public void seekToNextMediaItem() {
            controller.seekToNextMediaItem();
        }

        @Override
        public void seekToPreviousMediaItem() {
            controller.seekToPreviousMediaItem();
        }

        @Override
        public int getCurrentMediaItemIndex() {
            return controller.getCurrentMediaItemIndex();
        }

        @Override
        public long getCurrentPosition() {
            return controller.getCurrentPosition();
        }

        @Override
        public boolean getShuffleModeEnabled() {
            return controller.getShuffleModeEnabled();
        }

        @Override
        public void setShuffleModeEnabled(boolean shuffleModeEnabled) {
            controller.setShuffleModeEnabled(shuffleModeEnabled);
        }

        @Override
        public int getRepeatMode() {
            return controller.getRepeatMode();
        }

        @Override
        public void setRepeatMode(int repeatMode) {
            controller.setRepeatMode(repeatMode);
        }

        @Override
        public boolean hasNextMediaItem() {
            return controller.hasNextMediaItem();
        }
    }

    private Song mediaItemToSong(MediaItem item) {
        if (item == null) return null;
        long id = 0;
        try { id = Long.parseLong(item.mediaId); } catch (NumberFormatException ignored) {}
        Song cached = songCache.get(id);
        if (cached != null && cached.getDuration() > 0) return cached;
        Song resolved = com.psthetech.swara.service.MediaItemFactory.toSong(item);
        if (resolved != null) songCache.put(id, resolved);
        return resolved;
    }

    private void rebuildQueueSnapshot() {
        if (controller == null) return;
        queueSnapshot.clear();
        int count = controller.getMediaItemCount();
        for (int i = 0; i < count; i++) {
            queueSnapshot.add(mediaItemToSong(controller.getMediaItemAt(i)));
        }
        currentQueue.postValue(new ArrayList<>(queueSnapshot));
        currentQueueIndex.postValue(controller.getCurrentMediaItemIndex());
    }

    @Override
    protected void onCleared() {
        positionHandler.removeCallbacks(positionUpdater);
        if (controller != null) {
            controller.removeListener(playerListener);
        }
        MediaController.releaseFuture(controllerFuture);
        super.onCleared();
    }
}
