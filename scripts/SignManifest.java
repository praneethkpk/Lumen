import dev.lumen.release.Updates;
import dev.lumen.util.Json;
import java.nio.file.*;
import java.security.*;
import java.security.spec.*;
import java.util.Base64;

public class SignManifest {
    public static void main(String[] args) throws Exception {
        var dir = Path.of(args[0]);
        String version = Updates.VERSION;
        Path msi = dir.resolve("lumen-" + version + "-windows-x64.msi");
        var key = KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(
                Base64.getDecoder().decode(System.getenv("LUMEN_UPDATE_PRIVATE_KEY"))));
        var publicKey = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(
                Files.readAllBytes(dir.resolve("Lumen/app/update-key.der"))));
        var data = new Updates.Manifest(version, Updates.sha256(msi), Files.size(msi), "");
        var signer = Signature.getInstance("Ed25519");
        signer.initSign(key);
        signer.update(data.message());
        var signed = new Updates.Manifest(version, data.sha256(), data.size(),
                Base64.getEncoder().encodeToString(signer.sign()));
        signed.verify(publicKey, version);
        Json.mapper().writeValue(dir.resolve("update.json").toFile(), signed);
    }
}
