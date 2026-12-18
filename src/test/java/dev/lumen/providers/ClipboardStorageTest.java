package dev.lumen.providers;

import dev.lumen.config.Config;
import dev.lumen.core.*;
import dev.lumen.platform.ClipboardMonitor.Copy;
import java.nio.*;
import java.nio.file.*;
import java.util.List;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ClipboardStorageTest {
    @TempDir Path dir;
    Config config = new Config();
    UsageStore usage;
    @BeforeEach void start() {
        config.enableClipboardHistory = true;
        usage = new UsageStore(dir.resolve("usage.json"));
    }
    @AfterEach void done() { usage.shutdown(); }

    @Test void updatePauseLimitsPinAndClear() throws Exception {
        config.maxClipboardHistory = 2;
        config.persistClipboardHistory = true;
        Path db = dir.resolve("history.db");
        var history = new ClipboardProvider(config, db);
        var engine = new SearchEngine(List.of(history), config, usage);
        history.addToHistory("first");
        history.addToHistory("first");
        assertEquals(1, engine.search("clip").size());
        history.togglePin("first");
        history.addToHistory("second");
        history.addToHistory("third");
        history.pause(true);
        history.addToHistory("fourth");
        history.pause(false);
        history.addToHistory("x".repeat(10001));
        assertEquals(List.of("first","third"), engine.search("clip").stream().map(h -> h.item().path()).toList());
        history.shutdown();
        var restored = new SearchEngine(List.of(new ClipboardProvider(config, db)), config, usage);
        assertEquals("first", restored.search("clip").getFirst().item().path());
        assertTrue(restored.search("first").isEmpty());
        history.clearHistory();
        assertFalse(Files.exists(db));
        assertTrue(engine.search("clip").isEmpty());
    }

    @Test void bitmapRoundTripAndValidation() throws Exception {
        var bytes = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(40).putInt(1).putInt(1).putShort((short)1).putShort((short)32)
                .putInt(40, 0x123456).array();
        assertTrue(ClipboardProvider.validBitmap(bytes));
        assertFalse(ClipboardProvider.validBitmap(new byte[40]));
        var db = dir.resolve("image.db");
        config.persistClipboardHistory = true;
        var provider = new ClipboardProvider(config, db);
        provider.capture(new Copy(null, bytes));
        assertFalse(Files.exists(db));
        config.clipboardImages = true;
        provider.capture(new Copy(null, bytes));
        provider.shutdown();
        var restored = new ClipboardProvider(config, db);
        var hit = new SearchEngine(List.of(restored), config, usage).search("clip image").getFirst();
        var image = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(restored.thumbnail(hit.item().path())));
        assertEquals(0x123456, image.getRGB(0, 0) & 0xffffff);
    }

    @Test void enablingPersistenceDoesNotSaveSessionCopies() {
        var db = dir.resolve("history.db");
        var history = new ClipboardProvider(config, db);
        history.addToHistory("session only");
        config.persistClipboardHistory = true;
        history.settingsChanged();
        history.addToHistory("saved");
        history.shutdown();
        var restored = new SearchEngine(List.of(new ClipboardProvider(config, db)), config, usage);
        assertEquals(List.of("saved"), restored.search("clip").stream().map(h -> h.item().path()).toList());
    }

    @Test void unpinDoesNotMakeOldCopyNewestOnRestart() throws Exception {
        config.persistClipboardHistory = true;
        var file = dir.resolve("pin.db");
        var provider = new ClipboardProvider(config, file);
        provider.addToHistory("older");
        provider.addToHistory("newer");
        provider.shutdown();
        for (int i = 0; i < 2; i++) {
            provider = new ClipboardProvider(config, file);
            provider.togglePin("older");
            provider.shutdown();
        }
        var restored = new ClipboardProvider(config, file);
        assertEquals("newer", new SearchEngine(List.of(restored),config,usage).search("clip").getFirst().item().path());
    }

    @Test void corruptedRowDoesNotEraseOtherCopies() throws Exception {
        config.persistClipboardHistory = true;
        var file = dir.resolve("recover.db");
        var history = new ClipboardProvider(config, file);
        history.addToHistory("kept");
        history.shutdown();
        try (var db = java.sql.DriverManager.getConnection("jdbc:sqlite:" + file);
             var stmt = db.createStatement()) {
            stmt.executeUpdate("INSERT INTO clips VALUES('bad',X'010203')");
        }
        var restored = new ClipboardProvider(config, file);
        assertTrue(restored.restoreFailed());
        assertEquals("kept", new SearchEngine(List.of(restored), config, usage).search("clip").getFirst().item().path());
        restored.addToHistory("session");
        restored.shutdown();
        try (var db = java.sql.DriverManager.getConnection("jdbc:sqlite:" + file);
             var rows = db.createStatement().executeQuery("SELECT count(*) FROM clips")) {
            assertTrue(rows.next());
            assertEquals(2, rows.getInt(1));
        }
        restored.clearHistory();
        assertFalse(restored.restoreFailed());
    }

    @Test void clearCancelsPendingWrites() throws Exception {
        config.persistClipboardHistory = true;
        var file = dir.resolve("clear.db");
        var history = new ClipboardProvider(config, file);
        for (int i = 0; i < 40; i++) history.addToHistory("entry " + i);
        history.clearHistory();
        history.shutdown();
        assertFalse(Files.exists(file));
    }

    @Test void cachedHitsFollowChanges() {
        var store = new IndexStore(dir.resolve("index.json"));
        var provider = new IndexProvider(store, usage, config);
        var one = IndexItem.file("sample.txt", "C:\\sample.txt", "C:");
        assertTrue(provider.search("sample").isEmpty());
        store.replace(List.of(one));
        int score = provider.search("sample").getFirst().score();
        usage.pin(one.path());
        assertTrue(provider.search("sample").getFirst().score() > score);
        store.replace(List.of());
        assertTrue(provider.search("sample").isEmpty());
    }
}
