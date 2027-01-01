package com.psthetech.swara.ui.settings;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;
import androidx.navigation.Navigation;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.psthetech.swara.R;
import com.psthetech.swara.domain.model.ColorTheme;
import com.psthetech.swara.domain.model.MorphismStyle;
import com.psthetech.swara.domain.model.ThemeMode;
import com.psthetech.swara.ui.theme.DesignTokens;
import com.psthetech.swara.ui.theme.MorphismThemeManager;
import com.psthetech.swara.voice.wake.WakeWordService;
import com.psthetech.swara.wrapped.backup.HistoryBackupRepository;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class SettingsFragment extends Fragment {
    private static final String PALETTES_EXPANDED = "palettes_expanded";

    private View layoutSettingsRoot;
    private ImageButton btnBack;
    private TextView tvSettingsTitle;
    private TextView tvThemeHeader;
    private TextView tvColorThemeHeader;
    private MaterialCardView cardThemeContainer;
    private RadioGroup rgTheme;
    private RadioButton rbThemeDark;
    private RadioButton rbThemeSystem;
    private RadioButton rbThemeLight;
    private RecyclerView rvColorThemes;

    private ColorThemePreviewAdapter colorThemeAdapter;
    private boolean isUpdatingRadioState = false;
    private boolean updatingWakeSwitch;
    private boolean palettesExpanded;
    private TextView tvLibraryHeader;
    private MaterialCardView cardLibraryContainer;
    private MaterialSwitch switchHideShortClips;
    private MaterialSwitch switchAutoplay;
    private TextView tvHistoryHeader;
    private TextView tvHistoryBody;
    private MaterialCardView cardHistoryContainer;
    private View btnHistoryExport;
    private View btnHistoryImport;
    private ProgressBar historyProgress;

    private final ActivityResultLauncher<String> createHistoryFile =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("application/json"), uri -> {
                if (uri == null) return;
                setHistoryBusy(true);
                new HistoryBackupRepository(requireContext()).export(uri, new HistoryBackupRepository.Callback<Integer>() {
                    @Override public void onDone(Integer songs) {
                        if (!isAdded()) return;
                        setHistoryBusy(false);
                        toast(getString(R.string.history_export_done));
                    }

                    @Override public void onError(@NonNull Exception e) {
                        if (!isAdded()) return;
                        setHistoryBusy(false);
                        toast(getString(R.string.history_export_failed));
                    }
                });
            });

    private final ActivityResultLauncher<String[]> openHistoryFile =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri == null) return;
                setHistoryBusy(true);
                new HistoryBackupRepository(requireContext()).importFrom(uri,
                        new HistoryBackupRepository.Callback<HistoryBackupRepository.ImportResult>() {
                            @Override public void onDone(HistoryBackupRepository.ImportResult r) {
                                if (!isAdded()) return;
                                setHistoryBusy(false);
                                toast(r.daysAdded == 0 ? getString(R.string.history_import_nothing)
                                        : getResources().getQuantityString(R.plurals.history_import_done,
                                        r.daysAdded, r.daysAdded, r.matchedSongs, r.unmatchedSongs));
                            }

                            @Override public void onError(@NonNull Exception e) {
                                if (!isAdded()) return;
                                setHistoryBusy(false);
                                toast(getString(R.string.history_import_failed));
                            }
                        });
            });

    @Nullable
    private com.psthetech.swara.ui.sharing.LanSharingDialog lanSharing;

    private final ActivityResultLauncher<String[]> askMicrophone =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), granted -> {
                if (getView() == null || Build.VERSION.SDK_INT < 33) return;
                boolean microphone = hasPermission(Manifest.permission.RECORD_AUDIO);
                boolean notifications = hasPermission(Manifest.permission.POST_NOTIFICATIONS);
                WakeWordService.setEnabled(requireContext(), microphone && notifications);
                refreshWakePermission();
                if (!microphone || !notifications) {
                    MorphismThemeManager.createDialogBuilder(requireContext())
                            .setTitle(R.string.hey_swara)
                            .setMessage(wakePermissionMessage(microphone, notifications))
                            .setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton(R.string.open_settings, (dialog, which) -> startActivity(
                                    new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.fromParts("package", requireContext().getPackageName(), null))))
                            .show();
                }
            });

    private final ActivityResultLauncher<android.net.Uri> openOfflineFolder =
            registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), folder -> {
                if (lanSharing != null) lanSharing.onDownloadFolderSelected(folder);
            });

    @Override
    public void onStop() {
        if (lanSharing != null && !lanSharing.shouldKeepOpenOnStop()) closeLanSharing();
        super.onStop();
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshWakePermission();
        if (lanSharing != null) lanSharing.onReturnToSettings();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean(PALETTES_EXPANDED, palettesExpanded);
    }

    @Override
    public void onDestroyView() {
        closeLanSharing();
        super.onDestroyView();
    }

    private void closeLanSharing() {
        if (lanSharing != null) {
            lanSharing.close();
            lanSharing = null;
        }
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_settings, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        layoutSettingsRoot = view.findViewById(R.id.layoutSettingsRoot);
        btnBack = view.findViewById(R.id.btnBack);
        tvSettingsTitle = view.findViewById(R.id.tvSettingsTitle);
        tvThemeHeader = view.findViewById(R.id.tvThemeHeader);
        tvColorThemeHeader = view.findViewById(R.id.tvColorThemeHeader);
        cardThemeContainer = view.findViewById(R.id.cardThemeContainer);
        rgTheme = view.findViewById(R.id.rgTheme);
        rbThemeDark = view.findViewById(R.id.rbThemeDark);
        rbThemeSystem = view.findViewById(R.id.rbThemeSystem);
        rbThemeLight = view.findViewById(R.id.rbThemeLight);
        rvColorThemes = view.findViewById(R.id.rvColorThemes);
        MaterialButton palettePicker = view.findViewById(R.id.btnColorPalettes);
        palettesExpanded = savedInstanceState != null && savedInstanceState.getBoolean(PALETTES_EXPANDED);
        updatePalettePicker(palettePicker);
        palettePicker.setOnClickListener(button -> {
            palettesExpanded = !palettesExpanded;
            updatePalettePicker(palettePicker);
        });
        for (int heading : new int[] {R.id.tvSettingsTitle, R.id.tvThemeHeader, R.id.tvColorThemeHeader,
                R.id.tvLibraryHeader, R.id.tvVoiceHeader, R.id.tvConnectionsHeader, R.id.tvHistoryHeader}) {
            ViewCompat.setAccessibilityHeading(view.findViewById(heading), true);
        }

        btnBack.setOnClickListener(v -> Navigation.findNavController(v).navigateUp());
        view.findViewById(R.id.btnHttpsAudio).setOnClickListener(v ->
                new HttpsAudioDialog().show(getParentFragmentManager(), HttpsAudioDialog.TAG));
        view.findViewById(R.id.btnLanSharing).setOnClickListener(v -> {
            var playback = new androidx.lifecycle.ViewModelProvider(requireActivity())
                    .get(com.psthetech.swara.ui.viewmodel.PlaybackViewModel.class);
            lanSharing = new com.psthetech.swara.ui.sharing.LanSharingDialog(
                    requireContext(), playback, () -> openOfflineFolder.launch(null));
            lanSharing.show();
        });

        view.findViewById(R.id.btnVoiceLanguage).setOnClickListener(v -> {
            var coordinator = com.psthetech.swara.ui.voice.VoiceUiCoordinator.from(this);
            if (coordinator != null) coordinator.chooseSpeechLanguage();
        });

        MaterialSwitch switchHeySwara = view.findViewById(R.id.switchHeySwara);
        if (Build.VERSION.SDK_INT >= 33 && WakeWordService.isSupported(requireContext())) {
            refreshWakePermission();
            switchHeySwara.setOnCheckedChangeListener((b, checked) -> {
                if (updatingWakeSwitch) return;
                if (checked && (!hasPermission(Manifest.permission.RECORD_AUDIO)
                        || !hasPermission(Manifest.permission.POST_NOTIFICATIONS))) {
                    askMicrophone.launch(new String[] {Manifest.permission.RECORD_AUDIO,
                            Manifest.permission.POST_NOTIFICATIONS});
                } else {
                    WakeWordService.setEnabled(requireContext(), checked);
                    refreshWakePermission();
                }
            });
        } else {
            switchHeySwara.setVisibility(View.GONE);
        }

        tvLibraryHeader = view.findViewById(R.id.tvLibraryHeader);
        cardLibraryContainer = view.findViewById(R.id.cardLibraryContainer);
        switchHideShortClips = view.findViewById(R.id.switchHideShortClips);
        switchHideShortClips.setChecked(
                com.psthetech.swara.data.preference.LibraryPreferences.hideShortClips(requireContext()));
        switchHideShortClips.setOnCheckedChangeListener((b, checked) -> {
            com.psthetech.swara.data.preference.LibraryPreferences.setHideShortClips(requireContext(), checked);
            new androidx.lifecycle.ViewModelProvider(requireActivity())
                    .get(com.psthetech.swara.ui.viewmodel.LibraryViewModel.class).refreshAll();
        });

        switchAutoplay = view.findViewById(R.id.switchAutoplay);
        switchAutoplay.setChecked(
                com.psthetech.swara.data.preference.LibraryPreferences.autoplayEnabled(requireContext()));
        switchAutoplay.setOnCheckedChangeListener((b, checked) ->
                com.psthetech.swara.data.preference.LibraryPreferences.setAutoplayEnabled(requireContext(), checked));

        MaterialSwitch switchDeckPlayer =
                view.findViewById(R.id.switchDeckPlayer);
        switchDeckPlayer.setChecked(
                com.psthetech.swara.data.preference.PlayerSkinPreferences.deckEnabled(requireContext()));
        switchDeckPlayer.setOnCheckedChangeListener((b, checked) ->
                com.psthetech.swara.data.preference.PlayerSkinPreferences.setDeckEnabled(
                        requireContext(), checked));

        tvHistoryHeader = view.findViewById(R.id.tvHistoryHeader);
        tvHistoryBody = view.findViewById(R.id.tvHistoryBody);
        cardHistoryContainer = view.findViewById(R.id.cardHistoryContainer);
        btnHistoryExport = view.findViewById(R.id.btnHistoryExport);
        btnHistoryImport = view.findViewById(R.id.btnHistoryImport);
        view.findViewById(R.id.btnListenBrainz).setOnClickListener(v ->
                new ListenBrainzDialog().show(getParentFragmentManager(), ListenBrainzDialog.TAG));
        historyProgress = view.findViewById(R.id.historyProgress);
        btnHistoryExport.setOnClickListener(v -> createHistoryFile.launch(
                "swara-wrapped-" + new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date()) + ".json"));
        btnHistoryImport.setOnClickListener(v -> openHistoryFile.launch(new String[]{"application/json", "text/plain", "application/octet-stream"}));

        rvColorThemes.setLayoutManager(new LinearLayoutManager(requireContext()));

        MorphismThemeManager manager = MorphismThemeManager.getInstance();

        ThemeMode initialThemeMode = manager.getActiveThemeMode().getValue();
        if (initialThemeMode == null) initialThemeMode = ThemeMode.DARK;

        MorphismStyle initialStyle = MorphismStyle.LIQUID_GLASS;

        ColorTheme initialColorTheme = manager.getActiveColorTheme().getValue();
        if (initialColorTheme == null) initialColorTheme = ColorTheme.SWARA;

        colorThemeAdapter = new ColorThemePreviewAdapter(initialColorTheme, initialThemeMode, initialStyle, selectedColorTheme -> {
            manager.setColorTheme(requireContext(), selectedColorTheme);
        });
        rvColorThemes.setAdapter(colorThemeAdapter);

        updateRadioSelection(initialThemeMode);

        rgTheme.setOnCheckedChangeListener((group, checkedId) -> {
            if (isUpdatingRadioState) return;
            ThemeMode mode;
            if (checkedId == R.id.rbThemeDark) {
                mode = ThemeMode.DARK;
            } else if (checkedId == R.id.rbThemeLight) {
                mode = ThemeMode.LIGHT;
            } else {
                mode = ThemeMode.SYSTEM;
            }
            manager.setThemeMode(requireContext(), mode);
        });

        manager.getDesignTokens().observe(getViewLifecycleOwner(), this::applyDesignTokens);
        manager.getActiveThemeMode().observe(getViewLifecycleOwner(), mode -> {
            updateRadioSelection(mode);
            updateAdaptersState();
        });
        manager.getActiveColorTheme().observe(getViewLifecycleOwner(), colorTheme -> updateAdaptersState());
    }

    private void updatePalettePicker(MaterialButton picker) {
        rvColorThemes.setVisibility(palettesExpanded ? View.VISIBLE : View.GONE);
        picker.setText(palettesExpanded ? R.string.settings_hide_palettes : R.string.settings_choose_palette);
    }

    private boolean hasPermission(String permission) {
        return requireContext().checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private void refreshWakePermission() {
        View view = getView();
        if (view == null || Build.VERSION.SDK_INT < 33 || !WakeWordService.isSupported(requireContext())) return;
        boolean microphone = hasPermission(Manifest.permission.RECORD_AUDIO);
        boolean notifications = hasPermission(Manifest.permission.POST_NOTIFICATIONS);
        boolean permitted = microphone && notifications;
        boolean enabled = WakeWordService.isEnabled(requireContext());
        if (enabled && !permitted) WakeWordService.setEnabled(requireContext(), false);
        MaterialSwitch toggle = view.findViewById(R.id.switchHeySwara);
        TextView summary = view.findViewById(R.id.tvHeySwaraPermission);
        updatingWakeSwitch = true;
        toggle.setChecked(enabled && permitted);
        updatingWakeSwitch = false;
        summary.setVisibility(permitted ? View.GONE : View.VISIBLE);
        if (!permitted) summary.setText(wakePermissionMessage(microphone, notifications));
    }

    private static int wakePermissionMessage(boolean microphone, boolean notifications) {
        if (!microphone && !notifications) return R.string.settings_voice_needs_both;
        return microphone ? R.string.settings_voice_needs_notifications : R.string.settings_voice_needs_microphone;
    }

    private void setHistoryBusy(boolean busy) {
        if (getView() == null) return;
        historyProgress.setVisibility(busy ? View.VISIBLE : View.GONE);
        btnHistoryExport.setEnabled(!busy);
        btnHistoryImport.setEnabled(!busy);
    }

    private void toast(String message) {
        if (isAdded()) Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
    }

    private void updateAdaptersState() {
        MorphismThemeManager manager = MorphismThemeManager.getInstance();
        ThemeMode mode = manager.getActiveThemeMode().getValue();
        if (mode == null) mode = ThemeMode.DARK;

        MorphismStyle style = MorphismStyle.LIQUID_GLASS;

        ColorTheme colorTheme = manager.getActiveColorTheme().getValue();
        if (colorTheme == null) colorTheme = ColorTheme.SWARA;

        if (colorThemeAdapter != null) {
            colorThemeAdapter.updateState(colorTheme, mode, style);
        }
    }

    private void updateRadioSelection(ThemeMode mode) {
        isUpdatingRadioState = true;
        if (mode == ThemeMode.DARK) {
            rbThemeDark.setChecked(true);
        } else if (mode == ThemeMode.LIGHT) {
            rbThemeLight.setChecked(true);
        } else {
            rbThemeSystem.setChecked(true);
        }
        isUpdatingRadioState = false;
    }

    private void applyDesignTokens(DesignTokens tokens) {
        if (tokens == null || getView() == null) return;
        layoutSettingsRoot.setBackgroundColor(tokens.getBackgroundColor());
        tvSettingsTitle.setTextColor(tokens.getTextPrimaryColor());
        int accent = tokens.getReadableAccentColor();
        tvThemeHeader.setTextColor(accent);
        if (tvColorThemeHeader != null) tvColorThemeHeader.setTextColor(accent);
        ((TextView) getView().findViewById(R.id.tvVoiceHeader)).setTextColor(accent);
        ((TextView) getView().findViewById(R.id.tvConnectionsHeader)).setTextColor(accent);
        ((TextView) getView().findViewById(R.id.tvHeySwaraPermission)).setTextColor(tokens.getTextSecondaryColor());
        btnBack.setColorFilter(tokens.getTextPrimaryColor());

        // Dynamic radio button tint — checked = accent, unchecked = primary text
        ColorStateList radioTint = new ColorStateList(
                new int[][]{
                        new int[]{android.R.attr.state_checked},
                        new int[]{}
                },
                new int[]{
                        accent,
                        tokens.getTextPrimaryColor()
                }
        );
        rbThemeDark.setTextColor(tokens.getTextPrimaryColor());
        rbThemeSystem.setTextColor(tokens.getTextPrimaryColor());
        rbThemeLight.setTextColor(tokens.getTextPrimaryColor());
        rbThemeDark.setButtonTintList(radioTint);
        rbThemeSystem.setButtonTintList(radioTint);
        rbThemeLight.setButtonTintList(radioTint);

        MorphismThemeManager.getInstance().applyToCard(cardThemeContainer, tokens);
        MorphismThemeManager.getInstance().applyToCard(
                getView().findViewById(R.id.cardPlayerSkin), tokens);
        tintSwitch(getView().findViewById(R.id.switchDeckPlayer), tokens);
        ((TextView) getView().findViewById(R.id.tvDeckPlayerSummary))
                .setTextColor(tokens.getTextSecondaryColor());
        if (tvLibraryHeader != null) tvLibraryHeader.setTextColor(accent);
        if (cardLibraryContainer != null) MorphismThemeManager.getInstance().applyToCard(cardLibraryContainer, tokens);
        tintSwitch(switchHideShortClips, tokens);
        tintSwitch(switchAutoplay, tokens);
        if (tvHistoryHeader != null) tvHistoryHeader.setTextColor(accent);
        if (tvHistoryBody != null) tvHistoryBody.setTextColor(tokens.getTextSecondaryColor());
        if (cardHistoryContainer != null) MorphismThemeManager.getInstance().applyToCard(cardHistoryContainer, tokens);
        SettingsControls.tintButton((MaterialButton) btnHistoryExport, tokens, true);
        for (int id : new int[]{R.id.btnHistoryImport, R.id.btnListenBrainz,
                R.id.btnLanSharing, R.id.btnVoiceLanguage, R.id.btnHttpsAudio}) {
            SettingsControls.tintButton(requireView().findViewById(id), tokens, false);
        }
        historyProgress.setIndeterminateTintList(ColorStateList.valueOf(accent));
    }

    private static void tintSwitch(MaterialSwitch control, DesignTokens tokens) {
        int accent = tokens.getReadableAccentColor();
        int[][] states = {{android.R.attr.state_checked}, {}};
        control.setTextColor(tokens.getTextPrimaryColor());
        control.setTrackTintList(new ColorStateList(states,
                new int[]{accent, tokens.getSurfaceVariantColor()}));
        control.setThumbTintList(new ColorStateList(states,
                new int[]{SettingsControls.onAccent(accent), tokens.getIconSecondaryColor()}));
    }
}
