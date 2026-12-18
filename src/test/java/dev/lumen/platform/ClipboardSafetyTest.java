package dev.lumen.platform;

import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ClipboardSafetyTest {
    static class Source implements ClipboardMonitor.Formats {
        Map<Integer, byte[]> formats = new HashMap<>();
        int reads;
        public boolean has(int id) { return formats.containsKey(id); }
        public byte[] read(int id, int max) {
            if (id == 13 || id == 8) reads++;
            byte[] data = formats.get(id);
            return data != null && data.length <= max ? data : null;
        }
        ClipboardMonitor.Copy capture() { return ClipboardMonitor.readSafe(this, 100, 101, 102, true); }
    }

    @Test void sensitiveFormatsBlockBeforeReadingPayload() {
        Source s = new Source();
        s.formats.put(13, "secret".getBytes(StandardCharsets.UTF_16LE));
        s.formats.put(8, new byte[64]);
        for (int id : List.of(100, 101, 102)) {
            s.formats.put(id, new byte[4]);
            assertNull(s.capture());
            s.formats.remove(id);
        }
        s.formats.put(102, null);
        assertNull(s.capture());
        s.formats.put(102, new byte[]{1});
        assertNull(s.capture());
        assertEquals(0, s.reads);
        s.formats.put(102, new byte[]{1,0,0,0});
        assertEquals("secret", s.capture().text());
        s.formats.remove(13);
        s.formats.put(101, new byte[0]);
        assertNull(s.capture());
        assertEquals(1, s.reads);
    }

    @Test void messageWindowCanStartWithoutReadingClipboard() throws Exception {
        var event = new java.util.concurrent.CountDownLatch(1);
        try (var listener = new ClipboardMonitor(() -> {
            event.countDown();
            return false; // Even a genuine update cannot access the interactive clipboard.
        }, () -> false, copy -> fail())) {
            for (int i = 0; i < 100 && !listener.listening(); i++) Thread.sleep(20);
            assertTrue(listener.listening());
            var field = ClipboardMonitor.class.getDeclaredField("window");
            field.setAccessible(true);
            var handle = (com.sun.jna.platform.win32.WinDef.HWND) field.get(listener);
            com.sun.jna.platform.win32.User32.INSTANCE.PostMessage(handle, 0x031D, null, null);
            assertTrue(event.await(2, java.util.concurrent.TimeUnit.SECONDS));
            long ticket = listener.generation();
            assertTrue(listener.current(ticket));
            listener.skipCurrent();
            assertFalse(listener.current(ticket));
        }
    }
}
