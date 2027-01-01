package app.dispofold.backup;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.sql.DataSource;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;

import app.dispofold.backup.BackupFile.Header;
import app.dispofold.model.Dataset;
import io.quarkus.runtime.StartupEvent;
import io.quarkus.runtime.configuration.ConfigUtils;

/** Writes and checks full backups (docs/datenformat.md, "Vollsicherung"); restoring: {@link RestoreService}. */
@ApplicationScoped
public class BackupService {

    /** Like the password of the desktop database. */
    static final int MIN_PASSWORD = 12;
    /** Bytes of the password in UTF-8 at most. */
    static final int MAX_PASSWORD = 1024;
    static final DateTimeFormatter NAME = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm'Z'")
            .withZone(ZoneOffset.UTC);
    /** H2's own isolation level: one snapshot of the whole database for the transaction. */
    static final int H2_SNAPSHOT = 6;
    /**
     * The names of the temporary files: a prefix, the id of the program's process ("p" and digits; absent in the files
     * of versions before), the digits {@link Files#createTempFile} adds, the ending.
     */
    static final java.util.regex.Pattern TEMPORARY = java.util.regex.Pattern
            .compile("(sichern|pruefen|wiederherstellen)-(?:p([0-9]+)-)?[0-9]+\\.dfsicherung");
    private static final Logger LOG = Logger.getLogger(BackupService.class);

    /** Tests only: the longest value a backup takes. */
    static volatile int maxValue = BackupTables.MAX_VALUE;

    /** The longest an upload may take: the largest file at 1 MiB/s. */
    static volatile long uploadMillis = BackupFile.MAX_FILE / (1 << 20) * 1000;

    /** Tests only: runs after a backup was written, before it is handed over. */
    static volatile Runnable afterWrite;

    /**
     * One backup, check or restore at a time in the whole program (backup.busy), so at most one temporary file and one
     * auxiliary schema.
     */
    private final Semaphore turn = new Semaphore(1);

    @Inject
    DataSource dataSource;

    @Inject
    RestoreSchema schema;

    @ConfigProperty(name = "quarkus.application.version")
    String program;

    @ConfigProperty(name = "dispofold.backup.temp-dir")
    Path temp;

    /**
     * The name of a backup made at {@code at}, in UTC and marked so ("Z"): the pages show the time of the reader's
     * clock, which the program does not know. Up to 0.82.0 the name had the local time of the program, without a mark.
     */
    public static String fileName(Instant at) {
        return "Dispofold-Sicherung-" + NAME.format(at) + ".dfsicherung";
    }

    static void checkPassword(String password) throws BackupException {
        if (password == null || password.codePointCount(0, password.length()) < MIN_PASSWORD) {
            throw new BackupException("backup.passwordShort", Map.of("min", MIN_PASSWORD),
                    "Das Passwort der Sicherung muss mindestens 12 Zeichen lang sein");
        }
        if (!wellFormed(password) || !assigned(password)) {
            throw passwordInvalid();
        }
        checkLength(password.getBytes(StandardCharsets.UTF_8).length);
    }

    /**
     * Only characters assigned in Unicode 15.0, the version of Java 21 (a test fails on a runtime of another): NFC
     * changes no assigned character in a later version, an unassigned one it may (docs/datenformat.md).
     */
    static boolean assigned(String s) {
        return s.codePoints().noneMatch(cp -> Character.getType(cp) == Character.UNASSIGNED);
    }

    /** Well-formed Unicode: no surrogate without its partner (PBKDF2 would take it as "?"). */
    static boolean wellFormed(String s) {
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (Character.isHighSurrogate(ch) && i + 1 < s.length() && Character.isLowSurrogate(s.charAt(i + 1))) {
                i++;
            } else if (Character.isSurrogate(ch)) {
                return false;
            }
        }
        return true;
    }

    static void checkLength(int bytes) throws BackupException {
        if (bytes > MAX_PASSWORD) {
            throw new BackupException("backup.passwordLong", Map.of("max", MAX_PASSWORD),
                    "Das Passwort der Sicherung darf höchstens " + MAX_PASSWORD + " Byte lang sein (UTF-8)");
        }
    }

    static BackupException passwordInvalid() {
        return new BackupException("backup.passwordInvalid",
                "Das Passwort der Sicherung enthält ein Zeichen, das kein gültiges Unicode ist");
    }

    static String edition() {
        return ConfigUtils.isProfileActive("desktop") ? "desktop" : "server";
    }

    /**
     * A backup of the current data under {@code password}, in a temporary file: the counts and the rows come from
     * one snapshot of the database, so the program keeps running meanwhile. Holds the turn until the caller closes
     * the download.
     */
    public Download backup(String password) throws IOException, BackupException, SQLException {
        checkPassword(password);
        take();
        Download download = null;
        boolean done = false;
        try {
            download = new Download(tempFile("sichern-"));
            download.created = write(download.file, password).created();
            Runnable after = afterWrite;
            if (after != null) {
                after.run();
            }
            done = true;
            return download;
        } finally {
            // whatever went wrong, an Error too: the file goes, the turn is free
            if (!done) {
                if (download != null) {
                    download.close();
                } else {
                    turn.release();
                }
            }
        }
    }

    /** Opens the temporary file of a backup; a seam for tests (a disk that fails while it is written). */
    @FunctionalInterface
    interface Opener {
        OutputStream open(Path file) throws IOException;
    }

    static volatile Opener opener = Files::newOutputStream;

    /** Writes a backup of the current data under {@code password} into {@code file}; the caller holds the turn. */
    Header write(Path file, String password) throws IOException, BackupException, SQLException {
        try (Connection c = dataSource.getConnection(); OutputStream out = new Disk(opener.open(file), file)) {
            snapshot(c);
            try {
                String tables = c.getSchema();
                Header header = new Header(Instant.now(), program, schema.programVersion(), edition(),
                        counts(c, tables), version(c, tables));
                BackupFile.LIMITS.write(out, password, header, content -> {
                    try (JsonGenerator g = BackupTables.FACTORY.createGenerator(content)) {
                        BackupTables.dump(c, tables, g, maxValue);
                    } catch (SQLException e) {
                        throw new IOException(e);
                    }
                });
                return header;
            } finally {
                c.rollback();
            }
        } catch (BackupFile.Refused e) {
            // the file could not be finished (a full disk)
            throw e.refusal;
        }
    }

    /** A backup in its temporary file; closing it (once) deletes the file and frees the turn. */
    public final class Download implements AutoCloseable {
        private final Path file;
        private final AtomicBoolean closed = new AtomicBoolean();
        private Instant created;

        Download(Path file) {
            this.file = file;
        }

        public Path file() {
            return file;
        }

        /** The time in the manifest. */
        public Instant created() {
            return created;
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true)) {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException e) {
                    LOG.warnf("Temporary backup file %s not removed: %s", file, e.getMessage());
                } finally {
                    turn.release();
                }
            }
        }
    }

    /**
     * Checks an uploaded backup and changes nothing: without the password only whether this program can read it,
     * with it the same way a restore reads it, into the auxiliary schema (and dropped again): every block, every
     * value against the schema of the backup's version, the later migrations, the rows per table against the header.
     * So a backup that passes can be restored. Takes the turn before the upload.
     */
    public Map<String, Object> check(String passwordHeader, InputStream body)
            throws IOException, BackupException, SQLException {
        String password = password(passwordHeader);
        take();
        long start = System.nanoTime();
        try {
            Path file = tempFile("pruefen-");
            try {
                receive(body, file);
                if (password == null) {
                    // refuses what this program cannot read (backup.newer, backup.invalid); nothing of the manifest
                    // is shown before a block is verified
                    Header header = BackupFile.LIMITS.header(file, schema.programVersion());
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("format", BackupFile.FORMAT);
                    m.put("version", header.version());
                    m.put("verified", false);
                    return m;
                }
                try {
                    Header header = schema.stage(file, password);
                    Map<String, Object> result = result(header, true);
                    result.put("tables", new TreeMap<>(header.tables()));
                    // a large backup takes a while: the answer says how long
                    result.put("millis", (System.nanoTime() - start) / 1_000_000);
                    return result;
                } finally {
                    // neither hides the failure that brought us here (a wrong password, say); a schema left
                    // behind is dropped at the next start
                    try {
                        schema.drop();
                    } catch (SQLException | RuntimeException e) {
                        LOG.warn("the auxiliary schema of a check was not dropped", e);
                    }
                }
            } finally {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException e) {
                    LOG.warn("the temporary file of a check was not deleted", e);
                }
            }
        } finally {
            turn.release();
        }
    }

    /** At start: removes what an earlier run left in the folder of the temporary files (only its own files; those of another program that still runs stay). */
    void onStart(@Observes StartupEvent event) {
        cleanTemporary();
    }

    void cleanTemporary() {
        cleanTemporary(temp);
    }

    /**
     * Removes the temporary files of this program in {@code folder}: regular files named exactly as
     * {@link #tempFile} names them, nothing else, nothing in subfolders, no link followed. So a folder set to one
     * with other files in it loses none of them. What cannot be removed stays; the start goes on.
     */
    static void cleanTemporary(Path folder) {
        if (!Files.isDirectory(folder, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder)) {
            for (Path f : files) {
                java.util.regex.Matcher name = TEMPORARY.matcher(f.getFileName().toString());
                if (name.matches() && !runsElsewhere(name.group(2))
                        && Files.isRegularFile(f, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    try {
                        Files.delete(f);
                    } catch (IOException e) {
                        LOG.warnf("Temporary backup file %s not removed: %s", f, e.getMessage());
                    }
                }
            }
        } catch (IOException | java.nio.file.DirectoryIteratorException e) {
            LOG.warnf("Folder of temporary backup files %s not cleared: %s", folder, e.getMessage());
        }
    }

    /** Whether the process of a file's name is another program that still runs (its file is not ours to remove). */
    private static boolean runsElsewhere(String pid) {
        if (pid == null || pid.length() > 18) {
            return false;
        }
        long id = Long.parseLong(pid);
        return id != ProcessHandle.current().pid() && ProcessHandle.of(id).map(ProcessHandle::isAlive).orElse(false);
    }

    /** Tests only: whether a backup, check or restore holds the turn (asking takes none). */
    boolean turnTaken() {
        return turn.availablePermits() == 0;
    }

    /** The turn of a backup, check or restore; taken, backup.busy. */
    void take() throws BackupException {
        if (!turn.tryAcquire()) {
            throw new BackupException("backup.busy",
                    "Gerade läuft eine andere Sicherung oder Prüfung: bitte gleich noch einmal versuchen");
        }
    }

    void release() {
        turn.release();
    }

    static Map<String, Object> result(Header header, boolean verified) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("format", BackupFile.FORMAT);
        m.put("version", header.version());
        m.put("created", header.created().toString());
        m.put("program", header.program());
        m.put("schema", header.schema());
        m.put("edition", header.edition());
        m.put("verified", verified);
        return m;
    }

    /**
     * The upload into {@code file}, at most {@link BackupFile#MAX_FILE} bytes within {@link #uploadMillis}
     * (backup.uploadTimeout, checked as bytes come; an upload that stalls ends sooner with the read timeout of the
     * server, {@code quarkus.http.read-timeout}); a disk that takes no more is backup.noSpace.
     */
    static void receive(InputStream body, Path file) throws IOException, BackupException {
        long deadline = System.nanoTime() + uploadMillis * 1_000_000;
        try (OutputStream out = new Disk(Files.newOutputStream(file), file)) {
            byte[] buffer = new byte[1 << 16];
            long total = 0;
            for (int n; (n = body.read(buffer)) > 0;) {
                total += n;
                if (total > BackupFile.MAX_FILE) {
                    throw BackupFile.tooLarge();
                }
                if (System.nanoTime() - deadline > 0) {
                    throw new BackupException("backup.uploadTimeout", Map.of("seconds", uploadMillis / 1000),
                            "Das Hochladen der Sicherung dauert zu lange");
                }
                out.write(buffer, 0, n);
            }
            // also when the end came late (a read that waited past the time)
            if (System.nanoTime() - deadline > 0) {
                throw new BackupException("backup.uploadTimeout", Map.of("seconds", uploadMillis / 1000),
                        "Das Hochladen der Sicherung dauert zu lange");
            }
        } catch (BackupFile.Refused e) {
            throw e.refusal;
        }
    }

    /**
     * A temporary file on the disk: a write that fails is named by its reason ({@link #diskFailure}): a full disk
     * backup.noSpace, no right to write backup.noWriteRight, anything else backup.writeFailed.
     */
    static final class Disk extends java.io.FilterOutputStream {
        private final Path file;

        Disk(OutputStream out, Path file) {
            super(out);
            this.file = file;
        }

        @Override
        public void write(int b) throws IOException {
            write(new byte[] { (byte) b }, 0, 1);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            try {
                out.write(b, off, len);
            } catch (IOException e) {
                throw refused(e);
            }
        }

        @Override
        public void flush() throws IOException {
            try {
                out.flush();
            } catch (IOException e) {
                throw refused(e);
            }
        }

        @Override
        public void close() throws IOException {
            try {
                out.close();
            } catch (IOException e) {
                throw refused(e);
            }
        }

        private BackupFile.Refused refused(IOException e) {
            Path folder = file.toAbsolutePath().getParent();
            LOG.warnf("Temporary backup file %s not written: %s", file, e.getMessage());
            return new BackupFile.Refused(diskFailure(e, folder));
        }
    }

    /** Free space below which a failed write counts as a full disk, whatever language the system's message is in. */
    static final long NO_SPACE_BYTES = 8L << 20;

    /**
     * What a failed write to the folder of the temporary file says about the disk, for the three codes. The text of
     * the system comes in its own language, so the folder is looked at too: little space left is a full disk, a
     * folder the program may not write to is a missing right.
     */
    static BackupException diskFailure(IOException e, Path folder) {
        return diskFailure(e, folder, RestoreService.usableSpace(folder), Files.isWritable(folder));
    }

    static BackupException diskFailure(IOException e, Path folder, long usable, boolean writable) {
        String text = String.valueOf(e.getMessage()).toLowerCase(java.util.Locale.ROOT);
        Map<String, Object> path = Map.of("path", folder.toString());
        if (text.contains("no space left") || text.contains("not enough space") || text.contains("quota")
                || text.contains("disk full") || text.contains("disk is full") || usable < NO_SPACE_BYTES) {
            return new BackupException("backup.noSpace", path, "Im Ordner für Sicherungen " + folder + " ist kein Platz mehr");
        }
        if (e instanceof java.nio.file.AccessDeniedException || !writable || text.contains("permission denied")
                || text.contains("read-only file system") || text.contains("access is denied")
                || text.contains("operation not permitted") || text.contains("write protected")) {
            return new BackupException("backup.noWriteRight", path,
                    "Im Ordner für Sicherungen " + folder + " darf das Programm nicht schreiben");
        }
        return new BackupException("backup.writeFailed", path,
                "Die Sicherung konnte im Ordner " + folder + " nicht geschrieben werden");
    }

    /** The password from its header: Base64 of UTF-8 bytes, both strict. */
    static String password(String header) throws BackupException {
        if (header == null) {
            return null;
        }
        // given, but empty: no password opens a backup
        if (header.isEmpty()) {
            throw BackupFile.password();
        }
        byte[] bytes = null;
        try {
            bytes = Base64.getDecoder().decode(header);
            // with its padding and nothing else: the one form of these bytes
            if (!Base64.getEncoder().encodeToString(bytes).equals(header)) {
                throw BackupFile.invalid("Passwort");
            }
            checkLength(bytes.length);
            try {
                return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            } catch (CharacterCodingException e) {
                // no UTF-8 (a lone surrogate among it)
                throw passwordInvalid();
            }
        } catch (IllegalArgumentException e) {
            throw BackupFile.invalid("Passwort");
        } finally {
            if (bytes != null) {
                java.util.Arrays.fill(bytes, (byte) 0);
            }
        }
    }

    /** A new temporary file; a folder that cannot take it (no volume after an update, say) is backup.noTempDir. */
    Path tempFile(String prefix) throws BackupException {
        try {
            Files.createDirectories(temp);
            return Files.createTempFile(temp, prefix + "p" + ProcessHandle.current().pid() + "-", ".dfsicherung");
        } catch (IOException e) {
            LOG.warnf("No temporary backup file in %s: %s", temp, e.getMessage());
            throw new BackupException("backup.noTempDir", Map.of("path", temp.toString()),
                    "Im Ordner für Sicherungen " + temp + " lässt sich keine Datei anlegen");
        }
    }

    /** One read-only snapshot for the whole transaction. */
    private static void snapshot(Connection c) throws SQLException {
        c.setAutoCommit(false);
        c.setReadOnly(true);
        boolean h2 = "H2".equals(c.getMetaData().getDatabaseProductName());
        c.setTransactionIsolation(h2 ? H2_SNAPSHOT : Connection.TRANSACTION_REPEATABLE_READ);
    }

    /**
     * The version of a backup of these tables: a later one only with a resting shift or a demand rule for the day after
     * in the master data or the baseline, the highest either needs.
     */
    private static int version(Connection c, String tables) throws SQLException, IOException {
        try (Statement s = c.createStatement();
                ResultSet rs = s.executeQuery("select doc, baseline from " + tables + ".dataset")) {
            int dataset = 0;
            while (rs.next()) {
                dataset = Math.max(dataset,
                        Math.max(datasetVersion(rs.getString(1)), datasetVersion(rs.getString(2))));
            }
            return dataset >= Dataset.VERSION_NEXT_DAY ? BackupFile.VERSION_NEXT_DAY
                    : dataset == Dataset.VERSION_RESTING ? BackupFile.VERSION_RESTING : BackupFile.VERSION;
        }
    }

    /** The field {@code version} of a stored dataset, read only up to it (its second field as Dispofold writes it); 0 without one. */
    static int datasetVersion(String doc) throws IOException {
        if (doc == null) {
            return 0;
        }
        try (JsonParser p = BackupTables.FACTORY.createParser(doc)) {
            p.nextToken();
            while (p.nextToken() == JsonToken.FIELD_NAME) {
                boolean found = p.currentName().equals("version");
                p.nextToken();
                if (found) {
                    return p.getValueAsInt();
                }
                p.skipChildren();
            }
        }
        return 0;
    }

    static Map<String, Long> counts(Connection c, String tables) throws SQLException {
        Map<String, Long> counts = new TreeMap<>();
        for (String table : BackupTables.tables(c, tables)) {
            try (Statement s = c.createStatement();
                    ResultSet rs = s.executeQuery("select count(*) from " + tables + "." + table)) {
                rs.next();
                counts.put(table, rs.getLong(1));
            }
        }
        return counts;
    }

    static InputStream unclosed(InputStream in) {
        return new FilterInputStream(in) {
            @Override
            public void close() {
                // the reader of the backup drains and closes it
            }
        };
    }
}
