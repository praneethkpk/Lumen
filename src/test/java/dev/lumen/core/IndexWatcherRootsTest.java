package dev.lumen.core;

import dev.lumen.config.Config;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.List;
import java.util.function.BooleanSupplier;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IndexWatcherRootsTest {
    @Test void simultaneousChangesKeepTheirOwnRoot(@TempDir Path dir) throws Exception {
        var left = Files.createDirectory(dir.resolve("first"));
        var right = Files.createDirectory(dir.resolve("second"));
        var config = new Config();
        config.roots = List.of(left.toString(), right.toString());
        var store = new IndexStore(dir.resolve("items.json"));
        var watcher = new IndexWatcher(config, store, null);
        watcher.start();
        try {
            await(() -> watcher.watching(left) && watcher.watching(right));
            var a = Files.writeString(left.resolve("alpha.txt"), "one");
            var b = Files.writeString(right.resolve("beta.txt"), "two");
            await(() -> store.entries().stream().anyMatch(e -> e.item().path().equals(a.toString()))
                    && store.entries().stream().anyMatch(e -> e.item().path().equals(b.toString())));
            Files.delete(a);
            Files.delete(b);
            await(() -> store.entries().stream().noneMatch(e -> e.item().path().startsWith(dir.toString())));
        } finally { watcher.stopAndWait(); }
    }

    private static void await(BooleanSupplier done) throws Exception {
        for (int i = 0; i < 200 && !done.getAsBoolean(); i++) Thread.sleep(25);
        assertTrue(done.getAsBoolean());
    }
}
