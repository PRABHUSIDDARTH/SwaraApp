package com.psthetech.swara.ui.lyrics;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LyricsTest {
    @Test public void parsesUtf8BomFractionsRepeatedStampsAndUnsortedLines() {
        Lyrics lyrics = Lyrics.parse("\uFEFF[ar:Björk]\r\n[01:01.002]End\r\n"
                + "[00:15.3][00:40:18]Réfrain\r\n[00:01]Start");

        assertTrue(lyrics.timed);
        assertEquals(4, lyrics.lines.size());
        assertEquals(1_000, lyrics.lines.get(0).timeMs);
        assertEquals(15_300, lyrics.lines.get(1).timeMs);
        assertEquals("Réfrain", lyrics.lines.get(2).text);
        assertEquals(40_180, lyrics.lines.get(2).timeMs);
        assertEquals(61_002, lyrics.lines.get(3).timeMs);
    }

    @Test public void appliesFileAndUserOffsetsToLineWordAndSeekTogether() {
        Lyrics lyrics = Lyrics.parse("[offset:+100]\n"
                + "[00:03.00] <00:03.05>First <00:03.18>word\n[00:04]");

        assertEquals(-1, lyrics.activeLine(3_049, 150));
        assertEquals(0, lyrics.activeLine(3_050, 150));
        assertEquals(3_050, lyrics.seekPosition(0, 150));
        assertEquals(-1, lyrics.activeWord(0, 3_099, 150));
        assertEquals(0, lyrics.activeWord(0, 3_100, 150));
        assertEquals(1, lyrics.activeWord(0, 3_230, 150));
        assertEquals(1, lyrics.activeLine(4_050, 150));
        assertEquals("", lyrics.lines.get(1).text);
    }

    @Test public void repeatsWordTimingRelativeToRepeatedLineTimestamp() {
        Lyrics lyrics = Lyrics.parse("[00:03.00][00:06.00]<00:03.00>One <00:03.50>two");

        assertEquals("One two", lyrics.lines.get(1).text);
        assertEquals(0, lyrics.activeWord(1, 6_499, 0));
        assertEquals(1, lyrics.activeWord(1, 6_500, 0));
        assertEquals(4, lyrics.lines.get(1).words.get(1).start);
        assertEquals(7, lyrics.lines.get(1).words.get(1).end);
    }

    @Test public void displaysUnsyncedLinesWithStanzaSpacing() {
        Lyrics lyrics = Lyrics.parse("[ti:Song]\r\nFirst stanza\r\n\r\nதமிழ்\r\n");

        assertFalse(lyrics.timed);
        assertTrue(lyrics.hasText());
        assertEquals(-1, lyrics.activeLine(50_000, 0));
        assertEquals(3, lyrics.lines.size());
        assertEquals("", lyrics.lines.get(1).text);
        assertEquals("தமிழ்", lyrics.lines.get(2).text);
        assertFalse(Lyrics.parse("[ar:Artist]\n[00:04.00]").hasText());
    }

    @Test public void blocksLookupsForTheServerRetryDelay() {
        assertEquals(115_000, LrclibClient.retryDelayMs("115"));
        assertEquals(1_000, LrclibClient.retryDelayMs("0"));
        assertEquals(60_000, LrclibClient.retryDelayMs(null));
        assertEquals(60_000, LrclibClient.retryDelayMs("-1"));
    }
}
