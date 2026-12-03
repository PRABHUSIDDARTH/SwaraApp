package com.psthetech.swara.wrapped;

import android.content.Context;
import android.util.AtomicFile;

import androidx.annotation.NonNull;
import androidx.annotation.WorkerThread;

import com.psthetech.swara.data.db.AppDatabase;
import com.psthetech.swara.data.db.dao.WrappedDao;
import com.psthetech.swara.data.db.entity.ListenDaily;
import com.psthetech.swara.data.db.entity.ListenHourly;
import com.psthetech.swara.data.db.entity.SongSnapshot;
import com.psthetech.swara.lan.ListeningKey;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Listening history exchanged with a paired PC. The PC's copy is kept in its own file and replaced on
 * every sync; the phone's database is never written, so nothing is counted twice.
 */
public final class PeerListening {
    private static final String FILE = "wrapped_peer.json";

    private PeerListening() {}

    /** Stores the PC's history and returns this phone's own history. */
    @WorkerThread
    public static synchronized String exchange(@NonNull Context context, @NonNull String fromPc)
            throws IOException {
        try {
            JSONObject incoming = new JSONObject(fromPc);
            if (incoming.optInt("v") != 1) throw new IOException("Unknown listening format.");
            incoming.getJSONArray("rows");
            incoming.getJSONArray("hours");
            AtomicFile file = file(context);
            FileOutputStream out = file.startWrite();
            try {
                out.write(incoming.toString().getBytes(StandardCharsets.UTF_8));
                file.finishWrite(out);
            } catch (IOException e) {
                file.failWrite(out);
                throw e;
            }
            return export(context);
        } catch (JSONException e) {
            throw new IOException("Invalid listening data.", e);
        }
    }

    private static String export(Context context) throws JSONException {
        WrappedDao dao = AppDatabase.getInstance(context).wrappedDao();
        Map<Long, SongSnapshot> tags = new HashMap<>();
        for (SongSnapshot s : dao.snapshots()) if (s.title != null) tags.put(s.songId, s);
        JSONArray rows = new JSONArray();
        for (ListenDaily r : dao.allDaily()) {
            SongSnapshot song = tags.get(r.songId);
            if (song == null) continue;
            // put() drops a null artist or album.
            rows.put(new JSONObject().put("day", r.day).put("title", song.title)
                    .put("artist", song.artist).put("album", song.album)
                    .put("ms", r.playedMs).put("plays", r.plays));
        }
        JSONArray hours = new JSONArray();
        for (ListenHourly h : dao.allHourly()) {
            hours.put(new JSONObject().put("day", h.day).put("hour", h.hour).put("ms", h.playedMs));
        }
        return new JSONObject().put("v", 1).put("rows", rows).put("hours", hours).toString();
    }

    /**
     * Adds the PC's listening in {@code period} to the engine inputs. Songs are matched by title; a PC-only
     * song gets a negative id of its own.
     */
    @WorkerThread
    static synchronized void merge(@NonNull Context context, @NonNull Period period,
                                   @NonNull List<DailyRow> in, @NonNull List<DailyRow> before,
                                   @NonNull List<HourlyRow> hourly, @NonNull Map<Long, SongInfo> songs) {
        try {
            JSONObject data = new JSONObject(new String(file(context).readFully(), StandardCharsets.UTF_8));
            Map<String, Long> known = new HashMap<>();
            for (SongInfo s : songs.values()) known.put(ListeningKey.of(s.title), s.songId);
            JSONArray rows = data.getJSONArray("rows");
            long nextId = -1000;
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                int day = row.getInt("day");
                if (day > period.end) continue;
                String title = row.getString("title");
                String key = ListeningKey.of(title);
                Long id = known.get(key);
                if (id == null) {
                    id = nextId--;
                    known.put(key, id);
                    songs.put(id, new SongInfo(id, title, null, null, null, -1, day));
                }
                (day < period.start ? before : in).add(
                        new DailyRow(day, id, row.getLong("ms"), row.optInt("plays"), 0, 0, 0, 0));
            }
            JSONArray hours = data.getJSONArray("hours");
            for (int i = 0; i < hours.length(); i++) {
                JSONObject h = hours.getJSONObject(i);
                int day = h.getInt("day");
                if (day >= period.start && day <= period.end) {
                    hourly.add(new HourlyRow(day, h.getInt("hour"), h.getLong("ms")));
                }
            }
        } catch (IOException | JSONException ignored) {
            // No PC has synced yet, or its file is unreadable: show the phone's own numbers.
        }
    }

    private static AtomicFile file(Context context) {
        return new AtomicFile(new File(context.getFilesDir(), FILE));
    }
}
