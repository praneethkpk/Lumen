package dev.lumen.release;

import dev.lumen.util.Json;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Exercise the release signer and client verifier without touching a real signing key. */
public class UpdateSmoke {
    public static void main(String[] args) throws Exception {
        var msi = Path.of(args[0]).toAbsolutePath();
        var dir = Files.createTempDirectory(Path.of("target"), "update-smoke-").toAbsolutePath();
        var keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        Path app = Files.createDirectories(dir.resolve("Lumen/app"));
        Files.write(app.resolve("update-key.der"), keys.getPublic().getEncoded());
        var file = dir.resolve("lumen-" + Updates.VERSION + "-windows-x64.msi");
        Files.copy(msi, file);
        var sign = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java.exe").toString(),
                "-cp",System.getProperty("java.class.path"),"SignManifest",dir.toString()).inheritIO();
        sign.environment().put("LUMEN_UPDATE_PRIVATE_KEY",
                Base64.getEncoder().encodeToString(keys.getPrivate().getEncoded()));
        if (sign.start().waitFor() != 0) throw new AssertionError("Signature failed");
        var data = Json.mapper().readValue(dir.resolve("update.json").toFile(), Updates.Manifest.class);
        data.verify(keys.getPublic(),Updates.VERSION);
        var wrong = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        try {
            data.verify(wrong.getPublic(),Updates.VERSION);
            throw new AssertionError("Untrusted key accepted");
        } catch (SignatureException expected) {}
        try (var stream = Files.newInputStream(file)) {
            var staged = Updates.stage(data,stream,dir.resolve("downloads"));
            if (Files.mismatch(msi,staged) != -1) throw new AssertionError("Staging failed");
        }
        try (var stream = Files.newOutputStream(file, StandardOpenOption.WRITE)) { stream.write(0); }
        try (var stream = Files.newInputStream(file)) {
            Updates.stage(data,stream,dir.resolve("downloads"));
            throw new AssertionError("Modified installer accepted");
        } catch (SignatureException expected) {}
        if (Files.mismatch(msi,dir.resolve("downloads").resolve(file.getFileName())) != -1)
            throw new AssertionError("Last verified copy was lost");
        System.out.println("PASS: " + Updates.VERSION + " real MSI, release signer, staging, key and tamper rejection");
        if (Boolean.getBoolean("live")) {
            System.out.println("GitHub stable candidate: " + Updates.check(false));
            System.out.println("GitHub beta candidate: " + Updates.check(true));
        }
    }
}
