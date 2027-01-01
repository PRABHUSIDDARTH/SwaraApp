package com.psthetech.swara.ui.nowplaying;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.lifecycle.ViewModelProvider;
import androidx.media3.common.C;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.psthetech.swara.R;
import com.psthetech.swara.service.SwaraPlaybackService;
import com.psthetech.swara.ui.viewmodel.PlaybackViewModel;

import java.text.NumberFormat;

@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public class PlaybackStatsDialog extends BottomSheetDialogFragment {
    public static final String TAG = "PlaybackStatsDialog";
    private static final long REFRESH_INTERVAL_MS = 1000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private PlaybackViewModel playback;
    private int requestGeneration;
    private final Runnable refresh = this::refreshStats;

    public static PlaybackStatsDialog newInstance() {
        return new PlaybackStatsDialog();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.dialog_playback_stats, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        playback = new ViewModelProvider(requireActivity()).get(PlaybackViewModel.class);
        view.findViewById(R.id.playback_stats_close).setOnClickListener(button -> dismiss());
        renderStats(view, Bundle.EMPTY);
        PlaybackSheetTheme.observe(this, tokens -> {
            PlaybackSheetTheme.text(view, tokens.getDialogTextColor(), R.id.playback_stats_heading,
                    R.id.playback_stats_source_heading, R.id.playback_stats_output_heading);
            PlaybackSheetTheme.text(view, tokens.getDialogSecondaryTextColor(),
                    R.id.playback_stats_source_values, R.id.playback_stats_output_values);
            PlaybackSheetTheme.buttons(view, tokens, R.id.playback_stats_close);
        });
    }

    @Override
    public void onStart() {
        super.onStart();
        refreshStats();
    }

    @Override
    public void onStop() {
        requestGeneration++;
        handler.removeCallbacks(refresh);
        super.onStop();
    }

    private void refreshStats() {
        int generation = requestGeneration;
        playback.readAudioStats(stats -> {
            View view = getView();
            if (requestGeneration != generation || view == null) return;
            renderStats(view, stats);
            handler.postDelayed(refresh, REFRESH_INTERVAL_MS);
        });
    }

    private void renderStats(View view, Bundle stats) {
        setValues(view, R.id.playback_stats_source_values, TextUtils.join("\n", new String[]{
                getString(R.string.playback_stats_container, orUnknown(
                        stats.getString(SwaraPlaybackService.STATS_SOURCE_CONTAINER))),
                getString(R.string.playback_stats_mime, orUnknown(
                        stats.getString(SwaraPlaybackService.STATS_SOURCE_MIME))),
                getString(R.string.playback_stats_codec, orUnknown(
                        stats.getString(SwaraPlaybackService.STATS_SOURCE_CODECS))),
                getString(R.string.playback_stats_rate, unit(stats,
                        SwaraPlaybackService.STATS_SOURCE_RATE, R.string.playback_stats_hz)),
                getString(R.string.playback_stats_channels, channelCount(stats,
                        SwaraPlaybackService.STATS_SOURCE_CHANNELS)),
                getString(R.string.playback_stats_average_bitrate, unit(stats,
                        SwaraPlaybackService.STATS_SOURCE_BITRATE, R.string.playback_stats_bits_per_second)),
                getString(R.string.playback_stats_encoding, encoding(
                        stats.getInt(SwaraPlaybackService.STATS_SOURCE_PCM_ENCODING)))}));

        setValues(view, R.id.playback_stats_output_values, TextUtils.join("\n", new String[]{
                getString(R.string.playback_stats_rate, unit(stats,
                        SwaraPlaybackService.STATS_OUTPUT_RATE, R.string.playback_stats_hz)),
                getString(R.string.playback_stats_channels, channelCount(stats,
                        SwaraPlaybackService.STATS_OUTPUT_CHANNELS)),
                getString(R.string.playback_stats_encoding, encoding(
                        stats.getInt(SwaraPlaybackService.STATS_OUTPUT_ENCODING))),
                getString(R.string.playback_stats_device_output, getString(R.string.playback_value_unknown))}));
    }

    private static void setValues(View view, int id, String values) {
        TextView text = view.findViewById(id);
        if (!values.contentEquals(text.getText())) text.setText(values);
    }

    private String orUnknown(@Nullable String text) {
        return text != null && !text.isEmpty() ? text : getString(R.string.playback_value_unknown);
    }

    private String unit(Bundle stats, String key, @StringRes int unit) {
        int value = stats.getInt(key);
        return value > 0 ? getString(unit, value) : getString(R.string.playback_value_unknown);
    }

    private String channelCount(Bundle stats, String key) {
        int count = stats.getInt(key);
        return count > 0 ? NumberFormat.getIntegerInstance().format(count)
                : getString(R.string.playback_value_unknown);
    }

    private String encoding(int encoding) {
        int bits;
        switch (encoding) {
            case C.ENCODING_PCM_8BIT:
                bits = 8;
                break;
            case C.ENCODING_PCM_16BIT:
            case C.ENCODING_PCM_16BIT_BIG_ENDIAN:
                bits = 16;
                break;
            case C.ENCODING_PCM_24BIT:
            case C.ENCODING_PCM_24BIT_BIG_ENDIAN:
                bits = 24;
                break;
            case C.ENCODING_PCM_32BIT:
            case C.ENCODING_PCM_32BIT_BIG_ENDIAN:
                bits = 32;
                break;
            case C.ENCODING_PCM_FLOAT:
                return getString(R.string.playback_stats_pcm_float);
            default:
                return getString(R.string.playback_value_unknown);
        }
        return getString(R.string.playback_stats_pcm_bits, bits);
    }
}
