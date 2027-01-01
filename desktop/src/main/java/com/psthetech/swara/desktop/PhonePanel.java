package com.psthetech.swara.desktop;

import com.psthetech.swara.lan.LanLibrary;
import java.awt.*;
import java.util.function.Supplier;
import javax.swing.*;
import org.json.JSONObject;

/** Shows what the paired phone is playing, and controls it. Hidden until a phone is paired. */
final class PhonePanel extends JPanel {
    private final Supplier<LanLibrary.Peer> peer;
    private final JLabel heading = DesktopTheme.label("On your phone", 12, Font.BOLD, DesktopTheme.MUTED);
    private final JLabel title = DesktopTheme.label("", 13, Font.BOLD, DesktopTheme.TEXT);
    private final JLabel detail = DesktopTheme.label("", 11, Font.PLAIN, DesktopTheme.MUTED);
    private final JButton toggle = new JButton("▶");
    private boolean playing;
    private boolean busy;
    private int missed;

    PhonePanel(Supplier<LanLibrary.Peer> peer) {
        super(new GridLayout(0, 1, 0, 3));
        this.peer = peer;
        setOpaque(false);
        JPanel buttons = new JPanel(new GridLayout(1, 3, 4, 0));
        buttons.setOpaque(false);
        JButton previous = new JButton("⏮"), next = new JButton("⏭");
        previous.addActionListener(event -> send(LanLibrary.PREVIOUS));
        toggle.addActionListener(event -> send(LanLibrary.TOGGLE));
        next.addActionListener(event -> send(LanLibrary.NEXT));
        for (JButton button : new JButton[]{previous, toggle, next}) {
            DesktopTheme.button(button, false);
            buttons.add(button);
        }
        title.setMinimumSize(new Dimension(0, 0));
        title.setPreferredSize(new Dimension(DesktopTheme.px(140), DesktopTheme.px(18)));
        add(heading);
        add(title);
        add(detail);
        add(buttons);
        setVisible(false);
    }

    void start() {
        setVisible(true);
        title.setText("Connecting…");
        send(LanLibrary.STATUS);
    }

    void refresh() { send(LanLibrary.STATUS); }

    boolean phonePlaying() { return playing; }

    void rest() { detail.setText("Paused to save phone battery."); }

    private void send(int action) {
        LanLibrary.Peer target = peer.get();
        // A button press is never dropped; only routine status reads wait for the last one.
        if (target == null || (busy && action == LanLibrary.STATUS)) return;
        busy = true;
        new SwingWorker<JSONObject, Void>() {
            @Override protected JSONObject doInBackground() throws Exception {
                return new JSONObject(target.player(action, 0));
            }

            @Override protected void done() {
                busy = false;
                try {
                    JSONObject state = get();
                    missed = 0;
                    String name = state.optString("title");
                    title.setText(name.isBlank() ? "Nothing playing" : name);
                    long seconds = state.optLong("positionMs") / 1000;
                    detail.setText(String.format(java.util.Locale.ROOT, "%d:%02d  %s", seconds / 60, seconds % 60,
                            state.optString("artist")));
                    playing = state.optBoolean("playing");
                    toggle.setText(playing ? "Ⅱ" : "▶");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (java.util.concurrent.ExecutionException e) {
                    if (missed >= 2) playing = false;
                    // One late reply is normal on Wi-Fi; keep the last song until it keeps failing.
                    if (++missed < 3) {
                        detail.setText("Reconnecting…");
                    } else {
                        title.setText("Phone not reachable");
                        detail.setText("Keep sharing on, and update the phone app.");
                    }
                }
            }
        }.execute();
    }
}
