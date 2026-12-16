package app.dispofold.backup;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

import javax.sql.DataSource;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.ObjectMapper;

import app.dispofold.backup.BackupFile.Header;
import io.quarkus.runtime.configuration.ConfigUtils;

/** Writes and checks full backups (docs/datenformat.md, "Vollsicherung"); restoring follows in its own step. */
@ApplicationScoped
public class BackupService {

    /** Like the password of the desktop database. */
    static final int MIN_PASSWORD = 12;
    static final DateTimeFormatter NAME = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm");
    /** H2's own isolation level: one snapshot of the whole database for the transaction. */
    static final int H2_SNAPSHOT = 6;

    @Inject
    DataSource dataSource;

    @Inject
    RestoreSchema schema;

    @Inject
    ObjectMapper mapper;

    @ConfigProperty(name = "quarkus.application.version")
    String program;

    @ConfigProperty(name = "dispofold.backup.temp-dir")
    Path temp;

    /** Tests only: runs after a backup was written, before it is handed over. */
    static volatile Runnable afterWrite;

    /** The name of a backup made at {@code at}, in the local time of the program. */
    public static String fileName(Instant at) {
        return "Dispofold-Sicherung-" + NAME.format(at.atZone(ZoneId.systemDefault())) + ".dfsicherung";
    }

    static void checkPassword(String password) throws BackupException {
        if (password == null || password.codePointCount(0, password.length()) < MIN_PASSWORD) {
            throw new BackupException("backup.passwordShort", Map.of("min", MIN_PASSWORD),
                    "Das Passwort der Sicherung muss mindestens 12 Zeichen lang sein");
        }
    }

    static String edition() {
        return ConfigUtils.isProfileActive("desktop") ? "desktop" : "server";
    }

    /**
     * A backup of the current data under {@code password}, in a temporary file the caller deletes: the counts and
     * the rows come from one snapshot of the database, so the program keeps running meanwhile.
     */
    public Path backup(String password) throws IOException, BackupException, SQLException {
        checkPassword(password);
        Path file = tempFile("sichern-");
        try (Connection c = dataSource.getConnection(); OutputStream out = Files.newOutputStream(file)) {
            snapshot(c);
            try {
                String tables = c.getSchema();
                Header header = new Header(Instant.now(), program, schema.programVersion(), edition(),
                        counts(c, tables));
                BackupFile.LIMITS.write(out, password, header, content -> {
                    try (JsonGenerator g = mapper.getFactory().createGenerator(content)) {
                        BackupTables.dump(c, tables, g);
                    } catch (SQLException e) {
                        throw new IOException(e);
                    }
                });
            } finally {
                c.rollback();
            }
            Runnable after = afterWrite;
            if (after != null) {
                after.run();
            }
            return file;
        } catch (IOException | BackupException | SQLException | RuntimeException e) {
            Files.deleteIfExists(file);
            throw e;
        }
    }

    /**
     * Checks an uploaded backup and changes nothing: without the password its header (not verified), with it every
     * block and the rows per table against the header.
     */
    public Map<String, Object> check(String passwordHeader, InputStream body) throws IOException, BackupException {
        String password = password(passwordHeader);
        Path file = tempFile("pruefen-");
        try {
            receive(body, file);
            if (password == null) {
                return result(BackupFile.LIMITS.header(file, schema.programVersion()), false);
            }
            Map<String, Long> rows = new TreeMap<>();
            Header header = BackupFile.LIMITS.read(file, password, schema.programVersion(), (h, in) -> {
                try (JsonParser p = mapper.getFactory().createParser(unclosed(in))) {
                    rows.putAll(BackupTables.count(p));
                } catch (IllegalArgumentException | com.fasterxml.jackson.core.JsonProcessingException e) {
                    // checked blocks with content of another shape: not written by Dispofold
                    throw BackupFile.invalid("Inhalt");
                }
            });
            if (!rows.equals(new TreeMap<>(header.tables()))) {
                throw BackupFile.invalid("Zeilenzahl");
            }
            Map<String, Object> result = result(header, true);
            result.put("tables", rows);
            return result;
        } finally {
            Files.deleteIfExists(file);
        }
    }

    /** Removes what an earlier run left in the folder of the temporary files. */
    void cleanTemporary() throws IOException {
    }

    /** Removes the temporary files of this program in {@code folder}. */
    static void cleanTemporary(Path folder) {
    }

    private static Map<String, Object> result(Header header, boolean verified) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("format", BackupFile.FORMAT);
        m.put("version", BackupFile.VERSION);
        m.put("created", header.created().toString());
        m.put("program", header.program());
        m.put("schema", header.schema());
        m.put("edition", header.edition());
        m.put("verified", verified);
        return m;
    }

    /** The upload into {@code file}, at most {@link BackupFile#MAX_FILE} bytes. */
    static void receive(InputStream body, Path file) throws IOException, BackupException {
        try (OutputStream out = Files.newOutputStream(file)) {
            byte[] buffer = new byte[1 << 16];
            long total = 0;
            for (int n; (n = body.read(buffer)) > 0;) {
                total += n;
                if (total > BackupFile.MAX_FILE) {
                    throw BackupFile.tooLarge();
                }
                out.write(buffer, 0, n);
            }
        }
    }

    static String password(String header) throws BackupException {
        if (header == null || header.isEmpty()) {
            return null;
        }
        try {
            return new String(Base64.getDecoder().decode(header), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw BackupFile.invalid("Passwort");
        }
    }

    private Path tempFile(String prefix) throws IOException {
        Files.createDirectories(temp);
        return Files.createTempFile(temp, prefix, ".dfsicherung");
    }

    /** One read-only snapshot for the whole transaction. */
    private static void snapshot(Connection c) throws SQLException {
        c.setAutoCommit(false);
        c.setReadOnly(true);
        boolean h2 = "H2".equals(c.getMetaData().getDatabaseProductName());
        c.setTransactionIsolation(h2 ? H2_SNAPSHOT : Connection.TRANSACTION_REPEATABLE_READ);
    }

    private static Map<String, Long> counts(Connection c, String tables) throws SQLException {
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

    private static InputStream unclosed(InputStream in) {
        return new FilterInputStream(in) {
            @Override
            public void close() {
                // the reader of the backup drains and closes it
            }
        };
    }
}
