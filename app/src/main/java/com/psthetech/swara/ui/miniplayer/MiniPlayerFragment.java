package com.psthetech.swara.ui.miniplayer;

import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.Player;
import androidx.navigation.fragment.NavHostFragment;

import com.psthetech.swara.R;
import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.ui.glass.LiquidGlassRenderer;
import com.psthetech.swara.ui.viewmodel.PlaybackViewModel;
import com.psthetech.swara.util.ArtworkHelper;

/**
 * MiniPlayer — persistent playback bar shown above BottomNavigationView.
 *
 * Observes the Activity-scoped PlaybackViewModel.
 * Tapping opens NowPlayingFragment.
 * Play/Pause and Next buttons delegate to PlaybackViewModel.
 */
public class MiniPlayerFragment extends Fragment {

    private PlaybackViewModel playbackViewModel;
    private ImageView ivArtwork;
    private TextView tvTitle;
    private TextView tvArtist;
    private ImageView btnPlayPause;
    private ImageView btnNext;
    private View progressLine;
    private View rootView;
    private View summary;
    private com.psthetech.swara.ui.widget.AudioWaveView miniAudioWaveView;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_mini_player, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        rootView = view;
        summary = view.findViewById(R.id.miniPlayerSummary);
        ivArtwork = view.findViewById(R.id.ivArtwork);
        tvTitle = view.findViewById(R.id.tvTitle);
        tvArtist = view.findViewById(R.id.tvArtist);
        btnPlayPause = view.findViewById(R.id.btnPlayPause);
        btnNext = view.findViewById(R.id.btnNext);
        progressLine = view.findViewById(R.id.progressLine);
        miniAudioWaveView = view.findViewById(R.id.miniAudioWaveView);
        if (miniAudioWaveView != null) {
            miniAudioWaveView.setCompact(true);
            view.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                var metrics = getResources().getDisplayMetrics();
                boolean room = right - left >= 380 * metrics.density
                        && getResources().getConfiguration().fontScale < 1.2f;
                miniAudioWaveView.setVisibility(room ? View.VISIBLE : View.GONE);
                miniAudioWaveView.setPlaying(room && !LiquidGlassRenderer.isReducedMotion(requireContext())
                        && Boolean.TRUE.equals(playbackViewModel.getIsPlaying().getValue()));
                updateProgressLine(playbackViewModel.getCurrentPositionMs().getValue(),
                        playbackViewModel.getDurationMs().getValue());
            });
        }

        // Activity-scoped ViewModel
        playbackViewModel = new ViewModelProvider(requireActivity()).get(PlaybackViewModel.class);

        // Observe current song
        playbackViewModel.getCurrentSong().observe(getViewLifecycleOwner(), this::updateSong);

        playbackViewModel.getControllerReady().observe(getViewLifecycleOwner(), ready -> updateStatus());
        playbackViewModel.getPlaybackState().observe(getViewLifecycleOwner(), state -> updateStatus());
        playbackViewModel.getPlayWhenReady().observe(getViewLifecycleOwner(), ready -> updateStatus());
        playbackViewModel.getErrorMessage().observe(getViewLifecycleOwner(), error -> updateStatus());
        playbackViewModel.getIsPlaying().observe(getViewLifecycleOwner(), playing -> {
            if (miniAudioWaveView != null) {
                miniAudioWaveView.setPlaying(Boolean.TRUE.equals(playing)
                        && miniAudioWaveView.getVisibility() == View.VISIBLE
                        && !LiquidGlassRenderer.isReducedMotion(requireContext()));
            }
        });

        // Observe progress for the top line
        playbackViewModel.getCurrentPositionMs().observe(getViewLifecycleOwner(), pos -> {
            updateProgressLine(pos, playbackViewModel.getDurationMs().getValue());
        });

        playbackViewModel.getDurationMs().observe(getViewLifecycleOwner(), duration -> {
            updateProgressLine(playbackViewModel.getCurrentPositionMs().getValue(), duration);
        });

        // Observe Morphism design tokens
        com.psthetech.swara.ui.theme.MorphismThemeManager.getInstance()
                .getDesignTokens().observe(getViewLifecycleOwner(), tokens -> {
                    if (tokens == null || getView() == null) return;

                    // Apply glass mini-player surface (fully-rounded, translucent, highlight gradient)
                    GradientDrawable glassDrawable = tokens.createGlassMiniPlayerDrawable(requireContext());
                    rootView.setBackground(glassDrawable);
                    rootView.setClipToOutline(true);

                    // Round the artwork corners using a ShapeAppearance-style outline
                    if (ivArtwork != null) {
                        float artworkCornerPx = 8 * requireContext().getResources().getDisplayMetrics().density;
                        android.graphics.drawable.GradientDrawable artworkBg =
                                new android.graphics.drawable.GradientDrawable();
                        artworkBg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
                        artworkBg.setColor(tokens.getSurfaceElevatedColor());
                        artworkBg.setCornerRadius(artworkCornerPx);
                        ivArtwork.setBackground(artworkBg);
                        ivArtwork.setClipToOutline(true);
                    }

                    // Text colors
                    tvTitle.setTextColor(tokens.getTextPrimaryColor());
                    tvArtist.setTextColor(tokens.getTextSecondaryColor());

                    // Play/pause button — glass pill with accent tint
                    if (btnPlayPause != null) {
                        GradientDrawable btnBg = tokens.createGlassPillDrawable(requireContext());
                        btnPlayPause.setBackground(btnBg);
                        btnPlayPause.setColorFilter(tokens.getReadableAccentColor());
                    }

                    // Next button — simple accent tint on transparent
                    if (btnNext != null) {
                        btnNext.setColorFilter(tokens.getReadableAccentColor());
                    }

                    // Progress line color
                    if (progressLine != null) {
                        progressLine.setBackgroundColor(tokens.getReadableAccentColor());
                    }

                    if (miniAudioWaveView != null) {
                        miniAudioWaveView.setDesignTokens(tokens);
                    }
                });

        // Tap the mini-player → open Now Playing.
        // MiniPlayerFragment lives outside the nav graph (in mini_player_container),
        // so we must reach the NavHostFragment via the host activity's FragmentManager.
        summary.setOnClickListener(v -> {
            NavHostFragment navHostFragment = (NavHostFragment)
                    requireActivity().getSupportFragmentManager()
                            .findFragmentById(R.id.nav_host_fragment);
            if (navHostFragment != null && navHostFragment.getNavController().getCurrentDestination() != null
                    && navHostFragment.getNavController().getCurrentDestination().getId() != R.id.nowPlayingFragment) {
                navHostFragment.getNavController().navigate(R.id.nowPlayingFragment);
            }
        });

        // Attach press animation to the entire mini-player (respects reduced-motion)
        LiquidGlassRenderer.attachPressAnimation(summary);
        if (btnPlayPause != null) LiquidGlassRenderer.attachPressAnimation(btnPlayPause);
        if (btnNext != null) LiquidGlassRenderer.attachPressAnimation(btnNext);

        btnPlayPause.setOnClickListener(v -> playbackViewModel.togglePlayPause());

        btnNext.setOnClickListener(v -> playbackViewModel.skipToNext());
    }

    private void updateSong(@Nullable Song song) {
        tvTitle.setText(song == null ? getString(R.string.no_song_playing) : song.getTitle());
        if (song == null) {
            ArtworkHelper.clear(requireContext(), ivArtwork);
            ivArtwork.setImageResource(R.drawable.ic_artwork_fallback);
            updateProgressLine(null, null);
        } else {
            ArtworkHelper.loadSongArtWithCrossfade(requireContext(), song, ivArtwork);
        }
        updateStatus();
    }

    private void updateStatus() {
        Song song = playbackViewModel.getCurrentSong().getValue();
        Integer state = playbackViewModel.getPlaybackState().getValue();
        boolean ready = Boolean.TRUE.equals(playbackViewModel.getControllerReady().getValue());
        boolean requested = Boolean.TRUE.equals(playbackViewModel.getPlayWhenReady().getValue());
        String error = playbackViewModel.getErrorMessage().getValue();
        boolean buffering = state != null && state == Player.STATE_BUFFERING;
        boolean pause = requested && state != null && (buffering || state == Player.STATE_READY);
        btnPlayPause.setImageResource(pause ? R.drawable.ic_pause : R.drawable.ic_play);
        btnPlayPause.setContentDescription(getString(error != null && song != null ? R.string.player_retry
                : pause ? R.string.pause : R.string.play));
        btnPlayPause.setEnabled(ready && song != null);
        btnNext.setEnabled(ready && song != null);
        String subtitle = song == null ? "" : song.getArtist();
        if (error != null) subtitle = getString(R.string.player_mini_error);
        else if (buffering) subtitle = getString(R.string.player_buffering);
        else if (!ready) subtitle = getString(R.string.player_connecting);
        tvArtist.setText(subtitle);
        summary.setContentDescription(song == null ? getString(R.string.now_playing)
                : getString(R.string.player_open_now_playing, song.getTitle(), subtitle));
    }

    private void updateProgressLine(@Nullable Long pos, @Nullable Long duration) {
        float fraction = pos == null || duration == null || duration <= 0 ? 0f
                : Math.max(0f, Math.min(1f, (float) (long) pos / duration));
        if (rootView != null && progressLine != null) {
            int totalWidth = rootView.getWidth();
            if (totalWidth > 0) {
                ViewGroup.LayoutParams lp = progressLine.getLayoutParams();
                int width = (int) (totalWidth * fraction);
                if (lp.width != width) {
                    lp.width = width;
                    progressLine.setLayoutParams(lp);
                }
            }
        }
    }
}
