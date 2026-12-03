package com.psthetech.swara.desktop;

import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import javax.swing.JComponent;

/** Swara's own cover art: a bold two-colour poster that is always the same for the same song. */
final class Poster {
    private static final int[][] PAIRS = {
            {0xFF3D81, 0xFFB000}, {0x4B2BE0, 0x00D1B2}, {0xFF5A1F, 0x3A0CA3},
            {0x00A878, 0xF4E409}, {0x7B2FF7, 0xFF8FAB}, {0x0057FF, 0xFF4D6D}};

    private Poster() {}

    static Color first(String seed) { return new Color(PAIRS[Math.floorMod(seed.hashCode(), PAIRS.length)][0]); }
    static Color second(String seed) { return new Color(PAIRS[Math.floorMod(seed.hashCode(), PAIRS.length)][1]); }

    static void paint(Graphics2D source, String seed, int x, int y, int size) {
        Graphics2D g = (Graphics2D) source.create(x, y, size, size);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int hash = seed.hashCode();
        g.setColor(first(seed));
        g.fillRect(0, 0, size, size);
        g.setColor(second(seed));
        switch (Math.floorMod(hash >> 8, 3)) {
            case 0 -> {
                g.setStroke(new BasicStroke(size / 11f));
                for (int r = size / 3; r < size * 2; r += size / 4) g.drawOval(-r / 2, size - r / 2, r, r);
            }
            case 1 -> {
                for (int i = 0; i < 5; i++) {
                    int height = size / 5 + Math.floorMod(hash >> (i * 3), size * 3 / 5 + 1);
                    g.fillRoundRect(size / 12 + i * size * 7 / 40, size - height, size / 8, height + size / 8,
                            size / 8, size / 8);
                }
            }
            default -> {
                g.fillOval(size / 4, -size / 5, size, size);
                g.setColor(first(seed));
                g.fillOval(size / 2, size / 12, size / 2, size / 2);
            }
        }
        g.dispose();
    }

    /** Rounded square showing the song's artwork, or its poster when it has none. */
    static final class Cover extends JComponent {
        private BufferedImage artwork;
        private String seed = "Swara";

        Cover(int side) { setPreferredSize(new Dimension(side, side)); }

        void show(String value, BufferedImage image) {
            seed = value;
            artwork = image;
            repaint();
        }

        BufferedImage artwork() { return artwork; }
        String seed() { return seed; }

        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            int size = Math.min(getWidth(), getHeight());
            int x = (getWidth() - size) / 2, y = (getHeight() - size) / 2;
            g.clip(new RoundRectangle2D.Float(x, y, size, size, size / 6f, size / 6f));
            if (artwork == null) Poster.paint(g, seed, x, y, size);
            else g.drawImage(artwork, x, y, size, size, null);
            g.dispose();
        }
    }
}
