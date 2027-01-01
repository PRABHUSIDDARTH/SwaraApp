package com.psthetech.swara.ui.nowplaying;

import android.os.Bundle;
import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.IdRes;
import androidx.fragment.app.DialogFragment;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.psthetech.swara.R;
import com.psthetech.swara.ui.viewmodel.PlaybackViewModel;
import com.psthetech.swara.util.SleepTimerManager;

import java.text.NumberFormat;
import java.util.function.Supplier;

public class PlaybackControlsDialog extends BottomSheetDialogFragment {
    public static final String TAG = "PlaybackControlsDialog";
    private static final float MIN_SPEED = 0.5f;
    private static final int STEPS_PER_UNIT = 20;

    public static PlaybackControlsDialog newInstance() {
        return new PlaybackControlsDialog();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.dialog_playback_controls, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        PlaybackViewModel playback = new ViewModelProvider(requireActivity()).get(PlaybackViewModel.class);
        SeekBar speed = view.findViewById(R.id.playback_speed_slider);
        TextView speedValue = view.findViewById(R.id.playback_speed_value);
        MaterialSwitch skipSilence = view.findViewById(R.id.playback_skip_silence);
        NumberFormat number = NumberFormat.getNumberInstance();
        number.setMaximumFractionDigits(2);
        PlaybackSheetTheme.observe(this, tokens -> {
            int accent = tokens.getReadableAccentColor();
            PlaybackSheetTheme.text(view, tokens.getDialogTextColor(),
                    R.id.playback_controls_heading, R.id.playback_speed_label);
            speedValue.setTextColor(tokens.getDialogSecondaryTextColor());
            speed.setProgressTintList(PlaybackSheetTheme.enabledTint(accent, tokens.getStrokeColor()));
            speed.setProgressBackgroundTintList(ColorStateList.valueOf(tokens.getStrokeColor()));
            speed.setThumbTintList(PlaybackSheetTheme.enabledTint(accent, tokens.getTextTertiaryColor()));
            skipSilence.setTextColor(PlaybackSheetTheme.enabledTint(
                    tokens.getDialogTextColor(), tokens.getTextTertiaryColor()));
            PlaybackSheetTheme.styleSwitch(skipSilence, tokens);
            PlaybackSheetTheme.buttons(view, tokens, R.id.playback_controls_close, R.id.playback_output,
                    R.id.playback_volume, R.id.playback_equalizer, R.id.playback_sleep_timer, R.id.playback_details);
        });

        speed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser) playback.setPlaybackSpeed(MIN_SPEED + progress / (float) STEPS_PER_UNIT);
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {}

            @Override
            public void onStopTrackingTouch(SeekBar bar) {}
        });
        playback.getPlaybackSpeed().observe(getViewLifecycleOwner(), value -> {
            speed.setEnabled(value != null);
            if (value == null) {
                speedValue.setText(R.string.playback_value_unknown);
                return;
            }
            speed.setProgress(Math.round((value - MIN_SPEED) * STEPS_PER_UNIT));
            String label = getString(R.string.playback_speed_multiplier, number.format(value));
            speedValue.setText(label);
            androidx.core.view.ViewCompat.setStateDescription(speed, label);
        });

        skipSilence.setOnClickListener(button -> playback.setSkipSilence(skipSilence.isChecked()));
        playback.getSkipSilence().observe(getViewLifecycleOwner(), enabled -> {
            skipSilence.setEnabled(enabled != null);
            skipSilence.setChecked(Boolean.TRUE.equals(enabled));
        });
        link(view, R.id.playback_output, AudioOutputBottomSheet.TAG, AudioOutputBottomSheet::newInstance);
        link(view, R.id.playback_volume, VolumeBottomSheet.TAG, VolumeBottomSheet::newInstance);
        link(view, R.id.playback_equalizer, EqualizerBottomSheet.TAG, EqualizerBottomSheet::newInstance);
        link(view, R.id.playback_sleep_timer, SleepTimerDialog.TAG, SleepTimerDialog::newInstance);
        link(view, R.id.playback_details, PlaybackStatsDialog.TAG, PlaybackStatsDialog::newInstance);
        TextView timer = view.findViewById(R.id.playback_sleep_timer);
        SleepTimerManager.getInstance().getActive().observe(getViewLifecycleOwner(), active ->
                timer.setText(Boolean.TRUE.equals(active) ? R.string.playback_timer_active : R.string.sleep_timer));
        view.findViewById(R.id.playback_controls_close).setOnClickListener(button -> dismiss());
    }

    private void link(View root, @IdRes int id, String tag, Supplier<? extends DialogFragment> sheet) {
        root.findViewById(id).setOnClickListener(button -> {
            var manager = getChildFragmentManager();
            if (!manager.isStateSaved() && manager.findFragmentByTag(tag) == null) {
                sheet.get().showNow(manager, tag);
            }
        });
    }
}
