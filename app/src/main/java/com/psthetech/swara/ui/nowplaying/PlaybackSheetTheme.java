package com.psthetech.swara.ui.nowplaying;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.ColorInt;
import androidx.core.view.ViewCompat;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.psthetech.swara.ui.theme.DesignTokens;
import com.psthetech.swara.ui.theme.MorphismThemeManager;

import java.util.function.Consumer;

/** Applies Swara's palette to playback sheets while retaining Material's sheet shape. */
public final class PlaybackSheetTheme {
    private PlaybackSheetTheme() {}

    public static void observe(BottomSheetDialogFragment fragment, Consumer<DesignTokens> bind) {
        MorphismThemeManager.getInstance().getDesignTokens()
                .observe(fragment.getViewLifecycleOwner(), tokens -> {
                    if (tokens == null) return;
                    Dialog dialog = fragment.getDialog();
                    if (dialog != null) {
                        View sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
                        if (sheet != null) {
                            ViewCompat.setBackgroundTintList(sheet,
                                    ColorStateList.valueOf(tokens.getDialogBackgroundColor()));
                        }
                    }
                    bind.accept(tokens);
                });
    }

    public static void text(View root, @ColorInt int color, int... ids) {
        for (int id : ids) {
            ((TextView) root.findViewById(id)).setTextColor(color);
        }
    }

    public static void buttons(View root, DesignTokens tokens, int... ids) {
        for (int id : ids) {
            MaterialButton button = root.findViewById(id);
            button.setTextColor(enabledTint(tokens.getReadableAccentColor(), tokens.getTextTertiaryColor()));
            button.setStrokeColor(enabledTint(tokens.getTextSecondaryColor(), tokens.getStrokeColor()));
        }
    }

    static ColorStateList enabledTint(@ColorInt int enabled, @ColorInt int disabled) {
        return new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}},
                new int[]{disabled, enabled});
    }

    static void styleSwitch(MaterialSwitch toggle, DesignTokens tokens) {
        int[][] states = {{-android.R.attr.state_enabled}, {android.R.attr.state_checked}, {}};
        toggle.setThumbTintList(new ColorStateList(states, new int[]{
                tokens.getTextTertiaryColor(), tokens.getOnAccentColor(), tokens.getTextSecondaryColor()
        }));
        toggle.setTrackTintList(new ColorStateList(states, new int[]{
                tokens.getSurfaceVariantColor(), tokens.getAccentColor(), tokens.getStrokeColor()
        }));
    }
}
