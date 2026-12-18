package dev.lumen.providers;

import dev.lumen.config.Config;
import dev.lumen.core.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class DiskProviderTest {
    private final Config config = new Config();

    @Test void catalogEscapesQuotesAndBoundsWork() {
        String sql = WindowsCatalog.sql(SearchQuery.parse("o'brien draft ext:pdf"), 999);
        assertTrue(sql.contains("o''brien"));
        assertTrue(sql.contains("TOP 200"));
        assertTrue(sql.contains("System.Search.Contents"));
        assertFalse(sql.contains("ext:"));
        assertNull(WindowsCatalog.sql(SearchQuery.parse("ext:txt"), 10));
        assertNull(WindowsCatalog.sql(SearchQuery.parse("*"), 10));
    }

    @Test void respectsFiltersAndExclusionsEvenForContentMatches() {
        var q = SearchQuery.parse("report ext:txt in:docs -private");
        assertNotNull(DiskProvider.score(config, null, q, "C:\\Docs\\xyz.txt", false, true));
        assertNull(DiskProvider.score(config, null, q, "C:\\Docs\\xyz.txt", false, false));
        for (String path : List.of("C:\\Docs\\Report.pdf", "C:\\Docs\\PRIVATE.txt",
                "C:\\Docs\\node_modules\\report.txt", "C:\\Other\\report.txt", "\\\\host\\Docs\\report.txt")) {
            assertNull(DiskProvider.score(config, null, q, path, false, true));
        }
    }

    @Test void routesFilesAndFoldersAndPrefersLocalDuplicate(@TempDir Path dir) {
        var store = new IndexStore(dir.resolve("index"));
        var local = IndexItem.file("Report.txt", "C:\\Docs\\Report.txt", "Local");
        store.replace(List.of(local));
        var usage = new UsageStore(dir.resolve("usage"));
        try (var disk = new DiskProvider(new Provider() {
            public String id() { return "fixture"; }
            public List<Hit> search(String q) { throw new AssertionError(); }
            public List<Hit> search(SearchQuery q) {
                return java.util.stream.Stream.of(
                    DiskProvider.score(config, null, q, "c:\\docs\\Report.txt", false, false),
                    DiskProvider.score(config, null, q, "D:\\Report.txt", false, false),
                    DiskProvider.score(config, null, q, "D:\\Report", true, false))
                    .filter(java.util.Objects::nonNull).toList();
            }
        })) {
            var engine = new SearchEngine(List.of(new IndexProvider(store, usage, config), disk), config, usage);
            var files = engine.search("files-only report");
            assertEquals(2, files.size());
            assertEquals(local, files.getFirst().item());
            assertEquals(1, engine.search("folders report").size());
            assertEquals(3, engine.search("files report").size());
            assertTrue(engine.search("apps report").isEmpty());
        } finally { usage.shutdown(); }
    }

    @Test void slowDiskCannotHoldLocalResults() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        Hit localHit = new Hit(IndexItem.app("Report", "report.exe"), 100);
        Provider local = new Provider() {
            public String id() { return "local"; }
            public boolean background() { return false; }
            public List<Hit> search(String q) { return List.of(localHit); }
        };
        try (var disk = new DiskProvider(new Provider() {
            public String id() { return "blocked"; }
            public List<Hit> search(String raw) {
                try { release.await(2, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
                return List.of();
            }
        }); var coordinator = new SearchCoordinator(new SearchEngine(List.of(local, disk), config, null), Runnable::run)) {
            assertEquals(40, disk.timeoutMillis());
            var updates = new LinkedBlockingQueue<SearchCoordinator.Update>();
            coordinator.submit("report", updates::add);
            var first = updates.poll(1, TimeUnit.SECONDS);
            assertNotNull(first);
            assertEquals(List.of(localHit), first.hits());
            if (!first.complete()) assertTrue(updates.poll(1, TimeUnit.SECONDS).complete());
        } finally { release.countDown(); }
    }
}
