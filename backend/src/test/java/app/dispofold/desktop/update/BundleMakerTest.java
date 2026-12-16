package app.dispofold.desktop.update;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The bundle assembled from a bundle.json and a signature made elsewhere, as the release does it. */
public class BundleMakerTest {

    @TempDir
    Path tmp;

    KeyPair keys;
    Path app;
    Version version = Version.parse("1.2.3");

    @BeforeEach
    void setUp() throws IOException {
        keys = SignTool.keyPair();
        app = tmp.resolve("quarkus-app");
        Files.createDirectories(app.resolve("lib/main"));
        Files.writeString(app.resolve("quarkus-run.jar"), "run");
        Files.writeString(app.resolve("lib/main/a.jar"), "a");
        Files.writeString(app.resolve("lib/main/b.jar"), "b");
    }

    @Test
    void assembledBundleHasTheBytesOfTheOneMadeInOneStep() throws IOException, BundleException {
        Path made = BundleMaker.make(app, version, keys.getPrivate(), tmp.resolve("made"));
        byte[] json = BundleMaker.manifest(app, version);
        // a signature file as openssl and base64 leave it, with a line break at the end
        String sig = BundleMaker.sign(keys.getPrivate(), json) + "\n";

        Path assembled = BundleMaker.assemble(app, json, sig, tmp.resolve("assembled"));

        assertThat(assembled.getFileName()).isEqualTo(made.getFileName());
        assertThat(Files.readAllBytes(assembled)).isEqualTo(Files.readAllBytes(made));
        assertThat(new BundleVerifier(keys.getPublic()).verifyZip(assembled, tmp.resolve("assembled"), null))
                .isEqualTo(version);
    }

    @Test
    void appFolderThatDoesNotMatchBundleJsonIsRefused() throws IOException {
        byte[] json = BundleMaker.manifest(app, version);
        String sig = BundleMaker.sign(keys.getPrivate(), json);
        Files.writeString(app.resolve("lib/main/a.jar"), "changed after the manifest");

        assertThatThrownBy(() -> BundleMaker.assemble(app, json, sig, tmp.resolve("out")))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("does not match bundle.json");
        assertThat(tmp.resolve("out")).doesNotExist();
    }

    @Test
    void signatureThatIsNoEd25519SignatureIsRefused() throws IOException {
        byte[] json = BundleMaker.manifest(app, version);

        assertThatThrownBy(() -> BundleMaker.assemble(app, json, "bm90IGEgc2lnbmF0dXJl", tmp.resolve("out")))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("Not an Ed25519 signature");
    }

    @Test
    void bundleJsonWithoutVersionIsRefused() {
        byte[] json = "{\"files\": {}}".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> BundleMaker.assemble(app, json, "x", tmp.resolve("out")))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("without a valid version");
    }
}
