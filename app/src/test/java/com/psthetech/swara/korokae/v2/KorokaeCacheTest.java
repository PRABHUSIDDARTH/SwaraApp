package com.psthetech.swara.korokae.v2;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

public class KorokaeCacheTest {

    @Rule public final TemporaryFolder folder = new TemporaryFolder();
    private File dir;
    private KorokaeCache cache;
    private long now = 1_700_000_000_000L;

    @Before
    public void setUp() {
        dir = new File(folder.getRoot(), "korokae_v2");
        cache = new KorokaeCache(dir, 300, () -> now += 10_000);
    }

    private static String key(long songId) {
        return KorokaeCache.key(songId, 10, 20, "v");
    }

    private File add(String key, int bytes) throws IOException {
        File temp = cache.newTemp();
        Files.write(temp.toPath(), new byte[bytes]);
        return cache.commit(temp, key);
    }

    @Test
    public void keyChangesWithEveryPart() {
        String key = KorokaeCache.key(1, 2, 3, "v2.0");
        assertNotEquals(key, KorokaeCache.key(9, 2, 3, "v2.0"));
        assertNotEquals(key, KorokaeCache.key(1, 9, 3, "v2.0"));
        assertNotEquals(key, KorokaeCache.key(1, 2, 9, "v2.0"));
        assertNotEquals(key, KorokaeCache.key(1, 2, 3, "v2.1"));
        assertFalse(KorokaeCache.key(1, 2, 3, "../x y").contains("/"));
    }

    @Test
    public void unfinishedFilesAreNeverServed() throws IOException {
        File temp = cache.newTemp();
        Files.write(temp.toPath(), new byte[10]);
        assertNull(cache.get(key(1)));
        assertEquals(0, cache.size());
        cache.deleteOrphans();
        assertFalse(temp.exists());
    }

    @Test
    public void evictsLeastRecentlyUsedFirst() throws IOException {
        add(key(1), 100);
        add(key(2), 100);
        add(key(3), 100);
        assertNotNull(cache.get(key(1)));
        add(key(4), 100);
        assertNull(cache.get(key(2)));
        assertNotNull(cache.get(key(1)));
        assertNotNull(cache.get(key(3)));
        assertEquals(300, cache.size());
    }

    @Test
    public void keepsThePlayingFileAndTheNewest() throws IOException {
        cache.setInUse(add(key(1), 200));
        add(key(2), 400);
        assertNotNull(cache.get(key(1)));
        assertNotNull(cache.get(key(2)));
        cache.clear();
        assertNotNull(cache.get(key(1)));
        assertNull(cache.get(key(2)));
        cache.setInUse(null);
        cache.clear();
        assertEquals(0, cache.size());
    }

    @Test
    public void newVersionReplacesTheSongsOldOneOnly() throws IOException {
        add(KorokaeCache.key(1, 10, 20, "a"), 50);
        add(KorokaeCache.key(12, 10, 20, "a"), 50);
        add(KorokaeCache.key(1, 10, 20, "b"), 50);
        assertNull(cache.get(KorokaeCache.key(1, 10, 20, "a")));
        assertNotNull(cache.get(KorokaeCache.key(12, 10, 20, "a")));
        cache.removeSong(1);
        assertNull(cache.get(KorokaeCache.key(1, 10, 20, "b")));
        assertNotNull(cache.get(KorokaeCache.key(12, 10, 20, "a")));
    }

    @Test
    public void removeStaysInsideTheDirectory() throws IOException {
        File outside = folder.newFile("song.m4a");
        cache.remove(outside);
        assertTrue(outside.exists());
    }
}
