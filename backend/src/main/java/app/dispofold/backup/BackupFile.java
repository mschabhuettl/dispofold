package app.dispofold.backup;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import javax.security.auth.DestroyFailedException;

import org.flywaydb.core.api.MigrationVersion;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * The file of a full backup, format {@value #FORMAT} version {@value #VERSION} or, with a resting shift in the
 * data, {@value #VERSION_RESTING}, with a demand rule for the day after, {@value #VERSION_NEXT_DAY} (docs/datenformat.md, "Vollsicherung"): a ZIP with exactly {@value #MANIFEST} (the header, readable without the password) and {@value #PAYLOAD} (the
 * content, zlib-compressed, in blocks of {@value #BLOCK} bytes, each sealed with AES-256-GCM under a key from the
 * password; the raw bytes of the manifest are part of every block's associated data). The ZIP is read only in the
 * exact form the writer gives it, without a ZIP library.
 */
public final class BackupFile {

    public static final String FORMAT = "dispofold/backup";
    public static final int VERSION = 1;
    /**
     * The version of a backup whose master data have a resting shift ({@link app.dispofold.model.ShiftType#resting}),
     * otherwise the same: a program from before there were any would plan the shift, and refuses this version.
     */
    public static final int VERSION_RESTING = 2;
    /**
     * The version of a backup whose master data have a demand rule for the day after its start day
     * ({@link app.dispofold.model.DemandRule#nextDay}), otherwise the same: a program from before there were any would
     * put the window on the start day, and refuses this version.
     */
    public static final int VERSION_NEXT_DAY = 3;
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
    public static final int MAX_ITERATIONS = 2_000_000;
    public static final int SALT = 16;
    public static final int NONCE_PREFIX = 8;

    static final String KDF = "PBKDF2-HMAC-SHA256";
    static final String CIPHER = "AES-256-GCM";
    static final int TAG = 16;
    /** Blocks are counted in 4 bytes of the nonce; the file limit keeps far below. */
    static final long MAX_BLOCKS = 0xFFFF_FFFFL;
    /** The labels the two keys are derived with from the PBKDF2 output (HMAC-SHA256), and the one of the check. */
    static final byte[] AES_LABEL = "dispofold/backup 1 encryption".getBytes(StandardCharsets.US_ASCII);
    static final byte[] CHECK_KEY_LABEL = "dispofold/backup 1 check key".getBytes(StandardCharsets.US_ASCII);
    static final byte[] CHECK_LABEL = "dispofold/backup 1 password check".getBytes(StandardCharsets.US_ASCII);

    /** Names of tables and columns. */
    static final Pattern NAME = Pattern.compile("[a-z][a-z0-9_]{0,62}");
    /** At most so many tables in a manifest. */
    static final int MAX_TABLES = 64;
    static final Pattern PROGRAM = Pattern.compile("[0-9A-Za-z][0-9A-Za-z.+-]{0,63}");
    static final Pattern SCHEMA = Pattern.compile("\\d{1,9}(\\.\\d{1,9}){0,3}");
    static final Pattern CREATED = Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d{1,9})?Z");
    static final Set<String> EDITIONS = Set.of("server", "desktop");
    static final List<String> FIELDS = List.of("format", "version", "created", "program", "schema", "edition",
            "tables", "kdf", "cipher");
    static final List<String> KDF_FIELDS = List.of("name", "iterations", "salt", "check");
    static final List<String> CIPHER_FIELDS = List.of("name", "noncePrefix", "blockSize");

    /** The ZIP as the writer gives it: local header, data descriptor, central directory entry, end record. */
    static final int LOCAL = 30;
    static final int DESCRIPTOR = 16;
    static final int CENTRAL = 46;
    static final int END = 22;
    static final int CENTRAL_SIZE = 2 * CENTRAL + MANIFEST.length() + PAYLOAD.length();
    /** A size or offset of 0xFFFFFFFF says the real one is in a ZIP64 field. */
    static final long ZIP64_MARKER = 0xFFFF_FFFFL;
    /** ZIP version 2.0 (deflate), the flags for UTF-8 names and a data descriptor, the method deflate. */
    static final int ZIP_VERSION = 20;
    static final int ZIP_FLAGS = 0x0808;
    static final int DEFLATED = 8;

    /** The limits of the program. */
    public static final BackupFile LIMITS = new BackupFile(MAX_FILE, MAX_PLAIN);

    /**
     * The envelope of the manifest, fixed for every version of the format (docs/datenformat.md): strict JSON, at most
     * 1000 digits per number and 1000 levels of nesting; names, strings and the whole bound only by
     * {@link #MAX_MANIFEST}. Set here, not taken from the library's defaults, so that an upgrade cannot change what a
     * released reader takes.
     */
    private static final ObjectMapper MAPPER = new ObjectMapper(com.fasterxml.jackson.core.JsonFactory.builder()
            .streamReadConstraints(com.fasterxml.jackson.core.StreamReadConstraints.builder().maxNumberLength(1000)
                    .maxNestingDepth(1000).maxNameLength(MAX_MANIFEST).maxStringLength(MAX_MANIFEST)
                    .maxDocumentLength(-1).maxTokenCount(-1).build())
            .build())
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private static final SecureRandom RANDOM = new SecureRandom();

    final long maxFile;
    final long maxPlain;

    BackupFile(long maxFile, long maxPlain) {
        this.maxFile = maxFile;
        this.maxPlain = maxPlain;
    }

    /** The header: when, by which program and schema version, from which edition, how many rows per table. */
    public record Header(Instant created, String program, String schema, String edition, Map<String, Long> tables,
            int version) {

        /** A header of the version this program writes without a resting shift and a demand rule for the day after. */
        public Header(Instant created, String program, String schema, String edition, Map<String, Long> tables) {
            this(created, program, schema, edition, tables, VERSION);
        }
    }

    /** Writes the content of a backup. */
    public interface Body {
        void write(OutputStream content) throws IOException;
    }

    /**
     * Reads the content of a backup; every byte it gets comes from a block whose tag was checked, and it is called
     * only after the first block was checked (so the header it gets may be used).
     */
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

    static BackupException password() {
        return new BackupException("backup.password", "Das Passwort der Sicherung ist falsch");
    }

    static BackupException unreadable() {
        return new BackupException("backup.unreadable", "Die Sicherung ist beschädigt und lässt sich nicht lesen");
    }

    /** Writes a backup with {@code header} and the content {@code body} writes, under {@code password}. */
    public void write(OutputStream out, String password, Header header, Body body) throws IOException, BackupException {
        // what its own reader would refuse is not written: a fault of the program, not of the data
        if (!PROGRAM.matcher(header.program()).matches() || !SCHEMA.matcher(header.schema()).matches()
                || !EDITIONS.contains(header.edition()) || header.tables().size() > MAX_TABLES
                || header.tables().keySet().stream().anyMatch(t -> !NAME.matcher(t).matches())) {
            throw new IllegalArgumentException("a header the reader refuses");
        }
        byte[] salt = random(SALT);
        byte[] prefix = random(NONCE_PREFIX);
        Keys keys = keys(password, salt, ITERATIONS);
        byte[] manifest = manifest(header, salt, prefix, keys.check());
        SecretKeySpec key = new SecretKeySpec(keys.aes(), "AES");
        Arrays.fill(keys.aes(), (byte) 0);
        Deflater deflater = new Deflater(Deflater.BEST_SPEED);
        ZipWriter zip = new ZipWriter(new Limited(out, maxFile), header.created());
        try {
            zip.start(MANIFEST, Deflater.DEFAULT_COMPRESSION);
            zip.write(manifest);
            zip.end();
            // the payload is encrypted, compressing it again gains nothing
            zip.start(PAYLOAD, Deflater.NO_COMPRESSION);
            Sealer sealer = new Sealer(zip, key, prefix, digest(manifest));
            DeflaterOutputStream content = new DeflaterOutputStream(sealer, deflater, 1 << 16);
            body.write(new Limited(content, maxPlain) {
                @Override
                public void close() {
                    // the body does not end the content
                }
            });
            content.finish();
            sealer.end();
            zip.end();
            zip.finish();
        } catch (Refused e) {
            throw e.refusal;
        } finally {
            deflater.end();
            zip.close();
        }
    }

    /**
     * The header of {@code file}, checked without the password: the ZIP exactly as written, sizes, KDF and cipher
     * parameters within their bounds, and not newer than the program ({@code programSchema}, code backup.newer). Not
     * authenticated: only for the early refusal.
     */
    public Header header(Path file, String programSchema) throws IOException, BackupException {
        try (Opened o = open(file, programSchema)) {
            return o.header;
        } catch (Refused e) {
            throw e.refusal;
        }
    }

    /**
     * Decrypts {@code file} with {@code password}, checks every block and hands the content to {@code sink} as it is
     * checked; the password is checked against the manifest first (backup.password), and nothing of the header is
     * used before the first block is checked. Ends normally only after the last block (with its end mark) was
     * checked and nothing followed the end of the compressed content. Damage below the blocks (ZIP layer,
     * compression) is backup.unreadable like a block that does not fit its tag.
     */
    public Header read(Path file, String password, String programSchema, Sink sink)
            throws IOException, BackupException {
        try (Opened o = open(file, programSchema)) {
            Keys keys = keys(password, o.salt, o.iterations);
            SecretKeySpec key;
            try {
                if (!MessageDigest.isEqual(keys.check(), o.check)) {
                    throw password();
                }
                key = new SecretKeySpec(keys.aes(), "AES");
            } finally {
                Arrays.fill(keys.aes(), (byte) 0);
                Arrays.fill(keys.check(), (byte) 0);
            }
            Inflater inflater = new Inflater();
            try (Entry payload = o.entry(o.payload)) {
                Opener blocks = new Opener(payload, key, o.prefix, digest(o.raw));
                // the first block, checked before anything of the header is used
                blocks.fill();
                InflaterInputStream content = new InflaterInputStream(blocks, inflater, 1 << 16);
                CountingInput counted = new CountingInput(content, maxPlain);
                sink.read(o.header, counted);
                counted.transferTo(OutputStream.nullOutputStream());
                // one whole zlib stream (not one that stopped for a dictionary) and nothing after it; every block
                // to the end mark
                if (!inflater.finished()) {
                    throw new Refused(unreadable());
                }
                if (inflater.getRemaining() != 0 || blocks.read() >= 0) {
                    throw invalid("Inhalt");
                }
            } catch (Refused e) {
                throw e;
            } catch (IOException e) {
                throw unreadable();
            } finally {
                inflater.end();
            }
            return o.header;
        } catch (Refused e) {
            throw e.refusal;
        }
    }

    // --- writing ---

    static byte[] manifest(Header header, byte[] salt, byte[] prefix, byte[] check) throws IOException {
        ObjectNode m = MAPPER.createObjectNode();
        m.put("format", FORMAT);
        m.put("version", header.version());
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
        kdf.put("check", Base64.getEncoder().encodeToString(check));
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

    /**
     * Writes the ZIP exactly as the reader takes it: per entry a local header, the deflated data and a data
     * descriptor, then the central directory and the end record. Closing frees the compressor, not the stream below.
     */
    static final class ZipWriter extends OutputStream {
        private final OutputStream out;
        private final int dosTime;
        private final Deflater deflater = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
        private final CRC32 crc = new CRC32();
        private final byte[] buffer = new byte[1 << 16];
        private final java.io.ByteArrayOutputStream central = new java.io.ByteArrayOutputStream();
        private long offset;
        private long entryOffset;
        private long size;
        private long compressed;
        private byte[] name;
        private int entries;

        ZipWriter(OutputStream out, Instant time) {
            this.out = out;
            java.time.LocalDateTime t = java.time.LocalDateTime.ofInstant(time, java.time.ZoneOffset.UTC);
            this.dosTime = (t.getYear() - 1980) << 25 | t.getMonthValue() << 21 | t.getDayOfMonth() << 16
                    | t.getHour() << 11 | t.getMinute() << 5 | t.getSecond() >> 1;
        }

        void start(String entry, int level) throws IOException {
            name = entry.getBytes(StandardCharsets.US_ASCII);
            entryOffset = offset;
            size = 0;
            compressed = 0;
            crc.reset();
            deflater.reset();
            deflater.setLevel(level);
            ByteBuffer h = ByteBuffer.allocate(LOCAL).order(ByteOrder.LITTLE_ENDIAN);
            h.putInt(0x04034b50).putShort((short) ZIP_VERSION).putShort((short) ZIP_FLAGS)
                    .putShort((short) DEFLATED).putInt(dosTime).putInt(0).putInt(0).putInt(0)
                    .putShort((short) name.length).putShort((short) 0);
            raw(h.array());
            raw(name);
        }

        @Override
        public void write(int b) throws IOException {
            write(new byte[] { (byte) b }, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            crc.update(b, off, len);
            size += len;
            deflater.setInput(b, off, len);
            while (!deflater.needsInput()) {
                deflate();
            }
        }

        void end() throws IOException {
            deflater.finish();
            while (!deflater.finished()) {
                deflate();
            }
            ByteBuffer d = ByteBuffer.allocate(DESCRIPTOR).order(ByteOrder.LITTLE_ENDIAN);
            d.putInt(0x08074b50).putInt((int) crc.getValue()).putInt((int) compressed).putInt((int) size);
            raw(d.array());
            ByteBuffer c = ByteBuffer.allocate(CENTRAL).order(ByteOrder.LITTLE_ENDIAN);
            c.putInt(0x02014b50).putShort((short) ZIP_VERSION).putShort((short) ZIP_VERSION)
                    .putShort((short) ZIP_FLAGS).putShort((short) DEFLATED).putInt(dosTime)
                    .putInt((int) crc.getValue()).putInt((int) compressed).putInt((int) size)
                    .putShort((short) name.length).putShort((short) 0).putShort((short) 0).putShort((short) 0)
                    .putShort((short) 0).putInt(0).putInt((int) entryOffset);
            central.write(c.array());
            central.write(name);
            entries++;
        }

        void finish() throws IOException {
            long at = offset;
            raw(central.toByteArray());
            ByteBuffer e = ByteBuffer.allocate(END).order(ByteOrder.LITTLE_ENDIAN);
            e.putInt(0x06054b50).putShort((short) 0).putShort((short) 0).putShort((short) entries)
                    .putShort((short) entries).putInt(central.size()).putInt((int) at).putShort((short) 0);
            raw(e.array());
            out.flush();
        }

        private void deflate() throws IOException {
            int n = deflater.deflate(buffer);
            compressed += n;
            out.write(buffer, 0, n);
            offset += n;
        }

        private void raw(byte[] b) throws IOException {
            out.write(b);
            offset += b.length;
        }

        @Override
        public void close() {
            deflater.end();
        }
    }

    // --- reading ---

    /** An entry of the ZIP: where its compressed data start, their size, its size and checksum. */
    record ZipPart(long data, long compressed, long size, long crc) {
    }

    /** An opened backup file with its checked header. */
    private static final class Opened implements AutoCloseable {
        FileChannel channel;
        ZipPart payload;
        byte[] raw;
        Header header;
        byte[] salt;
        byte[] prefix;
        byte[] check;
        int iterations;
        int version;

        Entry entry(ZipPart part) {
            return new Entry(channel, part);
        }

        @Override
        public void close() throws IOException {
            if (channel != null) {
                channel.close();
            }
        }
    }

    private Opened open(Path file, String programSchema) throws IOException, BackupException {
        long size = Files.size(file);
        if (size > maxFile) {
            throw tooLarge();
        }
        Opened o = new Opened();
        try {
            o.channel = FileChannel.open(file, StandardOpenOption.READ);
            // the end record and the central directory, both of fixed size, at the end of the file
            if (size < 2L * (LOCAL + DESCRIPTOR) + MANIFEST.length() + PAYLOAD.length() + CENTRAL_SIZE + END) {
                throw invalid("ZIP");
            }
            long central = size - END - CENTRAL_SIZE;
            ByteBuffer end = read(o.channel, size - END, END);
            if (end.getInt(0) != 0x06054b50 || end.getShort(4) != 0 || end.getShort(6) != 0 || end.getShort(8) != 2
                    || end.getShort(10) != 2 || end.getInt(12) != CENTRAL_SIZE || end.getInt(16) != central
                    || end.getShort(20) != 0) {
                throw invalid("ZIP");
            }
            ByteBuffer directory = read(o.channel, central, CENTRAL_SIZE);
            ZipPart manifest = part(o.channel, directory, 0, MANIFEST, 0);
            o.payload = part(o.channel, directory, CENTRAL + MANIFEST.length(), PAYLOAD,
                    manifest.data() + manifest.compressed() + DESCRIPTOR);
            if (o.payload.data() + o.payload.compressed() + DESCRIPTOR != central) {
                throw invalid("ZIP");
            }
            if (manifest.size() > MAX_MANIFEST) {
                throw invalid("Kopf zu groß");
            }
            try (Entry in = o.entry(manifest)) {
                o.raw = in.readAllBytes();
            }
            parse(o, programSchema);
            return o;
        } catch (BackupException | IOException | RuntimeException e) {
            o.close();
            throw e;
        }
    }

    /**
     * The entry {@code name} of the central directory at {@code at}, with its local header at {@code local} and its
     * data descriptor; every field as the writer sets it (times aside).
     */
    private static ZipPart part(FileChannel channel, ByteBuffer d, int at, String name, long local)
            throws IOException, BackupException {
        byte[] bytes = name.getBytes(StandardCharsets.US_ASCII);
        if (d.getInt(at) != 0x02014b50 || d.getShort(at + 4) != ZIP_VERSION || d.getShort(at + 6) != ZIP_VERSION
                || d.getShort(at + 8) != ZIP_FLAGS || d.getShort(at + 10) != DEFLATED
                || d.getShort(at + 28) != bytes.length || d.getShort(at + 30) != 0 || d.getShort(at + 32) != 0
                || d.getShort(at + 34) != 0 || d.getShort(at + 36) != 0 || d.getInt(at + 38) != 0
                || Integer.toUnsignedLong(d.getInt(at + 42)) != local
                || !Arrays.equals(bytes, 0, bytes.length, d.array(), at + CENTRAL, at + CENTRAL + bytes.length)) {
            throw invalid("Einträge");
        }
        long crc = Integer.toUnsignedLong(d.getInt(at + 16));
        long compressed = Integer.toUnsignedLong(d.getInt(at + 20));
        long size = Integer.toUnsignedLong(d.getInt(at + 24));
        if (compressed == ZIP64_MARKER || size == ZIP64_MARKER) {
            // the marker of ZIP64: no size, and not written by Dispofold
            throw invalid("ZIP64");
        }
        long data = local + LOCAL + bytes.length;
        if (data + compressed + DESCRIPTOR > channel.size()) {
            throw invalid("ZIP");
        }
        ByteBuffer h = read(channel, local, LOCAL + bytes.length);
        if (h.getInt(0) != 0x04034b50 || h.getShort(4) != ZIP_VERSION || h.getShort(6) != ZIP_FLAGS
                || h.getShort(8) != DEFLATED || h.getInt(14) != 0 || h.getInt(18) != 0 || h.getInt(22) != 0
                || h.getShort(26) != bytes.length || h.getShort(28) != 0
                || !Arrays.equals(bytes, 0, bytes.length, h.array(), LOCAL, LOCAL + bytes.length)) {
            throw invalid("Einträge");
        }
        ByteBuffer descriptor = read(channel, data + compressed, DESCRIPTOR);
        if (descriptor.getInt(0) != 0x08074b50 || Integer.toUnsignedLong(descriptor.getInt(4)) != crc
                || Integer.toUnsignedLong(descriptor.getInt(8)) != compressed
                || Integer.toUnsignedLong(descriptor.getInt(12)) != size) {
            throw invalid("ZIP");
        }
        return new ZipPart(data, compressed, size, crc);
    }

    private static ByteBuffer read(FileChannel channel, long at, int length) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
        while (b.hasRemaining()) {
            if (channel.read(b, at + b.position()) < 0) {
                throw new java.io.EOFException();
            }
        }
        return b;
    }

    /**
     * The decompressed data of an entry; at their end the size, the checksum and the use of exactly the compressed
     * bytes are checked (otherwise backup.unreadable).
     */
    static final class Entry extends InputStream {
        private final FileChannel channel;
        private final ZipPart part;
        private final Inflater inflater = new Inflater(true);
        private final CRC32 crc = new CRC32();
        private final ByteBuffer input = ByteBuffer.allocate(1 << 16);
        private long position;
        private long produced;
        private boolean ended;

        Entry(FileChannel channel, ZipPart part) {
            this.channel = channel;
            this.part = part;
        }

        @Override
        public int read() throws IOException {
            byte[] b = new byte[1];
            return read(b, 0, 1) < 0 ? -1 : b[0] & 0xFF;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (len == 0) {
                return 0;
            }
            while (!ended) {
                int n;
                try {
                    n = inflater.inflate(b, off, len);
                } catch (DataFormatException e) {
                    throw new Refused(unreadable());
                }
                if (n > 0) {
                    crc.update(b, off, n);
                    produced += n;
                    if (produced > part.size()) {
                        throw new Refused(unreadable());
                    }
                    return n;
                }
                if (inflater.finished()) {
                    ended = true;
                    if (produced != part.size() || crc.getValue() != part.crc() || inflater.getRemaining() != 0
                            || position != part.compressed()) {
                        throw new Refused(unreadable());
                    }
                } else if (inflater.needsInput()) {
                    long left = part.compressed() - position;
                    if (left == 0) {
                        throw new Refused(unreadable());
                    }
                    input.clear().limit((int) Math.min(input.capacity(), left));
                    int r = channel.read(input, part.data() + position);
                    if (r <= 0) {
                        throw new Refused(unreadable());
                    }
                    position += r;
                    inflater.setInput(input.array(), 0, r);
                } else {
                    // a preset dictionary: not written by Dispofold
                    throw new Refused(unreadable());
                }
            }
            return -1;
        }

        @Override
        public void close() {
            inflater.end();
        }
    }

    private static void parse(Opened o, String programSchema) throws BackupException {
        JsonNode m;
        try {
            // UTF-8 only, without a byte order mark and without space before the object: what else Jackson would
            // detect by itself is refused
            String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(o.raw)).toString();
            if (!text.startsWith("{")) {
                throw invalid("Kopf");
            }
            m = MAPPER.readTree(text);
        } catch (IOException e) {
            throw invalid("Kopf");
        }
        if (m == null || !m.isObject() || !FORMAT.equals(m.path("format").asText(null))) {
            throw invalid("Format");
        }
        // the version before every other field: a later version may change any of them (docs/datenformat.md)
        JsonNode version = m.path("version");
        if (!version.isIntegralNumber() || version.bigIntegerValue().signum() <= 0) {
            throw invalid("Version");
        }
        String program = m.path("program").asText("");
        if (version.bigIntegerValue().compareTo(java.math.BigInteger.valueOf(VERSION_NEXT_DAY)) > 0) {
            throw newer(PROGRAM.matcher(program).matches() ? program : "?");
        }
        o.version = version.intValue();
        fields(m, FIELDS);
        program = text(m, "program");
        if (!PROGRAM.matcher(program).matches()) {
            throw invalid("program");
        }
        String schema = text(m, "schema");
        if (!SCHEMA.matcher(schema).matches()) {
            throw invalid("Schema");
        }
        if (MigrationVersion.fromVersion(schema).isNewerThan(programSchema)) {
            throw newer(program);
        }
        String created = text(m, "created");
        if (!CREATED.matcher(created).matches()) {
            throw invalid("Zeitpunkt");
        }
        Instant at;
        try {
            at = Instant.parse(created);
        } catch (java.time.format.DateTimeParseException e) {
            throw invalid("Zeitpunkt");
        }
        String edition = text(m, "edition");
        if (!EDITIONS.contains(edition)) {
            throw invalid("edition");
        }
        JsonNode tables = m.path("tables");
        if (!tables.isObject() || tables.size() > MAX_TABLES) {
            throw invalid("Tabellen");
        }
        Map<String, Long> counts = new LinkedHashMap<>();
        for (Iterator<Map.Entry<String, JsonNode>> it = tables.fields(); it.hasNext();) {
            Map.Entry<String, JsonNode> e = it.next();
            JsonNode n = e.getValue();
            if (!NAME.matcher(e.getKey()).matches() || !n.isIntegralNumber() || !n.canConvertToLong()
                    || n.asLong() < 0) {
                throw invalid("Tabellen");
            }
            counts.put(e.getKey(), n.asLong());
        }
        JsonNode kdf = m.path("kdf");
        JsonNode cipher = m.path("cipher");
        fields(kdf, KDF_FIELDS);
        fields(cipher, CIPHER_FIELDS);
        if (!KDF.equals(kdf.path("name").asText(null)) || !kdf.path("iterations").isInt()
                || kdf.path("iterations").asInt() < MIN_ITERATIONS || kdf.path("iterations").asInt() > MAX_ITERATIONS
                || !CIPHER.equals(cipher.path("name").asText(null)) || !cipher.path("blockSize").isInt()
                || cipher.path("blockSize").asInt() != BLOCK) {
            throw invalid("Verschlüsselung");
        }
        o.salt = bytes(kdf, "salt", SALT);
        o.check = bytes(kdf, "check", 32);
        o.prefix = bytes(cipher, "noncePrefix", NONCE_PREFIX);
        o.iterations = kdf.path("iterations").asInt();
        o.header = new Header(at, program, schema, edition, Collections.unmodifiableMap(counts), o.version);
    }

    /** Exactly the fields {@code names}, in any order. */
    private static void fields(JsonNode m, List<String> names) throws BackupException {
        if (!m.isObject()) {
            throw invalid("Kopf");
        }
        Set<String> found = new TreeSet<>();
        m.fieldNames().forEachRemaining(found::add);
        if (!found.equals(new TreeSet<>(names))) {
            throw invalid("Kopf");
        }
    }

    static BackupException newer(String program) {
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

    /** Base64 with padding (RFC 4648), exactly {@code length} bytes. */
    private static byte[] bytes(JsonNode m, String field, int length) throws BackupException {
        String text = text(m, field);
        try {
            byte[] b = Base64.getDecoder().decode(text);
            if (b.length != length || !Base64.getEncoder().encodeToString(b).equals(text)) {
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

    /**
     * The keys from {@code password}: PBKDF2-HMAC-SHA256 over the UTF-8 bytes of its NFC form (32 bytes), from that
     * the AES key and a check key with HMAC-SHA256 and fixed labels, and the check value under the check key.
     */
    static Keys keys(String password, byte[] salt, int iterations) {
        // the NFC form, so that the same password typed elsewhere fits
        char[] chars = Normalizer.normalize(password, Normalizer.Form.NFC).toCharArray();
        PBEKeySpec spec = new PBEKeySpec(chars, salt, iterations, 256);
        byte[] master = null;
        byte[] checkKey = null;
        try {
            SecretKey derived = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec);
            master = derived.getEncoded();
            try {
                derived.destroy();
            } catch (DestroyFailedException e) {
                // not every provider's key can be destroyed; its copy is cleared below
            }
            checkKey = hmac(master, CHECK_KEY_LABEL);
            return new Keys(hmac(master, AES_LABEL), hmac(checkKey, CHECK_LABEL));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("PBKDF2 not available", e);
        } finally {
            spec.clearPassword();
            Arrays.fill(chars, '\0');
            if (master != null) {
                Arrays.fill(master, (byte) 0);
            }
            if (checkKey != null) {
                Arrays.fill(checkKey, (byte) 0);
            }
        }
    }

    static byte[] hmac(byte[] key, byte[] message) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(message);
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
