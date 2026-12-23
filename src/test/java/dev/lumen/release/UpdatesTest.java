package dev.lumen.release;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.security.*;
import java.io.*;
import static org.junit.jupiter.api.Assertions.*;

class UpdatesTest {
    @TempDir Path dir;

    @Test void channelsAndRollback() throws Exception {
        byte[] feed = """
                [{"tag_name":"v0.3.0-beta.2","prerelease":true},{"tag_name":"v0.2.0"},
                 {"tag_name":"v0.4.0","draft":true},{"tag_name":"v0.2.0-beta.11"},
                 {"tag_name":"v1.0.0/evil"}]""".getBytes();
        assertEquals("0.2.0", Updates.latest(feed,"0.2.0-beta.1",false));
        assertEquals("0.3.0-beta.2",Updates.latest(feed,"0.2.0",true));
        assertNull(Updates.latest(feed,"0.3.0",true));
        assertNull(Updates.latest(feed,"0.2.0",false));
        assertTrue(Updates.order("0.2.0-beta.11") > Updates.order("0.2.0-beta.2"));
        assertThrows(IllegalArgumentException.class, () -> Updates.order("0.2.0-beta.99"));
        assertTrue(Updates.order(Updates.VERSION) > 0);
    }

    @Test void unsignedBetaRequiresExactPublishedAssetAndGitHubDigest() throws Exception {
        String hash = "ab".repeat(32);
        String json = """
                {"tag_name":"v1.0.0-beta.4","draft":false,"prerelease":true,
                 "assets":[{"state":"uploaded","name":"lumen-1.0.0-beta.4-windows-x64.zip",
                            "size":99,"digest":"sha256:%s"}]}
                """.formatted(hash);
        String version = "1.0.0-beta.4";
        var zip = BetaUpdate.asset(json.getBytes(), version, false);
        assertEquals(hash, zip.hash());
        assertEquals(99L, zip.size());
        assertThrows(IOException.class, () -> BetaUpdate.asset(json.getBytes(), version, true));
        assertEquals("lumen-1.0.0-beta.4-windows-x64.msi",
                BetaUpdate.asset(json.replace(".zip", ".msi").getBytes(), version, true).name());
        assertThrows(IOException.class, () -> BetaUpdate.asset(json.getBytes(), "1.0.0-beta.5", false));
        for (String invalid : java.util.List.of(json.replace("false", "true"), json.replace("true", "false"),
                json.replace(hash, ""), json.replace("uploaded", "new"), json.replace("lumen-", "../lumen-"))) {
            assertThrows(IOException.class, () -> BetaUpdate.asset(invalid.getBytes(), version, false));
        }
    }

    @Test void signedUpdateAndTampering() throws Exception {
        KeyPair pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        byte[] body = "fixture".getBytes();
        String hash = Updates.sha256(Files.write(dir.resolve("sample"), body));
        var metadata = new Updates.Manifest("0.2.0", hash, body.length, "");
        Signature signer = Signature.getInstance("Ed25519");
        signer.initSign(pair.getPrivate());
        signer.update(metadata.message());
        String signature = java.util.Base64.getEncoder().encodeToString(signer.sign());
        var signed = new Updates.Manifest("0.2.0", hash, body.length, signature);
        signed.verify(pair.getPublic(),"0.2.0");
        assertThrows(SignatureException.class, () -> signed.verify(pair.getPublic(),"0.3.0"));
        assertThrows(SignatureException.class, () -> new Updates.Manifest("0.2.0",hash,10,signature)
                .verify(pair.getPublic(),"0.2.0"));
        Path valid = Updates.stage(signed, new ByteArrayInputStream(body), dir);
        assertThrows(SignatureException.class, () -> Updates.stage(signed,new ByteArrayInputStream(new byte[7]),dir));
        assertThrows(IOException.class, () -> Updates.stage(signed,new ByteArrayInputStream(new byte[8]),dir));
        assertThrows(SignatureException.class, () -> Updates.stage(signed,new ByteArrayInputStream(new byte[2]),dir));
        assertArrayEquals(body, Files.readAllBytes(valid));
        try (var files = Files.list(dir)) {
            assertFalse(files.anyMatch(p -> p.toString().endsWith(".part")));
        }
    }
}
