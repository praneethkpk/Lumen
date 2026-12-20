package dev.lumen.providers;

import dev.lumen.config.Config;
import dev.lumen.core.*;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.*;

/** Windows integration check. Reports counts and times without printing personal file names. */
public class CatalogSmoke {
    public static void main(String[] args) throws Exception {
        try (var catalog = new WindowsCatalog(new Config(), null)) {
            if (!catalog.open()) throw new AssertionError("Catalog not available");
            // Only terminate the catalog child created by this isolated smoke test.
            var worker = ProcessHandle.current().children().filter(child -> child.info().command()
                    .orElse("").endsWith("CatalogWorker.exe")).findFirst();
            if (worker.isPresent()) {
                worker.get().destroyForcibly();
                worker.get().onExit().get(5, TimeUnit.SECONDS);
                catalog.search("report");
                if (!catalog.running()) throw new AssertionError("Catalog did not restart");
                System.out.println("PASS: reconnected after worker exit");
            }
            long[] samples = new long[40];
            int matched = 0;
            for (int i = -5; i < samples.length; i++) {
                long start = System.nanoTime();
                var hits = catalog.search(args.length == 0 ? "report" : args[0]);
                if (i >= 0) {
                    samples[i] = System.nanoTime() - start;
                    if (!hits.isEmpty()) matched++;
                }
            }
            Arrays.sort(samples);
            System.out.printf("Nonempty %d/40, p50 %.2f ms, p95 %.2f ms%n",
                    matched, samples[20]/1e6, samples[37]/1e6);
            if (matched == 0) throw new AssertionError("Choose an indexed term with matches");
        }
        var config = new Config();
        var store = new IndexStore(Path.of("target/compare/index.json"));
        store.replace(SyntheticCorpus.build());
        var usage = new UsageStore(Path.of("target/compare/usage.json"));
        var local = new IndexProvider(store, usage, config);
        try (var disk = new DiskProvider(config, usage)) {
            for (int i = 0; i < 100 && disk.search("report").isEmpty(); i++) Thread.sleep(50);
            if (disk.search("report").isEmpty()) throw new AssertionError("Disk provider unavailable");
            if (disk.status().equals("Windows Search")) {
                disk.idle(true);
                for (int i = 0; i < 100 && disk.status().equals("Windows Search"); i++) Thread.sleep(20);
                if (!disk.status().contains("paused")) throw new AssertionError("Catalog did not pause");
                long wake = System.nanoTime();
                disk.idle(false);
                if (disk.search("report").isEmpty()) throw new AssertionError("Lost first disk query after idle");
                System.out.printf("First catalog reply after restart %.2f ms%n", (System.nanoTime()-wake)/1e6);
            }
            measure(new SearchEngine(List.of(local), config, usage));
            measure(new SearchEngine(List.of(local, disk), config, usage));
        } finally {
            usage.shutdown();
        }
    }

    static void measure(SearchEngine engine) throws Exception {
        long[] first = new long[80], last = new long[80];
        try (var coordinator = new SearchCoordinator(engine, Runnable::run)) {
            for (int i = -20; i < first.length; i++) {
                var done = new CompletableFuture<Long>();
                var initial = new CompletableFuture<Long>();
                long start = System.nanoTime();
                coordinator.submit("report", update -> {
                    long elapsed = System.nanoTime() - start;
                    if (!update.hits().isEmpty()) initial.complete(elapsed);
                    if (update.complete()) done.complete(elapsed);
                });
                long a = initial.get(1, TimeUnit.SECONDS), b = done.get(1, TimeUnit.SECONDS);
                if (i >= 0) { first[i] = a; last[i] = b; }
            }
        }
        Arrays.sort(first);
        Arrays.sort(last);
        System.out.printf("First p50/p95 %.2f/%.2f ms, complete %.2f/%.2f ms%n",
                first[40]/1e6, first[75]/1e6, last[40]/1e6, last[75]/1e6);
    }
}
