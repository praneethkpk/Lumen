package dev.lumen.content;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.jna.Native;
import com.sun.jna.win32.StdCallLibrary;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.sql.*;
import java.util.*;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;

/** Short-lived, single-threaded process. Each completed document is a restart point. */
public final class Crawl extends SimpleFileVisitor<Path> {
    private interface Power extends StdCallLibrary {
        boolean GetSystemPowerStatus(byte[] status);
    }

    public static void main(String[] args) throws Exception {
        var mapper = new ObjectMapper();
        var policy = mapper.readValue(System.in, Policy.class);
        var power = Native.load("kernel32", Power.class);
        byte[] status = new byte[12];
        boolean complete = run(Path.of(args[0]), policy, () ->
                ProcessHandle.current().parent().isPresent()
                        && power.GetSystemPowerStatus(status) && status[0] == 1);
        if (!complete) System.exit(2);
    }

    private final Policy policy;
    private final Set<String> extensions;
    private final List<PathMatcher> patterns;
    private final BooleanSupplier powered;
    private final Connection db;
    private boolean paused;

    private Crawl(Policy policy, Connection db, BooleanSupplier powered) {
        this.policy = policy;
        this.db = db;
        this.powered = powered;
        patterns = policy.patterns();
        extensions = policy.suffixes();
    }

    static boolean run(Path file, Policy policy, BooleanSupplier powered) throws Exception {
        if (!powered.getAsBoolean()) return false;
        try (var db = DriverManager.getConnection("jdbc:sqlite:" + file);
             var sql = db.createStatement()) {
            sql.execute("PRAGMA journal_mode=WAL");
            sql.execute("PRAGMA synchronous=NORMAL");
            sql.execute("PRAGMA temp_store=MEMORY");
            sql.execute("CREATE TABLE IF NOT EXISTS docs(id INTEGER PRIMARY KEY,path TEXT UNIQUE,mtime INTEGER,size INTEGER)");
            sql.execute("CREATE VIRTUAL TABLE IF NOT EXISTS words USING fts5(body)");
            sql.execute("CREATE TRIGGER IF NOT EXISTS prune AFTER DELETE ON docs BEGIN DELETE FROM words WHERE rowid=old.id; END");
            sql.execute("CREATE TEMP TABLE seen(path TEXT PRIMARY KEY)");
            var crawl = new Crawl(policy, db, powered);
            for (String root : policy.roots()) {
                Path path = Path.of(root).toAbsolutePath().normalize();
                if (!Files.isDirectory(path)) throw new IOException("Folder unavailable");
                if (!linked(path, crawl.patterns)) Files.walkFileTree(path, crawl);
                if (crawl.paused) return false;
            }
            sql.executeUpdate("DELETE FROM docs WHERE path NOT IN (SELECT path FROM seen)");
            return true;
        }
    }

    private static boolean linked(Path path, List<PathMatcher> patterns) throws IOException {
        for (Path p = path; p != null && p.getFileName() != null; p = p.getParent()) {
            if (Policy.blocked(p, patterns) || Files.readAttributes(p, BasicFileAttributes.class,
                    LinkOption.NOFOLLOW_LINKS).isOther() || Files.isSymbolicLink(p)) return true;
        }
        return false;
    }

    @Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
        if (!powered.getAsBoolean()) return pause();
        return attrs.isOther() || Policy.blocked(dir, patterns)
                ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
    }

    private FileVisitResult pause() {
        paused = true;
        return FileVisitResult.TERMINATE;
    }

    @Override public FileVisitResult visitFileFailed(Path file, IOException failure) {
        return FileVisitResult.CONTINUE;
    }

    @Override public FileVisitResult visitFile(Path path, BasicFileAttributes attrs) throws IOException {
        if (!powered.getAsBoolean()) return pause();
        String name = path.getFileName().toString();
        int dot = name.lastIndexOf('.');
        if (!attrs.isRegularFile() || attrs.isOther() || dot < 0 || Policy.blocked(path, patterns))
            return FileVisitResult.CONTINUE;
        String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (!extensions.contains(ext) || (Documents.structured(ext) && attrs.size() > Documents.MAX_OFFICE))
            return FileVisitResult.CONTINUE;

        long start = System.nanoTime();
        long bytes = 0;
        try {
            if (!unchanged(path, attrs)) {
                bytes = Documents.structured(ext) ? attrs.size() : Math.min(attrs.size(), Documents.LIMIT);
                String text;
                try {
                    text = Documents.read(path, ext);
                } catch (IOException | RuntimeException malformed) {
                    return FileVisitResult.CONTINUE;
                }
                if (!powered.getAsBoolean()) return pause();
                store(path, attrs, text);
            }
            try (var mark = db.prepareStatement("INSERT OR IGNORE INTO seen VALUES(?)")) {
                mark.setString(1, path.toString());
                mark.executeUpdate();
            }
        } catch (SQLException ex) {
            throw new IOException(ex);
        } finally {
            long elapsed = System.nanoTime() - start;
            long deadline = start + Math.max(elapsed * 100 / policy.duty(),
                    bytes * 1_000_000_000L / (1024L * policy.rate()));
            while (System.nanoTime() < deadline && powered.getAsBoolean())
                LockSupport.parkNanos(Math.min(500_000_000L, deadline - System.nanoTime()));
        }
        return FileVisitResult.CONTINUE;
    }

    private boolean unchanged(Path path, BasicFileAttributes attrs) throws SQLException {
        try (var q = db.prepareStatement("SELECT 1 FROM docs WHERE path=? AND mtime=? AND size=?")) {
            q.setString(1, path.toString());
            q.setLong(2, attrs.lastModifiedTime().toMillis());
            q.setLong(3, attrs.size());
            try (var rows = q.executeQuery()) { return rows.next(); }
        }
    }

    private void store(Path path, BasicFileAttributes attrs, String body) throws SQLException {
        db.setAutoCommit(false);
        try (var meta = db.prepareStatement("""
                INSERT INTO docs(path,mtime,size) VALUES(?,?,?)
                ON CONFLICT(path) DO UPDATE SET mtime=excluded.mtime,size=excluded.size RETURNING id""");
             var text = db.prepareStatement("INSERT OR REPLACE INTO words(rowid,body) VALUES(?,?)")) {
            meta.setString(1, path.toString());
            meta.setLong(2, attrs.lastModifiedTime().toMillis());
            meta.setLong(3, attrs.size());
            try (var rows = meta.executeQuery()) {
                rows.next();
                text.setLong(1, rows.getLong(1));
            }
            text.setString(2, body);
            text.executeUpdate();
            db.commit();
        } catch (SQLException ex) {
            db.rollback();
            throw ex;
        } finally {
            db.setAutoCommit(true);
        }
    }
}
