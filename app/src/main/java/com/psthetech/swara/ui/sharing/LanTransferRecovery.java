package com.psthetech.swara.ui.sharing;

import android.content.Context;
import android.net.Uri;
import android.os.Build;

import com.psthetech.swara.data.repository.TransferJournal;
import com.psthetech.swara.lan.LanLibrary;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Remembers unsaved selections for the same authenticated computer, without pairing credentials. */
final class LanTransferRecovery {
    private final TransferJournal journal;
    private final String peerIdentity;
    private final Map<String, String> remaining;

    private LanTransferRecovery(TransferJournal journal, String peerIdentity, Map<String, String> remaining) {
        this.journal = journal;
        this.peerIdentity = peerIdentity;
        this.remaining = remaining;
    }

    static LanTransferRecovery begin(Context context, LanLibrary.Peer peer, List<LanLibrary.Track> tracks)
            throws IOException {
        return begin(journal(context), peer, tracks);
    }

    static LanTransferRecovery begin(TransferJournal journal, LanLibrary.Peer peer, List<LanLibrary.Track> tracks)
            throws IOException {
        Map<String, String> remaining = new LinkedHashMap<>();
        for (LanLibrary.Track track : tracks) remaining.put(track.id, track.title);
        LanTransferRecovery recovery = new LanTransferRecovery(journal, peer.recoveryIdentity(), remaining);
        recovery.write(null, null);
        return recovery;
    }

    static LanTransferRecovery restore(Context app, LanLibrary.Peer peer) throws IOException {
        return restore(app, peer, journal(app));
    }

    static LanTransferRecovery restore(Context app, LanLibrary.Peer peer, TransferJournal journal) throws IOException {
        JSONObject stored = journal.read();
        if (!peer.recoveryIdentity().equals(stored.optString("peer"))) return null;
        Map<String, String> tracks = new LinkedHashMap<>();
        JSONArray array = stored.optJSONArray("remaining");
        if (array == null) return null;
        for (int i = 0; i < array.length(); i++) {
            JSONObject track = array.optJSONObject(i);
            if (track != null) tracks.put(track.optString("id"), track.optString("title"));
        }
        LanTransferRecovery restored = new LanTransferRecovery(journal, peer.recoveryIdentity(), tracks);
        String pending = stored.optString("media");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !pending.isEmpty()) {
            if (TransferJournal.recoverMedia(app.getContentResolver(), Uri.parse(pending))) {
                tracks.remove(stored.optString("publishing"));
            }
            restored.write(null, null);
        }
        return tracks.isEmpty() ? null : restored;
    }

    int remainingCount() { return remaining.size(); }

    List<LanLibrary.Track> match(List<LanLibrary.Track> catalog) {
        Map<String, LanLibrary.Track> byId = new LinkedHashMap<>();
        for (LanLibrary.Track track : catalog) byId.put(track.id, track);
        List<LanLibrary.Track> found = new ArrayList<>();
        remaining.forEach((id, title) -> {
            LanLibrary.Track track = byId.get(id);
            if (track != null && title.equals(track.title)) found.add(track);
        });
        return found;
    }

    void recordMedia(LanLibrary.Track track, Uri uri) throws IOException { write(track.id, uri); }

    void complete(LanLibrary.Track track) throws IOException {
        remaining.remove(track.id);
        write(null, null);
    }

    void discard() throws IOException { journal.write(new JSONObject()); }

    private void write(String publishing, Uri media) throws IOException {
        try {
            JSONArray tracks = new JSONArray();
            for (Map.Entry<String, String> entry : remaining.entrySet()) {
                tracks.put(new JSONObject().put("id", entry.getKey()).put("title", entry.getValue()));
            }
            JSONObject state = new JSONObject();
            if (tracks.length() > 0) state.put("peer", peerIdentity).put("remaining", tracks);
            if (media != null) state.put("publishing", publishing).put("media", media.toString());
            journal.write(state);
        } catch (JSONException impossible) {
            throw new IOException(impossible);
        }
    }

    private static TransferJournal journal(Context context) { return new TransferJournal(context, "lan-transfer"); }
}
