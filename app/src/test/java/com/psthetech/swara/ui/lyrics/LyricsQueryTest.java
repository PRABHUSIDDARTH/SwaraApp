package com.psthetech.swara.ui.lyrics;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class LyricsQueryTest {
    @Test public void stripsSiteAndFilmNoiseFromTitles() {
        assertEquals("Vaathi Coming", LyricsQuery.cleanTitle("Vaathi Coming - MassTamilan.dev"));
        assertEquals("Vaathi Coming", LyricsQuery.cleanTitle("Vaathi Coming (From \"Master\")"));
        assertEquals("Vaathi Coming", LyricsQuery.cleanTitle("03 - Vaathi Coming [Isaimini.com]"));
        assertEquals("Vaathi Coming", LyricsQuery.cleanTitle("Vaathi_Coming_128kbps"));
        assertEquals("Kesariya", LyricsQuery.cleanTitle("Kesariya - From \"Brahmastra\""));
    }

    @Test public void keepsRealTitleText() {
        assertEquals("Ennai Konjam (Reprise)", LyricsQuery.cleanTitle("Ennai Konjam (Reprise)"));
        assertEquals("7 Years", LyricsQuery.cleanTitle("7 Years"));
    }

    @Test public void dropsAnEditionWordTheAlbumRepeats() {
        assertEquals("Aeroplane", LyricsQuery.cleanTitle("Aeroplane Indie", "Aeroplane (Indie)"));
        assertEquals("Aeroplane Indie", LyricsQuery.cleanTitle("Aeroplane Indie", "Aeroplane"));
        assertEquals("Indie", LyricsQuery.cleanTitle("Indie", "Aeroplane (Indie)"));
    }

    @Test public void usesTheFirstCreditedArtistAndDropsUnknown() {
        assertEquals("Anirudh Ravichander",
                LyricsQuery.primaryArtist("Anirudh Ravichander, Gana Balachandar"));
        assertEquals("", LyricsQuery.primaryArtist("<unknown>"));
    }

    @Test public void picksTheSyncedRecordOfTheSameRecording() throws JSONException {
        JSONArray results = new JSONArray()
                .put(record("Vaathi Coming", "Someone", 300, "[00:01.00]other length", null))
                .put(record("Vaathi Coming", "Anirudh Ravichander", 231, null, "plain"))
                .put(record("Vaathi Coming", "Anirudh Ravichander", 230, "[00:01.00]synced", "plain"));

        assertEquals("[00:01.00]synced",
                LyricsQuery.pick(results, "Vaathi Coming", "Anirudh Ravichander", 230));
    }

    @Test public void rejectsOtherSongsAndOtherLengths() throws JSONException {
        JSONArray results = new JSONArray()
                .put(record("Vaathi Raid", "Anirudh Ravichander", 230, null, "wrong song"))
                .put(record("Vaathi Coming", "Anirudh Ravichander", 260, null, "wrong cut"));

        assertNull(LyricsQuery.pick(results, "Vaathi Coming", "Anirudh Ravichander", 230));
    }

    @Test public void needsAnArtistMatchWhenTheDurationIsUnknown() throws JSONException {
        JSONArray results = new JSONArray()
                .put(record("Hello", "Adele", 295, null, "adele"));

        assertNull(LyricsQuery.pick(results, "Hello", "Lionel Richie", 0));
        assertEquals("adele", LyricsQuery.pick(results, "Hello", "Adele", 0));
    }

    @Test public void cleansVideoTitlesWithoutDiscardingTrackEditions() {
        assertEquals("Paper Kites", LyricsQuery.searchTitle(
                "Mira Park - Paper Kites | Official Music Video | Blue Roads", "", "Mira Park"));
        assertEquals("Paper Kites", LyricsQuery.searchTitle("Paper Kites (Lyric Video)", "", ""));
        assertEquals("Paper Kites (Acoustic) | Studio Cut", LyricsQuery.searchTitle(
                "Paper Kites (Acoustic) | Studio Cut", "", ""));
    }

    @Test public void offersLyricsForAlternateVersionsAsPlainText() throws JSONException {
        JSONArray results = new JSONArray()
                .put(record("Paper Kites", "Mira Park", 210, "[00:10.00]First line", null))
                .put(record("Paper Kites", "Mira Park", 190, null, null).put("instrumental", true));

        assertNull(LyricsQuery.pick(results, "Paper Kites", "Mira Park", 245));
        assertEquals(1, LyricsQuery.candidates(results).size());
        LyricsQuery.Candidate candidate = LyricsQuery.candidates(results).get(0);
        assertEquals("[00:10.00]First line", candidate.lyricsFor(212));
        assertEquals("First line\n", candidate.lyricsFor(245));
    }

    @Test public void doesNotAutoSelectADifferentArtistsSyncedLyrics() throws JSONException {
        JSONArray results = new JSONArray()
                .put(record("Paper Kites", "Mira Park Tribute", 210, "[00:10.00]Wrong version", null))
                .put(record("Paper Kites", "Mira Park, Arlo Reed", 211, null, "Correct version"));
        assertEquals("Correct version", LyricsQuery.pick(results, "Paper Kites", "Mira Park", 210));
        assertNull(LyricsQuery.pick(results, "Paper Kites", "Other artist", 210));
        assertNull(LyricsQuery.pick(results, "Paper Kites", "", 210));
    }

    private static JSONObject record(String title, String artist, int seconds,
                                     String synced, String plain) throws JSONException {
        return new JSONObject().put("trackName", title).put("artistName", artist)
                .put("duration", seconds)
                .put("syncedLyrics", synced == null ? JSONObject.NULL : synced)
                .put("plainLyrics", plain == null ? JSONObject.NULL : plain);
    }
}
