package app.dispofold.backup;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileStore;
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
import java.util.stream.Collectors;

import javax.sql.DataSource;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import app.dispofold.api.PlanService;
import app.dispofold.backup.BackupFile.Header;
import app.dispofold.store.Store;
import io.quarkus.runtime.StartupEvent;

/**
 * Restores a full backup (docs/datenformat.md, "Vollsicherung"): the upload into a temporary file, every block
 * checked while the auxiliary schema is built from it ({@link RestoreSchema}), then, with the store alone, the data
 * it replaces kept as a backup (where there is a folder for it) and the real tables replaced in one transaction.
 */
@ApplicationScoped
public class RestoreService {

    /** The revision columns: a restore gives them the one new revision of its rows (see {@link #copy}). */
    static final Set<String> REVISIONS = Set.of("revision", "imported_revision");

    /** Tests only: runs after the real tables are emptied and before the restored rows are in. */
    static volatile Runnable failpoint;

    /** The store a path lies on; a seam for tests (a system that cannot name it, as a snap's mount namespace). */
    @FunctionalInterface
    interface StoreOf {
        FileStore of(Path path) throws IOException;
    }

    static volatile StoreOf stores = Files::getFileStore;

    /** Whether both paths lie on one store; one the system cannot name (a snap: "Mount point not found") counts as another. */
    static boolean sameStore(Path a, Path b) {
        try {
            return stores.of(a).equals(stores.of(b));
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /** The free space of the folder's store; where the system cannot name the store, that of the folder itself, or unknown (all). */
    static long usableSpace(Path folder) {
        try {
            return stores.of(folder).getUsableSpace();
        } catch (IOException | RuntimeException e) {
            // no size at all is unknown; a size with nothing left is a full disk
            java.io.File file = folder.toFile();
            return file.getTotalSpace() > 0 ? file.getUsableSpace() : Long.MAX_VALUE;
        }
    }

    /** Tests only: runs after the backup is loaded into the auxiliary schema and before the store is taken. */
    static volatile Runnable staged;

    private static final Logger LOG = Logger.getLogger(RestoreService.class);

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
        // the backup's password as given (well-formed and not too long, see password), without a minimum: one made
        // with decomposed characters may be entered with composed ones
        String password = BackupService.password(passwordHeader);
        if (password == null) {
            throw BackupFile.password();
        }
        // before the upload: a running solve would refuse it only at the end
        if (plans.solvingAny()) {
            throw solving();
        }
        // the turn of every backup, check and restore: one temporary file, one auxiliary schema
        backups.take();
        long start = System.nanoTime();
        try {
            Path file = backups.tempFile("wiederherstellen-");
            try {
                BackupService.receive(body, file);
                // every block to the end mark is checked: only now the real tables
                Header header = schema.stage(file, password);
                // it opens the file; the backup before the restore takes it too, and with a character Unicode 15.0
                // does not assign (only in a file of another writer) that one would not stay readable
                if (!BackupService.assigned(password)) {
                    throw BackupService.passwordInvalid();
                }
                Runnable hook = staged;
                if (hook != null) {
                    hook.run();
                }
                // a solve holds the lock only at its start and end: in between it is refused by name
                try (Store.Exclusive alone = store.exclusive()
                        .orElseThrow(() -> plans.solvingAny() ? solving() : busy())) {
                    if (plans.solvingAny()) {
                        throw solving();
                    }
                    // the one new revision of the restored rows fits, or nothing changes (not even a backup is kept)
                    base();
                    String kept = keep(password);
                    copy();
                    alone.restored();
                    // the data are restored: what follows may not turn the answer into an error
                    try {
                        // only now: a restore that fails leaves the older states, not only copies of the same data
                        if (kept != null) {
                            prune(autoDir.get().resolve(kept));
                        }
                        plans.stopInterrupted();
                    } catch (RuntimeException e) {
                        LOG.warn("restored, but the steps after it failed", e);
                    }
                    Map<String, Object> result = BackupService.result(header, true);
                    result.put("tables", new TreeMap<>(header.tables()));
                    result.put("autoBackup", kept);
                    result.put("millis", (System.nanoTime() - start) / 1_000_000);
                    return result;
                }
            } finally {
                // both always, and neither hides the failure that brought us here
                try {
                    Files.deleteIfExists(file);
                } catch (IOException e) {
                    LOG.warn("the temporary file of a restore was not deleted", e);
                }
                dropSchema();
            }
        } finally {
            backups.release();
        }
    }

    /** At start: the auxiliary schema of a restore or check that a crash or stop broke off, with its data. */
    void onStart(@Observes StartupEvent event) {
        dropSchema();
    }

    private void dropSchema() {
        try {
            schema.drop();
        } catch (SQLException | RuntimeException e) {
            LOG.warn("the auxiliary schema of a restore was not dropped", e);
        }
    }

    /** The failures of the backup before a restore that keep their own code (see {@link #keep}). */
    static final Set<String> KEPT_CODES = Set.of("backup.valueTooLarge", "backup.noSpace", "backup.noWriteRight",
            "backup.writeFailed", "data.revisionLimit");

    /** The backups before a restore kept in their folder: the newest this many. */
    static final int KEPT = 5;

    /** The names this program gives the backups before a restore (see {@link #keep}), also those up to 0.82.0 (no Z). */
    static final java.util.regex.Pattern KEPT_NAME = java.util.regex.Pattern.compile(
            "Dispofold-Sicherung-[0-9]{4}-[0-9]{2}-[0-9]{2}-[0-9]{4}Z?-vor-Wiederherstellen(-[0-9]+)?\\.dfsicherung");

    /**
     * The current data as a backup with {@code password} in the folder for it; null without one. A failure the
     * backup names ({@link #KEPT_CODES}: a value too long for it, a revision past the limit, a disk that is full or
     * does not take the file) keeps its code, any other is backup.autoFailed; either before anything was changed. The
     * older ones go after the restore ({@link #prune}).
     */
    private String keep(String password) throws BackupException {
        if (autoDir.isEmpty()) {
            return null;
        }
        Path made = null;
        try {
            Files.createDirectories(autoDir.get());
            made = backups.tempFile("sichern-");
            backups.write(made, password);
            // the folder takes it, or nothing changes: on another disk than the temporary file the move is a copy
            long size = Files.size(made);
            if (!sameStore(made, autoDir.get()) && usableSpace(autoDir.get()) < size) {
                throw new BackupException("backup.noSpace", Map.of("path", autoDir.get().toAbsolutePath().toString()),
                        "Im Ordner für die Sicherung vor dem Wiederherstellen " + autoDir.get().toAbsolutePath()
                                + " ist kein Platz mehr");
            }
            String base = BackupService.fileName(Instant.now()).replace(".dfsicherung", "-vor-Wiederherstellen");
            Path target = autoDir.get().resolve(base + ".dfsicherung");
            for (int i = 2; Files.exists(target); i++) {
                target = autoDir.get().resolve(base + "-" + i + ".dfsicherung");
            }
            Files.move(made, target);
            return target.getFileName().toString();
        } catch (IOException | SQLException | BackupException | RuntimeException e) {
            LOG.warn("the backup before a restore failed", e);
            if (e instanceof BackupException b && KEPT_CODES.contains(b.code())) {
                throw b;
            }
            throw new BackupException("backup.autoFailed", Map.of(),
                    "Die Sicherung der bisherigen Daten ließ sich nicht schreiben; nichts wurde geändert");
        } finally {
            if (made != null) {
                try {
                    Files.deleteIfExists(made);
                } catch (IOException e) {
                    // the start clears the temporary folder
                }
            }
        }
    }

    /**
     * Removes the backups before a restore beyond the newest {@value #KEPT}, by time (the name of a minute may carry
     * a number): only files named as {@link #keep} names them, never {@code newest}. What cannot be removed stays.
     */
    private void prune(Path newest) {
        try (java.util.stream.Stream<Path> files = Files.list(newest.getParent())) {
            List<Path> kept = files.filter(f -> KEPT_NAME.matcher(f.getFileName().toString()).matches()
                    && Files.isRegularFile(f, java.nio.file.LinkOption.NOFOLLOW_LINKS) && !f.equals(newest))
                    .sorted(java.util.Comparator.comparing(RestoreService::modified).reversed()).toList();
            for (Path old : kept.subList(Math.min(kept.size(), KEPT - 1), kept.size())) {
                try {
                    Files.deleteIfExists(old);
                } catch (IOException | RuntimeException e) {
                    LOG.warn("an older backup before a restore was not removed", e);
                }
            }
        } catch (IOException | RuntimeException e) {
            LOG.warn("older backups before a restore were not removed", e);
        }
    }

    private static java.nio.file.attribute.FileTime modified(Path f) {
        try {
            return Files.getLastModifiedTime(f, java.nio.file.LinkOption.NOFOLLOW_LINKS);
        } catch (IOException e) {
            return java.nio.file.attribute.FileTime.fromMillis(0);
        }
    }

    /** The revision of the restored rows (see {@link #copy}); data.revisionLimit if it would pass the limit. */
    private long base() throws SQLException, BackupException {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            return base(s);
        }
    }

    private static long base(Statement s) throws SQLException, BackupException {
        try {
            return Store.next(Math.max(highestRevision(s), floor(s)));
        } catch (Store.RevisionLimitException e) {
            throw new BackupException("data.revisionLimit", Map.of("max", Store.MAX_REVISION),
                    "Die Revisionen der Daten haben ihre Höchstgrenze erreicht; nichts wurde geändert");
        }
    }

    /**
     * Replaces the rows of the real tables with those of the auxiliary schema in one transaction (DELETE, not
     * TRUNCATE: on H2 that commits, see H2TransactionTest). Every restored row gets one new revision, the base:
     * {@code 1 +} the highest revision in use or the floor of the revisions, whichever is higher, so that a page
     * opened before the restore conflicts when it saves. The revisions of the backup count only by equality (docs/
     * datenformat.md): the imported revision of the master data is the base where it equalled their revision, else
     * one less. The floor becomes the base, so that a row created later starts above it (V11__revision_floor.sql).
     */
    void copy() throws SQLException, BackupException {
        try (Connection c = dataSource.getConnection()) {
            c.setAutoCommit(false);
            boolean committing = false;
            try {
                try (Statement s = c.createStatement()) {
                    String real = c.getSchema();
                    List<String> tables = BackupTables.tables(c, real);
                    long base = base(s);
                    for (String table : tables) {
                        s.executeUpdate("delete from " + real + "." + table);
                    }
                    Runnable fail = failpoint;
                    if (fail != null) {
                        fail.run();
                    }
                    for (String table : tables) {
                        List<String> columns = List.copyOf(BackupTables.columnKinds(c, real, table).keySet());
                        String values = columns.stream().map(col -> switch (col) {
                            case "revision" -> String.valueOf(base);
                            case "imported_revision" -> "case when imported_revision = revision then " + base + " else "
                                    + (base - 1) + " end";
                            default -> col;
                        }).collect(Collectors.joining(", "));
                        s.executeUpdate("insert into " + real + "." + table + " (" + String.join(", ", columns)
                                + ") select " + values + " from " + RestoreSchema.SCHEMA + "." + table);
                    }
                    s.executeUpdate("update revision_floor set revision = " + base + " where id = 1");
                }
                // after the statement is closed: a failing close then takes the rows back, not after replacing them
                committing = true;
                c.commit();
            } catch (SQLException | RuntimeException | Error e) {
                // the failure that brought us here is the answer; the deleted rows are rolled back or the connection
                // closed, else the answer is data.outcomeUnknown
                Store.rollbackOrDiscard(c, e, committing);
                // it returned: the rows are back as they were, which is told apart from an unknown outcome
                // a failure with an answer of its own (the store's, a web error) keeps it
                if (e instanceof Error || e instanceof jakarta.ws.rs.WebApplicationException
                        || e.getClass().getEnclosingClass() == Store.class) {
                    throw e;
                }
                LOG.warn("a restore failed and was rolled back", e);
                throw new BackupException("backup.rolledBack", Map.of(),
                        "Das Wiederherstellen ist fehlgeschlagen und wurde zurückgenommen; nichts wurde geändert");
            }
        }
    }

    private static long floor(Statement s) throws SQLException {
        try (ResultSet rs = s.executeQuery("select revision from revision_floor where id = 1")) {
            return rs.next() ? rs.getLong(1) : 0;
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
