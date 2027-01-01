package com.psthetech.swara.voice.audio;

/** The last few seconds of sound, overwritten in place. Not thread-safe. */
public final class AudioRing {
    private final float[] buf;
    private int end;
    private int filled;

    public AudioRing(int samples) {
        buf = new float[samples];
    }

    public void write(float[] frame) {
        int first = Math.min(frame.length, buf.length - end);
        System.arraycopy(frame, 0, buf, end, first);
        System.arraycopy(frame, first, buf, 0, frame.length - first);
        end = (end + frame.length) % buf.length;
        filled = Math.min(buf.length, filled + frame.length);
    }

    public int available() {
        return filled;
    }

    /** Fills {@code out} with the newest samples, oldest first. Needs that many available. */
    public void copyLatest(float[] out) {
        if (out.length > filled) throw new IllegalArgumentException("only " + filled + " samples");
        int from = Math.floorMod(end - out.length, buf.length);
        int first = Math.min(out.length, buf.length - from);
        System.arraycopy(buf, from, out, 0, first);
        System.arraycopy(buf, 0, out, first, out.length - first);
    }

    public void clear() {
        end = 0;
        filled = 0;
    }
}
