package dev.lumen.platform;

import com.sun.jna.*;
import com.sun.jna.platform.win32.*;
import com.sun.jna.platform.win32.WinDef.*;
import com.sun.jna.win32.StdCallLibrary;
import java.nio.charset.StandardCharsets;
import java.util.function.*;

/** Read privacy flags and content under the same Win32 clipboard lock. */
public final class ClipboardMonitor implements AutoCloseable {
    interface Api extends StdCallLibrary {
        boolean AddClipboardFormatListener(HWND window);
        boolean RemoveClipboardFormatListener(HWND window);
        int RegisterClipboardFormatW(WString name);
        boolean OpenClipboard(HWND owner);
        boolean CloseClipboard();
        boolean IsClipboardFormatAvailable(int format);
        Pointer GetClipboardData(int format);
        boolean EmptyClipboard();
        Pointer SetClipboardData(int format, Pointer data);
    }
    interface Heap extends StdCallLibrary {
        Pointer GlobalLock(Pointer handle);
        boolean GlobalUnlock(Pointer handle);
        long GlobalSize(Pointer handle);
        Pointer GlobalAlloc(int flags, long size);
        Pointer GlobalFree(Pointer handle);
    }

    private static final Api API = Native.load("user32", Api.class);
    private static final Heap HEAP = Native.load("kernel32", Heap.class);
    static final String EXCLUDE = "ExcludeClipboardContentFromMonitorProcessing";
    static final String HISTORY = "CanIncludeInClipboardHistory";
    static final String IGNORE = "Clipboard Viewer Ignore";
    private static final int TEXT = 13, DIB = 8, UPDATE = 0x031D;
    private final int exclude = register(EXCLUDE), ignore = register(IGNORE), history = register(HISTORY);
    private final BooleanSupplier enabled, images;
    private final BiConsumer<Copy,Long> receiver;
    private final LifecycleWindow.WndProc procedure = this::message;
    private volatile HWND window;
    private volatile boolean closed, registered;
    private volatile int ignoredSequence;
    // Tokens are unique across listener replacements, including disable/re-enable.
    private static final java.util.concurrent.atomic.AtomicLong sequence = new java.util.concurrent.atomic.AtomicLong();
    private volatile long generation = sequence.incrementAndGet();
    public record Copy(String text, byte[] bitmap) {}

    public ClipboardMonitor(BooleanSupplier enabled, BooleanSupplier images, Consumer<Copy> receiver) {
        this(enabled, images, (copy, ticket) -> receiver.accept(copy));
    }

    public ClipboardMonitor(BooleanSupplier enabled, BooleanSupplier images, BiConsumer<Copy,Long> receiver) {
        this.enabled = enabled;
        this.images = images;
        this.receiver = receiver;
        Thread.ofPlatform().daemon().name("clipboard-events").start(this::listen);
    }

    private static int register(String name) {
        int id = API.RegisterClipboardFormatW(new WString(name));
        if (id == 0) throw new IllegalStateException("Clipboard format unavailable");
        return id;
    }

    public synchronized void skipCurrent() {
        ignoredSequence = DesktopActions.clipboardVersion();
        generation = sequence.incrementAndGet();
    }

    private void listen() {
        var wc = new WinUser.WNDCLASSEX();
        wc.cbSize = wc.size();
        wc.lpfnWndProc = procedure;
        wc.hInstance = Kernel32.INSTANCE.GetModuleHandle(null);
        wc.lpszClassName = "LumenClipboard" + System.identityHashCode(this);
        var user = User32.INSTANCE;
        if (user.RegisterClassEx(wc) == null) return;
        try {
            window = user.CreateWindowEx(0, wc.lpszClassName, "", 0, 0, 0, 0, 0,
                    new HWND(Pointer.createConstant(-3L)), null, wc.hInstance, null);
            if (window == null || !API.AddClipboardFormatListener(window)) {
                System.err.println("[clipboard] Windows listener unavailable " + Native.getLastError());
                return;
            }
            registered = true;
            var msg = new WinUser.MSG();
            while (!closed && user.GetMessage(msg, null, 0, 0) > 0) user.DispatchMessage(msg);
        } finally {
            registered = false;
            if (window != null) {
                API.RemoveClipboardFormatListener(window);
                user.DestroyWindow(window);
                window = null;
            }
            user.UnregisterClass(wc.lpszClassName, wc.hInstance);
        }
    }

    long generation() { return generation; }
    public boolean current(long ticket) { return !closed && generation == ticket; }

    private LRESULT message(HWND hwnd, int code, WPARAM w, LPARAM l) {
        long ticket = generation;
        if (code == UPDATE && !closed && enabled.getAsBoolean()) {
            try {
                Copy copy = capture();
                if (copy != null && current(ticket) && enabled.getAsBoolean()) receiver.accept(copy, ticket);
            } catch (RuntimeException failure) {
                System.err.println("[clipboard] skipped unavailable entry");
            }
        }
        return User32.INSTANCE.DefWindowProc(hwnd, code, w, l);
    }

    interface Formats {
        boolean has(int format);
        byte[] read(int format, int max);
    }

    static Copy readSafe(Formats source, int exclude, int ignore, int history, boolean images) {
        if (source.has(exclude) || source.has(ignore)) return null;
        if (source.has(history)) {
            byte[] flag = source.read(history, 64);
            if (flag == null || flag.length < 4 || flag[0] != 1 || flag[1] != 0 ||
                    flag[2] != 0 || flag[3] != 0) return null;
        }
        if (source.has(TEXT)) {
            byte[] data = source.read(TEXT, 20480);
            if (data == null) return null;
            int end = 0;
            while (end + 1 < data.length && (data[end] != 0 || data[end + 1] != 0)) end += 2;
            return new Copy(new String(data, 0, end, StandardCharsets.UTF_16LE), null);
        }
        if (images && source.has(DIB)) {
            byte[] data = source.read(DIB, 8 << 20);
            if (data != null) return new Copy(null, data);
        }
        return null;
    }

    private Copy capture() {
        for (int i = 0; i < 6; i++) {
            if (API.OpenClipboard(null)) {
                try {
                    if (DesktopActions.clipboardVersion() == ignoredSequence) return null;
                    return readSafe(new Formats() {
                        public boolean has(int id) { return API.IsClipboardFormatAvailable(id); }
                        public byte[] read(int id, int max) {
                            Pointer handle = API.GetClipboardData(id);
                            if (handle == null) return null;
                            long size = HEAP.GlobalSize(handle);
                            if (size <= 0 || size > max) return null;
                            Pointer memory = HEAP.GlobalLock(handle);
                            if (memory == null) return null;
                            try { return memory.getByteArray(0, (int) size); }
                            finally { HEAP.GlobalUnlock(handle); }
                        }
                    }, exclude, ignore, history, images.getAsBoolean());
                } finally { API.CloseClipboard(); }
            }
            java.util.concurrent.locks.LockSupport.parkNanos(5_000_000);
        }
        return null;
    }

    public boolean write(Copy copy) {
        HWND owner = window;
        if (owner == null || closed) return false;
        for (int attempt = 0; !API.OpenClipboard(owner); attempt++) {
            if (closed || attempt >= 5) return false;
            java.util.concurrent.locks.LockSupport.parkNanos(5_000_000);
        }
        try {
            if (!API.EmptyClipboard() || !set(exclude, new byte[4])) return false;
            return copy.bitmap() != null ? set(DIB, copy.bitmap())
                    : set(TEXT, (copy.text() + "\0").getBytes(StandardCharsets.UTF_16LE));
        } finally { API.CloseClipboard(); }
    }

    private static boolean set(int format, byte[] bytes) {
        Pointer handle = HEAP.GlobalAlloc(0x42, bytes.length);
        if (handle == null) return false;
        Pointer buffer = HEAP.GlobalLock(handle);
        if (buffer != null) {
            try { buffer.write(0, bytes, 0, bytes.length); }
            finally { HEAP.GlobalUnlock(handle); }
            if (API.SetClipboardData(format, handle) != null) return true;
        }
        HEAP.GlobalFree(handle);
        return false;
    }

    public boolean listening() { return registered && !closed; }

    @Override public void close() {
        closed = true;
        HWND owner = window;
        if (owner != null) User32.INSTANCE.PostMessage(owner, 0, null, null);
    }
}
