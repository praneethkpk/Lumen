package dev.lumen.providers;

import dev.lumen.config.Config;
import dev.lumen.core.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class CatalogRecoveryTest {
    @Test void closingCatalogIsPermanent() {
        var catalog = new WindowsCatalog(new Config(), null);
        catalog.close();
        catalog.close();
        assertFalse(catalog.open());
        assertTrue(catalog.search("report").isEmpty());
        assertFalse(catalog.running());
    }

    @Test void localUnicodeResultsSurviveOfflineCatalog(@TempDir Path root) {
        var config = new Config();
        var store = new IndexStore(root.resolve("index.json"));
        var usage = new UsageStore(root.resolve("usage.json"));
        var catalog = new WindowsCatalog(config, usage);
        catalog.close();
        try (var disk = new DiskProvider(catalog)) {
            var names = List.of("東京", "नमस्ते", "café", "Україна", "مرحبا");
            store.replace(names.stream().map(s -> IndexItem.file(s + ".pdf",
                    root.resolve(s + ".pdf").toString(), "Documents")).toList());
            var engine = new SearchEngine(List.of(new IndexProvider(store, usage, config), disk), config, usage);
            for (String name : names) {
                assertTrue(disk.search(name).isEmpty());
                assertEquals(name + ".pdf", engine.search(name + " ext:pdf").getFirst().item().title());
            }
        } finally {
            usage.shutdown();
        }
    }
}
