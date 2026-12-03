package com.psthetech.swara.desktop;

import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.swing.*;

/**
 * A small floating widget. It has no state of its own: sliders share the main player's models, and
 * buttons press the main player's buttons and copy how they look.
 */
final class MiniPlayer {
    private final JDialog window = new JDialog((Frame) null, "Swara mini player", false);
    private final Poster.Cover cover = new Poster.Cover(DesktopTheme.px(64));
    private final JLabel title = DesktopTheme.label("", 13, Font.BOLD, DesktopTheme.TEXT);
    private final JLabel artist = DesktopTheme.label("", 11, Font.PLAIN, DesktopTheme.MUTED);
    private final java.util.List<JButton[]> mirrors = new java.util.ArrayList<>();
    private final Timer sync;

    /** @param sources shuffle, previous, play, next, repeat, favorite — in the order shown */
    MiniPlayer(JLabel sourceTitle, JLabel sourceArtist, Poster.Cover sourceCover, JSlider sourceSeek,
               JButton[] sources, int playIndex, Runnable restore) {
        JPanel root = new JPanel(new BorderLayout(12, 8));
        root.setBackground(DesktopTheme.PANEL);
        root.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(0x4A3D6B)),
                BorderFactory.createEmptyBorder(12, 12, 10, 12)));
        root.add(cover, BorderLayout.WEST);
        JPanel names = new JPanel(new GridLayout(2, 1));
        names.setOpaque(false);
        names.setBorder(BorderFactory.createEmptyBorder(10, 0, 10, 0));
        title.setPreferredSize(new Dimension(DesktopTheme.px(180), DesktopTheme.px(20)));
        artist.setPreferredSize(new Dimension(DesktopTheme.px(180), DesktopTheme.px(18)));
        names.add(title);
        names.add(artist);
        root.add(names, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new GridLayout(0, 1, 0, 2));
        bottom.setOpaque(false);
        JSlider seek = new JSlider(sourceSeek.getModel());
        DesktopTheme.slider(seek);
        seek.getAccessibleContext().setAccessibleName("Seek");
        bottom.add(seek);
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.CENTER, 4, 0));
        controls.setOpaque(false);
        for (int i = 0; i < sources.length; i++) {
            JButton source = sources[i];
            JButton copy = new JButton(source.getText());
            copy.setToolTipText(source.getToolTipText());
            DesktopTheme.button(copy, i == playIndex);
            copy.addActionListener(event -> source.doClick(0));
            mirrors.add(new JButton[]{copy, source});
            controls.add(copy);
        }
        bottom.add(controls);
        JButton open = icon(new Glyph(false), "Open Swara");
        open.addActionListener(event -> { close(); restore.run(); });
        JToggleButton pin = new JToggleButton(new Glyph(true));
        plain(pin, "Show on every workspace");
        pin.addActionListener(event -> {
            boolean wanted = pin.isSelected();
            pin.setEnabled(false);
            new Thread(() -> {
                boolean applied = Pin.set(window.getTitle(), wanted);
                SwingUtilities.invokeLater(() -> {
                    pin.setEnabled(true);
                    pin.setSelected(applied == wanted);
                    pin.setToolTipText(!applied ? "Could not change the pin"
                            : wanted ? "Unpin from every workspace" : "Show on every workspace");
                });
            }, "swara-pin").start();
        });
        JPanel corner = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        corner.setOpaque(false);
        corner.add(pin);
        corner.add(open);
        JPanel side = new JPanel(new BorderLayout());
        side.setOpaque(false);
        side.add(corner, BorderLayout.NORTH);
        root.add(side, BorderLayout.EAST);
        root.add(bottom, BorderLayout.SOUTH);

        MouseAdapter drag = new MouseAdapter() {
            private Point from;
            @Override public void mousePressed(MouseEvent event) { from = event.getPoint(); }
            @Override public void mouseDragged(MouseEvent event) {
                Point at = event.getLocationOnScreen();
                window.setLocation(at.x - from.x, at.y - from.y);
            }
        };
        root.addMouseListener(drag);
        root.addMouseMotionListener(drag);
        window.setUndecorated(true);
        window.setAlwaysOnTop(true);
        window.setContentPane(root);

        // Text changes are pushed at once; the timer covers artwork and flushes the display.
        java.beans.PropertyChangeListener push = event -> copy(sourceTitle, sourceArtist, sourceCover);
        sourceTitle.addPropertyChangeListener("text", push);
        sourceArtist.addPropertyChangeListener("text", push);
        for (JButton source : sources) source.addPropertyChangeListener("text", push);
        sync = new Timer(200, event -> copy(sourceTitle, sourceArtist, sourceCover));
        sync.setInitialDelay(0);
        copy(sourceTitle, sourceArtist, sourceCover);
        window.pack();
        Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        window.setLocation(screen.x + screen.width - window.getWidth() - 24,
                screen.y + screen.height - window.getHeight() - 24);
    }

    private static JButton icon(Icon glyph, String name) {
        JButton button = new JButton(glyph);
        plain(button, name);
        return button;
    }

    private static void plain(AbstractButton button, String name) {
        button.setToolTipText(name);
        button.getAccessibleContext().setAccessibleName(name);
        button.setContentAreaFilled(false);
        button.setBorder(BorderFactory.createEmptyBorder(4, 5, 4, 5));
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    /** Drawn rather than typed, so it never depends on the installed fonts. */
    private record Glyph(boolean pin) implements Icon {
        @Override public int getIconWidth() { return DesktopTheme.px(16); }
        @Override public int getIconHeight() { return DesktopTheme.px(16); }

        @Override public void paintIcon(Component owner, Graphics graphics, int x, int y) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.translate(x, y);
            g.scale(getIconWidth() / 16.0, getIconHeight() / 16.0);
            boolean on = owner instanceof AbstractButton button && button.isSelected();
            g.setColor(on ? DesktopTheme.GOLD : DesktopTheme.MUTED);
            g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            if (pin) {
                g.rotate(Math.PI / 4, 8, 8);
                Polygon head = new Polygon(new int[]{5, 11, 10, 12, 4, 6}, new int[]{1, 1, 7, 10, 10, 7}, 6);
                if (on) g.fill(head);
                g.draw(head);
                g.drawLine(8, 10, 8, 15);
            } else {
                g.drawLine(4, 12, 12, 4);
                g.drawLine(6, 4, 12, 4);
                g.drawLine(12, 4, 12, 10);
            }
            g.dispose();
        }
    }

    private void copy(JLabel sourceTitle, JLabel sourceArtist, Poster.Cover sourceCover) {
        title.setText(sourceTitle.getText());
        artist.setText(sourceArtist.getText());
        cover.show(sourceCover.seed(), sourceCover.artwork());
        for (JButton[] pair : mirrors) {
            pair[0].setText(pair[1].getText());
            pair[0].setEnabled(pair[1].isEnabled());
            pair[0].getModel().setSelected(pair[1].getModel().isSelected());
        }
        window.getRootPane().repaint();
        Toolkit.getDefaultToolkit().sync();
    }

    void open() { sync.start(); window.setVisible(true); }
    void close() { sync.stop(); window.setVisible(false); }
    void dispose() { sync.stop(); window.dispose(); }
}
