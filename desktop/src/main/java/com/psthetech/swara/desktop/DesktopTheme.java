package com.psthetech.swara.desktop;

import java.awt.*;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.basic.BasicButtonUI;

final class DesktopTheme {
    static final Color BACK = new Color(15, 16, 19);
    static final Color PANEL = new Color(26, 27, 31);
    static final Color STROKE = new Color(64, 61, 66);
    static final Color TEXT = new Color(247, 240, 232);
    static final Color MUTED = new Color(180, 169, 156);
    static final Color GOLD = new Color(212, 175, 90);
    static final Color SELECTED = new Color(63, 51, 32);

    private DesktopTheme() {}

    static void defaults() {
        UIManager.put("Panel.background", BACK);
        UIManager.put("Label.foreground", TEXT);
        UIManager.put("OptionPane.background", BACK);
        UIManager.put("OptionPane.messageForeground", TEXT);
        UIManager.put("List.background", PANEL);
        UIManager.put("List.foreground", TEXT);
        UIManager.put("List.selectionBackground", SELECTED);
        UIManager.put("List.selectionForeground", TEXT);
        UIManager.put("TextField.background", PANEL);
        UIManager.put("TextField.foreground", TEXT);
        UIManager.put("TextField.caretForeground", GOLD);
        UIManager.put("TextField.selectionBackground", SELECTED);
        UIManager.put("Slider.background", PANEL);
        UIManager.put("Slider.foreground", GOLD);
        UIManager.put("Button.background", PANEL);
        UIManager.put("Button.foreground", TEXT);
    }

    static JLabel label(String text, int size, int weight, Color color) {
        JLabel label = new JLabel(text);
        label.setFont(new Font(Font.SANS_SERIF, weight, size));
        label.setForeground(color);
        return label;
    }

    static void button(JButton button, boolean accent) {
        Color fill = accent ? GOLD : PANEL;
        button.setUI(new BasicButtonUI() {
            @Override public void paint(Graphics graphics, JComponent component) {
                Graphics2D g = (Graphics2D) graphics.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                ButtonModel model = button.getModel();
                Color color = model.isSelected() ? SELECTED : fill;
                if (model.isRollover() || model.isPressed()) color = color.brighter();
                g.setColor(color);
                g.fillRoundRect(0, 0, component.getWidth(), component.getHeight(), 24, 24);
                g.setColor(model.isSelected() || button.hasFocus() ? GOLD : STROKE);
                g.drawRoundRect(0, 0, component.getWidth() - 1, component.getHeight() - 1, 24, 24);
                g.dispose();
                super.paint(graphics, component);
            }

            @Override protected void paintText(Graphics g, JComponent component, Rectangle bounds, String text) {
                if (button.isEnabled()) {
                    super.paintText(g, component, bounds, text);
                    return;
                }
                Graphics copy = g.create();
                copy.setColor(new Color(140, 128, 118));
                copy.drawString(text, bounds.x, bounds.y + copy.getFontMetrics().getAscent());
                copy.dispose();
            }
        });
        button.setOpaque(false);
        button.setContentAreaFilled(false);
        button.setBorder(new EmptyBorder(9, 13, 9, 13));
        button.setForeground(accent ? BACK : TEXT);
        button.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    static void slider(JSlider slider) {
        slider.setOpaque(false);
        slider.setUI(new javax.swing.plaf.basic.BasicSliderUI(slider) {
            @Override public void paintTrack(Graphics graphics) {
                Graphics2D g = (Graphics2D) graphics.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int middle = trackRect.y + trackRect.height / 2;
                g.setColor(STROKE);
                g.fillRoundRect(trackRect.x, middle - 2, trackRect.width, 4, 4, 4);
                if (slider.isEnabled()) {
                    g.setColor(GOLD);
                    int position = thumbRect.x + thumbRect.width / 2;
                    g.fillRoundRect(trackRect.x, middle - 2, Math.max(0, position - trackRect.x), 4, 4, 4);
                }
                g.dispose();
            }

            @Override public void paintThumb(Graphics graphics) {
                if (!slider.isEnabled()) return;
                Graphics2D g = (Graphics2D) graphics.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(GOLD);
                g.fillOval(thumbRect.x + thumbRect.width / 2 - 6, thumbRect.y + thumbRect.height / 2 - 6, 12, 12);
                g.dispose();
            }
        });
    }

    static JPanel canvas(LayoutManager layout) {
        return new JPanel(layout) {
            @Override protected void paintComponent(Graphics graphics) {
                Graphics2D g = (Graphics2D) graphics.create();
                g.setPaint(new GradientPaint(0, 0, new Color(33, 29, 33), getWidth(), getHeight(), BACK));
                g.fillRect(0, 0, getWidth(), getHeight());
                g.dispose();
            }
        };
    }

    static JComponent brandMark() {
        JLabel mark = label("♪", 25, Font.BOLD, BACK);
        mark.setHorizontalAlignment(SwingConstants.CENTER);
        mark.setPreferredSize(new Dimension(42, 42));
        mark.setOpaque(true);
        mark.setBackground(GOLD);
        return mark;
    }

    static JPanel card(LayoutManager layout) { return card(layout, false); }

    static JPanel playerCard(LayoutManager layout) { return card(layout, true); }

    private static JPanel card(LayoutManager layout, boolean highlighted) {
        JPanel panel = new JPanel(layout) {
            @Override protected void paintComponent(Graphics graphics) {
                super.paintComponent(graphics);
                Graphics2D g = (Graphics2D) graphics.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                if (highlighted) {
                    g.setPaint(new GradientPaint(0, 0, new Color(45, 39, 43), getWidth(), getHeight(), PANEL));
                } else {
                    g.setColor(PANEL);
                }
                g.fillRoundRect(0, 0, getWidth(), getHeight(), 32, 32);
                g.setColor(highlighted ? new Color(107, 83, 59) : STROKE);
                g.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 32, 32);
                g.dispose();
            }
        };
        panel.setOpaque(false);
        panel.setBorder(new EmptyBorder(18, 19, 18, 19));
        return panel;
    }

    static final class Disc extends JComponent {
        private BufferedImage artwork;
        private double angle;
        private long lastTick;
        private final Timer rotation = new Timer(32, event -> {
            long now = System.nanoTime();
            if (lastTick != 0) angle = (angle + Math.min(now - lastTick, 100_000_000L) / 1e9 * 1.50)
                    % (Math.PI * 2);
            lastTick = now;
            repaint();
        });

        Disc() {
            setPreferredSize(new Dimension(310, 300));
            setMinimumSize(new Dimension(140, 140));
        }

        void spinning(boolean enabled) {
            if (enabled && !rotation.isRunning()) {
                lastTick = System.nanoTime();
                rotation.start();
            } else if (!enabled && rotation.isRunning()) {
                rotation.stop();
                lastTick = 0;
            }
        }

        @Override public void removeNotify() {
            rotation.stop();
            super.removeNotify();
        }

        void artwork(BufferedImage image) {
            artwork = image;
            repaint();
        }

        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int size = Math.min(getWidth(), getHeight()) - 23;
            if (size <= 0) { g.dispose(); return; }
            int x = (getWidth() - size) / 2;
            int y = (getHeight() - size) / 2;
            int centerX = x + size / 2;
            int centerY = y + size / 2;
            g.setColor(new Color(10, 10, 13, 165));
            g.fillOval(x + 2, y + 10, size, size);
            g.setPaint(new GradientPaint(x, y, new Color(66, 55, 47), x + size, y + size, BACK));
            g.fillOval(x, y, size, size);
            for (int inset = 3; inset < size * .34; inset += 6) {
                g.setColor(inset % 3 == 0 ? STROKE : new Color(96, 73, 36));
                g.drawOval(x + inset, y + inset, size - 2 * inset, size - 2 * inset);
            }
            int cover = artwork == null ? size / 3 : (int) (size * .84);
            int coverX = centerX - cover / 2;
            int coverY = centerY - cover / 2;
            Graphics2D disc = (Graphics2D) g.create();
            disc.rotate(angle, centerX, centerY);
            if (artwork != null) {
                disc.setClip(new Ellipse2D.Double(coverX, coverY, cover, cover));
                double scale = Math.max((double) cover / artwork.getWidth(), (double) cover / artwork.getHeight());
                int w = (int) Math.ceil(artwork.getWidth() * scale);
                int h = (int) Math.ceil(artwork.getHeight() * scale);
                disc.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                disc.drawImage(artwork, centerX - w / 2, centerY - h / 2, w, h, null);
                disc.setClip(null);
            } else {
                disc.setPaint(new GradientPaint(coverX, coverY, new Color(222, 181, 91),
                        coverX + cover, coverY + cover, new Color(118, 83, 37)));
                disc.fillOval(coverX, coverY, cover, cover);
                disc.setColor(new Color(104, 74, 41));
                disc.drawOval(coverX + 7, coverY + 7, cover - 14, cover - 14);
                disc.fillRoundRect(centerX + 11, centerY - 2, Math.max(4, cover / 4), 4, 3, 3);
            }
            disc.setColor(new Color(225, 198, 143, 160));
            disc.drawArc(x + 11, y + 11, size - 22, size - 22, 22, 24);
            disc.dispose();
            g.setColor(BACK);
            g.fillOval(centerX - 6, centerY - 6, 12, 12);
            g.setColor(GOLD);
            g.drawOval(x, y, size, size);
            g.dispose();
        }
    }
}
