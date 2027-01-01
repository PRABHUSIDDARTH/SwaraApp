package com.psthetech.swara.ui.settings;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.view.View;
import android.widget.EditText;

import androidx.core.graphics.ColorUtils;

import com.google.android.material.button.MaterialButton;
import com.psthetech.swara.ui.theme.DesignTokens;
import com.psthetech.swara.ui.theme.MorphismThemeManager;

final class SettingsControls {
    private SettingsControls() {}

    static void tintSheet(Dialog dialog) {
        DesignTokens tokens = MorphismThemeManager.getInstance().getCurrentTokens();
        View panel = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (tokens != null && panel != null) {
            panel.setBackgroundTintList(ColorStateList.valueOf(tokens.getDialogBackgroundColor()));
        }
    }

    static void tintInput(EditText field, DesignTokens tokens) {
        field.setTextColor(tokens.getDialogTextColor());
        field.setHintTextColor(tokens.getDialogSecondaryTextColor());
        field.setBackgroundTintList(new ColorStateList(
                new int[][]{{-android.R.attr.state_enabled}, {android.R.attr.state_focused}, {}},
                new int[]{ColorUtils.setAlphaComponent(tokens.getTextPrimaryColor(), 97),
                        tokens.getReadableAccentColor(), tokens.getIconSecondaryColor()}));
    }

    static void tintButton(MaterialButton button, DesignTokens tokens, boolean filled) {
        int accent = tokens.getReadableAccentColor();
        int[][] states = {{-android.R.attr.state_enabled}, {}};
        int disabledText = ColorUtils.setAlphaComponent(tokens.getTextPrimaryColor(), 97);
        int disabledContainer = ColorUtils.setAlphaComponent(tokens.getTextPrimaryColor(), 31);
        button.setTextColor(new ColorStateList(states,
                new int[]{disabledText, filled ? onAccent(accent) : accent}));
        if (filled) {
            button.setBackgroundTintList(new ColorStateList(states, new int[]{disabledContainer, accent}));
        }
        button.setRippleColor(ColorStateList.valueOf(
                ColorUtils.setAlphaComponent(filled ? onAccent(accent) : accent, 32)));
    }

    static int onAccent(int accent) {
        return ColorUtils.calculateContrast(Color.WHITE, accent) >= 4.5 ? Color.WHITE : Color.BLACK;
    }
}
