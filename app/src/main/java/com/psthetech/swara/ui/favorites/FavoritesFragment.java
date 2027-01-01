package com.psthetech.swara.ui.favorites;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.psthetech.swara.R;
import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.data.repository.ShuffleEngine;
import androidx.navigation.Navigation;
import com.psthetech.swara.ui.selection.SongSelection;
import com.psthetech.swara.ui.adapter.SongAdapter;
import com.psthetech.swara.ui.viewmodel.FavoritesViewModel;
import com.psthetech.swara.ui.viewmodel.PlaybackViewModel;
import com.psthetech.swara.ui.viewmodel.PlaylistViewModel;
import com.psthetech.swara.ui.playlists.AddToPlaylistDialog;

import java.util.HashSet;
import java.util.List;

public class FavoritesFragment extends Fragment implements SongAdapter.Listener {

    private FavoritesViewModel favoritesViewModel;
    private PlaybackViewModel playbackViewModel;

    private RecyclerView recyclerView;
    private View layoutEmpty;
    private View btnPlayAllFavorites;
    private View btnShuffleFavorites;
    private SongAdapter songAdapter;
    private List<Song> lastShuffle;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_favorites, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        favoritesViewModel = new ViewModelProvider(requireActivity()).get(FavoritesViewModel.class);
        playbackViewModel = new ViewModelProvider(requireActivity()).get(PlaybackViewModel.class);

        recyclerView = view.findViewById(R.id.recyclerView);
        layoutEmpty = view.findViewById(R.id.layoutEmpty);
        btnPlayAllFavorites  = view.findViewById(R.id.btnPlayAllFavorites);
        btnShuffleFavorites  = view.findViewById(R.id.btnShuffleFavorites);

        songAdapter = new SongAdapter(this);
        recyclerView.setLayoutManager(new androidx.recyclerview.widget.GridLayoutManager(getContext(), getResources().getInteger(R.integer.span_rows)));
        recyclerView.setAdapter(songAdapter);
        SongSelection selection = new SongSelection(this,
                () -> songAdapter.getCurrentList(), () -> songAdapter.notifyDataSetChanged());
        songAdapter.setSelection(selection, true);

        if (btnPlayAllFavorites != null) {
            btnPlayAllFavorites.setOnClickListener(v -> {
                List<Song> songs = songAdapter.getCurrentList();
                if (songs != null && !songs.isEmpty()) {
                    playbackViewModel.playSongs(songs, 0);
                }
            });
        }

        if (btnShuffleFavorites != null) {
            btnShuffleFavorites.setOnClickListener(v -> {
                List<Song> songs = songAdapter.getCurrentList();
                if (songs != null && !songs.isEmpty()) {
                    lastShuffle = ShuffleEngine.shuffleSongs(songs, lastShuffle);
                    playbackViewModel.playSongs(lastShuffle, 0);
                }
            });
        }

        view.findViewById(R.id.favorites_empty_browse).setOnClickListener(v ->
                Navigation.findNavController(v).navigate(R.id.libraryFragment));

        com.psthetech.swara.ui.theme.MorphismThemeManager.getInstance()
                .getDesignTokens().observe(getViewLifecycleOwner(), tokens -> {
                    if (tokens == null || getView() == null) return;
                    applyDesignTokens(tokens);
                });

        observeData();
    }

    private void applyDesignTokens(com.psthetech.swara.ui.theme.DesignTokens tokens) {
        View v = getView();
        if (v == null || tokens == null) return;
        v.setBackground(tokens.createAmbientDrawable());

        // Header Title
        android.widget.TextView tvFavoritesTitle = v.findViewById(R.id.tvFavoritesTitle);
        if (tvFavoritesTitle != null) {
            tvFavoritesTitle.setTextColor(tokens.getTextPrimaryColor());
        }

        // Empty state
        android.widget.ImageView ivEmptyFavorites = v.findViewById(R.id.ivEmptyFavorites);
        if (ivEmptyFavorites != null) {
            ivEmptyFavorites.setColorFilter(tokens.getTextSecondaryColor());
        }
        android.widget.TextView tvEmptyTitle = v.findViewById(R.id.tvEmptyTitle);
        if (tvEmptyTitle != null) {
            tvEmptyTitle.setTextColor(tokens.getTextPrimaryColor());
        }
        android.widget.TextView tvEmptySubtitle = v.findViewById(R.id.tvEmptySubtitle);
        if (tvEmptySubtitle != null) {
            tvEmptySubtitle.setTextColor(tokens.getTextSecondaryColor());
        }

        // Play-all and Shuffle buttons
        float dp = v.getContext().getResources().getDisplayMetrics().density;
        int cornerRadius = (int) (tokens.getCornerRadiusDp() * dp);

        if (btnPlayAllFavorites instanceof com.google.android.material.button.MaterialButton) {
            com.google.android.material.button.MaterialButton mbPlay =
                    (com.google.android.material.button.MaterialButton) btnPlayAllFavorites;
            mbPlay.setBackgroundTintList(android.content.res.ColorStateList.valueOf(tokens.getAccentColor()));
            mbPlay.setTextColor(tokens.getButtonTextColor());
            mbPlay.setIconTint(android.content.res.ColorStateList.valueOf(tokens.getButtonTextColor()));
            mbPlay.setCornerRadius(cornerRadius);
        }

        if (btnShuffleFavorites instanceof com.google.android.material.button.MaterialButton) {
            com.google.android.material.button.MaterialButton mbShuffle =
                    (com.google.android.material.button.MaterialButton) btnShuffleFavorites;
            mbShuffle.setBackgroundTintList(android.content.res.ColorStateList.valueOf(tokens.getSurfaceVariantColor()));
            mbShuffle.setTextColor(tokens.getTextPrimaryColor());
            mbShuffle.setStrokeColor(android.content.res.ColorStateList.valueOf(tokens.getStrokeColor()));
            mbShuffle.setStrokeWidth((int) (tokens.getStrokeWidthDp() * dp));
            mbShuffle.setIconTint(android.content.res.ColorStateList.valueOf(tokens.getTextPrimaryColor()));
            mbShuffle.setCornerRadius(cornerRadius);
        }

        if (songAdapter != null) songAdapter.notifyDataSetChanged();
    }

    private void observeData() {
        favoritesViewModel.getFavoriteSongs().observe(getViewLifecycleOwner(), songs -> {
            if (songs == null || songs.isEmpty()) {
                if (layoutEmpty != null) layoutEmpty.setVisibility(View.VISIBLE);
                recyclerView.setVisibility(View.GONE);
                if (btnPlayAllFavorites != null) btnPlayAllFavorites.setVisibility(View.GONE);
                if (btnShuffleFavorites != null) btnShuffleFavorites.setVisibility(View.GONE);
            } else {
                if (layoutEmpty != null) layoutEmpty.setVisibility(View.GONE);
                recyclerView.setVisibility(View.VISIBLE);
                if (btnPlayAllFavorites != null) btnPlayAllFavorites.setVisibility(View.VISIBLE);
                if (btnShuffleFavorites != null) btnShuffleFavorites.setVisibility(View.VISIBLE);
                songAdapter.submitList(songs);
            }
        });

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
    }

    @Override
    public void onSongClick(Song song, int position) {
        List<Song> songs = songAdapter.getCurrentList();
        playbackViewModel.playSongs(songs, position);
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
