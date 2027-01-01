package com.psthetech.swara.ui.home;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.Navigation;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.psthetech.swara.R;
import com.psthetech.swara.data.db.entity.Playlist;
import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.ui.adapter.HomePlaylistAdapter;
import com.psthetech.swara.ui.adapter.SongAdapter;
import com.psthetech.swara.ui.playlists.AddToPlaylistDialog;
import com.psthetech.swara.ui.viewmodel.FavoritesViewModel;
import com.psthetech.swara.ui.viewmodel.LibraryViewModel;
import com.psthetech.swara.ui.viewmodel.PlaybackViewModel;
import com.psthetech.swara.ui.viewmodel.PlaylistViewModel;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class HomeFragment extends Fragment implements SongAdapter.Listener {

    private LibraryViewModel libraryViewModel;
    private PlaybackViewModel playbackViewModel;
    private FavoritesViewModel favoritesViewModel;
    private PlaylistViewModel playlistViewModel;

    private TextView tvGreeting;
    private RecyclerView rvRecentlyPlayed;
    private RecyclerView rvRecentlyAdded;
    private RecyclerView rvPlaylists;
    private RecyclerView rvForYou;
    private View sectionForYou;
    private com.psthetech.swara.ui.adapter.MixAdapter mixAdapter;
    private List<com.psthetech.swara.data.db.entity.Mix> storedMixes;
    private View sectionRecentlyPlayed;
    private View sectionRecentlyAdded;
    private View layoutEmpty;
    private TextView tvSeeAllPlaylists;
    private TextView playlistEmptyHint;

    private SongAdapter recentlyPlayedAdapter;
    private SongAdapter recentlyAddedAdapter;
    private HomePlaylistAdapter playlistAdapter;
    private Set<Long> favoriteSongIds = new HashSet<>();

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_home, container, false);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        notificationPermission = registerForActivityResult(
                new androidx.activity.result.contract.ActivityResultContracts.RequestPermission(), granted -> { });
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        libraryViewModel  = new ViewModelProvider(requireActivity()).get(LibraryViewModel.class);
        playbackViewModel = new ViewModelProvider(requireActivity()).get(PlaybackViewModel.class);
        favoritesViewModel = new ViewModelProvider(requireActivity()).get(FavoritesViewModel.class);
        playlistViewModel  = new ViewModelProvider(requireActivity()).get(PlaylistViewModel.class);

        tvGreeting          = view.findViewById(R.id.tvGreeting);
        rvRecentlyPlayed    = view.findViewById(R.id.rvRecentlyPlayed);
        rvRecentlyAdded     = view.findViewById(R.id.rvRecentlyAdded);
        rvPlaylists         = view.findViewById(R.id.rvPlaylists);
        rvForYou            = view.findViewById(R.id.rvForYou);
        sectionForYou       = view.findViewById(R.id.sectionForYou);
        sectionRecentlyPlayed = view.findViewById(R.id.sectionRecentlyPlayed);
        sectionRecentlyAdded  = view.findViewById(R.id.sectionRecentlyAdded);
        layoutEmpty           = view.findViewById(R.id.layoutEmpty);
        tvSeeAllPlaylists     = view.findViewById(R.id.tvSeeAllPlaylists);
        playlistEmptyHint     = view.findViewById(R.id.home_playlists_empty);

        setGreeting();

        recentlyPlayedAdapter = new SongAdapter(new SongAdapter.Listener() {
            @Override
            public void onStartVibe(Song song) {
                HomeFragment.this.onStartVibe(song);
            }

            @Override
            public void onSongClick(Song song, int position) {
                playSongFromList(song, recentlyPlayedAdapter.getCurrentList());
            }

            @Override
            public void onFavoriteToggle(Song song, boolean currentlyFavorite) {
                HomeFragment.this.onFavoriteToggle(song, currentlyFavorite);
            }

            @Override
            public void onPlayNext(Song song) {
                HomeFragment.this.onPlayNext(song);
            }

            @Override
            public void onAddToQueue(Song song) {
                HomeFragment.this.onAddToQueue(song);
            }

            @Override
            public void onAddToPlaylist(Song song) {
                HomeFragment.this.onAddToPlaylist(song);
            }

            @Override
            public void onRemoveFromPlaylist(Song song) {}

            @Override
            public void onEditArtwork(Song song) {
                HomeFragment.this.onEditArtwork(song);
            }

            @Override
            public void onDeleteSong(Song song) {
                HomeFragment.this.onDeleteSong(song);
            }
        });
        rvRecentlyPlayed.setLayoutManager(
                new LinearLayoutManager(getContext(), LinearLayoutManager.HORIZONTAL, false));
        rvRecentlyPlayed.setAdapter(recentlyPlayedAdapter);

        recentlyAddedAdapter = new SongAdapter(new SongAdapter.Listener() {
            @Override
            public void onStartVibe(Song song) {
                HomeFragment.this.onStartVibe(song);
            }

            @Override
            public void onSongClick(Song song, int position) {
                playSongFromList(song, recentlyAddedAdapter.getCurrentList());
            }

            @Override
            public void onFavoriteToggle(Song song, boolean currentlyFavorite) {
                HomeFragment.this.onFavoriteToggle(song, currentlyFavorite);
            }

            @Override
            public void onPlayNext(Song song) {
                HomeFragment.this.onPlayNext(song);
            }

            @Override
            public void onAddToQueue(Song song) {
                HomeFragment.this.onAddToQueue(song);
            }

            @Override
            public void onAddToPlaylist(Song song) {
                HomeFragment.this.onAddToPlaylist(song);
            }

            @Override
            public void onRemoveFromPlaylist(Song song) {}

            @Override
            public void onEditArtwork(Song song) {
                HomeFragment.this.onEditArtwork(song);
            }

            @Override
            public void onDeleteSong(Song song) {
                HomeFragment.this.onDeleteSong(song);
            }
        });
        rvRecentlyAdded.setLayoutManager(
                new LinearLayoutManager(getContext(), LinearLayoutManager.HORIZONTAL, false));
        rvRecentlyAdded.setAdapter(recentlyAddedAdapter);

        mixAdapter = new com.psthetech.swara.ui.adapter.MixAdapter(this::onMixClick);
        rvForYou.setLayoutManager(
                new LinearLayoutManager(getContext(), LinearLayoutManager.HORIZONTAL, false));
        rvForYou.setAdapter(mixAdapter);

        playlistAdapter = new HomePlaylistAdapter(this::onPlaylistClick);
        playlistAdapter.setArtworkStore(playlistViewModel.getPlaylistArtworkStore());
        rvPlaylists.setLayoutManager(
                new LinearLayoutManager(getContext(), LinearLayoutManager.HORIZONTAL, false));
        rvPlaylists.setAdapter(playlistAdapter);

        // "See all" navigates to the Playlists tab
        if (tvSeeAllPlaylists != null) {
            tvSeeAllPlaylists.setOnClickListener(v ->
                    Navigation.findNavController(v).navigate(R.id.playlistsFragment));
        }

        if (com.psthetech.swara.BuildConfig.DEBUG) {
            View appNameView = view.findViewById(R.id.tvAppName);
            if (appNameView != null) {
                appNameView.setOnLongClickListener(v -> {
                    try {
                        startActivity(new android.content.Intent().setClassName(
                                requireContext().getPackageName(),
                                "com.psthetech.swara.ui.debug.MoodDebugActivity"));
                    } catch (android.content.ActivityNotFoundException ignored) { }
                    return true;
                });
            }
        }

        View btnSettings = view.findViewById(R.id.btnSettings);
        if (btnSettings != null) {
            btnSettings.setOnClickListener(v ->
                    Navigation.findNavController(v).navigate(R.id.action_home_to_settings));
        }

        View btnYourStats = view.findViewById(R.id.btnYourStats);
        if (btnYourStats != null) {
            btnYourStats.setOnClickListener(v ->
                    Navigation.findNavController(v).navigate(R.id.action_home_to_stats));
        }
        bindWrappedBanner(view);

        com.psthetech.swara.ui.theme.MorphismThemeManager.getInstance()
                .getDesignTokens().observe(getViewLifecycleOwner(), tokens -> {
                    if (tokens == null || getView() == null) return;
                    View root = view.findViewById(R.id.layoutContent);
                    if (root != null) root.setBackground(tokens.createAmbientDrawable());
                    if (tvGreeting != null) tvGreeting.setTextColor(tokens.getTextPrimaryColor());
                    TextView tvAppName = view.findViewById(R.id.tvAppName);
                    if (tvAppName != null) tvAppName.setTextColor(tokens.getTextSecondaryColor());
                    if (btnSettings != null && btnSettings instanceof android.widget.ImageView) {
                        ((android.widget.ImageView) btnSettings).setColorFilter(tokens.getIconSecondaryColor());
                    }
                    if (btnYourStats instanceof android.widget.ImageView) {
                        ((android.widget.ImageView) btnYourStats).setColorFilter(tokens.getIconSecondaryColor());
                    }
                    tvSeeAllPlaylists.setTextColor(tokens.getReadableAccentColor());
                    playlistEmptyHint.setTextColor(tokens.getTextSecondaryColor());
                    TextView btnClearHistory = view.findViewById(R.id.btnClearHistory);
                    btnClearHistory.setTextColor(tokens.getReadableAccentColor());
                    // Explicit Section Headers & Welcome Card Text
                    TextView tvHeaderForYou = view.findViewById(R.id.tvHeaderForYou);
                    if (tvHeaderForYou != null) tvHeaderForYou.setTextColor(tokens.getTextPrimaryColor());
                    TextView tvHeaderRecentlyPlayed = view.findViewById(R.id.tvHeaderRecentlyPlayed);
                    if (tvHeaderRecentlyPlayed != null) tvHeaderRecentlyPlayed.setTextColor(tokens.getTextPrimaryColor());
                    TextView tvHeaderPlaylists = view.findViewById(R.id.tvHeaderPlaylists);
                    if (tvHeaderPlaylists != null) tvHeaderPlaylists.setTextColor(tokens.getTextPrimaryColor());
                    TextView tvHeaderRecentlyAdded = view.findViewById(R.id.tvHeaderRecentlyAdded);
                    if (tvHeaderRecentlyAdded != null) tvHeaderRecentlyAdded.setTextColor(tokens.getTextPrimaryColor());
                    TextView tvWelcomeTitle = view.findViewById(R.id.tvWelcomeTitle);
                    if (tvWelcomeTitle != null) tvWelcomeTitle.setTextColor(tokens.getTextPrimaryColor());
                    TextView tvWelcomeSubtitle = view.findViewById(R.id.tvWelcomeSubtitle);
                    if (tvWelcomeSubtitle != null) tvWelcomeSubtitle.setTextColor(tokens.getTextSecondaryColor());

                    View banner = view.findViewById(R.id.wrappedBanner);
                    if (banner != null) banner.setBackground(tokens.createSurfaceVariantDrawable(view.getContext()));
                    TextView bannerTitle = view.findViewById(R.id.tvWrappedBannerTitle);
                    if (bannerTitle != null) bannerTitle.setTextColor(tokens.getTextPrimaryColor());
                    TextView bannerSubtitle = view.findViewById(R.id.tvWrappedBannerSubtitle);
                    if (bannerSubtitle != null) bannerSubtitle.setTextColor(tokens.getTextSecondaryColor());
                    android.widget.ImageView dismiss = view.findViewById(R.id.btnWrappedBannerDismiss);
                    if (dismiss != null) dismiss.setColorFilter(tokens.getIconSecondaryColor());

                    if (mixAdapter != null) mixAdapter.notifyDataSetChanged();
                    if (recentlyPlayedAdapter != null) recentlyPlayedAdapter.notifyDataSetChanged();
                    if (recentlyAddedAdapter != null) recentlyAddedAdapter.notifyDataSetChanged();
                    if (playlistAdapter != null) playlistAdapter.notifyDataSetChanged();
                });

        observeData();

        // Clear recently played history with confirmation
        View btnClearHistory = view.findViewById(R.id.btnClearHistory);
        if (btnClearHistory != null) {
            btnClearHistory.setOnClickListener(v -> {
                com.psthetech.swara.ui.theme.ThemedDialogHelper.showConfirmationDialog(
                        requireContext(),
                        getString(R.string.clear_history_confirm),
                        null,
                        getString(android.R.string.ok),
                        () -> libraryViewModel.clearPlayHistory());
            });
        }
    }

    /** Opens the mix in the playlist screen (mix mode); playback starts from there. */
    private void onMixClick(com.psthetech.swara.data.db.entity.Mix mix) {
        Bundle args = new Bundle();
        args.putLong("playlistId", -1L);
        args.putString("playlistName", mix.title != null ? mix.title : getString(R.string.for_you));
        args.putString("mixKey", mix.mixKey);
        Navigation.findNavController(requireView())
                .navigate(R.id.action_home_to_playlistDetail, args);
    }

    private void onPlaylistClick(Playlist playlist) {
        Bundle args = new Bundle();
        args.putLong("playlistId", playlist.id);
        args.putString("playlistName", playlist.name);
        Navigation.findNavController(requireView())
                .navigate(R.id.action_home_to_playlistDetail, args);
    }

    private void setGreeting() {
        if (tvGreeting == null) return;
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (hour >= 4 && hour < 12)       tvGreeting.setText(R.string.greeting_morning);
        else if (hour >= 12 && hour < 17) tvGreeting.setText(R.string.greeting_afternoon);
        else if (hour >= 17 && hour < 22) tvGreeting.setText(R.string.greeting_evening);
        else                               tvGreeting.setText(R.string.greeting_night);
        View view = getView();
        TextView tvDate = view != null ? view.findViewById(R.id.tvAppName) : null;
        if (tvDate != null) {
            tvDate.setText(android.text.format.DateFormat.format(
                    android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "EEEEdMMMM"),
                    new java.util.Date()));
        }
    }

    private void observeData() {
        favoritesViewModel.getFavoriteSongIds().observe(getViewLifecycleOwner(), ids -> {
            if (ids != null) {
                favoriteSongIds = new HashSet<>(ids);
                recentlyPlayedAdapter.setFavorites(favoriteSongIds);
                recentlyAddedAdapter.setFavorites(favoriteSongIds);
            }
        });

        playbackViewModel.getCurrentSong().observe(getViewLifecycleOwner(), song -> {
            long id = song != null ? song.getId() : -1L;
            if (recentlyPlayedAdapter != null) recentlyPlayedAdapter.setCurrentPlayingSongId(id);
            if (recentlyAddedAdapter != null) recentlyAddedAdapter.setCurrentPlayingSongId(id);
        });

        // For you mixes
        com.psthetech.swara.data.db.AppDatabase.getInstance(requireContext().getApplicationContext())
                .mixDao().allLive().observe(getViewLifecycleOwner(), mixes -> {
                    storedMixes = mixes;
                    showMixesForCurrentHour();
                });

        // Recently Added
        libraryViewModel.getRecentlyAddedSongs().observe(getViewLifecycleOwner(), songs -> {
            if (songs == null || songs.isEmpty()) {
                if (layoutEmpty != null) layoutEmpty.setVisibility(
                        com.psthetech.swara.util.PermissionHelper.hasAudioPermission(requireContext())
                                ? View.VISIBLE : View.GONE);
                if (sectionRecentlyAdded != null) sectionRecentlyAdded.setVisibility(View.GONE);
            } else {
                if (layoutEmpty != null) layoutEmpty.setVisibility(View.GONE);
                if (sectionRecentlyAdded != null) sectionRecentlyAdded.setVisibility(View.VISIBLE);
                recentlyAddedAdapter.submitList(songs);
            }
        });

        // Recently Played
        libraryViewModel.getRecentlyPlayedSongs().observe(getViewLifecycleOwner(), songs -> {
            if (songs != null && !songs.isEmpty()) {
                if (sectionRecentlyPlayed != null) sectionRecentlyPlayed.setVisibility(View.VISIBLE);
                recentlyPlayedAdapter.submitList(songs);
            } else {
                if (sectionRecentlyPlayed != null) sectionRecentlyPlayed.setVisibility(View.GONE);
            }
        });

        // Playlists
        playlistViewModel.getAllPlaylists().observe(getViewLifecycleOwner(), playlists -> {
            boolean hasPlaylists = playlists != null && !playlists.isEmpty();
            rvPlaylists.setVisibility(hasPlaylists ? View.VISIBLE : View.GONE);
            playlistEmptyHint.setVisibility(hasPlaylists ? View.GONE : View.VISIBLE);
            tvSeeAllPlaylists.setText(hasPlaylists ? R.string.see_all : R.string.library_manage_playlists);
            playlistAdapter.submitList(playlists);
        });

        // Reactive playlist song counts
        playlistViewModel.getSongCountsMapLive().observe(getViewLifecycleOwner(), counts -> {
            if (playlistAdapter != null && counts != null) {
                playlistAdapter.setSongCounts(counts);
            }
        });
    }

    /** Shows feel-good/rediscover plus only the time-of-day mix for the current hour. */
    private void showMixesForCurrentHour() {
        if (mixAdapter == null) return;
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        List<com.psthetech.swara.data.db.entity.Mix> visible = new ArrayList<>();
        if (storedMixes != null) {
            for (com.psthetech.swara.data.db.entity.Mix m : storedMixes) {
                if (com.psthetech.swara.vibe.MixBuilder.isVisibleAtHour(m.mixKey, hour)) {
                    visible.add(m);
                }
            }
        }
        if (sectionForYou != null) {
            sectionForYou.setVisibility(visible.isEmpty() ? View.GONE : View.VISIBLE);
        }
        mixAdapter.submitList(visible);
    }

    /** Shows "Your <period> Wrapped is ready" for a fresh, undismissed recap. */
    private void bindWrappedBanner(View view) {
        View banner = view.findViewById(R.id.wrappedBanner);
        TextView title = view.findViewById(R.id.tvWrappedBannerTitle);
        if (banner == null || title == null) return;
        long since = System.currentTimeMillis() - 14L * 86_400_000L;
        com.psthetech.swara.data.db.AppDatabase.getInstance(requireContext()).wrappedDao()
                .latestUndismissedLive(since)
                .observe(getViewLifecycleOwner(), recap -> {
                    boolean show = com.psthetech.swara.wrapped.ui.BannerPolicy
                            .showBanner(recap, System.currentTimeMillis());
                    banner.setVisibility(show ? View.VISIBLE : View.GONE);
                    if (!show) return;
                    String key = recap.recapKey;
                    title.setText(getString(R.string.wrapped_banner_title, recapName(recap)));
                    banner.setOnClickListener(v -> startActivity(
                            com.psthetech.swara.wrapped.ui.WrappedStoryActivity.forRecap(requireContext(), key)));
                    view.findViewById(R.id.btnWrappedBannerDismiss).setOnClickListener(v -> {
                        banner.setVisibility(View.GONE);
                        android.content.Context app = requireContext().getApplicationContext();
                        com.psthetech.swara.SwaraApplication.getInstance().getDbExecutor().execute(() ->
                                com.psthetech.swara.data.db.AppDatabase.getInstance(app).wrappedDao().dismissBanner(key));
                    });
                    onWrappedBannerShown();
                });
    }

    /** "October" for a monthly recap, "2026" for a yearly one. */
    private static String recapName(com.psthetech.swara.data.db.entity.Recap r) {
        if (r.recapKey.startsWith("year-")) return String.valueOf(r.periodStart / 10000);
        int month = (r.periodStart / 100) % 100;
        return new java.text.DateFormatSymbols(java.util.Locale.getDefault()).getMonths()[month - 1];
    }

    private androidx.activity.result.ActivityResultLauncher<String> notificationPermission;

    /** Asks once (Android 13+) for notification permission, only after a recap banner was seen. */
    private void onWrappedBannerShown() {
        if (android.os.Build.VERSION.SDK_INT < 33 || notificationPermission == null) return;
        android.content.SharedPreferences prefs = requireContext()
                .getSharedPreferences("swara_wrapped", android.content.Context.MODE_PRIVATE);
        if (prefs.getBoolean("wrapped_notif_asked", false)) return;
        if (androidx.core.content.ContextCompat.checkSelfPermission(requireContext(),
                android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            return;
        }
        prefs.edit().putBoolean("wrapped_notif_asked", true).apply();
        notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS);
    }

    @Override
    public void onResume() {
        super.onResume();
        showMixesForCurrentHour();
        // The app may have stayed open since yesterday.
        if (storedMixes != null && !storedMixes.isEmpty()
                && com.psthetech.swara.vibe.android.MixRefreshWorker.isStale(storedMixes)) {
            com.psthetech.swara.vibe.android.MixRefreshWorker.refreshNow(requireContext());
        }
        if (playlistAdapter != null) {
            playlistAdapter.notifyDataSetChanged();
        }
    }

    private void playSongFromList(Song clickedSong, List<Song> list) {
        if (clickedSong == null) return;
        if (list != null && !list.isEmpty()) {
            int targetIndex = -1;
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i).getId() == clickedSong.getId()) {
                    targetIndex = i;
                    break;
                }
            }
            if (targetIndex != -1) {
                playbackViewModel.playSongs(list, targetIndex);
                return;
            }
        }
        playbackViewModel.playSong(clickedSong);
    }

    // ===== SongAdapter.Listener =====

    @Override
    public void onSongClick(Song song, int position) {
        playSongFromList(song, recentlyAddedAdapter.getCurrentList());
    }

    @Override
    public void onFavoriteToggle(Song song, boolean currentlyFavorite) {
        favoritesViewModel.toggleFavorite(song);
    }

    @Override
    public void onPlayNext(Song song) {
        playbackViewModel.playNext(song);
    }

    @Override
    public void onStartVibe(Song song) {
        playbackViewModel.startVibeFrom(song);
    }

    @Override
    public void onAddToQueue(Song song) {
        playbackViewModel.addToQueue(song);
    }

    @Override
    public void onAddToPlaylist(Song song) {
        AddToPlaylistDialog.show(requireActivity(), requireView(), song, playlistViewModel);
    }

    @Override
    public void onRemoveFromPlaylist(Song song) {
        // Not applicable in home screen context
    }

    @Override
    public void onEditArtwork(Song song) {
        if (getActivity() instanceof com.psthetech.swara.ui.MainActivity) {
            ((com.psthetech.swara.ui.MainActivity) getActivity()).promptEditArtwork(song);
        }
    }

    @Override
    public void onDeleteSong(Song song) {
        if (getActivity() instanceof com.psthetech.swara.ui.MainActivity) {
            ((com.psthetech.swara.ui.MainActivity) getActivity()).promptDeleteSong(song);
        }
    }
}
