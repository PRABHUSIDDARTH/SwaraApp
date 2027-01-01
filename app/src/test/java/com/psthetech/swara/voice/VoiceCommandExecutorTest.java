package com.psthetech.swara.voice;

import static org.junit.Assert.*;

import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.voice.exec.VoiceCommandExecutor;
import com.psthetech.swara.voice.exec.VoiceOutcome;
import com.psthetech.swara.voice.exec.VoicePlayback;
import com.psthetech.swara.voice.exec.VoiceReplies;
import com.psthetech.swara.voice.match.LibraryIndex;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;

public class VoiceCommandExecutorTest {

    static class Fake implements VoicePlayback {
        final List<String> calls = new ArrayList<>();
        Song song;
        List<Song> queue;
        @Override public void playSong(Song s) { song = s; calls.add("song"); }
        @Override public void playQueue(List<Song> songs) { queue = songs; calls.add("queue"); }
        @Override public void pause() { calls.add("pause"); }
        @Override public void resume() { calls.add("resume"); }
        @Override public void next() { calls.add("next"); }
        @Override public void previous() { calls.add("previous"); }
    }

    private Fake fake;
    private VoiceCommandExecutor exec;
    private LibraryIndex index;
    private List<Song> library;

    @Before public void setUp() {
        fake = new Fake();
        exec = new VoiceCommandExecutor(fake, new Random(42));
        library = VoiceFixtures.library();
        index = LibraryIndex.build(library);
    }

    @Test public void songPlaysSong() {
        VoiceOutcome o = exec.handle("play kavalaa", index);
        assertEquals(VoiceFixtures.KAAVAALAA_ID, fake.song.getId());
        assertEquals("Playing Kaavaalaa.", o.text);
        assertTrue(o.speak);
    }

    @Test public void artistQueueShuffledAndComplete() {
        VoiceOutcome o = exec.handle("play rahman songs", index);
        assertEquals(VoiceFixtures.RAHMAN_SONG_COUNT, fake.queue.size());
        List<Long> ids = new ArrayList<>();
        for (Song s : fake.queue) ids.add(s.getId());
        List<Long> credit = new ArrayList<>();
        for (int i = 0; i < 12; i++) credit.add(4000L + i);
        assertEquals(new HashSet<>(credit), new HashSet<>(ids));
        assertNotEquals(credit, ids);
        assertEquals("Playing 12 A.R. Rahman songs, shuffled.", o.text);
    }

    @Test public void albumQueueInTrackOrder() {
        VoiceOutcome o = exec.handle("play scene movie songs", index);
        assertEquals(VoiceFixtures.SCENE_SONG_COUNT, fake.queue.size());
        for (int i = 0; i < fake.queue.size(); i++) assertEquals(i + 1, fake.queue.get(i).getTrackNumber());
        assertEquals("Playing the album Scene, 4 songs.", o.text);
    }

    @Test public void ambiguousReturnsChoicesNoPlayback() {
        VoiceOutcome o = exec.handle("play roja movie songs", index);
        assertTrue(fake.calls.isEmpty());
        assertEquals("Which one?", o.text);
        assertEquals(2, o.choices.size());
        assertEquals(VoiceOutcome.Kind.CHOOSE, o.kind);
    }

    @Test public void choosingChipPlaysAlbum() {
        VoiceOutcome o = exec.handle("play roja movie songs", index);
        VoiceOutcome c = exec.choose(o.choices.get(0));
        assertEquals(6, fake.queue.size());
        for (int i = 0; i < 6; i++) assertEquals(i + 1, fake.queue.get(i).getTrackNumber());
        assertEquals(VoiceFixtures.ALBUM_ROJA_TAMIL, fake.queue.get(0).getAlbumId());
        assertTrue(c.text.startsWith("Playing the album"));
        assertEquals(VoiceOutcome.Kind.RESULT, c.kind);
    }

    @Test public void notFoundReply() {
        VoiceOutcome o = exec.handle("play despacito", index);
        assertEquals("I couldn't find Despacito in your library. Add the songs to your phone and I'll find them.", o.text);
        assertTrue(fake.calls.isEmpty());
    }

    @Test public void transportNotSpoken() {
        VoiceOutcome o = exec.handle("pause", index);
        assertEquals(java.util.Collections.singletonList("pause"), fake.calls);
        assertFalse(o.speak);
        assertEquals("Paused", o.text);
    }

    @Test public void emptyLibraryRepliesLoading() {
        assertEquals(VoiceReplies.libraryLoading(), exec.handle("play kavalaa", null).text);
        assertEquals(VoiceReplies.libraryLoading(),
                exec.handle("play kavalaa", LibraryIndex.build(new ArrayList<>())).text);
        assertTrue(fake.calls.isEmpty());
    }

    @Test public void unknownRepliesDidntCatch() {
        assertEquals("Sorry, I didn't catch that.", exec.handle("", index).text);
    }

    @Test public void blankQueryRepliesDidntCatch() {
        VoiceOutcome o = exec.handle(new com.psthetech.swara.voice.intent.VoiceIntent(
                com.psthetech.swara.voice.intent.VoiceIntent.Type.PLAY_ANY, "  "), index);
        assertEquals(VoiceReplies.didntCatch(), o.text);
        assertTrue(fake.calls.isEmpty());
    }

    @Test public void transportWorksWithoutLibrary() {
        VoiceOutcome o = exec.handle("pause", null);
        assertEquals(java.util.Collections.singletonList("pause"), fake.calls);
        assertEquals("Paused", o.text);
    }

    @Test public void mediumOffersDidYouMean() {
        VoiceOutcome o = exec.handle("play kalava", index);
        assertEquals("Did you mean Kaavaalaa?", o.text);
        assertTrue(o.speak);
        assertEquals("Kaavaalaa", o.choices.get(0).display);
        assertTrue(o.choices.size() <= 4);
        assertTrue(fake.calls.isEmpty());
        assertEquals(VoiceOutcome.Kind.CONFIRM, o.kind);
    }

    @Test public void unknownFallbackPlaysOnHigh() {
        VoiceOutcome o = exec.handle("there are kaavaalaa", index);
        assertEquals(VoiceFixtures.KAAVAALAA_ID, fake.song.getId());
        assertEquals("Playing Kaavaalaa.", o.text);
    }

    @Test public void unknownChatterDoesNotPlay() {
        for (String t : new String[]{"But he bought them laptops.", "Three cyber-incored songs.",
                "There are one songs.", "They are Ramon songs."}) {
            VoiceOutcome o = exec.handle(t, index);
            assertEquals(t, VoiceReplies.didntCatch(), o.text);
        }
        assertTrue(fake.calls.isEmpty());
    }

    @Test public void aBareSongNamePlaysWithoutSayingPlay() {
        exec.handle("Kaavaalaa song.", index);
        assertEquals(VoiceFixtures.KAAVAALAA_ID, fake.song.getId());
    }

    @Test public void aLaterGuessCanNameTheSong() {
        exec.handle("cover the law\nplay kaavaalaa", index);
        assertEquals(VoiceFixtures.KAAVAALAA_ID, fake.song.getId());
    }

    private void withShortTitles() {
        List<Song> l = VoiceFixtures.library();
        long id = 9000;
        for (String t : new String[]{"One", "You", "Please", "Up"}) {
            l.add(new Song(id++, t, "Short Artist", "Shorts", 900L, 100000, 1, 2020, 20L));
        }
        index = LibraryIndex.build(l);
    }

    @Test public void nextOneIsTransportNotSongOne() {
        withShortTitles();
        exec.handle("next one", index);
        assertEquals(java.util.Collections.singletonList("next"), fake.calls);
    }

    @Test public void thankYouDoesNotPlay() {
        withShortTitles();
        assertEquals(VoiceReplies.didntCatch(), exec.handle("thank you", index).text);
        assertTrue(fake.calls.isEmpty());
    }

    @Test public void pausePleaseIsPause() {
        withShortTitles();
        exec.handle("pause please", index);
        assertEquals(java.util.Collections.singletonList("pause"), fake.calls);
    }

    @Test public void volumeUpDoesNotPlay() {
        withShortTitles();
        assertEquals(VoiceReplies.didntCatch(), exec.handle("volume up", index).text);
        assertTrue(fake.calls.isEmpty());
    }

    @Test public void outcomeKinds() {
        assertEquals(VoiceOutcome.Kind.RESULT, exec.handle("pause", index).kind);
        assertEquals(VoiceOutcome.Kind.INFO, exec.handle("play despacito", index).kind);
        assertEquals(VoiceOutcome.Kind.INFO, exec.handle("", index).kind);
        assertEquals(VoiceOutcome.Kind.INFO, exec.handle("play kavalaa", null).kind);
    }

    /** As tagged in a real library, with what an Indian English recogniser made of them. */
    private LibraryIndex tamilNames() {
        String[][] tags = {
                {"Oli Alai (feat. Vijaynarain)", "Oli Alai"}, {"Otha Sollaala", "Aadukalam"},
                {"Unnaale", "Unnaale (Indie)"}, {"Suthuthe Suthuthe Bhoomi", "Paiyaa"},
                {"Kannai Vittu Kann Imaigal", "Imaikkaa Nodigal"}, {"Athu Thalore", "Karuppu"},
                {"Private Party", "Don"}, {"Megham Karukatha", "Thiruchitrambalam"}, {"OM", "OM"}};
        List<Song> songs = new ArrayList<>();
        for (int i = 0; i < tags.length; i++) {
            songs.add(new Song(50 + i, tags[i][0], "Singer", tags[i][1], 500 + i, 1000L, 1, 2020, 0L));
        }
        return LibraryIndex.build(songs);
    }

    @Test public void titleIsFoundWithoutItsFeaturingNote() {
        exec.handle("play Oli song\nplay Oli Alai song", tamilNames());
        assertEquals("Oli Alai (feat. Vijaynarain)", fake.song.getTitle());
    }

    @Test public void nameHeardAsEnglishWordsIsOffered() {
        VoiceOutcome o = exec.handle("play odd column songs\nplay oddum songs", tamilNames());
        assertEquals("Aadukalam", o.choices.get(0).display);
        assertTrue("asks before playing", fake.calls.isEmpty());
        assertFalse(VoiceCommandExecutor.isSure("play odd column songs", tamilNames()));
    }

    /** Really heard on a phone; the second listener's guess comes last. */
    @Test public void mishearingsOfTamilNames() {
        String[][] heard = {
                {"play adilam songs\nPlay article on songs.", "Aadukalam"}, {"Play or the column songs.", "Aadukalam"},
                {"play hard column songs.", "Aadukalam"}, {"Play Artigram songs", "Aadukalam"},
                {"Play \"Aidigalum\" songs.", "Aadukalam"}};
        for (String[] h : heard) {
            VoiceOutcome o = exec.handle(h[0], tamilNames());
            assertFalse(h[0] + ": " + o.text, o.choices.isEmpty());
            assertEquals(h[0], h[1], o.choices.get(0).display);
        }
    }

    @Test public void clearCommandsNeedNoSecondListen() {
        assertTrue(VoiceCommandExecutor.isSure("pause", index));
        assertTrue(VoiceCommandExecutor.isSure("next song", index));
        assertTrue(VoiceCommandExecutor.isSure("play kavalaa", index));
        assertFalse(VoiceCommandExecutor.isSure("", index));
    }

    @Test public void unrelatedWordsAreNotOffered() {
        for (String said : new String[] {"play the feel good playlist", "play good morning", "play thunder"}) {
            assertTrue(said, exec.handle(said, tamilNames()).choices.isEmpty());
        }
    }

    private LibraryIndex withPlaylists() {
        return index.withLists(Arrays.asList(
                new LibraryIndex.SongList("playlist:1", Arrays.asList("Gym"), "3 songs", library.subList(4, 7)),
                new LibraryIndex.SongList("playlist:2", Arrays.asList("Amma Pattu"), "2 songs", library.subList(1, 3)),
                new LibraryIndex.SongList("playlist:3", Arrays.asList("Road trip"), "0 songs", new ArrayList<>()),
                new LibraryIndex.SongList("favorites", Arrays.asList("Favourites", "Favorites"), "1 song",
                        library.subList(0, 1)),
                new LibraryIndex.SongList("mix:feel_good", Arrays.asList("Feel-good", "Feel-good mix"), "2 songs",
                        library.subList(2, 4))));
    }

    @Test public void playlistsPlayInOrder() {
        String[][] asked = {
                {"play the feel good playlist\nplay D feel good playlist", "Feel-good"}, {"play feel good mix", "Feel-good"},
                {"play feel good", "Feel-good"}, {"play feel good songs", "Feel-good"},
                {"play my gym playlist", "Gym"}, {"play playlist gym", "Gym"}, {"play the playlist called gym", "Gym"},
                {"gym playlist podu", "Gym"}, {"play amma pattu playlist", "Amma Pattu"},
                {"அம்மா பாட்டு பிளேலிஸ்ட் போடு", "Amma Pattu"},
                {"play my favourite songs", "Favourites"}, {"play favorites", "Favourites"}, {"play liked songs", "Favourites"}};
        for (String[] a : asked) {
            fake.queue = null;
            VoiceOutcome o = exec.handle(a[0], withPlaylists());
            assertTrue(a[0] + ": " + o.text, o.text.startsWith("Playing " + a[1] + ", "));
            assertNotNull(a[0], fake.queue);
        }
        exec.handle("play gym playlist", withPlaylists());
        assertEquals(library.subList(4, 7), fake.queue);
    }

    @Test public void playlistsThatCannotPlaySayWhy() {
        assertEquals("Road trip has no songs yet.", exec.handle("play road trip playlist", withPlaylists()).text);
        assertEquals("I couldn't find a playlist called Wedding.", exec.handle("play wedding playlist", withPlaylists()).text);
        assertEquals("You don't have any playlists yet.", exec.handle("play my playlist", index).text);
        assertEquals("Gym", exec.handle("play my playlist", withPlaylists()).choices.get(0).display);
        assertTrue(fake.calls.isEmpty());
    }

    @Test public void playlistsDoNotShadowArtistsAndSongs() {
        exec.handle("play loki mix", LibraryIndex.build(Arrays.asList(
                new Song(1, "LOKI MIX", "Anirudh", "Leo", 5, 1000L, 1, 2023, 0L))));
        assertEquals("LOKI MIX", fake.song.getTitle());
        assertTrue(exec.handle("play rahman songs", withPlaylists()).text.contains("Rahman"));
        assertEquals("Playing Kaavaalaa.", exec.handle("play kavalaa", withPlaylists()).text);
    }
}
