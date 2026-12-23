package dev.lumen.release;

import dev.lumen.util.Json;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

/** Explicitly approved unsigned betas only. Signed installations never take this path. */
final class BetaUpdate {
    private BetaUpdate() {}

    static boolean msi(Path home) {
        return home.equals(Path.of(System.getenv("LOCALAPPDATA"), "LumenDesktop"));
    }

    static boolean supported(Path home) {
        return !dev.lumen.platform.StorePackage.active() && Updates.VERSION.contains("-beta.") && home != null && home.getParent() != null
                && !Files.exists(home.resolve("app/update-key.der"))
                && Files.isRegularFile(home.resolve("Lumen.exe"))
                && Files.isRegularFile(home.resolve("app/Lumen.cfg"))
                && Files.isRegularFile(home.resolve("runtime/bin/java.exe"))
                && Files.isWritable(home);
    }

    record Asset(String name, String hash, long size) {}

    static Asset asset(byte[] metadata, String version, boolean msi) throws IOException {
        Updates.order(version);
        var release = Json.mapper().readTree(metadata);
        if (!version.contains("-beta.") || release.path("draft").asBoolean(true)
                || !release.path("prerelease").asBoolean() || !release.path("tag_name").asText().equals("v" + version))
            throw new IOException("Unexpected beta release");
        String name = "lumen-" + version + "-windows-x64." + (msi ? "msi" : "zip");
        for (var file : release.path("assets")) {
            if (!name.equals(file.path("name").asText()) || !"uploaded".equals(file.path("state").asText())) continue;
            String digest = file.path("digest").asText();
            if (digest.matches("sha256:[0-9a-f]{64}"))
                return new Asset(name, digest.substring(7), file.path("size").asLong());
        }
        throw new IOException("No matching GitHub asset with digest");
    }

    static Updates.Download download(String version, Path folder, Path home) throws Exception {
        Updates.order(version);
        var asset = asset(Updates.fetch("https://api.github.com/repos/praneethkpk/Lumen/releases/tags/v"
                + version, 512 * 1024), version, msi(home));
        try (var input = Updates.request(Updates.RELEASES + "/download/v" + version + "/" + asset.name())) {
            return new Updates.Download(Updates.stage(asset.name(), asset.size(), asset.hash(), input, folder), asset.hash());
        }
    }

    static Process install(Updates.Download packageFile, Path home) throws IOException {
        if (!supported(home)) throw new IOException("Unsupported installation");
        String script;
        try (var in = BetaUpdate.class.getResourceAsStream("/beta-update.ps1")) {
            if (in == null) throw new IOException("Missing update helper");
            script = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        var shell = Path.of(System.getenv("SystemRoot"), "System32", "WindowsPowerShell", "v1.0", "powershell.exe");
        var pb = new ProcessBuilder(shell.toString(), "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
                "-Command", script);
        var env = pb.environment();
        // A parent pwsh session may export modules incompatible with Windows PowerShell.
        env.put("PSModulePath", shell.getParent().resolve("Modules").toString());
        env.put("LUMEN_PARENT", Long.toString(ProcessHandle.current().pid()));
        env.put("LUMEN_HOME", home.toString());
        env.put("LUMEN_FILE", packageFile.file().toAbsolutePath().toString());
        env.put("LUMEN_HASH", packageFile.hash());
        env.put("LUMEN_FORMAT", msi(home) ? "msi" : "zip");
        pb.directory(home.getParent().toFile());
        pb.redirectErrorStream(true).redirectOutput(packageFile.file().resolveSibling("install.log").toFile());
        Process process = pb.start();
        process.getOutputStream().close();
        return process;
    }
}
