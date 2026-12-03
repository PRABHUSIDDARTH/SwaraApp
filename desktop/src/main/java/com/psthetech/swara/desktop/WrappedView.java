package com.psthetech.swara.desktop;

import java.awt.*;
import java.util.List;
import javax.swing.*;

/** Wrapped as full pages, moved through with the side arrows or the arrow keys. */
final class WrappedView extends JPanel {
    private final List<WrappedStory.Page> pages;
    private final JPanel text = new JPanel();
    private final JButton back = new JButton();
    private final JButton forward = new JButton();
    private int index;

    WrappedView(List<WrappedStory.Page> pages) {
        super(new BorderLayout());
        this.pages = pages;
        setBorder(BorderFactory.createEmptyBorder(40, 8, 34, 8));
        text.setOpaque(false);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        arrow(back, "Previous page", "M15.41,7.41L14,6l-6,6 6,6 1.41,-1.41L10.83,12z", -1, "LEFT");
        arrow(forward, "Next page", "M10,6L8.59,7.41 13.17,12l-4.58,4.59L10,18l6,-6z", 1, "RIGHT");
        add(back, BorderLayout.WEST);
        add(text, BorderLayout.CENTER);
        add(forward, BorderLayout.EAST);
        show(0);
    }

    private void arrow(JButton button, String name, String shape, int step, String key) {
        button.setToolTipText(name);
        Symbols.apply(button, ignored -> shape, 32, false);
        button.addActionListener(event -> show(index + step));
        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key), name);
        getActionMap().put(name, new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) { show(index + step); }
        });
    }

    void show(int wanted) {
        index = Math.max(0, Math.min(pages.size() - 1, wanted));
        WrappedStory.Page page = pages.get(index);
        text.removeAll();
        text.add(Box.createVerticalGlue());
        add(page.heading(), 18, Font.PLAIN);
        if (!page.big().isEmpty()) add(page.big(), 40, Font.BOLD);
        text.add(Box.createVerticalStrut(DesktopTheme.px(18)));
        for (String line : page.lines()) add(line, page.big().isEmpty() ? 19 : 16, Font.BOLD);
        back.setEnabled(index > 0);
        forward.setEnabled(index < pages.size() - 1);
        text.revalidate();
        repaint();
    }

    private void add(String value, int size, int weight) {
        String safe = value.replace("&", "&amp;").replace("<", "&lt;");
        JLabel label = DesktopTheme.label("<html><div style='width:" + DesktopTheme.px(200) + "px'>" + safe
                + "</div></html>", size, weight, Color.WHITE);
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        label.setBorder(BorderFactory.createEmptyBorder(3, 6, 3, 0));
        text.add(label);
    }

    @Override protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        String seed = pages.get(index).seed();
        Color tint = Poster.first(seed);
        g.setPaint(new GradientPaint(0, 0, tint.darker(), 0, getHeight(), DesktopTheme.BACK));
        g.fillRect(0, 0, getWidth(), getHeight());
        int art = getWidth() * 2 / 3;
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, .55f));
        Poster.paint(g, seed, getWidth() - art * 3 / 4, -art / 4, art);
        g.setComposite(AlphaComposite.SrcOver);
        // Where you are in the story.
        int gap = 3, width = (getWidth() - 24 - gap * (pages.size() - 1)) / pages.size();
        for (int i = 0; i < pages.size(); i++) {
            g.setColor(i <= index ? Color.WHITE : new Color(255, 255, 255, 70));
            g.fillRoundRect(12 + i * (width + gap), 14, width, 4, 4, 4);
        }
        g.dispose();
    }
}
