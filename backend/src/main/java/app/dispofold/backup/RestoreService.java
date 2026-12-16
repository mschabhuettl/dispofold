package app.dispofold.backup;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import app.dispofold.api.PlanService;
import app.dispofold.backup.BackupFile.Header;
import app.dispofold.store.Store;

/**
 * Restores a full backup (docs/datenformat.md, "Vollsicherung"): the upload into a temporary file, every block
 * checked while the auxiliary schema is built from it ({@link RestoreSchema}), then, with the store alone, the data
 * it replaces kept as a backup (where there is a folder for it) and the real tables replaced in one transaction.
 */
@ApplicationScoped
public class RestoreService {

    /** The revision columns a restore raises above every revision in use (see {@link #copy}). */
    static final Set<String> REVISIONS = Set.of("revision", "imported_revision");

    /** Tests only: runs after the real tables are emptied and before the restored rows are in. */
    static volatile Runnable failpoint;

    private static final Logger LOG = Logger.getLogger(RestoreService.class);

    /** One restore at a time: there is one auxiliary schema. */
    private final ReentrantLock restoring = new ReentrantLock();

    @Inject
    BackupService backups;

    @Inject
    RestoreSchema schema;

    @Inject
    Store store;

    @Inject
    PlanService plans;

    @Inject
    DataSource dataSource;

    @Inject
    ObjectMapper mapper;

    @ConfigProperty(name = "dispofold.backup.auto-dir")
    Optional<Path> autoDir;

    static BackupException solving() {
        return new BackupException("backup.solving", Map.of(),
                "Ein Plan wird gerade berechnet; erst danach lässt sich wiederherstellen");
    }

    static BackupException busy() {
        return new BackupException("backup.busy", Map.of(),
                "Gerade werden Daten geändert; bitte gleich noch einmal wiederherstellen");
    }

    /**
     * Restores the backup {@code body} with the password (header {@code Dispofold-Password}, Base64 of its UTF-8
     * bytes). The answer is like {@code check}'s, with {@code autoBackup}: the name of the backup of the replaced data,
     * or null where there is no folder for it.
     */
    public Map<String, Object> restore(String passwordHeader, InputStream body)
            throws IOException, BackupException, SQLException {
        String password = BackupService.password(passwordHeader);
        BackupService.checkPassword(password);
        if (!restoring.tryLock()) {
            throw busy();
        }
        try {
            // before the upload: a running solve would refuse it only at the end
            if (plans.solvingAny()) {
                throw solving();
            }
            Path file = backups.tempFile("wiederherstellen-");
            try {
                BackupService.receive(body, file);
                Map<String, Long> loaded = new TreeMap<>();
                // the header's schema version reaches the migrations only here, after the first block was checked
                Header header = BackupFile.LIMITS.read(file, password, schema.programVersion(), (h, in) -> {
                    try (JsonParser p = mapper.getFactory().createParser(BackupService.unclosed(in))) {
                        loaded.putAll(schema.build(h.schema(), p));
                    } catch (IllegalArgumentException | JsonProcessingException e) {
                        // checked blocks with content of another shape: not written by Dispofold
                        throw BackupFile.invalid("Inhalt");
                    } catch (SQLException e) {
                        throw new IOException(e);
                    }
                });
                // every block to the end mark is checked: only now the real tables
                if (!loaded.equals(new TreeMap<>(header.tables()))) {
                    throw BackupFile.invalid("Zeilenzahl");
                }
                // a solve holds the lock only at its start and end: in between it is refused by name
                try (Store.Exclusive alone = store.exclusive()
                        .orElseThrow(() -> plans.solvingAny() ? solving() : busy())) {
                    if (plans.solvingAny()) {
                        throw solving();
                    }
                    String kept = keep(password);
                    copy();
                    alone.restored();
                    // the data are restored: what follows may not turn the answer into an error
                    try {
                        plans.stopInterrupted();
                    } catch (RuntimeException e) {
                        LOG.warn("restored, but the steps after it failed", e);
                    }
                    Map<String, Object> result = BackupService.result(header, true);
                    result.put("tables", new TreeMap<>(header.tables()));
                    result.put("autoBackup", kept);
                    return result;
                }
            } finally {
                // both always, and neither hides the failure that brought us here
                try {
                    Files.deleteIfExists(file);
                } catch (IOException e) {
                    LOG.warn("the temporary file of a restore was not deleted", e);
                }
                try {
                    schema.drop();
                } catch (SQLException | RuntimeException e) {
                    LOG.warn("the auxiliary schema of a restore was not dropped", e);
                }
            }
        } finally {
            restoring.unlock();
        }
    }

    /** The current data as a backup with {@code password} in the folder for it; null without one. */
    private String keep(String password) throws BackupException {
        if (autoDir.isEmpty()) {
            return null;
        }
        Path made = null;
        try {
            Files.createDirectories(autoDir.get());
            made = backups.backup(password);
            String base = BackupService.fileName(Instant.now()).replace(".dfsicherung", "-vor-Wiederherstellen");
            Path target = autoDir.get().resolve(base + ".dfsicherung");
            for (int i = 2; Files.exists(target); i++) {
                target = autoDir.get().resolve(base + "-" + i + ".dfsicherung");
            }
            Files.move(made, target);
            return target.getFileName().toString();
        } catch (IOException | SQLException e) {
            throw new BackupException("backup.autoFailed", Map.of(),
                    "Die Sicherung der bisherigen Daten ließ sich nicht schreiben; nichts wurde geändert");
        } finally {
            if (made != null) {
                try {
                    Files.deleteIfExists(made);
                } catch (IOException e) {
                    // the temporary folder is cleared with the program's
                }
            }
        }
    }

    /**
     * Replaces the rows of the real tables with those of the auxiliary schema in one transaction (DELETE, not
     * TRUNCATE: on H2 that commits, see H2TransactionTest). Every revision gets {@code 1 +} the highest revision in
     * use, so that a page opened before the restore conflicts when it saves.
     */
    void copy() throws SQLException {
        try (Connection c = dataSource.getConnection()) {
            c.setAutoCommit(false);
            try (Statement s = c.createStatement()) {
                String real = c.getSchema();
                List<String> tables = BackupTables.tables(c, real);
                long offset = 1 + highestRevision(s);
                for (String table : tables) {
                    s.executeUpdate("delete from " + real + "." + table);
                }
                Runnable fail = failpoint;
                if (fail != null) {
                    fail.run();
                }
                for (String table : tables) {
                    List<String> columns = BackupTables.columns(c, real, table);
                    String values = columns.stream().map(col -> REVISIONS.contains(col) ? col + " + " + offset : col)
                            .collect(Collectors.joining(", "));
                    s.executeUpdate("insert into " + real + "." + table + " (" + String.join(", ", columns)
                            + ") select " + values + " from " + RestoreSchema.SCHEMA + "." + table);
                }
                c.commit();
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }
    }

    private static long highestRevision(Statement s) throws SQLException {
        long highest = 0;
        for (String sql : List.of("select max(revision) from period", "select max(revision) from rules",
                "select max(revision) from dataset", "select max(imported_revision) from dataset")) {
            try (ResultSet rs = s.executeQuery(sql)) {
                if (rs.next()) {
                    highest = Math.max(highest, rs.getLong(1));
                }
            }
        }
        return highest;
    }
}
