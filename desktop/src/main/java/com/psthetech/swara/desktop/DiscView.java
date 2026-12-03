package com.psthetech.swara.desktop;

import java.awt.*;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import javax.swing.*;

/** The expanded player's spinning artwork disc with a progress ring, as on the phone. */
final class DiscView extends JPanel {
    private final Poster.Cover source;
    private final BoundedRangeModel progress;
    private final Disc disc = new Disc();
    private final Timer spin;
    private double angle;
    private long last;

    DiscView(Poster.Cover source, BoundedRangeModel progress, JLabel title, JLabel artist,
             java.util.function.BooleanSupplier playing, JButton close) {
        super(new BorderLayout(0, 10));
        this.source = source;
        this.progress = progress;
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(12, 20, 16, 20));
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        top.setOpaque(false);
        top.add(close);
        add(top, BorderLayout.NORTH);
        add(disc, BorderLayout.CENTER);
        JLabel name = DesktopTheme.label("", 28, Font.BOLD, DesktopTheme.TEXT);
        JLabel by = DesktopTheme.label("", 15, Font.PLAIN, DesktopTheme.MUTED);
        JPanel names = new JPanel(new GridLayout(2, 1));
        names.setOpaque(false);
        for (JLabel label : new JLabel[]{name, by}) {
            label.setHorizontalAlignment(SwingConstants.CENTER);
            label.setMinimumSize(new Dimension(0, 0));
            names.add(label);
        }
        add(names, BorderLayout.SOUTH);
        spin = new Timer(33, event -> {
            long now = System.nanoTime();
            // One turn every 12 seconds while playing; paused, the disc holds its angle.
            if (playing.getAsBoolean()) angle = (angle + (now - last) / 1e9 * 30) % 360;
            last = now;
            name.setText(title.getText());
            by.setText(artist.getText());
            disc.repaint();
            Toolkit.getDefaultToolkit().sync();
        });
        spin.setInitialDelay(0);
    }

    @Override public void addNotify() {
        super.addNotify();
        last = System.nanoTime();
        spin.start();
    }

    @Override public void removeNotify() {
        spin.stop();
        super.removeNotify();
    }

    private final class Disc extends JComponent {
        private BufferedImage face;
        private String key;

        /** The artwork cut to a circle once, so each frame only has to rotate it. */
        private BufferedImage face(int size) {
            String wanted = source.seed() + "|" + System.identityHashCode(source.artwork()) + "|" + size;
            if (wanted.equals(key)) return face;
            BufferedImage square = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = square.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            if (source.artwork() == null) Poster.paint(g, source.seed(), 0, 0, size);
            else g.drawImage(source.artwork(), 0, 0, size, size, null);
            g.dispose();
            face = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
            g = face.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setPaint(new TexturePaint(square, new Rectangle(0, 0, size, size)));
            g.fillOval(0, 0, size, size);
            g.dispose();
            key = wanted;
            return face;
        }

        @Override protected void paintComponent(Graphics graphics) {
            int size = (int) (Math.min(getWidth(), getHeight()) * .82);
            if (size < 40) return;
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            double cx = getWidth() / 2.0, cy = getHeight() / 2.0, radius = size / 2.0;
            Color tint = Poster.first(source.seed());
            float glow = (float) (radius * 1.22);
            g.setPaint(new RadialGradientPaint((float) cx, (float) cy, glow, new float[]{.7f, 1f},
                    new Color[]{new Color(tint.getRed(), tint.getGreen(), tint.getBlue(), 90),
                            new Color(tint.getRed(), tint.getGreen(), tint.getBlue(), 0)}));
            g.fill(new Ellipse2D.Double(cx - glow, cy - glow, 2 * glow, 2 * glow));

            Graphics2D turning = (Graphics2D) g.create();
            turning.rotate(Math.toRadians(angle), cx, cy);
            turning.drawImage(face(size), (int) (cx - radius), (int) (cy - radius), null);
            turning.dispose();

            g.setStroke(new BasicStroke(1.5f));
            g.setColor(new Color(255, 255, 255, 60));
            g.draw(new Ellipse2D.Double(cx - radius, cy - radius, size, size));
            double hub = radius * .09;
            g.setColor(DesktopTheme.BACK);
            g.fill(new Ellipse2D.Double(cx - hub, cy - hub, 2 * hub, 2 * hub));
            g.setColor(new Color(255, 255, 255, 80));
            g.draw(new Ellipse2D.Double(cx - hub, cy - hub, 2 * hub, 2 * hub));

            double ring = radius + DesktopTheme.px(12);
            double done = progress.getValue() / (double) Math.max(1, progress.getMaximum());
            g.setStroke(new BasicStroke(DesktopTheme.px(4), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(DesktopTheme.STROKE);
            g.draw(new Ellipse2D.Double(cx - ring, cy - ring, 2 * ring, 2 * ring));
            g.setColor(DesktopTheme.GOLD);
            g.draw(new Arc2D.Double(cx - ring, cy - ring, 2 * ring, 2 * ring, 90, -360 * done, Arc2D.OPEN));
            g.dispose();
        }
    }
}
