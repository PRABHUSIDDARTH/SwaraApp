package com.psthetech.swara.ui.lyrics;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class EmbeddedLyricsTest {
    @Test public void readsUnsynchronizedUtf8Lyrics() throws IOException {
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(payload)) {
            out.write(new byte[] {3, 'e', 'n', 'g', 0});
            out.write("First line\nCafé".getBytes(StandardCharsets.UTF_8));
        }
        Lyrics lyrics = readTag("USLT", payload);
        assertFalse(lyrics.timed);
        assertEquals("Café", lyrics.lines.get(1).text);
    }

    @Test public void readsMillisecondWordTimingAndSplitsLineBreaks() throws IOException {
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(payload)) {
            out.write(new byte[] {3, 'e', 'n', 'g', 2, 1, 0});
            segment(out, "One", 1100);
            segment(out, " two", 1450);
            segment(out, "\nSecond line", 2500);
        }
        Lyrics lyrics = readTag("SYLT", payload);
        assertTrue(lyrics.timed);
        assertEquals("One two", lyrics.lines.get(0).text);
        assertEquals(0, lyrics.activeWord(0, 1449, 0));
        assertEquals(1, lyrics.activeWord(0, 1450, 0));
        assertEquals("Second line", lyrics.lines.get(1).text);
        assertEquals(2500, lyrics.lines.get(1).timeMs);
    }

    @Test public void ignoresMpegFrameTimestampsWithoutAFrameClock() throws IOException {
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(payload)) {
            out.write(new byte[] {3, 'e', 'n', 'g', 1, 1, 0});
            segment(out, "One", 120);
        }
        assertNull(readTag("SYLT", payload));
    }

    private static void segment(DataOutputStream out, String text, int time) throws IOException {
        out.write(text.getBytes(StandardCharsets.UTF_8));
        out.writeByte(0);
        out.writeInt(time);
    }

    private static Lyrics readTag(String frame, ByteArrayOutputStream payload) throws IOException {
        ByteArrayOutputStream tag = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(tag)) {
            out.writeBytes("ID3");
            out.write(new byte[] {3, 0, 0});
            int size = payload.size() + 10;
            for (int shift = 21; shift >= 0; shift -= 7) out.writeByte((size >> shift) & 0x7f);
            out.writeBytes(frame);
            out.writeInt(payload.size());
            out.writeShort(0);
            payload.writeTo(out);
        }
        return EmbeddedLyrics.read(new ByteArrayInputStream(tag.toByteArray()));
    }
}
