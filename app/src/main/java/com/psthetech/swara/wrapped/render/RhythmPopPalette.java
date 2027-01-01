package com.psthetech.swara.wrapped.render;

/** Dark ground and chapter accents for Swara Wrapped. */
final class RhythmPopPalette {
    private static final int[][] COLORS = {
            {0xFF17132C, 0xFF292047, 0xFFD8BCFF},
            {0xFF171D26, 0xFF26363C, 0xFF96EDCC},
            {0xFF21162D, 0xFF39213C, 0xFFFFBC9A},
            {0xFF151A31, 0xFF23324C, 0xFFB1C9FF},
            {0xFF25182D, 0xFF362638, 0xFFFFD488},
            {0xFF20162A, 0xFF38253F, 0xFFFFAFC7}
    };

    static final int PAPER = 0xFFFFF8F1;

    private RhythmPopPalette() {}

    static int[] colors(int index) {
        return COLORS[Math.floorMod(index, COLORS.length)];
    }
}
