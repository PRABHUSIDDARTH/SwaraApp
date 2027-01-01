package com.psthetech.swara.ui.nowplaying;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.psthetech.swara.R;
import com.psthetech.swara.util.SleepTimerManager;
import com.psthetech.swara.util.TimeFormatter;

/**
 * Sleep Timer bottom sheet dialog.
 *
 * Presents fixed-duration options (15/30/45/60 min) and "end of song" mode.
 * Also allows cancelling an active timer.
 *
 * Usage:
 *   SleepTimerDialog.newInstance().show(parentFragmentManager, TAG);
 */
public class SleepTimerDialog extends BottomSheetDialogFragment {

    public static final String TAG = "SleepTimerDialog";

    public static SleepTimerDialog newInstance() {
        return new SleepTimerDialog();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.dialog_sleep_timer, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        SleepTimerManager timer = SleepTimerManager.getInstance();

        PlaybackSheetTheme.observe(this, tokens -> {
            PlaybackSheetTheme.text(view, tokens.getDialogTextColor(), R.id.tvTimerTitle,
                    R.id.option15, R.id.option30, R.id.option45, R.id.option60, R.id.optionEndOfSong,
                    R.id.optionExtendTimer);
            PlaybackSheetTheme.text(view, tokens.getDialogSecondaryTextColor(), R.id.sleep_timer_status);
            int error = com.google.android.material.color.MaterialColors.getColor(view,
                    com.google.android.material.R.attr.colorError, tokens.getReadableAccentColor());
            PlaybackSheetTheme.text(view, error, R.id.optionCancel);
            view.findViewById(R.id.sleep_timer_divider).setBackgroundColor(tokens.getDividerColor());
        });

        // The playback service pauses via SleepTimerManager.PlaybackHooks; holding a UI
        // callback here would leak this dialog and fail once the UI is gone.
        SleepTimerManager.OnTimerFinishedListener finishedListener = null;

        setOptionClick(view, R.id.option15, () -> { timer.startTimer(15, finishedListener); dismiss(); });
        setOptionClick(view, R.id.option30, () -> { timer.startTimer(30, finishedListener); dismiss(); });
        setOptionClick(view, R.id.option45, () -> { timer.startTimer(45, finishedListener); dismiss(); });
        setOptionClick(view, R.id.option60, () -> { timer.startTimer(60, finishedListener); dismiss(); });
        setOptionClick(view, R.id.optionEndOfSong, () -> { timer.sleepAfterCurrentSong(finishedListener); dismiss(); });
        setOptionClick(view, R.id.optionCancel, () -> { timer.cancelTimer(); dismiss(); });
        setOptionClick(view, R.id.optionExtendTimer, () -> timer.extendTimer(15));

        View cancelRow = view.findViewById(R.id.optionCancel);
        View extendRow = view.findViewById(R.id.optionExtendTimer);
        View divider = view.findViewById(R.id.sleep_timer_divider);
        TextView status = view.findViewById(R.id.sleep_timer_status);
        Runnable displayTimer = () -> {
            boolean active = timer.isActive();
            Long remaining = timer.getRemainingMs().getValue();
            cancelRow.setVisibility(active ? View.VISIBLE : View.GONE);
            divider.setVisibility(active ? View.VISIBLE : View.GONE);
            status.setVisibility(active ? View.VISIBLE : View.GONE);
            boolean timed = active && !timer.isSleepAfterSong();
            extendRow.setVisibility(timed ? View.VISIBLE : View.GONE);
            extendRow.setEnabled(remaining != null && remaining > 0);
            if (timed) status.setText(getString(R.string.sleep_timer_active,
                    TimeFormatter.formatMs(remaining == null ? 0 : remaining)));
            else if (active) status.setText(R.string.player_sleep_end_active);
        };
        timer.getActive().observe(getViewLifecycleOwner(), ignored -> displayTimer.run());
        timer.getRemainingMs().observe(getViewLifecycleOwner(), ignored -> displayTimer.run());
    }

    private void setOptionClick(View root, int viewId, Runnable action) {
        View v = root.findViewById(viewId);
        if (v != null) v.setOnClickListener(btn -> action.run());
    }
}
