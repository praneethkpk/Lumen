package dev.lumen.content;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.lumen.config.Config;
import dev.lumen.core.*;
import dev.lumen.providers.Provider;

import java.io.IOException;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;

public final class ContentProvider implements Provider, AutoCloseable {
    private final Path file;
    // Only the manager and background searches wait for database access, never JavaFX.
    private final Object databaseLock = new Object();
    private final ScheduledExecutorService queue = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("content-manager").factory());
    private volatile Process worker;
    private volatile String status = "Off";
    private volatile boolean ready;
    private volatile long revision;
    private ScheduledFuture<?> task;

    private final Class<?> workerClass;

    public ContentProvider(Path file) { this(file, Crawl.class); }
    ContentProvider(Path file, Class<?> workerClass) {
        this.file = file;
        this.workerClass = workerClass;
    }
    public String id() { return "content"; }
    public List<String> aliases() { return List.of("content"); }
    public int minQueryLength() { return 3; }
    public String status() {
        try {
            long size = 0;
            for (String suffix : List.of("", "-wal", "-shm")) {
                Path p = Path.of(file + suffix);
                if (Files.exists(p)) size += Files.size(p);
            }
            return status + String.format(" · %,.1f MiB", size / 1048576.0);
        } catch (IOException ex) { return status; }
    }

    public synchronized void configure(Config config, boolean reset) {
        long ticket = ++revision;
        resetPending |= reset;
        ready = false;
        if (task != null) task.cancel(false);
        if (worker != null) worker.destroyForcibly();
        boolean enabled = config.contentEnabled;
        Policy policy = enabled ? Policy.from(config) : null;
        status = reset ? "Clearing…" : enabled ? "Starting…" : "Off";
        task = queue.scheduleWithFixedDelay(() -> {
            if (revision != ticket) return;
            try {
                Path stamp = Path.of(file + ".policy");
                String key = enabled ? UUID.nameUUIDFromBytes(new ObjectMapper().writeValueAsBytes(
                        List.of(policy.roots(), policy.extensions(), policy.exclusions()))).toString() : "";
                if (resetPending || (enabled && (!Files.exists(stamp) || !Files.readString(stamp).equals(key)))) {
                    synchronized (databaseLock) { clearIndex(stamp); }
                    resetPending = false;
                }
                if (!enabled) {
                    status = "Off";
                    return;
                }
                if (policy.roots().isEmpty() || policy.roots().stream().anyMatch(s -> !Path.of(s).isAbsolute())) throw new IOException("No folders");
                Files.createDirectories(file.getParent());
                if (!Files.exists(stamp)) Files.writeString(stamp, key);
                status = "Scanning…";
                int result = launch(ticket, policy);
                if (ticket != revision) return;
                ready = Files.exists(file);
                status = switch (result) {
                    case 0 -> "Up to date";
                    case 2 -> "Paused · waiting for AC power";
                    default -> "Scan interrupted · retry scheduled";
                };
            } catch (Exception ex) {
                if (ticket == revision) status = "Could not update index · retry scheduled";
            }
        }, 0, 5, TimeUnit.MINUTES);
    }

    private volatile boolean resetPending;

    private void clearIndex(Path stamp) throws IOException {
        Files.deleteIfExists(stamp);
        for (String suffix : List.of("", "-wal", "-shm", "-journal"))
            Files.deleteIfExists(Path.of(file + suffix));
    }

    private int launch(long ticket, Policy policy) throws Exception {
        Process child = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java.exe").toString(),
                    "-Xms8m", "-Xmx256m", "-XX:+UseSerialGC", "-XX:ActiveProcessorCount=1",
                    "-cp", System.getProperty("java.class.path"), workerClass.getName(), file.toString())
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        synchronized (this) {
            if (revision != ticket) {
                child.destroyForcibly();
                return -1;
            }
            worker = child;
            ready = true;
        }
        try {
            new ObjectMapper().writeValue(child.getOutputStream(), policy);
            return child.waitFor();
        } finally {
            if (child.isAlive()) child.destroyForcibly();
            worker = null;
        }
    }

    public List<Hit> search(String raw) { return search(SearchQuery.parse(raw)); }

    @Override public List<Hit> search(SearchQuery query) {
        if (!ready || query.tokens().isEmpty()) return List.of();
        long ticket = revision;
        try {
            List<Hit> hits;
            synchronized (databaseLock) {
                if (ticket != revision) return List.of();
                hits = lookup(query);
            }
            return ready && ticket == revision ? hits : List.of();
        } catch (SQLException ex) { return List.of(); }
    }

    List<Hit> lookup(SearchQuery query) throws SQLException {
        if (!Files.isRegularFile(file) || query.tokens().size() > 24 || query.raw().length() > 512) return List.of();
        var terms = query.tokens().stream().map(t -> t.replace("\"", "")).filter(t -> !t.isBlank()).toList();
        if (terms.isEmpty()) return List.of();
        String phrase = "\"" + String.join(" ", terms) + "\"";
        String match = query.raw().contains("\"") ? phrase : "\"" + String.join("\" AND \"", terms) + "\"";
        var hits = new ArrayList<Hit>();
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + file.toUri() + "?mode=ro");
             var q = db.prepareStatement("""
                     SELECT path,snippet(words,0,'【','】','…',32),mtime,size FROM words
                     JOIN docs ON docs.id=words.rowid WHERE words MATCH ?
                     ORDER BY rank""")) {
            q.setString(1, match);
            try (var rows = q.executeQuery()) {
                int score = 900;
                // Count accepted results, not the first batch before extension/path filters.
                while (hits.size() < 12 && !Thread.currentThread().isInterrupted() && rows.next()) {
                    Path path = Path.of(rows.getString(1));
                    String name = path.getFileName().toString();
                    var item = IndexItem.file(name, path.toString(), "Content · " + path.getParent());
                    var entry = IndexEntry.of(item);
                    if (query.recentHours() != null && rows.getLong(3) <
                            System.currentTimeMillis() - query.recentHours() * 3600000L) continue;
                    if (!query.accepts(entry)) continue;
                    try {
                        var attrs = Files.readAttributes(path, java.nio.file.attribute.BasicFileAttributes.class,
                                LinkOption.NOFOLLOW_LINKS);
                        if (!attrs.isRegularFile() || attrs.isOther() || attrs.size() != rows.getLong(4)
                                || attrs.lastModifiedTime().toMillis() != rows.getLong(3)) continue;
                    } catch (IOException | SecurityException unavailable) {
                        continue;
                    }
                    int bonus = entry.nameLower().contains(query.normalized()) ? 200 : 0;
                    hits.add(new Hit(item, score-- + bonus, rows.getString(2)));
                }
            }
        }
        return hits;
    }

    @Override public synchronized void close() {
        revision++;
        ready = false;
        if (worker != null) worker.destroyForcibly();
        queue.shutdownNow();
    }
}
