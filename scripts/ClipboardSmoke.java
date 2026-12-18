package dev.lumen.providers;

import dev.lumen.config.Config;
import dev.lumen.core.*;
import dev.lumen.platform.ClipboardMonitor;
import java.nio.file.*;
import java.util.*;

/** Timed synthetic inputs only. No reads or writes to the user's clipboard. */
public class ClipboardSmoke {
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory(Path.of("target"), "clip-smoke-");
        var config = new Config();
        config.enableClipboardHistory = true;
        config.persistClipboardHistory = true;
        var file = dir.resolve("clipboard.db");
        var usage = new UsageStore(dir.resolve("usage.json"));
        try (var window = new ClipboardMonitor(() -> false, () -> false, ignored -> {})) {
            for (int i = 0; i < 100 && !window.listening(); i++) Thread.sleep(20);
            if (!window.listening()) throw new AssertionError("No listener");
            var provider = new ClipboardProvider(config, file);
            var engine = new SearchEngine(List.of(provider), config, usage);
            long[] times = new long[100];
            for (int i = 0; i < times.length; i++) {
                String value = "fixture " + i;
                long start = System.nanoTime();
                provider.addToHistory(value);
                if (!engine.search("clip").getFirst().item().path().equals(value)) throw new AssertionError();
                times[i] = System.nanoTime() - start;
            }
            long first = times[0];
            Arrays.sort(times);
            System.out.printf("Capture to search with async encryption first %.2f p50 %.2f p95 %.2f max %.2f ms%n",
                    first/1e6, times[49]/1e6, times[94]/1e6, times[99]/1e6);
            provider.shutdown();
            var restored = new ClipboardProvider(config, file);
            if (!new SearchEngine(List.of(restored),config,usage).search("clip").getFirst()
                    .item().path().equals("fixture 99")) throw new AssertionError("Missing encrypted entry");
            restored.clearHistory();
            if (Files.exists(file)) throw new AssertionError("Clear failed");
        } finally { usage.shutdown(); }
    }
}
