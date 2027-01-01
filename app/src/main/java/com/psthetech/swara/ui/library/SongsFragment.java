package com.psthetech.swara.ui.library;

import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.Button;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.psthetech.swara.R;
import com.psthetech.swara.data.repository.ShuffleEngine;
import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.download.LinkAudioViewModel;
import com.psthetech.swara.ui.selection.SongSelection;
import com.psthetech.swara.ui.adapter.SongAdapter;
import com.psthetech.swara.ui.playlists.AddToPlaylistDialog;
import com.psthetech.swara.ui.viewmodel.FavoritesViewModel;
import com.psthetech.swara.ui.viewmodel.LibraryViewModel;
import com.psthetech.swara.ui.viewmodel.PlaybackViewModel;
import com.psthetech.swara.ui.viewmodel.PlaylistViewModel;
import com.psthetech.swara.ui.viewmodel.SortOrder;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/**
 * Displays the full song list with sort options.
 *
 * Sort order (including a drag-arranged "Custom" order) is persisted by LibraryViewModel.
 * Long-press a row and drag it up or down to reorder.
 */
public class SongsFragment extends Fragment implements SongAdapter.Listener {

    private static final String PREF_SONGS_EXPANDED_MODE = "pref_songs_expanded_mode";

    private LibraryViewModel libraryViewModel;
    private PlaybackViewModel playbackViewModel;
    private FavoritesViewModel favoritesViewModel;
    private PlaylistViewModel playlistViewModel;

    private RecyclerView recyclerView;
    private ProgressBar progressBar;
    private View layoutEmpty;
    private ImageView btnSort;
    private ImageView btnShuffle;
    private ImageView btnViewMode;

    // Tracks last shuffled order for repeat-avoidance (same spec contract as playlist shuffle)
    private List<Song> lastShuffleOrder = null;

    private SongAdapter songAdapter;
    private SongSelection selection;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_songs, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        libraryViewModel   = new ViewModelProvider(requireActivity()).get(LibraryViewModel.class);
        playbackViewModel  = new ViewModelProvider(requireActivity()).get(PlaybackViewModel.class);
        favoritesViewModel = new ViewModelProvider(requireActivity()).get(FavoritesViewModel.class);
        playlistViewModel  = new ViewModelProvider(requireActivity()).get(PlaylistViewModel.class);

        recyclerView = view.findViewById(R.id.recyclerView);
        progressBar  = view.findViewById(R.id.progressBar);
        layoutEmpty  = view.findViewById(R.id.layoutEmpty);
        btnSort      = view.findViewById(R.id.btnSort);
        btnShuffle   = view.findViewById(R.id.btnShuffle);
        btnViewMode  = view.findViewById(R.id.btnViewMode);

        View download = view.findViewById(R.id.btnDownloadFromLink);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            download.setVisibility(View.VISIBLE);
            new ViewModelProvider(requireActivity()).get(LinkAudioViewModel.class).indicator()
                    .observe(getViewLifecycleOwner(), message -> androidx.core.view.ViewCompat
                            .setStateDescription(download, message == 0 ? null : getString(message)));
            download.setOnClickListener(v -> {
                var nav = androidx.navigation.Navigation.findNavController(v);
                if (nav.getCurrentDestination() != null && nav.getCurrentDestination().getId() == R.id.libraryFragment) {
                    nav.navigate(R.id.action_library_to_downloads);
                }
            });
        }

        songAdapter = new SongAdapter(this);

        android.content.SharedPreferences prefs = requireContext().getSharedPreferences("swara_ui_prefs", android.content.Context.MODE_PRIVATE);
        boolean isExpanded = prefs.getBoolean(PREF_SONGS_EXPANDED_MODE, false);
        songAdapter.setExpandedMode(isExpanded);
        updateViewModeButton(isExpanded);

        recyclerView.setLayoutManager(new LinearLayoutManager(getContext()));
        recyclerView.setAdapter(songAdapter);
        selection = new SongSelection(this,
                () -> songAdapter.getCurrentList(), () -> songAdapter.notifyDataSetChanged());
        songAdapter.setSelection(selection, false);
        new ItemTouchHelper(new DragReorderCallback()).attachToRecyclerView(recyclerView);

        if (btnViewMode != null) {
            btnViewMode.setOnClickListener(v -> {
                boolean newMode = !songAdapter.isExpandedMode();
                songAdapter.setExpandedMode(newMode);
                updateViewModeButton(newMode);
                prefs.edit().putBoolean(PREF_SONGS_EXPANDED_MODE, newMode).apply();
            });
        }

        if (btnSort != null) {
            btnSort.setOnClickListener(this::showSortMenu);
        }

        if (btnShuffle != null) {
            btnShuffle.setOnClickListener(v -> shuffleLibrary());
        }

        observeData();
    }

    private void updateViewModeButton(boolean isExpanded) {
        if (btnViewMode != null) {
            btnViewMode.setImageResource(isExpanded ? R.drawable.ic_view_list : R.drawable.ic_view_expanded);
            btnViewMode.setContentDescription(getString(isExpanded ? R.string.view_mode_compact : R.string.view_mode_expanded));
        }
    }

    // ===== Sort menu =====

    private void showSortMenu(View anchor) {
        PopupMenu popup = new PopupMenu(requireContext(), anchor);
        popup.getMenu().add(0, 0, 0, getString(R.string.sort_title_az));
        popup.getMenu().add(0, 1, 1, getString(R.string.sort_title_za));
        popup.getMenu().add(0, 2, 2, getString(R.string.sort_artist_az));
        popup.getMenu().add(0, 3, 3, getString(R.string.sort_date_added));
        popup.getMenu().add(0, 4, 4, getString(R.string.sort_duration));
        popup.getMenu().add(0, 5, 5, getString(R.string.sort_custom));

        // Show the persisted choice as checked.
        popup.getMenu().setGroupCheckable(0, true, true);
        popup.getMenu().getItem(libraryViewModel.getActiveSortOrder().ordinal()).setChecked(true);

        popup.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 0: libraryViewModel.setSortOrder(SortOrder.TITLE_ASC);   return true;
                case 1: libraryViewModel.setSortOrder(SortOrder.TITLE_DESC);  return true;
                case 2: libraryViewModel.setSortOrder(SortOrder.ARTIST_ASC);  return true;
                case 3: libraryViewModel.setSortOrder(SortOrder.DATE_ADDED);  return true;
                case 4: libraryViewModel.setSortOrder(SortOrder.DURATION_ASC);return true;
                case 5: libraryViewModel.setSortOrder(SortOrder.CUSTOM);      return true;
            }
            return false;
        });
        popup.show();
    }

    // ===== Shuffle =====

    /**
     * Shuffles all visible library songs and starts playback.
     *
     * Contract:
     *  - Does NOT modify the library list order (display unchanged).
     *  - Uses ShuffleEngine.shuffleAvoidRepeat to avoid replaying the exact same order.
     *  - Deduplicates by Song ID before shuffling.
     *  - Delegates to PlaybackViewModel — ExoPlayer remains the sole playback authority.
     */
    private void shuffleLibrary() {
        List<Song> current = songAdapter.getCurrentList();
        if (current == null || current.isEmpty()) return;

        // ShuffleEngine: deduplicate + Fisher-Yates + repeat-avoidance
        List<Song> shuffled = ShuffleEngine.shuffleSongs(current, lastShuffleOrder);
        lastShuffleOrder = shuffled;

        // Play the shuffled queue — ExoPlayer receives the randomized order as MediaItems
        // position 0 = first song in the shuffled queue
        playbackViewModel.playSongs(shuffled, 0);
    }

    // ===== Data observation =====

    private void observeData() {
        com.psthetech.swara.ui.theme.MorphismThemeManager.getInstance()
                .getDesignTokens().observe(getViewLifecycleOwner(), this::applyDesignTokens);

        libraryViewModel.getIsLoading().observe(getViewLifecycleOwner(), isLoading -> renderEmptyState());
        libraryViewModel.getSongLoadFailed().observe(getViewLifecycleOwner(), failed -> renderEmptyState());

        favoritesViewModel.getFavoriteSongIds().observe(getViewLifecycleOwner(), ids -> {
            if (ids != null) {
                songAdapter.setFavorites(new HashSet<>(ids));
            }
        });

        playbackViewModel.getCurrentSong().observe(getViewLifecycleOwner(), song -> {
            if (songAdapter != null) {
                songAdapter.setCurrentPlayingSongId(song != null ? song.getId() : -1L);
            }
        });

        libraryViewModel.getSongs().observe(getViewLifecycleOwner(), songs -> {
            renderEmptyState();
            if (dragList == null) songAdapter.submitList(songs);
        });
    }

    private void renderEmptyState() {
        View root = getView();
        if (root == null) return;
        List<Song> songs = libraryViewModel.getAllSongs().getValue();
        boolean hasSongs = songs != null && !songs.isEmpty();
        boolean permission = com.psthetech.swara.util.PermissionHelper.hasAudioPermission(requireContext());
        boolean loading = Boolean.TRUE.equals(libraryViewModel.getIsLoading().getValue());
        boolean failed = Boolean.TRUE.equals(libraryViewModel.getSongLoadFailed().getValue());
        recyclerView.setVisibility(hasSongs && permission ? View.VISIBLE : View.GONE);
        progressBar.setVisibility(!hasSongs && permission && loading ? View.VISIBLE : View.GONE);
        layoutEmpty.setVisibility(!hasSongs && permission && !loading ? View.VISIBLE : View.GONE);
        btnShuffle.setEnabled(hasSongs && permission);
        TextView title = root.findViewById(R.id.tvEmptyTitle);
        TextView subtitle = root.findViewById(R.id.tvEmptySubtitle);
        title.setText(failed ? R.string.library_load_failed : R.string.library_empty_title);
        subtitle.setText(failed ? R.string.library_load_retry_hint : R.string.library_empty_subtitle);
        Button action = root.findViewById(R.id.songs_empty_action);
        if (failed) {
            action.setText(R.string.library_retry);
            action.setOnClickListener(v -> libraryViewModel.loadSongs());
            action.setVisibility(View.VISIBLE);
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            action.setText(R.string.downloads_title);
            action.setOnClickListener(v -> root.findViewById(R.id.btnDownloadFromLink).performClick());
            action.setVisibility(View.VISIBLE);
        } else {
            action.setVisibility(View.GONE);
        }
    }

    private void applyDesignTokens(com.psthetech.swara.ui.theme.DesignTokens tokens) {
        View view = getView();
        if (tokens == null || view == null) return;

        view.setBackground(tokens.createAmbientDrawable());

        TextView tvHeaderTitle = view.findViewById(R.id.tvHeaderTitle);
        if (tvHeaderTitle != null) {
            tvHeaderTitle.setTextColor(tokens.getTextPrimaryColor());
        }

        View headerBar = view.findViewById(R.id.headerBar);
        if (headerBar instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) headerBar;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child instanceof android.widget.TextView) {
                    ((android.widget.TextView) child).setTextColor(tokens.getTextPrimaryColor());
                }
            }
        }

        if (btnSort != null) {
            btnSort.setBackground(tokens.createSurfaceVariantDrawable(requireContext()));
            btnSort.setColorFilter(tokens.getReadableAccentColor());
        }

        ImageView download = view.findViewById(R.id.btnDownloadFromLink);
        download.setBackground(tokens.createSurfaceVariantDrawable(requireContext()));
        download.setColorFilter(tokens.getReadableAccentColor());

        if (btnShuffle != null) {
            btnShuffle.setBackground(tokens.createSurfaceVariantDrawable(requireContext()));
            btnShuffle.setColorFilter(tokens.getReadableAccentColor());
        }

        if (btnViewMode != null) {
            btnViewMode.setBackground(tokens.createSurfaceVariantDrawable(requireContext()));
            btnViewMode.setColorFilter(tokens.getReadableAccentColor());
        }

        if (progressBar != null) {
            progressBar.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(tokens.getReadableAccentColor()));
        }

        TextView tvEmptyTitle = view.findViewById(R.id.tvEmptyTitle);
        if (tvEmptyTitle != null) {
            tvEmptyTitle.setTextColor(tokens.getTextPrimaryColor());
        }

        TextView tvEmptySubtitle = view.findViewById(R.id.tvEmptySubtitle);
        if (tvEmptySubtitle != null) {
            tvEmptySubtitle.setTextColor(tokens.getTextSecondaryColor());
        }

        if (songAdapter != null) {
            songAdapter.notifyDataSetChanged();
        }
    }

    // ===== Drag to reorder =====

    /** Working copy while a row is being dragged; null when no drag is active. */
    @Nullable private List<Song> dragList;
    private boolean dragMoved = false;

    private class DragReorderCallback extends ItemTouchHelper.SimpleCallback {

        DragReorderCallback() {
            super(ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0);
        }

        @Override
        public boolean isLongPressDragEnabled() {
            return !selection.isActive();
        }

        @Override
        public boolean onMove(@NonNull RecyclerView rv,
                              @NonNull RecyclerView.ViewHolder from,
                              @NonNull RecyclerView.ViewHolder to) {
            if (dragList == null) dragList = new ArrayList<>(songAdapter.getCurrentList());
            int fromPos = from.getBindingAdapterPosition();
            int toPos = to.getBindingAdapterPosition();
            if (fromPos < 0 || toPos < 0 || fromPos >= dragList.size() || toPos >= dragList.size()) {
                return false;
            }
            dragList.add(toPos, dragList.remove(fromPos));
            dragMoved = true;
            songAdapter.submitList(new ArrayList<>(dragList));
            return true;
        }

        @Override
        public void onSelectedChanged(@Nullable RecyclerView.ViewHolder holder, int actionState) {
            super.onSelectedChanged(holder, actionState);
            if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && holder != null) {
                dragList = new ArrayList<>(songAdapter.getCurrentList());
                dragMoved = false;
                holder.itemView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                // Lift the row so it reads as picked up.
                holder.itemView.animate().scaleX(1.03f).scaleY(1.03f)
                        .translationZ(12f * getResources().getDisplayMetrics().density)
                        .setDuration(150).start();
            }
        }

        @Override
        public void clearView(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder holder) {
            super.clearView(rv, holder);
            holder.itemView.animate().scaleX(1f).scaleY(1f).translationZ(0f).setDuration(150).start();
            List<Song> finalOrder = dragList;
            boolean moved = dragMoved;
            dragList = null;
            dragMoved = false;
            if (moved && finalOrder != null) {
                // Persist and switch to the Custom order so it survives relaunches.
                libraryViewModel.setCustomOrder(finalOrder);
            }
        }

        @Override
        public void onSwiped(@NonNull RecyclerView.ViewHolder holder, int direction) { }
    }

    // ===== SongAdapter.Listener =====

    @Override
    public void onSongClick(Song song, int position) {
        List<Song> currentList = songAdapter.getCurrentList();
        playbackViewModel.playSongs(currentList, position);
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
        AddToPlaylistDialog.show(requireActivity(), requireView(), song,
                new ViewModelProvider(requireActivity()).get(PlaylistViewModel.class));
    }

    @Override
    public void onRemoveFromPlaylist(Song song) {
        // not applicable
    }

    @Override
    public void onEditArtwork(Song song) {
        if (getActivity() instanceof com.psthetech.swara.ui.MainActivity) {
            ((com.psthetech.swara.ui.MainActivity) getActivity()).promptEditArtwork(song);
        }
    }

    @Override
    public void onEditSongInfo(Song song) {
        if (getActivity() instanceof com.psthetech.swara.ui.MainActivity) {
            ((com.psthetech.swara.ui.MainActivity) getActivity()).promptEditSongInfo(song);
        }
    }

    @Override
    public void onDeleteSong(Song song) {
        if (getActivity() instanceof com.psthetech.swara.ui.MainActivity) {
            ((com.psthetech.swara.ui.MainActivity) getActivity()).promptDeleteSong(song);
        }
    }
}
