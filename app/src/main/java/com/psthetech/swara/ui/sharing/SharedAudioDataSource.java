package com.psthetech.swara.ui.sharing;

import android.net.Uri;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.BaseDataSource;
import androidx.media3.datasource.DataSpec;
import com.psthetech.swara.lan.LanLibrary;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@UnstableApi
public final class SharedAudioDataSource extends BaseDataSource {
    private static final ConcurrentHashMap<String, Track> TRACKS = new ConcurrentHashMap<>();

    public static final class Track {
        public final LanLibrary.Peer peer;
        public final LanLibrary.Track song;

        Track(LanLibrary.Peer peer, LanLibrary.Track song) {
            this.peer = peer;
            this.song = song;
        }
    }

    public static Uri register(LanLibrary.Peer peer, LanLibrary.Track song) {
        String id = UUID.randomUUID().toString();
        TRACKS.put(id, new Track(peer, song));
        return Uri.parse("swara-lan://" + id);
    }

    @Nullable public static Track lookup(@Nullable Uri uri) {
        return uri == null || !"swara-lan".equals(uri.getScheme()) || uri.getHost() == null
                ? null : TRACKS.get(uri.getHost());
    }

    public static void release(@Nullable Uri uri) {
        if (uri != null && uri.getHost() != null) TRACKS.remove(uri.getHost());
    }

    private Uri uri;
    private LanLibrary.Audio audio;

    public SharedAudioDataSource() { super(true); }

    @Override public long open(DataSpec spec) throws IOException {
        transferInitializing(spec);
        Track track = lookup(spec.uri);
        if (track == null) throw new IOException("The shared source is no longer available.");
        audio = track.peer.open(track.song, spec.position, spec.length);
        uri = spec.uri;
        transferStarted(spec);
        return spec.length != C.LENGTH_UNSET ? spec.length
                : audio.totalLength < 0 ? C.LENGTH_UNSET : Math.max(0, audio.totalLength - spec.position);
    }

    @Override public int read(byte[] buffer, int offset, int length) throws IOException {
        if (audio == null) return C.RESULT_END_OF_INPUT;
        int count = audio.read(buffer, offset, length);
        if (count > 0) bytesTransferred(count);
        return count;
    }

    @Override @Nullable public Uri getUri() { return uri; }

    @Override public void close() throws IOException {
        uri = null;
        if (audio != null) {
            try { audio.close(); }
            finally {
                audio = null;
                transferEnded();
            }
        }
    }
}
