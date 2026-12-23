package dev.lumen.release;

import dev.lumen.config.Config;
import java.nio.file.*;
import java.util.zip.*;

/** Isolated Windows integration check. The launcher is a harmless whoami.exe stand-in. */
public class BetaUpdateSmoke {
    static void image(Path root, String version) throws Exception {
        Files.createDirectories(root.resolve("app"));
        Files.createDirectories(root.resolve("runtime/bin"));
        Files.writeString(root.resolve("app/Lumen.cfg"), version);
        Files.writeString(root.resolve("runtime/bin/java.exe"), version);
        Files.copy(Path.of(System.getenv("SystemRoot"), "System32", "whoami.exe"), root.resolve("Lumen.exe"));
    }

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]).toAbsolutePath();
        if (!root.equals(Path.of(System.getenv("LOCALAPPDATA"))) || !root.startsWith(Path.of("target").toAbsolutePath()))
            throw new IllegalArgumentException("Disposable profile required");
        Path home = root.resolve("Programs/Lumen");
        image(home,"old");
        Files.writeString(home.resolve("keep.txt"), "keep");
        var config = new Config();
        config.opacityPercent = 87;
        config.save();
        config.backupForUpdate();
        Path source = root.resolve("source");
        image(source,"new");
        Path zip = root.resolve("new.zip");
        try (var out = new ZipOutputStream(Files.newOutputStream(zip))) {
            for (String part : new String[]{"app/Lumen.cfg","runtime/bin/java.exe","Lumen.exe"}) {
                out.putNextEntry(new ZipEntry("Lumen/" + part));
                Files.copy(source.resolve(part), out);
                out.closeEntry();
            }
        }
        String hash = Updates.sha256(zip);
        if (args[1].equals("tamper")) Files.writeString(zip, "changed");
        if (args[1].equals("rollback")) {
            // Force the second move to fail after app was already swapped.
            Files.writeString(root.resolve("lock-request"),"");
            for (int i=0; !Files.exists(root.resolve("locked")); i++) {
                if (i > 200) throw new AssertionError("Missing lock");
                Thread.sleep(50);
            }
        }
        System.out.println(BetaUpdate.install(new Updates.Download(zip,hash), home).pid());
    }
}
