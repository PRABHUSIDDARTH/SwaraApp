package com.psthetech.swara.listenbrainz;

/** Playback timing for one queue occurrence, independent of seeking and playback speed. */
final class ListenOccurrence {
    private static final long MAX_THRESHOLD_MS = 4 * 60 * 1000L;

    private long playingSinceMs = -1;
    private long playedMs;
    private boolean submitted;

    void update(long elapsedRealtimeMs, boolean playing) {
        if (playingSinceMs >= 0) playedMs += elapsedRealtimeMs - playingSinceMs;
        playingSinceMs = playing ? elapsedRealtimeMs : -1;
    }

    boolean submitIfQualified(long durationMs) {
        long threshold = durationMs > 0 ? Math.min(MAX_THRESHOLD_MS, durationMs / 2 + durationMs % 2)
                : MAX_THRESHOLD_MS;
        if (submitted || playedMs < threshold) return false;
        submitted = true;
        return true;
    }

    boolean submitted() {
        return submitted;
    }
}
