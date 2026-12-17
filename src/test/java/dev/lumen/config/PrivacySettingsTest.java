package dev.lumen.config;

import dev.lumen.util.Json;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class PrivacySettingsTest {
    @Test void oldDefaultsCannotGrantConsent(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("config.json");
        Files.writeString(file, """
            {"enableAISearch":true,"persistClipboardHistory":true,"hotkey":"CTRL+SPACE"}
            """);
        Config upgraded = Config.readSettings(file);
        for (Config config : new Config[]{new Config(), upgraded}) {
            assertFalse(config.enableAISearch);
            assertFalse(config.enableClipboardHistory);
            assertFalse(config.persistClipboardHistory);
        }
        assertEquals("CTRL+SPACE", upgraded.hotkey);
        upgraded.enableClipboardHistory = upgraded.persistClipboardHistory = upgraded.enableAISearch = true;
        Json.mapper().writeValue(file.toFile(), upgraded);
        Config restored = Config.readSettings(file);
        assertTrue(restored.enableAISearch && restored.enableClipboardHistory && restored.persistClipboardHistory);
    }
}
