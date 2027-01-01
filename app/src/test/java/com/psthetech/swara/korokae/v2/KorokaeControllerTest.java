package com.psthetech.swara.korokae.v2;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.psthetech.swara.domain.model.KorokaeState;
import com.psthetech.swara.domain.model.Song;

import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class KorokaeControllerTest {

    private final List<String> log = new ArrayList<>();
    private final List<KorokaeState> states = new ArrayList<>();
    private final Map<Long, String> library = new HashMap<>();
    private final Map<Long, String> cache = new HashMap<>();
    private final Deque<Runnable> background = new ArrayDeque<>();
    private final Deque<Runnable> delayed = new ArrayDeque<>();
    private String playing;
    private KorokaeController.SeparationListener job;

    private final KorokaeController controller = new KorokaeController(
            new KorokaeController.Host() {
                @Override public void playInstrumental(Song song, String uri) { playing = uri; }
                @Override public void playOriginal() { playing = null; }
                @Override public void onStateChanged(KorokaeState state) { states.add(state); }
            },
            s -> library.get(s.getId()), s -> cache.get(s.getId()),
            new KorokaeController.Separator() {
                @Override public void start(Song song, KorokaeController.SeparationListener l) {
                    log.add("start " + song.getId());
                    job = l;
                }
                @Override public void cancel() { log.add("cancel"); }
            },
            background::add,
            new KorokaeController.MainThread() {
                @Override public void execute(Runnable task) { task.run(); }
                @Override public void executeDelayed(Runnable task, long ms) { delayed.add(task); }
            },
            Enum::name);

    private static Song song(long id) {
        return new Song(id, "Song " + id, "Artist", "Album", 1, 200_000, 1, 2024, 0);
    }

    private static void drain(Deque<Runnable> queue) {
        while (!queue.isEmpty()) queue.poll().run();
    }

    private void turnOn(long id) {
        controller.onSongChanged(song(id));
        controller.setEnabled(true);
        drain(background);
    }

    private KorokaeState.Status status() {
        return controller.getState().getStatus();
    }

    @Test
    public void libraryMatchComesBeforeCacheAndSeparation() {
        library.put(1L, "lib");
        cache.put(1L, "cached");
        turnOn(1);
        assertEquals("lib", playing);
        assertEquals(KorokaeState.Status.ACTIVE, status());
        assertTrue(log.isEmpty());
    }

    @Test
    public void cacheHitSkipsSeparation() {
        cache.put(1L, "cached");
        turnOn(1);
        assertEquals("cached", playing);
        assertTrue(log.isEmpty());
    }

    @Test
    public void separatesWithProgressWhileTheOriginalPlays() {
        turnOn(1);
        job.onProgress(40);
        assertNull(playing);
        assertEquals(40, controller.getState().getProgressPercent());
        assertTrue(controller.getState().getGenerationId() > 0);
        int published = states.size();
        job.onProgress(40);
        assertEquals("a repeated value is not published", published, states.size());
        job.onDone("new");
        assertEquals("new", playing);
        assertEquals("new", controller.getState().getInstrumentalPath());
    }

    @Test
    public void turningOffCancelsAndIgnoresLateResults() {
        turnOn(1);
        KorokaeController.SeparationListener old = job;
        controller.setEnabled(false);
        old.onProgress(90);
        old.onDone("late");
        old.onFailed(KorokaeFailure.UNKNOWN);
        assertNull(playing);
        assertEquals(KorokaeState.Status.OFF, status());
        assertEquals(java.util.Arrays.asList("start 1", "cancel"), log);
    }

    @Test
    public void turningOffReturnsToTheOriginal() {
        cache.put(1L, "cached");
        turnOn(1);
        controller.setEnabled(false);
        assertNull(playing);
        assertFalse(controller.isOn());
    }

    @Test
    public void lookupFinishedAfterTurningOffIsIgnored() {
        cache.put(1L, "cached");
        controller.onSongChanged(song(1));
        controller.setEnabled(true);
        controller.setEnabled(false);
        drain(background);
        assertNull(playing);
        assertEquals(KorokaeState.Status.OFF, status());
    }

    @Test
    public void songChangeCancelsAndWaitsBeforeTheNext() {
        turnOn(1);
        KorokaeController.SeparationListener first = job;
        controller.onSongChanged(song(2));
        drain(background);
        assertEquals(java.util.Arrays.asList("start 1", "cancel"), log);
        controller.onSongChanged(song(3));
        drain(background);
        drain(delayed);
        assertEquals("song 2 was only passed over",
                java.util.Arrays.asList("start 1", "cancel", "start 3"), log);
        first.onDone("song one");
        assertNull(playing);
        assertEquals(3, controller.getState().getOriginalSong().getId());
    }

    @Test
    public void repeatingTheSameSongKeepsTheJobAndTheInstrumental() {
        turnOn(1);
        controller.onSongChanged(song(1));
        job.onDone("new");
        controller.onSongChanged(song(1));
        assertEquals("new", playing);
        assertEquals(java.util.Collections.singletonList("start 1"), log);
    }

    @Test
    public void failureKeepsTheOriginalAndTheNextTapRetries() {
        turnOn(1);
        job.onFailed(KorokaeFailure.UNSUPPORTED_FORMAT);
        assertNull(playing);
        assertEquals(KorokaeState.Status.FAILED, status());
        assertEquals("UNSUPPORTED_FORMAT", controller.getState().getMessage());
        assertFalse(controller.isOn());
        controller.setEnabled(true);
        drain(background);
        assertEquals(java.util.Arrays.asList("start 1", "start 1"), log);
    }

    @Test
    public void onlyProblemsWithThePhoneStopTheNextSong() {
        turnOn(1);
        job.onFailed(KorokaeFailure.UNSUPPORTED_FORMAT);
        controller.onSongChanged(song(2));
        assertEquals(KorokaeState.Status.PROCESSING, status());
        drain(background);
        drain(delayed);
        job.onFailed(KorokaeFailure.LOW_STORAGE);
        controller.onSongChanged(song(3));
        assertEquals(KorokaeState.Status.OFF, status());
    }

    @Test
    public void unplayableLibraryTrackIsNotOfferedAgain() {
        library.put(1L, "lib");
        turnOn(1);
        controller.onInstrumentalUnplayable();
        assertNull(playing);
        assertEquals(KorokaeState.Status.FAILED, status());
        cache.put(1L, "cached");
        controller.setEnabled(true);
        drain(background);
        assertEquals("cached", playing);
    }

    @Test
    public void streamsAndEmptyQueues() {
        turnOn(-2);
        assertEquals("NOT_LIBRARY_SONG", controller.getState().getMessage());
        controller.onSongChanged(null);
        assertEquals(KorokaeState.Status.OFF, status());
        assertTrue(log.isEmpty());
    }

    @Test
    public void releaseCancels() {
        turnOn(1);
        controller.release();
        job.onDone("late");
        assertNull(playing);
        assertTrue(log.contains("cancel"));
    }
}
