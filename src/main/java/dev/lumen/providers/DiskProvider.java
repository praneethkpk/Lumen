package dev.lumen.providers;

import dev.lumen.config.Config;
import dev.lumen.core.*;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.*;

/** A single native operation may outlive cancellation. Never accumulate a backlog of keystrokes. */
public final class DiskProvider implements Provider, AutoCloseable {
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1), Thread.ofPlatform().daemon().name("lumen-disk").factory());
    private final WindowsCatalog catalog;
    private volatile Provider source;
    private volatile boolean checked;

    public DiskProvider(Config config, UsageStore usage) {
        catalog = new WindowsCatalog(config, usage);
        worker.execute(() -> {
            if (EverythingProvider.isAvailable()) {
                source = new EverythingProvider(config, usage);
                checked = true;
                return;
            }
            System.err.println("[disk] Everything unavailable. Trying Windows Search.");
            source = catalog;
            if (!catalog.open()) System.err.println("[disk] Windows Search unavailable. Using configured roots.");
            checked = true;
        });
    }

    private volatile boolean sleeping;

    public void idle(boolean hide) {
        if (catalog == null || source != catalog || sleeping == hide) return;
        sleeping = hide;
        try {
            worker.execute(() -> {
                if (sleeping != hide) return;
                if (hide) catalog.sleep();
                else catalog.open();
            });
        } catch (RejectedExecutionException busy) {
            sleeping = false;
        }
    }

    public String status() {
        if (source instanceof EverythingProvider) return "Everything";
        if (source == catalog && catalog != null && catalog.running()) return "Windows Search";
        if (sleeping) return "Windows Search · paused until next search";
        return checked ? "Offline · using local folders" : "Checking availability…";
    }

    DiskProvider(Provider testSource) {
        catalog = null;
        source = testSource;
    }

    public String id() { return "disk"; }
    public int order() { return 20; }
    public int minQueryLength() { return 2; }
    public long timeoutMillis() {
        // Local results are delivered independently while a sleeping catalog starts.
        return catalog != null && source == catalog && !catalog.running() ? 1200 : 40;
    }
    public List<Hit> search(String raw) { return search(SearchQuery.parse(raw)); }

    public List<Hit> search(SearchQuery query) {
        Provider backend = source;
        if (backend == null || query.normalized().length() < 2 || query.recentHours() != null
                || (!query.kinds().isEmpty() && !query.kinds().contains(ItemKind.FILE)
                    && !query.kinds().contains(ItemKind.FOLDER))) return List.of();
        sleeping = false;
        Future<List<Hit>> job;
        long timeout = timeoutMillis();
        try {
            job = worker.submit(() -> backend.search(query));
        } catch (RejectedExecutionException busy) {
            return List.of();
        }
        try {
            return job.get(timeout, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException ignored) {
            // Keep local results. The external service may still be draining a reply.
        } finally {
            if (!job.isDone()) {
                job.cancel(true);
                worker.purge();
            }
        }
        return List.of();
    }

    static Hit score(Config config, UsageStore usage, SearchQuery query, String raw,
                     boolean folder, boolean contentMatch) {
        Path path;
        try {
            path = Path.of(raw);
        } catch (InvalidPathException ex) {
            return null;
        }
        if (!path.isAbsolute() || path.toString().startsWith("\\\\") || path.getParent() == null) return null;
        for (Path part : folder ? path : path.getParent()) {
            String name = part.toString();
            if (config.excludedDirs.stream().anyMatch(name::equalsIgnoreCase)) return null;
        }
        String name = path.getFileName().toString();
        String parent = path.getParent().toString();
        IndexItem item = folder ? IndexItem.folder(name, raw, parent) : IndexItem.file(name, raw, parent);
        IndexEntry entry = IndexEntry.of(item);
        if (!query.accepts(entry)) return null;
        int total = -50;
        for (String token : query.tokens()) {
            int score = FuzzyMatcher.scoreToken(token, entry.nameLower(), entry.nameAcronym(), entry.pathLower());
            if (score < 0) {
                if (!contentMatch || folder) return null;
                total = 1;
                break;
            }
            total += score;
        }
        if (usage != null) {
            total += usage.boostNormalized(entry.pathLower());
            if (entry.pathLower().equals(usage.preferred(query.normalized()))) total += 500;
        }
        return new Hit(item, total);
    }

    public void close() {
        worker.shutdownNow();
        if (catalog != null) catalog.close();
    }
}
