package com.psthetech.swara.ui.viewmodel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.psthetech.swara.domain.model.Song;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class LibraryUiStateTest {
    @Test
    public void recentlyAddedUsesDatesAndDoesNotChangeSourceOrdering() {
        List<Song> library = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            library.add(new Song(i, "Track " + i, "Artist", "Album", 0, 60_000, 0, 0, i));
        }

        List<Song> recent = LibraryViewModel.selectRecentlyAdded(library);

        assertEquals(10, recent.size());
        assertEquals(12, recent.get(0).getId());
        assertEquals(3, recent.get(9).getId());
        assertEquals(1, library.get(0).getId());
    }

    @Test
    public void onlyCurrentSearchCanPublishAfterBothSourcesFinish() {
        SearchViewModel.Request old = new SearchViewModel.Request("rain");
        old.mediaStoreReady = true;
        old.roomReady = true;

        SearchViewModel.Request replacement = new SearchViewModel.Request("rain");
        assertFalse(old.canPublish(replacement));
        assertFalse(old.canPublish(null));
        replacement.mediaStoreReady = true;
        assertFalse(replacement.canPublish(replacement));
        replacement.roomReady = true;
        assertTrue(replacement.canPublish(replacement));
    }
}
