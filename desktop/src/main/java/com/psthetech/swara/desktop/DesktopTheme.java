package com.psthetech.swara.desktop;

import java.awt.*;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.basic.BasicButtonUI;

final class DesktopTheme {
    static final Color BACK = new Color(18, 14, 28);
    static final Color PANEL = new Color(30, 23, 46);
    static final Color STROKE = new Color(70, 57, 100);
    static final Color TEXT = new Color(247, 240, 232);
    static final Color MUTED = new Color(184, 174, 208);
    static final Color GOLD = new Color(255, 176, 0);
    static final Color SELECTED = new Color(61, 42, 104);

    private static final java.util.prefs.Preferences PREFS =
            java.util.prefs.Preferences.userNodeForPackage(DesktopTheme.class);
    private static final String SIZE = "swara.fontSize";
    private static float zoom = Math.max(.8f, Math.min(1.8f, PREFS.getFloat("zoom", 1f)));

    private DesktopTheme() {}

    /** Display size sets the base scale; the user's zoom (Ctrl +/-/0) multiplies it. */
    static float scale() {
        if (GraphicsEnvironment.isHeadless()) return zoom;
        Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
        float automatic = Math.min(screen.width / 1600f, screen.height / 940f);
        return Math.max(1f, Math.min(2f, automatic)) * zoom;
    }

    static int px(int value) { return Math.round(value * scale()); }

    static void zoom(int step) {
        zoom = step == 0 ? 1f : Math.max(.8f, Math.min(1.8f, zoom + step * .1f));
        PREFS.putFloat("zoom", zoom);
    }

    static void font(JComponent component, int style, int size) {
        component.putClientProperty(SIZE, size);
        component.setFont(new Font(Font.SANS_SERIF, style, px(size)));
    }

    static void rescale(Component component) {
        if (component instanceof JComponent item && item.getClientProperty(SIZE) instanceof Integer size) {
            item.setFont(item.getFont().deriveFont((float) px(size)));
        }
        if (component instanceof Container parent) {
            for (Component child : parent.getComponents()) rescale(child);
        }
    }

    static void defaults() {
        Font base = new Font(Font.SANS_SERIF, Font.PLAIN, px(13));
        for (String key : new String[] {"Label", "Button", "TextField", "List", "ComboBox", "MenuItem",
                "ToolTip", "OptionPane.message", "OptionPane.button", "CheckBox", "Table"}) {
            String name = key.startsWith("OptionPane") ? key + "Font" : key + ".font";
            UIManager.put(name, new javax.swing.plaf.FontUIResource(base));
        }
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
        font(label, weight, size);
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
        button.setBorder(new EmptyBorder(px(9), px(13), px(9), px(13)));
        button.setForeground(accent ? BACK : TEXT);
        font(button, Font.BOLD, 13);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    /** A dark drop-down that matches the buttons. */
    static void combo(JComboBox<?> box) {
        box.setUI(new javax.swing.plaf.basic.BasicComboBoxUI() {
            @Override protected JButton createArrowButton() {
                JButton arrow = new javax.swing.plaf.basic.BasicArrowButton(SwingConstants.SOUTH,
                        PANEL, PANEL, TEXT, PANEL);
                arrow.setBorder(new EmptyBorder(0, 0, 0, 0));
                return arrow;
            }

            @Override public void paintCurrentValueBackground(Graphics g, Rectangle bounds, boolean focused) {
                g.setColor(PANEL);
                g.fillRect(bounds.x, bounds.y, bounds.width, bounds.height);
            }
        });
        box.setBackground(PANEL);
        box.setForeground(TEXT);
        box.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(STROKE),
                new EmptyBorder(px(5), px(8), px(5), px(6))));
        box.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                                    boolean selected, boolean focused) {
                super.getListCellRendererComponent(list, value, index, selected, focused);
                setBackground(selected && index >= 0 ? SELECTED : PANEL);
                setForeground(TEXT);
                return this;
            }
        });
    }

    static void slider(JSlider slider) {
        slider.setOpaque(false);
        slider.setUI(new javax.swing.plaf.basic.BasicSliderUI(slider) {
            /** A click or drag moves the handle to the pointer, not by a fixed step. */
            @Override protected TrackListener createTrackListener(JSlider owner) {
                return new TrackListener() {
                    private void follow(java.awt.event.MouseEvent event) {
                        if (slider.isEnabled() && SwingUtilities.isLeftMouseButton(event)) {
                            slider.setValue(valueForXPosition(event.getX()));
                        }
                    }
                    @Override public void mousePressed(java.awt.event.MouseEvent event) {
                        if (!slider.isEnabled() || !SwingUtilities.isLeftMouseButton(event)) return;
                        slider.requestFocusInWindow();
                        slider.setValueIsAdjusting(true);
                        follow(event);
                    }
                    @Override public void mouseDragged(java.awt.event.MouseEvent event) { follow(event); }
                    @Override public void mouseReleased(java.awt.event.MouseEvent event) {
                        slider.setValueIsAdjusting(false);
                    }
                };
            }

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

    /** A flat, left-aligned sidebar entry. */
    static void link(JButton button) {
        button(button, false);
        button.setUI(new BasicButtonUI() {
            @Override public void paint(Graphics graphics, JComponent component) {
                ButtonModel model = button.getModel();
                if (model.isSelected() || model.isRollover() || button.hasFocus()) {
                    Graphics2D g = (Graphics2D) graphics.create();
                    g.setColor(model.isSelected() ? SELECTED : STROKE);
                    g.fillRoundRect(0, 0, component.getWidth(), component.getHeight(), 14, 14);
                    g.dispose();
                }
                super.paint(graphics, component);
            }
        });
        button.setHorizontalAlignment(SwingConstants.LEFT);
    }

    /** The page banner: a large colour poster whose palette follows the page. */
    static final class Hero extends JPanel {
        private String seed = "Home";

        Hero() {
            setOpaque(false);
            setBorder(new EmptyBorder(12, 22, 14, 22));
        }

        void seed(String value) {
            seed = value;
            repaint();
        }

        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.clip(new java.awt.geom.RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 28, 28));
            Color from = Poster.first(seed);
            g.setPaint(new GradientPaint(0, 0, from.darker(), getWidth(), getHeight(), from));
            g.fillRect(0, 0, getWidth(), getHeight());
            int art = getHeight() * 3 / 2;
            Poster.paint(g, seed, getWidth() - art, -getHeight() / 4, art);
            g.setPaint(new GradientPaint(getWidth() - art, 0, from, getWidth() - art / 2, 0,
                    new Color(from.getRed(), from.getGreen(), from.getBlue(), 0)));
            g.fillRect(getWidth() - art, 0, art / 2, getHeight());
            g.dispose();
        }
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

    /** Like FlowLayout, but reports the height of all wrapped rows so buttons are never cut off. */
    static final class WrapLayout extends FlowLayout {
        WrapLayout(int align, int hgap, int vgap) { super(align, hgap, vgap); }

        @Override public Dimension preferredLayoutSize(Container target) {
            Insets insets = target.getInsets();
            int available = target.getWidth() > 0 ? target.getWidth() : Integer.MAX_VALUE;
            int limit = available - insets.left - insets.right - 2 * getHgap();
            int row = 0, rowHeight = 0, width = 0, height = 0;
            for (Component child : target.getComponents()) {
                if (!child.isVisible()) continue;
                Dimension size = child.getPreferredSize();
                if (row > 0 && row + getHgap() + size.width > limit) {
                    height += rowHeight + getVgap();
                    row = 0;
                    rowHeight = 0;
                }
                row += (row > 0 ? getHgap() : 0) + size.width;
                rowHeight = Math.max(rowHeight, size.height);
                width = Math.max(width, row);
            }
            return new Dimension(width + insets.left + insets.right + 2 * getHgap(),
                    height + rowHeight + insets.top + insets.bottom + 2 * getVgap());
        }

        @Override public Dimension minimumLayoutSize(Container target) { return preferredLayoutSize(target); }
    }

    /** Fills the viewport, and scrolls vertically only when the content cannot fit. */
    static final class Page extends JPanel implements Scrollable {
        Page(Component content) {
            super(new BorderLayout());
            setOpaque(false);
            add(content);
        }
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return px(16); }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return r.height; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() {
            return getParent() != null && getParent().getHeight() >= getPreferredSize().height;
        }
    }
}
