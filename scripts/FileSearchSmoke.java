package dev.lumen.core;

import dev.lumen.config.Config;
import dev.lumen.providers.IndexProvider;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.time.*;
import java.util.List;
import java.util.function.BooleanSupplier;

/** Temporary test files only. No real user search paths or results printed. */
public class FileSearchSmoke {
    private static void await(String step, BooleanSupplier ready) throws Exception {
        for (int i=0; i<200; i++) {
            if (ready.getAsBoolean()) return;
            Thread.sleep(50);
        }
        throw new AssertionError(step);
    }
    public static void main(String[] args) throws Exception {
        Path temp = Files.createTempDirectory(Path.of("target").toAbsolutePath(), "file-search-");
        Path downloads = Files.createDirectory(temp.resolve("Downloads"));
        Path file = downloads.resolve("東京 résumé.pdf");
        var config = new Config();
        config.roots = List.of(downloads.toString());
        var store = new IndexStore(temp.resolve("index.json"));
        var usage = new UsageStore(temp.resolve("usage.json"));
        var engine = new SearchEngine(List.of(new IndexProvider(store,usage,config)),config,usage);
        var watcher = new IndexWatcher(config,store,null);
        try {
            watcher.start();
            await("watch setup", () -> watcher.watching(downloads));
            Files.writeString(file, "tiny");
            var yesterday = LocalDate.now().minusDays(1).atTime(12,0).atZone(ZoneId.systemDefault()).toInstant();
            Files.setLastModifiedTime(file, FileTime.from(yesterday));
            await("date and folder", () -> engine.search("resume pdfs yesterday in downloads").size()==1);
            if (!engine.search("pdfs larger than 1kb").isEmpty()) throw new AssertionError("size threshold");
            Files.writeString(file, "a".repeat(2000));
            await("size and modification", () -> engine.search("東京 pdfs larger than 1kb today").size()==1);
            if (!engine.search("pdfs yesterday").isEmpty()) throw new AssertionError("stale metadata");
            Files.delete(file);
            await("delete", () -> engine.search("pdfs today").isEmpty());
            System.out.println("PASS: local Unicode file creation, dates, size change, folder, removal");
        } finally {
            watcher.stopAndWait();
            usage.shutdown();
            Files.deleteIfExists(file);
        }
    }
}
