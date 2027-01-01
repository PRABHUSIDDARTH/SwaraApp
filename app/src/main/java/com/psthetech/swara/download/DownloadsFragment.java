package com.psthetech.swara.download;

import android.database.ContentObserver;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.appcompat.widget.PopupMenu;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.Navigation;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.snackbar.Snackbar;
import com.psthetech.swara.R;
import com.psthetech.swara.data.repository.MusicRepository;
import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.ui.MainActivity;
import com.psthetech.swara.ui.viewmodel.PlaybackViewModel;

import java.util.List;

@RequiresApi(Build.VERSION_CODES.Q)
public class DownloadsFragment extends Fragment {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable refresh = this::reload;
    private final ContentObserver mediaChanges = new ContentObserver(main) {
        @Override public void onChange(boolean selfChange) { scheduleReload(); }
    };
    private LinkAudioViewModel download;
    private PlaybackViewModel playback;
    private MusicRepository repository;
    private DownloadAdapter adapter;
    private int generation;

    public DownloadsFragment() { super(R.layout.fragment_downloads); }

    @Override public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        download = new ViewModelProvider(requireActivity()).get(LinkAudioViewModel.class);
        playback = new ViewModelProvider(requireActivity()).get(PlaybackViewModel.class);
        repository = new MusicRepository(requireContext());
        adapter = new DownloadAdapter();
        RecyclerView list = view.findViewById(R.id.downloads_list);
        list.setLayoutManager(new LinearLayoutManager(requireContext()));
        list.setAdapter(adapter);
        view.findViewById(R.id.downloads_back).setOnClickListener(v -> Navigation.findNavController(view).navigateUp());
        view.findViewById(R.id.downloads_new).setOnClickListener(v -> {
            if (download.state().getValue().stage == LinkAudioViewModel.Stage.SAVED) download.reset();
            openTransfer();
        });
        view.findViewById(R.id.downloads_transfer_action).setOnClickListener(v -> openTransfer());
        view.findViewById(R.id.downloads_retry_list).setOnClickListener(v -> reload());
        download.state().observe(getViewLifecycleOwner(), state -> {
            renderTransfer(view, state);
            if (state.stage == LinkAudioViewModel.Stage.SAVED) scheduleReload();
        });
    }

    @Override public void onStart() {
        super.onStart();
        requireContext().getContentResolver().registerContentObserver(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, mediaChanges);
        reload();
    }

    @Override public void onStop() {
        requireContext().getContentResolver().unregisterContentObserver(mediaChanges);
        main.removeCallbacks(refresh);
        generation++;
        super.onStop();
    }

    @Override public void onDestroyView() {
        RecyclerView list = requireView().findViewById(R.id.downloads_list);
        list.setAdapter(null);
        adapter = null;
        super.onDestroyView();
    }

    private void openTransfer() {
        var manager = getChildFragmentManager();
        if (!manager.isStateSaved() && manager.findFragmentByTag(LinkAudioDialog.TAG) == null) {
            new LinkAudioDialog().showNow(manager, LinkAudioDialog.TAG);
        }
    }

    private void scheduleReload() {
        main.removeCallbacks(refresh);
        main.postDelayed(refresh, 150);
    }

    private void reload() {
        View view = getView();
        if (view == null || adapter == null) return;
        int request = ++generation;
        View retry = view.findViewById(R.id.downloads_retry_list);
        View loading = view.findViewById(R.id.downloads_loading);
        TextView empty = view.findViewById(R.id.downloads_empty);
        retry.setVisibility(View.GONE);
        empty.setVisibility(View.GONE);
        loading.setVisibility(adapter.getItemCount() == 0 ? View.VISIBLE : View.GONE);
        repository.loadLinkDownloads(new MusicRepository.Callback<List<Song>>() {
            @Override public void onResult(List<Song> items) {
                if (request != generation || getView() != view) return;
                adapter.submitList(items);
                loading.setVisibility(View.GONE);
                empty.setText(R.string.downloads_empty);
                empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
            }

            @Override public void onError(String message) {
                if (request != generation || getView() != view) return;
                loading.setVisibility(View.GONE);
                empty.setText(R.string.downloads_load_failed);
                empty.setVisibility(View.VISIBLE);
                retry.setVisibility(View.VISIBLE);
            }
        });
    }

    private void renderTransfer(View view, LinkAudioViewModel.State state) {
        View panel = view.findViewById(R.id.downloads_transfer);
        TextView label = view.findViewById(R.id.downloads_transfer_status);
        ProgressBar progress = view.findViewById(R.id.downloads_transfer_progress);
        Button action = view.findViewById(R.id.downloads_transfer_action);
        boolean needsRetry = state.stage == LinkAudioViewModel.Stage.FAILED || state.stage == LinkAudioViewModel.Stage.INTERRUPTED;
        boolean busy = state.busy();
        view.findViewById(R.id.downloads_new).setVisibility(busy || needsRetry ? View.GONE : View.VISIBLE);
        panel.setVisibility(busy || needsRetry ? View.VISIBLE : View.GONE);
        if (!busy && !needsRetry) return;
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        progress.setIndeterminate(state.percent < 0 || state.percent >= 100);
        if (!progress.isIndeterminate()) progress.setProgress(state.percent);
        action.setVisibility(state.stage == LinkAudioViewModel.Stage.RESTORING ? View.GONE : View.VISIBLE);
        action.setText(needsRetry ? R.string.downloads_retry_details : R.string.downloads_view_progress);
        int message;
        switch (state.stage) {
            case RESTORING: message = R.string.link_audio_restoring; break;
            case DOWNLOADING:
                message = state.percent >= 100 ? R.string.link_audio_converting : R.string.link_audio_fetching;
                break;
            case SAVING: message = R.string.link_audio_saving; break;
            case FINISHING: message = R.string.link_audio_finishing; break;
            case CANCELLING: message = R.string.link_audio_cancelling; break;
            case INTERRUPTED: message = R.string.link_audio_interrupted; break;
            default: message = LinkAudioDialog.errorMessage(state.failure); break;
        }
        String description = getString(message);
        if (!description.contentEquals(label.getText())) label.setText(description);
    }

    private void play(Song song) {
        if (!playback.tryPlaySong(song)) {
            Snackbar.make(requireView(), R.string.link_audio_playback_unavailable, Snackbar.LENGTH_LONG).show();
        }
    }

    private final class DownloadAdapter extends ListAdapter<Song, DownloadRow> {
        DownloadAdapter() {
            super(new DiffUtil.ItemCallback<Song>() {
                @Override public boolean areItemsTheSame(@NonNull Song old, @NonNull Song current) {
                    return old.getId() == current.getId();
                }

                @Override public boolean areContentsTheSame(@NonNull Song old, @NonNull Song current) {
                    return old.getTitle().equals(current.getTitle()) && old.getArtist().equals(current.getArtist())
                            && old.getDuration() == current.getDuration();
                }
            });
        }

        @NonNull @Override public DownloadRow onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            return new DownloadRow(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_link_download, parent, false));
        }

        @Override public void onBindViewHolder(@NonNull DownloadRow holder, int position) {
            Song song = getItem(position);
            holder.title.setText(song.getTitle());
            holder.detail.setText(getString(R.string.downloads_song_details, song.getArtist(), song.getFormattedDuration()));
            holder.play.setOnClickListener(v -> play(song));
            holder.play.setContentDescription(getString(R.string.downloads_play_track, song.getTitle()));
            holder.more.setContentDescription(getString(R.string.downloads_track_action, song.getTitle()));
            holder.more.setOnClickListener(anchor -> {
                PopupMenu options = new PopupMenu(anchor.getContext(), anchor);
                options.getMenu().add(R.string.edit_song_info).setOnMenuItemClickListener(item -> {
                    if (getActivity() instanceof MainActivity) ((MainActivity) getActivity()).promptEditSongInfo(song);
                    return true;
                });
                options.show();
            });
        }
    }

    private static final class DownloadRow extends RecyclerView.ViewHolder {
        final TextView title;
        final TextView detail;
        final View play;
        final View more;

        DownloadRow(View row) {
            super(row);
            title = row.findViewById(R.id.download_row_title);
            detail = row.findViewById(R.id.download_row_details);
            play = row.findViewById(R.id.download_row_play);
            more = row.findViewById(R.id.download_row_more);
        }
    }
}
