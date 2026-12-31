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
    void aWrongPasswordIsToldApartFromADamagedFileBeforeAnyBlockIsRead() throws Exception {
        Path file = write(random(1000));
        refused("backup.password", () -> read(file, PASSWORD + "x"));
        // the check value does not depend on the blocks: with every block damaged, still the password
        refused("backup.password", () -> read(payload(file, p -> new byte[p.length]), PASSWORD + "x"));
        // a changed check value is a wrong password, too
        refused("backup.password", () -> read(manifest(file, m -> ((ObjectNode) m.path("kdf")).put("check",
                java.util.Base64.getEncoder().encodeToString(new byte[32]))), PASSWORD));
    }

    @Test
    void theKeysFollowTheDocumentedDerivation() {
        // computed with Python's hashlib and hmac from the description in docs/datenformat.md
        BackupFile.Keys k = BackupFile.keys("Gru\u0308\u00dfe, ein Passwort", bytes(16), 600_000);
        assertThat(java.util.HexFormat.of().formatHex(k.aes()))
                .isEqualTo("6664edc163fd2b0ea874c8044b9227ad5470fa60814b2a0cb6dd849215a42020");
        assertThat(java.util.HexFormat.of().formatHex(k.check()))
                .isEqualTo("655f298a0d28bf8c034cabed4f86d47924f6dbb04523e4bf85fa1e962249a4dd");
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
                m -> m.remove("created"),
                // the bounds written out: what the program writes up to about three times that
                m -> ((ObjectNode) m.path("kdf")).put("iterations", 599_999),
                m -> ((ObjectNode) m.path("kdf")).put("iterations", 2_000_001),
                // Base64 with padding only
                m -> ((ObjectNode) m.path("kdf")).put("salt", m.path("kdf").path("salt").asText().replace("=", "")),
                m -> ((ObjectNode) m.path("kdf")).remove("check"),
                m -> ((ObjectNode) m.path("kdf")).put("check",
                        java.util.Base64.getEncoder().encodeToString(new byte[31])),
                // exactly the documented fields, with their types
                m -> m.put("comment", "x"),
                m -> ((ObjectNode) m.path("kdf")).put("hash", "x"),
                m -> ((ObjectNode) m.path("cipher")).put("tagSize", 16),
                m -> m.put("version", 1.0),
                m -> ((ObjectNode) m.path("cipher")).put("blockSize", 1048576.0),
                m -> ((ObjectNode) m.path("tables")).put("dataset", 1.0),
                m -> ((ObjectNode) m.path("tables")).put("Dataset", 1),
                m -> ((ObjectNode) m.path("tables")).put("data set", 1),
                m -> m.put("created", "2027-01-02 08:00:00"),
                m -> m.put("created", "2027-01-02T08:00:00+01:00"),
                m -> m.put("program", "0.58.0 <b>"),
                m -> m.put("program", "1".repeat(65)),
                m -> m.put("edition", "cloud"),
                m -> m.put("schema", "10.a"),
                m -> m.put("schema", "1".repeat(20)));
        for (java.util.function.Consumer<ObjectNode> change : changes) {
            Path changed = manifest(file, change);
            refused("backup.invalid", () -> BackupFile.LIMITS.header(changed, "10"));
            refused("backup.invalid", () -> read(changed, PASSWORD));
        }
    }

    @Test
    void aBackupOfANewerFormatOrSchemaIsRefusedWithoutThePassword() throws Exception {
        Path file = write(random(100));
        Path format = manifest(file, m -> m.put("version", BackupFile.VERSION_NEXT_DAY + 1));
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

    static byte[] bytes(int n) {
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) {
            b[i] = (byte) i;
        }
        return b;
    }

    /** The file with the raw text of its manifest changed by {@code change}, the payload as it was. */
    Path rawManifest(Path file, java.util.function.UnaryOperator<String> change) throws IOException {
        Map<String, byte[]> e = entries(file);
        e.put(BackupFile.MANIFEST, change.apply(new String(e.get(BackupFile.MANIFEST), StandardCharsets.UTF_8))
                .getBytes(StandardCharsets.UTF_8));
        return zip(e);
    }

    /** A file whose blocks hold {@code plain} as it is (not necessarily zlib), sealed under {@link #PASSWORD}. */
    Path sealed(byte[] plain) throws IOException {
        byte[] salt = random(BackupFile.SALT);
        byte[] prefix = Arrays.copyOf(random(BackupFile.SALT), BackupFile.NONCE_PREFIX);
        BackupFile.Keys k = BackupFile.keys(PASSWORD, salt, BackupFile.ITERATIONS);
        byte[] manifest = BackupFile.manifest(HEADER, salt, prefix, k.check());
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        BackupFile.Sealer sealer = new BackupFile.Sealer(payload,
                new javax.crypto.spec.SecretKeySpec(k.aes(), "AES"), prefix, BackupFile.digest(manifest));
        sealer.write(plain, 0, plain.length);
        sealer.end();
        Map<String, byte[]> e = new LinkedHashMap<>();
        e.put(BackupFile.MANIFEST, manifest);
        e.put(BackupFile.PAYLOAD, payload.toByteArray());
        return zip(e);
    }

    static byte[] zlib(byte[] data) {
        java.util.zip.Deflater d = new java.util.zip.Deflater();
        try {
            d.setInput(data);
            d.finish();
            byte[] out = new byte[data.length + 1024];
            int n = d.deflate(out);
            return Arrays.copyOf(out, n);
        } finally {
            d.end();
        }
    }

    /** The file's bytes with {@code change} applied, under a new name. */
    Path bytes(Path file, java.util.function.UnaryOperator<byte[]> change) throws IOException {
        return Files.write(Files.createTempFile(dir, "b", ".dfsicherung"), change.apply(Files.readAllBytes(file)));
    }

    static int find(byte[] all, String text, int from) {
        byte[] part = text.getBytes(StandardCharsets.US_ASCII);
        for (int i = from; i + part.length <= all.length; i++) {
            if (Arrays.equals(all, i, i + part.length, part, 0, part.length)) {
                return i;
            }
        }
        throw new AssertionError("not found: " + text);
    }

    static void put(byte[] all, int at, String text) {
        byte[] part = text.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(part, 0, all, at, part.length);
    }

    @Test
    void theZipIsExactlyWhatTheWriterProduces() throws Exception {
        Path file = write(random(100));
        java.util.List<java.util.function.UnaryOperator<byte[]>> changes = java.util.List.of(
                // a comment after the end record
                b -> {
                    byte[] c = Arrays.copyOf(b, b.length + 3);
                    c[b.length - 2] = 3;
                    return c;
                },
                // bytes after the end record, or before the first entry
                b -> Arrays.copyOf(b, b.length + 1),
                b -> {
                    byte[] c = new byte[b.length + 4];
                    System.arraycopy(b, 0, c, 4, b.length);
                    return c;
                },
                // the name in the local header differs from the central directory's (same length)
                b -> {
                    byte[] c = b.clone();
                    put(c, find(c, BackupFile.PAYLOAD, 0), "payload.bim");
                    return c;
                },
                // a damaged checksum, in the data descriptor or in the central directory
                b -> {
                    byte[] c = b.clone();
                    int dd = find(c, "PK\u0007\u0008", 0);
                    c[dd + 4] ^= 1;
                    return c;
                },
                b -> {
                    byte[] c = b.clone();
                    int cen = find(c, "PK\u0001\u0002", 0);
                    c[cen + 16] ^= 1;
                    return c;
                },
                // a central directory that claims more than it has
                b -> {
                    byte[] c = b.clone();
                    java.nio.ByteBuffer.wrap(c).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(c.length - 22 + 12,
                            Integer.MAX_VALUE);
                    return c;
                },
                // cut off
                b -> Arrays.copyOf(b, b.length / 2),
                b -> Arrays.copyOf(b, b.length - 1));
        for (java.util.function.UnaryOperator<byte[]> change : changes) {
            Path changed = bytes(file, change);
            assertThatThrownBy(() -> BackupFile.LIMITS.header(changed, "10")).isInstanceOf(BackupException.class);
            // the ZIP's own fields disagree: not a backup as written (data against their checksum: below)
            refused("backup.invalid", () -> read(changed, PASSWORD));
        }
        // the same name twice (written under another name, then renamed in place)
        Map<String, byte[]> e = entries(file);
        Map<String, byte[]> twice = new LinkedHashMap<>();
        twice.put(BackupFile.MANIFEST, e.get(BackupFile.MANIFEST));
        twice.put("manifest.jsox", e.get(BackupFile.MANIFEST));
        Path dup = bytes(zip(twice), b -> {
            // in the local header and in the central directory
            byte[] c = b.clone();
            put(c, find(c, "manifest.jsox", 0), BackupFile.MANIFEST);
            put(c, find(c, "manifest.jsox", 0), BackupFile.MANIFEST);
            return c;
        });
        refused("backup.invalid", () -> BackupFile.LIMITS.header(dup, "10"));
        // entries stored instead of compressed, or in a folder
        Path stored = Files.createTempFile(dir, "s", ".dfsicherung");
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(stored))) {
            for (Map.Entry<String, byte[]> en : e.entrySet()) {
                ZipEntry entry = new ZipEntry(en.getKey());
                entry.setMethod(ZipEntry.STORED);
                entry.setSize(en.getValue().length);
                java.util.zip.CRC32 crc = new java.util.zip.CRC32();
                crc.update(en.getValue());
                entry.setCrc(crc.getValue());
                z.putNextEntry(entry);
                z.write(en.getValue());
                z.closeEntry();
            }
        }
        refused("backup.invalid", () -> BackupFile.LIMITS.header(stored, "10"));
        Map<String, byte[]> nested = new LinkedHashMap<>();
        nested.put("a/" + BackupFile.MANIFEST, e.get(BackupFile.MANIFEST));
        nested.put(BackupFile.PAYLOAD, e.get(BackupFile.PAYLOAD));
        Path folder = zip(nested);
        refused("backup.invalid", () -> BackupFile.LIMITS.header(folder, "10"));
    }

    @Test
    void aHugeCentralDirectoryIsRefusedWithoutReadingIt() throws Exception {
        // 60 000 entries with long names: about 21 MB of central directory, which a ZIP library loads whole
        int entries = 60_000;
        byte[] name = new byte[300];
        Arrays.fill(name, (byte) 'a');
        Path file = dir.resolve("gross.dfsicherung");
        long cdSize;
        try (OutputStream out = new java.io.BufferedOutputStream(Files.newOutputStream(file))) {
            java.nio.ByteBuffer cen = java.nio.ByteBuffer.allocate(46).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < entries; i++) {
                cen.clear();
                cen.putInt(0x02014b50).putShort((short) 20).putShort((short) 20).putShort((short) 0)
                        .putShort((short) 0).putInt(0).putInt(0).putInt(0).putInt(0).putShort((short) name.length)
                        .putShort((short) 0).putShort((short) 0).putShort((short) 0).putShort((short) 0).putInt(0)
                        .putInt(0);
                out.write(cen.array());
                out.write(name);
            }
            cdSize = (long) entries * (46 + name.length);
            java.nio.ByteBuffer end = java.nio.ByteBuffer.allocate(22).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            end.putInt(0x06054b50).putShort((short) 0).putShort((short) 0).putShort((short) entries)
                    .putShort((short) entries).putInt((int) cdSize).putInt(0).putShort((short) 0);
            out.write(end.array());
        }
        com.sun.management.ThreadMXBean threads = (com.sun.management.ThreadMXBean) java.lang.management
                .ManagementFactory.getThreadMXBean();
        long before = threads.getCurrentThreadAllocatedBytes();
        refused("backup.invalid", () -> BackupFile.LIMITS.header(file, "10"));
        refused("backup.invalid", () -> read(file, PASSWORD));
        assertThat(threads.getCurrentThreadAllocatedBytes() - before).as("bytes allocated").isLessThan(4L << 20);
    }

    @Test
    void damageInTheZipLayerOrTheCompressionOfThePayloadIsADamagedFile() throws Exception {
        // checked blocks whose content ends in the middle of the zlib stream
        byte[] stream = zlib(random(5000));
        refused("backup.unreadable", () -> read(sealed(Arrays.copyOf(stream, stream.length / 2)), PASSWORD));
        // checked blocks that are no zlib stream at all
        refused("backup.unreadable", () -> read(sealed(random(300)), PASSWORD));
        // and the stream as it is reads
        assertThat(read(sealed(stream), PASSWORD)).isEqualTo(random(5000));
    }

    @Test
    void aZlibStreamThatWaitsForADictionaryIsNotComplete() throws Exception {
        // a zlib header with a preset dictionary (FDICT) and its id: the inflater stops before any data
        byte[] header = { 0x78, 0x20, 1, 2, 3, 4 };
        refused("backup.unreadable", () -> read(sealed(header), PASSWORD));
    }

    @Test
    void thePasswordHeaderIsStrictBase64() throws Exception {
        assertThat(BackupService.password("YWI=")).isEqualTo("ab");
        refused("backup.invalid", () -> BackupService.password("YWI"));
        refused("backup.invalid", () -> BackupService.password("YW I="));
    }

    @Test
    void nothingMayFollowTheEndOfTheCompressedContent() throws Exception {
        byte[] stream = zlib("{}".getBytes(StandardCharsets.UTF_8));
        byte[] more = Arrays.copyOf(stream, stream.length + 1);
        refused("backup.invalid", () -> read(sealed(more), PASSWORD));
        byte[] twice = new byte[stream.length * 2];
        System.arraycopy(stream, 0, twice, 0, stream.length);
        System.arraycopy(stream, 0, twice, stream.length, stream.length);
        refused("backup.invalid", () -> read(sealed(twice), PASSWORD));
    }

    @Test
    void aManifestWithDuplicateKeysOrChangedOnlyInWhitespaceIsRefused() throws Exception {
        Path file = write(random(100));
        refused("backup.invalid", () -> BackupFile.LIMITS.header(rawManifest(file,
                m -> m.replaceFirst("\\{", "{\"edition\":\"server\",")), "10"));
        // the same JSON, other bytes: the blocks belong to the bytes
        Path spaced = rawManifest(file, m -> m.replace(",", ", "));
        assertThat(BackupFile.LIMITS.header(spaced, "10")).isEqualTo(HEADER);
        refused("backup.unreadable", () -> read(spaced, PASSWORD));
        // a second JSON value after the manifest
        refused("backup.invalid", () -> BackupFile.LIMITS.header(rawManifest(file, m -> m + " {}"), "10"));
    }

    @Test
    void blocksAppendedOrTakenFromAnotherFileWithTheSamePasswordAreRefused() throws Exception {
        int sealed = BackupFile.BLOCK + 16;
        Path a = write(random(BackupFile.BLOCK * 2 + 100));
        Path b = write(random(BackupFile.BLOCK * 2 + 100));
        byte[] other = entries(b).get(BackupFile.PAYLOAD);
        // the first block of the other file in place of this one's
        refused("backup.unreadable", () -> read(payload(a, p -> {
            byte[] q = p.clone();
            System.arraycopy(other, 0, q, 0, sealed);
            return q;
        }), PASSWORD));
        // the whole payload of the other file
        refused("backup.unreadable", () -> read(payload(a, p -> other), PASSWORD));
        // the last block once more, or a byte more
        refused("backup.unreadable", () -> read(payload(a, p -> {
            byte[] q = Arrays.copyOf(p, p.length + (p.length - 2 * sealed));
            System.arraycopy(p, 2 * sealed, q, p.length, p.length - 2 * sealed);
            return q;
        }), PASSWORD));
        refused("backup.unreadable", () -> read(payload(a, p -> Arrays.copyOf(p, p.length + 1)), PASSWORD));
    }

    @Test
    void theBlockCounterDoesNotRunOver() throws Exception {
        BackupFile.Sealer sealer = new BackupFile.Sealer(OutputStream.nullOutputStream(),
                new javax.crypto.spec.SecretKeySpec(new byte[32], "AES"), new byte[8], new byte[32]);
        sealer.counter = BackupFile.MAX_BLOCKS;
        assertThatThrownBy(sealer::end).isInstanceOf(BackupFile.Refused.class)
                .satisfies(e -> assertThat(((BackupFile.Refused) e).refusal.code()).isEqualTo("backup.tooLarge"));
        // a correctly sealed last block at the counter that is refused: only the counter stops it
        javax.crypto.Cipher gcm = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
        gcm.init(javax.crypto.Cipher.ENCRYPT_MODE, new javax.crypto.spec.SecretKeySpec(new byte[32], "AES"),
                new javax.crypto.spec.GCMParameterSpec(BackupFile.TAG * 8,
                        BackupFile.nonce(new byte[8], BackupFile.MAX_BLOCKS)));
        gcm.updateAAD(BackupFile.aad(new byte[32], BackupFile.MAX_BLOCKS, true));
        byte[] block = gcm.doFinal(new byte[] { 1, 2, 3 });
        BackupFile.Opener opener = new BackupFile.Opener(new java.io.ByteArrayInputStream(block),
                new javax.crypto.spec.SecretKeySpec(new byte[32], "AES"), new byte[8], new byte[32]);
        opener.counter = BackupFile.MAX_BLOCKS;
        assertThatThrownBy(opener::read).isInstanceOf(BackupFile.Refused.class)
                .satisfies(e -> assertThat(((BackupFile.Refused) e).refusal.code()).isEqualTo("backup.unreadable"));
        // and the limits keep the counter below 2^32
        assertThat(BackupFile.MAX_BLOCKS).isLessThanOrEqualTo(1L << 32);
    }

    @Test
    void zip64MarkersAreNotTakenAsSizesWithoutThePassword() throws Exception {
        Path file = write(random(5000));
        byte[] b = Files.readAllBytes(file);
        int central = b.length - BackupFile.END - BackupFile.CENTRAL_SIZE;
        int end = b.length - BackupFile.END;
        int payload = central + BackupFile.CENTRAL + BackupFile.MANIFEST.length();
        // sizes (with the data descriptor alike), offsets and counts of entries
        Map<String, int[]> markers = new java.util.LinkedHashMap<>();
        markers.put("size", new int[] { payload + 24, 4, central - BackupFile.DESCRIPTOR + 12, 4 });
        markers.put("compressed size", new int[] { payload + 20, 4, central - BackupFile.DESCRIPTOR + 8, 4 });
        markers.put("offset of the local header", new int[] { payload + 42, 4 });
        markers.put("offset of the directory", new int[] { end + 16, 4 });
        markers.put("size of the directory", new int[] { end + 12, 4 });
        markers.put("entries on this disk", new int[] { end + 8, 2 });
        markers.put("entries", new int[] { end + 10, 2 });
        for (Map.Entry<String, int[]> m : markers.entrySet()) {
            byte[] c = b.clone();
            int[] at = m.getValue();
            for (int i = 0; i < at.length; i += 2) {
                Arrays.fill(c, at[i], at[i] + at[i + 1], (byte) 0xFF);
            }
            Path changed = Files.write(dir.resolve("zip64.dfsicherung"), c);
            assertThatThrownBy(() -> BackupFile.LIMITS.header(changed, "10")).as(m.getKey())
                    .isInstanceOf(BackupException.class)
                    .satisfies(e -> assertThat(((BackupException) e).code()).isEqualTo("backup.invalid"));
        }
    }

    @Test
    void aManifestInAnotherEncodingThanUtf8OrAfterSpaceIsRefused() throws Exception {
        Path file = write(random(100));
        byte[] m = entries(file).get(BackupFile.MANIFEST);
        String text = new String(m, StandardCharsets.UTF_8);
        byte[] bom = { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF };
        byte[] withBom = Arrays.copyOf(bom, bom.length + m.length);
        System.arraycopy(m, 0, withBom, bom.length, m.length);
        for (byte[] other : java.util.List.of(withBom, text.getBytes(StandardCharsets.UTF_16LE),
                text.getBytes(StandardCharsets.UTF_16), text.getBytes(java.nio.charset.Charset.forName("UTF-32BE")),
                (" " + text).getBytes(StandardCharsets.UTF_8))) {
            Map<String, byte[]> e = entries(file);
            e.put(BackupFile.MANIFEST, other);
            Path changed = zip(e);
            refused("backup.invalid", () -> BackupFile.LIMITS.header(changed, "10"));
        }
    }

    @Test
    void aManifestOfALaterVersionIsNewerWhateverElseItChanges() throws Exception {
        Path file = write(random(100));
        java.util.List<java.util.function.Consumer<ObjectNode>> later = java.util.List.of(
                m -> m.put("version", 4),
                m -> ((ObjectNode) m.put("version", 4).path("kdf")).put("name", "Argon2id"),
                m -> m.put("version", 4).remove("cipher"),
                m -> m.put("version", 4).put("extra", true).remove("tables"),
                m -> m.put("version", 4).put("program", "?").put("schema", "x").put("created", "gestern"),
                m -> m.put("version", new java.math.BigInteger("2147483648")),
                m -> m.put("version", new java.math.BigInteger("99999999999999999999")),
                // the most digits a number may have in the manifest
                m -> m.put("version", new java.math.BigInteger("9".repeat(1000))));
        for (java.util.function.Consumer<ObjectNode> change : later) {
            Path changed = manifest(file, change);
            refused("backup.newer", () -> BackupFile.LIMITS.header(changed, "10"));
            refused("backup.newer", () -> BackupFile.LIMITS.read(changed, PASSWORD, "10", DRAIN));
        }
        java.util.List<java.util.function.Consumer<ObjectNode>> invalid = java.util.List.of(
                m -> m.put("version", 0), m -> m.put("version", -1), m -> m.put("version", "2"),
                m -> m.put("version", 1.5), m -> m.remove("version"), m -> m.put("format", "x").put("version", 2),
                m -> m.put("version", new java.math.BigInteger("9".repeat(1001))));
        for (java.util.function.Consumer<ObjectNode> change : invalid) {
            Path changed = manifest(file, change);
            refused("backup.invalid", () -> BackupFile.LIMITS.header(changed, "10"));
        }
    }

    @Test
    void theEnvelopeOfTheManifestHasFixedLimitsThatALaterVersionMeets() throws Exception {
        Path file = write(random(100));
        java.util.function.UnaryOperator<String> v2 = s -> {
            assertThat(s).contains("\"version\":1,");
            return s.replaceFirst("\"version\":1,", "\"version\":4,");
        };
        // a later version with fields this program does not know: newer, as long as the envelope holds
        java.util.List<java.util.function.UnaryOperator<String>> newer = java.util.List.of(
                // a number of 1000 digits
                s -> v2.apply(s).replaceFirst("\\{", "{\"x\":" + "9".repeat(1000) + ","),
                // nesting of 1000 levels, the manifest's object counted
                s -> v2.apply(s).replaceFirst("\\{", "{\"x\":" + "[".repeat(999) + "]".repeat(999) + ","),
                // a long name: only the 64 KiB of the manifest bound it
                s -> v2.apply(s).replaceFirst("\\{", "{\"" + "n".repeat(60_000) + "\":1,"),
                // white space after the object
                s -> v2.apply(s) + " \n\t\r");
        for (java.util.function.UnaryOperator<String> change : newer) {
            Path changed = rawManifest(file, change);
            refused("backup.newer", () -> BackupFile.LIMITS.header(changed, "10"));
        }
        java.util.List<java.util.function.UnaryOperator<String>> invalid = java.util.List.of(
                s -> v2.apply(s).replaceFirst("\\{", "{\"x\":" + "9".repeat(1001) + ","),
                s -> v2.apply(s).replaceFirst("\\{", "{\"x\":" + "[".repeat(1000) + "]".repeat(1000) + ","),
                s -> s.replaceFirst("\"version\":1,", "\"version\":3e0,"),
                s -> s.replaceFirst("\"version\":1,", "\"version\":3.0,"),
                s -> v2.apply(s) + " x",
                s -> v2.apply(s) + "{}");
        for (java.util.function.UnaryOperator<String> change : invalid) {
            Path changed = rawManifest(file, change);
            refused("backup.invalid", () -> BackupFile.LIMITS.header(changed, "10"));
        }
    }

    @Test
    void aNewPasswordHasOnlyCharactersOfUnicode15WhichTheRuntimeNormalizesAsTheFormatSays() throws Exception {
        // tripwire: Java 21 has Unicode 15.0, where NFC leaves U+113C2 U+113C2 as it is (Unicode 16 composes it);
        // a runtime of another Unicode version fails here, before it writes passwords others read differently
        String pair = new String(Character.toChars(0x113C2)).repeat(2);
        assertThat(Normalizer.normalize(pair, Normalizer.Form.NFC)).isEqualTo(pair);
        assertThat(Character.getType(0x113C2)).isEqualTo((int) Character.UNASSIGNED);
        // creating refuses a code point unassigned in Unicode 15.0: a later reader may normalize it otherwise
        refused("backup.passwordInvalid", () -> BackupService.checkPassword("ein langes Passwort" + pair));
        refused("backup.passwordInvalid", () -> BackupService.checkPassword("ein langes Passwort\u0378"));
        // assigned characters normalize the same in every later version, also those new in 15.0 and beyond the BMP
        BackupService.checkPassword("ein langes Passwort " + new String(Character.toChars(0x11F00)) + "\u00e9\u20ac"
                + new String(Character.toChars(0x1F600)));
    }

    @Test
    void anUploadThatEndsAfterItsTimeIsRefusedToo() throws Exception {
        long before = BackupService.uploadMillis;
        BackupService.uploadMillis = 100;
        try {
            // one byte at once, then the end of the stream after the time
            InputStream late = new InputStream() {
                boolean sent;

                @Override
                public int read() {
                    throw new UnsupportedOperationException();
                }

                @Override
                public int read(byte[] b, int off, int len) {
                    if (!sent) {
                        sent = true;
                        b[off] = 1;
                        return 1;
                    }
                    try {
                        Thread.sleep(300);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return -1;
                }
            };
            refused("backup.uploadTimeout", () -> BackupService.receive(late, dir.resolve("spaet")));
        } finally {
            BackupService.uploadMillis = before;
        }
    }

    @Test
    void aPasswordIsWellFormedUnicodeOfAtMost1024BytesInUtf8() throws Exception {
        String max = "\u00e9".repeat(512);
        BackupService.checkPassword(max);
        refused("backup.passwordLong", () -> BackupService.checkPassword(max + "a"));
        refused("backup.passwordInvalid", () -> BackupService.checkPassword("ein langes Passwort\uD800"));
        refused("backup.passwordInvalid", () -> BackupService.checkPassword("\uDC00ein langes Passwort"));
        java.util.Base64.Encoder b64 = java.util.Base64.getEncoder();
        assertThat(BackupService.password(b64.encodeToString(max.getBytes(StandardCharsets.UTF_8)))).isEqualTo(max);
        refused("backup.passwordLong",
                () -> BackupService.password(b64.encodeToString((max + "a").getBytes(StandardCharsets.UTF_8))));
        // a lone surrogate in UTF-8 form (CESU) is no UTF-8
        byte[] lone = "ein langes Passwort".getBytes(StandardCharsets.UTF_8);
        byte[] cesu = Arrays.copyOf(lone, lone.length + 3);
        cesu[lone.length] = (byte) 0xED;
        cesu[lone.length + 1] = (byte) 0xA0;
        cesu[lone.length + 2] = (byte) 0x80;
        refused("backup.passwordInvalid", () -> BackupService.password(b64.encodeToString(cesu)));
    }

    @Test
    void theWriterRefusesWhatItsOwnReaderWouldRefuse() {
        java.util.Map<String, Long> many = new java.util.TreeMap<>();
        for (int i = 0; i <= BackupFile.MAX_TABLES; i++) {
            many.put("t" + i, 0L);
        }
        for (Header h : java.util.List.of(
                new Header(HEADER.created(), "0.58 0", "10", "server", Map.of()),
                new Header(HEADER.created(), "0.58.0", "10", "server", Map.of("Dataset", 1L)),
                new Header(HEADER.created(), "0.58.0", "10", "server", many),
                new Header(HEADER.created(), "0.58.0", "10.x", "server", Map.of()))) {
            assertThatThrownBy(() -> write(BackupFile.LIMITS, PASSWORD, h, new byte[0])).as(h.toString())
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void aFullDiskIsNamedWhenAnUploadIsReceived() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.exists(Path.of("/dev/full")), "Linux");
        refused("backup.noSpace", () -> BackupService.receive(new java.io.ByteArrayInputStream(new byte[100_000]),
                Path.of("/dev/full")));
    }

    @Test
    void aFailedWriteToTheDiskIsNamedByItsReason() {
        Path folder = Path.of("/data/tmp");
        long plenty = 1L << 40;
        for (String[] c : new String[][] {
                { "No space left on device", "backup.noSpace" },
                { "There is not enough space on the disk", "backup.noSpace" },
                { "The disk is full", "backup.noSpace" },
                { "Permission denied", "backup.noWriteRight" },
                { "Read-only file system", "backup.noWriteRight" },
                { "The media is write protected", "backup.noWriteRight" },
                { "Input/output error", "backup.writeFailed" }, { null, "backup.writeFailed" } }) {
            BackupException e = BackupService.diskFailure(new java.io.IOException(c[0]), folder, plenty, true);
            assertThat(e.code()).as(c[0]).isEqualTo(c[1]);
            assertThat(e.params()).containsEntry("path", folder.toString());
        }
        assertThat(BackupService.diskFailure(new java.nio.file.AccessDeniedException("/data/tmp/x"), folder, plenty,
                true).code()).isEqualTo("backup.noWriteRight");
        // the message of the system in another language: the folder says what is wrong
        java.io.IOException german = new java.io.IOException("Auf dem Gerät ist kein Speicherplatz mehr verfügbar");
        assertThat(BackupService.diskFailure(german, folder, 1024, true).code()).isEqualTo("backup.noSpace");
        assertThat(BackupService.diskFailure(german, folder, plenty, false).code()).isEqualTo("backup.noWriteRight");
        assertThat(BackupService.diskFailure(german, folder, plenty, true).code()).isEqualTo("backup.writeFailed");
    }

    /** A folder on a disk with {@code total} bytes, {@code usable} of them free, for {@link java.io.File} only. */
    static Path folder(long total, long usable) {
        java.io.File file = new java.io.File("/data/tmp") {
            @Override
            public long getTotalSpace() {
                return total;
            }

            @Override
            public long getUsableSpace() {
                return usable;
            }
        };
        return (Path) java.lang.reflect.Proxy.newProxyInstance(BackupFileTest.class.getClassLoader(),
                new Class<?>[] { Path.class }, (p, m, a) -> {
                    if (m.getName().equals("toFile")) {
                        return file;
                    }
                    throw new UnsupportedOperationException(m.getName());
                });
    }

    /** A store with nothing left. */
    static final class FullStore extends java.nio.file.FileStore {
        @Override
        public String name() {
            return "full";
        }

        @Override
        public String type() {
            return "full";
        }

        @Override
        public boolean isReadOnly() {
            return false;
        }

        @Override
        public long getTotalSpace() {
            return 1L << 40;
        }

        @Override
        public long getUsableSpace() {
            return 0;
        }

        @Override
        public long getUnallocatedSpace() {
            return 0;
        }

        @Override
        public boolean supportsFileAttributeView(Class<? extends java.nio.file.attribute.FileAttributeView> type) {
            return false;
        }

        @Override
        public boolean supportsFileAttributeView(String name) {
            return false;
        }

        @Override
        public <V extends java.nio.file.attribute.FileStoreAttributeView> V getFileStoreAttributeView(Class<V> type) {
            return null;
        }

        @Override
        public Object getAttribute(String attribute) {
            return null;
        }
    }

    @Test
    void aFullDiskIsNamedAlsoWhereTheSystemCannotNameTheStore() {
        try {
            // a snap's mount namespace: the free space comes from the folder itself, nothing left included
            RestoreService.stores = path -> {
                throw new java.io.IOException("Mount point not found");
            };
            assertThat(RestoreService.usableSpace(folder(1L << 40, 1024))).isEqualTo(1024);
            assertThat(RestoreService.usableSpace(folder(1L << 40, 0))).isZero();
            // a folder without any size (/proc): unknown, not full
            assertThat(RestoreService.usableSpace(folder(0, 0))).isEqualTo(Long.MAX_VALUE);
            // a failed write asks the same lookup: its message in another language, the store full
            java.io.IOException german = new java.io.IOException("Auf dem Gerät ist kein Speicherplatz mehr verfügbar");
            RestoreService.stores = path -> new FullStore();
            assertThat(BackupService.diskFailure(german, Path.of("").toAbsolutePath()).code())
                    .isEqualTo("backup.noSpace");
        } finally {
            RestoreService.stores = Files::getFileStore;
        }
    }

    /** Runs the independent decoder on {@code file} with {@code password} as its exact input. */
    static Process decode(Path file, byte[] password) throws Exception {
        Path script = Path.of("src/test/resources/backup/decode.py").toAbsolutePath();
        Process p = new ProcessBuilder("python3", script.toString(), file.toString()).start();
        try (OutputStream in = p.getOutputStream()) {
            in.write(password);
        }
        return p;
    }

    static String finish(Process p, byte[][] out) throws Exception {
        try (InputStream o = p.getInputStream()) {
            out[0] = o.readAllBytes();
        }
        assertThat(p.waitFor(120, TimeUnit.SECONDS)).isTrue();
        return new String(p.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
    }

    @Test
    void anyZipToolReadsTheFile() throws Exception {
        Path file = write(random(1000));
        String manifest = new String(entries(file).get(BackupFile.MANIFEST), StandardCharsets.UTF_8);
        // Python's zipfile: both entries, their checksums, the manifest as written
        Process python = new ProcessBuilder("python3", "-c", "import sys, zipfile\n"
                + "z = zipfile.ZipFile(sys.argv[1])\n"
                + "assert z.namelist() == ['manifest.json', 'payload.bin'], z.namelist()\n"
                + "assert z.testzip() is None\n"
                + "sys.stdout.buffer.write(z.read('manifest.json'))", file.toString()).start();
        byte[][] out = new byte[1][];
        String err = finish(python, out);
        assertThat(python.exitValue()).as(err).isZero();
        assertThat(new String(out[0], StandardCharsets.UTF_8)).isEqualTo(manifest);
        // and unzip, where there is one
        boolean unzip;
        try {
            unzip = new ProcessBuilder("unzip", "-v").start().waitFor() == 0;
        } catch (IOException e) {
            unzip = false;
        }
        if (unzip) {
            Process p = new ProcessBuilder("unzip", "-p", file.toString(), BackupFile.MANIFEST).start();
            err = finish(p, out);
            assertThat(p.exitValue()).as(err).isZero();
            assertThat(new String(out[0], StandardCharsets.UTF_8)).isEqualTo(manifest);
        }
    }

    @Test
    void theDecoderTakesThePasswordByteForByte() throws Exception {
        // a password that ends in a line break is that password
        String password = "ein Passwort mit Zeilenende\n";
        Path file = write(BackupFile.LIMITS, password, HEADER, random(1000));
        byte[][] out = new byte[1][];
        Process p = decode(file, password.getBytes(StandardCharsets.UTF_8));
        String err = finish(p, out);
        assertThat(p.exitValue()).as(err).isZero();
        assertThat(out[0]).isEqualTo(random(1000));
    }

    @Test
    void theDecoderRefusesWhatTheReaderRefuses() throws Exception {
        byte[] password = PASSWORD.getBytes(StandardCharsets.UTF_8);
        Path file = write(random(BackupFile.BLOCK + 100));
        Map<String, Path> cases = new LinkedHashMap<>();
        cases.put("password", file);
        cases.put("iterations", manifest(file, m -> ((ObjectNode) m.path("kdf")).put("iterations", 2_000_001)));
        // after the full blocks a rest too short for a tag
        cases.put("block", payload(file, p -> Arrays.copyOf(p, (BackupFile.BLOCK + 16) * 2 + 5)));
        Map<String, byte[]> e = entries(file);
        Map<String, byte[]> renamed = new LinkedHashMap<>();
        renamed.put(BackupFile.MANIFEST, e.get(BackupFile.MANIFEST));
        renamed.put("payload.dat", e.get(BackupFile.PAYLOAD));
        cases.put("entries", zip(renamed));
        Map<String, byte[]> swapped = new LinkedHashMap<>();
        swapped.put(BackupFile.PAYLOAD, e.get(BackupFile.PAYLOAD));
        swapped.put(BackupFile.MANIFEST, e.get(BackupFile.MANIFEST));
        Path other = zip(swapped);
        refused("backup.invalid", () -> BackupFile.LIMITS.header(other, "10"));
        Process swappedRun = decode(other, password);
        assertThat(finish(swappedRun, new byte[1][])).contains("refused: entries");
        // checked blocks with more after the end of the zlib stream
        byte[] stream = zlib("{}".getBytes(StandardCharsets.UTF_8));
        cases.put("zlib", sealed(Arrays.copyOf(stream, stream.length + 1)));
        for (Map.Entry<String, Path> c : cases.entrySet()) {
            byte[] input = c.getKey().equals("password") ? "ein anderes Passwort".getBytes(StandardCharsets.UTF_8)
                    : password;
            Process p = decode(c.getValue(), input);
            String err = finish(p, new byte[1][]);
            assertThat(p.exitValue()).as(c.getKey()).isNotZero();
            assertThat(err).as(c.getKey()).contains("refused: " + c.getKey());
        }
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
