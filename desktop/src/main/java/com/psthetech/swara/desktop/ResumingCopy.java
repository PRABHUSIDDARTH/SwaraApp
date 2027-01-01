package com.psthetech.swara.desktop;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Copies a song from the phone, reconnecting at the last byte sent when the link drops. */
final class ResumingCopy {
    /** Reconnections allowed in a row without receiving anything. */
    static final int ATTEMPTS = 4;

    interface Source {
        InputStream open(long offset) throws IOException;
    }

    private ResumingCopy() {}

    /** Copies {@code first}, which starts at {@code start}, until {@code end} bytes of the song are reached. */
    static void copy(InputStream first, Source source, long start, long end, OutputStream output) throws IOException {
        InputStream input = first;
        byte[] buffer = new byte[32 * 1024];
        long position = start;
        int failures = 0;
        try {
            while (position < end) {
                int count;
                try {
                    if (input == null) input = source.open(position);
                    count = input.read(buffer, 0, (int) Math.min(buffer.length, end - position));
                    if (count < 0) throw new IOException("The phone ended the song early.");
                } catch (IOException lost) {
                    if (input != null) input.close();
                    input = null;
                    if (++failures > ATTEMPTS) throw lost;
                    continue;
                }
                // A failure here means the player left, so it is not retried.
                output.write(buffer, 0, count);
                position += count;
                failures = 0;
            }
        } finally {
            if (input != null) input.close();
        }
    }
}
