package com.psthetech.swara.service;

import android.net.Uri;

import androidx.annotation.Nullable;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSourceException;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.TransferListener;

import com.psthetech.swara.ui.sharing.SharedAudioDataSource;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Network fallback for DefaultDataSource; the latter continues to own local routes. */
@UnstableApi
final class PlaybackNetworkDataSource implements DataSource {
    private static final String STREAM_SCHEME = "swara-stream";

    private final StreamRegistry streams;
    private final DataSource lan = new SharedAudioDataSource();
    private final DataSource https = new DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(false)
            .createDataSource();

    @Nullable private DataSource active;
    @Nullable private Uri streamHandle;

    PlaybackNetworkDataSource(StreamRegistry streams) {
        this.streams = streams;
    }

    static boolean isStream(@Nullable MediaItem item) {
        Uri handle = item == null ? null : item.requestMetadata.mediaUri;
        return handle != null && STREAM_SCHEME.equals(handle.getScheme());
    }

    @Override
    public void addTransferListener(TransferListener listener) {
        lan.addTransferListener(listener);
        https.addTransferListener(listener);
    }

    @Override
    public long open(DataSpec spec) throws IOException {
        if ("swara-lan".equals(spec.uri.getScheme())) {
            active = lan;
            return lan.open(spec);
        }

        Uri address = streams.addressOf(spec.uri);
        if (address == null) throw new IOException("Audio source is unavailable.");
        active = https;
        streamHandle = spec.uri;
        try {
            // Keep DataSpec's position and length so the HTTP source can issue byte ranges.
            return https.open(spec.withUri(address));
        } catch (IOException e) {
            throw streamError(e);
        }
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        try {
            return active.read(buffer, offset, length);
        } catch (IOException e) {
            throw active == https ? streamError(e) : e;
        }
    }

    @Override
    @Nullable
    public Uri getUri() {
        return streamHandle != null ? streamHandle : active == null ? null : active.getUri();
    }

    @Override
    public Map<String, List<String>> getResponseHeaders() {
        return active != null ? active.getResponseHeaders() : DataSource.super.getResponseHeaders();
    }

    @Override
    public void close() throws IOException {
        if (active == null) return;
        try {
            active.close();
        } catch (IOException e) {
            throw active == https ? streamError(e) : e;
        } finally {
            active = null;
            streamHandle = null;
        }
    }

    private static DataSourceException streamError(IOException error) {
        int code = error instanceof DataSourceException ? ((DataSourceException) error).reason
                : PlaybackException.ERROR_CODE_IO_UNSPECIFIED;
        // The original HTTP exception can contain the address or a signed query string.
        return new DataSourceException("HTTPS audio request failed.", code);
    }

    static final class StreamRegistry {
        @Nullable private volatile Stream current;

        Uri register(URI address) {
            Uri handle = Uri.parse(STREAM_SCHEME + "://" + UUID.randomUUID());
            current = new Stream(handle, Uri.parse(address.toASCIIString()));
            return handle;
        }

        @Nullable
        Uri addressOf(Uri handle) {
            Stream stream = current;
            return stream != null && stream.handle.equals(handle) ? stream.address : null;
        }

        void releaseIfRemoved(Player player) {
            Stream stream = current;
            if (stream == null) return;
            for (int i = 0; i < player.getMediaItemCount(); i++) {
                MediaItem item = player.getMediaItemAt(i);
                if (stream.handle.equals(item.requestMetadata.mediaUri)) return;
            }
            current = null;
        }

        private static final class Stream {
            final Uri handle;
            final Uri address;

            Stream(Uri handle, Uri address) {
                this.handle = handle;
                this.address = address;
            }
        }
    }
}
