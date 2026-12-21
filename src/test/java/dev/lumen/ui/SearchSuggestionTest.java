package dev.lumen.ui;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SearchSuggestionTest {
    @Test void completesFiltersWithoutChangingUserText() {
        assertEquals("files Q4 Budget in downloads", OverlayControls.suggestion("files Q4 Budget in dow", 0));
        assertEquals("images Holiday past 7 days", OverlayControls.suggestion("images Holiday past", 2));
        assertEquals("PDFs this year", OverlayControls.suggestion("PDFs this y", 0));
        assertNull(OverlayControls.suggestion("web images in dow", 0));
        assertNull(OverlayControls.suggestion("images in dow", 1));
        assertNull(OverlayControls.suggestion("images in downloads", 0));
    }
}
