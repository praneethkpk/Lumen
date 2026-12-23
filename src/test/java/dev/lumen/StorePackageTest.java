package dev.lumen;

import dev.lumen.config.Config;
import dev.lumen.platform.StorePackage;
import dev.lumen.release.Updates;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class StorePackageTest {
    @Test void desktopSettingsAreCopiedOnlyOnce(@TempDir Path root) throws Exception {
        Path desktop = Files.createDirectory(root.resolve("Lumen"));
        Path state = root.resolve("LocalState");
        Files.writeString(desktop.resolve("config.json"), "{\"opacityPercent\":87}");
        Files.writeString(desktop.resolve("history"), "private");
        StorePackage.migrate(desktop, state);
        assertEquals(-1, Files.mismatch(desktop.resolve("config.json"), state.resolve("config.json")));
        assertFalse(Files.exists(state.resolve("history")));
        Files.writeString(state.resolve("config.json"), "{\"opacityPercent\":93}");
        StorePackage.migrate(desktop, state);
        assertEquals("{\"opacityPercent\":93}", Files.readString(state.resolve("config.json")));
        assertEquals("{\"opacityPercent\":87}", Files.readString(desktop.resolve("config.json")));
    }

    @Test void storeCannotSelfUpdate() throws Exception {
        String before = System.setProperty("lumen.store", "true");
        try {
            Config config = new Config();
            config.autoCheckUpdates = true;
            assertFalse(config.shouldCheckUpdates());
            assertFalse(Updates.canInstall(true));
            assertNull(Updates.check(true));
            assertThrows(java.io.IOException.class, () -> Updates.installAfterExit(null));
        } finally {
            if (before == null) System.clearProperty("lumen.store");
            else System.setProperty("lumen.store", before);
        }
    }
}
