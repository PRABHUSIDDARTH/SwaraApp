package com.psthetech.swara.ui.lyrics;

import androidx.annotation.OptIn;
import androidx.media3.common.Metadata;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.extractor.metadata.id3.BinaryFrame;
import androidx.media3.extractor.metadata.id3.Id3Decoder;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

@OptIn(markerClass = UnstableApi.class)
final class EmbeddedLyrics {
    private static final int MAX_TAG_BYTES = 16 * 1024 * 1024;

    private EmbeddedLyrics() {}

    static Lyrics read(InputStream in) throws IOException {
        DataInputStream audio = new DataInputStream(in);
        byte[] header = new byte[10];
        audio.readFully(header);
        if (header[0] != 'I' || header[1] != 'D' || header[2] != '3') return null;
        int size = 0;
        for (int i = 6; i < header.length; i++) {
            if (header[i] < 0) return null;
            size = (size << 7) | header[i];
        }
        if (size <= 0 || size > MAX_TAG_BYTES) return null;

        byte[] bytes = Arrays.copyOf(header, header.length + size);
        audio.readFully(bytes, header.length, size);
        Metadata metadata = new Id3Decoder((version, first, second, third, fourth) ->
                (first == 'U' && second == 'S' && third == 'L' && (version == 2 || fourth == 'T'))
                        || (first == 'S' && second == 'Y' && third == 'L' && (version == 2 || fourth == 'T')))
                .decode(bytes, bytes.length);
        if (metadata == null) return null;
        Lyrics plain = null;
        for (int i = 0; i < metadata.length(); i++) {
            if (!(metadata.get(i) instanceof BinaryFrame)) continue;
            BinaryFrame frame = (BinaryFrame) metadata.get(i);
            Lyrics lyrics = frame.id.startsWith("SYL") ? synchronizedLyrics(frame.data)
                    : unsynchronizedLyrics(frame.data);
            if (lyrics == null || !lyrics.hasText()) continue;
            if (lyrics.timed) return lyrics;
            if (plain == null) plain = lyrics;
        }
        return plain;
    }

    private static Lyrics unsynchronizedLyrics(byte[] data) {
        if (data.length < 5) return null;
        Encoding encoding = Encoding.from(data[0]);
        if (encoding == null) return null;
        int start = encoding.terminator(data, 4) + encoding.width;
        if (start >= data.length) return null;
        return Lyrics.parse(encoding.decode(data, start, encoding.terminator(data, start)));
    }

    private static Lyrics synchronizedLyrics(byte[] data) {
        // Timestamp format 2 is milliseconds and content types 0 and 1 are other/lyrics.
        if (data.length < 7 || data[4] != 2 || (data[5] != 0 && data[5] != 1)) return null;
        Encoding encoding = Encoding.from(data[0]);
        if (encoding == null) return null;

        int index = encoding.terminator(data, 6) + encoding.width;
        List<Lyrics.Line> lines = new ArrayList<>();
        List<Lyrics.Word> words = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        long lineTime = 0;
        while (index < data.length) {
            int end = encoding.terminator(data, index);
            int stamp = end + encoding.width;
            if (stamp + 4 > data.length) return null;
            long time = 0;
            for (int i = stamp; i < stamp + 4; i++) time = (time << 8) | (data[i] & 0xff);
            boolean lineBreak = false;
            for (String segment : encoding.decode(data, index, end).split("\\r\\n|\\n|\\r", -1)) {
                if (lineBreak && text.length() > 0) {
                    lines.add(new Lyrics.Line(lineTime, text.toString(), words));
                    text.setLength(0);
                    words.clear();
                }
                if (text.length() == 0) lineTime = time;
                Lyrics.appendSegment(text, words, segment, time);
                lineBreak = true;
            }
            index = stamp + 4;
        }
        if (text.length() > 0) lines.add(new Lyrics.Line(lineTime, text.toString(), words));
        lines.sort(Comparator.comparingLong(line -> line.timeMs));
        return new Lyrics(lines, true, 0);
    }

    private enum Encoding {
        LATIN1(StandardCharsets.ISO_8859_1, 1), UTF16(StandardCharsets.UTF_16, 2),
        UTF16BE(StandardCharsets.UTF_16BE, 2), UTF8(StandardCharsets.UTF_8, 1);

        final Charset charset;
        final int width;

        Encoding(Charset charset, int width) {
            this.charset = charset;
            this.width = width;
        }

        static Encoding from(byte id) {
            return id >= 0 && id <= 3 ? values()[id] : null;
        }

        int terminator(byte[] data, int start) {
            for (int i = start; i + width <= data.length; i += width) {
                if (data[i] == 0 && (width == 1 || data[i + 1] == 0)) return i;
            }
            return data.length;
        }

        String decode(byte[] data, int start, int end) {
            return new String(data, start, end - start, charset);
        }
    }
}
