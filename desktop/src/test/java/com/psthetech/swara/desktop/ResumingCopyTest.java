package com.psthetech.swara.desktop;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class ResumingCopyTest {
    private static final byte[] SONG = "0123456789".getBytes();

    /** Delivers {@code good} bytes from the offset, then drops the connection. */
    private static InputStream broken(long offset, int good) {
        return new InputStream() {
            private int sent;

            @Override public int read() throws IOException {
                if (sent == good) throw new IOException("Connection lost.");
                return SONG[(int) offset + sent++];
            }

            @Override public int read(byte[] b, int off, int len) throws IOException {
                b[off] = (byte) read();
                return 1;
            }
        };
    }

    private static InputStream whole(long offset) {
        return new ByteArrayInputStream(Arrays.copyOfRange(SONG, (int) offset, SONG.length));
    }

    @Test public void resumesFromTheLastByteSent() throws IOException {
        List<Long> offsets = new ArrayList<>();
        var output = new ByteArrayOutputStream();
        ResumingCopy.copy(broken(2, 3), offset -> {
            offsets.add(offset);
            return whole(offset);
        }, 2, SONG.length, output);
        assertArrayEquals("23456789".getBytes(), output.toByteArray());
        assertEquals(List.of(5L), offsets);
    }

    @Test public void givesUpAfterRepeatedFailuresWithoutProgress() {
        int[] opened = {0};
        assertThrows(IOException.class, () -> ResumingCopy.copy(broken(0, 0), offset -> {
            opened[0]++;
            return broken(offset, 0);
        }, 0, 10, new ByteArrayOutputStream()));
        assertEquals(ResumingCopy.ATTEMPTS, opened[0]);
    }

    @Test public void doesNotReconnectWhenThePlayerGoesAway() {
        int[] opened = {0};
        var closed = new OutputStream() {
            @Override public void write(int b) throws IOException { throw new IOException("Player closed."); }
        };
        assertThrows(IOException.class, () -> ResumingCopy.copy(whole(0), offset -> {
            opened[0]++;
            return whole(offset);
        }, 0, 10, closed));
        assertEquals(0, opened[0]);
    }
}
