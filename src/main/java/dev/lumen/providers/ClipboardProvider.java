package dev.lumen.providers;

import com.sun.jna.platform.win32.Crypt32Util;
import dev.lumen.config.Config;
import dev.lumen.core.*;
import dev.lumen.platform.ClipboardMonitor;
import dev.lumen.platform.ClipboardMonitor.Copy;
import dev.lumen.util.Json;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.sql.*;
import java.util.*;

/** Explicit clip searches only. The database never receives plaintext payloads or search terms. */
public final class ClipboardProvider implements Provider {
    private static final long AGE = java.time.Duration.ofDays(30).toMillis();
    private static final int BUDGET = 24 << 20;
    record Entry(String id, long created, boolean pinned, Copy copy) {
        String key() { return copy.text() != null ? copy.text() : "\0bitmap:" + id; }
        int size() { return copy.text() != null ? copy.text().length() * 2 : copy.bitmap().length; }
    }

    private final Config config;
    private final Path file;
    private final List<Entry> entries = new ArrayList<>();
    private final Map<String, byte[]> thumbnails = new HashMap<>();
    private volatile ClipboardMonitor monitor;
    private boolean nativeCapture;
    private final Set<String> sessionOnly = new HashSet<>();
    private volatile boolean paused, stopped;
    private boolean loaded;
    private boolean restoreFailed;

    public synchronized boolean restoreFailed() { return restoreFailed; }

    public ClipboardProvider(Config config) {
        this(config, Config.dataDir().resolve("clipboard.db"));
        nativeCapture = true;
        settingsChanged();
    }

    ClipboardProvider(Config config, Path file) {
        this.config = config;
        this.file = file;
        settingsChanged();
    }

    private boolean recording() { return config.enableClipboardHistory && !paused && !stopped; }
    private boolean persist() { return config.enableClipboardHistory && config.persistClipboardHistory; }

    public void pause(boolean value) {
        ClipboardMonitor active = monitor;
        if (active != null) active.skipCurrent();
        paused = value;
    }

    public synchronized void settingsChanged() {
        if (nativeCapture && !stopped && config.enableClipboardHistory && monitor == null) {
            monitor = new ClipboardMonitor(this::recording, () -> config.clipboardImages, (copy, ticket) -> {
                synchronized (this) {
                    if (monitor != null && monitor.current(ticket)) capture(copy);
                }
            });
        } else if (!config.enableClipboardHistory && monitor != null) {
            monitor.close();
            monitor = null;
        }
        if (monitor != null) monitor.skipCurrent();
        if (persist() && !loaded) load();
        if (trim() && persist()) save();
    }

    private Connection connect() throws Exception {
        Files.createDirectories(file.getParent());
        var db = DriverManager.getConnection("jdbc:sqlite:" + file);
        try (var s = db.createStatement()) {
            s.execute("CREATE TABLE IF NOT EXISTS clips(id TEXT PRIMARY KEY, payload BLOB NOT NULL)");
        } catch (SQLException ex) { db.close(); throw ex; }
        return db;
    }

    private void load() {
        loaded = true;
        try {
            if (Files.exists(file)) {
                try (var db = connect(); var stmt = db.createStatement();
                     var rows = stmt.executeQuery("SELECT payload FROM clips ORDER BY rowid DESC LIMIT 500")) {
                    while (rows.next()) {
                        Entry entry;
                        try {
                            entry = Json.mapper().readValue(Crypt32Util.cryptUnprotectData(rows.getBytes(1)), Entry.class);
                            if (entry == null || entry.id() == null || entry.copy() == null
                                    || (entry.copy().text() == null && !validBitmap(entry.copy().bitmap())))
                                throw new IOException("Invalid clipboard entry");
                        } catch (IOException | RuntimeException invalid) {
                            // Preserve the original database until the user explicitly clears it.
                            restoreFailed = true;
                            continue;
                        }
                        if (entries.stream().noneMatch(e -> e.key().equals(entry.key()))) entries.add(entry);
                        stored.put(entry.id(), entry.pinned());
                        trim();
                    }
                }
            } else {
                Path legacy = file.resolveSibling("clipboard-history.dpapi");
                if (!Files.isRegularFile(legacy)) return;
                var texts = Json.mapper().readValue(Crypt32Util.cryptUnprotectData(Files.readAllBytes(legacy)), String[].class);
                for (String text : texts) {
                    if (text != null && !text.isBlank() && text.length() <= 10000)
                        entries.add(new Entry(UUID.randomUUID().toString(), System.currentTimeMillis(), false, new Copy(text, null)));
                }
                trim();
                if (writeSnapshot(snapshot())) Files.deleteIfExists(legacy);
                return;
            }
            // Older builds replaced rows on pin changes. Rowid is not copy time.
            entries.sort(Comparator.comparingLong(Entry::created).reversed());
            if (!restoreFailed && stored.size() != entries.size()) writeSnapshot(snapshot());
        } catch (Exception ex) {
            restoreFailed = true;
            System.err.println("[clipboard] cannot restore encrypted history");
        }
    }

    /** Encrypt only added or changed entries. Keep a bounded set of random row identifiers. */
    private final Map<String, Boolean> stored = new HashMap<>();
    private final java.util.concurrent.atomic.AtomicReference<List<Entry>> pending =
            new java.util.concurrent.atomic.AtomicReference<>();
    private final java.util.concurrent.atomic.AtomicBoolean writing = new java.util.concurrent.atomic.AtomicBoolean();
    private Thread writer;

    private List<Entry> snapshot() {
        return entries.stream().filter(e -> !sessionOnly.contains(e.id())).toList();
    }

    // Called with the history lock held. The writer touches only immutable snapshots
    // and the row map. A burst retains at most one pending snapshot.
    private void save() {
        if (!persist() || restoreFailed) return;
        pending.set(snapshot());
        if (!writing.compareAndSet(false, true)) return;
        writer = Thread.ofPlatform().daemon().name("clipboard-save").start(() -> {
            do {
                try {
                    List<Entry> next;
                    while ((next = pending.getAndSet(null)) != null) writeSnapshot(next);
                } finally {
                    writing.set(false);
                }
            } while (pending.get() != null && writing.compareAndSet(false, true));
        });
    }

    private void drain() {
        boolean interrupted = false;
        while (writer != null && writer.isAlive()) {
            try { writer.join(); }
            catch (InterruptedException ex) { interrupted = true; }
        }
        var last = pending.getAndSet(null);
        if (last != null) writeSnapshot(last);
        if (interrupted) Thread.currentThread().interrupt();
    }

    private boolean writeSnapshot(List<Entry> snapshot) {
        try (var db = connect(); var sql = db.createStatement();
             var add = db.prepareStatement("INSERT INTO clips VALUES(?,?) ON CONFLICT(id) DO UPDATE SET payload=excluded.payload")) {
            db.setAutoCommit(false);
            sql.execute("CREATE TEMP TABLE keep(id TEXT PRIMARY KEY)");
            try (var keep = db.prepareStatement("INSERT INTO keep VALUES(?)")) {
                for (Entry e : snapshot.reversed()) {
                    keep.setString(1, e.id());
                    keep.executeUpdate();
                    if (!Objects.equals(stored.get(e.id()), e.pinned())) {
                        add.setString(1, e.id());
                        add.setBytes(2, Crypt32Util.cryptProtectData(Json.mapper().writeValueAsBytes(e)));
                        add.executeUpdate();
                    }
                }
            }
            sql.executeUpdate("DELETE FROM clips WHERE id NOT IN (SELECT id FROM keep)");
            db.commit();
            stored.clear();
            for (Entry e : snapshot) stored.put(e.id(), e.pinned());
            return true;
        } catch (Exception ex) {
            System.err.println("[clipboard] encrypted save failed");
            return false;
        }
    }

    private boolean trim() {
        int before = entries.size();
        long cutoff = System.currentTimeMillis() - AGE;
        entries.removeIf(e -> {
            if (e.created() >= cutoff) return false;
            sessionOnly.remove(e.id());
            return true;
        });
        int bytes = entries.stream().mapToInt(Entry::size).sum();
        while (entries.size() > Math.clamp(config.maxClipboardHistory, 1, 500) || bytes > BUDGET) {
            int i = entries.size() - 1;
            while (i > 0 && entries.get(i).pinned()) i--;
            Entry removed = entries.remove(i);
            bytes -= removed.size();
            sessionOnly.remove(removed.id());
        }
        if (before != entries.size()) thumbnails.keySet().removeIf(k -> entries.stream().noneMatch(e -> e.key().equals(k)));
        return before != entries.size();
    }

    public String id() { return "clipboard"; }
    public List<String> aliases() { return List.of("clip", "copy", "clipboard"); }
    public Set<ItemKind> aliasKinds(String alias) { return Set.of(ItemKind.CLIPBOARD); }
    public int minQueryLength() { return 1; }
    public int order() { return 15; }
    public List<Hit> search(String raw) { return search(SearchQuery.parse(raw)); }

    @Override public synchronized List<Hit> search(SearchQuery query) {
        if (!config.enableClipboardHistory || !query.kinds().contains(ItemKind.CLIPBOARD)) return List.of();
        if (trim()) save();
        List<Hit> hits = new ArrayList<>();
        for (Entry e : entries) {
            boolean image = e.copy().bitmap() != null;
            if (image && !config.clipboardImages) continue;
            String text = image ? "Clipboard image" : e.copy().text();
            String lower = SearchText.normalize(text);
            int score = (e.pinned() ? 100000 : 0) + entries.size() - hits.size();
            boolean match = true;
            for (String token : query.tokens()) {
                int pos = lower.indexOf(token);
                if (pos < 0 && FuzzyMatcher.scoreToken(token, lower, SearchText.acronym(lower), "") < 0) {
                    match = false;
                    break;
                }
                if (pos >= 0) score += pos == 0 ? 1000 : 500;
            }
            if (!match) continue;
            String title = text.substring(0, Math.min(80, text.length())).replaceAll("\\s+", " ");
            String subtitle = (e.pinned() ? "Pinned" : "Clipboard") + " · Enter to paste";
            hits.add(new Hit(new IndexItem(title, subtitle, e.key(), ItemKind.CLIPBOARD), score));
        }
        return hits.stream().sorted(Comparator.comparingInt(Hit::score).reversed()).limit(config.maxResults).toList();
    }

    synchronized void addToHistory(String text) { capture(new Copy(text, null)); }

    synchronized void capture(Copy copy) {
        if (!recording()) return;
        if (copy.text() != null) {
            if (copy.text().isBlank() || copy.text().length() > 10000) return;
        } else if (!config.clipboardImages || !validBitmap(copy.bitmap())) return;
        if (persist() && !loaded) load();
        if (trim()) save();
        boolean pinned = false;
        for (Entry e : entries) {
            if (Objects.equals(copy.text(), e.copy().text()) && Arrays.equals(copy.bitmap(), e.copy().bitmap())) {
                if (e == entries.getFirst() && !(persist() && sessionOnly.contains(e.id()))) return;
                pinned = e.pinned();
                entries.remove(e);
                sessionOnly.remove(e.id());
                thumbnails.remove(e.key());
                break;
            }
        }
        String id = UUID.randomUUID().toString();
        entries.addFirst(new Entry(id, System.currentTimeMillis(), pinned, copy));
        if (!persist() || restoreFailed) sessionOnly.add(id);
        trim();
        if (persist()) save();
    }

    static boolean validBitmap(byte[] data) {
        if (data == null || data.length < 40 || data.length > (8 << 20)) return false;
        var b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int header = b.getInt(0), w = b.getInt(4), h = Math.abs(b.getInt(8)), depth = b.getShort(14);
        return (header == 40 || header == 108 || header == 124) && w > 0 && h > 0 && w <= 16384 && h <= 16384
                && b.getShort(12) == 1 && (depth == 24 || depth == 32) && b.getInt(16) == 0
                && b.getInt(32) == 0 && header + ((w * depth + 31L) / 32) * 4 * h <= data.length;
    }

    public synchronized byte[] thumbnail(String key) {
        if (!key.startsWith("\0bitmap:") || !config.clipboardImages || !config.enableClipboardHistory) return null;
        Entry e = find(key);
        if (e == null) return null;
        return thumbnails.computeIfAbsent(key, k -> {
            var b = ByteBuffer.wrap(e.copy().bitmap()).order(ByteOrder.LITTLE_ENDIAN);
            int w = b.getInt(4), h = Math.abs(b.getInt(8)), pixel = b.getShort(14) / 8;
            int stride = (w * pixel + 3) & ~3;
            double scale = Math.min(1, 64.0 / Math.max(w, h));
            var out = new java.awt.image.BufferedImage(Math.max(1, (int)(w * scale)), Math.max(1, (int)(h * scale)), 1);
            for (int y = 0; y < out.getHeight(); y++) {
                int row = (int)(y / scale);
                if (b.getInt(8) > 0) row = h - 1 - row;
                for (int x = 0; x < out.getWidth(); x++) {
                    int p = b.getInt(0) + stride * row + (int)(x / scale) * pixel;
                    out.setRGB(x, y, (b.get(p) & 255) | ((b.get(p+1) & 255) << 8) | ((b.get(p+2) & 255) << 16));
                }
            }
            try (var bytes = new ByteArrayOutputStream()) {
                javax.imageio.ImageIO.write(out, "png", bytes);
                return bytes.toByteArray();
            } catch (IOException ex) { return null; }
        });
    }

    private Entry find(String key) {
        return entries.stream().filter(e -> e.key().equals(key) && e.created() >= System.currentTimeMillis() - AGE)
                .findFirst().orElse(null);
    }

    public synchronized void togglePin(String key) {
        Entry e = find(key);
        if (e == null || !config.enableClipboardHistory) return;
        entries.set(entries.indexOf(e), new Entry(e.id(), e.created(), !e.pinned(), e.copy()));
        save();
    }

    public boolean write(String key) {
        Entry e;
        synchronized (this) { e = find(key); }
        ClipboardMonitor active = monitor;
        return e != null && config.enableClipboardHistory && (e.copy().bitmap() == null || config.clipboardImages)
                && active != null && active.write(e.copy());
    }

    public synchronized void clearHistory() throws IOException {
        if (monitor != null) monitor.skipCurrent();
        pending.set(null);
        drain();
        entries.clear();
        sessionOnly.clear();
        thumbnails.clear();
        stored.clear();
        for (String suffix : List.of("", "-journal", "-wal", "-shm", ".tmp")) Files.deleteIfExists(Path.of(file + suffix));
        for (String name : List.of("clipboard-history.json", "clipboard-history.dpapi"))
            for (String suffix : List.of("", ".tmp")) Files.deleteIfExists(file.resolveSibling(name + suffix));
        restoreFailed = false;
    }

    public synchronized void shutdown() {
        stopped = true;
        drain();
        if (monitor != null) monitor.close();
    }
}
