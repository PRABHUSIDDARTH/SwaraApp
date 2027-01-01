package com.psthetech.swara.ui.settings;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.psthetech.swara.R;
import com.psthetech.swara.SwaraApplication;
import com.psthetech.swara.listenbrainz.ListenBrainzClient;
import com.psthetech.swara.listenbrainz.ListenBrainzSettings;
import com.psthetech.swara.ui.theme.MorphismThemeManager;

public class ListenBrainzDialog extends BottomSheetDialogFragment {
    static final String TAG = "ListenBrainzDialog";
    private ListenBrainzSettings settings;
    private EditText token;
    private TextView status;
    private MaterialButton toggle;
    private MaterialButton validate;
    private MaterialButton replace;
    private boolean replacing;

    @Override
    public void onStart() {
        super.onStart();
        SettingsControls.tintSheet(requireDialog());
        if (requireDialog().getWindow() != null) {
            requireDialog().getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.dialog_listenbrainz, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        settings = ListenBrainzSettings.get(requireContext());
        token = view.findViewById(R.id.listenbrainz_token);
        status = view.findViewById(R.id.listenbrainz_status);
        toggle = view.findViewById(R.id.listenbrainz_toggle);
        validate = view.findViewById(R.id.listenbrainz_validate);
        replace = view.findViewById(R.id.listenbrainz_replace);

        MorphismThemeManager.getInstance().getDesignTokens().observe(getViewLifecycleOwner(), tokens -> {
            if (tokens == null) return;
            SettingsControls.tintInput(token, tokens);
            SettingsControls.tintButton(validate, tokens, false);
            SettingsControls.tintButton(toggle, tokens, true);
            SettingsControls.tintButton(replace, tokens, false);
        });
        renderState();
        toggle.setOnClickListener(button -> save(view));
        validate.setOnClickListener(button -> validate(view));
        replace.setOnClickListener(button -> {
            replacing = !replacing;
            token.setText(null);
            renderState();
            if (replacing) token.requestFocus();
        });
    }

    private void renderState() {
        boolean enabled = settings.credential() != null;
        boolean editing = !enabled || replacing;
        token.setVisibility(editing ? View.VISIBLE : View.GONE);
        requireView().findViewById(R.id.listenbrainz_token_location)
                .setVisibility(editing ? View.VISIBLE : View.GONE);
        if (!editing) token.setText(null);
        replace.setVisibility(enabled ? View.VISIBLE : View.GONE);
        replace.setText(replacing ? android.R.string.cancel : R.string.listenbrainz_replace_token);
        toggle.setText(replacing ? R.string.listenbrainz_save_replacement
                : enabled ? R.string.listenbrainz_disable : R.string.listenbrainz_enable);
        status.setText(enabled ? R.string.listenbrainz_enabled : R.string.listenbrainz_disabled);
    }

    private void save(View view) {
        if (settings.credential() != null && !replacing) {
            persist(view, null);
            return;
        }
        String candidate = token.getText().toString().trim();
        if (!ListenBrainzSettings.isToken(candidate)) {
            token.setError(getString(R.string.listenbrainz_enter_token));
            return;
        }
        status.setText(R.string.listenbrainz_validating);
        setBusy(true);
        ListenBrainzClient.validate(candidate, null, result -> {
            if (getView() != view) return;
            if (result == ListenBrainzClient.Validation.VALID) {
                persist(view, candidate);
            } else {
                setBusy(false);
                showValidation(result);
            }
        });
    }

    private void persist(View view, String candidate) {
        setBusy(true);
        Context context = requireContext();
        SwaraApplication.getInstance().getIoExecutor().execute(() -> {
            boolean saved = settings.save(candidate);
            ContextCompat.getMainExecutor(context).execute(() -> {
                if (getView() != view) return;
                setBusy(false);
                if (saved) {
                    replacing = false;
                    renderState();
                } else status.setText(R.string.listenbrainz_save_failed);
            });
        });
    }

    private void validate(View view) {
        ListenBrainzSettings.Credential saved = replacing ? null : settings.credential();
        String candidate = saved == null ? token.getText().toString().trim() : null;
        if (saved == null && !ListenBrainzSettings.isToken(candidate)) {
            token.setError(getString(R.string.listenbrainz_enter_token));
            return;
        }
        status.setText(R.string.listenbrainz_validating);
        setBusy(true);
        ListenBrainzClient.validate(candidate, saved, result -> {
            if (getView() != view) return;
            setBusy(false);
            showValidation(result);
        });
    }

    private void showValidation(ListenBrainzClient.Validation result) {
        switch (result) {
            case VALID:
                status.setText(R.string.listenbrainz_token_valid);
                break;
            case INVALID:
                status.setText(R.string.listenbrainz_token_invalid);
                break;
            case UNAVAILABLE:
                status.setText(R.string.listenbrainz_validation_failed);
                break;
        }
    }

    private void setBusy(boolean busy) {
        toggle.setEnabled(!busy);
        validate.setEnabled(!busy);
        replace.setEnabled(!busy);
        token.setEnabled(!busy);
    }

    @Override
    public void onDestroyView() {
        token.setText(null);
        token = null;
        status = null;
        toggle = null;
        validate = null;
        replace = null;
        super.onDestroyView();
    }
}
