package com.psthetech.swara.ui.nowplaying;

import android.content.Context;
import android.content.Intent;
import android.media.MediaRouter2;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.psthetech.swara.R;
import com.psthetech.swara.ui.adapter.AudioOutputAdapter;
import com.psthetech.swara.ui.sharing.LanSharingDialog;
import com.psthetech.swara.ui.viewmodel.PlaybackViewModel;
import com.psthetech.swara.util.AudioOutputManager;

public class AudioOutputBottomSheet extends BottomSheetDialogFragment {
    public static final String TAG = "AudioOutputBottomSheet";

    public static AudioOutputBottomSheet newInstance() {
        return new AudioOutputBottomSheet();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle state) {
        return inflater.inflate(R.layout.dialog_audio_output, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        super.onViewCreated(view, state);
        AudioOutputManager outputs = AudioOutputManager.getInstance(requireContext());
        RecyclerView connected = view.findViewById(R.id.rvAudioOutputs);
        TextView status = view.findViewById(R.id.audio_output_status);
        TextView empty = view.findViewById(R.id.audio_output_empty);
        AudioOutputAdapter adapter = new AudioOutputAdapter();
        connected.setLayoutManager(new LinearLayoutManager(requireContext()));
        connected.setAdapter(adapter);
        connected.setNestedScrollingEnabled(false);
        outputs.getAvailableOutputs().observe(getViewLifecycleOwner(), devices -> {
            adapter.setDevices(devices);
            empty.setVisibility(devices.isEmpty() ? View.VISIBLE : View.GONE);
        });

        view.findViewById(R.id.btnCloseOutputSheet).setOnClickListener(button -> dismiss());
        view.findViewById(R.id.btnOpenMediaOutput).setOnClickListener(button -> {
            if (openMediaOutputPanel(requireContext())) {
                status.setVisibility(View.GONE);
            } else {
                status.setText(R.string.audio_output_picker_unavailable);
                status.setVisibility(View.VISIBLE);
            }
        });

        PlaybackViewModel playback = new ViewModelProvider(requireActivity()).get(PlaybackViewModel.class);
        View pairedOutput = view.findViewById(R.id.btnPairedPcOutput);
        playback.getCurrentSong().observe(getViewLifecycleOwner(), song -> pairedOutput.setVisibility(
                LanSharingDialog.canPlayOnPc(playback) ? View.VISIBLE : View.GONE));
        pairedOutput.setOnClickListener(button -> {
            pairedOutput.setEnabled(false);
            Context context = requireContext().getApplicationContext();
            LanSharingDialog.playOnPc(playback, success -> {
                if (getView() != view) return;
                pairedOutput.setEnabled(true);
                Toast.makeText(context, success ? R.string.lan_output_started : R.string.lan_output_failed,
                        Toast.LENGTH_SHORT).show();
                if (success) dismiss();
            });
        });
        PlaybackSheetTheme.observe(this, tokens -> {
            PlaybackSheetTheme.text(view, tokens.getDialogTextColor(), R.id.tvSheetTitle, R.id.tvAvailableHeader);
            PlaybackSheetTheme.text(view, tokens.getDialogSecondaryTextColor(), R.id.audio_output_instructions,
                    R.id.audio_output_status, R.id.audio_output_empty);
            PlaybackSheetTheme.buttons(view, tokens, R.id.btnCloseOutputSheet, R.id.btnOpenMediaOutput,
                    R.id.btnPairedPcOutput);
            adapter.notifyItemRangeChanged(0, adapter.getItemCount());
        });
        outputs.refreshAudioDevices();
    }

    private static boolean openMediaOutputPanel(@NonNull Context context) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                    && MediaRouter2.getInstance(context).showSystemOutputSwitcher()) {
                return true;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Intent intent = new Intent("android.settings.panel.action.MEDIA_OUTPUT");
                intent.putExtra("com.android.settings.panel.extra.PACKAGE_NAME", context.getPackageName());
                intent.putExtra("android.provider.extra.PACKAGE_NAME", context.getPackageName());
                context.startActivity(intent);
                return true;
            }
        } catch (RuntimeException failure) {
            Log.d(TAG, "System media output picker unavailable", failure);
        }
        return false;
    }
}
