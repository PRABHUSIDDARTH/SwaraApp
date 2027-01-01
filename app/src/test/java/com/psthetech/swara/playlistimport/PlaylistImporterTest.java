package com.psthetech.swara.playlistimport;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.psthetech.swara.playlistimport.PlaylistImporter.Entry;
import com.psthetech.swara.playlistimport.PlaylistImporter.Match;
import com.psthetech.swara.playlistimport.PlaylistImporter.Track;

import org.junit.Test;

import java.io.IOException;
import java.io.StringReader;
import java.util.List;

public class PlaylistImporterTest {
    @Test
    public void m3uBOMAndExtendedInfoPreserveOrderAndRepeatedOccurrences() throws IOException {
        List<Entry> entries = parse("mix.M3U8", "\uFEFF#EXTM3U\r\n"
                + "#EXTINF:183.5,Nilüfer Yanya - midnight sun\r\n"
                + ".\\Music\\midnight sun.flac\r\n"
                + "# comment\r\n"
                + ".\\Music\\midnight sun.flac\r\n"
                + "#EXTINF:-1,Theme\r\ndifferent/root/Theme.flac\r\n"
                + "missing.flac");

        assertEquals(4, entries.size());
        assertEquals("midnight sun", entries.get(0).title);
        assertEquals("Nilüfer Yanya", entries.get(0).artist);
        assertEquals(183_500, entries.get(0).durationMs);
        assertEquals(entries.get(0).path, entries.get(1).path);
        assertEquals("", entries.get(1).title);
        assertEquals(-1, entries.get(1).durationMs);

        List<Match> matches = PlaylistImporter.match(entries, List.of(
                track(1, "midnight sun", "Nilüfer Yanya", "PAINLESS", 183_500,
                        "/storage/Music/midnight sun.flac"),
                track(2, "Theme", "Artist", "Album 1", 150_000, "/storage/one/Theme.flac"),
                track(3, "Theme", "Artist", "Album 2", 160_000, "/storage/two/Theme.flac")));
        assertEquals(1, matches.get(0).selected.id);
        assertEquals(1, matches.get(1).selected.id);
        assertNull(matches.get(2).selected);
        assertEquals(2, matches.get(2).candidates.size());
        assertNull(matches.get(3).selected);
        assertTrue(matches.get(3).candidates.isEmpty());
    }

    @Test
    public void csvHandlesHeadersQuotedCommasEscapedQuotesAndMultilineValues() throws IOException {
        List<Entry> entries = parse("mix.csv", "\uFEFFALBUM,Title,Artist,duration_ms\r\n"
                + "\"Album, Vol. 1\",\"Song \"\"Name\"\"\",\"Artist\r\nName\",123456\r\n"
                + ",Second,,invalid\r\n");

        assertEquals(2, entries.size());
        assertEquals("Album, Vol. 1", entries.get(0).album);
        assertEquals("Song \"Name\"", entries.get(0).title);
        assertEquals("Artist\r\nName", entries.get(0).artist);
        assertEquals(123_456, entries.get(0).durationMs);
        assertEquals("Second", entries.get(1).title);
        assertEquals(-1, entries.get(1).durationMs);
    }

    @Test(expected = IOException.class)
    public void csvRequiresATitleOrPathHeader() throws IOException {
        parse("mix.csv", "album,artist\nRecord,Artist");
    }

    @Test(expected = IOException.class)
    public void csvRejectsUnterminatedQuotes() throws IOException {
        parse("mix.csv", "title\n\"Incomplete");
    }

    @Test(expected = PlaylistImporter.PlaylistTooLargeException.class)
    public void stopsReadingAnOversizedLine() throws IOException {
        StringBuilder content = new StringBuilder(2_000_001);
        for (int i = 0; i < 2_000_001; i++) content.append('a');
        parse("mix.m3u", content.toString());
    }

    @Test(expected = PlaylistImporter.PlaylistTooLargeException.class)
    public void rejectsTooManyEntries() throws IOException {
        StringBuilder content = new StringBuilder();
        for (int i = 0; i < 10_001; i++) content.append("track.mp3\n");
        parse("mix.m3u", content.toString());
    }

    @Test
    public void exactLocalPathWinsAndFileUrisDecodeEscapedCharacters() throws IOException {
        List<Entry> entries = parse("mix.csv", "path,title\n"
                + "file:///storage/A%20song.flac,Wrong title\nstorage/A song.flac,Wrong title");
        Track actual = track(1, "A song", "", "", 0, "/storage/A song.flac", "A song.flac");
        Track other = track(2, "Wrong title", "", "", 0, "/other/A song.flac");

        List<Match> matches = PlaylistImporter.match(entries, List.of(actual, other));

        assertEquals(actual, matches.get(0).selected);
        assertEquals(actual, matches.get(1).selected);
        assertEquals(1, matches.get(0).candidates.size());
    }

    @Test
    public void artistAlbumAndDurationDisambiguateTitleCollisions() throws IOException {
        List<Entry> entries = parse("mix.csv", "title,artist,album,duration_ms\n"
                + "Theme,Artist,Live,100000\nTheme,Artist,Studio,\nTheme,Other,,\nTheme,,,\n"
                + "Theme,Unindexed,,");
        Track studio = track(1, "Theme", "Artist", "Studio", 100_000);
        Track live = track(2, "Theme", "Artist", "Live", 100_000);
        Track alternate = track(3, "Theme", "Artist", "Live", 101_000);
        Track sameTitle = track(4, "Theme", "Other", "Live", 100_000);

        List<Match> matches = PlaylistImporter.match(entries,
                List.of(studio, live, alternate, sameTitle));

        assertEquals(live, matches.get(0).selected);
        assertEquals(studio, matches.get(1).selected);
        assertEquals(sameTitle, matches.get(2).selected);
        assertNull(matches.get(3).selected);
        assertEquals(4, matches.get(3).candidates.size());
        assertNull(matches.get(4).selected);
        assertTrue(matches.get(4).candidates.isEmpty());
    }

    @Test
    public void urlsAndEscapingPathsDoNotMatchLocalBasenames() throws IOException {
        List<Entry> entries = parse("mix.m3u", "https://example.invalid/Theme.flac\n"
                + "//example.invalid/Theme.flac\nfile://example.invalid/Theme.flac\n"
                + "../Theme.flac\n#EXTINF:-1,Theme\nhttps://example.invalid/Theme.flac");

        Track local = track(1, "Theme", "", "", 0, "/storage/Theme.flac");
        List<Match> matches = PlaylistImporter.match(entries, List.of(local));

        for (Match match : matches.subList(0, 4)) {
            assertNull(match.selected);
            assertTrue(match.candidates.isEmpty());
        }
        assertEquals(local, matches.get(4).selected);
    }

    @Test
    public void matchesContentUriOnlyWhenTheIndexedTextMatches() throws IOException {
        String uri = "content://media/external/audio/media/42";
        List<Entry> entries = parse("mix.m3u", uri + "\ncontent://other/audio/media/42");
        Track local = track(42, "Theme", "", "", 0, uri, "/storage/42");

        List<Match> matches = PlaylistImporter.match(entries, List.of(local));

        assertEquals(local, matches.get(0).selected);
        assertTrue(matches.get(1).candidates.isEmpty());
    }

    private static List<Entry> parse(String filename, String content) throws IOException {
        return PlaylistImporter.parse(new StringReader(content), filename);
    }

    private static Track track(long id, String title, String artist, String album, long durationMs,
            String... paths) {
        return new Track(id, title, artist, album, durationMs, List.of(paths));
    }
}
