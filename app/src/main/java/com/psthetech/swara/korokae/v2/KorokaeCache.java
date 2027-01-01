package com.psthetech.swara.korokae.v2;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * Finished instrumentals on disk, least recently used first out. A file name is its whole key, so
 * there is no index to fall out of step with the directory. Thread safe.
 */
public final class KorokaeCache {

    public static final long DEFAULT_MAX_BYTES = 1L << 30;
    private static final String FINISHED = ".m4a";
    private static final String TEMP = ".tmp";

    private final File dir;
    private final long maxBytes;
    private final LongSupplier clock;
    private File inUse;

    public KorokaeCache(File dir, long maxBytes, LongSupplier clock) {
        this.dir = dir;
        this.maxBytes = maxBytes;
        this.clock = clock;
    }

    /** An edited song or a new model gives a different key, so neither gets an old result. */
    public static String key(long songId, long sizeBytes, long modifiedSeconds, String modelVersion) {
        return songId + "_" + sizeBytes + "_" + modifiedSeconds + "_"
                + modelVersion.replaceAll("[^A-Za-z0-9.-]", "-");
    }

    /** The finished file for {@code key}, now the most recently used; null when there is none. */
    public synchronized File get(String key) {
        File f = new File(dir, key + FINISHED);
        if (f.length() == 0) return null;
        f.setLastModified(clock.getAsLong());
        return f;
    }

    /** A new file to write to. Only {@link #commit} makes it visible to {@link #get}. */
    public synchronized File newTemp() throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot create " + dir);
        return new File(dir, UUID.randomUUID() + TEMP);
    }

    /** Publishes a completed file, replaces the song's older versions and evicts to the limit. */
    public synchronized File commit(File temp, String key) throws IOException {
        File done = new File(dir, key + FINISHED);
        if (!temp.renameTo(done)) throw new IOException("cannot rename " + temp);
        done.setLastModified(clock.getAsLong());
        for (File f : songFiles(songPrefix(key))) {
            if (!f.equals(done) && !f.equals(inUse)) f.delete();
        }
        List<File> files = finished();
        files.sort((a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        long total = size();
        for (File f : files) {
            if (total <= maxBytes) break;
            if (f.equals(done) || f.equals(inUse)) continue;
            long length = f.length();
            if (f.delete()) total -= length;
        }
        return done;
    }

    /** The file being played, which eviction and {@link #clear} leave alone; null for none. */
    public synchronized void setInUse(File file) {
        inUse = file;
    }

    public synchronized void remove(File file) {
        if (dir.equals(file.getParentFile())) file.delete();
    }

    /** Forgets every version of a song, for when it is deleted. */
    public synchronized void removeSong(long songId) {
        for (File f : songFiles(songId + "_")) f.delete();
    }

    /** Deletes every finished instrumental except the one playing. */
    public synchronized void clear() {
        for (File f : finished()) if (!f.equals(inUse)) f.delete();
    }

    /** Bytes used by finished instrumentals. */
    public synchronized long size() {
        long total = 0;
        for (File f : finished()) total += f.length();
        return total;
    }

    /** Deletes files left by a killed job. Call only while no job is writing. */
    public synchronized void deleteOrphans() {
        for (File f : list()) if (f.getName().endsWith(TEMP)) f.delete();
    }

    private static String songPrefix(String key) {
        return key.substring(0, key.indexOf('_') + 1);
    }

    private List<File> songFiles(String prefix) {
        List<File> out = new ArrayList<>();
        for (File f : finished()) if (f.getName().startsWith(prefix)) out.add(f);
        return out;
    }

    private List<File> finished() {
        List<File> out = new ArrayList<>();
        for (File f : list()) if (f.getName().endsWith(FINISHED)) out.add(f);
        return out;
    }

    private List<File> list() {
        File[] files = dir.listFiles();
        return files == null ? new ArrayList<>() : Arrays.asList(files);
    }
}
