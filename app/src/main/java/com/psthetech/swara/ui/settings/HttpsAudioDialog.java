package com.psthetech.swara.ui.settings;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.psthetech.swara.R;
import com.psthetech.swara.service.HttpsAudioUrl;
import com.psthetech.swara.ui.theme.MorphismThemeManager;
import com.psthetech.swara.ui.viewmodel.PlaybackViewModel;

import java.net.URI;

public class HttpsAudioDialog extends BottomSheetDialogFragment {
    static final String TAG = "HttpsAudioDialog";

    @Override
    public void onStart() {
        super.onStart();
        SettingsControls.tintSheet(requireDialog());
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.dialog_https_audio, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        PlaybackViewModel playback = new ViewModelProvider(requireActivity()).get(PlaybackViewModel.class);
        EditText link = view.findViewById(R.id.https_audio_url);
        EditText title = view.findViewById(R.id.https_audio_title);
        MaterialButton play = view.findViewById(R.id.https_audio_play);
        MorphismThemeManager.getInstance().getDesignTokens().observe(getViewLifecycleOwner(), tokens -> {
            if (tokens == null) return;
            SettingsControls.tintInput(link, tokens);
            SettingsControls.tintInput(title, tokens);
            SettingsControls.tintButton(play, tokens, true);
        });
        play.setOnClickListener(button -> {
            URI address;
            try {
                address = HttpsAudioUrl.parse(link.getText().toString());
            } catch (HttpsAudioUrl.InvalidUrl e) {
                link.setError(getString(errorText(e.problem)));
                return;
            }
            play.setEnabled(false);
            playback.playHttpsAudio(address, title.getText().toString(), accepted -> {
                if (getView() != view) return;
                if (accepted) {
                    link.setText(null);
                    dismiss();
                } else {
                    link.setError(getString(R.string.https_audio_service_unavailable));
                    play.setEnabled(true);
                }
            });
        });
    }

    private static int errorText(HttpsAudioUrl.Problem problem) {
        switch (problem) {
            case HTTPS_REQUIRED:
                return R.string.https_audio_https_required;
            case USER_INFO:
                return R.string.https_audio_user_info;
            case FRAGMENT:
                return R.string.https_audio_fragment;
            default:
                return R.string.https_audio_invalid;
        }
    }
}
