package app.dispofold.backup;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.TreeMap;

import javax.sql.DataSource;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationVersion;
import org.jboss.logging.Logger;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;

import app.dispofold.backup.BackupFile.Header;

/**
 * The auxiliary schema every restore goes through: the migrations up to the schema version of the backup, its rows,
 * then the migrations up to the program's version. So a backup of an older version gets every later migration, data
 * migrations included, before anything reaches the real tables.
 */
@ApplicationScoped
public class RestoreSchema {

    private static final Logger LOG = Logger.getLogger(RestoreSchema.class);

    /** The auxiliary schema; unquoted, so H2 stores it upper case and PostgreSQL lower case. */
    public static final String SCHEMA = "dispofold_restore";

    /** The program's migrations, as found when it was built. */
    @Inject
    Flyway flyway;

    @Inject
    DataSource dataSource;

    @Inject
    app.dispofold.plugin.Plugins plugins;

    /** The schema version of the program's database: its newest applied migration. */
    public String programVersion() {
        return flyway.info().current().getVersion().getVersion();
    }

    /** Removes the auxiliary schema with everything in it, if there is one. */
    public void drop() throws SQLException {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.execute("drop schema if exists " + SCHEMA + " cascade");
        }
    }

    /**
     * Builds the auxiliary schema afresh: migrated to {@code version}, filled with the rows {@code rows} stands before
     * (see {@link BackupTables}), migrated to the program's version. On an error the schema is left for
     * {@link #drop()}.
     *
     * @return the rows per table as loaded, before the later migrations
     */
    public Map<String, Long> build(String version, JsonParser rows) throws SQLException, IOException {
        drop();
        migrate(MigrationVersion.fromVersion(version));
        Map<String, Long> loaded;
        try (Connection c = dataSource.getConnection()) {
            c.setAutoCommit(false);
            try {
                BackupTables.load(c, SCHEMA, rows);
                loaded = BackupService.counts(c, SCHEMA);
                c.commit();
            } catch (SQLException | IOException | RuntimeException | Error e) {
                // only the auxiliary schema was written, which is dropped: the outcome of the data is known
                if (!app.dispofold.store.Store.rollbackOrClose(c, e)) {
                    LOG.warn("loading the auxiliary schema failed, its rollback and closing its connection too;"
                            + " the data are untouched", e);
                }
                throw e;
            }
        }
        migrate(MigrationVersion.LATEST);
        return loaded;
    }

    /**
     * Reads the backup in {@code file} into the auxiliary schema (see {@link #build}), every block checked, and
     * compares the rows per table with its header; the caller holds the turn of {@link BackupService} and drops the
     * schema afterwards. Content that does not fit the schema of its version is refused as {@code backup.invalid}.
     */
    public Header stage(Path file, String password) throws IOException, BackupException, SQLException {
        Map<String, Long> loaded = new TreeMap<>();
        Header header;
        try {
            header = BackupFile.LIMITS.read(file, password, programVersion(), (h, in) -> {
                // the header's schema version reaches the migrations only here, after the first block was checked
                try (JsonParser p = BackupTables.parser(BackupService.unclosed(in))) {
                    loaded.putAll(build(h.schema(), p));
                } catch (IllegalArgumentException | JsonProcessingException
                        | java.nio.charset.CharacterCodingException e) {
                    // checked blocks with content of another shape: not written by Dispofold
                    throw BackupFile.invalid("Inhalt");
                } catch (SQLException e) {
                    // rows the schema refuses (class 22: data, 23: constraints); anything else is the database's
                    if (e.getSQLState() != null && (e.getSQLState().startsWith("22") || e.getSQLState().startsWith("23"))) {
                        throw BackupFile.invalid("Inhalt");
                    }
                    throw new DatabaseFailure(e);
                }
            });
        } catch (DatabaseFailure e) {
            throw e.cause;
        }
        // every block to the end mark is checked
        if (!loaded.equals(new TreeMap<>(header.tables()))) {
            throw BackupFile.invalid("Zeilenzahl");
        }
        revisions();
        newerContent(header);
        return header;
    }

    /** The highest revision a backup holds: the largest integer a page (JavaScript) keeps exactly, 2^53 - 1. */
    static final long MAX_REVISION = app.dispofold.store.Store.MAX_REVISION;

    /**
     * Every revision of the backup from 0 to {@link #MAX_REVISION}, else backup.invalid: a file of another writer
     * (docs/datenformat.md). Their values matter only by equality (revision against imported_revision); every restored
     * row gets the new revision B (see RestoreService).
     */
    private void revisions() throws SQLException, BackupException {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            for (String table : BackupTables.tables(c, SCHEMA)) {
                for (String column : BackupTables.columnKinds(c, SCHEMA, table).keySet()) {
                    if (!RestoreService.REVISIONS.contains(column)) {
                        continue;
                    }
                    try (ResultSet rs = s.executeQuery("select count(*) from " + SCHEMA + "." + table + " where "
                            + column + " < 0 or " + column + " > " + MAX_REVISION)) {
                        rs.next();
                        if (rs.getLong(1) > 0) {
                            throw BackupFile.invalid("Revision");
                        }
                    }
                }
            }
        }
    }

    /**
     * A later version may keep its schema and still write its documents in a form this program does not know: the
     * weights of the rules, or the settings of a plugin this program has, of a higher version than it knows. Saving
     * them here would lose what it does not know (backup.newer). The settings of a plugin it does not have stay as
     * they are.
     */
    private void newerContent(Header header) throws SQLException, BackupException {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            try (ResultSet rs = s.executeQuery("select weights_version from " + SCHEMA + ".rules")) {
                while (rs.next()) {
                    if (rs.getInt(1) > app.dispofold.solver.ConstraintCatalog.WEIGHTS_VERSION) {
                        throw BackupFile.newer(header.program());
                    }
                }
            }
            try (ResultSet rs = s.executeQuery("select id, settings_version from " + SCHEMA + ".plugin_state")) {
                while (rs.next()) {
                    java.util.OptionalInt known = plugins.settingsVersion(rs.getString(1));
                    if (known.isPresent() && rs.getInt(2) > known.getAsInt()) {
                        throw BackupFile.newer(header.program());
                    }
                }
            }
        }
    }

    /** Carries a failure of the database through the reader, which takes every IOException for a damaged file. */
    private static final class DatabaseFailure extends RuntimeException {
        private static final long serialVersionUID = 1L;
        final transient SQLException cause;

        DatabaseFailure(SQLException cause) {
            super(cause);
            this.cause = cause;
        }
    }

    /** Whether {@code e} comes from a database user without the right to create a schema (PostgreSQL 42501). */
    static boolean noCreateRight(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SQLException s && "42501".equals(s.getSQLState())) {
                return true;
            }
        }
        return false;
    }

    private void migrate(MigrationVersion target) throws SQLException, IOException {
        String schema;
        try (Connection c = dataSource.getConnection()) {
            // Flyway quotes the name: as the database stores the unquoted one used everywhere else
            schema = BackupTables.identifier(c.getMetaData(), SCHEMA);
        }
        // the program's configuration (with the migrations found at build time), on the auxiliary schema
        var config = Flyway.configure(flyway.getConfiguration().getClassLoader())
                .configuration(flyway.getConfiguration());
        String[] login = migrationLogin;
        if (login != null) {
            config.dataSource(login[0], login[1], login[2]);
        }
        try {
            config.schemas(schema).defaultSchema(schema).createSchemas(true).target(target).load().migrate();
        } catch (FlywayException e) {
            if (noCreateRight(e)) {
                // a database of its own whose user may not create a schema: the answer names the GRANT
                String grant;
                try (Connection c = config.getDataSource().getConnection()) {
                    grant = "GRANT CREATE ON DATABASE " + ident(c.getCatalog()) + " TO "
                            + ident(c.getMetaData().getUserName()) + ";";
                }
                throw new BackupFile.Refused(new BackupException("backup.noCreateRight", Map.of("grant", grant),
                        "Der Benutzer der Datenbank darf kein Schema anlegen, das Prüfen und Wiederherstellen"
                                + " brauchen das Recht CREATE: " + grant));
            }
            throw e;
        }
    }

    /** Tests only: the URL, user and password the migrations of the auxiliary schema connect with. */
    static volatile String[] migrationLogin;

    /** A name as PostgreSQL writes it in SQL: quoted unless it is a plain lower-case name. */
    static String ident(String name) {
        return name.matches("[a-z_][a-z0-9_$]*") ? name : '"' + name.replace("\"", "\"\"") + '"';
    }
}
