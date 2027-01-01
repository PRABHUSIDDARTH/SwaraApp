package com.psthetech.swara.ui.nowplaying;

import android.graphics.Bitmap;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.FrameLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.request.RequestOptions;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;

import androidx.lifecycle.ViewModelProvider;
import androidx.core.view.ViewCompat;
import androidx.media3.common.Player;

import com.psthetech.swara.R;
import com.psthetech.swara.data.repository.ArtworkRepository;
import com.psthetech.swara.domain.model.KorokaeState;
import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.ui.deck.DeckBinder;
import com.psthetech.swara.ui.lyrics.LyricsDialogFragment;
import com.psthetech.swara.ui.queue.QueueFragment;
import com.psthetech.swara.ui.nowplaying.SleepTimerDialog;
import com.psthetech.swara.ui.viewmodel.FavoritesViewModel;
import com.psthetech.swara.ui.viewmodel.PlaybackViewModel;
import com.psthetech.swara.util.ArtworkHelper;
import com.psthetech.swara.util.EqualizerManager;
import com.psthetech.swara.util.SleepTimerManager;
import com.psthetech.swara.util.TimeFormatter;

/**
 * NowPlayingFragment — Apple Music inspired Now Playing sheet.
 *
 * ARCHITECTURE:
 *  - Observes PlaybackViewModel (the ONLY playback source of truth)
 *  - CircularArtworkView: rotating artwork disc (spins only while playing) with a progress ring
 *  - Artwork-tinted, blurred backdrop (RenderEffect on API 31+, tinted scrim everywhere)
 *  - AppleScrubberView provides flat direct-manipulation seeking via PlaybackViewModel.seekTo()
 */
public class NowPlayingFragment extends BottomSheetDialogFragment {
    private static final String MOTION_PICK_TRACK = "motion_pick_track";
    private static final java.util.concurrent.Executor MOTION_IO =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    private PlaybackViewModel playbackViewModel;
    private FavoritesViewModel favoritesViewModel;

    // ── Artwork ───────────────────────────────────────────────────────────────────
    private com.psthetech.swara.ui.widget.CircularArtworkView circularArtworkView;
    private ImageView ivBackdrop;
    private View viewBackdropScrim;
    private int artworkTint = android.graphics.Color.TRANSPARENT;
    private MotionArtwork motionArtwork;
    private String pendingMotionTrack;
    private final ActivityResultLauncher<String[]> motionPicker = registerForActivityResult(
            new ActivityResultContracts.OpenDocument() {
                @NonNull @Override public Intent createIntent(@NonNull Context context, @NonNull String[] types) {
                    return super.createIntent(context, types).putExtra(Intent.EXTRA_LOCAL_ONLY, true);
                }
            }, this::saveMotionArtwork);

    // ── Song info ─────────────────────────────────────────────────────────────────
    private TextView tvTitle;
    private TextView tvArtist;
    private TextView tvAlbum;
    private TextView playerStatus;
    private TextView karaokeStatus;

    // ── Horizontal seek bar ───────────────────────────────────────────────────────
    private com.psthetech.swara.ui.widget.AppleScrubberView scrubber;
    private TextView tvCurrentTime;
    private TextView tvTotalTime;

    // ── Playback controls ─────────────────────────────────────────────────────────
    private ImageView btnPlayPause;
    private ImageView btnPrevious;
    private ImageView btnNext;
    private ImageView btnShuffle;
    private ImageView btnRepeat;
    private ImageView btnFavorite;
    private ImageView btnQueue;
    private ImageView btnCollapse;
    private View btnVibe;
    private ImageView ivVibeIcon;
    private TextView tvVibeLabel;

    // ── Korokae Mode controls ──────────────────────────────────────────────────
    private View btnKorokae;
    private ImageView ivKorokaeIcon;

    // ── Deck skin (null with the standard player) ─────────────────────────────────
    @Nullable private DeckBinder deck;

    // ── State ─────────────────────────────────────────────────────────────────────
    private boolean isUserSeeking = false;
    private Song currentSong;
    private long lastSongId = -1;

    // ── Glide target for circular artwork bitmap loading ─────────────────────────
    @Nullable private CustomTarget<Bitmap> artworkTarget;

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        BottomSheetDialog dialog = (BottomSheetDialog) super.onCreateDialog(savedInstanceState);
        dialog.setOnShowListener(d -> {
            BottomSheetDialog bsd = (BottomSheetDialog) d;
            View bottomSheet = bsd.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bottomSheet != null) {
                // Full-height sheet whose own content draws the dark artwork material.
                bottomSheet.setBackgroundColor(android.graphics.Color.TRANSPARENT);
                android.view.ViewGroup.LayoutParams lp = bottomSheet.getLayoutParams();
                lp.height = android.view.ViewGroup.LayoutParams.MATCH_PARENT;
                bottomSheet.setLayoutParams(lp);
                BottomSheetBehavior<View> behavior = BottomSheetBehavior.from(bottomSheet);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
                // Don't cap the sheet at 640dp: in landscape it must use the full width.
                behavior.setMaxWidth(android.view.ViewGroup.LayoutParams.MATCH_PARENT);
                behavior.setSkipCollapsed(true);
                behavior.setHideable(true);
                behavior.setDraggable(true);
            }
        });
        return dialog;
    }

    @Override public void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        if (state != null) pendingMotionTrack = state.getString(MOTION_PICK_TRACK);
    }

    @Override public void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        state.putString(MOTION_PICK_TRACK, pendingMotionTrack);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        int layout = com.psthetech.swara.data.preference.PlayerSkinPreferences
                .deckEnabled(inflater.getContext())
                ? R.layout.fragment_now_playing_deck : R.layout.fragment_now_playing;
        return inflater.inflate(layout, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        // Landscape: keep content clear of the notch / cutout and side system bars.
        View npContent = view.findViewById(R.id.npContent);
        final int basePadStart = npContent != null ? npContent.getPaddingLeft() : 0;
        final int basePadEnd = npContent != null ? npContent.getPaddingRight() : 0;
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.systemBars()
                            | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            if (npContent != null) {
                npContent.setPadding(basePadStart + bars.left, npContent.getPaddingTop(),
                        basePadEnd + bars.right, npContent.getPaddingBottom());
            }
            return insets;
        });

        playbackViewModel = new ViewModelProvider(requireActivity()).get(PlaybackViewModel.class);
        favoritesViewModel = new ViewModelProvider(requireActivity()).get(FavoritesViewModel.class);

        // Find views
        final float sheetRadius = 14f * getResources().getDisplayMetrics().density;
        view.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline outline) {
                // Extend below the bottom edge so only the top corners are rounded.
                outline.setRoundRect(0, 0, v.getWidth(), v.getHeight() + Math.round(sheetRadius), sheetRadius);
            }
        });
        view.setClipToOutline(true);

        deck = DeckBinder.from(view);
        View standby = view.findViewById(R.id.btnStandby);
        if (standby != null) {
            standby.setOnClickListener(v -> startActivity(
                    com.psthetech.swara.ui.deck.DeckStandbyActivity.intent(requireContext())));
        }

        circularArtworkView = view.findViewById(R.id.circularArtworkView);
        ivBackdrop = view.findViewById(R.id.ivBackdrop);
        viewBackdropScrim = view.findViewById(R.id.viewBackdropScrim);
        if (view instanceof FrameLayout && viewBackdropScrim != null) {
            motionArtwork = new MotionArtwork((FrameLayout) view, viewBackdropScrim);
        }
        if (ivBackdrop != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            ivBackdrop.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(
                    90f, 90f, android.graphics.Shader.TileMode.CLAMP));
        }

        tvTitle = view.findViewById(R.id.tvTitle);
        tvArtist = view.findViewById(R.id.tvArtist);
        tvAlbum = view.findViewById(R.id.tvAlbum);
        playerStatus = view.findViewById(R.id.npPlaybackStatus);
        karaokeStatus = view.findViewById(R.id.npKaraokeStatus);
        scrubber = view.findViewById(R.id.scrubber);
        tvTitle.setSelected(true); // enables marquee for long titles
        tvCurrentTime = view.findViewById(R.id.tvCurrentTime);
        tvTotalTime = view.findViewById(R.id.tvTotalTime);
        btnPlayPause = view.findViewById(R.id.btnPlayPause);
        btnPrevious = view.findViewById(R.id.btnPrevious);
        btnNext = view.findViewById(R.id.btnNext);
        btnShuffle = view.findViewById(R.id.btnShuffle);
        btnRepeat = view.findViewById(R.id.btnRepeat);
        btnFavorite   = view.findViewById(R.id.btnFavorite);
        btnQueue      = view.findViewById(R.id.btnQueue);
        btnCollapse   = view.findViewById(R.id.btnCollapse);
        btnVibe = view.findViewById(R.id.btnVibe);
        ivVibeIcon = view.findViewById(R.id.ivVibeIcon);
        tvVibeLabel = view.findViewById(R.id.tvVibeLabel);
        btnKorokae    = view.findViewById(R.id.btnKorokae);
        ivKorokaeIcon = view.findViewById(R.id.ivKorokaeIcon);

        if (btnKorokae != null) {
            attachPress(btnKorokae);
            btnKorokae.setOnClickListener(v -> playbackViewModel.toggleKorokaeMode());
        }

        if (btnCollapse != null) btnCollapse.setOnClickListener(v -> dismiss());
        View options = view.findViewById(R.id.btnNowPlayingOptions);
        if (options != null) options.setOnClickListener(this::showOptions);
        View playbackOptions = view.findViewById(R.id.btnPlaybackOptions);
        playbackOptions.setOnClickListener(v -> {
            var manager = getChildFragmentManager();
            if (!manager.isStateSaved() && manager.findFragmentByTag(PlaybackControlsDialog.TAG) == null) {
                PlaybackControlsDialog.newInstance().showNow(manager, PlaybackControlsDialog.TAG);
            }
        });
        SleepTimerManager.getInstance().getActive().observe(getViewLifecycleOwner(), active ->
                ViewCompat.setStateDescription(playbackOptions,
                        Boolean.TRUE.equals(active) ? getString(R.string.playback_timer_active) : null));
        View lyrics = view.findViewById(R.id.btnNowPlayingLyrics);
        if (lyrics != null) lyrics.setOnClickListener(v -> LyricsDialogFragment.show(getChildFragmentManager()));

        // Artwork tap = edit artwork; dragging around the ring seeks (retro "scratch").
        if (deck != null) {
            deck.reel().setOnClickListener(v -> promptEditArtwork());
            deck.reel().setSeekListener(this::seekBy);
        }
        if (circularArtworkView != null) {
            circularArtworkView.setOnClickListener(v -> promptEditArtwork());
            circularArtworkView.setSeekListener(new com.psthetech.swara.ui.widget.CircularArtworkView.SeekListener() {
                @Override
                public void onSeekDelta(float deltaSeconds) {
                    seekBy(deltaSeconds);
                }

                @Override
                public void onSeekEnd() { }
            });
        }

        // Attach micro-interaction animations to all buttons
        attachPress(btnPlayPause);
        attachPress(btnPrevious);
        attachPress(btnNext);
        attachPress(btnShuffle);
        attachPress(btnRepeat);
        attachPress(btnFavorite);
        attachPress(lyrics);
        attachPress(btnQueue);
        attachPress(btnVibe);
        attachPress(btnCollapse);

        setupListeners();
        observeViewModel();
    }

    private void promptEditArtwork() {
        if (currentSong != null && getActivity() instanceof com.psthetech.swara.ui.MainActivity) {
            ((com.psthetech.swara.ui.MainActivity) getActivity()).promptEditArtwork(currentSong);
        }
    }

    /** Seeking by dragging the disc or the Deck reel. */
    private void showOptions(View anchor) {
        PopupMenu menu = new PopupMenu(requireContext(), anchor);
        if (currentSong != null && currentSong.getId() > 0) {
            menu.getMenu().add(0, 6, 3, R.string.player_share_file);
            menu.getMenu().add(0, 7, 4, R.string.player_share_nearby);
        }
        if (currentSong != null) menu.getMenu().add(0, 8, 5, R.string.share_card);
        if (motionArtwork != null && currentSong != null && currentSong.getId() > 0) {
            menu.getMenu().add(0, 4, 6, R.string.motion_artwork_choose);
            if (MotionArtwork.file(requireContext(), MotionArtwork.key(currentSong)).isFile()) {
                menu.getMenu().add(0, 5, 7, R.string.motion_artwork_remove);
            }
        }
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 4:
                    if (currentSong != null && currentSong.getId() > 0) {
                        pendingMotionTrack = MotionArtwork.key(currentSong);
                        motionPicker.launch(new String[]{"video/*"});
                    }
                    return true;
                case 5:
                    if (currentSong != null && currentSong.getId() > 0) {
                        removeMotionArtwork(MotionArtwork.key(currentSong));
                    }
                    return true;
                case 6:
                    com.psthetech.swara.ui.share.SongShareHelper.shareSongWithChooser(requireActivity(), currentSong);
                    return true;
                case 7:
                    com.psthetech.swara.ui.share.SongShareHelper.shareSongNearby(requireActivity(), currentSong);
                    return true;
                case 8:
                    com.psthetech.swara.ui.share.ShareCardBottomSheet.newInstance()
                            .show(getParentFragmentManager(), com.psthetech.swara.ui.share.ShareCardBottomSheet.TAG);
                    return true;
                default:
                    return false;
            }
        });
        menu.show();
    }

    private void saveMotionArtwork(@Nullable android.net.Uri uri) {
        String key = pendingMotionTrack;
        pendingMotionTrack = null;
        if (uri == null || key == null) return;
        Context app = requireContext().getApplicationContext();
        MOTION_IO.execute(() -> {
            int message;
            try {
                MotionArtwork.copy(app, uri, key);
                message = R.string.motion_artwork_saved;
            } catch (java.io.IOException | RuntimeException failure) {
                message = R.string.motion_artwork_failed;
            }
            int result = message;
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                if (motionArtwork != null) motionArtwork.reload(currentSong);
                Toast.makeText(app, result, Toast.LENGTH_SHORT).show();
            });
        });
    }

    private void removeMotionArtwork(String key) {
        Context app = requireContext().getApplicationContext();
        MOTION_IO.execute(() -> {
            new android.util.AtomicFile(MotionArtwork.file(app, key)).delete();
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                if (motionArtwork != null) motionArtwork.reload(currentSong);
            });
        });
    }

    private void seekBy(float deltaSeconds) {
        Long currentPos = playbackViewModel.getCurrentPositionMs().getValue();
        Long duration = playbackViewModel.getDurationMs().getValue();
        if (currentPos == null || duration == null || duration <= 0) return;
        long newPos = Math.max(0, Math.min(currentPos + (long) (deltaSeconds * 1000f), duration));
        userSeekTo(newPos);
        showPosition(newPos);
        if (scrubber != null) scrubber.setProgress(newPos);
        if (circularArtworkView != null) {
            circularArtworkView.setProgress((float) newPos / (float) duration);
        }
    }

    private void userSeekTo(long positionMs) {
        if (deck != null) deck.onUserSeek();
        playbackViewModel.seekTo(positionMs);
    }

    private void showPosition(long ms) {
        if (deck != null) {
            deck.setPosition(ms);
        } else {
            tvCurrentTime.setText(TimeFormatter.formatMs(ms));
        }
    }

    private void showDuration(long ms) {
        if (deck != null) {
            deck.setDuration(ms);
        } else {
            tvTotalTime.setText(ms > 0 ? TimeFormatter.formatMs(ms) : getString(R.string.player_time_unknown));
        }
    }

    /** Deck keys move when pressed, so they skip the scale animation. */
    private static void attachPress(@Nullable View view) {
        if (view == null || view instanceof com.psthetech.swara.ui.deck.DeckKeyView
                || view instanceof com.psthetech.swara.ui.deck.DeckKeyLayout) {
            return;
        }
        com.psthetech.swara.ui.glass.LiquidGlassRenderer.attachPressAnimation(view);
    }

    private void setupListeners() {
        btnPlayPause.setOnClickListener(v -> playbackViewModel.togglePlayPause());
        btnPrevious.setOnClickListener(v -> {
            if (deck != null) deck.onUserSeek();
            playbackViewModel.skipToPrevious();
        });
        btnNext.setOnClickListener(v -> {
            if (deck != null) deck.onUserSeek();
            playbackViewModel.skipToNext();
        });
        btnShuffle.setOnClickListener(v -> playbackViewModel.toggleShuffle());
        btnRepeat.setOnClickListener(v -> playbackViewModel.toggleRepeatMode());

        btnFavorite.setOnClickListener(v -> {
            if (currentSong != null && currentSong.getId() > 0) {
                boolean wasFavorite = isFavoriteState;
                favoritesViewModel.toggleFavorite(currentSong);
                com.psthetech.swara.ui.theme.DesignTokens tokens =
                        com.psthetech.swara.ui.theme.MorphismThemeManager.getInstance().getCurrentTokens();
                if (!wasFavorite) {
                    com.psthetech.swara.util.FavoriteAnimationHelper.animateFavoriteAdd(btnFavorite,
                            tokens != null ? tokens.getFavoriteActiveColor() : 0xFFC9A84C);
                } else {
                    com.psthetech.swara.util.FavoriteAnimationHelper.animateFavoriteRemove(btnFavorite);
                }
            }
        });

        btnQueue.setOnClickListener(v -> {
            var manager = getParentFragmentManager();
            if (!manager.isStateSaved() && manager.findFragmentByTag("QueueFragment") == null) {
                new QueueFragment().showNow(manager, "QueueFragment");
            }
        });

        if (btnVibe != null) {
            btnVibe.setOnClickListener(v -> {
                boolean turnOn = !Boolean.TRUE.equals(playbackViewModel.getVibeActive().getValue());
                playbackViewModel.setVibeMode(turnOn);
                android.widget.Toast.makeText(requireContext(),
                        turnOn ? R.string.vibe_on_toast : R.string.vibe_off_toast,
                        android.widget.Toast.LENGTH_SHORT).show();
            });
            playbackViewModel.getVibeActive().observe(getViewLifecycleOwner(), active -> updateVibeUi());
        }

        scrubber.setOnScrubListener(new com.psthetech.swara.ui.widget.AppleScrubberView.OnScrubListener() {
            @Override
            public void onScrubStart(com.psthetech.swara.ui.widget.AppleScrubberView view) {
                isUserSeeking = true;
            }

            @Override
            public void onScrubMove(com.psthetech.swara.ui.widget.AppleScrubberView view, long positionMs) {
                showPosition(positionMs);
            }

            @Override
            public void onScrubEnd(com.psthetech.swara.ui.widget.AppleScrubberView view, long positionMs) {
                isUserSeeking = false;
                long max = view.getMax();
                long target = Math.max(0, max > 0 ? Math.min(positionMs, max) : positionMs);
                userSeekTo(target);
            }
        });
    }

    /** Subtle lift-and-fade of the title block on a real track change (skipped when animations are off). */
    private void animateTrackChange() {
        if (com.psthetech.swara.ui.glass.LiquidGlassRenderer.isReducedMotion(requireContext())) return;
        float lift = 10 * getResources().getDisplayMetrics().density;
        for (View v : new View[]{tvTitle, tvArtist}) {
            v.animate().cancel();
            v.setAlpha(0f);
            v.setTranslationY(lift);
            v.animate().alpha(1f).translationY(0f).setDuration(280)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        }
        if (circularArtworkView != null) {
            circularArtworkView.animate().cancel();
            circularArtworkView.setAlpha(0.35f);
            circularArtworkView.animate().alpha(1f).setDuration(380).start();
        }
    }

    private void observeViewModel() {
        playbackViewModel.getCurrentSong().observe(getViewLifecycleOwner(), this::showSong);
        playbackViewModel.getDurationMs().observe(getViewLifecycleOwner(), duration -> {
            updateSeekRange(currentSong != null && duration != null ? duration : 0);
            updatePlaybackStatus();
        });
        playbackViewModel.getControllerReady().observe(getViewLifecycleOwner(), ready -> updatePlaybackStatus());
        playbackViewModel.getPlaybackState().observe(getViewLifecycleOwner(), state -> updatePlaybackStatus());
        playbackViewModel.getPlayWhenReady().observe(getViewLifecycleOwner(), requested -> updatePlaybackStatus());
        playbackViewModel.getErrorMessage().observe(getViewLifecycleOwner(), error -> updatePlaybackStatus());
        playbackViewModel.getIsPlaying().observe(getViewLifecycleOwner(), isPlaying -> {
            boolean playing = Boolean.TRUE.equals(isPlaying) && currentSong != null;
            if (circularArtworkView != null) circularArtworkView.setPlaying(playing);
            if (deck != null) deck.setPlaying(playing);
            if (motionArtwork != null) motionArtwork.setPlaying(playing);
        });

        playbackViewModel.getCurrentPosition().observe(getViewLifecycleOwner(), position -> {
            if (currentSong != null && !isUserSeeking && position != null) {
                long pos = Math.max(0, position);
                long max = scrubber.getMax();
                if (max > 0) {
                    pos = Math.min(pos, max);
                }
                scrubber.setProgress(pos);
                showPosition(pos);
                if (circularArtworkView != null && max > 0) {
                    circularArtworkView.setProgress((float) pos / (float) max);
                }
            }
        });

        playbackViewModel.getShuffleMode().observe(getViewLifecycleOwner(), enabled -> {
            boolean active = Boolean.TRUE.equals(enabled);
            if (deck != null) {
                deck.setShuffle(active);
            } else {
                btnShuffle.setAlpha(active ? 1.0f : 0.45f);
            }
            btnShuffle.setContentDescription(getString(active ? R.string.shuffle_on : R.string.shuffle_off));
        });

        // Repeat state
        playbackViewModel.getRepeatMode().observe(getViewLifecycleOwner(), mode -> {
            if (mode != null) {
                switch (mode) {
                    case 0:
                        btnRepeat.setImageResource(R.drawable.ic_repeat);
                        btnRepeat.setAlpha(0.4f);
                        btnRepeat.setContentDescription(getString(R.string.repeat_off));
                        break;
                    case 1:
                        btnRepeat.setImageResource(R.drawable.ic_repeat_one);
                        btnRepeat.setAlpha(1.0f);
                        btnRepeat.setContentDescription(getString(R.string.repeat_one));
                        break;
                    case 2:
                        btnRepeat.setImageResource(R.drawable.ic_repeat);
                        btnRepeat.setAlpha(1.0f);
                        btnRepeat.setContentDescription(getString(R.string.repeat_all));
                        break;
                }
                if (deck != null) {
                    btnRepeat.setAlpha(1.0f); // the lamp shows the state, not a faded key
                    deck.setRepeat(mode != 0);
                }
            }
        });

        // Favorites
        favoritesViewModel.getFavoriteSongIds().observe(getViewLifecycleOwner(), ids -> {
            updateFavorite();
        });

        // Theme tokens → update circular artwork colors + all UI
        com.psthetech.swara.ui.theme.MorphismThemeManager.getInstance()
                .getDesignTokens().observe(getViewLifecycleOwner(), tokens -> {
                    if (tokens == null || getView() == null) return;
                    applyNowPlayingColors(tokens);
                    if (btnKorokae != null) {
                        updateKorokaeUi(playbackViewModel.getKorokaeState().getValue());
                    }
                });

        // Korokae Mode (Karaoke / Instrumental Playback)
        playbackViewModel.getKorokaeState().observe(getViewLifecycleOwner(), this::updateKorokaeUi);
    }

    private void showSong(@Nullable Song song) {
        boolean changed = currentSong == null || song == null || song.getId() != lastSongId;
        boolean local = song != null && song.getId() > 0;
        currentSong = song;
        if (motionArtwork != null) motionArtwork.setSong(song);
        btnFavorite.setEnabled(local);
        requireView().findViewById(R.id.btnNowPlayingOptions).setEnabled(currentSong != null);
        View lyrics = requireView().findViewById(R.id.btnNowPlayingLyrics);
        lyrics.setEnabled(local);
        if (btnKorokae != null) btnKorokae.setEnabled(local);
        if (deck != null) deck.reel().setEnabled(local);
        if (circularArtworkView != null) circularArtworkView.setEnabled(song != null);

        if (song == null) {
            lastSongId = -1;
            tvTitle.setText(R.string.no_song_playing);
            tvArtist.setText(null);
            tvArtist.setVisibility(View.GONE);
            if (tvAlbum != null) tvAlbum.setVisibility(View.GONE);
            clearArtwork();
            if (deck != null) {
                deck.setSongTitle(getString(R.string.no_song_playing));
                deck.setPlaying(false);
            }
            if (circularArtworkView != null) {
                circularArtworkView.setPlaying(false);
                circularArtworkView.setContentDescription(null);
            }
        } else {
            if (changed && lastSongId != -1) animateTrackChange();
            tvTitle.setText(song.getTitle());
            tvArtist.setText(song.getArtist());
            tvArtist.setVisibility(View.VISIBLE);
            if (circularArtworkView != null) {
                circularArtworkView.setContentDescription(getString(R.string.cd_album_art, song.getTitle()));
            }
            if (deck != null) deck.setSongTitle(song.getTitle());
            if (tvAlbum != null) {
                String album = song.getAlbum();
                boolean hasAlbum = album != null && !album.trim().isEmpty()
                        && !album.equalsIgnoreCase("<unknown>");
                tvAlbum.setVisibility(hasAlbum ? View.VISIBLE : View.GONE);
                if (hasAlbum) tvAlbum.setText(album);
            }
            if (changed) {
                lastSongId = song.getId();
                clearArtwork();
                if (deck != null) deck.onTrackChanged();
                if (circularArtworkView != null) circularArtworkView.resetRotation();
                loadArtwork(song);
            }
        }

        if (changed) {
            isUserSeeking = false;
            showPosition(song == null ? 0L : playbackViewModel.readPlaybackPositionMs());
            updateSeekRange(song == null ? 0L : song.getDuration());
        }
        updateFavorite();
        updatePlaybackStatus();
        updateKorokaeUi(playbackViewModel.getKorokaeState().getValue());
    }

    private void updateSeekRange(long duration) {
        long max = Math.max(0, duration);
        scrubber.setMax(max);
        scrubber.setEnabled(max > 0);
        showDuration(max);
        if (max == 0 && circularArtworkView != null) circularArtworkView.setProgress(0f);
    }

    private void clearArtwork() {
        if (artworkTarget != null) {
            Glide.with(requireContext()).clear(artworkTarget);
            artworkTarget = null;
        }
        artworkTint = android.graphics.Color.TRANSPARENT;
        if (ivBackdrop != null) ivBackdrop.setImageDrawable(null);
        if (circularArtworkView != null) circularArtworkView.setArtworkBitmap(null);
        if (deck != null) deck.setArtwork(null);
        var tokens = com.psthetech.swara.ui.theme.MorphismThemeManager.getInstance().getCurrentTokens();
        if (tokens != null) applyNowPlayingColors(tokens);
    }

    private void updatePlaybackStatus() {
        boolean connected = Boolean.TRUE.equals(playbackViewModel.getControllerReady().getValue());
        boolean hasSong = currentSong != null;
        Integer state = playbackViewModel.getPlaybackState().getValue();
        String error = playbackViewModel.getErrorMessage().getValue();
        boolean buffering = state != null && state == Player.STATE_BUFFERING;
        boolean shouldPause = hasSong && state != null && (state == Player.STATE_READY || buffering)
                && Boolean.TRUE.equals(playbackViewModel.getPlayWhenReady().getValue());
        btnPlayPause.setImageResource(shouldPause ? R.drawable.ic_pause : R.drawable.ic_play);
        btnPlayPause.setContentDescription(getString(error != null && hasSong ? R.string.player_retry
                : shouldPause ? R.string.pause : R.string.play));
        btnPlayPause.setEnabled(connected && hasSong);
        btnPrevious.setEnabled(connected && hasSong);
        btnNext.setEnabled(connected && hasSong);
        btnShuffle.setEnabled(connected && hasSong);
        btnRepeat.setEnabled(connected && hasSong);

        String text = error;
        if (text == null && !connected) text = getString(R.string.player_connecting);
        if (text == null && hasSong && buffering) text = getString(R.string.player_buffering);
        if (text == null && hasSong && scrubber.getMax() == 0) text = getString(R.string.player_duration_unknown);
        playerStatus.setText(text);
        playerStatus.setVisibility(text == null ? View.GONE : View.VISIBLE);
    }

    /** Vibe pill: off mirrors the Karaoke pill; on fills with the accent colour. */
    private void updateVibeUi() {
        if (btnVibe == null || ivVibeIcon == null || tvVibeLabel == null || getContext() == null) return;
        com.psthetech.swara.ui.theme.DesignTokens tokens =
                com.psthetech.swara.ui.theme.MorphismThemeManager.getInstance().getCurrentTokens();
        int accent = tokens != null ? tokens.getAccentColor() : 0xFFD4AF5A;
        boolean on = Boolean.TRUE.equals(playbackViewModel.getVibeActive().getValue());
        if (deck != null) {
            deck.setVibe(on);
        } else if (on) {
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setColor(accent);
            bg.setCornerRadius(14f * getResources().getDisplayMetrics().density);
            btnVibe.setBackground(bg);
            int foreground = androidx.core.graphics.ColorUtils.calculateContrast(
                    android.graphics.Color.BLACK, accent) >= 4.5
                    ? android.graphics.Color.BLACK : android.graphics.Color.WHITE;
            ivVibeIcon.setColorFilter(foreground);
            tvVibeLabel.setTextColor(foreground);
            btnVibe.setAlpha(1.0f);
        } else {
            int inactive = android.graphics.Color.argb(200, 255, 255, 255);
            btnVibe.setBackgroundResource(R.drawable.bg_action_box);
            ivVibeIcon.setColorFilter(inactive);
            tvVibeLabel.setTextColor(inactive);
            btnVibe.setAlpha(0.7f);
        }
    }

    private void updateKorokaeUi(@Nullable KorokaeState state) {
        if (btnKorokae == null || ivKorokaeIcon == null || getContext() == null) return;
        boolean sameTrack = state != null && currentSong != null && (state.getOriginalSong() == null
                || state.getOriginalSong().getId() == currentSong.getId());
        KorokaeState.Status mode = sameTrack ? state.getStatus() : KorokaeState.Status.OFF;
        boolean enabled = mode == KorokaeState.Status.ACTIVE || mode == KorokaeState.Status.PROCESSING;
        if (deck != null) deck.setKorokae(mode);
        else {
            var tokens = com.psthetech.swara.ui.theme.MorphismThemeManager.getInstance().getCurrentTokens();
            ivKorokaeIcon.setColorFilter(enabled ? standardPlayerAccent(tokens)
                    : android.graphics.Color.argb(200, 255, 255, 255));
            btnKorokae.setAlpha(enabled ? 1f : 0.7f);
        }

        int description = R.string.deck_state_off;
        String text = null;
        if (mode == KorokaeState.Status.PROCESSING) {
            text = getString(R.string.player_karaoke_preparing, state.getProgressPercent());
            description = R.string.player_karaoke_preparing_state;
        } else if (mode == KorokaeState.Status.ACTIVE) {
            text = getString(R.string.player_karaoke_active);
            description = R.string.deck_state_on;
        } else if (mode == KorokaeState.Status.FAILED) {
            text = state.getMessage() == null || state.getMessage().isEmpty()
                    ? getString(R.string.karaoke_unavailable) : state.getMessage();
            description = R.string.karaoke_unavailable;
        }
        ViewCompat.setStateDescription(btnKorokae, getString(description));
        if (!android.text.TextUtils.equals(karaokeStatus.getText(), text)) karaokeStatus.setText(text);
        karaokeStatus.setVisibility(text == null ? View.GONE : View.VISIBLE);
    }

    // ── Colours ──────────────────────────────────────────────────────────────────

    /**
     * Now Playing always renders as a dark, artwork-tinted material (like Apple Music),
     * so foreground colours are fixed light tones independent of the app's light/dark mode.
     */
    private void applyNowPlayingColors(@NonNull com.psthetech.swara.ui.theme.DesignTokens tokens) {
        if (getView() == null) return;
        ImageView options = getView().findViewById(R.id.btnNowPlayingOptions);
        if (options != null) {
            options.setColorFilter(deck == null ? android.graphics.Color.argb(166, 255, 255, 255)
                    : tokens.getTextSecondaryColor());
        }
        if (deck != null) {
            // Deck has its own colours from the tokens; none of the dark-material tints apply.
            deck.applyTokens(tokens);
            return;
        }
        int base = artworkTint != android.graphics.Color.TRANSPARENT ? artworkTint : tokens.getAccentColor();
        // Deep, desaturated tint of the artwork colour; keeps white text >= 7:1.
        float[] hsv = new float[3];
        android.graphics.Color.colorToHSV(base, hsv);
        hsv[1] = Math.min(hsv[1], 0.55f);
        hsv[2] = 0.20f;
        int top = android.graphics.Color.HSVToColor(hsv);
        hsv[2] = 0.08f;
        int bottom = android.graphics.Color.HSVToColor(hsv);
        if (viewBackdropScrim != null) {
            android.graphics.drawable.GradientDrawable scrim = new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{withAlpha(top, 200), withAlpha(bottom, 235)});
            viewBackdropScrim.setBackground(scrim);
        }
        getView().setBackgroundColor(bottom);

        int primary = android.graphics.Color.WHITE;
        int secondary = android.graphics.Color.argb(166, 255, 255, 255);
        int tertiary = android.graphics.Color.argb(140, 255, 255, 255);

        MaterialButton lyrics = getView().findViewById(R.id.btnNowPlayingLyrics);
        lyrics.setTextColor(primary);
        lyrics.setStrokeColor(ColorStateList.valueOf(withAlpha(primary, 112)));
        lyrics.setRippleColor(ColorStateList.valueOf(withAlpha(primary, 40)));
        MaterialButton playbackOptions = getView().findViewById(R.id.btnPlaybackOptions);
        playbackOptions.setTextColor(primary);
        playbackOptions.setStrokeColor(ColorStateList.valueOf(withAlpha(primary, 112)));
        playbackOptions.setRippleColor(ColorStateList.valueOf(withAlpha(primary, 40)));

        TextView header = getView().findViewById(R.id.nowPlayingHeader);
        if (header != null) header.setTextColor(secondary);
        tvTitle.setTextColor(primary);
        // Artist picks up the artwork hue: a light, softly saturated tone of it. The backdrop is
        // always value <= 0.2, so a value of 0.95 keeps contrast well above 4.5:1.
        float[] artistHsv = new float[3];
        android.graphics.Color.colorToHSV(base, artistHsv);
        artistHsv[1] = Math.min(artistHsv[1], 0.45f);
        artistHsv[2] = 0.95f;
        tvArtist.setTextColor(android.graphics.Color.HSVToColor(artistHsv));
        if (tvAlbum != null) tvAlbum.setTextColor(tertiary);
        playerStatus.setTextColor(secondary);
        karaokeStatus.setTextColor(secondary);
        tvCurrentTime.setTextColor(tertiary);
        tvTotalTime.setTextColor(tertiary);
        if (scrubber != null) {
            scrubber.setColors(android.graphics.Color.argb(56, 255, 255, 255),
                    android.graphics.Color.argb(225, 255, 255, 255));
        }

        if (circularArtworkView != null) {
            // Quiet white ring on the dark material; glow picks up the artwork colour.
            circularArtworkView.setThemeColors(
                    withAlpha(base, 70),
                    android.graphics.Color.argb(225, 255, 255, 255),
                    android.graphics.Color.argb(46, 255, 255, 255),
                    android.graphics.Color.argb(40, 255, 255, 255),
                    android.graphics.Color.WHITE,
                    true);
        }

        btnPlayPause.setBackground(null);
        btnPlayPause.setBackgroundResource(R.drawable.bg_np_play);
        btnPlayPause.setColorFilter(primary);
        btnPrevious.setColorFilter(primary);
        btnNext.setColorFilter(primary);
        btnShuffle.setColorFilter(primary);
        btnRepeat.setColorFilter(primary);
        btnQueue.setColorFilter(secondary);
        if (btnCollapse != null) btnCollapse.setColorFilter(secondary);
        if (btnVibe != null) {
            updateVibeUi();
        }
        tintFavorite(tokens);
        updateKorokaeUi(playbackViewModel.getKorokaeState().getValue());
    }

    private boolean isFavoriteState = false;

    private void tintFavorite(@Nullable com.psthetech.swara.ui.theme.DesignTokens tokens) {
        if (btnFavorite == null) return;
        if (deck != null) {
            deck.setFavorite(isFavoriteState);
            return;
        }
        int active = standardPlayerAccent(tokens);
        btnFavorite.setColorFilter(isFavoriteState ? active : android.graphics.Color.argb(166, 255, 255, 255));
    }

    private static int standardPlayerAccent(@Nullable com.psthetech.swara.ui.theme.DesignTokens tokens) {
        int accent = tokens != null ? tokens.getAccentColor() : 0xFFD4AF5A;
        if (androidx.core.graphics.ColorUtils.calculateContrast(accent, 0xFF333333) >= 4.5) {
            return accent;
        }
        // The artwork scrim holds the standard player's control area close to black in both modes.
        return androidx.core.graphics.ColorUtils.blendARGB(accent, android.graphics.Color.WHITE, 0.65f);
    }

    private static int withAlpha(int color, int alpha) {
        return android.graphics.Color.argb(alpha, android.graphics.Color.red(color),
                android.graphics.Color.green(color), android.graphics.Color.blue(color));
    }

    // ── Artwork Loading ──────────────────────────────────────────────────────────

    /** Loads artwork through the same priority pipeline used elsewhere (custom > MediaStore > fallback). */
    private void loadArtwork(Song song) {
        if (getContext() == null || (circularArtworkView == null && deck == null)) return;

        if (artworkTarget != null) {
            try {
                Glide.with(requireContext()).clear(artworkTarget);
            } catch (Exception ignored) { /* context may be detached */ }
            artworkTarget = null;
        }

        ArtworkRepository repo = new ArtworkRepository(requireContext());
        Object artworkSource;
        java.io.File customFile = repo.getCustomArtworkStore().getArtworkFile(song.getId());
        if (customFile.exists()) {
            artworkSource = customFile;
        } else {
            android.net.Uri albumUri = ArtworkRepository.getAlbumArtUri(song.getAlbumId());
            artworkSource = (albumUri != null) ? albumUri : R.drawable.ic_artwork_fallback;
        }

        final int targetSize = 768;
        artworkTarget = new CustomTarget<Bitmap>(targetSize, targetSize) {
            @Override
            public void onResourceReady(@NonNull Bitmap resource,
                                        @Nullable Transition<? super Bitmap> transition) {
                if (circularArtworkView != null) circularArtworkView.setArtworkBitmap(resource);
                if (ivBackdrop != null) ivBackdrop.setImageBitmap(resource);
                if (deck != null) {
                    deck.setArtwork(resource);
                } else {
                    extractArtworkTint();
                }
            }

            @Override
            public void onLoadFailed(@Nullable android.graphics.drawable.Drawable errorDrawable) {
                if (circularArtworkView != null) circularArtworkView.setArtworkBitmap(null);
                if (ivBackdrop != null) ivBackdrop.setImageDrawable(null);
                if (deck != null) deck.setArtwork(null);
            }

            @Override
            public void onLoadCleared(@Nullable android.graphics.drawable.Drawable placeholder) {
                // Glide cleared the resource; leave the views as they are. The Deck reel draws
                // the bitmap every frame, so it must let go before Glide reuses it.
                if (deck != null) deck.setArtwork(null);
            }
        };

        Glide.with(requireContext())
                .asBitmap()
                .load(artworkSource)
                .apply(new RequestOptions()
                        .diskCacheStrategy(DiskCacheStrategy.ALL)
                        .error(R.drawable.ic_artwork_fallback)
                        .centerCrop())
                .error(Glide.with(requireContext())
                        .asBitmap()
                        .load(R.drawable.ic_artwork_fallback))
                .into(artworkTarget);
    }

    /** Tints the backdrop with the artwork's dominant colour. */
    private void extractArtworkTint() {
        if (getContext() == null) return;
        com.psthetech.swara.ui.theme.DesignTokens tokens =
                com.psthetech.swara.ui.theme.MorphismThemeManager.getInstance().getCurrentTokens();
        int fallback = tokens != null ? tokens.getAccentColor() : 0xFFD4AF5A;
        ArtworkHelper.extractArtworkColor(requireContext(), currentSong, fallback, color -> {
            if (getView() == null || tokens == null) return;
            artworkTint = color;
            applyNowPlayingColors(tokens);
        });
    }

    private void updateFavorite() {
        var ids = favoritesViewModel.getFavoriteSongIds().getValue();
        isFavoriteState = currentSong != null && ids != null && ids.contains(currentSong.getId());
        btnFavorite.setImageResource(isFavoriteState ? R.drawable.ic_favorite : R.drawable.ic_favorite_border);
        btnFavorite.setContentDescription(getString(isFavoriteState ? R.string.cd_favorite_filled : R.string.cd_favorite_empty));
        tintFavorite(com.psthetech.swara.ui.theme.MorphismThemeManager.getInstance().getCurrentTokens());
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────────────

    @Override
    public void onStart() {
        super.onStart();
        if (deck != null) deck.setHostStarted(true);
        if (motionArtwork != null) motionArtwork.setHostStarted(true);
    }

    @Override
    public void onStop() {
        // Also runs when the screen turns off: stops the reel, the bars and the audio tap.
        if (deck != null) deck.setHostStarted(false);
        if (motionArtwork != null) motionArtwork.setHostStarted(false);
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        if (motionArtwork != null) {
            motionArtwork.close();
            motionArtwork = null;
        }
        if (deck != null) {
            deck.setHostStarted(false);
            deck.setArtwork(null);
        }
        // Cancel Glide load to avoid bitmap delivery to a destroyed view
        if (artworkTarget != null && getContext() != null) {
            try {
                Glide.with(requireContext()).clear(artworkTarget);
            } catch (Exception ignored) { /* detached */ }
            artworkTarget = null;
        }
        if (circularArtworkView != null) circularArtworkView.pauseRotation();
        deck = null;
        super.onDestroyView();
    }
}
