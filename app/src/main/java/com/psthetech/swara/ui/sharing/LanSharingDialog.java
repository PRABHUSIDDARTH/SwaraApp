package com.psthetech.swara.ui.sharing;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.psthetech.swara.R;
import com.psthetech.swara.SwaraApplication;
import com.psthetech.swara.lan.LanLibrary;
import java.io.IOException;
import java.util.List;

@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public final class LanSharingDialog {
    private final Context context;
    private final Context app;
    private final com.psthetech.swara.ui.viewmodel.PlaybackViewModel playback;
    private final AlertDialog dialog;
    private final TextView status;
    private final Handler main = new Handler(Looper.getMainLooper());
    private AlertDialog child;
    private final androidx.lifecycle.Observer<PhoneSharingService.State> sharingObserver = this::updateSharing;
    private boolean showCodeWhenReady;
    private static LanLibrary.Peer connectedPc;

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

    public LanSharingDialog(Context context, com.psthetech.swara.ui.viewmodel.PlaybackViewModel playback) {
        this.context = context;
        this.app = context.getApplicationContext();
        this.playback = playback;
        status = new TextView(context);
        status.setPadding(36, 24, 36, 24);
        status.setText(R.string.lan_description);
        dialog = new MaterialAlertDialogBuilder(context)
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
        PhoneSharingService.state().removeObserver(sharingObserver);
        if (child != null) child.dismiss();
        if (dialog.isShowing()) dialog.dismiss();
    }

    private void chooseAddress() {
        try {
            List<String> addresses = LanLibrary.localAddresses();
            if (addresses.isEmpty()) {
                status.setText(R.string.lan_join_network);
                return;
            }
            child = new MaterialAlertDialogBuilder(context).setTitle(R.string.lan_address)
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
        child = new MaterialAlertDialogBuilder(context).setTitle(R.string.lan_show_code)
                .setMessage(context.getString(R.string.lan_pair_details, state.address, state.code))
                .setNeutralButton(R.string.lan_stop_sharing, (d, w) -> PhoneSharingService.stop(context))
                .setPositiveButton(android.R.string.ok, null)
                .setNegativeButton("Forget computers", (d, w) -> {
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
        child = new MaterialAlertDialogBuilder(context).setTitle(R.string.lan_browse_pc)
                .setPositiveButton(R.string.lan_pc_library, (dialog, which) -> loadCatalog(null, null))
                .setNeutralButton(R.string.lan_pair_again, (dialog, which) -> enterPairingCode())
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void enterPairingCode() {
        LinearLayout fields = new LinearLayout(context);
        fields.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (24 * context.getResources().getDisplayMetrics().density);
        fields.setPadding(padding, 0, padding, 0);
        EditText address = new EditText(context);
        address.setSingleLine();
        address.setHint(R.string.lan_address_hint);
        address.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        fields.addView(address);
        EditText code = new EditText(context);
        code.setSingleLine();
        code.setHint(R.string.lan_code_hint);
        code.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        code.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(8)});
        fields.addView(code);
        child = new MaterialAlertDialogBuilder(context).setTitle(R.string.lan_browse_pc).setView(fields)
                .setPositiveButton(R.string.lan_connect,
                        (d, w) -> loadCatalog(address.getText().toString(), code.getText().toString()))
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void loadCatalog(String address, String code) {
        int request = ++operation;
        LanLibrary.Peer saved = connectedPc;
        status.setText(R.string.lan_loading);
        SwaraApplication.getInstance().getIoExecutor().execute(() -> {
            try {
                LanLibrary.Peer peer = address == null ? saved : LanLibrary.Peer.pair(address, code);
                if (peer == null) return;
                List<LanLibrary.Track> tracks = peer.list();
                main.post(() -> {
                    if (closed || operation != request) return;
                    connectedPc = peer;
                    showTracks(peer, tracks, false);
                });
            } catch (Exception e) {
                showError(request);
            }
        });
    }

    private void showTracks(LanLibrary.Peer peer, List<LanLibrary.Track> tracks, boolean recommendations) {
        if (tracks.isEmpty()) {
            status.setText(recommendations ? R.string.lan_no_recommendations : R.string.lan_no_tracks);
            return;
        }
        CharSequence[] names = new CharSequence[tracks.size()];
        for (int i = 0; i < tracks.size(); i++) names[i] = tracks.get(i).title;
        status.setText(R.string.lan_description);
        child = new MaterialAlertDialogBuilder(context)
                .setTitle(recommendations ? R.string.lan_find_similar : R.string.lan_browse_pc)
                .setItems(names, (d, i) -> {
                    LanLibrary.Track track = tracks.get(i);
                    if (recommendations) {
                        fetch(peer, track);
                        return;
                    }
                    child = new MaterialAlertDialogBuilder(context).setTitle(track.title)
                            .setPositiveButton(R.string.lan_play, (dialog, which) -> fetch(peer, track))
                            .setNeutralButton(R.string.lan_find_similar, (dialog, which) -> findSimilar(peer, track))
                            .setNegativeButton(android.R.string.cancel, null).show();
                }).setNegativeButton(android.R.string.cancel, null).show();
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
