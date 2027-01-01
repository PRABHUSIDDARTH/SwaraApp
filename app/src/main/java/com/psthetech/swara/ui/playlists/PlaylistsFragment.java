package com.psthetech.swara.ui.playlists;

import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.PopupMenu;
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
import com.psthetech.swara.data.db.entity.PlaylistSong;
import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.ui.adapter.PlaylistAdapter;
import com.psthetech.swara.ui.theme.DesignTokens;
import com.psthetech.swara.ui.theme.MorphismThemeManager;
import com.psthetech.swara.ui.theme.ThemedDialogHelper;
import com.psthetech.swara.ui.viewmodel.PlaybackViewModel;
import com.psthetech.swara.ui.viewmodel.PlaylistViewModel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class PlaylistsFragment extends Fragment implements PlaylistAdapter.OnPlaylistClickListener {

    private PlaylistViewModel playlistViewModel;
    private PlaybackViewModel playbackViewModel;
    private RecyclerView recyclerView;
    private View layoutEmpty;
    private ImageView btnNewPlaylist;
    private PlaylistAdapter playlistAdapter;

    // Snapshot of current playlists (needed for menu operations)
    private List<Playlist> currentPlaylists = new ArrayList<>();

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_playlists, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        playlistViewModel = new ViewModelProvider(requireActivity()).get(PlaylistViewModel.class);
        playbackViewModel = new ViewModelProvider(requireActivity()).get(PlaybackViewModel.class);

        recyclerView   = view.findViewById(R.id.recyclerView);
        layoutEmpty    = view.findViewById(R.id.layoutEmpty);
        btnNewPlaylist = view.findViewById(R.id.btnNewPlaylist);

        playlistAdapter = new PlaylistAdapter(this);
        playlistAdapter.setArtworkStore(playlistViewModel.getPlaylistArtworkStore());
        recyclerView.setLayoutManager(new LinearLayoutManager(getContext()));
        recyclerView.setAdapter(playlistAdapter);

        if (btnNewPlaylist != null) {
            btnNewPlaylist.setOnClickListener(v -> showCreatePlaylistDialog());
        }
        ImageView importButton = view.findViewById(R.id.btnImportPlaylist);
        View.OnClickListener openImport = v ->
                Navigation.findNavController(v).navigate(R.id.action_playlists_to_import);
        importButton.setOnClickListener(openImport);
        view.findViewById(R.id.playlist_empty_create).setOnClickListener(v -> showCreatePlaylistDialog());
        view.findViewById(R.id.playlist_empty_import).setOnClickListener(openImport);

        // Observe design tokens for live theme updates
        com.psthetech.swara.ui.theme.MorphismThemeManager.getInstance()
                .getDesignTokens().observe(getViewLifecycleOwner(), tokens -> {
                    if (tokens == null || getView() == null) return;
                    getView().setBackground(tokens.createAmbientDrawable());
                    TextView title = view.findViewById(R.id.tvPlaylistsTitle);
                    title.setTextColor(tokens.getTextPrimaryColor());
                    TextView emptyTitle = view.findViewById(R.id.tvEmptyTitle);
                    emptyTitle.setTextColor(tokens.getTextPrimaryColor());
                    TextView emptySubtitle = view.findViewById(R.id.tvEmptySubtitle);
                    emptySubtitle.setTextColor(tokens.getTextSecondaryColor());
                    ImageView emptyIcon = view.findViewById(R.id.ivEmptyIcon);
                    emptyIcon.setColorFilter(tokens.getTextSecondaryColor());
                    importButton.setColorFilter(tokens.getIconSecondaryColor());
                    if (btnNewPlaylist != null) {
                        GradientDrawable background = new GradientDrawable();
                        background.setColor(tokens.getAccentColor());
                        float density = getResources().getDisplayMetrics().density;
                        background.setCornerRadius(tokens.getCornerRadiusDp() * density);
                        btnNewPlaylist.setBackground(background);
                        btnNewPlaylist.setColorFilter(tokens.getButtonTextColor());
                    }
                    if (playlistAdapter != null) playlistAdapter.notifyDataSetChanged();
                });

        observeData();
    }

    private boolean pendingNewPlaylistAnimation = false;

    private void observeData() {
        playlistViewModel.getAllPlaylists().observe(getViewLifecycleOwner(), playlists -> {
            currentPlaylists = playlists != null ? playlists : new ArrayList<>();
            if (currentPlaylists.isEmpty()) {
                if (layoutEmpty != null) layoutEmpty.setVisibility(View.VISIBLE);
                recyclerView.setVisibility(View.GONE);
            } else {
                if (layoutEmpty != null) layoutEmpty.setVisibility(View.GONE);
                recyclerView.setVisibility(View.VISIBLE);
                playlistAdapter.submitList(currentPlaylists, () -> {
                    if (pendingNewPlaylistAnimation) {
                        pendingNewPlaylistAnimation = false;
                        recyclerView.scrollToPosition(0);
                        recyclerView.postDelayed(() -> {
                            RecyclerView.ViewHolder vh = recyclerView.findViewHolderForAdapterPosition(0);
                            if (vh != null) {
                                DesignTokens tokens = MorphismThemeManager.getInstance().getCurrentTokens();
                                ThemedDialogHelper.animateNewItemAppearance(vh.itemView, tokens);
                            }
                        }, 50);
                    }
                });
            }
        });

        // Load song counts for all playlists reactively
        playlistViewModel.getSongCountsMapLive().observe(getViewLifecycleOwner(), counts -> {
            if (playlistAdapter != null && counts != null) {
                playlistAdapter.setSongCounts(counts);
            }
        });
    }

    private void showCreatePlaylistDialog() {
        com.psthetech.swara.ui.theme.ThemedDialogHelper.showCreatePlaylistDialog(requireContext(), name -> {
            pendingNewPlaylistAnimation = true;
            playlistViewModel.createPlaylist(name);
        });
    }

    @Override
    public void onPlaylistClick(Playlist playlist) {
        Bundle bundle = new Bundle();
        bundle.putLong("playlistId", playlist.id);
        bundle.putString("playlistName", playlist.name);
        Navigation.findNavController(requireView())
                .navigate(R.id.action_playlists_to_detail, bundle);
    }

    @Override
    public void onPlaylistMenuClick(View anchorView, Playlist playlist) {
        PopupMenu popup = new PopupMenu(requireContext(), anchorView);
        popup.getMenu().add(0, 1, 0, R.string.play);
        popup.getMenu().add(0, 2, 1, R.string.rename);
        popup.getMenu().add(0, 3, 2, R.string.delete);

        popup.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1: playPlaylist(playlist); return true;
                case 2: showRenameDialog(playlist); return true;
                case 3: confirmDelete(playlist); return true;
            }
            return false;
        });
        popup.show();
    }

    private void playPlaylist(Playlist playlist) {
        // Load songs on background, then play
        com.psthetech.swara.SwaraApplication.getInstance().getDbExecutor().execute(() -> {
            List<PlaylistSong> psongs = playlistViewModel.getAllPlaylists().getValue() != null
                    ? new ArrayList<>() : new ArrayList<>();
            // Fetch directly via repository (blocking OK on bg thread)
            List<PlaylistSong> entries =
                    new com.psthetech.swara.data.repository.PlaylistRepository(
                            com.psthetech.swara.data.db.AppDatabase.getInstance(
                                    requireContext().getApplicationContext()))
                            .getPlaylistSongsBlocking(playlist.id);

            List<Song> songs = new ArrayList<>();
            for (PlaylistSong ps : entries) {
                Song canonical = com.psthetech.swara.data.repository.MusicRepository.getCanonicalSong(ps.songId);
                long dur = ps.duration > 0 ? ps.duration : (canonical != null ? canonical.getDuration() : 0);
                long albumId = ps.albumId != 0 ? ps.albumId : (canonical != null ? canonical.getAlbumId() : 0);
                songs.add(new Song(ps.songId, ps.title, ps.artist, ps.album,
                        albumId, dur, ps.position, canonical != null ? canonical.getYear() : 0, 0));
            }

            if (!songs.isEmpty()) {
                requireActivity().runOnUiThread(() ->
                        playbackViewModel.playSongs(songs, 0));
            }
        });
    }

    private void showRenameDialog(Playlist playlist) {
        com.psthetech.swara.ui.theme.ThemedDialogHelper.showRenamePlaylistDialog(
                requireContext(),
                playlist.name,
                newName -> playlistViewModel.renamePlaylist(playlist.id, newName));
    }

    private void confirmDelete(Playlist playlist) {
        com.psthetech.swara.ui.theme.ThemedDialogHelper.showConfirmationDialog(
                requireContext(),
                getString(R.string.confirm_delete_playlist),
                playlist.name,
                getString(R.string.delete),
                () -> playlistViewModel.deletePlaylist(playlist));
    }
}
