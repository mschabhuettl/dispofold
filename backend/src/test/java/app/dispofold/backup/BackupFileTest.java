package app.dispofold.backup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import app.dispofold.backup.BackupFile.Header;

/** The backup file (docs/datenformat.md, "Vollsicherung"), without a database. */
class BackupFileTest {

    static final String PASSWORD = "ein langes Passwort";
    static final ObjectMapper MAPPER = new ObjectMapper();
    static final Header HEADER = new Header(Instant.parse("2027-01-02T08:00:00Z"), "0.58.0", "10", "server",
            Map.of("dataset", 1L, "period", 2L));

    static final BackupFile.Sink DRAIN = (h, in) -> in.transferTo(OutputStream.nullOutputStream());

    @TempDir
    Path dir;

    Path write(BackupFile limits, String password, Header header, byte[] content) throws Exception {
        Path file = Files.createTempFile(dir, "s", ".dfsicherung");
        try (OutputStream out = Files.newOutputStream(file)) {
            limits.write(out, password, header, c -> c.write(content));
        }
        return file;
    }

    Path write(byte[] content) throws Exception {
        return write(BackupFile.LIMITS, PASSWORD, HEADER, content);
    }

    byte[] read(Path file, String password) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        BackupFile.LIMITS.read(file, password, "10", (h, in) -> in.transferTo(out));
        return out.toByteArray();
    }

    static byte[] random(int n) {
        byte[] b = new byte[n];
        new Random(7).nextBytes(b);
        return b;
    }

    /** The entries of a backup file, in order. */
    static Map<String, byte[]> entries(Path file) throws IOException {
        Map<String, byte[]> m = new LinkedHashMap<>();
        try (ZipInputStream z = new ZipInputStream(Files.newInputStream(file))) {
            for (ZipEntry e; (e = z.getNextEntry()) != null;) {
                m.put(e.getName(), z.readAllBytes());
            }
        }
        return m;
    }

    Path zip(Map<String, byte[]> entries) throws IOException {
        Path file = Files.createTempFile(dir, "z", ".dfsicherung");
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(file))) {
            for (Map.Entry<String, byte[]> e : entries.entrySet()) {
                z.putNextEntry(new ZipEntry(e.getKey()));
                z.write(e.getValue());
                z.closeEntry();
            }
        }
        return file;
    }

    /** The file with its manifest changed by {@code change}, the payload as it was. */
    Path manifest(Path file, java.util.function.Consumer<ObjectNode> change) throws IOException {
        Map<String, byte[]> e = entries(file);
        ObjectNode m = (ObjectNode) MAPPER.readTree(e.get(BackupFile.MANIFEST));
        change.accept(m);
        e.put(BackupFile.MANIFEST, MAPPER.writeValueAsBytes(m));
        return zip(e);
    }

    Path payload(Path file, java.util.function.UnaryOperator<byte[]> change) throws IOException {
        Map<String, byte[]> e = entries(file);
        e.put(BackupFile.PAYLOAD, change.apply(e.get(BackupFile.PAYLOAD)));
        return zip(e);
    }

    static void refused(String code, org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(BackupException.class)
                .satisfies(e -> assertThat(((BackupException) e).code()).isEqualTo(code));
    }

    @Test
    void contentOfSeveralBlocksComesBackAsItWentWithTheHeader() throws Exception {
        byte[] content = random(BackupFile.BLOCK * 5 / 2);
        Path file = write(content);
        assertThat(read(file, PASSWORD)).isEqualTo(content);
        assertThat(BackupFile.LIMITS.header(file, "10")).isEqualTo(HEADER);
        assertThat(BackupFile.LIMITS.read(file, PASSWORD, "10", DRAIN))
                .isEqualTo(HEADER);
        assertThat(entries(file).keySet()).containsExactly(BackupFile.MANIFEST, BackupFile.PAYLOAD);
        // the content is not in the file as it is
        byte[] all = Files.readAllBytes(file);
        assertThat(indexOf(all, Arrays.copyOf(content, 64))).isNegative();
    }

    @Test
    void emptyAndSmallContent() throws Exception {
        assertThat(read(write(new byte[0]), PASSWORD)).isEmpty();
        assertThat(read(write("{}".getBytes(StandardCharsets.UTF_8)), PASSWORD)).asString().isEqualTo("{}");
    }

    @Test
    void theManifestNamesTheParametersAndNoSecret() throws Exception {
        Path file = write("geheim".getBytes(StandardCharsets.UTF_8));
        ObjectNode m = (ObjectNode) MAPPER.readTree(entries(file).get(BackupFile.MANIFEST));
        assertThat(m.path("format").asText()).isEqualTo(BackupFile.FORMAT);
        assertThat(m.path("version").asInt()).isEqualTo(BackupFile.VERSION);
        assertThat(m.path("kdf").path("name").asText()).isEqualTo("PBKDF2-HMAC-SHA256");
        assertThat(m.path("kdf").path("iterations").asInt()).isEqualTo(BackupFile.ITERATIONS);
        assertThat(java.util.Base64.getDecoder().decode(m.path("kdf").path("salt").asText())).hasSize(BackupFile.SALT);
        assertThat(m.path("cipher").path("name").asText()).isEqualTo("AES-256-GCM");
        assertThat(java.util.Base64.getDecoder().decode(m.path("cipher").path("noncePrefix").asText()))
                .hasSize(BackupFile.NONCE_PREFIX);
        assertThat(m.path("cipher").path("blockSize").asInt()).isEqualTo(BackupFile.BLOCK);
        assertThat(m.toString()).doesNotContain(PASSWORD).doesNotContain("geheim");
        // a fresh salt and nonce prefix per file
        ObjectNode other = (ObjectNode) MAPPER.readTree(entries(write(new byte[0])).get(BackupFile.MANIFEST));
        assertThat(other.path("kdf").path("salt")).isNotEqualTo(m.path("kdf").path("salt"));
        assertThat(other.path("cipher").path("noncePrefix")).isNotEqualTo(m.path("cipher").path("noncePrefix"));
    }

    @Test
    void aWrongPasswordIsRefused() throws Exception {
        Path file = write(random(1000));
        refused("backup.unreadable", () -> read(file, PASSWORD + "x"));
    }

    @Test
    void thePasswordCountsAsItsNfcForm() throws Exception {
        String composed = Normalizer.normalize("Grüße an die Planung", Normalizer.Form.NFC);
        String decomposed = Normalizer.normalize(composed, Normalizer.Form.NFD);
        Path file = write(BackupFile.LIMITS, composed, HEADER, random(100));
        assertThat(read(file, decomposed)).isEqualTo(random(100));
    }

    @Test
    void aChangedByteOfTheManifestOrOfAnyBlockIsRefused() throws Exception {
        Path file = write(random(BackupFile.BLOCK * 2 + 100));
        refused("backup.unreadable", () -> read(manifest(file, m -> m.put("program", "0.58.1")), PASSWORD));
        refused("backup.unreadable", () -> read(manifest(file, m -> m.put("schema", "9")), PASSWORD));
        for (int at : new int[] { 0, BackupFile.BLOCK + 20, BackupFile.BLOCK * 2 + 40 }) {
            refused("backup.unreadable", () -> read(payload(file, p -> {
                byte[] q = p.clone();
                q[at] ^= 1;
                return q;
            }), PASSWORD));
        }
        // the tag of the last block
        refused("backup.unreadable", () -> read(payload(file, p -> {
            byte[] q = p.clone();
            q[q.length - 1] ^= 1;
            return q;
        }), PASSWORD));
    }

    @Test
    void aMissingLastBlockOrBlocksInAnotherOrderAreRefused() throws Exception {
        Path file = write(random(BackupFile.BLOCK * 2 + 100));
        int sealed = BackupFile.BLOCK + 16;
        refused("backup.unreadable", () -> read(payload(file, p -> Arrays.copyOf(p, 2 * sealed)), PASSWORD));
        refused("backup.unreadable", () -> read(payload(file, p -> Arrays.copyOf(p, sealed)), PASSWORD));
        refused("backup.unreadable", () -> read(payload(file, p -> {
            byte[] q = p.clone();
            System.arraycopy(p, sealed, q, 0, sealed);
            System.arraycopy(p, 0, q, sealed, sealed);
            return q;
        }), PASSWORD));
        refused("backup.unreadable", () -> read(payload(file, p -> new byte[0]), PASSWORD));
    }

    @Test
    void kdfAndCipherParametersOutsideTheirBoundsAreRefusedBeforeAnyDecryption() throws Exception {
        Path file = write(random(100));
        java.util.List<java.util.function.Consumer<ObjectNode>> changes = java.util.List.of(
                m -> ((ObjectNode) m.path("kdf")).put("iterations", BackupFile.MIN_ITERATIONS - 1),
                m -> ((ObjectNode) m.path("kdf")).put("iterations", BackupFile.MAX_ITERATIONS + 1),
                m -> ((ObjectNode) m.path("kdf")).put("name", "PBKDF2-HMAC-SHA1"),
                m -> ((ObjectNode) m.path("kdf")).put("salt",
                        java.util.Base64.getEncoder().encodeToString(new byte[15])),
                m -> ((ObjectNode) m.path("cipher")).put("noncePrefix",
                        java.util.Base64.getEncoder().encodeToString(new byte[7])),
                m -> ((ObjectNode) m.path("cipher")).put("blockSize", 4096),
                m -> ((ObjectNode) m.path("cipher")).put("name", "AES-128-GCM"),
                m -> m.put("format", "dispofold/dataset"),
                m -> m.remove("created"));
        for (java.util.function.Consumer<ObjectNode> change : changes) {
            Path changed = manifest(file, change);
            refused("backup.invalid", () -> BackupFile.LIMITS.header(changed, "10"));
            refused("backup.invalid", () -> read(changed, PASSWORD));
        }
    }

    @Test
    void aBackupOfANewerFormatOrSchemaIsRefusedWithoutThePassword() throws Exception {
        Path file = write(random(100));
        Path format = manifest(file, m -> m.put("version", BackupFile.VERSION + 1));
        refused("backup.newer", () -> BackupFile.LIMITS.header(format, "10"));
        Path schema = write(BackupFile.LIMITS, PASSWORD,
                new Header(HEADER.created(), "0.99.0", "11", "server", Map.of()), random(10));
        assertThatThrownBy(() -> BackupFile.LIMITS.header(schema, "10")).isInstanceOf(BackupException.class)
                .satisfies(e -> {
                    assertThat(((BackupException) e).code()).isEqualTo("backup.newer");
                    assertThat(((BackupException) e).params()).containsEntry("program", "0.99.0");
                });
        refused("backup.newer", () -> read(schema, PASSWORD + "falsch"));
        // an older schema is fine
        assertThat(BackupFile.LIMITS.header(file, "11").schema()).isEqualTo("10");
    }

    @Test
    void onlyAZipWithExactlyTheTwoEntriesIsABackup() throws Exception {
        Path file = write(random(100));
        Map<String, byte[]> e = entries(file);
        Map<String, byte[]> extra = new LinkedHashMap<>(e);
        extra.put("readme.txt", new byte[1]);
        Map<String, byte[]> missing = new LinkedHashMap<>(e);
        missing.remove(BackupFile.PAYLOAD);
        Map<String, byte[]> path = new LinkedHashMap<>();
        path.put("../" + BackupFile.MANIFEST, e.get(BackupFile.MANIFEST));
        path.put(BackupFile.PAYLOAD, e.get(BackupFile.PAYLOAD));
        Map<String, byte[]> big = new LinkedHashMap<>(e);
        big.put(BackupFile.MANIFEST, new byte[BackupFile.MAX_MANIFEST + 1]);
        for (Map<String, byte[]> entries : java.util.List.of(extra, missing, path, big)) {
            Path z = zip(entries);
            refused("backup.invalid", () -> BackupFile.LIMITS.header(z, "10"));
            refused("backup.invalid", () -> read(z, PASSWORD));
        }
        Path text = Files.writeString(dir.resolve("kein.dfsicherung"), "kein ZIP");
        refused("backup.invalid", () -> BackupFile.LIMITS.header(text, "10"));
        refused("backup.invalid", () -> read(text, PASSWORD));
    }

    @Test
    void theLimitsHoldWhenWritingAndWhenReading() throws Exception {
        // the block counter cannot run over within the file limit
        assertThat(BackupFile.MAX_FILE / (BackupFile.BLOCK + 16)).isLessThan(1L << 32);
        byte[] content = random(5000);
        Path file = write(content);
        BackupFile small = new BackupFile(1000, BackupFile.MAX_PLAIN);
        refused("backup.tooLarge", () -> small.header(file, "10"));
        refused("backup.tooLarge", () -> small.read(file, PASSWORD, "10", DRAIN));
        refused("backup.tooLarge", () -> write(small, PASSWORD, HEADER, content));
        // much content that compresses to little: counted after decompression
        Path zeros = write(new byte[3 * BackupFile.BLOCK]);
        BackupFile plain = new BackupFile(BackupFile.MAX_FILE, BackupFile.BLOCK);
        refused("backup.tooLarge", () -> plain.read(zeros, PASSWORD, "10", DRAIN));
        refused("backup.tooLarge", () -> write(plain, PASSWORD, HEADER, new byte[3 * BackupFile.BLOCK]));
    }

    @Test
    void anIndependentDecoderReadsTheFileByTheDescriptionInTheDocs() throws Exception {
        // the decoder (Python standard library only, AES-GCM written out) knows the format only from the docs
        // incompressible, so that the file has two blocks: a full one and the last
        byte[] content = random(BackupFile.BLOCK + 50_000);
        String password = "Grüße, ein Passwort";
        Path file = write(BackupFile.LIMITS, password, HEADER, content);
        Path script = Path.of("src/test/resources/backup/decode.py").toAbsolutePath();
        Process p = new ProcessBuilder("python3", script.toString(), file.toString()).redirectErrorStream(false)
                .start();
        try (OutputStream in = p.getOutputStream()) {
            in.write(password.getBytes(StandardCharsets.UTF_8));
        }
        byte[] out;
        try (InputStream o = p.getInputStream()) {
            out = o.readAllBytes();
        }
        assertThat(p.waitFor(120, TimeUnit.SECONDS)).isTrue();
        assertThat(p.exitValue()).as(new String(p.getErrorStream().readAllBytes(), StandardCharsets.UTF_8)).isZero();
        assertThat(out).isEqualTo(content);
    }

    static int indexOf(byte[] all, byte[] part) {
        outer: for (int i = 0; i + part.length <= all.length; i++) {
            for (int j = 0; j < part.length; j++) {
                if (all[i + j] != part[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }
}
