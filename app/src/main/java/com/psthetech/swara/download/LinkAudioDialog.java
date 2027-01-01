package com.psthetech.swara.download;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.psthetech.swara.R;
import com.psthetech.swara.data.preference.LibraryPreferences;
import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.ui.MainActivity;
import com.psthetech.swara.ui.viewmodel.PlaybackViewModel;

@RequiresApi(Build.VERSION_CODES.Q)
public class LinkAudioDialog extends BottomSheetDialogFragment {
    public static final String TAG = "LinkAudioDialog";
    private long pendingPlayback;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.dialog_link_audio, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        LinkAudioViewModel download = new ViewModelProvider(requireActivity()).get(LinkAudioViewModel.class);
        PlaybackViewModel playback = new ViewModelProvider(requireActivity()).get(PlaybackViewModel.class);
        EditText link = view.findViewById(R.id.link_audio_url);
        CheckBox authorized = view.findViewById(R.id.link_audio_authorized);
        MaterialButton action = view.findViewById(R.id.link_audio_action);
        MaterialButton close = view.findViewById(R.id.link_audio_return);
        View another = view.findViewById(R.id.link_audio_another);
        View edit = view.findViewById(R.id.link_audio_edit);
        View paste = view.findViewById(R.id.link_audio_paste);
        TextView status = view.findViewById(R.id.link_audio_status);
        ProgressBar progress = view.findViewById(R.id.link_audio_progress);
        if (savedInstanceState == null) link.setText(download.lastLink());
        paste.setOnClickListener(button -> {
            ClipboardManager clipboard = requireContext().getSystemService(ClipboardManager.class);
            ClipData contents = clipboard == null ? null : clipboard.getPrimaryClip();
            CharSequence text = contents == null || contents.getItemCount() == 0 ? null : contents.getItemAt(0).getText();
            if (text == null || text.toString().trim().isEmpty()) {
                link.setError(getString(R.string.link_audio_clipboard_empty));
                return;
            }
            link.setText(text.toString().trim());
            link.setSelection(link.length());
            link.setError(null);
            authorized.setChecked(false);
        });
        close.setOnClickListener(button -> dismiss());
        edit.setOnClickListener(button -> {
            LinkAudioViewModel.State current = download.state().getValue();
            if (current == null || current.song == null || !(getActivity() instanceof MainActivity)) return;
            MainActivity activity = (MainActivity) getActivity();
            dismiss();
            activity.promptEditSongInfo(current.song);
        });
        another.setOnClickListener(button -> {
            pendingPlayback = 0;
            link.setText(null);
            authorized.setChecked(false);
            download.reset();
        });

        Runnable checkPlayback = () -> {
            Song current = playback.getCurrentSong().getValue();
            if (pendingPlayback != 0 && current != null && current.getId() == pendingPlayback
                    && Boolean.TRUE.equals(playback.getIsPlaying().getValue())) {
                pendingPlayback = 0;
                dismiss();
            }
        };
        playback.getCurrentSong().observe(getViewLifecycleOwner(), ignored -> checkPlayback.run());
        playback.getIsPlaying().observe(getViewLifecycleOwner(), ignored -> checkPlayback.run());

        authorized.setOnCheckedChangeListener((button, checked) -> {
            if (link.isEnabled()) action.setEnabled(checked);
        });
        download.state().observe(getViewLifecycleOwner(), state -> {
            boolean saved = state.stage == LinkAudioViewModel.Stage.SAVED;
            boolean interrupted = state.stage == LinkAudioViewModel.Stage.INTERRUPTED;
            boolean busy = state.busy();
            if (link.length() == 0 && !download.lastLink().isEmpty()) link.setText(download.lastLink());
            link.setEnabled(!busy && !saved);
            paste.setVisibility(busy || saved ? View.GONE : View.VISIBLE);
            authorized.setEnabled(!busy && !saved);
            progress.setVisibility(busy ? View.VISIBLE : View.GONE);
            progress.setIndeterminate(state.percent < 0 || state.percent >= 100);
            if (!progress.isIndeterminate()) progress.setProgress(state.percent);
            status.setVisibility(state.stage == LinkAudioViewModel.Stage.READY ? View.GONE : View.VISIBLE);
            int label = busy ? android.R.string.cancel : R.string.link_audio_download;
            if (saved) label = R.string.link_audio_play;
            if (state.stage == LinkAudioViewModel.Stage.FAILED || interrupted) label = R.string.link_audio_retry;
            if (state.stage == LinkAudioViewModel.Stage.RESTORING) label = R.string.link_audio_restoring;
            if (state.stage == LinkAudioViewModel.Stage.FINISHING) label = R.string.link_audio_finishing;
            if (state.stage == LinkAudioViewModel.Stage.CANCELLING) label = R.string.link_audio_cancelling;
            action.setText(label);
            boolean canCancel = state.stage == LinkAudioViewModel.Stage.DOWNLOADING
                    || state.stage == LinkAudioViewModel.Stage.SAVING;
            action.setEnabled(saved || (busy ? canCancel : authorized.isChecked()));
            close.setVisibility(busy || saved ? View.VISIBLE : View.GONE);
            close.setText(busy ? R.string.link_audio_hide : R.string.link_audio_songs);
            another.setVisibility(saved || interrupted ? View.VISIBLE : View.GONE);
            ((MaterialButton) another).setText(interrupted ? R.string.link_audio_discard : R.string.link_audio_another);
            edit.setVisibility(saved ? View.VISIBLE : View.GONE);
            switch (state.stage) {
                case RESTORING:
                    status.setText(R.string.link_audio_restoring);
                    break;
                case INTERRUPTED:
                    status.setText(R.string.link_audio_interrupted);
                    break;
                case DOWNLOADING:
                    status.setText(state.percent >= 100 ? R.string.link_audio_converting : R.string.link_audio_fetching);
                    break;
                case SAVING:
                    status.setText(R.string.link_audio_saving);
                    break;
                case FINISHING:
                    status.setText(R.string.link_audio_finishing);
                    break;
                case CANCELLING:
                    status.setText(R.string.link_audio_cancelling);
                    break;
                case CANCELLED:
                    status.setText(R.string.link_audio_cancelled);
                    break;
                case FAILED:
                    status.setText(errorMessage(state.failure));
                    break;
                case SAVED:
                    int message = state.song.getDuration() < LibraryPreferences.minDurationMs(requireContext())
                            ? R.string.link_audio_saved_short : R.string.link_audio_saved;
                    status.setText(getString(message, state.song.getTitle()));
                    break;
                default:
                    break;
            }
        });

        action.setOnClickListener(button -> {
            LinkAudioViewModel.State state = download.state().getValue();
            if (state == null) return;
            if (state.song != null) {
                pendingPlayback = state.song.getId();
                action.setEnabled(false);
                status.setText(R.string.link_audio_starting_playback);
                if (!playback.tryPlaySong(state.song)) {
                    pendingPlayback = 0;
                    action.setEnabled(true);
                    status.setText(R.string.link_audio_playback_unavailable);
                    return;
                }
                checkPlayback.run();
                long expected = state.song.getId();
                view.postDelayed(() -> {
                    if (getView() != view || pendingPlayback != expected) return;
                    pendingPlayback = 0;
                    action.setEnabled(true);
                    status.setText(R.string.link_audio_playback_unavailable);
                }, 8_000);
            } else if (state.busy()) {
                download.cancel();
            } else if (authorized.isChecked()) {
                try {
                    download.start(YouTubeVideoLink.canonicalize(link.getText().toString()));
                    var insets = ViewCompat.getWindowInsetsController(view);
                    if (insets != null) insets.hide(WindowInsetsCompat.Type.ime());
                } catch (IllegalArgumentException e) {
                    link.setError(getString(R.string.link_audio_invalid));
                }
            }
        });
    }

    static int errorMessage(@Nullable LinkAudioDownload.Failure failure) {
        if (failure == null) return R.string.link_audio_failed;
        switch (failure) {
            case ENGINE: return R.string.link_audio_failed_engine;
            case LIMIT: return R.string.link_audio_failed_limit;
            case NETWORK: return R.string.link_audio_failed_network;
            case UNAVAILABLE: return R.string.link_audio_failed_unavailable;
            case CONVERSION: return R.string.link_audio_failed_conversion;
            case STORAGE: return R.string.link_audio_failed_storage;
            default: return R.string.link_audio_failed;
        }
    }
}
