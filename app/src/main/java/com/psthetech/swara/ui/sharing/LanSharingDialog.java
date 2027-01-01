package com.psthetech.swara.ui.sharing;

import android.content.Context;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.format.Formatter;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.AppCompatEditText;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.psthetech.swara.R;
import com.psthetech.swara.SwaraApplication;
import com.psthetech.swara.lan.LanLibrary;
import com.psthetech.swara.ui.theme.DesignTokens;
import com.psthetech.swara.ui.theme.MorphismThemeManager;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public final class LanSharingDialog {
    private final Context context;
    private final Context app;
    private final com.psthetech.swara.ui.viewmodel.PlaybackViewModel playback;
    private final Runnable chooseFolder;
    private final AlertDialog dialog;
    private final TextView status;
    private final Handler main = new Handler(Looper.getMainLooper());
    private AlertDialog child;
    private DownloadSession download;
    private Consumer<Uri> folderResult;
    private final androidx.lifecycle.Observer<PhoneSharingService.State> sharingObserver = this::updateSharing;
    private boolean showCodeWhenReady;
    private boolean openingBatterySettings;
    private static LanLibrary.Peer connectedPc;
    private static volatile boolean transferringOffline;
    private final java.util.Map<String, Long> catalogDurations = new java.util.HashMap<>();
    private boolean catalogDetailsLoading;
    private boolean catalogDetailsLoaded;

    public static boolean canPlayOnPc(com.psthetech.swara.ui.viewmodel.PlaybackViewModel playback) {
        var remote = playback.currentSharedTrack();
        var song = playback.getCurrentSong().getValue();
        return (remote != null && remote.peer.supportsOutput())
                || (connectedPc != null && PhoneSharingService.isSharing() && song != null && song.getId() > 0);
    }

    public static void playOnPc(com.psthetech.swara.ui.viewmodel.PlaybackViewModel playback,
                                java.util.function.Consumer<Boolean> done) {
        var remote = playback.currentSharedTrack();
        var song = playback.getCurrentSong().getValue();
        var target = connectedPc;
        long position = playback.getCurrentPositionMs().getValue() == null
                ? 0 : playback.getCurrentPositionMs().getValue();
        LanLibrary.OutputGrant grant = remote == null && song != null && song.getId() > 0
                ? PhoneSharingService.outputGrant(song.getId(), song.getTitle()) : null;
        SwaraApplication.getInstance().getIoExecutor().execute(() -> {
            boolean success = false;
            try {
                if (remote != null && remote.peer.supportsOutput()) {
                    success = remote.peer.playOnSource(remote.song, position);
                } else if (target != null && grant != null) {
                    success = target.playFrom(grant, position);
                }
            } catch (IOException ignored) { }
            boolean accepted = success;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (accepted && (remote != null ? playback.currentSharedTrack() == remote
                        : playback.getCurrentSong().getValue() == song)) playback.pause();
                done.accept(accepted);
            });
        });
    }
    private boolean closed;
    private int operation;

    public LanSharingDialog(Context context, com.psthetech.swara.ui.viewmodel.PlaybackViewModel playback,
                            Runnable chooseFolder) {
        this.context = context;
        this.app = context.getApplicationContext();
        this.playback = playback;
        this.chooseFolder = chooseFolder;
        MaterialAlertDialogBuilder builder = MorphismThemeManager.createDialogBuilder(context);
        status = new TextView(builder.getContext());
        int horizontalPadding = getPixels(24);
        int verticalPadding = getPixels(16);
        status.setPaddingRelative(horizontalPadding, verticalPadding, horizontalPadding, verticalPadding);
        status.setText(R.string.lan_description);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        applyBodyColor(status);
        dialog = builder
                .setTitle(R.string.lan_title)
                .setView(status)
                .setPositiveButton(R.string.lan_share_phone, null)
                .setNeutralButton(R.string.lan_browse_pc, null)
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.setOnDismissListener(ignored -> close());
    }

    public void show() {
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            PhoneSharingService.State state = PhoneSharingService.state().getValue();
            if (state != null && state.phase == PhoneSharingService.Phase.SHARING) showPairingCode(state);
            else chooseAddress();
        });
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view -> browsePc());
        PhoneSharingService.state().observeForever(sharingObserver);
    }

    public void close() {
        if (closed) return;
        closed = true;
        folderResult = null;
        if (download != null) download.cancel(false);
        PhoneSharingService.state().removeObserver(sharingObserver);
        if (child != null) child.dismiss();
        if (dialog.isShowing()) dialog.dismiss();
    }

    public boolean shouldKeepOpenOnStop() {
        return folderResult != null || openingBatterySettings || download != null;
    }

    public void onReturnToSettings() {
        if (!openingBatterySettings) return;
        openingBatterySettings = false;
        PhoneSharingService.State state = PhoneSharingService.state().getValue();
        if (!closed && state != null && state.phase == PhoneSharingService.Phase.SHARING) {
            if (child != null) child.dismiss();
            showPairingCode(state);
        }
    }

    public void onDownloadFolderSelected(Uri folder) {
        Consumer<Uri> selection = folderResult;
        folderResult = null;
        if (!closed && selection != null) selection.accept(folder);
    }

    private void chooseAddress() {
        try {
            List<String> addresses = LanLibrary.localAddresses();
            if (addresses.isEmpty()) {
                status.setText(R.string.lan_join_network);
                return;
            }
            child = MorphismThemeManager.createDialogBuilder(context).setTitle(R.string.lan_address)
                    .setItems(addresses.toArray(new String[0]), (ignored, index) -> startServer(addresses.get(index)))
                    .show();
        } catch (IOException e) {
            status.setText(R.string.lan_error);
        }
    }

    private void startServer(String address) {
        showCodeWhenReady = true;
        try {
            PhoneSharingService.start(context, address);
        } catch (RuntimeException e) {
            showCodeWhenReady = false;
            status.setText(R.string.lan_error);
        }
    }

    private void openBatterySettings() {
        openingBatterySettings = true;
        try {
            context.startActivity(new android.content.Intent(
                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:" + app.getPackageName())));
            android.widget.Toast.makeText(context, R.string.lan_battery_hint,
                    android.widget.Toast.LENGTH_LONG).show();
        } catch (android.content.ActivityNotFoundException ignored) {
            openingBatterySettings = false;
        }
    }

    private void updateSharing(PhoneSharingService.State state) {
        if (closed) return;
        boolean sharing = state.phase == PhoneSharingService.Phase.SHARING;
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText(sharing ? R.string.lan_show_code : R.string.lan_share_phone);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(state.phase != PhoneSharingService.Phase.STARTING);
        switch (state.phase) {
            case STARTING: status.setText(R.string.lan_loading); break;
            case SHARING:
                status.setText(R.string.lan_sharing);
                if (showCodeWhenReady) showPairingCode(state);
                break;
            case FAILED: status.setText(R.string.lan_error); break;
            default: status.setText(R.string.lan_description);
        }
        if (state.phase != PhoneSharingService.Phase.STARTING) showCodeWhenReady = false;
    }

    private void showPairingCode(PhoneSharingService.State state) {
        MaterialAlertDialogBuilder builder = MorphismThemeManager.createDialogBuilder(context);
        LinearLayout content = new LinearLayout(builder.getContext());
        content.setOrientation(LinearLayout.VERTICAL);
        int padding = getPixels(24);
        content.setPaddingRelative(padding, getPixels(8), padding, getPixels(8));
        TextView pairing = new TextView(builder.getContext());
        pairing.setText(context.getString(R.string.lan_pair_details, state.address, state.code));
        pairing.setTextIsSelectable(true);
        applyBodyColor(pairing);
        content.addView(pairing);
        var power = app.getSystemService(android.os.PowerManager.class);
        if (power != null && !power.isIgnoringBatteryOptimizations(app.getPackageName())) {
            var battery = new com.google.android.material.button.MaterialButton(builder.getContext(), null,
                    com.google.android.material.R.attr.materialButtonOutlinedStyle);
            battery.setText(R.string.lan_battery_settings);
            battery.setOnClickListener(view -> openBatterySettings());
            content.addView(battery);
        }
        child = builder.setTitle(R.string.lan_show_code)
                .setView(content)
                .setNeutralButton(R.string.lan_forget_computers, (d, w) -> confirmForgetComputers())
                .setNegativeButton(R.string.lan_stop_sharing, (d, w) -> PhoneSharingService.stop(context))
                .setPositiveButton(android.R.string.ok, null).show();
    }

    private void confirmForgetComputers() {
        child = MorphismThemeManager.createDialogBuilder(context)
                .setTitle(R.string.lan_forget_computers)
                .setMessage(R.string.lan_forget_computers_confirm)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.lan_forget_computers, (d, w) -> {
                    AndroidSharingIdentity.forgetComputers(app);
                    PhoneSharingService.stop(context);
                }).show();
    }

    private void browsePc() {
        LanLibrary.Peer peer = connectedPc;
        if (peer == null) {
            enterPairingCode();
            return;
        }
        child = MorphismThemeManager.createDialogBuilder(context).setTitle(R.string.lan_browse_pc)
                .setPositiveButton(R.string.lan_pc_library, (dialog, which) -> loadCatalog(null, null, null, null))
                .setNeutralButton(R.string.lan_pair_again, (dialog, which) -> enterPairingCode())
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void enterPairingCode() {
        MaterialAlertDialogBuilder builder = MorphismThemeManager.createDialogBuilder(context);
        Context dialogContext = builder.getContext();
        LinearLayout fields = new LinearLayout(dialogContext);
        fields.setOrientation(LinearLayout.VERTICAL);
        int padding = getPixels(24);
        fields.setPaddingRelative(padding, 0, padding, 0);
        EditText address = pairingField(dialogContext);
        address.setSingleLine();
        address.setHint(R.string.lan_address_hint);
        address.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        fields.addView(address);
        EditText code = pairingField(dialogContext);
        code.setSingleLine();
        code.setHint(R.string.lan_code_hint);
        code.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        code.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(8)});
        fields.addView(code);
        TextView connectionStatus = new TextView(dialogContext);
        connectionStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        applyBodyColor(connectionStatus);
        fields.addView(connectionStatus);
        AlertDialog pairingDialog = builder.setTitle(R.string.lan_browse_pc).setView(fields)
                .setPositiveButton(R.string.lan_connect, null)
                .setNegativeButton(android.R.string.cancel, null).show();
        child = pairingDialog;
        pairingDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            String host = address.getText().toString().trim();
            String digits = code.getText().toString();
            if (!LanLibrary.Peer.isValidAddress(host)) {
                address.setError(context.getString(R.string.lan_address_invalid));
                address.requestFocus();
                return;
            }
            if (!digits.matches("[0-9]{8}")) {
                code.setError(context.getString(R.string.lan_code_invalid));
                code.requestFocus();
                return;
            }
            button.setEnabled(false);
            address.setEnabled(false);
            code.setEnabled(false);
            connectionStatus.setText(R.string.lan_loading);
            loadCatalog(host, digits, pairingDialog, () -> {
                button.setEnabled(true);
                address.setEnabled(true);
                code.setEnabled(true);
                connectionStatus.setText(R.string.lan_pair_retry);
            });
        });
    }

    private int getPixels(int dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    private static void applyBodyColor(TextView text) {
        DesignTokens tokens = MorphismThemeManager.getInstance().getCurrentTokens();
        if (tokens != null) text.setTextColor(tokens.getDialogTextColor());
    }

    private static EditText pairingField(Context context) {
        AppCompatEditText field = new AppCompatEditText(context);
        DesignTokens tokens = MorphismThemeManager.getInstance().getCurrentTokens();
        if (tokens != null) {
            field.setTextColor(tokens.getDialogTextColor());
            field.setHintTextColor(tokens.getDialogSecondaryTextColor());
            field.setBackgroundTintList(new ColorStateList(
                    new int[][]{{android.R.attr.state_focused}, {}},
                    new int[]{tokens.getReadableAccentColor(), tokens.getIconSecondaryColor()}));
        }
        return field;
    }

    private void loadCatalog(String address, String code, AlertDialog pairingDialog, Runnable onPairingFailure) {
        int request = ++operation;
        LanLibrary.Peer saved = connectedPc;
        if (pairingDialog == null) status.setText(R.string.lan_loading);
        SwaraApplication.getInstance().getIoExecutor().execute(() -> {
            try {
                LanLibrary.Peer peer = address == null ? saved : LanLibrary.Peer.pair(address, code);
                if (peer == null) return;
                List<LanLibrary.Track> tracks = peer.list();
                LanTransferRecovery recovered = null;
                if (!transferringOffline) {
                    try {
                        recovered = LanTransferRecovery.restore(app, peer);
                    } catch (IOException | RuntimeException failure) {
                        android.util.Log.w("LanSharingDialog", "Could not check the previous transfer");
                    }
                }
                LanTransferRecovery recovery = recovered;
                main.post(() -> {
                    if (closed || operation != request) return;
                    if (pairingDialog != null) {
                        if (!pairingDialog.isShowing()) return;
                        pairingDialog.dismiss();
                    }
                    connectedPc = peer;
                    if (recovery == null || transferringOffline) showTracks(peer, tracks, false);
                    else offerRecovery(peer, tracks, recovery);
                });
            } catch (Exception e) {
                if (pairingDialog == null) {
                    showError(request);
                } else {
                    main.post(() -> {
                        if (!closed && operation == request && pairingDialog.isShowing()) onPairingFailure.run();
                    });
                }
            }
        });
    }

    private void offerRecovery(LanLibrary.Peer peer, List<LanLibrary.Track> catalog, LanTransferRecovery recovery) {
        List<LanLibrary.Track> remaining = recovery.match(catalog);
        Runnable back = () -> showTracks(peer, catalog, false);
        boolean completeMatch = remaining.size() == recovery.remainingCount();
        MaterialAlertDialogBuilder builder = MorphismThemeManager.createDialogBuilder(context)
                .setTitle(R.string.lan_recovery_title)
                .setMessage(completeMatch ? context.getResources().getQuantityString(R.plurals.lan_recovery_message,
                        remaining.size(), remaining.size()) : context.getString(R.string.lan_recovery_changed))
                .setNegativeButton(R.string.lan_recovery_later, (dialog, which) -> back.run())
                .setNeutralButton(R.string.lan_recovery_discard, (dialog, which) -> {
                    try {
                        recovery.discard();
                        back.run();
                    } catch (IOException failure) {
                        status.setText(R.string.lan_recovery_error);
                    }
                });
        if (completeMatch) builder.setPositiveButton(R.string.lan_download_retry, (dialog, which) ->
                chooseDownloadDestination(peer, remaining, back, back));
        child = builder.show();
    }

    private void showTracks(LanLibrary.Peer peer, List<LanLibrary.Track> tracks, boolean recommendations) {
        if (tracks.isEmpty()) {
            status.setText(recommendations ? R.string.lan_no_recommendations : R.string.lan_no_tracks);
            return;
        }
        status.setText(R.string.lan_description);
        if (recommendations) {
            child = MorphismThemeManager.createDialogBuilder(context)
                    .setTitle(R.string.lan_find_similar)
                    .setItems(tracks.stream().map(track -> track.title).toArray(String[]::new),
                            (dialog, index) -> fetch(peer, tracks.get(index)))
                    .setNegativeButton(android.R.string.cancel, null).show();
            return;
        }
        showCatalog(peer, tracks, null);
    }

    private void showCatalog(LanLibrary.Peer peer, List<LanLibrary.Track> tracks, boolean[] checked) {
        boolean picking = checked != null;
        Runnable back = () -> showTracks(peer, tracks, false);
        MaterialAlertDialogBuilder builder = MorphismThemeManager.createDialogBuilder(context);
        Context themed = builder.getContext();
        LinearLayout body = new LinearLayout(themed);
        body.setOrientation(LinearLayout.VERTICAL);
        int padding = getPixels(24);
        body.setPaddingRelative(padding, 0, padding, 0);
        EditText query = pairingField(themed);
        query.setSingleLine();
        query.setHint(R.string.lan_catalog_search);
        query.setMinHeight(getPixels(48));
        body.addView(query);
        android.widget.FrameLayout results = new android.widget.FrameLayout(themed);
        int height = Math.max(90, Math.min(360, context.getResources().getConfiguration().screenHeightDp / 2));
        body.addView(results, new LinearLayout.LayoutParams(-1, getPixels(height)));
        android.widget.ListView list = new android.widget.ListView(themed);
        results.addView(list, new android.widget.FrameLayout.LayoutParams(-1, -1));
        TextView empty = new TextView(themed);
        empty.setGravity(android.view.Gravity.CENTER);
        empty.setText(R.string.lan_catalog_no_match);
        applyBodyColor(empty);
        results.addView(empty, new android.widget.FrameLayout.LayoutParams(-1, -1));
        list.setEmptyView(empty);

        List<Integer> indices = new ArrayList<>();
        android.widget.ArrayAdapter<String> rows = new android.widget.ArrayAdapter<>(themed,
                picking ? android.R.layout.simple_list_item_multiple_choice : android.R.layout.simple_list_item_1);
        rows.setNotifyOnChange(false);
        list.setChoiceMode(picking ? android.widget.ListView.CHOICE_MODE_MULTIPLE : android.widget.ListView.CHOICE_MODE_NONE);
        list.setAdapter(rows);
        builder.setTitle(picking ? R.string.lan_download_select_tracks : R.string.lan_browse_pc)
                .setView(body).setNegativeButton(android.R.string.cancel, (dialog, which) -> {
                    if (picking) back.run();
                });
        if (picking) {
            builder.setPositiveButton(R.string.lan_keep_offline, (dialog, which) -> {
                List<LanLibrary.Track> selected = new ArrayList<>();
                for (int i = 0; i < tracks.size(); i++) if (checked[i]) selected.add(tracks.get(i));
                chooseDownloadDestination(peer, selected, () -> showCatalog(peer, tracks, checked), back);
            }).setOnCancelListener(dialog -> back.run());
        } else {
            builder.setNeutralButton(R.string.lan_download_select_tracks,
                    (dialog, which) -> showCatalog(peer, tracks, new boolean[tracks.size()]));
        }
        AlertDialog catalog = builder.create();
        catalog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        catalog.show();
        child = catalog;
        Runnable filter = () -> {
            String term = query.getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
            indices.clear();
            rows.clear();
            list.clearChoices();
            for (int i = 0; i < tracks.size(); i++) {
                if (!tracks.get(i).title.toLowerCase(java.util.Locale.ROOT).contains(term)) continue;
                indices.add(i);
                LanLibrary.Track track = tracks.get(i);
                Long duration = catalogDurations.get(track.id);
                String label = track.title;
                if (duration != null && duration > 0) {
                    label += " · " + android.text.format.DateUtils.formatElapsedTime(duration / 1000);
                }
                rows.add(label);
            }
            rows.notifyDataSetChanged();
            if (picking) {
                for (int i = 0; i < indices.size(); i++) list.setItemChecked(i, checked[indices.get(i)]);
            }
            list.setSelection(0);
        };
        filter.run();
        query.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { filter.run(); }
            @Override public void afterTextChanged(android.text.Editable text) {}
        });
        loadCatalogDurations(peer, catalog, filter);
        if (picking) catalog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(hasSelection(checked));
        list.setOnItemClickListener((parent, row, position, id) -> {
            int index = indices.get(position);
            if (picking) {
                checked[index] = list.isItemChecked(position);
                catalog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(hasSelection(checked));
            } else {
                catalog.dismiss();
                showTrackActions(peer, tracks.get(index), back);
            }
        });
    }

    private void loadCatalogDurations(LanLibrary.Peer peer, AlertDialog catalog, Runnable refresh) {
        if (catalogDetailsLoading || catalogDetailsLoaded) return;
        catalogDetailsLoading = true;
        SwaraApplication.getInstance().getIoExecutor().execute(() -> {
            java.util.Map<String, Long> durations = new java.util.HashMap<>();
            try {
                org.json.JSONObject details = new org.json.JSONObject(peer.details());
                java.util.Iterator<String> ids = details.keys();
                while (ids.hasNext()) {
                    String id = ids.next();
                    org.json.JSONArray values = details.optJSONArray(id);
                    if (values != null && values.length() >= 3) durations.put(id, values.optLong(2));
                }
            } catch (IOException | org.json.JSONException ignored) {
                // Older peers can omit details; their title-only catalog remains usable.
            }
            main.post(() -> {
                catalogDetailsLoading = false;
                catalogDetailsLoaded = true;
                catalogDurations.putAll(durations);
                if (closed || child != catalog || !catalog.isShowing()) return;
                refresh.run();
            });
        });
    }

    private boolean hasSelection(boolean[] checked) {
        for (boolean selected : checked) {
            if (selected) return true;
        }
        return false;
    }

    private void showTrackActions(LanLibrary.Peer peer, LanLibrary.Track track, Runnable back) {
        int[] actions = {R.string.lan_play, R.string.lan_keep_offline, R.string.lan_find_similar};
        CharSequence[] labels = new CharSequence[actions.length];
        for (int i = 0; i < actions.length; i++) labels[i] = context.getText(actions[i]);
        child = MorphismThemeManager.createDialogBuilder(context).setTitle(track.title)
                .setItems(labels, (dialog, which) -> {
                    int action = actions[which];
                    if (action == R.string.lan_keep_offline) {
                        chooseDownloadDestination(peer, Collections.singletonList(track), back, back);
                    }
                    else if (action == R.string.lan_find_similar) findSimilar(peer, track);
                    else fetch(peer, track);
                })
                .setNegativeButton(android.R.string.cancel, (dialog, which) -> back.run())
                .setOnCancelListener(dialog -> back.run())
                .show();
    }

    private void chooseDownloadDestination(LanLibrary.Peer peer, List<LanLibrary.Track> tracks,
                                           Runnable cancel, Runnable done) {
        boolean supportsMusicLibrary = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q;
        CharSequence[] destinations = supportsMusicLibrary
                ? new CharSequence[]{context.getText(R.string.lan_save_music), context.getText(R.string.lan_save_folder)}
                : new CharSequence[]{context.getText(R.string.lan_save_folder)};
        child = MorphismThemeManager.createDialogBuilder(context).setTitle(R.string.lan_keep_offline)
                .setItems(destinations, (dialog, which) -> {
                    if (supportsMusicLibrary && which == 0) {
                        startDownload(peer, tracks, null, done);
                        return;
                    }
                    folderResult = folder -> {
                        if (folder == null) cancel.run();
                        else startDownload(peer, tracks, folder, done);
                    };
                    try {
                        chooseFolder.run();
                    } catch (android.content.ActivityNotFoundException e) {
                        folderResult = null;
                        status.setText(R.string.lan_download_no_picker);
                    }
                })
                .setNegativeButton(android.R.string.cancel, (dialog, which) -> cancel.run())
                .setOnCancelListener(dialog -> cancel.run())
                .show();
    }

    private void startDownload(LanLibrary.Peer peer, List<LanLibrary.Track> tracks, Uri folder, Runnable back) {
        if (transferringOffline) {
            status.setText(R.string.lan_recovery_still_running);
            return;
        }
        transferringOffline = true;
        try {
            LanTransferRecovery recovery = LanTransferRecovery.begin(app, peer, tracks);
            download = new DownloadSession(peer, tracks, folder, back, recovery);
            download.advance();
        } catch (IOException failure) {
            transferringOffline = false;
            status.setText(R.string.lan_recovery_error);
        }
    }

    private final class DownloadSession {
        private final LanLibrary.Peer peer;
        private final List<LanLibrary.Track> tracks;
        private final Uri folder;
        private final Runnable back;
        private final LanTransferRecovery recovery;
        private final List<LanLibrary.Track> failures = new ArrayList<>();
        private final TextView bytes;
        private final AlertDialog progress;
        private LanOfflineDownload current;
        private int next;
        private int saved;
        private boolean cancelled;
        private boolean discard;
        private boolean checkpointError;

        DownloadSession(LanLibrary.Peer peer, List<LanLibrary.Track> tracks, Uri folder, Runnable back,
                        LanTransferRecovery recovery) {
            this.peer = peer;
            this.tracks = tracks;
            this.folder = folder;
            this.back = back;
            this.recovery = recovery;
            MaterialAlertDialogBuilder builder = MorphismThemeManager.createDialogBuilder(context);
            Context dialogContext = builder.getContext();
            LinearLayout content = new LinearLayout(dialogContext);
            content.setOrientation(LinearLayout.VERTICAL);
            int padding = getPixels(24);
            content.setPaddingRelative(padding, padding / 2, padding, 0);
            ProgressBar bar = new ProgressBar(dialogContext, null, android.R.attr.progressBarStyleHorizontal);
            bar.setIndeterminate(true);
            DesignTokens tokens = MorphismThemeManager.getInstance().getCurrentTokens();
            if (tokens != null) {
                bar.setIndeterminateTintList(ColorStateList.valueOf(tokens.getReadableAccentColor()));
            }
            content.addView(bar);
            bytes = new TextView(dialogContext);
            bytes.setAccessibilityLiveRegion(TextView.ACCESSIBILITY_LIVE_REGION_POLITE);
            applyBodyColor(bytes);
            content.addView(bytes);
            progress = builder.setTitle(R.string.lan_keep_offline)
                    .setView(content)
                    .setCancelable(false)
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
            child = progress;
            progress.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(view -> cancel(true));
        }

        void cancel(boolean discard) {
            this.discard |= discard;
            cancelled = true;
            if (current != null) current.cancel();
            progress.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
            bytes.setText(R.string.lan_download_cancelling);
        }

        void advance() {
            if (cancelled || checkpointError || next == tracks.size()) {
                finish();
                return;
            }
            LanLibrary.Track track = tracks.get(next++);
            progress.setTitle(tracks.size() == 1 ? track.title : context.getString(
                    R.string.lan_download_track_position, next, tracks.size(), track.title));
            bytes.setText(R.string.lan_download_connecting);
            LanOfflineDownload task = new LanOfflineDownload();
            current = task;
            SwaraApplication.getInstance().getIoExecutor().execute(() -> {
                boolean success = false;
                boolean recorded = true;
                try {
                    task.save(app, peer, track, folder, size -> main.post(() -> {
                        if (!closed && download == this && current == task && !cancelled) {
                            bytes.setText(context.getString(R.string.lan_download_progress,
                                    Formatter.formatShortFileSize(context, size)));
                        }
                    }), uri -> recovery.recordMedia(track, uri));
                    success = true;
                    try {
                        recovery.complete(track);
                    } catch (IOException failure) {
                        recorded = false;
                    }
                } catch (IOException | RuntimeException e) {
                    if (!task.isCancelled()) {
                        android.util.Log.w("LanSharingDialog", "Could not keep shared track offline", e);
                    }
                }
                boolean published = success;
                boolean checkpointSaved = recorded;
                main.post(() -> {
                    if (download != this) return;
                    if (published) saved++;
                    else if (!task.isCancelled()) failures.add(track);
                    checkpointError = !checkpointSaved;
                    current = null;
                    advance();
                });
            });
        }

        private void finish() {
            download = null;
            transferringOffline = false;
            if (discard) {
                try {
                    recovery.discard();
                } catch (IOException failure) {
                    checkpointError = true;
                }
            }
            if (closed) return;
            progress.dismiss();
            if (checkpointError) {
                status.setText(R.string.lan_recovery_error);
                return;
            }
            if (tracks.size() == 1 && (cancelled || failures.isEmpty())) {
                back.run();
                int message = saved == 0 ? R.string.lan_download_cancelled
                        : folder == null ? R.string.lan_download_saved_music : R.string.lan_download_saved_folder;
                android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show();
                return;
            }
            if (tracks.size() > 1 && saved == tracks.size()) {
                back.run();
                android.widget.Toast.makeText(context, context.getString(R.string.lan_download_batch_saved, saved),
                        android.widget.Toast.LENGTH_LONG).show();
                return;
            }
            CharSequence message = tracks.size() == 1 ? context.getText(R.string.lan_download_failed) : summary();
            MaterialAlertDialogBuilder result = MorphismThemeManager.createDialogBuilder(context)
                    .setTitle(tracks.size() == 1 ? tracks.get(0).title : context.getText(R.string.lan_keep_offline))
                    .setMessage(message)
                    .setOnCancelListener(dialog -> back.run());
            if (failures.isEmpty()) {
                result.setPositiveButton(android.R.string.ok, (dialog, which) -> back.run());
            } else {
                result.setPositiveButton(R.string.lan_download_retry, (dialog, which) ->
                        chooseDownloadDestination(peer, failures, back, back));
                result.setNegativeButton(android.R.string.cancel, (dialog, which) -> back.run());
            }
            child = result.show();
        }

        private CharSequence summary() {
            int skipped = tracks.size() - saved - failures.size();
            StringBuilder message = new StringBuilder(context.getString(R.string.lan_download_batch_result,
                    saved, failures.size(), skipped));
            int shown = Math.min(5, failures.size());
            for (int i = 0; i < shown; i++) message.append('\n').append(failures.get(i).title);
            if (shown < failures.size()) {
                message.append('\n').append(context.getString(R.string.lan_download_more_failures,
                        failures.size() - shown));
            }
            return message;
        }
    }

    private void findSimilar(LanLibrary.Peer peer, LanLibrary.Track track) {
        int request = ++operation;
        status.setText(R.string.lan_analyzing);
        SwaraApplication.getInstance().getIoExecutor().execute(() -> {
            try {
                List<LanLibrary.Track> result = peer.similar(track);
                main.post(() -> {
                    if (!closed && operation == request) showTracks(peer, result, true);
                });
            } catch (IOException e) {
                showError(request);
            }
        });
    }

    private void fetch(LanLibrary.Peer peer, LanLibrary.Track track) {
        if (closed) return;
        android.net.Uri uri = SharedAudioDataSource.register(peer, track);
        playback.playSharedTrack(uri, track.title, played -> {
            if (played) {
                close();
            } else {
                SharedAudioDataSource.release(uri);
                if (!closed) status.setText(R.string.lan_error);
            }
        });
    }

    private void showError(int request) {
        main.post(() -> {
            if (!closed && operation == request) status.setText(R.string.lan_error);
        });
    }

}
