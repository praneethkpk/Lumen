package dev.lumen.config;

import dev.lumen.core.*;
import dev.lumen.providers.*;
import dev.lumen.util.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PreferenceImportTest {
    @TempDir Path dir;

    @Test void preferencesRoundTripWithoutCredentialsOrExecutionSettings() throws Exception {
        var source = new Config();
        source.freeLLMApiKey = "sensitive";
        source.enableAISearch = true;
        source.enableClipboardHistory = true;
        source.customCommands.put("test", "sensitive");
        source.overlayWidth = 845;
        source.theme = "High contrast";
        source.roots = List.of(dir.toString());
        source.disabledProviders = Set.of("calculator");
        source.bangs = Map.of("!w", "https://example.org/?q=%s");
        Path file = dir.resolve("settings.json");
        source.exportPreferences(file);
        assertFalse(Files.readString(file).contains("sensitive"));
        var tree = (com.fasterxml.jackson.databind.node.ObjectNode)Json.mapper().readTree(file.toFile());
        tree.put("enableAISearch", true);
        tree.put("enableClipboardHistory", true);
        tree.putObject("customCommands").put("other", "unexpected");
        Json.mapper().writeValue(file.toFile(), tree);
        var live = new Config();
        live.freeLLMApiKey = "preserved";
        live.importPreferences(file);
        assertEquals("preserved", live.freeLLMApiKey);
        assertFalse(live.enableAISearch);
        assertFalse(live.enableClipboardHistory);
        assertTrue(live.customCommands.isEmpty());
        assertEquals(source.bangs, live.bangs);
        assertEquals(source.disabledProviders, live.disabledProviders);
        assertEquals(source.roots, live.roots);
        assertEquals(845, live.overlayWidth);
        Json.mapper().writeValue(file.toFile(), live);
        assertEquals("High contrast", Config.readSettings(file).theme);
    }

    @Test void invalidImportDoesNotChangeCurrentSettings() throws Exception {
        var config = new Config();
        Path file = dir.resolve("bad.json");
        Files.writeString(file, "{\"theme\":\"Light\",\"webSearchUrl\":\"file:///tmp/%s\"}");
        assertThrows(IOException.class, () -> config.importPreferences(file));
        assertEquals("Dark", config.theme);
        assertFalse(Config.validWebTemplate("https://example.org/"));
        assertFalse(Config.validWebTemplate("javascript:%s"));
    }

    @Test void providerSwitchesApplyToAliasesAndBangsImmediately() {
        var config = new Config();
        config.bangs = Map.of("!w", "https://example.org/?q=%s");
        var engine = new SearchEngine(List.of(new WebSearchProvider(config)), config, null);
        assertEquals("https://example.org/?q=a%20b%26c", engine.search("!w a b&c").getFirst().item().path());
        config.disabledProviders = Set.of("web");
        assertTrue(engine.search("!w example").isEmpty());
        assertTrue(engine.search("web example").isEmpty());
        assertTrue(engine.search("example").isEmpty());
        config.disabledProviders = Set.of();
        assertFalse(engine.search("example").isEmpty());
    }
}
