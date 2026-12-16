package app.dispofold.backup;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

import org.flywaydb.core.api.MigrationVersion;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The file of a full backup, format {@value #FORMAT} version {@value #VERSION} (docs/datenformat.md, "Vollsicherung"):
 * a ZIP with exactly {@value #MANIFEST} (the header, readable without the password) and {@value #PAYLOAD} (the
 * content, zlib-compressed, in blocks of {@value #BLOCK} bytes, each sealed with AES-256-GCM under a key from the
 * password; the raw bytes of the manifest are part of every block's associated data).
 */
public final class BackupFile {

    public static final String FORMAT = "dispofold/backup";
    public static final int VERSION = 1;
    public static final String MANIFEST = "manifest.json";
    public static final String PAYLOAD = "payload.bin";
    /** Plain bytes per block; every block but the last is full. */
    public static final int BLOCK = 1 << 20;
    /** The largest backup file, written or read (code backup.tooLarge). */
    public static final long MAX_FILE = 1L << 30;
    /** The largest content after decompression, written or read (code backup.tooLarge). */
    public static final long MAX_PLAIN = 4096L << 20;
    /** The largest manifest. */
    public static final int MAX_MANIFEST = 64 << 10;
    /** PBKDF2 iterations written; a file is read with as many as {@link #MIN_ITERATIONS} to {@link #MAX_ITERATIONS}. */
    public static final int ITERATIONS = 600_000;
    public static final int MIN_ITERATIONS = 600_000;
    public static final int MAX_ITERATIONS = 5_000_000;
    public static final int SALT = 16;
    public static final int NONCE_PREFIX = 8;

    static final String KDF = "PBKDF2-HMAC-SHA256";
    static final String CIPHER = "AES-256-GCM";
    static final int TAG = 16;
    /** Blocks are counted in 4 bytes of the nonce; the file limit keeps far below. */
    static final long MAX_BLOCKS = 0xFFFF_FFFFL;

    /** The limits of the program. */
    public static final BackupFile LIMITS = new BackupFile(MAX_FILE, MAX_PLAIN);

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
    private static final SecureRandom RANDOM = new SecureRandom();

    final long maxFile;
    final long maxPlain;

    BackupFile(long maxFile, long maxPlain) {
        this.maxFile = maxFile;
        this.maxPlain = maxPlain;
    }

    /** The header: when, by which program and schema version, from which edition, how many rows per table. */
    public record Header(Instant created, String program, String schema, String edition, Map<String, Long> tables) {
    }

    /** Writes the content of a backup. */
    public interface Body {
        void write(OutputStream content) throws IOException;
    }

    /** Reads the content of a backup; every byte it gets comes from a block whose tag was checked. */
    public interface Sink {
        void read(Header header, InputStream content) throws IOException, BackupException;
    }

    /** The keys derived from a password: the AES key and the check value of the manifest. */
    record Keys(byte[] aes, byte[] check) {
    }

    /** A refusal raised inside a stream, unwrapped where the stream is used. */
    static final class Refused extends IOException {
        final BackupException refusal;

        Refused(BackupException refusal) {
            super(refusal.getMessage());
            this.refusal = refusal;
        }
    }

    static BackupException tooLarge() {
        return new BackupException("backup.tooLarge", Map.of("maxFile", MAX_FILE),
                "Die Sicherung ist zu groß (höchstens 1 GiB)");
    }

    static BackupException invalid(String why) {
        return new BackupException("backup.invalid", "Die Datei ist keine Sicherung von Dispofold (" + why + ")");
    }

    static BackupException unreadable() {
        return new BackupException("backup.unreadable",
                "Die Sicherung lässt sich nicht lesen: Das Passwort ist falsch oder die Datei beschädigt");
    }

    /** Writes a backup with {@code header} and the content {@code body} writes, under {@code password}. */
    public void write(OutputStream out, String password, Header header, Body body) throws IOException, BackupException {
        byte[] salt = random(SALT);
        byte[] prefix = random(NONCE_PREFIX);
        byte[] manifest = manifest(header, salt, prefix);
        SecretKeySpec key = key(password, salt, ITERATIONS);
        try {
            ZipOutputStream zip = new ZipOutputStream(new Limited(out, maxFile));
            zip.putNextEntry(new ZipEntry(MANIFEST));
            zip.write(manifest);
            zip.closeEntry();
            // the payload is encrypted, compressing it again gains nothing
            zip.setLevel(Deflater.NO_COMPRESSION);
            zip.putNextEntry(new ZipEntry(PAYLOAD));
            Sealer sealer = new Sealer(zip, key, prefix, digest(manifest));
            DeflaterOutputStream content = new DeflaterOutputStream(sealer, new Deflater(Deflater.BEST_SPEED), 1 << 16);
            body.write(new Limited(content, maxPlain) {
                @Override
                public void close() {
                    // the body does not end the content
                }
            });
            content.finish();
            sealer.end();
            zip.closeEntry();
            zip.finish();
        } catch (Refused e) {
            throw e.refusal;
        }
    }

    /**
     * The header of {@code file}, checked without the password: a ZIP with the two entries, sizes, KDF and cipher
     * parameters within their bounds, and not newer than the program ({@code programSchema}, code backup.newer). Not
     * authenticated: only for the early refusal and to show the date before the password is asked.
     */
    public Header header(Path file, String programSchema) throws IOException, BackupException {
        try (Opened o = open(file, programSchema)) {
            return o.header;
        }
    }

    /**
     * Decrypts {@code file} with {@code password}, checks every block and hands the content to {@code sink} as it is
     * checked; nothing of the header is used before the first block is checked. Ends normally only after the last
     * block (with its end mark) was checked.
     */
    public Header read(Path file, String password, String programSchema, Sink sink)
            throws IOException, BackupException {
        try (Opened o = open(file, programSchema)) {
            SecretKeySpec key = key(password, o.salt, o.iterations);
            try (InputStream payload = o.zip.getInputStream(o.payload)) {
                Opener blocks = new Opener(payload, key, o.prefix, digest(o.raw));
                // the first block, checked before anything of the header is used
                blocks.fill();
                InputStream content = new InflaterInputStream(blocks);
                CountingInput counted = new CountingInput(content, maxPlain);
                try {
                    sink.read(o.header, counted);
                    counted.transferTo(OutputStream.nullOutputStream());
                    // every block to the end mark, also after the end of the compressed content
                    blocks.transferTo(OutputStream.nullOutputStream());
                } catch (ZipException e) {
                    // checked blocks that do not decompress: not written by Dispofold
                    throw invalid("Inhalt");
                }
            }
            return o.header;
        } catch (Refused e) {
            throw e.refusal;
        }
    }

    // --- writing ---

    static byte[] manifest(Header header, byte[] salt, byte[] prefix, byte[] check) throws IOException {
        return manifest(header, salt, prefix);
    }

    static byte[] manifest(Header header, byte[] salt, byte[] prefix) throws IOException {
        ObjectNode m = MAPPER.createObjectNode();
        m.put("format", FORMAT);
        m.put("version", VERSION);
        m.put("created", header.created().toString());
        m.put("program", header.program());
        m.put("schema", header.schema());
        m.put("edition", header.edition());
        ObjectNode tables = m.putObject("tables");
        new TreeMap<>(header.tables()).forEach(tables::put);
        ObjectNode kdf = m.putObject("kdf");
        kdf.put("name", KDF);
        kdf.put("iterations", ITERATIONS);
        kdf.put("salt", Base64.getEncoder().encodeToString(salt));
        ObjectNode cipher = m.putObject("cipher");
        cipher.put("name", CIPHER);
        cipher.put("noncePrefix", Base64.getEncoder().encodeToString(prefix));
        cipher.put("blockSize", BLOCK);
        return MAPPER.writeValueAsBytes(m);
    }

    /** Seals what is written in blocks; {@link #end()} seals the last one, with the end mark (it may be empty). */
    static final class Sealer extends OutputStream {
        private final OutputStream out;
        private final SecretKeySpec key;
        private final byte[] prefix;
        private final byte[] digest;
        private final byte[] buffer = new byte[BLOCK];
        private int filled;
        long counter;

        Sealer(OutputStream out, SecretKeySpec key, byte[] prefix, byte[] digest) {
            this.out = out;
            this.key = key;
            this.prefix = prefix;
            this.digest = digest;
        }

        @Override
        public void write(int b) throws IOException {
            write(new byte[] { (byte) b }, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            while (len > 0) {
                if (filled == BLOCK) {
                    // more follows: this block is not the last
                    seal(false);
                }
                int n = Math.min(len, BLOCK - filled);
                System.arraycopy(b, off, buffer, filled, n);
                filled += n;
                off += n;
                len -= n;
            }
        }

        @Override
        public void close() {
            // ended by end(), not by the compressor
        }

        void end() throws IOException {
            seal(true);
        }

        private void seal(boolean last) throws IOException {
            if (counter >= MAX_BLOCKS) {
                throw new Refused(tooLarge());
            }
            try {
                Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG * 8, nonce(prefix, counter)));
                c.updateAAD(aad(digest, counter, last));
                out.write(c.doFinal(buffer, 0, filled));
            } catch (GeneralSecurityException e) {
                throw new IllegalStateException("AES-GCM not available", e);
            }
            counter++;
            filled = 0;
        }
    }

    /** Counts what is written through it; past {@code max} bytes it refuses (backup.tooLarge). */
    static class Limited extends FilterOutputStream {
        private final long max;
        private long count;

        Limited(OutputStream out, long max) {
            super(out);
            this.max = max;
        }

        @Override
        public void write(int b) throws IOException {
            write(new byte[] { (byte) b }, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            count += len;
            if (count > max) {
                throw new Refused(tooLarge());
            }
            out.write(b, off, len);
        }
    }

    // --- reading ---

    /** An opened backup file with its checked header. */
    private static final class Opened implements AutoCloseable {
        ZipFile zip;
        ZipEntry payload;
        byte[] raw;
        Header header;
        byte[] salt;
        byte[] prefix;
        int iterations;

        @Override
        public void close() throws IOException {
            if (zip != null) {
                zip.close();
            }
        }
    }

    private Opened open(Path file, String programSchema) throws IOException, BackupException {
        if (Files.size(file) > maxFile) {
            throw tooLarge();
        }
        Opened o = new Opened();
        try {
            try {
                o.zip = new ZipFile(file.toFile());
            } catch (ZipException e) {
                throw invalid("kein ZIP");
            }
            List<ZipEntry> entries = new ArrayList<>();
            for (Iterator<? extends ZipEntry> it = o.zip.entries().asIterator(); it.hasNext();) {
                entries.add(it.next());
                if (entries.size() > 2) {
                    throw invalid("Einträge");
                }
            }
            ZipEntry manifest = entries.stream().filter(e -> e.getName().equals(MANIFEST)).findFirst().orElse(null);
            o.payload = entries.stream().filter(e -> e.getName().equals(PAYLOAD)).findFirst().orElse(null);
            if (entries.size() != 2 || manifest == null || o.payload == null || manifest.isDirectory()
                    || o.payload.isDirectory()) {
                throw invalid("Einträge");
            }
            if (o.payload.getSize() > maxFile) {
                throw tooLarge();
            }
            try (InputStream in = o.zip.getInputStream(manifest)) {
                o.raw = in.readNBytes(MAX_MANIFEST + 1);
            }
            if (o.raw.length > MAX_MANIFEST) {
                throw invalid("Kopf zu groß");
            }
            parse(o, programSchema);
            return o;
        } catch (BackupException | IOException | RuntimeException e) {
            o.close();
            if (e instanceof ZipException) {
                throw invalid("ZIP");
            }
            throw e;
        }
    }

    private static void parse(Opened o, String programSchema) throws BackupException {
        JsonNode m;
        try {
            m = MAPPER.readTree(o.raw);
        } catch (IOException e) {
            throw invalid("Kopf");
        }
        if (m == null || !m.isObject() || !FORMAT.equals(m.path("format").asText(null))) {
            throw invalid("Format");
        }
        String program = text(m, "program");
        JsonNode version = m.path("version");
        if (!version.isInt() || version.asInt() < 1) {
            throw invalid("Version");
        }
        if (version.asInt() > VERSION) {
            throw newer(program);
        }
        String schema = text(m, "schema");
        MigrationVersion schemaVersion;
        try {
            if (!schema.matches("\\d+(\\.\\d+)*")) {
                throw invalid("Schema");
            }
            schemaVersion = MigrationVersion.fromVersion(schema);
        } catch (RuntimeException e) {
            throw invalid("Schema");
        }
        if (schemaVersion.isNewerThan(programSchema)) {
            throw newer(program);
        }
        Instant created;
        try {
            created = Instant.parse(text(m, "created"));
        } catch (DateTimeParseException e) {
            throw invalid("Zeitpunkt");
        }
        String edition = text(m, "edition");
        JsonNode tables = m.path("tables");
        if (!tables.isObject()) {
            throw invalid("Tabellen");
        }
        Map<String, Long> counts = new LinkedHashMap<>();
        for (Iterator<Map.Entry<String, JsonNode>> it = tables.fields(); it.hasNext();) {
            Map.Entry<String, JsonNode> e = it.next();
            if (!e.getValue().canConvertToExactIntegral() || e.getValue().asLong() < 0) {
                throw invalid("Tabellen");
            }
            counts.put(e.getKey(), e.getValue().asLong());
        }
        JsonNode kdf = m.path("kdf");
        JsonNode cipher = m.path("cipher");
        if (!KDF.equals(kdf.path("name").asText(null)) || !kdf.path("iterations").isInt()
                || kdf.path("iterations").asInt() < MIN_ITERATIONS || kdf.path("iterations").asInt() > MAX_ITERATIONS
                || !CIPHER.equals(cipher.path("name").asText(null)) || !cipher.path("blockSize").isInt()
                || cipher.path("blockSize").asInt() != BLOCK) {
            throw invalid("Verschlüsselung");
        }
        o.salt = bytes(kdf, "salt", SALT);
        o.prefix = bytes(cipher, "noncePrefix", NONCE_PREFIX);
        o.iterations = kdf.path("iterations").asInt();
        o.header = new Header(created, program, schema, edition, Collections.unmodifiableMap(counts));
    }

    private static BackupException newer(String program) {
        return new BackupException("backup.newer", Map.of("program", program),
                "Die Sicherung stammt von einer neueren Version (" + program
                        + "): bitte zuerst Dispofold aktualisieren");
    }

    private static String text(JsonNode m, String field) throws BackupException {
        JsonNode v = m.path(field);
        if (!v.isTextual() || v.asText().isEmpty()) {
            throw invalid(field);
        }
        return v.asText();
    }

    private static byte[] bytes(JsonNode m, String field, int length) throws BackupException {
        try {
            byte[] b = Base64.getDecoder().decode(text(m, field));
            if (b.length != length) {
                throw invalid(field);
            }
            return b;
        } catch (IllegalArgumentException e) {
            throw invalid(field);
        }
    }

    /** Opens the blocks of the payload one by one; the end of the stream is the checked last block. */
    static final class Opener extends InputStream {
        private final InputStream in;
        private final SecretKeySpec key;
        private final byte[] prefix;
        private final byte[] digest;
        private final byte[] sealed = new byte[BLOCK + TAG];
        private byte[] plain = new byte[0];
        private int pos;
        long counter;
        private boolean ended;
        private int peeked = -1;

        Opener(InputStream in, SecretKeySpec key, byte[] prefix, byte[] digest) {
            this.in = in;
            this.key = key;
            this.prefix = prefix;
            this.digest = digest;
        }

        /** Opens the next block if the current one is used up; false at the end. */
        boolean fill() throws IOException {
            while (pos == plain.length) {
                if (ended) {
                    return false;
                }
                int n = 0;
                if (peeked >= 0) {
                    sealed[n++] = (byte) peeked;
                    peeked = -1;
                }
                n += in.readNBytes(sealed, n, sealed.length - n);
                peeked = in.read();
                boolean last = peeked < 0;
                if (n < TAG || counter >= MAX_BLOCKS || (!last && n != sealed.length)) {
                    throw new Refused(unreadable());
                }
                try {
                    Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                    c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG * 8, nonce(prefix, counter)));
                    c.updateAAD(aad(digest, counter, last));
                    plain = c.doFinal(sealed, 0, n);
                } catch (AEADBadTagException e) {
                    throw new Refused(unreadable());
                } catch (GeneralSecurityException e) {
                    throw new IllegalStateException("AES-GCM not available", e);
                }
                pos = 0;
                counter++;
                ended = last;
            }
            return true;
        }

        @Override
        public int read() throws IOException {
            return fill() ? plain[pos++] & 0xFF : -1;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (len == 0) {
                return 0;
            }
            if (!fill()) {
                return -1;
            }
            int n = Math.min(len, plain.length - pos);
            System.arraycopy(plain, pos, b, off, n);
            pos += n;
            return n;
        }
    }

    /** Counts what is read through it; past {@code max} bytes it refuses (backup.tooLarge). */
    static final class CountingInput extends InputStream {
        private final InputStream in;
        private final long max;
        private long count;

        CountingInput(InputStream in, long max) {
            this.in = in;
            this.max = max;
        }

        @Override
        public int read() throws IOException {
            int b = in.read();
            if (b >= 0 && ++count > max) {
                throw new Refused(tooLarge());
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = in.read(b, off, len);
            if (n > 0 && (count += n) > max) {
                throw new Refused(tooLarge());
            }
            return n;
        }
    }

    // --- shared ---

    static SecretKeySpec key(String password, byte[] salt, int iterations) {
        // the UTF-8 bytes of the password in its NFC form, so that the same password typed elsewhere fits
        char[] chars = Normalizer.normalize(password, Normalizer.Form.NFC).toCharArray();
        PBEKeySpec spec = new PBEKeySpec(chars, salt, iterations, 256);
        try {
            return new SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec)
                    .getEncoded(), "AES");
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("PBKDF2 not available", e);
        } finally {
            spec.clearPassword();
            java.util.Arrays.fill(chars, '\0');
        }
    }

    static Keys keys(String password, byte[] salt, int iterations) {
        return new Keys(key(password, salt, iterations).getEncoded(), new byte[32]);
    }

    static byte[] nonce(byte[] prefix, long counter) {
        return ByteBuffer.allocate(12).put(prefix).putInt((int) counter).array();
    }

    static byte[] aad(byte[] digest, long counter, boolean last) {
        return ByteBuffer.allocate(37).put(digest).putInt((int) counter).put((byte) (last ? 1 : 0)).array();
    }

    static byte[] digest(byte[] manifest) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(manifest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private static byte[] random(int n) {
        byte[] b = new byte[n];
        RANDOM.nextBytes(b);
        return b;
    }
}
