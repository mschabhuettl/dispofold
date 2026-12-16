package app.dispofold.backup;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;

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

    /** The limits of the program. */
    public static final BackupFile LIMITS = new BackupFile(MAX_FILE, MAX_PLAIN);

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
        void read(InputStream content) throws IOException, BackupException;
    }

    /** Writes a backup with {@code header} and the content {@code body} writes, under {@code password}. */
    public void write(OutputStream out, String password, Header header, Body body) throws IOException, BackupException {
        throw new UnsupportedOperationException("not built yet");
    }

    /**
     * The header of {@code file}, checked without the password: a ZIP with the two entries, sizes, KDF and cipher
     * parameters within their bounds, and not newer than the program ({@code programSchema}, code backup.newer). Not
     * authenticated: only for the early refusal and to show the date before the password is asked.
     */
    public Header header(Path file, String programSchema) throws IOException, BackupException {
        throw new UnsupportedOperationException("not built yet");
    }

    /**
     * Decrypts {@code file} with {@code password}, checks every block and hands the content to {@code sink} as it is
     * checked; nothing of the header is used before the first block is checked. Ends normally only after the last
     * block (with its end mark) was checked.
     */
    public Header read(Path file, String password, String programSchema, Sink sink)
            throws IOException, BackupException {
        throw new UnsupportedOperationException("not built yet");
    }
}
