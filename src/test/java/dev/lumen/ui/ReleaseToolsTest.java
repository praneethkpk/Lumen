package dev.lumen.ui;

import dev.lumen.config.Config;
import dev.lumen.core.IndexItem;
import java.nio.file.Path;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ReleaseToolsTest {
    @Test void diagnosticsExcludePrivateSettings(@TempDir Path dir) throws Exception {
        var config = new Config();
        config.freeLLMApiKey = "private-token";
        config.webSearchUrl = "https://example.org/private-query";
        config.hotkey = "private-setting";
        var file = dir.resolve("report.zip");
        Diagnostics.write(file, Diagnostics.summary(201, true), Diagnostics.settings(config));
        try (var zip = new ZipFile(file.toFile())) {
            assertEquals(2, zip.size());
            for (var name : java.util.List.of("system.txt", "settings.txt")) {
                var text = new String(zip.getInputStream(zip.getEntry(name)).readAllBytes(),
                        java.nio.charset.StandardCharsets.UTF_8);
                assertFalse(text.contains("private-"));
                assertFalse(text.contains(dir.toString()));
                assertTrue(text.contains(name.equals("system.txt") ? "Indexed items 201" : "Index limit"));
            }
        }
    }

    @Test void pausePreservesDailyPreference() {
        var config = new Config();
        assertEquals(dev.lumen.release.Updates.VERSION.contains("-beta."), config.shouldCheckUpdates());
        config.autoCheckUpdates = false;
        assertFalse(config.shouldCheckUpdates());
        config.autoCheckUpdates = true;
        config.holdUpdates = true;
        assertFalse(config.shouldCheckUpdates());
        config.holdUpdates = false;
        assertTrue(config.shouldCheckUpdates());
    }

    @Test void dragOnlyAbsoluteFileAndFolderPaths(@TempDir Path dir) {
        var path = dir.resolve("Résumé.pdf");
        assertEquals(path.toFile(), ResultDrag.dragFile(IndexItem.file("Report", path.toString(), "Docs")));
        assertEquals(dir.toFile(), ResultDrag.dragFile(IndexItem.folder("Docs", dir.toString(), "")));
        assertNull(ResultDrag.dragFile(IndexItem.app("App", path.toString())));
        assertNull(ResultDrag.dragFile(IndexItem.file("Relative", "test.txt", "Docs")));
    }
}
