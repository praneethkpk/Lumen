package dev.lumen.ui;

import dev.lumen.config.Config;
import dev.lumen.release.Updates;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.zip.*;

/** Build reports from an allowlist. Never copy raw logs, environment or serialized config. */
final class Diagnostics {
    private Diagnostics() {}

    static String summary(int indexed, boolean registered) {
        return "Lumen " + Updates.VERSION + "\nWindows " + System.getProperty("os.version")
                + " " + System.getProperty("os.arch") + "\nJava " + Runtime.version()
                + "\nLast uncaught error " + dev.lumen.util.Log.lastFailure()
                + "\nHotkey registered " + registered + "\nIndexed items " + indexed
                + "\nHeap MiB " + (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1048576;
    }

    static String settings(Config config) {
        return "Disk search " + config.diskSearch + "\nContent indexing " + config.contentEnabled
                + "\nIndex limit " + config.maxIndexedFiles + "\nIdle release " + config.releaseIdleMemory
                + "\nBeta channel " + config.betaUpdates + "\nUpdates paused " + config.holdUpdates;
    }

    static void write(Path file, String summary, String settings) throws IOException {
        // A save dialog may point at an existing file. Never truncate it on failure.
        Path temp = Files.createTempFile(file.toAbsolutePath().getParent(), ".lumen-", ".tmp");
        try {
            try (var zip = new ZipOutputStream(Files.newOutputStream(temp))) {
                entry(zip, "system.txt", summary);
                entry(zip, "settings.txt", settings);
            }
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static void entry(ZipOutputStream zip, String name, String data) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(data.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
