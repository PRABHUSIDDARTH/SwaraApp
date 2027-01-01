package com.psthetech.swara.ui;

import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.View;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.FragmentTransaction;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.navigation.ui.NavigationUI;

import com.google.android.material.navigation.NavigationBarView;
import com.psthetech.swara.R;
import com.psthetech.swara.ui.miniplayer.MiniPlayerFragment;
import com.psthetech.swara.ui.viewmodel.PlaybackViewModel;
import com.psthetech.swara.util.PermissionHelper;

/**
 * Swara V2 Single Activity.
 *
 * Responsibilities:
 *  - Hosts the NavController and all fragment destinations
 *  - Manages the persistent MiniPlayer fragment above the BottomNavigationView
 *  - Initializes the activity-scoped PlaybackViewModel (shared by all fragments)
 *  - Handles audio permission request results
 *  - Applies edge-to-edge insets
 *
 * Does NOT control playback directly — all playback goes through PlaybackViewModel → MediaController.
 */
import android.net.Uri;
import android.widget.Toast;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.psthetech.swara.data.repository.ArtworkRepository;
import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.util.ArtworkHelper;

import androidx.activity.result.IntentSenderRequest;
import com.psthetech.swara.data.repository.SongDeletionManager;
import com.psthetech.swara.ui.viewmodel.LibraryViewModel;
import com.psthetech.swara.ui.viewmodel.PlaylistViewModel;

public class MainActivity extends AppCompatActivity
        implements com.psthetech.swara.ui.voice.VoiceUiCoordinator.Host {

    private static final String REQUESTED_MUSIC_ACCESS = "requested_music_access";

    private NavController navController;
    private PlaybackViewModel playbackViewModel;
    private NavigationBarView bottomNav;
    private View miniPlayerContainer;
    private View musicAccess;
    private TextView musicAccessAction;

    @Nullable private Song pendingArtworkSong;
    private ActivityResultLauncher<String> artworkPickerLauncher;

    @Nullable private Song pendingDeletionSong;
    private int deletedInRun;
    private final java.util.ArrayDeque<Song> queuedDeletions = new java.util.ArrayDeque<>();
    private final java.util.List<Song> pendingBatchDeletion = new java.util.ArrayList<>();
    private ActivityResultLauncher<IntentSenderRequest> deleteRequestLauncher;
    private SongDeletionManager songDeletionManager;
    private boolean hadAudioPermission;

    @Nullable private com.psthetech.swara.ui.voice.VoiceUiCoordinator voiceCoordinator;
    private ActivityResultLauncher<String> micPermissionLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        androidx.core.splashscreen.SplashScreen.installSplashScreen(this);
        super.onCreate(savedInstanceState);

        songDeletionManager = new SongDeletionManager(this);

        artworkPickerLauncher = registerForActivityResult(
                new ActivityResultContracts.GetContent(),
                this::handleImagePicked
        );

        deleteRequestLauncher = registerForActivityResult(
                new ActivityResultContracts.StartIntentSenderForResult(),
                result -> {
                    boolean approved = result.getResultCode() == RESULT_OK;
                    if (!pendingBatchDeletion.isEmpty()) {
                        if (approved) {
                            for (Song song : pendingBatchDeletion) {
                                songDeletionManager.onSystemDeleteConfirmed(song);
                                forgetDeletedSong(song);
                            }
                            announceDeletions(pendingBatchDeletion.size());
                        }
                        pendingBatchDeletion.clear();
                        return;
                    }
                    Song song = pendingDeletionSong;
                    pendingDeletionSong = null;
                    if (song == null) return;
                    if (!approved) {
                        queuedDeletions.clear();
                        if (deletedInRun > 0) announceDeletions(deletedInRun);
                        Toast.makeText(this, R.string.song_delete_failed, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (android.os.Build.VERSION.SDK_INT == android.os.Build.VERSION_CODES.Q) {
                        // Android 10 only grants access here; the delete has to be repeated.
                        performDeleteSong(song);
                    } else {
                        songDeletionManager.onSystemDeleteConfirmed(song);
                        onSongDeletedSuccessfully(song);
                        deleteNextQueued();
                    }
                }
        );

        micPermissionLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                granted -> {
                    if (voiceCoordinator != null) voiceCoordinator.onPermissionResult(granted);
                }
        );

        // Initialize Morphism & Theme engine
        com.psthetech.swara.ui.theme.MorphismThemeManager.getInstance().init(this);

        EdgeToEdge.enable(this);
        // Activity-scoped PlaybackViewModel (shared by all fragments) and tap-to-talk voice
        // commands (mic, listening sheet, permission flow). Created before
        // setContentView so fragments restored during inflation can already reach it.
        playbackViewModel = new ViewModelProvider(this).get(PlaybackViewModel.class);
        voiceCoordinator = new com.psthetech.swara.ui.voice.VoiceUiCoordinator(
                this, playbackViewModel, micPermissionLauncher);

        setContentView(R.layout.activity_main);

        // Landscape is short: bottom sheets must open fully expanded or their controls sit below
        // the fold (the default peek height is a fraction of the width). Applies to every sheet
        // after rotation too, because the fragment restarts with the new configuration.
        getSupportFragmentManager().registerFragmentLifecycleCallbacks(
                new androidx.fragment.app.FragmentManager.FragmentLifecycleCallbacks() {
                    @Override
                    public void onFragmentStarted(@androidx.annotation.NonNull androidx.fragment.app.FragmentManager fm,
                                                  @androidx.annotation.NonNull androidx.fragment.app.Fragment f) {
                        if (!isLandscape()) return;
                        if (!(f instanceof com.google.android.material.bottomsheet.BottomSheetDialogFragment)) return;
                        android.app.Dialog d = ((androidx.fragment.app.DialogFragment) f).getDialog();
                        if (d instanceof com.google.android.material.bottomsheet.BottomSheetDialog) {
                            com.google.android.material.bottomsheet.BottomSheetBehavior<?> b =
                                    ((com.google.android.material.bottomsheet.BottomSheetDialog) d).getBehavior();
                            b.setSkipCollapsed(true);
                            b.setState(com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED);
                        }
                    }
                }, true);

        // Apply window insets
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            // Include the display cutout so a notch in landscape never clips the rail or content.
            Insets systemBars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            int bottom = Math.max(systemBars.bottom, insets.getInsets(WindowInsetsCompat.Type.ime()).bottom);
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, bottom);
            boolean keyboard = insets.isVisible(WindowInsetsCompat.Type.ime());
            if (keyboard != keyboardVisible) {
                keyboardVisible = keyboard;
                updateChrome();
            }
            return insets.inset(systemBars.left, systemBars.top, systemBars.right, bottom);
        });

        bottomNav = findViewById(R.id.bottom_nav);
        miniPlayerContainer = findViewById(R.id.mini_player_container);
        musicAccess = findViewById(R.id.music_access_banner);
        musicAccessAction = findViewById(R.id.music_access_action);
        musicAccessAction.setOnClickListener(v -> requestMusicAccess());
        hadAudioPermission = PermissionHelper.hasAudioPermission(this);

        com.psthetech.swara.ui.theme.MorphismThemeManager.getInstance()
                .getDesignTokens().observe(this, tokens -> {
                    if (tokens == null) return;
                    View mainRoot = findViewById(R.id.main);
                    if (mainRoot != null) mainRoot.setBackground(tokens.createAmbientDrawable());
                    androidx.core.view.WindowInsetsControllerCompat bars =
                            androidx.core.view.WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
                    bars.setAppearanceLightStatusBars(!tokens.isNightMode());
                    bars.setAppearanceLightNavigationBars(!tokens.isNightMode());
                    com.psthetech.swara.ui.theme.MorphismThemeManager.getInstance()
                            .applyToBottomNav(bottomNav, tokens);
                });

        // Set up Navigation Component.
        NavHostFragment navHostFragment = (NavHostFragment)
                getSupportFragmentManager().findFragmentById(R.id.nav_host_fragment);
        navController = navHostFragment.getNavController();
        NavigationUI.setupWithNavController(bottomNav, navController);
        setupHeySwaraNavItem();

        // The activity-scoped PlaybackViewModel (shared by all fragments) was created above,
        // before setContentView, together with the voice coordinator.

        // Show/hide mini-player based on active song
        playbackViewModel.getCurrentSong().observe(this, song -> {
            hasSong = song != null;
            updateChrome();
        });

        // Landscape: the rail and mini player step aside on the expanded Now Playing screen.
        // The listener fires immediately with the current destination, so this also restores the
        // right state after rotation or Back.
        navController.addOnDestinationChangedListener((controller, destination, args) -> {
            onNowPlaying = destination.getId() == R.id.nowPlayingFragment;
            updateChrome();
            updateMusicAccess();
        });

        checkIntentForNowPlaying(getIntent());
    }

    /**
     * Hey Swara (centre nav item) is an action, not a destination. The selection listener
     * returns false for it, so it can never become the checked tab (also after rotation or back
     * navigation); every other item keeps the stock NavigationUI behaviour. When the voice
     * models are unavailable the item stays visible but disabled.
     */
    private void setupHeySwaraNavItem() {
        bottomNav.setOnItemSelectedListener(item -> {
            if (item.getItemId() == R.id.heySwaraItem) {
                if (voiceCoordinator != null) voiceCoordinator.onMicTapped();
                return false;
            }
            return NavigationUI.onNavDestinationSelected(item, navController);
        });
        if (voiceCoordinator != null) {
            voiceCoordinator.micVisible().observe(this, visible -> {
                boolean enabled = Boolean.TRUE.equals(visible);
                android.view.MenuItem hey = bottomNav.getMenu().findItem(R.id.heySwaraItem);
                if (hey != null) hey.setEnabled(enabled);
                View heyView = bottomNav.findViewById(R.id.heySwaraItem);
                if (heyView != null) heyView.setAlpha(enabled ? 1f : 0.4f);
            });
        } else {
            android.view.MenuItem hey = bottomNav.getMenu().findItem(R.id.heySwaraItem);
            if (hey != null) hey.setEnabled(false);
        }
    }

    public static final String EXTRA_OPEN_NOW_PLAYING = "extra_open_now_playing";

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        checkIntentForNowPlaying(intent);
    }

    private void checkIntentForNowPlaying(@Nullable android.content.Intent intent) {
        if (intent != null && intent.getBooleanExtra(EXTRA_OPEN_NOW_PLAYING, false)) {
            openNowPlaying();
        }
    }

    public void openNowPlaying() {
        if (navController != null) {
            try {
                navController.navigate(R.id.nowPlayingFragment);
            } catch (Exception ignored) {}
        }
    }

    public void promptDeleteSong(Song song) {
        if (song == null) return;
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.confirm_delete_song_title)
                .setMessage(getString(R.string.confirm_delete_song_message, song.getTitle()))
                .setPositiveButton(R.string.delete, (dialog, which) -> performDeleteSong(song))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    public void promptDeleteSongs(java.util.List<Song> songs) {
        java.util.LinkedHashMap<Long, Song> unique = new java.util.LinkedHashMap<>();
        for (Song song : songs) unique.put(song.getId(), song);
        java.util.List<Song> targets = new java.util.ArrayList<>(unique.values());
        if (targets.isEmpty()) return;
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.confirm_delete_songs_title)
                .setMessage(getResources().getQuantityString(
                        R.plurals.confirm_delete_songs_message, targets.size(), targets.size()))
                .setPositiveButton(R.string.delete, (dialog, which) -> {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                        try {
                            pendingBatchDeletion.clear();
                            pendingBatchDeletion.addAll(targets);
                            deleteRequestLauncher.launch(songDeletionManager.batchDeleteRequest(targets));
                        } catch (RuntimeException failure) {
                            pendingBatchDeletion.clear();
                            Toast.makeText(this, R.string.song_delete_failed, Toast.LENGTH_SHORT).show();
                        }
                    } else {
                        queuedDeletions.addAll(targets);
                        deleteNextQueued();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void deleteNextQueued() {
        Song next = queuedDeletions.poll();
        if (next != null) performDeleteSong(next);
        else if (deletedInRun > 0) announceDeletions(deletedInRun); // the last file failed
    }

    private void performDeleteSong(Song song) {
        songDeletionManager.deleteSong(song, new SongDeletionManager.DeletionCallback() {
            @Override
            public void onDeletionSuccess(Song song) {
                onSongDeletedSuccessfully(song);
                deleteNextQueued();
            }

            @Override
            public void onDeletionFailed(Song song, String reason) {
                Toast.makeText(MainActivity.this, getString(R.string.song_delete_failed) + (reason != null ? ": " + reason : ""), Toast.LENGTH_SHORT).show();
                deleteNextQueued();
            }

            @Override
            public void onSystemPromptRequired(IntentSenderRequest request, Song song) {
                pendingDeletionSong = song;
                deleteRequestLauncher.launch(request);
            }
        });
    }

    private void onSongDeletedSuccessfully(Song song) {
        forgetDeletedSong(song);
        deletedInRun++;
        // A multi-delete on older Android reports once, after its last file.
        if (queuedDeletions.isEmpty()) announceDeletions(deletedInRun);
    }

    private void forgetDeletedSong(Song song) {
        if (playbackViewModel != null) {
            playbackViewModel.handleSongDeleted(song.getId());
        }
    }

    private void announceDeletions(int count) {
        deletedInRun = 0;
        Toast.makeText(this, count == 1 ? getString(R.string.song_deleted)
                : getResources().getQuantityString(R.plurals.deleted_songs, count, count),
                Toast.LENGTH_SHORT).show();
        LibraryViewModel libraryVm = new ViewModelProvider(this).get(LibraryViewModel.class);
        libraryVm.loadSongs();
    }

    public void promptEditArtwork(Song song) {
        if (song == null) return;
        ArtworkRepository repo = new ArtworkRepository(this);
        if (repo.hasCustomArtwork(song.getId())) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.edit_artwork)
                    .setItems(new CharSequence[]{
                            getString(R.string.change_artwork),
                            getString(R.string.reset_artwork)
                    }, (dialog, which) -> {
                        if (which == 0) {
                            launchImagePicker(song);
                        } else if (which == 1) {
                            resetArtwork(song);
                        }
                    })
                    .show();
        } else {
            launchImagePicker(song);
        }
    }

    public void promptEditSongInfo(Song song) {
        if (song == null) return;
        com.psthetech.swara.ui.metadata.EditSongInfoBottomSheet sheet =
                com.psthetech.swara.ui.metadata.EditSongInfoBottomSheet.newInstance(song);
        sheet.show(getSupportFragmentManager(), com.psthetech.swara.ui.metadata.EditSongInfoBottomSheet.TAG);
    }

    private void launchImagePicker(Song song) {
        this.pendingArtworkSong = song;
        artworkPickerLauncher.launch("image/*");
    }

    private void resetArtwork(Song song) {
        ArtworkRepository repo = new ArtworkRepository(this);
        repo.removeCustomArtwork(song.getId());
        ArtworkHelper.notifyArtworkChanged(this);
        Toast.makeText(this, R.string.artwork_reset, Toast.LENGTH_SHORT).show();
        refreshPlaybackArtwork(song);
    }

    private void handleImagePicked(@Nullable Uri uri) {
        if (pendingArtworkSong == null || uri == null) return;
        ArtworkRepository repo = new ArtworkRepository(this);
        boolean saved = repo.saveCustomArtwork(pendingArtworkSong.getId(), uri);
        if (saved) {
            ArtworkHelper.notifyArtworkChanged(this);
            Toast.makeText(this, R.string.artwork_updated, Toast.LENGTH_SHORT).show();
            refreshPlaybackArtwork(pendingArtworkSong);
        } else {
            Toast.makeText(this, "Failed to update artwork", Toast.LENGTH_SHORT).show();
        }
        pendingArtworkSong = null;
    }

    private void refreshPlaybackArtwork(Song song) {
        if (playbackViewModel != null) {
            playbackViewModel.refreshCurrentSongArtwork();
            Song current = playbackViewModel.getCurrentSong().getValue();
            if (current != null && (song == null || current.getId() == song.getId())) {
                boolean isPlaying = Boolean.TRUE.equals(playbackViewModel.getIsPlaying().getValue());
                com.psthetech.swara.widget.SwaraWidgetUpdater.pushUpdate(this, current, isPlaying);
            }
        }
        // Force refresh active fragments
        recreateNavHostChild();
    }

    private void recreateNavHostChild() {
        NavHostFragment navHostFragment = (NavHostFragment)
                getSupportFragmentManager().findFragmentById(R.id.nav_host_fragment);
        if (navHostFragment != null && navHostFragment.getChildFragmentManager().getFragments().size() > 0) {
            // Touch fragment view to trigger re-bind
            View view = navHostFragment.requireView();
            view.invalidate();
        }
    }

    private boolean hasSong = false;
    private boolean onNowPlaying = false;
    private boolean keyboardVisible;

    private boolean isLandscape() {
        return getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
    }

    /** Single place that decides whether the nav and the mini player are visible. */
    private void updateChrome() {
        if (bottomNav == null || miniPlayerContainer == null) return;
        boolean hidden = keyboardVisible || (onNowPlaying && isLandscape());
        bottomNav.setVisibility(hidden ? View.GONE : View.VISIBLE);
        if (hasSong && !hidden) showMiniPlayer();
        else {
            miniPlayerContainer.setVisibility(View.GONE);
        }
    }

    private void showMiniPlayer() {
        if (miniPlayerContainer.getVisibility() == View.VISIBLE) return;
        // Add MiniPlayerFragment if not already added
        if (getSupportFragmentManager().findFragmentByTag("mini_player") == null) {
            FragmentTransaction ft = getSupportFragmentManager().beginTransaction();
            ft.replace(R.id.mini_player_container, new MiniPlayerFragment(), "mini_player");
            ft.commit();
        }
        miniPlayerContainer.setVisibility(View.VISIBLE);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != PermissionHelper.REQUEST_CODE_AUDIO) return;
        boolean granted = grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        hadAudioPermission = granted;
        if (granted) {
            // The first library query ran before the grant and came back empty.
            new ViewModelProvider(this).get(LibraryViewModel.class).refreshAll();
            com.psthetech.swara.vibe.android.MoodAnalysisWorker.enqueueNow(this);
        }
        updateMusicAccess();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            com.psthetech.swara.voice.wake.WakeWordService.startIfEnabled(this);
        }
        // Permission may have been granted (or revoked) from system Settings while away.
        boolean has = PermissionHelper.hasAudioPermission(this);
        if (has && !hadAudioPermission) {
            new ViewModelProvider(this).get(LibraryViewModel.class).refreshAll();
            com.psthetech.swara.vibe.android.MoodAnalysisWorker.enqueueNow(this);
        }
        hadAudioPermission = has;
        updateMusicAccess();
    }

    @Override
    protected void onPause() {
        if (voiceCoordinator != null) voiceCoordinator.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (voiceCoordinator != null) {
            voiceCoordinator.onDestroy();
            voiceCoordinator = null;
        }
        super.onDestroy();
    }

    @Nullable
    @Override
    public com.psthetech.swara.ui.voice.VoiceUiCoordinator getVoiceCoordinator() {
        return voiceCoordinator;
    }

    private void updateMusicAccess() {
        if (musicAccess == null || navController == null || navController.getCurrentDestination() == null) return;
        int page = navController.getCurrentDestination().getId();
        boolean libraryPage = page == R.id.homeFragment || page == R.id.libraryFragment
                || page == R.id.searchFragment || page == R.id.favoritesFragment;
        musicAccess.setVisibility(libraryPage && !hadAudioPermission ? View.VISIBLE : View.GONE);
        musicAccessAction.setText(needsMusicAccessSettings() ? R.string.open_settings : R.string.music_access_allow);
    }

    private boolean needsMusicAccessSettings() {
        return getPreferences(MODE_PRIVATE).getBoolean(REQUESTED_MUSIC_ACCESS, false)
                && !PermissionHelper.shouldShowRationale(this);
    }

    private void requestMusicAccess() {
        if (needsMusicAccessSettings()) {
            startActivity(new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null)));
        } else {
            getPreferences(MODE_PRIVATE).edit().putBoolean(REQUESTED_MUSIC_ACCESS, true).apply();
            PermissionHelper.requestAudioPermission(this);
        }
    }

    @Override
    public boolean onSupportNavigateUp() {
        return navController.navigateUp() || super.onSupportNavigateUp();
    }
}
