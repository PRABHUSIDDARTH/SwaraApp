package com.psthetech.swara.desktop;

import java.awt.*;
import java.awt.geom.Path2D;
import java.util.regex.Pattern;
import javax.swing.*;
import javax.swing.plaf.basic.BasicButtonUI;

/** The phone app's player icons, drawn from the same 24x24 vector paths. */
final class Symbols {
    static final String PLAY = "M8,5v14l11,-7z";
    static final String PAUSE = "M6,19h4V5H6v14zM14,5v14h4V5h-4z";
    static final String NEXT = "M6,18l8.5,-6L6,6v12zM16,6v12h2V6h-2z";
    static final String PREVIOUS = "M6,6h2v12H6zm3.5,6l8.5,6V6z";
    static final String SHUFFLE = "M10.59,9.17L5.41,4 4,5.41l5.17,5.17 1.42,-1.41zM14.5,4l2.04,2.04L4,18.59 5.41,20 17.96,7.46 20,9.5V4h-5.5zM14.83,13.41l-1.41,1.41 3.13,3.13L14.5,20H20v-5.5l-2.04,2.04 -3.13,-3.13z";
    static final String REPEAT = "M7,7h10v3l4,-4 -4,-4v3H5v6h2V7zM17,17H7v-3l-4,4 4,4v-3h12v-6h-2v4z";
    static final String REPEAT_ONE = REPEAT + "M13,15V9h-1l-2,1v1h1.5v4H13z";
    static final String LIKED = "M12,21.35l-1.45,-1.32C5.4,15.36 2,12.28 2,8.5 2,5.42 4.42,3 7.5,3c1.74,0 3.41,0.81 4.5,2.09C13.09,3.81 14.76,3 16.5,3 19.58,3 22,5.42 22,8.5c0,3.78 -3.4,6.86 -8.55,11.54L12,21.35z";
    static final String LIKE = "M16.5,3c-1.74,0 -3.41,0.81 -4.5,2.09C10.91,3.81 9.24,3 7.5,3 4.42,3 2,5.42 2,8.5c0,3.78 3.4,6.86 8.55,11.54L12,21.35l1.45,-1.32C18.6,15.36 22,12.28 22,8.5 22,5.42 19.58,3 16.5,3zM12.1,18.55l-0.1,0.1 -0.1,-0.1C7.14,14.24 4,11.39 4,8.5 4,6.5 5.5,5 7.5,5c1.54,0 3.04,0.99 3.57,2.36h1.87C13.46,5.99 14.96,5 16.5,5c2,0 3.5,1.5 3.5,3.5 0,2.89 -3.14,5.74 -8,10.05z";
    static final String EQUALIZER = "M10,20h4V4h-4v16zm-6,0h4v-8H4v8zM16,9v11h4V9h-4z";
    static final String MIC = "M12,14c1.66,0 3,-1.34 3,-3V5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v6c0,1.66 1.34,3 3,3zM17.3,11c0,3 -2.54,5.1 -5.3,5.1S6.7,14 6.7,11H5c0,3.41 2.72,6.23 6,6.72V21h2v-3.28c3.28,-0.48 6,-3.3 6,-6.72h-1.7z";
    static final String TIMER = "M11.99,2C6.47,2 2,6.48 2,12s4.47,10 9.99,10C17.52,22 22,17.52 22,12S17.52,2 11.99,2zM12,20c-4.42,0 -8,-3.58 -8,-8s3.58,-8 8,-8 8,3.58 8,8 -3.58,8 -8,8zM12.5,7L11,7v6l5.25,3.15 0.75,-1.23 -4.5,-2.67z";
    static final String SPEAKER = "M3,9v6h4l5,5V4L7,9H3zm13.5,3c0,-1.77 -1.02,-3.29 -2.5,-4.03v8.05c1.48,-0.73 2.5,-2.25 2.5,-4.02zM14,3.23v2.06c2.89,0.86 5,3.54 5,6.71s-2.11,5.85 -5,6.71v2.06c4.01,-0.91 7,-4.49 7,-8.77s-2.99,-7.86 -7,-8.77z";
    static final String STOP = "M6,6h12v12H6z";
    static final String MINI = "M19,11h-8v6h8v-6zM21,3H3C1.9,3 1,3.9 1,5v14C1,20.1 1.9,21 3,21h18C22.1,21 23,20.1 23,19V5C23,3.9 22.1,3 21,3zM21,19H3V5h18v14z";
    static final String EXPAND = "M7.41,15.41L12,10.83l4.59,4.58L18,14l-6,-6 -6,6z";
    static final String COLLAPSE = "M7.41,8.59L12,13.17l4.59,-4.58L18,10l-6,6 -6,-6z";

    private static final Pattern TOKEN = Pattern.compile("[A-Za-z]|-?(?:\\d*\\.\\d+|\\d+)");

    private Symbols() {}

    /** Supports the commands these icons use: M, L, H, V, C, S and Z. */
    static Path2D shape(String data) {
        java.util.List<String> tokens = TOKEN.matcher(data).results().map(match -> match.group()).toList();
        Path2D.Double path = new Path2D.Double(Path2D.WIND_NON_ZERO);
        double x = 0, y = 0, startX = 0, startY = 0, controlX = 0, controlY = 0;
        char command = 'M';
        int[] at = {0};
        while (at[0] < tokens.size()) {
            if (Character.isLetter(tokens.get(at[0]).charAt(0))) command = tokens.get(at[0]++).charAt(0);
            char kind = Character.toUpperCase(command);
            double baseX = Character.isLowerCase(command) ? x : 0, baseY = Character.isLowerCase(command) ? y : 0;
            java.util.function.DoubleSupplier next = () -> Double.parseDouble(tokens.get(at[0]++));
            boolean curved = false;
            switch (kind) {
                case 'M' -> {
                    x = baseX + next.getAsDouble();
                    y = baseY + next.getAsDouble();
                    path.moveTo(x, y);
                    startX = x;
                    startY = y;
                    command = Character.isLowerCase(command) ? 'l' : 'L';
                }
                case 'L' -> {
                    x = baseX + next.getAsDouble();
                    y = baseY + next.getAsDouble();
                    path.lineTo(x, y);
                }
                case 'H' -> path.lineTo(x = baseX + next.getAsDouble(), y);
                case 'V' -> path.lineTo(x, y = baseY + next.getAsDouble());
                case 'C', 'S' -> {
                    double firstX = 2 * x - controlX, firstY = 2 * y - controlY;
                    if (kind == 'C') {
                        firstX = baseX + next.getAsDouble();
                        firstY = baseY + next.getAsDouble();
                    }
                    controlX = baseX + next.getAsDouble();
                    controlY = baseY + next.getAsDouble();
                    x = baseX + next.getAsDouble();
                    y = baseY + next.getAsDouble();
                    path.curveTo(firstX, firstY, controlX, controlY, x, y);
                    curved = true;
                }
                case 'Z' -> {
                    path.closePath();
                    x = startX;
                    y = startY;
                }
                default -> throw new IllegalArgumentException("Unsupported path command " + command);
            }
            if (!curved) {
                controlX = x;
                controlY = y;
            }
        }
        return path;
    }

    /**
     * Shows a button as an icon only. Its text stays as the state the icon is chosen from, so
     * everything that reads or mirrors that text keeps working.
     *
     * @param round a filled gold circle, used for play
     */
    static void apply(JButton button, java.util.function.Function<String, String> icon, int size, boolean round) {
        button.setUI(new BasicButtonUI() {
            @Override public Dimension getPreferredSize(JComponent component) {
                int side = DesktopTheme.px(round ? size + 24 : size + 16);
                return new Dimension(side, side);
            }

            @Override public void paint(Graphics graphics, JComponent component) {
                Graphics2D g = (Graphics2D) graphics.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                int width = component.getWidth(), height = component.getHeight();
                int circle = Math.min(width, height) - 2;
                ButtonModel model = button.getModel();
                boolean hover = button.isEnabled() && (model.isRollover() || model.isPressed());
                if (round || hover || button.hasFocus()) {
                    g.setColor(round ? (button.isEnabled() ? DesktopTheme.GOLD : DesktopTheme.STROKE)
                            : new Color(255, 255, 255, 24));
                    g.fillOval((width - circle) / 2, (height - circle) / 2, circle, circle);
                }
                double scale = DesktopTheme.px(size) / 24.0;
                g.translate((width - 24 * scale) / 2, (height - 24 * scale) / 2);
                g.scale(scale, scale);
                g.setColor(round ? DesktopTheme.BACK : !button.isEnabled() ? DesktopTheme.STROKE
                        : model.isSelected() || icon.apply(button.getText()).equals(LIKED) ? DesktopTheme.GOLD : DesktopTheme.TEXT);
                g.fill(shape(icon.apply(button.getText())));
                g.dispose();
            }
        });
        button.setOpaque(false);
        button.setContentAreaFilled(false);
        button.setBorder(null);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        if (button.getAccessibleContext().getAccessibleName() == null || button.getToolTipText() != null) {
            button.getAccessibleContext().setAccessibleName(button.getToolTipText());
        }
    }
}
