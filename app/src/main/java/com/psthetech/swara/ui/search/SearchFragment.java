package com.psthetech.swara.ui.search;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.Navigation;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.textfield.TextInputEditText;
import com.psthetech.swara.R;
import com.psthetech.swara.data.db.entity.Playlist;
import com.psthetech.swara.domain.model.Album;
import com.psthetech.swara.domain.model.Artist;
import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.ui.adapter.SearchResultsAdapter;
import com.psthetech.swara.ui.playlists.AddToPlaylistDialog;
import com.psthetech.swara.ui.viewmodel.PlaylistViewModel;
import com.psthetech.swara.ui.viewmodel.SearchViewModel;

public class SearchFragment extends Fragment implements SearchResultsAdapter.Listener {

    private SearchViewModel searchViewModel;
    private PlaylistViewModel playlistViewModel;
    private com.psthetech.swara.ui.viewmodel.PlaybackViewModel playbackViewModel;
    private com.psthetech.swara.ui.viewmodel.FavoritesViewModel favoritesViewModel;

    private TextInputEditText etSearch;
    private RecyclerView recyclerView;
    private View layoutPrompt;
    private TextView tvNoResults;
    private ProgressBar progressBar;
    private View searchFailure;
    private TextView searchFailureMessage;

    private SearchResultsAdapter searchAdapter;

    private com.psthetech.swara.ui.viewmodel.LibraryViewModel libraryViewModel;
    @Nullable private java.util.List<Song> librarySongs;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_search, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        searchViewModel   = new ViewModelProvider(this).get(SearchViewModel.class);
        playlistViewModel = new ViewModelProvider(requireActivity()).get(PlaylistViewModel.class);
        playbackViewModel = new ViewModelProvider(requireActivity())
                .get(com.psthetech.swara.ui.viewmodel.PlaybackViewModel.class);
        favoritesViewModel = new ViewModelProvider(requireActivity())
                .get(com.psthetech.swara.ui.viewmodel.FavoritesViewModel.class);

        com.google.android.material.textfield.TextInputLayout tilSearch = view.findViewById(R.id.tilSearch);
        etSearch     = view.findViewById(R.id.etSearch);
        recyclerView = view.findViewById(R.id.recyclerView);
        layoutPrompt = view.findViewById(R.id.layoutPrompt);
        tvNoResults  = view.findViewById(R.id.tvNoResults);
        progressBar  = view.findViewById(R.id.progressBar);
        searchFailure = view.findViewById(R.id.search_failure);
        searchFailureMessage = view.findViewById(R.id.search_failure_message);
        view.findViewById(R.id.search_retry).setOnClickListener(v ->
                searchViewModel.searchNow(etSearch.getText().toString()));
        ImageButton mic = view.findViewById(R.id.search_voice);

        searchAdapter = new SearchResultsAdapter(this);
        searchAdapter.setPlaylistArtworkStore(playlistViewModel.getPlaylistArtworkStore());
        recyclerView.setLayoutManager(new LinearLayoutManager(getContext()));
        recyclerView.setAdapter(searchAdapter);
        com.psthetech.swara.ui.selection.SongSelection selection =
                new com.psthetech.swara.ui.selection.SongSelection(this,
                        searchAdapter::songs, searchAdapter::notifyDataSetChanged);
        searchAdapter.setSelection(selection);

        // Keep the user-ordered library list warm for building the search queue
        libraryViewModel = new ViewModelProvider(requireActivity())
                .get(com.psthetech.swara.ui.viewmodel.LibraryViewModel.class);
        libraryViewModel.getSongs().observe(getViewLifecycleOwner(), songs -> librarySongs = songs);

        favoritesViewModel.getFavoriteSongIds().observe(getViewLifecycleOwner(), ids ->
                searchAdapter.setFavorites(ids != null ? new java.util.HashSet<>(ids) : null));

        // --- Observe current playing song for glow highlight ---
        playbackViewModel.getCurrentSong().observe(getViewLifecycleOwner(), song -> {
            long currentId = (song != null) ? song.getId() : -1L;
            searchAdapter.setCurrentPlayingSongId(currentId);
        });

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void afterTextChanged(Editable s) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                selection.finish();
                searchViewModel.search(s.toString());
            }
        });
        etSearch.setOnEditorActionListener((input, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            searchViewModel.searchNow(input.getText().toString());
            WindowInsetsControllerCompat insets = ViewCompat.getWindowInsetsController(input);
            if (insets != null) insets.hide(WindowInsetsCompat.Type.ime());
            return true;
        });

        com.psthetech.swara.ui.voice.VoiceUiCoordinator voice =
                com.psthetech.swara.ui.voice.VoiceUiCoordinator.from(this);
        if (voice != null) {
            mic.setOnClickListener(v -> voice.onMicTapped());
            mic.setOnLongClickListener(v -> voice.onMicLongPressed());
            voice.micVisible().observe(getViewLifecycleOwner(), visible ->
                    mic.setVisibility(Boolean.TRUE.equals(visible) ? View.VISIBLE : View.GONE));
        }

        com.psthetech.swara.ui.theme.MorphismThemeManager.getInstance()
                .getDesignTokens().observe(getViewLifecycleOwner(), tokens -> {
                    if (tokens == null || getView() == null) return;
                    view.setBackgroundColor(tokens.getBackgroundColor());
                    com.psthetech.swara.ui.theme.MorphismThemeManager.getInstance()
                            .applyToSearchInput(tilSearch, etSearch, tokens);
                    mic.setColorFilter(tokens.getIconPrimaryColor());
                    searchFailureMessage.setTextColor(tokens.getTextSecondaryColor());

                    if (layoutPrompt != null) {
                        TextView promptTitle = layoutPrompt.findViewById(R.id.tvPromptTitle);
                        TextView promptSub = layoutPrompt.findViewById(R.id.tvPromptSubtitle);
                        android.widget.ImageView promptIcon = layoutPrompt.findViewById(R.id.ivPromptIcon);
                        if (promptTitle != null) promptTitle.setTextColor(tokens.getTextPrimaryColor());
                        if (promptSub != null) promptSub.setTextColor(tokens.getTextSecondaryColor());
                        if (promptIcon != null) promptIcon.setColorFilter(tokens.getTextTertiaryColor());
                    }
                    if (tvNoResults != null) tvNoResults.setTextColor(tokens.getTextSecondaryColor());
                    progressBar.setIndeterminateTintList(
                            android.content.res.ColorStateList.valueOf(tokens.getReadableAccentColor()));
                    searchAdapter.notifyDataSetChanged();
                });

        searchViewModel.getState().observe(getViewLifecycleOwner(), this::render);
    }

    private void render(SearchViewModel.State state) {
        boolean hasResults = !state.results.isEmpty();
        boolean empty = !state.query.isEmpty() && !state.loading && !state.failed && !hasResults;
        layoutPrompt.setVisibility(state.query.isEmpty() ? View.VISIBLE : View.GONE);
        progressBar.setVisibility(state.loading ? View.VISIBLE : View.GONE);
        searchFailure.setVisibility(state.failed ? View.VISIBLE : View.GONE);
        searchFailureMessage.setText(hasResults ? R.string.library_search_partial : R.string.library_search_failed);
        tvNoResults.setVisibility(empty ? View.VISIBLE : View.GONE);
        if (empty) tvNoResults.setText(getString(R.string.search_no_results, state.query));
        recyclerView.setVisibility(hasResults ? View.VISIBLE : View.GONE);
        searchAdapter.submitResults(state.results);
    }

    // ===== SearchResultsAdapter.Listener =====

    @Override
    public void onSongClick(Song song) {
        // Queue the whole library in the user's Songs order, starting at the tapped
        // song, so playback continues to the next tracks instead of stopping.
        java.util.List<Song> library = librarySongs;
        if ((library == null || library.isEmpty()) && libraryViewModel != null) {
            library = libraryViewModel.getAllSongs().getValue();
        }
        SearchQueueBuilder.Queue queue = SearchQueueBuilder.build(library, song);
        playbackViewModel.playSongs(queue.songs, queue.startIndex);
    }

    @Override
    public void onAlbumClick(Album album) {
        Bundle args = new Bundle();
        args.putLong("albumId", album.getId());
        args.putString("albumTitle", album.getTitle());
        Navigation.findNavController(requireView())
                .navigate(R.id.action_search_to_albumDetail, args);
    }

    @Override
    public void onArtistClick(Artist artist) {
        Bundle args = new Bundle();
        args.putString("artistName", artist.getName());
        args.putString("canonicalKey", artist.getCanonicalKey());
        Navigation.findNavController(requireView())
                .navigate(R.id.action_search_to_artistDetail, args);
    }

    @Override
    public void onPlaylistClick(Playlist playlist) {
        Bundle args = new Bundle();
        args.putLong("playlistId", playlist.id);
        args.putString("playlistName", playlist.name);
        Navigation.findNavController(requireView())
                .navigate(R.id.action_search_to_playlistDetail, args);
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
    public void onFavoriteToggle(Song song, boolean currentlyFavorite) {
        favoritesViewModel.toggleFavorite(song);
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
