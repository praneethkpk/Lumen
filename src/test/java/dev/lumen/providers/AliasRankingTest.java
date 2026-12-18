package dev.lumen.providers;

import dev.lumen.config.Config;
import dev.lumen.core.*;
import dev.lumen.util.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class AliasRankingTest {
    @TempDir Path dir;

    @Test void resolvesAliasesAndPreservesLiteralArguments() throws Exception {
        var file = dir.resolve("aliases.json");
        String exe = dir.resolve("My Editor.exe").toString();
        Json.mapper().writeValue(file.toFile(), Map.of("edit", exe, "bad", "relative.exe",
                "draft", Map.of("path", exe, "args", List.of("two words", "&", ""),
                        "workingDirectory", dir.toString())));
        var aliases = new AliasProvider(file);
        var config = new Config();
        var usage = new UsageStore(dir.resolve("usage"));
        try {
            var engine = new SearchEngine(List.of(new IndexProvider(new IndexStore(dir.resolve("index")),
                    usage, config), new CommandProvider(config), aliases), config, usage);
            assertEquals(exe, engine.search("apps EDIT").getFirst().item().path());
            assertTrue(engine.search("apps draft").isEmpty());
            assertTrue(aliases.search("bad").isEmpty());
            var command = aliases.command(engine.search("cmd draft").getFirst().item().path());
            assertEquals(List.of(exe, "two words", "&", ""), command.builder().command());
            assertEquals(dir.toFile(), command.builder().directory());
        } finally { usage.shutdown(); }
        Files.writeString(file, "{");
        assertTrue(new AliasProvider(file).empty());
    }

    @Test void groupPruningRetainsPinnedExactAndLateAppMatches() {
        var items = new ArrayList<IndexItem>();
        for (int i = 0; i < 66_000; i++) {
            items.add(IndexItem.file("report " + i, "C:\\Docs\\report " + i, "Docs"));
        }
        items.set(50_000, IndexItem.file("report", "C:\\Docs\\report", "Docs"));
        items.add(IndexItem.app("LateEditor", "C:\\Apps\\LateEditor.exe"));
        var store = new IndexStore(dir.resolve("index"));
        store.replace(items);
        var usage = new UsageStore(dir.resolve("usage"));
        try {
            var provider = new IndexProvider(store, usage, new Config());
            assertTrue(provider.search("report").stream().anyMatch(h -> h.item().equals(items.get(50_000))));
            var late = items.get(40_000);
            usage.pin(late.path());
            assertTrue(provider.search("report").stream().anyMatch(h -> h.item().equals(late)));
            assertEquals("LateEditor", provider.search("LateEditor").getFirst().item().title());
        } finally { usage.shutdown(); }
    }
}
