package dev.lumen.content;

import dev.lumen.config.Config;
import dev.lumen.core.SearchQuery;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import java.nio.file.*;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ContentTest {
    private Path folder;
    @BeforeEach void setup() throws Exception {
        // The default JUnit temp folder is under AppData, which must never be crawled.
        folder = Files.createTempDirectory(Path.of("target").toAbsolutePath(), "fts-test-");
    }
    private Path file() { return folder.resolve("content.db"); }
    private Policy policy() {
        return new Policy(List.of(folder.toString()), "txt,md", List.of("*.private.txt", "Private"), 100, 65536);
    }

    @Test void optInAndBattery() throws Exception {
        assertFalse(new Config().contentEnabled);
        assertFalse(Crawl.run(file(), policy(), () -> false));
        assertFalse(Files.exists(file()));
        try (var source = new ContentProvider(file())) {
            assertTrue(source.background());
            assertTrue(source.search("invoice").isEmpty());
        }
    }

    @Test void filtersBinaryAndExcludedFolders() throws Exception {
        for (String name : List.of("Private", "node_modules", "AppData")) {
            Files.writeString(Files.createDirectory(folder.resolve(name)).resolve("a.txt"), "hidden");
        }
        Files.writeString(folder.resolve("a.private.txt"), "hidden");
        Files.writeString(folder.resolve("a.txt"), "hidden\0binary");
        Files.writeString(folder.resolve("a.md"), "visible " + " ".repeat(Documents.LIMIT) + "hidden");
        Crawl.run(file(), policy(), () -> true);
        try (var source = new ContentProvider(file())) {
            assertTrue(source.lookup(SearchQuery.parse("hidden")).isEmpty());
            assertEquals(1, source.lookup(SearchQuery.parse("visible")).size());
        }
    }

    @Test void filterBeforeCutoffAndRejectStaleText() throws Exception {
        for (int i = 0; i < 80; i++) Files.writeString(folder.resolve(i + ".txt"), "needle");
        var filePath = Files.writeString(folder.resolve("notes.md"), "needle " + "extra ".repeat(60));
        Crawl.run(file(), policy(), () -> true);
        try (var source = new ContentProvider(file())) {
            var query = SearchQuery.parse("needle ext:md");
            assertEquals(1, source.lookup(query).size());
            Files.writeString(filePath, "changed");
            assertTrue(source.lookup(SearchQuery.parse("extra")).isEmpty());
        }
    }

    @Test void phraseUpdateAndDeletion() throws Exception {
        var path = Files.writeString(folder.resolve("memo.txt"), "invoice number 42");
        try (var source = new ContentProvider(file())) {
            for (int i = 0; i < 2; i++) Crawl.run(file(), policy(), () -> true);
            var hits = source.lookup(SearchQuery.parse("\"invoice number\""));
            assertEquals(1, hits.size());
            assertTrue(hits.getFirst().snippet().contains("【invoice number】"));
            assertTrue(source.lookup(SearchQuery.parse("\"invoice 42\"")).isEmpty());
            assertTrue(source.lookup(SearchQuery.parse("invoice ext:pdf")).isEmpty());
            Files.writeString(path, "balance");
            Crawl.run(file(), policy(), () -> true);
            assertTrue(source.lookup(SearchQuery.parse("invoice")).isEmpty());
            assertEquals(1, source.lookup(SearchQuery.parse("balance")).size());
            Files.delete(path);
            Crawl.run(file(), policy(), () -> true);
            assertTrue(source.lookup(SearchQuery.parse("balance")).isEmpty());
        }
    }
}
