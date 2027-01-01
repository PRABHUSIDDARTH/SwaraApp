package com.psthetech.swara.desktop;

import java.awt.AWTEvent;
import java.awt.Frame;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import javax.swing.JFrame;
import javax.swing.Timer;

/**
 * Decides when to ask the paired phone for news. Every request keeps the phone awake, so the PC asks
 * less when nothing plays and not at all when nobody is looking.
 */
final class PhonePolling {
    static final long STOP = -1;
    static final long IDLE_AFTER_MS = 3 * 60_000;
    private static final long PLAYLISTS_MS = 60_000;

    private final JFrame window;
    private final PhonePanel panel;
    private final PhonePlaylists playlists;
    private final Timer timer = new Timer(1000, event -> tick());
    private final AWTEventListener input = event -> lastInput = System.currentTimeMillis();
    private long lastInput;
    private long lastStatus;
    private long lastPlaylists;
    private boolean resting;

    PhonePolling(JFrame window, PhonePanel panel, PhonePlaylists playlists) {
        this.window = window;
        this.panel = panel;
        this.playlists = playlists;
    }

    /** Milliseconds between status requests, or {@link #STOP}. */
    static long interval(boolean minimised, boolean focused, boolean phonePlaying, long idleMs) {
        if (minimised) return STOP;
        if (idleMs > IDLE_AFTER_MS && !(focused && phonePlaying)) return STOP;
        return phonePlaying ? 5_000 : 15_000;
    }

    void start() {
        stop();
        lastInput = lastStatus = lastPlaylists = System.currentTimeMillis();
        resting = false;
        Toolkit.getDefaultToolkit().addAWTEventListener(input, AWTEvent.MOUSE_EVENT_MASK
                | AWTEvent.MOUSE_MOTION_EVENT_MASK | AWTEvent.MOUSE_WHEEL_EVENT_MASK
                | AWTEvent.KEY_EVENT_MASK | AWTEvent.WINDOW_FOCUS_EVENT_MASK);
        timer.start();
    }

    void stop() {
        timer.stop();
        Toolkit.getDefaultToolkit().removeAWTEventListener(input);
    }

    private void tick() {
        long now = System.currentTimeMillis();
        long wait = interval((window.getExtendedState() & Frame.ICONIFIED) != 0, window.isFocused(),
                panel.phonePlaying(), now - lastInput);
        if (wait == STOP) {
            if (!resting) panel.rest();
            resting = true;
            return;
        }
        if (resting || now - lastStatus >= wait) {
            lastStatus = now;
            panel.refresh();
        }
        if (resting || now - lastPlaylists >= PLAYLISTS_MS) {
            lastPlaylists = now;
            playlists.refresh();
        }
        resting = false;
    }
}
