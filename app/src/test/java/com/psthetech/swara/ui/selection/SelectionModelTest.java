package com.psthetech.swara.ui.selection;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SelectionModelTest {
    private final SelectionModel<String> model = new SelectionModel<>(s -> s.charAt(0));

    @Test public void togglesAndReturnsItemsInListOrder() {
        model.toggle("c3");
        model.toggle("a1");
        model.toggle("b2");
        model.toggle("b2");

        assertEquals(Arrays.asList("a1", "c3"), model.selected(Arrays.asList("a1", "b2", "c3")));
    }

    @Test public void forgetsItemsThatLeaveTheList() {
        model.selectAll(Arrays.asList("a1", "b2"));
        model.retain(Arrays.asList("b2", "c3"));

        assertEquals(1, model.size());
        assertTrue(model.contains("b2"));
        assertFalse(model.contains("a1"));
    }
}
