package com.psthetech.swara.service;

import android.app.PendingIntent;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioSink;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;
import androidx.media3.session.SessionCommand;
import androidx.media3.session.SessionCommands;
import androidx.media3.session.SessionError;
import androidx.media3.session.SessionResult;

import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.psthetech.swara.korokae.KorokaeAudioProcessor;
import com.psthetech.swara.korokae.KorokaeModelProvider;
import com.psthetech.swara.listenbrainz.ListenBrainzScrobbler;

import com.psthetech.swara.SwaraApplication;
import com.psthetech.swara.R;
import com.psthetech.swara.data.db.AppDatabase;
import com.psthetech.swara.data.db.dao.ListenEventDao;
import com.psthetech.swara.data.db.entity.ListenEvent;
import com.psthetech.swara.data.repository.MusicRepository;
import com.psthetech.swara.vibe.EventClassifier;
import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.ui.MainActivity;
import com.psthetech.swara.util.SleepTimerManager;
import com.psthetech.swara.widget.SwaraWidgetUpdater;

/**
 * Swara V2 Playback Service — the authoritative playback engine.
 *
 * Architecture:
 *  - Extends MediaSessionService (Media3) — handles foreground service, notification, MediaSession
 *  - ExoPlayer is the single source of playback state (queue, position, playing/paused)
 *  - MediaSession exposes ExoPlayer to the UI layer (MediaController) and the system
 *    (notification, lock screen, Bluetooth controls)
 *  - The UI layer interacts ONLY via MediaController — no direct service references
 *
 * Background Playback:
 *  - MediaSessionService keeps the foreground notification active while playing
 *  - onTaskRemoved is NOT overridden — background playback continues when task is swiped away
 *  - When the user dismisses the notification, Media3 handles teardown automatically
 *
 * Audio Focus:
 *  - Handled by ExoPlayer via setAudioAttributes(..., handleAudioFocus = true)
 *  - No manual AudioManager focus management needed
 *
 * Headphone Unplug:
 *  - Handled by ExoPlayer via setHandleAudioBecomingNoisy(true)
 */
@UnstableApi
public class SwaraPlaybackService extends MediaSessionService {

    private static final String TAG = "SwaraPlaybackService";
    public static final String COMMAND_PLAY_SHARED_TRACK = "com.psthetech.swara.PLAY_SHARED_TRACK";
    public static final String EXTRA_SHARED_FILE = "shared_file";
    public static final String EXTRA_SHARED_TITLE = "shared_title";
    public static final String EXTRA_SHARED_POSITION = "shared_position";
    public static final String COMMAND_PLAY_HTTPS_AUDIO = "com.psthetech.swara.PLAY_HTTPS_AUDIO";
    public static final String EXTRA_HTTPS_AUDIO_URL = "https_audio_url";
    public static final String EXTRA_HTTPS_AUDIO_TITLE = "https_audio_title";
    public static final String COMMAND_SET_SKIP_SILENCE = "com.psthetech.swara.SET_SKIP_SILENCE";
    public static final String COMMAND_GET_AUDIO_STATS = "com.psthetech.swara.GET_AUDIO_STATS";
    public static final String EXTRA_SKIP_SILENCE = "skip_silence";
    public static final String STATS_SOURCE_CONTAINER = "source_container";
    public static final String STATS_SOURCE_MIME = "source_mime";
    public static final String STATS_SOURCE_CODECS = "source_codecs";
    public static final String STATS_SOURCE_RATE = "source_rate";
    public static final String STATS_SOURCE_CHANNELS = "source_channels";
    public static final String STATS_SOURCE_BITRATE = "source_bitrate";
    public static final String STATS_SOURCE_PCM_ENCODING = "source_pcm_encoding";
    public static final String STATS_OUTPUT_RATE = "output_rate";
    public static final String STATS_OUTPUT_CHANNELS = "output_channels";
    public static final String STATS_OUTPUT_ENCODING = "output_encoding";
    private static final String PREF_PLAYBACK_SPEED = "playback_speed";
    private SharedPreferences audioControls;
    private AudioSink.AudioTrackConfig audioTrackConfig;
    private android.net.Uri sharedTrackUri;
    private long nextTransientTrackId = -2;
    private final PlaybackNetworkDataSource.StreamRegistry streams =
            new PlaybackNetworkDataSource.StreamRegistry();

    /** Custom session command turning Korokae vocal removal on or off. */
    public static final String COMMAND_SET_KOROKAE = "com.psthetech.swara.SET_KOROKAE";
    public static final String EXTRA_KOROKAE_ENABLED = "enabled";
    /** Session extras key: true while Korokae is engaged (model loaded + enabled). */
    public static final String SESSION_EXTRA_KOROKAE_ACTIVE = "korokae_active";
    /** Session extras key: non-null when the model failed to load or a song could not be done. */
    public static final String SESSION_EXTRA_KOROKAE_ERROR = "korokae_error";
    /** Set only by Korokae v2: the {@code KorokaeState.Status} name, with the details below. */
    public static final String SESSION_EXTRA_KOROKAE_STATUS = "korokae_status";
    public static final String SESSION_EXTRA_KOROKAE_SONG_ID = "korokae_song_id";
    public static final String SESSION_EXTRA_KOROKAE_GENERATION = "korokae_generation";
    public static final String SESSION_EXTRA_KOROKAE_PERCENT = "korokae_percent";
    public static final String SESSION_EXTRA_KOROKAE_PATH = "korokae_path";
    /** Custom session command (used by the widget): toggle Korokae on/off. */
    public static final String COMMAND_TOGGLE_KOROKAE = "com.psthetech.swara.TOGGLE_KOROKAE";
    /** Custom session command (used by the widget): favorite / unfavorite the current song. */
    public static final String COMMAND_TOGGLE_FAVORITE = "com.psthetech.swara.TOGGLE_FAVORITE";
    /** Session extras key: ExoPlayer's audio session ID, for the system equalizer. */
    public static final String SESSION_EXTRA_AUDIO_SESSION_ID = "audio_session_id";
    /** Custom session command: turn Vibe Mode on/off, optionally starting from a song. */
    public static final String COMMAND_VOICE_QUEUE = "com.psthetech.swara.VOICE_QUEUE";
    public static final String EXTRA_VOICE_SONG_IDS = "voice_song_ids";
    public static final String COMMAND_VOICE_DUCK = "com.psthetech.swara.VOICE_DUCK";
    public static final String COMMAND_VOICE_UNDUCK = "com.psthetech.swara.VOICE_UNDUCK";
    private static final float VOICE_DUCK_VOLUME = 0.15f;
    private static final long VOICE_DUCK_TIMEOUT_MS = 8000L;

    public static final String COMMAND_SET_VIBE = "com.psthetech.swara.SET_VIBE";
    /** Vibe on (from the current song) or off; used by the widget. */
    public static final String COMMAND_TOGGLE_VIBE = "com.psthetech.swara.TOGGLE_VIBE";
    public static final String EXTRA_VIBE_ENABLED = "enabled";
    /** Optional long: play only this song and start Vibe Mode from it (-1 / absent = current). */
    public static final String EXTRA_VIBE_START_SONG_ID = "start_song_id";
    /** Session extras key: true while Vibe Mode is on. */
    public static final String SESSION_EXTRA_VIBE_ACTIVE = "vibe_active";

    /** Stop auto-skipping after this many consecutive unplayable items. */
    private static final int MAX_CONSECUTIVE_ERRORS = 5;
    private int consecutiveErrors = 0;

    private com.psthetech.swara.data.repository.PlayHistoryRepository historyRepository;
    private PlaybackStateStore playbackStateStore;
    private static final long STATE_SAVE_INTERVAL_MS = 10_000L;
    private final Runnable periodicStateSave = new Runnable() {
        @Override
        public void run() {
            if (player == null || !player.isPlaying()) return;
            saveState();
            if (listenTracker != null) listenTracker.checkpoint();
            listenBrainz.update(player, false);
            mainHandler.postDelayed(this, STATE_SAVE_INTERVAL_MS);
        }
    };

    private ExoPlayer player;
    private MediaSession mediaSession;
    private KorokaeModelProvider korokaeModelProvider;
    private KorokaeAudioProcessor korokaeProcessor;
    /** Korokae v2; null while unavailable, when the real-time processor above serves instead. */
    @Nullable private KorokaePlayback korokaePlayback;
    /** The v2 model is being checked; a toggle meanwhile is kept in korokaeRequested. */
    private boolean korokaePreparing;
    private boolean korokaeRequested;
    private VibeController vibeController;
    private final VoiceQueueGuard voiceQueueGuard = new VoiceQueueGuard();
    private boolean voiceDucked;
    private float preDuckVolume = 1f;
    private final Runnable voiceUnduck = this::voiceUnduckNow;
    /** Swara Wrapped: real listening time and play counts into never-trimmed aggregates. */
    private com.psthetech.swara.wrapped.ListenTracker listenTracker;
    private ListenBrainzScrobbler listenBrainz;
    /** The current item has not yet logged its TYPE_PLAY listen event. */
    private boolean playEventPending = false;
    private final android.os.Handler mainHandler = new android.os.Handler(android.os.Looper.getMainLooper());

    // Drives the widget seekbar while playing (only when a widget is placed)
    private static final long WIDGET_TICK_MS = 1000L;
    private final Runnable widgetTicker = new Runnable() {
        @Override
        public void run() {
            if (player == null || !player.isPlaying()) return;
            if (SwaraWidgetUpdater.hasPlacedWidgets(SwaraPlaybackService.this)) {
                pushWidgetUpdateNow();
                mainHandler.postDelayed(this, WIDGET_TICK_MS);
            }
        }
    };

    // Favorite ids mirrored from Room so the widget heart reflects in-app changes too
    private final java.util.Set<Long> favoriteIds = new java.util.HashSet<>();
    private com.psthetech.swara.data.repository.FavoritesRepository favoritesRepository;
    private androidx.lifecycle.LiveData<java.util.List<com.psthetech.swara.data.db.entity.FavoriteSong>> favoritesLive;
    private final androidx.lifecycle.Observer<java.util.List<com.psthetech.swara.data.db.entity.FavoriteSong>> favoritesObserver =
            list -> {
                favoriteIds.clear();
                if (list != null) {
                    for (com.psthetech.swara.data.db.entity.FavoriteSong f : list) favoriteIds.add(f.id);
                }
                pushWidgetUpdateNow();
            };

    @Override
    public void onCreate() {
        super.onCreate();

        // Build ExoPlayer with automatic audio focus and headphone-unplug handling
        AudioAttributes audioAttributes = new AudioAttributes.Builder()
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .setUsage(C.USAGE_MEDIA)
                .build();

        korokaeModelProvider = new KorokaeModelProvider(this);
        korokaeProcessor = new KorokaeAudioProcessor(korokaeModelProvider);
        korokaeModelProvider.setListener((available, error) ->
                mainHandler.post(this::publishKorokaeState));

        // Real-time vocal removal runs inside the audio sink's processor chain. The Deck spectrum
        // tap comes after it, so Korokae's input is untouched and the bars show what is heard.
        final com.psthetech.swara.audio.spectrum.SpectrumTap spectrumTap =
                com.psthetech.swara.audio.spectrum.SpectrumTap.shared();
        final com.psthetech.swara.audio.spectrum.SpectrumTapProcessor spectrumProcessor =
                new com.psthetech.swara.audio.spectrum.SpectrumTapProcessor(spectrumTap);
        DefaultRenderersFactory renderersFactory = new DefaultRenderersFactory(this) {
            @Override
            protected AudioSink buildAudioSink(@NonNull android.content.Context context,
                                               boolean enableFloatOutput,
                                               boolean enableAudioTrackPlaybackParams) {
                return new DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(false)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .setAudioProcessors(new androidx.media3.common.audio.AudioProcessor[]{
                                korokaeProcessor, spectrumProcessor})
                        .build();
            }
        };

        var dataSource = new androidx.media3.datasource.DefaultDataSource.Factory(this,
                () -> new PlaybackNetworkDataSource(streams));
        KorokaeSource korokaeSource = new KorokaeSource(dataSource);
        player = new ExoPlayer.Builder(this, renderersFactory)
                .setMediaSourceFactory(new androidx.media3.exoplayer.source.DefaultMediaSourceFactory(korokaeSource))
                .setAudioAttributes(audioAttributes, /* handleAudioFocus */ true)
                .setHandleAudioBecomingNoisy(true)
                .build();
        audioControls = getSharedPreferences("audio_playback_controls", MODE_PRIVATE);
        float speed = audioControls.getFloat(PREF_PLAYBACK_SPEED, 1f);
        if (speed >= 0.5f && speed <= 2f) player.setPlaybackSpeed(speed);
        player.setSkipSilenceEnabled(audioControls.getBoolean(EXTRA_SKIP_SILENCE, false));

        // The spectrum reads one AudioTrack buffer behind the tap, to match what is heard.
        player.addAnalyticsListener(new androidx.media3.exoplayer.analytics.AnalyticsListener() {
            @Override
            public void onAudioTrackInitialized(@NonNull EventTime eventTime,
                    @NonNull AudioSink.AudioTrackConfig config) {
                audioTrackConfig = config;
                if (config.encoding == C.ENCODING_PCM_16BIT) {
                    spectrumTap.setOutputBuffer(config.sampleRate,
                            Integer.bitCount(config.channelConfig), config.bufferSize);
                }
            }

            @Override
            public void onAudioTrackReleased(@NonNull EventTime eventTime,
                    @NonNull AudioSink.AudioTrackConfig config) {
                audioTrackConfig = null;
            }
        });

        listenTracker = com.psthetech.swara.wrapped.RoomListenSink.newTracker(this);
        listenBrainz = new ListenBrainzScrobbler(this);
        vibeController = new VibeController(this, player, mainHandler, () -> {
            publishKorokaeState();
            saveState();
            pushWidgetUpdateNow();
        });

        vibeController.setAutoplaySuppressed(voiceQueueGuard::isActive);

        // Notify SleepTimerManager when the song changes, and push widget updates
        player.addListener(new Player.Listener() {

            @Override
            public void onEvents(@NonNull Player source, @NonNull Player.Events events) {
                listenBrainz.update(source, events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION));
            }

            @Override
            public void onPlaybackParametersChanged(@NonNull PlaybackParameters parameters) {
                if (parameters.speed >= 0.5f && parameters.speed <= 2f) {
                    audioControls.edit().putFloat(PREF_PLAYBACK_SPEED, parameters.speed).apply();
                }
            }

            @Override
            public void onTimelineChanged(@NonNull androidx.media3.common.Timeline timeline, int reason) {
                if (reason != Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) return;
                streams.releaseIfRemoved(player);
                if (!voiceQueueGuard.isActive()) return;
                java.util.List<Long> ids = new java.util.ArrayList<>();
                for (int i = 0; i < player.getMediaItemCount(); i++) {
                    long id = songIdOf(player.getMediaItemAt(i));
                    ids.add(id);
                }
                voiceQueueGuard.onPlaylistChanged(ids);
            }

            @Override
            public void onMediaItemTransition(@Nullable MediaItem mediaItem, int reason) {
                // Push widget update with new track info
                pushWidgetUpdate(mediaItem, player.isPlaying());
                saveState();
                // TYPE_PLAY is logged once per item, when it actually plays: a paused queue
                // restore logs nothing, resuming from pause logs once.
                listenTracker.onCurrentItemChanged(songIdOf(mediaItem));
                playEventPending = mediaItem != null;
                if (playEventPending && player.isPlaying()) {
                    playEventPending = false;
                    recordListenEvent(mediaItem, ListenEvent.TYPE_PLAY, 0L);
                    listenTracker.onItemStarted(songIdOf(mediaItem));
                }
                vibeController.onMediaItemTransition(mediaItem, reason);
                if (korokaePlayback != null) korokaePlayback.onMediaItemChanged(mediaItem);
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                // Push widget update when play/pause state changes
                MediaItem current = player.getCurrentMediaItem();
                listenTracker.onIsPlayingChanged(isPlaying);
                pushWidgetUpdate(current, isPlaying);
                mainHandler.removeCallbacks(widgetTicker);
                mainHandler.removeCallbacks(periodicStateSave);
                if (isPlaying) {
                    if (playEventPending && current != null) {
                        playEventPending = false;
                        recordListenEvent(current, ListenEvent.TYPE_PLAY, 0L);
                        listenTracker.onItemStarted(songIdOf(current));
                    }
                    mainHandler.postDelayed(widgetTicker, WIDGET_TICK_MS);
                    mainHandler.postDelayed(periodicStateSave, STATE_SAVE_INTERVAL_MS);
                } else if (korokaePlayback == null || !korokaePlayback.isSwapping()) {
                    // Paused or stopped: count the listen so far and remember the position.
                    recordPlay(current, player.getCurrentPosition());
                    saveState();
                }
            }

            @Override
            public void onPlayWhenReadyChanged(boolean playWhenReady, int reason) {
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                    // Paused at the end of the item because "sleep after this song" is armed.
                    SleepTimerManager.getInstance().onCurrentItemEnded();
                }
            }

            @Override
            public void onPositionDiscontinuity(@NonNull Player.PositionInfo oldPosition,
                                                @NonNull Player.PositionInfo newPosition,
                                                int reason) {
                // Leaving an item (auto-advance, repeat-one loop, skip) counts as a listen of
                // the old item up to where it was left.
                boolean leftItem = reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION
                        || oldPosition.mediaItemIndex != newPosition.mediaItemIndex;
                if (leftItem && oldPosition.mediaItem != null) {
                    long listened = reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION
                            ? Long.MAX_VALUE // finished naturally
                            : oldPosition.positionMs;
                    recordPlay(oldPosition.mediaItem, listened);
                }
                // Listen events (taste signals): separate from play history above.
                boolean sameIndex = oldPosition.mediaItemIndex == newPosition.mediaItemIndex;
                boolean autoTransition = reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION;
                boolean sameItemRestarted = sameIndex && (autoTransition
                        || (reason == Player.DISCONTINUITY_REASON_SEEK
                        && newPosition.positionMs <= 1000 && oldPosition.positionMs > 5000));
                if ((autoTransition || !sameIndex || sameItemRestarted)
                        && oldPosition.mediaItem != null) {
                    Song left = MediaItemFactory.toSong(oldPosition.mediaItem);
                    long duration = left != null ? left.getDuration() : 0L;
                    int type = EventClassifier.classifyLeave(oldPosition.positionMs, duration,
                            autoTransition, sameItemRestarted);
                    recordListenEvent(oldPosition.mediaItem, type, oldPosition.positionMs);
                    if (left != null) {
                        if (left.getId() > 0) {
                            listenTracker.onLeaveItem(left.getId(), type);
                            vibeController.onItemLeft(left.getId(), type);
                        }
                    }
                }
                // Seeks (in-app, notification or widget) re-base the widget seekbar + timers
                if (reason == Player.DISCONTINUITY_REASON_SEEK
                        || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) {
                    pushWidgetUpdateNow();
                }
            }

            @Override
            public void onPlaybackSuppressionReasonChanged(int reason) {
                if (korokaePlayback != null) korokaePlayback.onPlaybackStateOrSuppressionChanged();
            }

            @Override
            public void onPlaybackStateChanged(int playbackState) {
                if (korokaePlayback != null) korokaePlayback.onPlaybackStateOrSuppressionChanged();
                // Duration becomes known at READY; refresh so the remaining time is right
                if (playbackState == Player.STATE_READY) {
                    consecutiveErrors = 0;
                    pushWidgetUpdateNow();
                } else if (playbackState == Player.STATE_ENDED) {
                    // Queue finished: an armed end-of-song timer is satisfied too.
                    SleepTimerManager.getInstance().onCurrentItemEnded();
                    // A Vibe/Autoplay refill that found nothing earlier gets one more try.
                    if (vibeController != null) vibeController.onPlaybackEnded();
                }
            }

            @Override
            public void onPlayerError(@NonNull androidx.media3.common.PlaybackException error) {
                if (PlaybackNetworkDataSource.isStream(player.getCurrentMediaItem())) {
                    Log.w(TAG, "HTTPS audio playback error (" + error.getErrorCodeName() + ")");
                } else {
                    Log.e(TAG, "Playback error, skipping item", error);
                }
                if (korokaePlayback != null && korokaePlayback.recoverFromError()) {
                    player.prepare(); // the original, from the same position
                    return;
                }
                // After an error the player is IDLE; it must be re-prepared to continue.
                consecutiveErrors++;
                if (consecutiveErrors <= MAX_CONSECUTIVE_ERRORS && player.hasNextMediaItem()) {
                    player.seekToNextMediaItem();
                    player.prepare();
                    player.play();
                }
            }

            @Override
            public void onAudioSessionIdChanged(int audioSessionId) {
                openEqualizerSession(audioSessionId);
                publishKorokaeState();
            }
        });

        historyRepository = new com.psthetech.swara.data.repository.PlayHistoryRepository(
                com.psthetech.swara.data.db.AppDatabase.getInstance(this));
        playbackStateStore = new PlaybackStateStore(this);

        SleepTimerManager.getInstance().setPlaybackHooks(new SleepTimerManager.PlaybackHooks() {
            @Override
            public void pauseNow() {
                if (player != null) player.pause();
            }

            @Override
            public void setPauseAtEndOfCurrentItem(boolean pause) {
                if (player != null) player.setPauseAtEndOfMediaItems(pause);
            }
        });

        favoritesRepository = new com.psthetech.swara.data.repository.FavoritesRepository(
                com.psthetech.swara.data.db.AppDatabase.getInstance(this));
        favoritesLive = favoritesRepository.getFavoritesLive();
        favoritesLive.observeForever(favoritesObserver);

        // PendingIntent to open the app from the notification
        PendingIntent activityIntent = PendingIntent.getActivity(
                this, 0,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        mediaSession = new MediaSession.Builder(this, player)
                .setSessionActivity(activityIntent)
                .setCallback(new CustomCallback())
                .build();

        prepareKorokaeV2(korokaeSource);
        openEqualizerSession(player.getAudioSessionId());
        restoreState();

        Log.d(TAG, "SwaraPlaybackService created");
    }

    // ===== Korokae =====

    /** Switches to Korokae v2 once its model is ready. Without one, nothing changes. */
    private void prepareKorokaeV2(KorokaeSource source) {
        com.psthetech.swara.korokae.v2.KorokaeV2 v2 =
                com.psthetech.swara.korokae.v2.KorokaeV2.find(this);
        if (v2 == null) return;
        korokaePreparing = true;
        KorokaePlayback.prepare(this, player, source, mainHandler, v2, state -> {
            publishKorokaeState();
            // Progress is not shown on the widget, so it is not redrawn for each step.
            if (!state.isProcessing() || state.getProgressPercent() == 0) pushWidgetUpdateNow();
        }, ready -> {
            korokaePreparing = false;
            if (player == null) {
                if (ready != null) ready.release();
                return;
            }
            korokaePlayback = ready;
            if (ready != null) ready.onMediaItemChanged(player.getCurrentMediaItem());
            if (korokaeRequested) setKorokaeEnabled(true);
        });
    }

    private void setKorokaeEnabled(boolean enable) {
        if (korokaePreparing) {
            korokaeRequested = enable;
        } else if (korokaePlayback != null) {
            korokaePlayback.setEnabled(enable);
        } else {
            korokaeProcessor.setEnabled(enable);
            if (enable) korokaeModelProvider.loadAsync();
        }
        publishKorokaeState();
        pushWidgetUpdateNow();
    }

    private boolean isKorokaeOn() {
        if (korokaePreparing) return korokaeRequested;
        if (korokaePlayback != null) return korokaePlayback.isOn();
        return korokaeProcessor != null && korokaeProcessor.isEnabled();
    }

    // ===== Play history =====

    private static long songIdOf(@Nullable MediaItem item) {
        if (item == null) return -1L;
        try {
            return Long.parseLong(item.mediaId);
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    private void recordPlay(@Nullable MediaItem item, long positionMs) {
        Song song = MediaItemFactory.toSong(item);
        if (song != null && song.getId() > 0 && historyRepository != null) {
            historyRepository.maybeRecordPlay(song, positionMs);
        }
    }

    private void recordListenEvent(@Nullable MediaItem item, int type, long positionMs) {
        final Song song = MediaItemFactory.toSong(item);
        if (song == null || song.getId() <= 0) return;
        final long now = System.currentTimeMillis();
        final int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        final long songId = song.getId();
        final android.content.Context ctx = getApplicationContext();
        SwaraApplication.getInstance().getDbExecutor().execute(() -> {
            try {
                ListenEventDao dao = AppDatabase.getInstance(ctx).listenEventDao();
                ListenEvent e = new ListenEvent();
                e.songId = songId;
                e.type = type;
                e.positionMs = positionMs;
                e.timestamp = now;
                e.hourOfDay = hour;
                dao.insert(e);
                dao.trimTo(5000);
            } catch (Exception ex) {
                Log.w(TAG, "Failed to record listen event", ex);
            }
        });
    }

    // ===== Equalizer =====

    private int openedEqSessionId = C.AUDIO_SESSION_ID_UNSET;

    /** Lets system / third-party equalizers attach effects to our audio session. */
    private void openEqualizerSession(int sessionId) {
        if (sessionId == openedEqSessionId) return;
        closeEqualizerSession();
        if (sessionId == C.AUDIO_SESSION_ID_UNSET) return;
        Intent open = new Intent(android.media.audiofx.AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION);
        open.putExtra(android.media.audiofx.AudioEffect.EXTRA_AUDIO_SESSION, sessionId);
        open.putExtra(android.media.audiofx.AudioEffect.EXTRA_PACKAGE_NAME, getPackageName());
        open.putExtra(android.media.audiofx.AudioEffect.EXTRA_CONTENT_TYPE,
                android.media.audiofx.AudioEffect.CONTENT_TYPE_MUSIC);
        sendBroadcast(open);
        openedEqSessionId = sessionId;
        com.psthetech.swara.audio.SwaraEqualizer.get(this).attach(sessionId);
    }

    private void closeEqualizerSession() {
        if (openedEqSessionId == C.AUDIO_SESSION_ID_UNSET) return;
        com.psthetech.swara.audio.SwaraEqualizer.get(this).release();
        Intent close = new Intent(android.media.audiofx.AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION);
        close.putExtra(android.media.audiofx.AudioEffect.EXTRA_AUDIO_SESSION, openedEqSessionId);
        close.putExtra(android.media.audiofx.AudioEffect.EXTRA_PACKAGE_NAME, getPackageName());
        sendBroadcast(close);
        openedEqSessionId = C.AUDIO_SESSION_ID_UNSET;
    }

    // ===== Queue persistence (resume after the process is killed) =====

    private void saveState() {
        if (player == null || playbackStateStore == null) return;
        if (player.getCurrentMediaItem() != null && songIdOf(player.getCurrentMediaItem()) <= 0) return;
        int count = player.getMediaItemCount();
        long[] ids = new long[count];
        int localCount = 0;
        int localIndex = 0;
        int currentIndex = player.getCurrentMediaItemIndex();
        for (int i = 0; i < count; i++) {
            long id = songIdOf(player.getMediaItemAt(i));
            if (id <= 0) continue;
            if (i == currentIndex) localIndex = localCount;
            ids[localCount++] = id;
        }
        playbackStateStore.save(new PlaybackStateStore.State(java.util.Arrays.copyOf(ids, localCount),
                localIndex, player.getCurrentPosition(),
                player.getShuffleModeEnabled(), player.getRepeatMode(),
                vibeController.serializedSession(), vibeController.vibePickIds(),
                vibeController.skippedIds()));
    }

    private void restoreState() {
        PlaybackStateStore.State saved = playbackStateStore.load();
        if (saved == null || saved.songIds.length == 0) return;
        com.psthetech.swara.SwaraApplication.getInstance().getIoExecutor().execute(() -> {
            MusicRepository repo = new MusicRepository(this);
            java.util.List<MediaItem> items = new java.util.ArrayList<>();
            int startIndex = 0;
            boolean currentMissing = false;
            for (int i = 0; i < saved.songIds.length; i++) {
                Song song;
                try {
                    song = repo.getSongById(saved.songIds[i]);
                } catch (SecurityException e) {
                    return; // no media permission yet
                }
                if (i == saved.index) {
                    startIndex = items.size();
                    currentMissing = song == null;
                }
                if (song == null) continue; // deleted since last run
                items.add(MediaItemFactory.toMediaItem(this, song));
            }
            if (items.isEmpty()) return;
            final int start = Math.min(startIndex, items.size() - 1);
            final long startPosition = currentMissing ? 0 : saved.positionMs;
            mainHandler.post(() -> {
                // Don't clobber a queue the user started while we were loading.
                if (player == null || player.getMediaItemCount() > 0) return;
                player.setShuffleModeEnabled(saved.shuffle);
                player.setRepeatMode(saved.repeatMode);
                vibeController.expectPlaylistChange(items.get(start).mediaId);
                player.setMediaItems(items, start, startPosition);
                player.prepare();
                vibeController.restore(saved.vibeState, saved.vibePickIds, saved.vibeSkippedIds);
            });
        });
    }

    @Nullable
    @Override
    public MediaSession onGetSession(@NonNull MediaSession.ControllerInfo controllerInfo) {
        return mediaSession;
    }

    private void voiceUnduckNow() {
        mainHandler.removeCallbacks(voiceUnduck);
        if (voiceDucked && player != null) player.setVolume(preDuckVolume);
        voiceDucked = false;
    }

    @Override
    public void onDestroy() {
        Log.d(TAG, "SwaraPlaybackService destroying");
        if (favoritesLive != null) favoritesLive.removeObserver(favoritesObserver);
        mainHandler.removeCallbacks(widgetTicker);
        mainHandler.removeCallbacks(periodicStateSave);
        mainHandler.removeCallbacks(voiceUnduck);
        if (player != null) {
            recordPlay(player.getCurrentMediaItem(), player.getCurrentPosition());
            saveState();
            listenBrainz.update(player, false);
        }
        if (listenTracker != null) listenTracker.checkpoint();
        if (vibeController != null) vibeController.release();
        if (korokaePlayback != null) korokaePlayback.release();
        com.psthetech.swara.audio.SwaraEqualizer.get(this).release();
        SleepTimerManager.getInstance().setPlaybackHooks(null);
        closeEqualizerSession();
        if (korokaeModelProvider != null) {
            korokaeModelProvider.setListener(null);
            korokaeModelProvider.shutdown();
        }
        if (mediaSession != null) {
            mediaSession.release();
            mediaSession = null;
        }
        if (player != null) {
            player.release();
            player = null;
        }
        com.psthetech.swara.ui.sharing.SharedAudioDataSource.release(sharedTrackUri);
        super.onDestroy();
    }

    /**
     * Resolve the Song for the given MediaItem and push a widget update.
     * Called from the Player.Listener on track transitions and play/pause changes.
     *
     * Song resolution priority:
     *   1. MusicRepository.getCanonicalSong() — has full metadata including albumId
     *   2. MediaItem.mediaMetadata fields — fallback if not in repo cache yet
     */
    private void pushWidgetUpdate(@Nullable MediaItem mediaItem, boolean isPlaying) {
        Song song = null;
        if (mediaItem != null) {
            try {
                long id = Long.parseLong(mediaItem.mediaId);
                song = MusicRepository.getCanonicalSong(id);
                if (song == null) {
                    // Decode from the item's metadata so the widget still updates
                    song = MediaItemFactory.toSong(mediaItem);
                }
            } catch (NumberFormatException ignored) { /* mediaId not a song ID */ }
        }
        long pos = player != null ? player.getCurrentPosition() : 0;
        long dur = player != null ? player.getDuration() : C.TIME_UNSET;
        if (dur == C.TIME_UNSET || dur <= 0) dur = song != null ? song.getDuration() : 0;
        boolean favorite = song != null && favoriteIds.contains(song.getId());
        boolean korokae = isKorokaeOn();
        boolean vibe = vibeController != null && vibeController.isActive();
        SwaraWidgetUpdater.pushUpdate(this, song,
                new SwaraWidgetUpdater.State(isPlaying, pos, dur, favorite, korokae, vibe));
    }

    /** Push the widget with the player's current item / state. */
    private void pushWidgetUpdateNow() {
        if (player == null) return;
        pushWidgetUpdate(player.getCurrentMediaItem(), player.isPlaying());
    }

    @Nullable
    private Song currentSong() {
        if (player == null || player.getCurrentMediaItem() == null) return null;
        try {
            return MusicRepository.getCanonicalSong(Long.parseLong(player.getCurrentMediaItem().mediaId));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Bundle buildKorokaeExtras() {
        Bundle extras = new Bundle();
        if (korokaePlayback != null) {
            com.psthetech.swara.domain.model.KorokaeState state = korokaePlayback.getState();
            Song song = state.getOriginalSong();
            extras.putBoolean(SESSION_EXTRA_KOROKAE_ACTIVE, state.isActive());
            extras.putBoolean("korokae_enabled", korokaePlayback.isOn());
            extras.putString(SESSION_EXTRA_KOROKAE_ERROR, state.getMessage());
            extras.putString(SESSION_EXTRA_KOROKAE_STATUS, state.getStatus().name());
            extras.putLong(SESSION_EXTRA_KOROKAE_SONG_ID, song != null ? song.getId() : -1L);
            extras.putLong(SESSION_EXTRA_KOROKAE_GENERATION, state.getGenerationId());
            extras.putInt(SESSION_EXTRA_KOROKAE_PERCENT, state.getProgressPercent());
            extras.putString(SESSION_EXTRA_KOROKAE_PATH, state.getInstrumentalPath());
        } else {
            boolean ready = korokaeModelProvider.getIfLoaded() != null;
            extras.putBoolean(SESSION_EXTRA_KOROKAE_ACTIVE, ready && korokaeProcessor.isEnabled());
            extras.putBoolean("korokae_enabled", isKorokaeOn());
            extras.putString(SESSION_EXTRA_KOROKAE_ERROR, korokaeModelProvider.getError());
        }
        if (player != null) {
            extras.putInt(SESSION_EXTRA_AUDIO_SESSION_ID, player.getAudioSessionId());
            extras.putBoolean(EXTRA_SKIP_SILENCE, player.getSkipSilenceEnabled());
        }
        extras.putBoolean(SESSION_EXTRA_VIBE_ACTIVE, vibeController != null && vibeController.isActive());
        return extras;
    }

    private void publishKorokaeState() {
        if (mediaSession != null) {
            mediaSession.setSessionExtras(buildKorokaeExtras());
        }
    }

    @Nullable
    private Format selectedAudioFormat() {
        Format selected = null;
        int selectedCount = 0;
        Format rendererInput = player.getAudioFormat();
        for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
            if (group.getType() != C.TRACK_TYPE_AUDIO) continue;
            for (int index = 0; index < group.length; index++) {
                if (!group.isTrackSelected(index)) continue;
                Format format = group.getTrackFormat(index);
                if (format.equals(rendererInput)) return rendererInput;
                selected = format;
                selectedCount++;
            }
        }
        return selectedCount == 1 ? selected : null;
    }

    private Bundle buildAudioStats() {
        Bundle stats = new Bundle();
        if (player.getCurrentMediaItem() == null) return stats;
        Format format = selectedAudioFormat();
        if (format != null) {
            stats.putString(STATS_SOURCE_CONTAINER, format.containerMimeType);
            stats.putString(STATS_SOURCE_MIME, format.sampleMimeType);
            stats.putString(STATS_SOURCE_CODECS, format.codecs);
            stats.putInt(STATS_SOURCE_RATE, format.sampleRate);
            stats.putInt(STATS_SOURCE_CHANNELS, format.channelCount);
            stats.putInt(STATS_SOURCE_BITRATE, format.averageBitrate);
            stats.putInt(STATS_SOURCE_PCM_ENCODING, format.pcmEncoding);
        }
        if (audioTrackConfig != null && player.getPlaybackState() == Player.STATE_READY) {
            stats.putInt(STATS_OUTPUT_RATE, audioTrackConfig.sampleRate);
            stats.putInt(STATS_OUTPUT_CHANNELS, Integer.bitCount(audioTrackConfig.channelConfig));
            stats.putInt(STATS_OUTPUT_ENCODING, audioTrackConfig.encoding);
        }
        return stats;
    }

    /**
     * Custom MediaSession.Callback — handles commands from the notification and external controllers.
     * ExoPlayer already handles most commands automatically via MediaSession integration.
     */
    private SessionResult playSharedTrack(Bundle args) {
        String path = args.getString(EXTRA_SHARED_FILE);
        String title = args.getString(EXTRA_SHARED_TITLE);
        if (path == null || title == null) {
            return new SessionResult(androidx.media3.session.SessionError.ERROR_BAD_VALUE);
        }
        android.net.Uri uri = android.net.Uri.parse(path);
        if (com.psthetech.swara.ui.sharing.SharedAudioDataSource.lookup(uri) == null) {
            return new SessionResult(androidx.media3.session.SessionError.ERROR_BAD_VALUE);
        }
        MediaItem item = new MediaItem.Builder().setUri(uri)
                .setRequestMetadata(new MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
                .setMediaId(Long.toString(nextTransientTrackId--))
                .setMediaMetadata(new androidx.media3.common.MediaMetadata.Builder()
                        .setTitle(title).setArtist(getString(com.psthetech.swara.R.string.lan_pc_library)).build())
                .build();
        android.net.Uri previous = sharedTrackUri;
        sharedTrackUri = uri;
        vibeController.setEnabled(false);
        player.setMediaItem(item, Math.max(0, args.getLong(EXTRA_SHARED_POSITION)));
        player.prepare();
        player.play();
        if (!uri.equals(previous)) com.psthetech.swara.ui.sharing.SharedAudioDataSource.release(previous);
        return new SessionResult(SessionResult.RESULT_SUCCESS);
    }

    public static boolean isHttpsAudioItem(@Nullable MediaItem item) {
        return PlaybackNetworkDataSource.isStream(item);
    }

    private SessionResult playHttpsAudio(Bundle args) {
        java.net.URI address;
        try {
            address = HttpsAudioUrl.parse(args.getString(EXTRA_HTTPS_AUDIO_URL));
        } catch (HttpsAudioUrl.InvalidUrl e) {
            return new SessionResult(SessionError.ERROR_BAD_VALUE);
        }

        String title = args.getString(EXTRA_HTTPS_AUDIO_TITLE, "").trim();
        if (title.isEmpty()) title = getString(R.string.https_audio_default_title);
        saveState();
        vibeController.setEnabled(false);
        android.net.Uri handle = streams.register(address);
        MediaItem item = new MediaItem.Builder()
                .setMediaId(Long.toString(nextTransientTrackId--))
                .setUri(handle)
                .setRequestMetadata(new MediaItem.RequestMetadata.Builder().setMediaUri(handle).build())
                .setMediaMetadata(new androidx.media3.common.MediaMetadata.Builder()
                        .setTitle(title)
                        .setArtist(getString(R.string.https_audio_source))
                        .build())
                .build();
        player.setMediaItem(item);
        player.prepare();
        player.play();
        com.psthetech.swara.ui.sharing.SharedAudioDataSource.release(sharedTrackUri);
        sharedTrackUri = null;
        return new SessionResult(SessionResult.RESULT_SUCCESS);
    }

    private class CustomCallback implements MediaSession.Callback {
        private boolean isSwaraController(MediaSession.ControllerInfo controller) {
            return controller.getUid() == android.os.Process.myUid()
                    && getPackageName().equals(controller.getPackageName());
        }

        @Override
        @NonNull
        public MediaSession.ConnectionResult onConnect(
                @NonNull MediaSession session,
                @NonNull MediaSession.ControllerInfo controller) {
            SessionCommands.Builder commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                    .buildUpon()
                    .add(new SessionCommand(COMMAND_SET_KOROKAE, Bundle.EMPTY))
                    .add(new SessionCommand(COMMAND_TOGGLE_KOROKAE, Bundle.EMPTY))
                    .add(new SessionCommand(COMMAND_TOGGLE_FAVORITE, Bundle.EMPTY))
                    .add(new SessionCommand(COMMAND_SET_VIBE, Bundle.EMPTY))
                    .add(new SessionCommand(COMMAND_VOICE_QUEUE, Bundle.EMPTY))
                    .add(new SessionCommand(COMMAND_VOICE_DUCK, Bundle.EMPTY))
                    .add(new SessionCommand(COMMAND_VOICE_UNDUCK, Bundle.EMPTY))
                    .add(new SessionCommand(COMMAND_TOGGLE_VIBE, Bundle.EMPTY));
            if (getPackageName().equals(controller.getPackageName())) {
                commands.add(new SessionCommand(COMMAND_PLAY_SHARED_TRACK, Bundle.EMPTY));
            }
            if (isSwaraController(controller)) {
                commands.add(new SessionCommand(COMMAND_SET_SKIP_SILENCE, Bundle.EMPTY));
                commands.add(new SessionCommand(COMMAND_GET_AUDIO_STATS, Bundle.EMPTY));
                commands.add(new SessionCommand(COMMAND_PLAY_HTTPS_AUDIO, Bundle.EMPTY));
            }
            return new MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(commands.build())
                    .setSessionExtras(buildKorokaeExtras())
                    .build();
        }

        @Override
        @NonNull
        public ListenableFuture<SessionResult> onCustomCommand(
                @NonNull MediaSession session,
                @NonNull MediaSession.ControllerInfo controller,
                @NonNull SessionCommand customCommand,
                @NonNull Bundle args) {
            if (COMMAND_PLAY_HTTPS_AUDIO.equals(customCommand.customAction)) {
                return Futures.immediateFuture(isSwaraController(controller)
                        ? playHttpsAudio(args) : new SessionResult(SessionError.ERROR_PERMISSION_DENIED));
            }
            if (COMMAND_SET_SKIP_SILENCE.equals(customCommand.customAction)
                    || COMMAND_GET_AUDIO_STATS.equals(customCommand.customAction)) {
                if (!isSwaraController(controller)) {
                    return Futures.immediateFuture(new SessionResult(SessionError.ERROR_PERMISSION_DENIED));
                }
                if (COMMAND_GET_AUDIO_STATS.equals(customCommand.customAction)) {
                    return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS, buildAudioStats()));
                }
                if (!args.containsKey(EXTRA_SKIP_SILENCE)) {
                    return Futures.immediateFuture(new SessionResult(SessionError.ERROR_BAD_VALUE));
                }
                boolean enabled = args.getBoolean(EXTRA_SKIP_SILENCE);
                player.setSkipSilenceEnabled(enabled);
                audioControls.edit().putBoolean(EXTRA_SKIP_SILENCE, enabled).apply();
                publishKorokaeState();
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            }
            if (COMMAND_PLAY_SHARED_TRACK.equals(customCommand.customAction)) {
                return Futures.immediateFuture(getPackageName().equals(controller.getPackageName())
                        ? playSharedTrack(args)
                        : new SessionResult(androidx.media3.session.SessionError.ERROR_PERMISSION_DENIED));
            }
            if (COMMAND_SET_KOROKAE.equals(customCommand.customAction)) {
                setKorokaeEnabled(args.getBoolean(EXTRA_KOROKAE_ENABLED, false));
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            }
            if (COMMAND_TOGGLE_KOROKAE.equals(customCommand.customAction)) {
                setKorokaeEnabled(!isKorokaeOn());
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            }
            if (COMMAND_VOICE_QUEUE.equals(customCommand.customAction)) {
                vibeController.setEnabled(false);
                player.setShuffleModeEnabled(false);
                voiceQueueGuard.activate(args.getLongArray(EXTRA_VOICE_SONG_IDS));
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            }
            if (COMMAND_VOICE_DUCK.equals(customCommand.customAction)) {
                if (!voiceDucked) {
                    preDuckVolume = player.getVolume();
                    voiceDucked = true;
                }
                player.setVolume(VOICE_DUCK_VOLUME);
                mainHandler.removeCallbacks(voiceUnduck);
                mainHandler.postDelayed(voiceUnduck, VOICE_DUCK_TIMEOUT_MS);
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            }
            if (COMMAND_VOICE_UNDUCK.equals(customCommand.customAction)) {
                voiceUnduckNow();
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            }
            if (COMMAND_SET_VIBE.equals(customCommand.customAction)) {
                boolean enable = args.getBoolean(EXTRA_VIBE_ENABLED, false);
                long startId = args.getLong(EXTRA_VIBE_START_SONG_ID, -1L);
                if (enable && startId > 0) {
                    vibeController.startFrom(startId);
                } else {
                    vibeController.setEnabled(enable);
                }
                if (enable) {
                    long vibeSong = startId > 0 ? startId : songIdOf(player.getCurrentMediaItem());
                    listenTracker.onVibeStart(vibeSong);
                }
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            }
            if (COMMAND_TOGGLE_VIBE.equals(customCommand.customAction)) {
                if (vibeController.isActive()) {
                    vibeController.setEnabled(false);
                } else {
                    long current = songIdOf(player.getCurrentMediaItem());
                    if (current <= 0) {
                        return Futures.immediateFuture(new SessionResult(androidx.media3.session.SessionError.ERROR_BAD_VALUE));
                    }
                    vibeController.startFrom(current);
                    listenTracker.onVibeStart(current);
                }
                pushWidgetUpdateNow();
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            }
            if (COMMAND_TOGGLE_FAVORITE.equals(customCommand.customAction)) {
                Song song = currentSong();
                if (song == null || song.getId() <= 0) {
                    return Futures.immediateFuture(new SessionResult(androidx.media3.session.SessionError.ERROR_BAD_VALUE));
                }
                // Optimistic flip so the widget heart responds instantly; Room observer confirms.
                if (!favoriteIds.remove(song.getId())) favoriteIds.add(song.getId());
                favoritesRepository.toggleFavorite(song);
                pushWidgetUpdateNow();
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            }
            return MediaSession.Callback.super.onCustomCommand(session, controller, customCommand, args);
        }

        @Override
        public void onPostConnect(@NonNull MediaSession session,
                                  @NonNull MediaSession.ControllerInfo controller) {
            // Connection established — no additional setup needed
        }
    }
}
