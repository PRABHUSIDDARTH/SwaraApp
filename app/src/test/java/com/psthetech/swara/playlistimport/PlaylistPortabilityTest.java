package com.psthetech.swara.playlistimport;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;
import org.json.JSONObject;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;

public final class PlaylistPortabilityTest {
    @Test
    public void csvRoundTripKeepsQuotesUnicodeAndRepeatedTracks() throws IOException {
        PlaylistImporter.Entry entry = new PlaylistImporter.Entry("Song \"乙\"", "A, B", "Album", "", 130_500);
        StringWriter output = new StringWriter();
        PlaylistCsv.write(output, List.of(entry, entry));

        List<PlaylistImporter.Entry> parsed = PlaylistImporter.parse(new StringReader(output.toString()), "export.csv");
        assertEquals(2, parsed.size());
        for (PlaylistImporter.Entry row : parsed) {
            assertEquals(entry.title, row.title);
            assertEquals(entry.artist, row.artist);
            assertEquals(entry.album, row.album);
            assertEquals(entry.durationMs, row.durationMs);
        }
    }

    @Test
    public void spotifyFilePreservesPlaylistOrderAndOnlyReadsMusicRows() throws IOException {
        String row = "{\"track\":{\"trackName\":\"Dawn\",\"artistName\":\"Arun\",\"albumName\":\"Live\"}}";
        String json = "{\"playlists\":[{\"name\":\"One\",\"items\":[" + row + ","
                + "{\"track\":null,\"episode\":{\"name\":\"Ignore\"}}," + row + "]},"
                + "{\"name\":\"Two\",\"items\":[{\"localTrack\":\"Another Song\"}]}]}";
        List<SpotifyPlaylistFile.Playlist> lists = SpotifyPlaylistFile.read(new StringReader(json), "Liked Songs");
        assertEquals(2, lists.size());
        assertEquals("One", lists.get(0).name);
        assertEquals(2, lists.get(0).entries.size());
        assertEquals("Dawn", lists.get(0).entries.get(1).title);
        assertEquals("Another Song", lists.get(1).entries.get(0).title);

        List<PlaylistImporter.Match> matches = PlaylistImporter.match(lists.get(0).entries, List.of(
                new PlaylistImporter.Track(1, "Dawn", "Arun", "Studio", 120_000, List.of()),
                new PlaylistImporter.Track(2, "Dawn", "Arun", "Live", 140_000, List.of())));
        assertEquals(2, matches.get(0).selected.id);
        assertEquals(2, matches.get(1).selected.id);
    }

    @Test
    public void spotifyLibraryReadsLikedSongsWithoutTreatingUrlsAsFiles() throws IOException {
        String json = "{\"tracks\":[{\"track\":\"Dawn\",\"artist\":\"Arun\",\"album\":\"Live\","
                + "\"uri\":\"spotify:track:123\"}]}";
        List<SpotifyPlaylistFile.Playlist> lists = SpotifyPlaylistFile.read(new StringReader(json), "Liked Songs");
        assertEquals("Liked Songs", lists.get(0).name);
        assertEquals("", lists.get(0).entries.get(0).path);
        assertNull(PlaylistImporter.match(lists.get(0).entries, List.of()).get(0).selected);
    }

    @Test(expected = IOException.class)
    public void deeplyNestedDataFailsBeforeJsonParsing() throws IOException {
        String json = "{\"tracks\":" + "[".repeat(40) + "]".repeat(40) + "}";
        SpotifyPlaylistFile.read(new StringReader(json), "Liked Songs");
    }

    @Test
    public void extractsYouTubePlaylistIdsOnlyFromExpectedHosts() {
        String id = "PLabcdefgh12345";
        assertEquals(id, YouTubePlaylist.playlistId("https://music.youtube.com/playlist?list=" + id + "&si=ignored"));
        assertEquals(id, YouTubePlaylist.playlistId(id));
        assertEquals("", YouTubePlaylist.playlistId("https://music.youtube.com.example.org/playlist?list=" + id));
        assertEquals("", YouTubePlaylist.playlistId("https://music.youtube.com/playlist?list=" + id + "%26key"));
    }

    @Test
    public void retainsYouTubePlaylistOrderAndMusicMetadata() throws Exception {
        JSONObject page = new JSONObject("{\"items\":["
                + "{\"snippet\":{\"title\":\"Light\",\"videoOwnerChannelTitle\":\"Band - Topic\","
                + "\"resourceId\":{\"videoId\":\"0123456789A\"}}},"
                + "{\"snippet\":{\"title\":\"Deleted video\"}},"
                + "{\"snippet\":{\"title\":\"Singer - Dawn\"}}]}");
        List<PlaylistImporter.Entry> entries = YouTubePlaylist.entriesFromPage(page);
        assertEquals(2, entries.size());
        assertEquals("Light", entries.get(0).title);
        assertEquals("Band", entries.get(0).artist);
        assertEquals("https://music.youtube.com/watch?v=0123456789A", entries.get(0).path);
        assertEquals("Dawn", entries.get(1).title);
        assertEquals("Singer", entries.get(1).artist);
    }
}
