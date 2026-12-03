package com.psthetech.swara.desktop;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.SwingUtilities;
import org.freedesktop.dbus.DBusPath;
import org.freedesktop.dbus.annotations.DBusInterfaceName;
import org.freedesktop.dbus.connections.impl.DBusConnection;
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder;
import org.freedesktop.dbus.interfaces.DBusInterface;
import org.freedesktop.dbus.interfaces.Properties;
import org.freedesktop.dbus.types.Variant;

/**
 * Linux media keys and system media panels (MPRIS). Controls this PC's player only. Does nothing
 * where there is no D-Bus session.
 */
final class MediaKeys implements AutoCloseable {
    /** What the panel shows. status is Playing, Paused or Stopped. */
    record Now(String status, String title, String artist, String album, long lengthMicros) {}

    interface Player {
        Now now();
        long positionMicros();
        void playPause();
        void play();
        void pause();
        void next();
        void previous();
        void raise();
    }

    @DBusInterfaceName("org.mpris.MediaPlayer2")
    public interface Root extends DBusInterface {
        void Raise();
        void Quit();
    }

    @DBusInterfaceName("org.mpris.MediaPlayer2.Player")
    public interface Transport extends DBusInterface {
        void PlayPause();
        void Play();
        void Pause();
        void Stop();
        void Next();
        void Previous();
    }

    private static final String PATH = "/org/mpris/MediaPlayer2";
    private static final String ROOT = "org.mpris.MediaPlayer2";
    private static final String PLAYER = ROOT + ".Player";

    private final Player player;
    private DBusConnection bus;
    private volatile Now shown;

    MediaKeys(Player player) {
        this.player = player;
        shown = player.now();
        if (!System.getProperty("os.name").startsWith("Linux")) return;
        try {
            var builder = DBusConnectionBuilder.forSessionBus();
            // Given here because the library's own lookup needs a module the packaged runtime lacks.
            long uid = (Integer) java.nio.file.Files.getAttribute(java.nio.file.Path.of("/proc/self"), "unix:uid");
            builder.transportConfig().configureSasl().withSaslUid(uid);
            bus = builder.build();
            bus.exportObject(PATH, new Exported());
            bus.requestBusName(ROOT + ".swara");
        } catch (Exception | LinkageError e) {
            close();
        }
    }

    /** Call on the Swing thread; announces a change once. */
    void update() {
        Now now = player.now();
        if (bus == null || now.equals(shown)) return;
        shown = now;
        try {
            bus.sendMessage(new Properties.PropertiesChanged(PATH, PLAYER,
                    Map.of("PlaybackStatus", new Variant<>(now.status()), "Metadata", metadata(now)), List.of()));
        } catch (Exception ignored) { }
    }

    private static Variant<?> metadata(Now now) {
        Map<String, Variant<?>> data = new HashMap<>();
        data.put("mpris:trackid", new Variant<>(new DBusPath("/com/psthetech/swara/current")));
        data.put("mpris:length", new Variant<>(now.lengthMicros()));
        data.put("xesam:title", new Variant<>(now.title()));
        data.put("xesam:album", new Variant<>(now.album()));
        data.put("xesam:artist", new Variant<>(new String[]{now.artist()}, "as"));
        return new Variant<>(data, "a{sv}");
    }

    @Override public void close() {
        if (bus != null) try { bus.close(); } catch (Exception ignored) { }
        bus = null;
    }

    private final class Exported implements Root, Transport, Properties {
        @Override public String getObjectPath() { return PATH; }
        private void ui(Runnable action) { SwingUtilities.invokeLater(action); }
        @Override public void Raise() { ui(player::raise); }
        @Override public void Quit() { }
        @Override public void PlayPause() { ui(player::playPause); }
        @Override public void Play() { ui(player::play); }
        @Override public void Pause() { ui(player::pause); }
        @Override public void Stop() { ui(player::pause); }
        @Override public void Next() { ui(player::next); }
        @Override public void Previous() { ui(player::previous); }

        @Override @SuppressWarnings("unchecked")
        public <A> A Get(String name, String property) {
            Variant<?> value = GetAll(name).get(property);
            if (value == null) throw new org.freedesktop.dbus.exceptions.DBusExecutionException("No property " + property);
            return (A) value;
        }

        @Override public <A> void Set(String name, String property, A value) { }

        @Override public Map<String, Variant<?>> GetAll(String name) {
            Map<String, Variant<?>> all = new HashMap<>();
            if (ROOT.equals(name)) {
                all.put("Identity", new Variant<>("Swara"));
                all.put("CanQuit", new Variant<>(false));
                all.put("CanRaise", new Variant<>(true));
                all.put("HasTrackList", new Variant<>(false));
                all.put("SupportedUriSchemes", new Variant<>(new String[0], "as"));
                all.put("SupportedMimeTypes", new Variant<>(new String[0], "as"));
            } else if (PLAYER.equals(name)) {
                Now now = shown;
                all.put("PlaybackStatus", new Variant<>(now.status()));
                all.put("Metadata", metadata(now));
                all.put("Position", new Variant<>(player.positionMicros()));
                all.put("Rate", new Variant<>(1.0));
                all.put("MinimumRate", new Variant<>(1.0));
                all.put("MaximumRate", new Variant<>(1.0));
                for (String can : List.of("CanGoNext", "CanGoPrevious", "CanPlay", "CanPause", "CanControl")) {
                    all.put(can, new Variant<>(true));
                }
                all.put("CanSeek", new Variant<>(false));
            }
            return all;
        }
    }
}
