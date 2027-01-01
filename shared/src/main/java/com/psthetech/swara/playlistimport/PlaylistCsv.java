package com.psthetech.swara.playlistimport;

import java.io.IOException;
import java.io.Writer;
import java.util.List;

/** Metadata-only CSV that can be reimported without the original device's file paths. */
public final class PlaylistCsv {
    private PlaylistCsv() {}

    public static void write(Writer output, List<PlaylistImporter.Entry> entries) throws IOException {
        output.write("title,artist,album,duration_ms\r\n");
        for (PlaylistImporter.Entry entry : entries) {
            field(output, entry.title);
            output.write(',');
            field(output, entry.artist);
            output.write(',');
            field(output, entry.album);
            output.write(',');
            if (entry.durationMs > 0) output.write(Long.toString(entry.durationMs));
            output.write("\r\n");
        }
    }

    private static void field(Writer output, String value) throws IOException {
        output.write('"');
        if (value != null) output.write(value.replace("\"", "\"\""));
        output.write('"');
    }
}
