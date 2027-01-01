package com.psthetech.swara.ui.library;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class LibraryCardGridTest {
    @Test public void fitsWholeCardsAndKeepsOneColumnOnNarrowWindows() {
        assertEquals(1, LibraryCardGrid.columns(120, 160));
        assertEquals(2, LibraryCardGrid.columns(360, 160));
        assertEquals(4, LibraryCardGrid.columns(720, 160));
        assertEquals(1, LibraryCardGrid.columns(360, 256));
    }
}
