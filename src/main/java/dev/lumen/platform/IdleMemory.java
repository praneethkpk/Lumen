package dev.lumen.platform;

import com.sun.jna.Native;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.win32.StdCallLibrary;

/** One request to release resident pages on idle. This does not deallocate live heap. */
public final class IdleMemory {
    private IdleMemory() {}
    private interface Psapi extends StdCallLibrary {
        boolean EmptyWorkingSet(WinNT.HANDLE process);
    }
    public static void release() {
        try {
            Native.load("psapi", Psapi.class).EmptyWorkingSet(Kernel32.INSTANCE.GetCurrentProcess());
        } catch (LinkageError | RuntimeException ignored) {
            // Optional on Windows. Never make the launcher depend on a trim.
        }
    }
}
