package com.psthetech.swara.korokae.v2;

/** Why Korokae could not give an instrumental. */
public enum KorokaeFailure {
    /** The item is a network stream, not a song in the library. */
    NOT_LIBRARY_SONG(false),
    SOURCE_MISSING(false),
    UNSUPPORTED_FORMAT(false),
    TOO_LONG(false),
    INTERRUPTED(false),
    PLAYBACK(false),
    LOW_STORAGE(true),
    LOW_MEMORY(true),
    MODEL(true),
    UNKNOWN(false);

    /** The next song would fail the same way, so Korokae turns itself off. */
    public final boolean stopsMode;

    KorokaeFailure(boolean stopsMode) {
        this.stopsMode = stopsMode;
    }

    static KorokaeFailure fromName(String name) {
        for (KorokaeFailure f : values()) if (f.name().equals(name)) return f;
        return UNKNOWN;
    }
}
