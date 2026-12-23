package dev.lumen.core;

import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DigitFilterTest {
    private static boolean allows(SearchSnapshot snapshot, String query) {
        return snapshot.candidateRows(0, SearchSnapshot.requiredBits(SearchQuery.parse(query))) != 0;
    }

    @Test void isolatesWordsBlocksAndPartialTail() {
        var rows = new java.util.ArrayList<IndexEntry>();
        for (int i = 0; i < 259; i++) {
            String name = switch (i) {
                case 0, 63, 64, 255, 256, 258 -> "invoice 1-2-3";
                default -> "invoice 999";
            };
            rows.add(IndexEntry.of(IndexItem.file(name, name, "")));
        }
        var snapshot = new SearchSnapshot(rows);
        long mask = SearchSnapshot.requiredBits(SearchQuery.parse("123"));
        assertEquals(Long.MIN_VALUE | 1, snapshot.candidateRows(0, mask));
        assertEquals(1, snapshot.candidateRows(64, mask));
        assertEquals(0, snapshot.candidateRows(128, mask));
        assertEquals(Long.MIN_VALUE, snapshot.candidateRows(192, mask));
        assertEquals(5, snapshot.candidateRows(256, mask));
    }

    @Test void preservesIndependentTokensAndPathMatches() {
        var item = IndexItem.file("report 1-2-3.pdf", "C:\\2026\\report 1-2-3.pdf", "");
        var index = new SearchSnapshot(List.of(IndexEntry.of(item)));
        assertTrue(allows(index, "123"));
        assertTrue(allows(index, "2026"));
        assertTrue(allows(index, "23 2026 1"));
        assertFalse(allows(index, "33"));
    }

    @Test void neverDropsMatchingDigitSubsequencesOrPathFragments() {
        Random rng = new Random(83);
        for (int i = 0; i < 1000; i++) {
            StringBuilder name = new StringBuilder("invoice");
            StringBuilder fuzzy = new StringBuilder();
            for (int j = 0; j < 15; j++) {
                int d = rng.nextInt(10);
                name.append('-').append(d);
                if (rng.nextBoolean() || j < 2) fuzzy.append(d);
            }
            String folder = Integer.toString(100000 + rng.nextInt(900000));
            var item = IndexItem.file(name.toString(), "C:\\" + folder + "\\" + name, "");
            var index = new SearchSnapshot(List.of(IndexEntry.of(item)));
            assertTrue(allows(index, fuzzy + " " + folder.substring(1, 5)));
        }
    }
}
