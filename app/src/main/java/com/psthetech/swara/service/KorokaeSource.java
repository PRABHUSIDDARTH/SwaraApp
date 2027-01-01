package com.psthetech.swara.service;

import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.TransferListener;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * Lets one song's audio be read from another file. The queue keeps the original item, so its id,
 * metadata, position, shuffle order and listen history cannot be disturbed by a swap.
 */
@UnstableApi
final class KorokaeSource implements DataSource.Factory {

    private static final class Swap {
        final Uri original;
        final Uri replacement;

        Swap(Uri original, Uri replacement) {
            this.original = original;
            this.replacement = replacement;
        }
    }

    private final DataSource.Factory upstream;
    @Nullable private volatile Swap swap;

    KorokaeSource(@NonNull DataSource.Factory upstream) {
        this.upstream = upstream;
    }

    /** Applies to sources created from now on; null replacement reads the original again. */
    void set(@Nullable Uri original, @Nullable Uri replacement) {
        swap = original == null || replacement == null ? null : new Swap(original, replacement);
    }

    @Nullable
    Uri replacementFor(@Nullable Uri original) {
        Swap s = swap;
        return s != null && s.original.equals(original) ? s.replacement : null;
    }

    @NonNull
    @Override
    public DataSource createDataSource() {
        return new Source(upstream.createDataSource());
    }

    private final class Source implements DataSource {
        private final DataSource delegate;
        private boolean resolved;
        @Nullable private Uri from;
        @Nullable private Uri to;

        Source(DataSource delegate) {
            this.delegate = delegate;
        }

        @Override
        public long open(@NonNull DataSpec spec) throws IOException {
            if (!resolved) {
                // Fixed for this source's life: a later seek must not mix two files' offsets.
                resolved = true;
                from = spec.uri;
                to = replacementFor(spec.uri);
            }
            return delegate.open(to != null && spec.uri.equals(from) ? spec.withUri(to) : spec);
        }

        @Override
        public int read(@NonNull byte[] buffer, int offset, int length) throws IOException {
            return length == 0 ? 0 : delegate.read(buffer, offset, length);
        }

        @Override
        public void addTransferListener(@NonNull TransferListener listener) {
            delegate.addTransferListener(listener);
        }

        @Nullable
        @Override
        public Uri getUri() {
            return delegate.getUri();
        }

        @NonNull
        @Override
        public Map<String, List<String>> getResponseHeaders() {
            return delegate.getResponseHeaders();
        }

        @Override
        public void close() throws IOException {
            delegate.close();
        }
    }
}
