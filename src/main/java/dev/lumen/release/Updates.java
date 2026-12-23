package dev.lumen.release;

import dev.lumen.util.Json;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.util.*;
import java.util.regex.Pattern;

/** Only GitHub release identifiers determine URLs. No executable path or command comes from a feed. */
public final class Updates {
    public static final String VERSION = resourceVersion();
    public static final String RELEASES = "https://github.com/praneethkpk/Lumen/releases";
    private static final Pattern VERSION_PATTERN = Pattern.compile(
            "(0|[1-9][0-9]{0,2})\\.(0|[1-9][0-9]{0,2})\\.(0|[1-9][0-9]{0,2})(?:-beta\\.([1-9][0-9]?))?");
    private static final long MAX = 300L * 1024 * 1024;
    private static String resourceVersion() {
        try (var in = Updates.class.getResourceAsStream("/version.txt")) {
            return new String(Objects.requireNonNull(in).readAllBytes(), StandardCharsets.UTF_8).trim();
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    public static long order(String version) {
        var m = VERSION_PATTERN.matcher(version);
        if (!m.matches()) throw new IllegalArgumentException("Unsupported version");
        int major = Integer.parseInt(m.group(1)), minor = Integer.parseInt(m.group(2));
        int patch = Integer.parseInt(m.group(3)), build = m.group(4) == null ? 99 : Integer.parseInt(m.group(4));
        if (major > 255 || minor > 255 || patch > 654 || (build == 99 && m.group(4) != null))
            throw new IllegalArgumentException("Outside MSI version range");
        return ((long) major << 24) + (minor << 16) + patch * 100 + build;
    }

    public record Manifest(String version, String sha256, long size, String signature) {
        public byte[] message() {
            return ("Lumen/windows-x64/msi/v1\n" + version + "\n" + sha256 + "\n" + size + "\n")
                    .getBytes(StandardCharsets.UTF_8);
        }
        String file() { return "lumen-" + version + "-windows-x64.msi"; }
        public void verify(PublicKey key, String expected) throws GeneralSecurityException {
            if (!expected.equals(version) || size <= 0 || size > MAX || !sha256.matches("[0-9a-f]{64}"))
                throw new SignatureException("Invalid metadata");
            order(version);
            Signature verifier = Signature.getInstance("Ed25519");
            verifier.initVerify(key);
            verifier.update(message());
            if (!verifier.verify(Base64.getDecoder().decode(signature))) throw new SignatureException();
        }
    }

    static String latest(byte[] releases, String current, boolean beta) throws IOException {
        long best = order(current);
        String found = null;
        var list = Json.mapper().readTree(releases);
        if (!list.isArray()) throw new IOException("Release list unavailable");
        for (var item : list) {
            if (item.path("draft").asBoolean() || (!beta && item.path("prerelease").asBoolean())) continue;
            String tag = item.path("tag_name").asText();
            if (!tag.startsWith("v") || (!beta && tag.contains("-"))) continue;
            try {
                long rank = order(tag.substring(1));
                if (rank > best) { best = rank; found = tag.substring(1); }
            } catch (IllegalArgumentException ignored) { }
        }
        return found;
    }

    static InputStream request(String url) throws Exception {
        var client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(10)).build();
        var req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(60))
                .header("User-Agent", "Lumen/" + VERSION).build();
        var response = client.send(req, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200 || !"https".equals(response.uri().getScheme())) {
            response.body().close();
            throw new IOException("Release request failed");
        }
        return response.body();
    }

    static byte[] fetch(String url, int limit) throws Exception {
        try (var input = request(url)) {
            byte[] data = input.readNBytes(limit + 1);
            if (data.length > limit) throw new IOException("Oversized metadata");
            return data;
        }
    }

    public static String check(boolean beta) throws Exception {
        if (dev.lumen.platform.StorePackage.active()) return null;
        return latest(fetch("https://api.github.com/repos/praneethkpk/Lumen/releases?per_page=50", 2 << 20),
                VERSION, beta);
    }

    static Path installation() {
        String path = System.getProperty("jpackage.app-path");
        return path == null ? null : Path.of(path).getParent();
    }

    public static boolean managed() {
        Path home = installation();
        return !dev.lumen.platform.StorePackage.active() && home != null && home.getFileName() != null && home.getFileName().toString().equalsIgnoreCase("LumenDesktop")
                && Files.isRegularFile(home.resolve("app/update-key.der"));
    }

    public static boolean canInstall(boolean beta) {
        return managed() || (beta && BetaUpdate.supported(installation()));
    }

    public record Download(Path file, String hash) {}

    public static Download download(String version, boolean beta, Path folder) throws Exception {
        if (!canInstall(beta) || order(version) <= order(VERSION) || (!beta && version.contains("-")))
            throw new SecurityException("Ineligible update");
        String base = RELEASES + "/download/v" + version + "/";
        if (!managed()) return BetaUpdate.download(version, folder, installation());
        var key = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(
                Files.readAllBytes(installation().resolve("app/update-key.der"))));
        var manifest = Json.mapper().readValue(fetch(base + "update.json", 4096), Manifest.class);
        manifest.verify(key, version);
        try (var input = request(base + manifest.file())) {
            return new Download(stage(manifest, input, folder), manifest.sha256());
        }
    }

    static Path stage(Manifest manifest, InputStream input, Path folder) throws Exception {
        return stage(manifest.file(), manifest.size(), manifest.sha256(), input, folder);
    }

    static Path stage(String name, long size, String hash, InputStream input, Path folder) throws Exception {
        if (size <= 0 || size > MAX || !hash.matches("[0-9a-f]{64}")) throw new SignatureException();
        Files.createDirectories(folder);
        Path tmp = Files.createTempFile(folder, "update-", ".part");
        try {
            var sha = MessageDigest.getInstance("SHA-256");
            try (var out = Files.newOutputStream(tmp)) {
                byte[] buf = new byte[65536];
                long total = 0;
                for (int n; (n = input.read(buf)) >= 0;) {
                    total += n;
                    if (total > size) throw new IOException("Size mismatch");
                    sha.update(buf, 0, n);
                    out.write(buf, 0, n);
                }
                if (total != size || !HexFormat.of().formatHex(sha.digest()).equals(hash))
                    throw new SignatureException("Installer mismatch");
            }
            return Files.move(tmp, folder.resolve(name), StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(tmp); }
    }

    public static void installAfterExit(Download installer) throws IOException {
        if (dev.lumen.platform.StorePackage.active()) throw new IOException("Updates managed by Microsoft Store");
        if (!managed()) {
            BetaUpdate.install(installer, installation());
            return;
        }
        var system = Path.of(System.getenv("SystemRoot"), "System32");
        String script = """
            $ErrorActionPreference='Stop'
            $p=Get-Process -Id $env:LUMEN_PARENT -ErrorAction SilentlyContinue
            if($p -and !$p.WaitForExit(60000)){exit 1}
            $file=$env:LUMEN_MSI
            if((Get-FileHash -LiteralPath $file).Hash -ne $env:LUMEN_HASH){exit 2}
            if((Get-AuthenticodeSignature -LiteralPath $file).Status -ne 'Valid'){exit 3}
            & "$env:SystemRoot\\System32\\msiexec.exe" /i $file /norestart
            """;
        var pb = new ProcessBuilder(system.resolve("WindowsPowerShell/v1.0/powershell.exe").toString(),
                "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-Command", script);
        pb.environment().put("LUMEN_PARENT", Long.toString(ProcessHandle.current().pid()));
        pb.environment().put("LUMEN_MSI", installer.file().toString());
        pb.environment().put("LUMEN_HASH", installer.hash());
        pb.start().getOutputStream().close();
    }

    public static String sha256(Path file) throws IOException {
        try (var input = new DigestInputStream(Files.newInputStream(file), MessageDigest.getInstance("SHA-256"))) {
            input.transferTo(OutputStream.nullOutputStream());
            return HexFormat.of().formatHex(input.getMessageDigest().digest());
        } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
}
