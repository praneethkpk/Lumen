package dev.lumen.platform;

import com.sun.jna.Native;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;
import java.io.IOException;
import java.nio.file.*;

/** The Store image sets this flag in its private launcher configuration only. */
public final class StorePackage {
    private StorePackage() {}

    public static boolean active() { return Boolean.getBoolean("lumen.store"); }

    interface Kernel extends StdCallLibrary {
        int GetCurrentPackageFamilyName(IntByReference length, char[] family);
    }

    private static final class State {
        static final Path DIR = resolve();

        private static Path resolve() {
            char[] family = new char[256];
            var api = Native.load("kernel32", Kernel.class);
            int result = api.GetCurrentPackageFamilyName(new IntByReference(family.length), family);
            if (result != 0) throw new IllegalStateException("Package identity unavailable: " + result);
            return Path.of(System.getenv("LOCALAPPDATA"), "Packages", Native.toString(family), "LocalState");
        }
    }

    public static Path dataDir() { return State.DIR; }

    // Copy preferences once, leaving the desktop installation and its private history alone.
    public static void migrate(Path desktop, Path state) throws IOException {
        Path target = state.resolve("config.json");
        Path source = desktop.resolve("config.json");
        if (Files.exists(target) || !Files.isRegularFile(source)) return;
        Files.createDirectories(state);
        Path temp = Files.createTempFile(state, "settings", ".tmp");
        try {
            Files.copy(source, temp, StandardCopyOption.REPLACE_EXISTING);
            Files.move(temp, target);
        } finally { Files.deleteIfExists(temp); }
    }
}
